mod finance;
mod store;
#[cfg(feature = "ui")]
mod controller;
#[cfg(feature = "ui")]
mod platform;

#[cfg(test)]
mod tests {
    #[test]
    fn preserves_vietnam_month_boundary() {
        assert_eq!(super::finance::day(1796317200000), "2026-12-04");
    }

    #[test]
    fn reconciles_existing_statement_rows_and_skips_opposite_sign() {
        use serde_json::json;
        let csv="Ngày GD;Loại;Số tiền;Diễn giải\n04/12/2026;Chi;-75000;Xe buýt\n04/12/2026;Chi;+75000;Dòng sai";
        let first=super::finance::statement(csv,&json!({})).unwrap();
        assert_eq!(first.entries.len(),1);
        assert_eq!(first.skipped,1);
        let again=super::finance::statement(csv,&json!({"entries":first.entries})).unwrap();
        assert!(again.entries.is_empty());
        assert_eq!(again.duplicates,1);
    }

    #[test]
    fn accepts_vietnamese_receipts_and_rejects_sensitive_notifications() {
        use serde_json::json;
        let snapshot=json!({});
        let credit = super::finance::bank_entry("com.VCB", "credit", 2, "VCB", &["Biến động số dư: +250.000 đ. Số dư 900.000 đ"], &snapshot).unwrap();
        assert_eq!(credit["amount"], 250000);
        assert!(super::finance::bank_entry("com.VCB", "offer", 2, "Hoàn tiền lên đến 250.000 đ", &["Giao dịch +250.000 VND"], &snapshot).is_none());
        let entry=super::finance::bank_entry("com.mbmobile","a",1,"Thông báo",&["Bạn vừa nhận 250.000 VND. Số dư 900.000 VND"],&snapshot).unwrap();
        assert_eq!(entry["amount"],250000);
        assert_eq!(entry["type"],"INCOME");
        let parts = ["Có cập nhật tài khoản", "Giao dịch +250.000 VND", "Số dư 900.000 VND"];
        let matched = super::finance::bank_entry("com.mbmobile", "same", 3, "MB", &parts, &snapshot).unwrap();
        let replay = super::finance::bank_entry("com.mbmobile", "same", 3, "MB", &parts[1..], &snapshot).unwrap();
        assert_eq!(matched["fingerprint"], replay["fingerprint"]);
        assert!(super::finance::bank_entry("com.mbmobile", "ambiguous", 4, "MB",
            &["Giao dịch +250.000 VND", "Giao dịch -250.000 VND"], &snapshot).is_none());
        assert!(super::finance::bank_entry("com.mbmobile","b",1,"OTP giao dịch",&["Giao dịch +250.000 VND"],&snapshot).is_none());
    }
    #[test]
    fn imports_income_without_confusing_it_with_the_available_balance() {
        use serde_json::json;
        let snapshot = json!({});
        for body in [
            "Biến động số dư: +27.861 VND. Số dư hiện tại: +900.000 VND.",
            "Tiền vào: 27.861 đ. Số dư hiện tại: +900.000 đ.",
            "Ghi có: 27.861 VND.",
        ] {
            let entry = super::finance::bank_entry(
                "com.VCB", "receipt", 2, "Thông báo tài khoản", &[body], &snapshot,
            )
            .unwrap_or_else(|| panic!("transaction was skipped: {body}"));
            assert_eq!(entry["type"], "INCOME");
            assert_eq!(entry["amount"], 27_861);
        }
        for body in [
            "Biến động số dư: +27.861 VND. Giao dịch +50.000 VND. Số dư: +900.000 VND.",
            "Biến động số dư: Số dư hiện tại: +900.000 VND.",
            "Tiền vào: -27.861 VND.",
            "Ghi có: 27.861 VND. Đang xử lý.",
        ] {
            assert!(super::finance::bank_entry(
                "com.VCB", "ignored", 2, "Thông báo tài khoản", &[body], &snapshot,
            )
            .is_none(), "unexpected transaction: {body}");
        }
    }

    #[test]
    fn budget_alerts_follow_confirmed_split_expenses_and_month() {
        use serde_json::json;
        let now = super::finance::at("2026-12-09").unwrap();
        let previous = super::finance::at("2026-11-30").unwrap();
        let mut snapshot = json!({
            "budgets":[{"category":"Ăn uống","amount":100000}],
            "entries":[
                {"type":"EXPENSE","category":"Khác","amount":100000,"at":now,
                 "allocations":[{"category":"Ăn uống","amount":80000},{"category":"Khác","amount":20000}]},
                {"type":"EXPENSE","category":"Ăn uống","amount":50000,"at":now,"pending":true},
                {"type":"EXPENSE","category":"Ăn uống","amount":80000,"at":previous}
            ]
        });
        let alerts = super::finance::budget_alerts(&snapshot, "2026-12");
        assert_eq!(alerts, vec![("Ăn uống", 80)]);
        snapshot["entries"][1]["pending"] = json!(false);
        assert_eq!(super::finance::budget_alerts(&snapshot, "2026-12"), vec![("Ăn uống", 100)]);
        assert!(super::finance::budget_alerts(&snapshot, "2027-01").is_empty());
    }
}
