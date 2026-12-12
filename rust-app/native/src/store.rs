use crate::finance::MAX_ALLOCATION_PARTS;
use anyhow::{bail, ensure, Context, Result};
use chrono::{DateTime, Datelike, Days, FixedOffset, Months, NaiveDate, TimeZone, Utc};
use rusqlite::{params, Connection, OptionalExtension, TransactionBehavior};
use serde_json::{json, Value};
use std::{collections::HashSet, path::Path, time::Duration};
use unicode_normalization::{char::is_combining_mark, UnicodeNormalization};
use uuid::Uuid;

const BASE_SCHEMA: &str = "
    CREATE TABLE entries (
        id TEXT NOT NULL PRIMARY KEY, amount INTEGER NOT NULL, type TEXT NOT NULL,
        at INTEGER NOT NULL, category TEXT NOT NULL, tags TEXT NOT NULL,
        note TEXT NOT NULL, source TEXT NOT NULL, pending INTEGER NOT NULL, fingerprint TEXT
    );
    CREATE UNIQUE INDEX index_entries_fingerprint ON entries (fingerprint);
    CREATE TABLE labels (`group` TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY (`group`, name));";
const OPENING_ASSETS: &str = "
    CREATE TABLE IF NOT EXISTS opening_assets (
        id INTEGER NOT NULL PRIMARY KEY, bank INTEGER NOT NULL, cash INTEGER NOT NULL
    );";
const FINANCIAL_TOOLS: &str = "
    CREATE TABLE IF NOT EXISTS budgets (category TEXT NOT NULL PRIMARY KEY, amount INTEGER NOT NULL);
    CREATE TABLE IF NOT EXISTS recurring_bills (
        id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, amount INTEGER NOT NULL,
        category TEXT NOT NULL, cadence TEXT NOT NULL, nextDate TEXT NOT NULL, anchorDay INTEGER NOT NULL
    );";
const PLANNING: &str = "
    ALTER TABLE entries ADD COLUMN allocations TEXT NOT NULL DEFAULT '[]';
    CREATE TABLE category_rules (keyword TEXT NOT NULL PRIMARY KEY, category TEXT NOT NULL);
    CREATE TABLE savings_goals (
        id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL,
        target INTEGER NOT NULL, saved INTEGER NOT NULL, due TEXT
    );";
const ROOM_IDENTITY: &str = "
    CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT);
    INSERT OR REPLACE INTO room_master_table (id, identity_hash)
        VALUES (42, 'e3870d2c470c89c48a984c5d851390bf');";
const PREFERENCES: &str = "
    CREATE TABLE IF NOT EXISTS app_preferences (key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL);";
const MAX_AMOUNT: i64 = 999_999_999_999;
const BACKUP_FORMAT: &str = "quan-ly-chi-tieu";
const ENTRY_SELECT: &str = "SELECT json_object(
    'id', id, 'amount', amount, 'type', type, 'at', at, 'category', category, 'tags', json(tags),
    'note', note, 'source', source, 'pending', json(CASE WHEN pending THEN 'true' ELSE 'false' END),
    'fingerprint', fingerprint, 'allocations', json(allocations)
) FROM entries";
const BILL_SELECT: &str = "SELECT json_object(
    'id', id, 'name', name, 'amount', amount, 'category', category, 'cadence', cadence,
    'date', nextDate, 'anchorDay', anchorDay
) FROM recurring_bills ORDER BY nextDate, name";
const CONFIRM: &str = "UPDATE entries SET pending = 0 WHERE id = ?1 AND pending = 1";

pub struct Store {
    db: Connection,
}

impl Store {
    pub fn open(path: &Path) -> Result<Self> {
        if let Some(directory) = path
            .parent()
            .filter(|directory| !directory.as_os_str().is_empty())
        {
            std::fs::create_dir_all(directory).context("Create expense database directory")?;
        }
        let mut db = Connection::open(path).context("Open expense database")?;
        db.busy_timeout(Duration::from_secs(5))?;
        let tx = db.transaction_with_behavior(TransactionBehavior::Immediate)?;
        let version = tx.pragma_query_value(None, "user_version", |row| row.get::<_, i64>(0))?;
        ensure!(
            (0..=4).contains(&version),
            "Unsupported expense database version {version}"
        );
        if version == 0 {
            let table_count: i64 = tx.query_row(
                "SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'",
                [], |row| row.get(0),
            )?;
            ensure!(
                table_count == 0,
                "Expense database has data with no schema version"
            );
            tx.execute_batch(BASE_SCHEMA)?;
        }
        if version < 2 {
            tx.execute_batch(OPENING_ASSETS)?;
        }
        if version < 3 {
            tx.execute_batch(FINANCIAL_TOOLS)?;
        }
        if version < 4 {
            tx.execute_batch(PLANNING)?;
            tx.execute_batch(ROOM_IDENTITY)?;
            tx.pragma_update(None, "user_version", 4)?;
        }
        tx.execute_batch(PREFERENCES)?;
        tx.commit()?;
        Ok(Self { db })
    }

    pub fn snapshot(&self) -> Result<Value> {
        let tx = self.db.unchecked_transaction()?;
        let entries = objects(&tx, &format!("{ENTRY_SELECT} ORDER BY at DESC, id DESC"))?;
        let labels = objects(
            &tx,
            "SELECT json_object('group', `group`, 'name', name) FROM labels ORDER BY name",
        )?;
        let assets = one_object(
            &tx,
            "SELECT json_object('bank', bank, 'cash', cash) FROM opening_assets WHERE id = 1",
            &[],
        )?;
        let budgets = objects(&tx, "SELECT json_object('category', category, 'amount', amount) FROM budgets ORDER BY category")?;
        let bills = objects(&tx, BILL_SELECT)?;
        let rules = objects(&tx, "SELECT json_object('keyword', keyword, 'category', category) FROM category_rules ORDER BY keyword")?;
        let goals = objects(&tx, "SELECT json_object('id', id, 'name', name, 'target', target, 'saved', saved, 'due', due)
            FROM savings_goals ORDER BY due IS NULL, due, name, id")?;
        tx.commit()?;
        Ok(
            json!({"format": BACKUP_FORMAT, "version": 2, "entries": entries, "labels": labels,
            "assets": assets, "budgets": budgets, "bills": bills, "rules": rules, "goals": goals}),
        )
    }

    pub fn setting(&self, key: &str) -> Result<Option<String>> {
        Ok(self
            .db
            .query_row(
                "SELECT value FROM app_preferences WHERE key = ?1",
                [key],
                |row| row.get(0),
            )
            .optional()?)
    }

    pub fn set_setting(&mut self, key: &str, value: &str) -> Result<()> {
        self.db.execute(
            "INSERT INTO app_preferences (key, value) VALUES (?1, ?2)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            params![key, value],
        )?;
        Ok(())
    }

    pub fn import_preferences(&mut self, values: &[(String, String)]) -> Result<()> {
        if values.is_empty() {
            return Ok(());
        }
        let tx = self.db.transaction_with_behavior(TransactionBehavior::Immediate)?;
        {
            let mut insert = tx.prepare(
                "INSERT INTO app_preferences (key, value) VALUES (?1, ?2)
                 ON CONFLICT(key) DO NOTHING",
            )?;
            for (key, value) in values {
                insert.execute(params![key, value])?;
            }
        }
        tx.commit()?;
        Ok(())
    }

    pub fn has_entries_for_review(&self) -> Result<bool> {
        Ok(self.db.query_row(
            "SELECT EXISTS(SELECT 1 FROM entries WHERE pending = 1 AND type IN ('INCOME', 'EXPENSE'))",
            [],
            |row| row.get(0),
        )?)
    }

    pub fn materialize_due_bills(&mut self) -> Result<usize> {
        let tx = self.db.transaction_with_behavior(TransactionBehavior::Immediate)?;
        let today = Utc::now().with_timezone(&vietnam()).date_naive();
        let count = materialize_bills(&tx, today)?;
        tx.commit()?;
        Ok(count)
    }

    pub fn action(&mut self, name: &str, args: &Value) -> Result<()> {
        let tx = self
            .db
            .transaction_with_behavior(TransactionBehavior::Immediate)?;
        match name {
            "save_entry" => save_entry(&tx, args)?,
            "delete_entry" => delete(&tx, "DELETE FROM entries WHERE id = ?1", args, "id")?,
            "duplicate_entry" => duplicate_entry(&tx, args)?,
            "confirm_entry" => delete(&tx, CONFIRM, args, "id")?,
            "confirm_selected" => {
                let ids = args
                    .get("ids")
                    .unwrap_or(args)
                    .as_array()
                    .context("Invalid confirmation list")?;
                let mut statement = tx.prepare(CONFIRM)?;
                for id in ids {
                    statement.execute([id.as_str().context("Invalid confirmation id")?])?;
                }
            }
            "insert_entries" => {
                for entry in array(args, "entries")? {
                    insert_entry(&tx, entry, EntryWrite::Import)?;
                }
            }
            "save_budget" => save_budget(&tx, args)?,
            "delete_budget" => delete(
                &tx,
                "DELETE FROM budgets WHERE category = ?1",
                args,
                "category",
            )?,
            "save_rule" => save_rule(&tx, args)?,
            "delete_rule" => {
                tx.execute(
                    "DELETE FROM category_rules WHERE keyword = ?1",
                    [rule_keyword(args)?],
                )?;
            }
            "save_goal" => save_goal(&tx, args)?,
            "delete_goal" => delete(&tx, "DELETE FROM savings_goals WHERE id = ?1", args, "id")?,
            "save_bill" => save_bill(&tx, args)?,
            "delete_bill" => delete(&tx, "DELETE FROM recurring_bills WHERE id = ?1", args, "id")?,
            "materialize_bills" => { materialize_bills(&tx, action_date(args)?)?; }
            "pay_bill" => {
                let id = text(args, "id")?;
                let day = date(text(args, "date")?, 1, 9999)?;
                let occurrence = format!("bill:{id}:{day}");
                let updated = tx.execute(
                    "UPDATE entries SET pending = 0
                     WHERE id = ?1 AND pending = 1 AND type = 'EXPENSE' AND source = 'Định kỳ'",
                    [occurrence],
                )?;
                ensure!(updated == 1, "Không tìm thấy kỳ hóa đơn chờ thanh toán ngày {day}");
            }
            "save_assets" => save_assets(&tx, args)?,
            "save_label" => save_label(&tx, args)?,
            "delete_label" => {
                tx.execute(
                    "DELETE FROM labels WHERE `group` = ?1 AND name = ?2",
                    params![text(args, "group")?, text(args, "name")?],
                )?;
            }
            "restore" => restore(&tx, args.get("backup").unwrap_or(args))?,
            _ => bail!("Unknown expense action: {name}"),
        }
        tx.commit()?;
        Ok(())
    }
}

fn objects(db: &Connection, sql: &str) -> Result<Vec<Value>> {
    let mut statement = db.prepare(sql)?;
    let rows = statement.query_map([], |row| row.get::<_, String>(0))?;
    rows.map(|row| Ok(serde_json::from_str(&row?)?)).collect()
}

fn one_object(db: &Connection, sql: &str, args: &[&str]) -> Result<Option<Value>> {
    let row = db
        .query_row(sql, rusqlite::params_from_iter(args), |row| {
            row.get::<_, String>(0)
        })
        .optional()?;
    row.map(|text| serde_json::from_str(&text).map_err(Into::into))
        .transpose()
}

fn text<'a>(row: &'a Value, key: &str) -> Result<&'a str> {
    row[key].as_str().with_context(|| format!("Invalid {key}"))
}

fn nonblank<'a>(row: &'a Value, key: &str) -> Result<&'a str> {
    let value = text(row, key)?;
    ensure!(!value.trim().is_empty(), "Empty {key}");
    Ok(value)
}

fn optional_text<'a>(row: &'a Value, key: &str) -> Result<Option<&'a str>> {
    if row[key].is_null() {
        Ok(None)
    } else {
        Ok(Some(text(row, key)?))
    }
}

fn integer(row: &Value, key: &str) -> Result<i64> {
    row[key]
        .as_i64()
        .or_else(|| row[key].as_str()?.parse().ok())
        .with_context(|| format!("Invalid {key}"))
}

fn amount(row: &Value, key: &str, minimum: i64) -> Result<i64> {
    let value = integer(row, key)?;
    ensure!((minimum..=MAX_AMOUNT).contains(&value), "Invalid {key}");
    Ok(value)
}

fn array<'a>(row: &'a Value, key: &str) -> Result<&'a [Value]> {
    row[key]
        .as_array()
        .map(Vec::as_slice)
        .with_context(|| format!("Invalid {key}"))
}

fn id(row: &Value) -> Result<String> {
    if row["id"].is_null() {
        Ok(Uuid::new_v4().to_string())
    } else {
        Ok(nonblank(row, "id")?.to_owned())
    }
}

fn delete(db: &Connection, sql: &str, args: &Value, key: &str) -> Result<()> {
    db.execute(sql, [text(args, key)?])?;
    Ok(())
}

fn find_entry(db: &Connection, id: &str) -> Result<Option<Value>> {
    one_object(db, &format!("{ENTRY_SELECT} WHERE id = ?1"), &[id])
}

fn save_entry(db: &Connection, args: &Value) -> Result<()> {
    let fields = args.as_object().context("Invalid entry")?;
    let current = match optional_text(args, "id")? {
        Some(id) => find_entry(db, id)?,
        None => None,
    };
    let mut entry = current.unwrap_or_else(|| json!({}));
    entry
        .as_object_mut()
        .context("Invalid existing entry")?
        .extend(fields.clone());
    insert_entry(db, &entry, EntryWrite::Save)
}

fn duplicate_entry(db: &Connection, args: &Value) -> Result<()> {
    let mut entry = find_entry(db, text(args, "id")?)?.context("Entry was not found")?;
    entry["id"] = Value::Null;
    entry["fingerprint"] = Value::Null;
    entry["pending"] = json!(false);
    entry["source"] = json!("Nhập tay");
    entry["at"] = args
        .get("at")
        .cloned()
        .unwrap_or_else(|| json!(Utc::now().timestamp_millis()));
    insert_entry(db, &entry, EntryWrite::Save)
}

enum EntryWrite {
    Save,
    Import,
    Restore,
}

fn insert_entry(db: &Connection, row: &Value, write: EntryWrite) -> Result<()> {
    let kind = text(row, "type")?;
    ensure!(
        matches!(kind, "INCOME" | "EXPENSE" | "TRANSFER"),
        "Invalid entry type"
    );
    let total = amount(row, "amount", 1)?;
    let at = integer(row, "at")?;
    let date = DateTime::from_timestamp_millis(at).context("Invalid entry time")?;
    ensure!(
        (1..=9999).contains(&date.with_timezone(&vietnam()).year()),
        "Invalid entry year"
    );
    let tags = row
        .get("tags")
        .map(|_| array(row, "tags"))
        .transpose()?
        .unwrap_or(&[]);
    ensure!(tags.iter().all(Value::is_string), "Invalid entry tags");
    let allocations = row
        .get("allocations")
        .map(|_| array(row, "allocations"))
        .transpose()?
        .unwrap_or(&[]);
    let mut normalized_allocations = Vec::with_capacity(allocations.len().min(MAX_ALLOCATION_PARTS));
    if !allocations.is_empty() {
        ensure!(
            kind == "EXPENSE" && (2..=MAX_ALLOCATION_PARTS).contains(&allocations.len()),
            "Invalid entry allocations"
        );
        let mut sum = 0;
        for allocation in allocations {
            let category = nonblank(allocation, "category")?;
            let part = amount(allocation, "amount", 1)?;
            sum += part;
            normalized_allocations.push(json!({"category": category, "amount": part}));
        }
        ensure!(sum == total, "Entry allocations must add up to the amount");
    }
    let pending = row
        .get("pending")
        .map(|pending| pending.as_bool().context("Invalid pending status"))
        .transpose()?
        .unwrap_or(false);
    let conflict = match write {
        EntryWrite::Save => " ON CONFLICT(id) DO UPDATE SET amount = excluded.amount,
            type = excluded.type, at = excluded.at, category = excluded.category, tags = excluded.tags,
            note = excluded.note, source = excluded.source, pending = excluded.pending,
            fingerprint = excluded.fingerprint, allocations = excluded.allocations",
        EntryWrite::Import => " ON CONFLICT DO NOTHING",
        EntryWrite::Restore => "",
    };
    let fields = match write {
        EntryWrite::Restore => (
            nonblank(row, "id")?.to_owned(),
            text(row, "category")?,
            text(row, "note")?,
            text(row, "source")?,
        ),
        _ => (
            id(row)?,
            optional_text(row, "category")?.unwrap_or("Chưa phân loại"),
            optional_text(row, "note")?.unwrap_or(""),
            optional_text(row, "source")?.unwrap_or("Nhập tay"),
        ),
    };
    db.execute(&format!("INSERT INTO entries (id,amount,type,at,category,tags,note,source,pending,fingerprint,allocations)
        VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11){conflict}"),
        params![fields.0, total, kind, at, fields.1, serde_json::to_string(tags)?, fields.2, fields.3, pending,
            optional_text(row, "fingerprint")?, serde_json::to_string(&normalized_allocations)?])?;
    Ok(())
}

fn save_label(db: &Connection, row: &Value) -> Result<()> {
    let group = text(row, "group")?;
    ensure!(matches!(group, "category" | "tag"), "Invalid label group");
    db.execute(
        "INSERT INTO labels (`group`, name) VALUES (?1, ?2) ON CONFLICT DO NOTHING",
        params![group, nonblank(row, "name")?],
    )?;
    Ok(())
}

fn save_assets(db: &Connection, row: &Value) -> Result<()> {
    db.execute(
        "INSERT INTO opening_assets (id, bank, cash) VALUES (1, ?1, ?2)
        ON CONFLICT(id) DO UPDATE SET bank = excluded.bank, cash = excluded.cash",
        params![amount(row, "bank", 0)?, amount(row, "cash", 0)?],
    )?;
    Ok(())
}

fn save_budget(db: &Connection, row: &Value) -> Result<()> {
    let category = nonblank(row, "category")?;
    let amount = amount(row, "amount", 1)?;
    let changed = if let Some(original) = optional_text(row, "originalCategory")? {
        db.execute(
            "UPDATE OR IGNORE budgets SET category = ?1, amount = ?2 WHERE category = ?3",
            params![category, amount, original],
        )?
    } else if row.get("originalCategory").is_some() {
        db.execute(
            "INSERT OR IGNORE INTO budgets (category, amount) VALUES (?1, ?2)",
            params![category, amount],
        )?
    } else {
        db.execute(
            "INSERT INTO budgets (category, amount) VALUES (?1, ?2)
             ON CONFLICT(category) DO UPDATE SET amount = excluded.amount",
            params![category, amount],
        )?
    };
    ensure!(changed == 1, "Danh mục ngân sách bị trùng hoặc ngân sách gốc đã bị xóa");
    Ok(())
}

fn normalized_keyword(value: &str) -> Result<String> {
    let folded: String = value
        .trim()
        .to_lowercase()
        .nfd()
        .filter(|character| !is_combining_mark(*character))
        .map(|character| if character == 'đ' { 'd' } else { character })
        .collect();
    ensure!(!folded.trim().is_empty(), "Từ khóa không được để trống");
    Ok(folded)
}

fn rule_keyword(row: &Value) -> Result<String> {
    normalized_keyword(text(row, "keyword")?)
}

fn save_rule(db: &Connection, row: &Value) -> Result<()> {
    let keyword = rule_keyword(row)?;
    let category = nonblank(row, "category")?;
    let changed = if let Some(original) = optional_text(row, "originalKeyword")? {
        db.execute(
            "UPDATE OR IGNORE category_rules SET keyword = ?1, category = ?2 WHERE keyword = ?3",
            params![keyword, category, normalized_keyword(original)?],
        )?
    } else if row.get("originalKeyword").is_some() {
        db.execute(
            "INSERT OR IGNORE INTO category_rules (keyword, category) VALUES (?1, ?2)",
            params![keyword, category],
        )?
    } else {
        db.execute(
            "INSERT INTO category_rules (keyword, category) VALUES (?1, ?2)
             ON CONFLICT(keyword) DO UPDATE SET category = excluded.category",
            params![keyword, category],
        )?
    };
    ensure!(changed == 1, "Từ khóa bị trùng hoặc quy tắc gốc đã bị xóa");
    Ok(())
}

fn save_goal(db: &Connection, row: &Value) -> Result<()> {
    let due = optional_text(row, "due")?
        .map(|due| date(due, 1, 9999))
        .transpose()?
        .map(|due| due.to_string());
    db.execute("INSERT INTO savings_goals (id, name, target, saved, due) VALUES (?1, ?2, ?3, ?4, ?5)
        ON CONFLICT(id) DO UPDATE SET name = excluded.name, target = excluded.target, saved = excluded.saved, due = excluded.due",
        params![id(row)?, nonblank(row, "name")?, amount(row, "target", 1)?, amount(row, "saved", 0)?, due])?;
    Ok(())
}

fn save_bill(db: &Connection, row: &Value) -> Result<()> {
    let cadence = text(row, "cadence")?;
    ensure!(
        matches!(cadence, "WEEKLY" | "MONTHLY" | "YEARLY"),
        "Invalid bill cadence"
    );
    let anchor = integer(row, "anchorDay")?;
    ensure!((1..=31).contains(&anchor), "Invalid bill anchor day");
    let due = date(text(row, "date")?, 2000, 2199)?.to_string();
    let bill_id = optional_text(row, "id")?
        .map(str::to_owned)
        .unwrap_or_else(|| Uuid::new_v4().to_string());
    let anchor = db
        .query_row(
            "SELECT anchorDay FROM recurring_bills WHERE id = ?1 AND nextDate = ?2 AND cadence = ?3",
            params![bill_id, due, cadence],
            |row| row.get::<_, i64>(0),
        )
        .optional()?
        .unwrap_or(anchor);
    db.execute("INSERT INTO recurring_bills (id, name, amount, category, cadence, nextDate, anchorDay)
        VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)
        ON CONFLICT(id) DO UPDATE SET name = excluded.name, amount = excluded.amount,
        category = excluded.category, cadence = excluded.cadence, nextDate = excluded.nextDate, anchorDay = excluded.anchorDay",
        params![bill_id, text(row, "name")?, amount(row, "amount", 1)?, text(row, "category")?, cadence, due, anchor])?;
    Ok(())
}

fn date(value: &str, minimum: i32, maximum: i32) -> Result<NaiveDate> {
    let parsed = NaiveDate::parse_from_str(value, "%Y-%m-%d").context("Invalid calendar date")?;
    ensure!(
        (minimum..=maximum).contains(&parsed.year()) && parsed.to_string() == value,
        "Invalid calendar date"
    );
    Ok(parsed)
}

fn vietnam() -> FixedOffset {
    FixedOffset::east_opt(7 * 3600).expect("UTC+07:00 is a valid offset")
}

fn action_date(args: &Value) -> Result<NaiveDate> {
    optional_text(args, "date")?
        .map(|day| date(day, 1, 9999))
        .transpose()
        .map(|day| day.unwrap_or_else(|| Utc::now().with_timezone(&vietnam()).date_naive()))
}

fn materialize_bills(db: &Connection, day: NaiveDate) -> Result<usize> {
    let mut count = 0;
    for bill in objects(db, BILL_SELECT)? {
        let id = text(&bill, "id")?;
        let original = text(&bill, "date")?;
        let mut due = date(original, 1, 9999)?;
        let cadence = text(&bill, "cadence")?;
        let anchor = u32::try_from(integer(&bill, "anchorDay")?)?;
        while due <= day {
            let at = vietnam()
                .from_local_datetime(&due.and_hms_opt(0, 0, 0).context("Invalid bill time")?)
                .single()
                .context("Invalid bill time")?
                .timestamp_millis();
            let key = format!("bill:{id}:{due}");
            insert_entry(
                db,
                &json!({"id": key, "amount": bill["amount"], "type": "EXPENSE", "at": at,
                "category": bill["category"], "note": bill["name"], "source": "Định kỳ", "pending": true,
                "fingerprint": key}),
                EntryWrite::Import,
            )?;
            count += usize::from(db.changes() != 0);
            due = advance_bill(due, cadence, anchor)?;
        }
        let next = due.to_string();
        if next != original {
            db.execute(
                "UPDATE recurring_bills SET nextDate = ?1 WHERE id = ?2",
                params![next, id],
            )?;
        }
    }
    Ok(count)
}

fn advance_bill(due: NaiveDate, cadence: &str, anchor: u32) -> Result<NaiveDate> {
    if cadence == "WEEKLY" {
        return due
            .checked_add_days(Days::new(7))
            .context("Bill date is out of range");
    }
    let months = match cadence {
        "MONTHLY" => 1,
        "YEARLY" => 12,
        _ => bail!("Invalid bill cadence"),
    };
    let next = due
        .with_day(1)
        .and_then(|first| first.checked_add_months(Months::new(months)))
        .context("Bill date is out of range")?;
    let last = next
        .checked_add_months(Months::new(1))
        .and_then(|first| first.pred_opt())
        .context("Bill date is out of range")?;
    next.with_day(anchor.min(last.day()))
        .context("Invalid bill anchor day")
}

fn restore(db: &Connection, backup: &Value) -> Result<()> {
    let version = integer(backup, "version")?;
    ensure!(
        text(backup, "format")? == BACKUP_FORMAT && (1..=2).contains(&version),
        "Unsupported expense backup"
    );
    db.execute_batch("DELETE FROM entries; DELETE FROM labels; DELETE FROM opening_assets;
        DELETE FROM budgets; DELETE FROM recurring_bills; DELETE FROM category_rules; DELETE FROM savings_goals;")?;
    for row in array(backup, "entries")? {
        array(row, "tags")?;
        ensure!(row["pending"].is_boolean(), "Invalid pending status");
        if version >= 2 {
            array(row, "allocations")?;
            insert_entry(db, row, EntryWrite::Restore)?;
        } else {
            let mut row = row.clone();
            row["allocations"] = json!([]);
            insert_entry(db, &row, EntryWrite::Restore)?;
        }
    }
    restore_rows(
        db,
        array(backup, "labels")?,
        |row| Ok((text(row, "group")?, text(row, "name")?)),
        save_label,
    )?;
    if !backup["assets"].is_null() {
        save_assets(db, &backup["assets"])?;
    }
    restore_rows(
        db,
        array(backup, "budgets")?,
        |row| Ok(text(row, "category")?.to_owned()),
        save_budget,
    )?;
    restore_rows(
        db,
        array(backup, "bills")?,
        |row| text(row, "id"),
        save_bill,
    )?;
    if version >= 2 {
        restore_rows(db, array(backup, "rules")?, rule_keyword, save_rule)?;
        restore_rows(
            db,
            array(backup, "goals")?,
            |row| Ok(nonblank(row, "id")?.to_owned()),
            save_goal,
        )?;
    }
    Ok(())
}

fn restore_rows<'a, K: Eq + std::hash::Hash>(
    db: &Connection,
    rows: &'a [Value],
    key: impl Fn(&'a Value) -> Result<K>,
    save: impl Fn(&Connection, &Value) -> Result<()>,
) -> Result<()> {
    let mut seen = HashSet::new();
    for row in rows {
        ensure!(seen.insert(key(row)?), "Duplicate item in expense backup");
        save(db, row)?;
    }
    Ok(())
}

#[cfg(test)]
#[path = "store_tests.rs"]
mod tests;
