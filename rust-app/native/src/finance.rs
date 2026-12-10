use anyhow::{anyhow, Result};
use chrono::{DateTime, FixedOffset, NaiveDate, NaiveDateTime, Utc};
use regex::Regex;
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use statement_core::{parse_statement, reconcile, ReconcileBatch};
use std::sync::LazyLock;
use unicode_normalization::{char::is_combining_mark, UnicodeNormalization};

pub const MAX: i64 = 999_999_999_999;
pub const NONE: &str = "Chưa phân loại";

pub fn now() -> i64 {
    Utc::now().timestamp_millis()
}

fn vietnam() -> FixedOffset {
    FixedOffset::east_opt(7 * 3600).expect("valid timezone")
}

pub fn day(at: i64) -> String {
    DateTime::from_timestamp_millis(at)
        .map(|d| d.with_timezone(&vietnam()).date_naive().to_string())
        .unwrap_or_default()
}

pub fn at(text: &str) -> Option<i64> {
    if let Ok(date) = DateTime::parse_from_rfc3339(text) {
        return Some(date.timestamp_millis());
    }
    for pattern in ["%d/%m/%Y %H:%M:%S", "%d/%m/%Y %H:%M", "%Y-%m-%d %H:%M:%S"] {
        if let Ok(date) = NaiveDateTime::parse_from_str(text, pattern) {
            return Some(
                date.and_local_timezone(vietnam())
                    .single()?
                    .timestamp_millis(),
            );
        }
    }
    for pattern in ["%Y-%m-%d", "%d/%m/%Y"] {
        if let Ok(date) = NaiveDate::parse_from_str(text, pattern) {
            return Some(
                date.and_hms_opt(0, 0, 0)?
                    .and_local_timezone(vietnam())
                    .single()?
                    .timestamp_millis(),
            );
        }
    }
    None
}

pub fn fld<'a>(row: &'a Value, key: &str) -> &'a str {
    row[key].as_str().unwrap_or("")
}
pub fn num(row: &Value, key: &str) -> i64 {
    row[key].as_i64().unwrap_or_default()
}
pub fn rows<'a>(row: &'a Value, key: &str) -> &'a [Value] {
    row[key].as_array().map_or(&[], Vec::as_slice)
}
pub fn pending(row: &Value) -> bool {
    row["pending"].as_bool().unwrap_or(false)
}

pub fn fold(text: &str) -> String {
    text.to_lowercase()
        .nfd()
        .filter(|c| !is_combining_mark(*c))
        .map(|c| if c == 'đ' { 'd' } else { c })
        .collect()
}

pub fn money(value: i64) -> String {
    let digits = value.unsigned_abs().to_string();
    let mut result = if value < 0 {
        "−".to_owned()
    } else {
        String::new()
    };
    for (i, digit) in digits.chars().enumerate() {
        if i != 0 && (digits.len() - i).is_multiple_of(3) {
            result.push('.');
        }
        result.push(digit);
    }
    result.push_str(" ₫");
    result
}

pub fn category(note: &str, kind: &str, snapshot: &Value) -> String {
    let words = fold(note);
    let matching = rows(snapshot, "rules")
        .iter()
        .filter(|rule| {
            let key = fld(rule, "keyword");
            !key.is_empty() && words.contains(key)
        })
        .max_by_key(|rule| fld(rule, "keyword").len());
    if let Some(rule) = matching {
        return fld(rule, "category").into();
    }
    let includes = |values: &[&str]| values.iter().any(|item| words.contains(item));
    match kind {
        "INCOME" => "Thu nhập",
        "TRANSFER" => "Chuyển nội bộ",
        _ if includes(&["ca phe", "an sang", "an trua", "an toi", "bun", "pho"]) => "Ăn uống",
        _ if includes(&["xang", "taxi", "xe om", "gui xe"]) => "Đi lại",
        _ if includes(&["tien dien", "tien nuoc", "internet"]) => "Hóa đơn",
        _ => NONE,
    }
    .into()
}

pub const MAX_ALLOCATION_PARTS: usize = 12;

pub fn allocations_valid(value: i64, kind: &str, parts: &Value) -> bool {
    let Some(parts) = parts.as_array() else {
        return false;
    };
    parts.is_empty()
        || kind == "EXPENSE"
            && (2..=MAX_ALLOCATION_PARTS).contains(&parts.len())
            && parts.iter().all(|p| {
                !fld(p, "category").trim().is_empty() && (1..=MAX).contains(&num(p, "amount"))
            })
            && parts
                .iter()
                .try_fold(0i64, |sum, p| sum.checked_add(num(p, "amount")))
                == Some(value)
}

pub struct Preview {
    pub entries: Vec<Value>,
    pub duplicates: usize,
    pub skipped: usize,
}

pub fn statement(text: &str, snapshot: &Value) -> Result<Preview> {
    let parsed = parse_statement(text, MAX).map_err(|e| anyhow!(e))?;
    let mut entries = Vec::new();
    let mut candidates = Vec::new();
    let mut skipped = parsed.skipped;
    let epoch = NaiveDate::from_ymd_opt(1970, 1, 1).unwrap();
    let local_day = |at| {
        chrono::NaiveDate::parse_from_str(&day(at), "%Y-%m-%d")
            .ok()
            .map(|d| d.signed_duration_since(epoch).num_days())
    };
    for row in parsed.rows {
        let time = at(&row.date);
        let parts = if row.allocations.is_empty() {
            json!([])
        } else {
            serde_json::from_str(&row.allocations).unwrap_or(Value::Null)
        };
        if let Some((time, local)) = time
            .and_then(|t| local_day(t).map(|d| (t, d)))
            .filter(|_| allocations_valid(row.amount, row.kind, &parts))
        {
            let memo: String = row.note.nfc().take(140).collect();
            let group = if row.category.is_empty() || row.category == NONE {
                category(&row.note, row.kind, snapshot)
            } else {
                row.category
            };
            candidates.push((time, local, row.kind.into(), row.amount, fold(&memo)));
            entries.push(
                json!({"at":time,"type":row.kind,"amount":row.amount,"note":memo,
                "category":group,"pending":true,"source":"Sao kê CSV","allocations":parts}),
            );
        } else {
            skipped += 1;
        }
    }
    let old = rows(snapshot, "entries");
    let result = reconcile(ReconcileBatch {
        existing_keys: old
            .iter()
            .filter_map(|r| {
                Some((
                    local_day(num(r, "at"))?,
                    fld(r, "type").into(),
                    num(r, "amount"),
                ))
            })
            .collect(),
        imported: old
            .iter()
            .filter_map(|r| r["fingerprint"].as_str().map(str::to_owned))
            .collect(),
        rows: candidates,
    });
    let mut duplicates = 0;
    let entries = entries
        .into_iter()
        .zip(result)
        .filter_map(|(mut entry, found)| {
            if found.duplicate || found.imported {
                duplicates += 1;
            }
            if found.imported {
                return None;
            }
            entry["id"] = json!(found.fingerprint);
            entry["fingerprint"] = json!(found.fingerprint);
            entry["possibleDuplicate"] = json!(found.duplicate);
            Some(entry)
        })
        .collect();
    Ok(Preview {
        entries,
        duplicates,
        skipped,
    })
}

pub fn csv(snapshot: &Value) -> String {
    let mut text =
        String::from("\u{feff}date,type,amount,category,note,status,source,allocations\r\n");
    for row in rows(snapshot, "entries") {
        let when = DateTime::from_timestamp_millis(num(row, "at"))
            .map(|t| t.to_rfc3339())
            .unwrap_or_default();
        let amount = num(row, "amount").to_string();
        let parts = if rows(row, "allocations").is_empty() {
            String::new()
        } else {
            row["allocations"].to_string()
        };
        let cells: [&str; 8] = [
            &when,
            fld(row, "type"),
            &amount,
            fld(row, "category"),
            fld(row, "note"),
            if pending(row) { "pending" } else { "confirmed" },
            fld(row, "source"),
            &parts,
        ];
        for (index, cell) in cells.into_iter().enumerate() {
            if index != 0 {
                text.push(',');
            }
            text.push('"');
            if cell.trim_start().starts_with(['=', '+', '-', '@'])
                || cell.starts_with(['\t', '\r', '\n'])
            {
                text.push('\'');
            }
            text.push_str(&cell.replace('"', "\"\""));
            text.push('"');
        }
        text.push_str("\r\n");
    }
    text
}

static IRRELEVANT: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"\botp\b|\bpin\b|mat khau|ma xac (?:thuc|minh)|verification code|chuyen noi bo|that bai|khong thanh cong|chua thanh cong|dang xu ly|du kien|quang cao|uu dai|hoan tien len den|nhac no").unwrap()
});
static TRANSACTION: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"\b(?:giao dich|bien dong(?: so du)?|gd)\s*[:：]?\s*").unwrap());
static QUALIFIED: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"([+−-])\s*(\d{1,16}|\d{1,3}(?:[., ]\d{3})+)\s*(?:vnd\b|₫|d\b)").unwrap()
});
static RECEIPT: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^(?:(?:ban\s+)?(?:(?:vua|da)\s+)?nhan(?:\s+duoc)?(?:\s+(?:so\s+)?tien)?|tien vao|ghi co)\b\s*[:：]?\s*")
        .unwrap()
});
static RECEIPT_AMOUNT: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"([+−-]?)\s*(\d{1,16}|\d{1,3}(?:[., ]\d{3})+)\s*(?:vnd\b|₫|d\b)").unwrap()
});
static BALANCE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\b(?:so du|sd)\b").unwrap());
static REFERENCE: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"\bma\s*(?:gd|giao dich)\s*:\s*([a-z0-9-]{4,32})\b").unwrap());
static ACCOUNT: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"\b(?:tk|tai khoan)\s*[:：]?\s*[*x•]{2,}(\d{4})\b").unwrap());

fn notice(text: &str) -> Option<(&'static str, i64)> {
    let plain = fold(&text.chars().take(1500).collect::<String>())
        .replace(['\u{00a0}', '\u{202f}'], " ");
    if IRRELEVANT.is_match(&plain) {
        return None;
    }
    let receipt = RECEIPT.find(&plain);
    let (amount_pattern, marker) = match receipt {
        Some(marker) => (&*RECEIPT_AMOUNT, marker),
        None => (&*QUALIFIED, TRANSACTION.find(&plain)?),
    };
    let remainder = &plain[marker.end()..];
    // Account balances can also contain a signed amount.
    let transaction = BALANCE
        .find(remainder)
        .map_or(remainder, |balance| &remainder[..balance.start()]);
    let mut amounts = amount_pattern.captures_iter(transaction);
    let value = amounts.next()?;
    if value.get(0)?.start() != 0 || amounts.next().is_some() {
        return None;
    }
    let sign = value.get(1)?.as_str();
    if receipt.is_some() && !matches!(sign, "" | "+") {
        return None;
    }
    let formatted = value.get(2)?.as_str();
    let mut separator = None;
    for c in formatted.chars().filter(|c| !c.is_ascii_digit()) {
        if separator.is_some_and(|x| x != c) {
            return None;
        }
        separator = Some(c);
    }
    let amount = formatted
        .chars()
        .filter(char::is_ascii_digit)
        .collect::<String>()
        .parse::<i64>()
        .ok()?;
    (1..=MAX).contains(&amount).then_some((
        if receipt.is_some() || sign == "+" {
            "INCOME"
        } else {
            "EXPENSE"
        },
        amount,
    ))
}

pub fn bank_entry(
    package: &str,
    key: &str,
    time: i64,
    title: &str,
    parts: &[&str],
    snapshot: &Value,
) -> Option<Value> {
    let source = match package {
        "com.mbmobile" => "MB Bank",
        "com.VCB" => "VCB Digibank",
        "vn.namtran.chitieu" | "vn.namtran.chitieu.preview" => "Mô phỏng ngân hàng",
        _ => return None,
    };
    let combined = std::iter::once(title)
        .chain(parts.iter().copied())
        .collect::<Vec<_>>()
        .join("\n");
    let folded = fold(&combined);
    if IRRELEVANT.is_match(&folded) {
        return None;
    }
    let mut transaction = notice(title);
    for part in parts {
        let candidate = notice(part).or_else(|| notice(&format!("{title}: {part}")));
        if let Some(candidate) = candidate {
            if transaction.is_some_and(|value| value != candidate) {
                return None;
            }
            transaction = Some(candidate);
        }
    }
    let (kind, amount) = transaction?;
    let identity = match (ACCOUNT.captures(&folded), REFERENCE.captures(&folded)) {
        (Some(a), Some(r)) => format!("{package}|{}|{}", &a[1], r[1].to_uppercase()),
        _ => format!("{package}|{key}|{time}"),
    };
    let fingerprint = format!("{:x}", Sha256::digest(identity.as_bytes()));
    let group = category(&combined, kind, snapshot);
    Some(json!({"amount":amount,"type":kind,"at":time,
        "category": if rows(snapshot,"rules").iter().any(|r| folded.contains(fld(r,"keyword"))) { group.as_str() } else { NONE },
        "source":source,"pending":true,"fingerprint":fingerprint}))
}

pub fn spent_by_category(values: &[&Value], name: &str) -> i64 {
    values
        .iter()
        .filter(|entry| fld(entry, "type") == "EXPENSE")
        .map(|entry| {
            let parts = rows(entry, "allocations");
            if parts.is_empty() {
                if fld(entry, "category") == name {
                    num(entry, "amount")
                } else {
                    0
                }
            } else {
                parts
                    .iter()
                    .filter(|part| fld(part, "category") == name)
                    .map(|part| num(part, "amount"))
                    .sum()
            }
        })
        .sum()
}

pub fn budget_alerts<'a>(snapshot: &'a Value, month: &str) -> Vec<(&'a str, u8)> {
    let confirmed: Vec<_> = rows(snapshot, "entries")
        .iter()
        .filter(|row| !pending(row) && day(num(row, "at")).get(..7) == Some(month))
        .collect();
    rows(snapshot, "budgets")
        .iter()
        .filter_map(|budget| {
            let limit = i128::from(num(budget, "amount"));
            if limit <= 0 {
                return None;
            }
            let category = fld(budget, "category");
            let spent = i128::from(spent_by_category(&confirmed, category));
            let level = if spent >= limit { 100 } else if spent * 5 >= limit * 4 { 80 } else { 0 };
            (level != 0).then_some((category, level))
        })
        .collect()
}
