use super::Store;
use rusqlite::Connection;
use serde_json::{json, Value};
use std::path::PathBuf;
use uuid::Uuid;

struct TestDatabase(PathBuf);

impl TestDatabase {
    fn new() -> Self {
        Self(std::env::temp_dir().join(format!("expense-store-{}.db", Uuid::new_v4())))
    }
}

impl Drop for TestDatabase {
    fn drop(&mut self) {
        let _ = std::fs::remove_file(&self.0);
    }
}

#[test]
fn upgrades_each_room_schema_without_losing_rows() -> anyhow::Result<()> {
    let schemas = [
        include_str!("../../../app/schemas/vn.namtran.chitieu.ExpenseDatabase/1.json"),
        include_str!("../../../app/schemas/vn.namtran.chitieu.ExpenseDatabase/2.json"),
        include_str!("../../../app/schemas/vn.namtran.chitieu.ExpenseDatabase/3.json"),
        include_str!("../../../app/schemas/vn.namtran.chitieu.ExpenseDatabase/4.json"),
    ];
    for schema in schemas {
        let fixture = TestDatabase::new();
        let room = Connection::open(&fixture.0)?;
        let schema: Value = serde_json::from_str(schema)?;
        let version = schema["database"]["version"].as_i64().unwrap();
        for table in schema["database"]["entities"].as_array().unwrap() {
            let name = table["tableName"].as_str().unwrap();
            let create = |object: &Value| {
                room.execute_batch(
                    &object["createSql"]
                        .as_str()
                        .unwrap()
                        .replace("${TABLE_NAME}", name),
                )
            };
            create(table)?;
            for index in table["indices"].as_array().into_iter().flatten() {
                create(index)?;
            }
        }
        for query in schema["database"]["setupQueries"].as_array().unwrap() {
            room.execute_batch(query.as_str().unwrap())?;
        }
        room.pragma_update(None, "user_version", version)?;
        room.execute_batch("INSERT INTO entries (id,amount,type,at,category,tags,note,source,pending,fingerprint)
            VALUES ('legacy',5,'EXPENSE',1,'Ăn uống','[\"trưa\"]','legacy note','Nhập tay',1,'unique');
            INSERT INTO labels VALUES ('tag','trưa');")?;
        if version >= 2 {
            room.execute_batch("INSERT INTO opening_assets VALUES (1,30,20);")?;
        }
        if version >= 3 {
            room.execute_batch("INSERT INTO budgets VALUES ('Ăn uống',50);
                INSERT INTO recurring_bills VALUES ('bill','Nước',100,'Ăn uống','WEEKLY','2027-01-01',1);")?;
        }
        if version >= 4 {
            room.execute_batch("UPDATE entries SET allocations = '[{\"category\":\"Ăn uống\",\"amount\":2},{\"category\":\"Đi lại\",\"amount\":3}]';
                INSERT INTO category_rules VALUES ('nuoc','Ăn uống');
                INSERT INTO savings_goals VALUES ('goal','Savings',100,50,NULL);")?;
        }
        drop(room);

        let store = Store::open(&fixture.0)?;
        let contents = store.snapshot()?;
        assert_eq!(contents["entries"][0]["id"], "legacy");
        assert_eq!(contents["entries"][0]["tags"], json!(["trưa"]));
        assert_eq!(contents["entries"][0]["pending"], true);
        assert_eq!(
            contents["entries"][0]["allocations"]
                .as_array()
                .unwrap()
                .len(),
            if version == 4 { 2 } else { 0 }
        );
        assert_eq!(contents["labels"][0]["name"], "trưa");
        assert_eq!(
            contents["assets"]["bank"],
            if version >= 2 { json!(30) } else { Value::Null }
        );
        assert_eq!(
            contents["budgets"][0]["amount"],
            if version >= 3 { json!(50) } else { Value::Null }
        );
        assert_eq!(
            contents["bills"][0]["date"],
            if version >= 3 {
                json!("2027-01-01")
            } else {
                Value::Null
            }
        );
        assert_eq!(
            contents["rules"][0]["category"],
            if version == 4 {
                json!("Ăn uống")
            } else {
                Value::Null
            }
        );
        assert_eq!(
            contents["goals"][0]["target"],
            if version == 4 {
                json!(100)
            } else {
                Value::Null
            }
        );
        let room = Connection::open(&fixture.0)?;
        assert_eq!(
            room.pragma_query_value(None, "user_version", |row| row.get::<_, i64>(0))?,
            4
        );
        let hash: String = room.query_row(
            "SELECT identity_hash FROM room_master_table WHERE id = 42",
            [],
            |row| row.get(0),
        )?;
        assert_eq!(hash, "e3870d2c470c89c48a984c5d851390bf");
    }
    Ok(())
}

#[test]
fn failed_restore_keeps_the_previous_snapshot() -> anyhow::Result<()> {
    let file = TestDatabase::new();
    let mut store = Store::open(&file.0)?;
    store.action("save_entry", &entry("original", "existing"))?;
    store.action("save_label", &json!({"group":"tag", "name":"Original"}))?;
    let original = store.snapshot()?;
    let mut changed = original.clone();
    changed["entries"] = json!([entry("one", "same"), entry("two", "same")]);
    assert!(store.action("restore", &changed).is_err());
    drop(store);
    assert_eq!(Store::open(&file.0)?.snapshot()?, original);
    Ok(())
}

#[test]
fn legacy_version_two_bills_keep_their_ids_when_restored() -> anyhow::Result<()> {
    let file = TestDatabase::new();
    let mut store = Store::open(&file.0)?;
    store.set_setting("themeColor", "#356F57")?;
    let bill = json!({"id":"", "name":"Legacy bill", "amount":100, "category":"Hóa đơn",
        "cadence":"MONTHLY", "date":"2026-12-01", "anchorDay":1});
    let mut backup = store.snapshot()?;
    backup["bills"] = json!([bill]);
    store.action("restore", &backup)?;
    assert_eq!(store.snapshot()?, backup);
    assert_eq!(store.setting("themeColor")?.as_deref(), Some("#356F57"));
    Ok(())
}

#[test]
fn version_one_backup_can_be_restored_with_no_allocations() -> anyhow::Result<()> {
    let file = TestDatabase::new();
    let mut store = Store::open(&file.0)?;
    let mut transaction = entry("old", "unique");
    transaction.as_object_mut().unwrap().remove("allocations");
    store.action(
        "restore",
        &json!({"format":"quan-ly-chi-tieu", "version":1,
        "entries":[transaction], "labels":[], "assets":null, "budgets":[], "bills":[]}),
    )?;
    let restored = store.snapshot()?;
    assert_eq!(restored["version"], 2);
    assert_eq!(restored["entries"][0]["id"], "old");
    assert_eq!(restored["entries"][0]["allocations"], json!([]));
    Ok(())
}

#[test]
fn batch_import_ignores_fingerprints_and_rolls_back_invalid_items() -> anyhow::Result<()> {
    let file = TestDatabase::new();
    let mut store = Store::open(&file.0)?;
    store.action(
        "insert_entries",
        &json!({"entries":[entry("first", "same"), entry("second", "same")]}),
    )?;
    let original = store.snapshot()?;
    assert_eq!(original["entries"].as_array().unwrap().len(), 1);
    assert_eq!(original["entries"][0]["id"], "first");
    assert!(store
        .action(
            "insert_entries",
            &json!({"entries":[entry("third", "new"), {}]})
        )
        .is_err());
    assert_eq!(store.snapshot()?, original);
    Ok(())
}

#[test]
fn recurring_bills_clamp_short_months_and_keep_the_anchor_day() -> anyhow::Result<()> {
    let file = TestDatabase::new();
    let mut store = Store::open(&file.0)?;
    store.action("save_bill", &json!({"id":"rent", "name":"Rent", "amount":100, "category":"Housing", "cadence":"MONTHLY", "date":"2024-01-31", "anchorDay":31}))?;
    let day = "2024-02-29".parse()?;
    assert_eq!(super::materialize_bills(&store.db, day)?, 2);
    assert_eq!(super::materialize_bills(&store.db, day)?, 0);
    let contents = store.snapshot()?;
    assert_eq!(contents["bills"][0]["date"], "2024-03-31");
    assert_eq!(contents["entries"].as_array().unwrap().len(), 2);
    assert_eq!(contents["entries"][0]["id"], "bill:rent:2024-02-29");
    assert_eq!(contents["entries"][0]["pending"], true);
    Ok(())
}

fn entry(id: &str, fingerprint: &str) -> Value {
    json!({"id": id, "amount": 10, "type":"EXPENSE", "at":1, "category":"Ăn uống",
        "tags":[], "note":"", "source":"Nhập tay", "pending":false, "fingerprint":fingerprint,
        "allocations":[]})
}

#[test]
fn paying_a_bill_only_confirms_an_existing_occurrence() -> anyhow::Result<()> {
    let file = TestDatabase::new();
    let mut store = Store::open(&file.0)?;
    for (id, date) in [("rent", "2024-01-31"), ("internet", "2024-02-15")] {
        store.action("save_bill", &json!({"id":id,"name":id,"amount":100,"category":"Nhà ở",
            "cadence":"MONTHLY","date":date,"anchorDay":date[8..].parse::<u32>()?}))?;
    }
    assert_eq!(super::materialize_bills(&store.db, "2024-01-31".parse()?)?, 1);
    let before = store.snapshot()?;
    assert!(store.action("pay_bill", &json!({"id":"rent","date":"2024-02-29"})).is_err());
    assert_eq!(store.snapshot()?, before);
    store.action("pay_bill", &json!({"id":"rent","date":"2024-01-31"}))?;
    let paid = store.snapshot()?;
    assert_eq!(paid["bills"], before["bills"]);
    assert_eq!(paid["entries"].as_array().unwrap().len(), 1);
    assert_eq!(paid["entries"][0]["pending"], false);
    assert!(store.action("pay_bill", &json!({"id":"rent","date":"2024-01-31"})).is_err());
    Ok(())
}

#[test]
fn editing_bill_metadata_preserves_the_anchor_after_february() -> anyhow::Result<()> {
    let file = TestDatabase::new();
    let mut store = Store::open(&file.0)?;
    store.action("save_bill", &json!({"id":"rent","name":"Rent","amount":100,"category":"Nhà ở",
        "cadence":"MONTHLY","date":"2024-01-31","anchorDay":31}))?;
    super::materialize_bills(&store.db, "2024-01-31".parse()?)?;
    store.action("save_bill", &json!({"id":"rent","name":"Rent updated","amount":100,
        "category":"Nhà ở","cadence":"MONTHLY","date":"2024-02-29","anchorDay":29}))?;
    super::materialize_bills(&store.db, "2024-02-29".parse()?)?;
    assert_eq!(store.snapshot()?["bills"][0]["date"], "2024-03-31");
    Ok(())
}

#[test]
fn confirming_a_review_batch_updates_only_the_supplied_pending_ids() -> anyhow::Result<()> {
    let file = TestDatabase::new();
    let mut store = Store::open(&file.0)?;
    for id in ["visible", "hidden", "added_later"] {
        let mut row = entry(id, id);
        row["pending"] = json!(true);
        store.action("insert_entries", &json!({"entries":[row]}))?;
    }
    store.action("confirm_selected", &json!({"ids":["visible"]}))?;
    for item in store.snapshot()?["entries"].as_array().unwrap() {
        assert_eq!(item["pending"], item["id"] != "visible");
    }
    Ok(())
}

#[test]
fn renaming_budget_or_rule_rejects_collisions_and_moves_the_old_key() -> anyhow::Result<()> {
    let file = TestDatabase::new();
    let mut store = Store::open(&file.0)?;
    for name in ["one", "two"] {
        store.action("save_budget", &json!({"category":name,"amount":100}))?;
        store.action("save_rule", &json!({"keyword":name,"category":name}))?;
    }
    let before = store.snapshot()?;
    assert!(store.action("save_budget", &json!({"originalCategory":"one","category":"two","amount":300})).is_err());
    assert!(store.action("save_rule", &json!({"originalKeyword":"one","keyword":"two","category":"new"})).is_err());
    assert_eq!(store.snapshot()?, before);
    store.action("save_budget", &json!({"originalCategory":"one","category":"three","amount":300}))?;
    store.action("save_rule", &json!({"originalKeyword":"one","keyword":"three","category":"new"}))?;
    let after = store.snapshot()?;
    for (group, key) in [("budgets","category"), ("rules","keyword")] {
        let rows = after[group].as_array().unwrap();
        assert_eq!(rows.len(), 2);
        assert!(rows.iter().any(|row| row[key] == "three"));
        assert!(rows.iter().all(|row| row[key] != "one"));
    }
    Ok(())
}

#[test]
fn allocations_validation_matches_database_bounds() {
    for (count, allowed) in [(1, false), (2, true), (12, true), (13, false)] {
        let parts: Vec<_> = (0..count).map(|_| json!({"category":"Khác","amount":1})).collect();
        assert_eq!(crate::finance::allocations_valid(count, "EXPENSE", &json!(parts)), allowed);
    }
}

#[test]
fn legacy_preferences_fill_missing_values_without_overwriting_user_choices() -> anyhow::Result<()> {
    let file = TestDatabase::new();
    let mut activity = Store::open(&file.0)?;
    let mut receiver = Store::open(&file.0)?;
    receiver.import_preferences(&[("floating".into(), "false".into())])?;
    assert_eq!(activity.setting("floating")?.as_deref(), Some("false"));

    activity.set_setting("floating", "true")?;
    receiver.import_preferences(&[
        ("floating".into(), "false".into()),
        ("bankMb".into(), "true".into()),
    ])?;
    assert_eq!(receiver.setting("floating")?.as_deref(), Some("true"));
    assert_eq!(activity.setting("bankMb")?.as_deref(), Some("true"));
    Ok(())
}

#[test]
fn only_unreviewed_income_and_expense_keep_the_review_alert() -> anyhow::Result<()> {
    let file = TestDatabase::new();
    let mut store = Store::open(&file.0)?;
    assert!(!store.has_entries_for_review()?);
    let mut transfer = entry("transfer", "transfer");
    transfer["type"] = json!("TRANSFER");
    transfer["pending"] = json!(true);
    store.action("insert_entries", &json!({"entries":[transfer]}))?;
    assert!(!store.has_entries_for_review()?);

    let mut income = entry("income", "income");
    income["type"] = json!("INCOME");
    income["pending"] = json!(true);
    let mut expense = entry("expense", "expense");
    expense["pending"] = json!(true);
    store.action("insert_entries", &json!({"entries":[income, expense]}))?;
    assert!(store.has_entries_for_review()?);
    store.action("confirm_entry", &json!({"id":"income"}))?;
    assert!(store.has_entries_for_review()?);
    store.action("delete_entry", &json!({"id":"expense"}))?;
    assert!(!store.has_entries_for_review()?);
    Ok(())
}
