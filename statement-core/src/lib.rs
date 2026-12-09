use jni::{
    objects::{JByteArray, JClass},
    sys::{jbyteArray, jlong},
    JNIEnv,
};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::collections::{HashMap, HashSet};
use unicode_normalization::{char::is_combining_mark, UnicodeNormalization};

pub struct StatementRow {
    pub date: String,
    pub kind: &'static str,
    pub amount: i64,
    pub note: String,
    pub category: String,
    pub allocations: String,
}

pub struct ParsedStatement {
    pub rows: Vec<StatementRow>,
    pub skipped: usize,
}

impl ParsedStatement {
    fn encode(&self) -> Vec<u8> {
        fn write_text(output: &mut Vec<u8>, value: &str) {
            output.extend_from_slice(&(value.len() as u32).to_be_bytes());
            output.extend_from_slice(value.as_bytes());
        }

        let mut output = Vec::new();
        output.extend_from_slice(&(self.skipped as u32).to_be_bytes());
        output.extend_from_slice(&(self.rows.len() as u32).to_be_bytes());
        for row in &self.rows {
            output.push(u8::from(row.kind == "INCOME"));
            output.extend_from_slice(&row.amount.to_be_bytes());
            write_text(&mut output, &row.date);
            write_text(&mut output, &row.note);
            write_text(&mut output, &row.category);
            write_text(&mut output, &row.allocations);
        }
        output
    }
}

fn whitespace(c: char) -> bool {
    matches!(c, '\u{0009}'..='\u{000d}' | '\u{001c}'..='\u{0020}' | '\u{00a0}'
        | '\u{1680}' | '\u{2000}'..='\u{200a}' | '\u{2028}' | '\u{2029}' | '\u{202f}'
        | '\u{205f}' | '\u{3000}')
}

fn fold(text: &str) -> String {
    text.to_lowercase()
        .nfd()
        .filter(|c| !is_combining_mark(*c))
        .map(|c| if c == 'đ' { 'd' } else { c })
        .collect()
}

fn csv_rows(text: &str, separator: char) -> Result<Vec<Vec<String>>, &'static str> {
    let mut rows = Vec::new();
    let mut fields = Vec::new();
    let mut cell = String::new();
    let mut quoted = false;
    let mut chars = text.chars().peekable();

    fn push_row(rows: &mut Vec<Vec<String>>, fields: &mut Vec<String>, cell: &mut String) {
        fields.push(std::mem::take(cell));
        if fields
            .iter()
            .any(|field| !field.trim_matches(whitespace).is_empty())
        {
            rows.push(std::mem::take(fields));
        } else {
            fields.clear();
        }
    }

    while let Some(c) = chars.next() {
        match c {
            '"' if quoted && chars.peek() == Some(&'"') => {
                chars.next();
                cell.push('"');
            }
            '"' if quoted || cell.is_empty() => quoted = !quoted,
            _ if quoted => cell.push(c),
            c if c == separator => fields.push(std::mem::take(&mut cell)),
            '\r' | '\n' => {
                if c == '\r' && chars.peek() == Some(&'\n') {
                    chars.next();
                }
                push_row(&mut rows, &mut fields, &mut cell);
            }
            _ => cell.push(c),
        }
    }
    if quoted {
        return Err("Unclosed quoted CSV field");
    }
    if !fields.is_empty() || !cell.is_empty() {
        push_row(&mut rows, &mut fields, &mut cell);
    }
    Ok(rows)
}

pub fn parse_statement(text: &str, max_amount: i64) -> Result<ParsedStatement, &'static str> {
    let content = text.strip_prefix('\u{feff}').unwrap_or(text);
    let first_line = content
        .split(['\r', '\n'])
        .find(|line| !line.trim_matches(whitespace).is_empty())
        .unwrap_or("");
    let mut separator = ',';
    let mut width = 0;
    for candidate in [',', ';', '\t'] {
        let header = csv_rows(first_line, candidate)?;
        let columns = header.first().map_or(0, Vec::len);
        if columns > width {
            width = columns;
            separator = candidate;
        }
    }
    let mut rows = csv_rows(content, separator)?.into_iter();
    let header: Vec<_> = rows
        .next()
        .unwrap_or_default()
        .into_iter()
        .map(|cell| fold(cell.trim_matches(whitespace)).replace('_', " "))
        .collect();
    let column = |aliases: &[&str]| {
        header
            .iter()
            .position(|name| aliases.contains(&name.as_str()))
    };
    let date = column(&[
        "date",
        "datetime",
        "ngay",
        "ngay giao dich",
        "ngay gd",
        "ngay hach toan",
        "thoi gian",
    ])
    .ok_or("Missing CSV date column")?;
    let kind = column(&["type", "loai", "loai giao dich"]);
    let amount = column(&["amount", "so tien", "so tien giao dich", "gia tri"]);
    let debit = column(&[
        "debit",
        "chi",
        "ghi no",
        "phat sinh no",
        "ps no",
        "so tien ghi no",
    ]);
    let credit = column(&[
        "credit",
        "thu",
        "ghi co",
        "phat sinh co",
        "ps co",
        "so tien ghi co",
    ]);
    let note = column(&[
        "note",
        "description",
        "noi dung",
        "noi dung giao dich",
        "dien giai",
        "ghi chu",
    ]);
    let category = column(&["category", "danh muc"]);
    let allocations = column(&["allocations"]);
    if amount.is_none() && debit.is_none() && credit.is_none() {
        return Err("Missing CSV amount columns");
    }

    let mut result = ParsedStatement {
        rows: Vec::new(),
        skipped: 0,
    };
    for row in rows {
        let field = |index: Option<usize>| {
            index
                .and_then(|index| row.get(index))
                .map_or("", |cell| cell.trim_matches(whitespace))
        };
        if let Some((direction, value)) = money(
            field(kind),
            field(amount),
            field(debit),
            field(credit),
            max_amount,
        ) {
            result.rows.push(StatementRow {
                date: field(Some(date)).into(),
                kind: direction,
                amount: value,
                note: field(note).into(),
                category: field(category).into(),
                allocations: field(allocations).into(),
            });
        } else {
            result.skipped += 1;
        }
    }
    Ok(result)
}

fn amount(raw: &str) -> Option<i64> {
    let raw = raw.trim_matches(whitespace);
    let value = ['+', '-', '−']
        .into_iter()
        .fold(raw, |rest, sign| rest.strip_prefix(sign).unwrap_or(rest))
        .trim_matches(whitespace);
    let value = value
        .strip_suffix(".00")
        .or_else(|| value.strip_suffix(",00"))
        .unwrap_or(value);
    let digits = |s: &str| s.bytes().all(|b| b.is_ascii_digit());
    if digits(value) {
        return value.parse().ok();
    }
    for separator in ['.', ',', ' '] {
        let mut groups = value.split(separator);
        let first = groups.next()?;
        if first.is_empty() || first.len() > 3 || !digits(first) {
            continue;
        }
        if groups.all(|group| group.len() == 3 && digits(group)) {
            return value.replace(separator, "").parse().ok();
        }
    }
    None
}

fn money(
    kind: &str,
    raw_amount: &str,
    debit: &str,
    credit: &str,
    max: i64,
) -> Option<(&'static str, i64)> {
    const EXPENSE: &str = "EXPENSE";
    const INCOME: &str = "INCOME";
    let explicit = match fold(kind).as_str() {
        "expense" | "chi" | "debit" | "no" => Some(EXPENSE),
        "income" | "thu" | "credit" | "co" => Some(INCOME),
        "" => None,
        _ => return None,
    };
    let debit = if debit.is_empty() { 0 } else { amount(debit)? };
    let credit = if credit.is_empty() {
        0
    } else {
        amount(credit)?
    };
    let column = match (debit > 0, credit > 0) {
        (true, true) => return None,
        (true, false) => Some(EXPENSE),
        (false, true) => Some(INCOME),
        (false, false) => None,
    };
    let signed = match raw_amount.chars().next() {
        Some('-' | '−') => Some(EXPENSE),
        Some('+') => Some(INCOME),
        _ => None,
    };
    let kind = column.or(explicit).or(signed)?;
    if explicit.is_some_and(|explicit| explicit != kind)
        || signed.is_some_and(|signed| signed != kind)
    {
        return None;
    }
    let value = if column.is_some() {
        debit + credit
    } else {
        amount(raw_amount)?
    };
    (1..=max).contains(&value).then_some((kind, value))
}

type DayKey = (i64, String, i64);
type Candidate = (i64, i64, String, i64, String);

#[derive(Deserialize)]
pub struct ReconcileBatch {
    pub existing_keys: Vec<DayKey>,
    pub imported: Vec<String>,
    pub rows: Vec<Candidate>,
}

#[derive(Serialize)]
pub struct ReconciledRow {
    pub fingerprint: String,
    pub duplicate: bool,
    pub imported: bool,
}

pub fn reconcile(batch: ReconcileBatch) -> Vec<ReconciledRow> {
    let existing: HashSet<_> = batch.existing_keys.into_iter().collect();
    let imported: HashSet<_> = batch.imported.into_iter().collect();
    let mut occurrences = HashMap::new();
    batch
        .rows
        .into_iter()
        .map(|(time, day, kind, amount, memo)| {
            let identity = format!("{time}|{kind}|{amount}|{memo}");
            let ordinal = occurrences.entry(identity.clone()).or_insert(0usize);
            *ordinal += 1;
            let fingerprint = format!("csv:{:x}", Sha256::digest(format!("{identity}|{ordinal}")));
            ReconciledRow {
                imported: imported.contains(&fingerprint),
                duplicate: existing.contains(&(day, kind, amount)),
                fingerprint,
            }
        })
        .collect()
}

fn jni_batch(
    mut env: JNIEnv<'_>,
    input: JByteArray<'_>,
    handle: impl FnOnce(&[u8]) -> Result<Vec<u8>, String>,
) -> jbyteArray {
    let result = env
        .convert_byte_array(input)
        .map_err(|e| e.to_string())
        .and_then(|bytes| handle(&bytes))
        .and_then(|output| {
            env.byte_array_from_slice(&output)
                .map_err(|e| e.to_string())
        });
    match result {
        Ok(array) => array.into_raw(),
        Err(message) => {
            if !env.exception_check().unwrap_or(true) {
                let _ = env.throw_new("java/lang/IllegalArgumentException", message);
            }
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_vn_namtran_chitieu_StatementCore_parse(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    input: JByteArray<'_>,
    max_amount: jlong,
) -> jbyteArray {
    jni_batch(env, input, |input| {
        let text = std::str::from_utf8(input).map_err(|e| e.to_string())?;
        let parsed = parse_statement(text, max_amount)?;
        Ok(parsed.encode())
    })
}

#[no_mangle]
pub extern "system" fn Java_vn_namtran_chitieu_StatementCore_reconcile(
    env: JNIEnv<'_>,
    _class: JClass<'_>,
    input: JByteArray<'_>,
) -> jbyteArray {
    jni_batch(env, input, |input| {
        let batch = serde_json::from_slice(input).map_err(|e| e.to_string())?;
        serde_json::to_vec(&reconcile(batch)).map_err(|e| e.to_string())
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_vietnamese_bank_csv_and_checks_money_direction() {
        let csv = "\u{feff}\r\nNgày GD;Ghi nợ;Ghi có;Số tiền;Diễn giải\r\n\
                   04/12/2026;75.000;;;\"Xe; bến xe\"\r\n\
                   04/12/2026;75000;;+10000;Mâu thuẫn\r\n";
        let parsed = parse_statement(csv, 999_999_999_999).unwrap();
        assert_eq!(parsed.skipped, 1);
        assert_eq!(parsed.rows.len(), 1);
        assert_eq!(parsed.rows[0].date, "04/12/2026");
        assert_eq!(parsed.rows[0].amount, 75_000);
        assert_eq!(parsed.rows[0].note, "Xe; bến xe");
    }

    #[test]
    fn rejects_unclosed_quotes() {
        assert!(parse_statement("Date,Amount,Note\n2026-12-04,+20,\"oops", 100).is_err());
    }

    #[test]
    fn keeps_kotlin_fingerprint_for_previously_imported_rows() {
        let first = "csv:16d508e0a11e978d05a6b30cf11fa1de6122f321f5b3644afc177b34a4aa31bb";
        let batch = ReconcileBatch {
            existing_keys: vec![(20791, "EXPENSE".into(), 75_000)],
            imported: vec![first.into()],
            rows: vec![
                (
                    1796317200000,
                    20791,
                    "EXPENSE".into(),
                    75_000,
                    "di lai; ben xe".into(),
                ),
                (
                    1796317200000,
                    20791,
                    "EXPENSE".into(),
                    75_000,
                    "di lai; ben xe".into(),
                ),
            ],
        };
        let matches = reconcile(batch);
        assert_eq!(matches[0].fingerprint, first);
        assert!(matches[0].duplicate && matches[0].imported);
        assert_ne!(matches[1].fingerprint, first);
        assert!(matches[1].duplicate && !matches[1].imported);
    }
}
