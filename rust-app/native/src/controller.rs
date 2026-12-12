use crate::{
    finance::{self as f, fld, money, num, pending, rows},
    platform,
    store::Store,
};
use anyhow::{anyhow, bail, Context, Result};
use serde_json::{json, Value};
use slint::{Color, ComponentHandle, Model, ModelRc, SharedString, VecModel};
use std::{cell::RefCell, collections::HashMap, path::Path, rc::Rc};

slint::include_modules!();

thread_local! {
    static ACTIVE: RefCell<Option<(slint::Weak<ExpenseWindow>, Rc<RefCell<App>>)>> = const { RefCell::new(None) };
}

struct App {
    store: Store,
    snapshot: Value,
    page: String,
    history: Vec<String>,
    fields: HashMap<String, String>,
    query: String,
    status: String,
    entry_filter: String,
    filters: HashMap<String, String>,
    history_filters_open: bool,
    report_filter: String,
    period: String,
    report_anchor: chrono::NaiveDate,
    report_category: Option<String>,
    report_dates: Option<(chrono::NaiveDate, chrono::NaiveDate)>,
    preview: Option<f::Preview>,
    preview_selection: std::collections::HashSet<String>,
    pending_selection: std::collections::HashSet<String>,
    editor_model: RefCell<Option<Rc<VecModel<Control>>>>,
}

fn line(id: &str, title: &str, detail: &str, amount: &str) -> Line {
    Line {
        id: id.into(),
        title: title.into(),
        detail: detail.into(),
        amount: amount.into(),
        accent: Color::from_rgb_u8(71, 113, 96),
        icon: SharedString::default(),
        pending: false,
        progress: 0.0,
    }
}

fn lines(values: Vec<Line>) -> ModelRc<Line> {
    ModelRc::from(Rc::new(VecModel::from(values)))
}
fn controls(values: Vec<Control>) -> ModelRc<Control> {
    ModelRc::from(Rc::new(VecModel::from(values)))
}

pub fn run(path: &Path) -> Result<()> {
    let ui = ExpenseWindow::new()?;
    let mut store = Store::open(path)?;
    platform::migrate_legacy_preferences(&mut store)?;
    let due = store.materialize_due_bills()?;
    platform::bill_notice(&store, due);
    let snapshot = store.snapshot()?;
    let app = Rc::new(RefCell::new(App {
        store,
        snapshot,
        page: "overview".into(),
        history: Vec::new(),
        fields: HashMap::new(),
        query: String::new(),
        status: String::new(),
        entry_filter: "ALL".into(),
        filters: HashMap::new(),
        history_filters_open: false,
        report_filter: "EXPENSE".into(),
        period: "month".into(),
        report_anchor: local_today(),
        report_category: None,
        report_dates: None,
        preview: None,
        preview_selection: Default::default(),
        pending_selection: Default::default(),
        editor_model: RefCell::new(None),
    }));
    ACTIVE.with(|active| *active.borrow_mut() = Some((ui.as_weak(), app.clone())));
    ui.on_navigate(|target| {
        update(|app| {
            app.navigate(target.as_str());
            Ok(())
        })
    });
    ui.on_invoke(|target| update(|app| app.invoke(target.as_str())));
    ui.on_item_action(|target| update(|app| app.item(target.as_str())));
    ui.on_field_change(|key, value| {
        ACTIVE.with(|active| {
            if let Some((ui, app)) = active.borrow().as_ref() {
                let mut app = app.borrow_mut();
                app.field(key.as_str(), value.as_str());
                if let Some(ui) = ui.upgrade() {
                    if app.page == "editor" {
                        app.render_editor(&ui);
                    }
                    if app.page == "appearance" && key == "color" {
                        ui.set_modal_apply_enabled(theme_hex(value.as_str()).is_some());
                    }
                }
            }
        })
    });
    ui.on_search_change(|query| {
        ACTIVE.with(|active| {
            if let Some((ui, app)) = active.borrow().as_ref() {
                let mut app = app.borrow_mut();
                app.query = query.into();
                if let Some(ui) = ui.upgrade() {
                    ui.set_query(app.query.as_str().into());
                    ui.set_items(lines(app.entry_rows()));
                }
            }
        })
    });
    refresh(true);
    slint::Timer::single_shot(std::time::Duration::ZERO, platform::document_ui_ready);
    ui.run()?;
    ACTIVE.with(|active| *active.borrow_mut() = None);
    Ok(())
}

fn update(operation: impl FnOnce(&mut App) -> Result<()>) {
    ACTIVE.with(|active| {
        if let Some((ui, app)) = active.borrow().as_ref() {
            let mut app = app.borrow_mut();
            if let Err(err) = operation(&mut app) {
                app.status = format!("Không thể hoàn tất. {err}");
            }
            if let Some(ui) = ui.upgrade() {
                app.render(&ui);
            }
        }
    });
}

pub fn back() {
    update(|app| {
        app.navigate("back");
        Ok(())
    });
}

pub fn refresh(resume: bool) {
    update(|app| {
        app.snapshot = app.store.snapshot()?;
        platform::reconcile_alerts(&app.store);
        if resume {
            let action = platform::launch_action();
            match action.rsplit('.').next() {
                Some("REVIEW_PENDING" | "REVIEW_CATEGORY" | "BILLS_DUE") => {
                    app.query.clear();
                    app.navigate("pending");
                }
                Some("BUDGET_ALERT") => {
                    app.navigate("overview");
                    app.navigate("budgets");
                }
                _ => {}
            }
        }
        platform::schedule(&app.snapshot);
        Ok(())
    });
}

pub fn document(request: i32, bytes: Vec<u8>, error: String) {
    update(move |app| {
        if !error.is_empty() {
            bail!("{error}");
        }
        match request {
            1 => {
                let text = String::from_utf8(bytes)?;
                app.preview = Some(f::statement(&text, &app.snapshot)?);
                app.preview_selection = app
                    .preview
                    .as_ref()
                    .unwrap()
                    .entries
                    .iter()
                    .filter(|r| !r["possibleDuplicate"].as_bool().unwrap_or(false))
                    .map(|r| fld(r, "id").to_owned())
                    .collect();
                app.navigate("preview");
            }
            2 => {
                let backup: Value = serde_json::from_slice(&bytes)?;
                app.fields.insert("backup-data".into(), backup.to_string());
                app.open("restore");
            }
            3 | 4 => app.status = "Đã lưu tệp".into(),
            _ => {}
        }
        Ok(())
    });
}

impl App {
    fn navigate(&mut self, target: &str) {
        self.status.clear();
        if target == "back" {
            self.page = self.history.pop().unwrap_or_else(|| "overview".into());
            self.fields.clear();
        } else {
            self.fields.clear();
            if matches!(target, "overview" | "entries" | "reports" | "settings") {
                self.history.clear();
            } else {
                self.history.push(self.page.clone());
            }
            self.page = target.into();
        }
    }

    fn open(&mut self, target: &str) {
        self.history.push(self.page.clone());
        self.page = target.into();
        self.status.clear();
    }

    fn require_bank_access(&mut self) -> bool {
        if !platform::has_access() {
            self.status = "Cấp quyền đọc thông báo rồi quay lại.".into();
            platform::notification_access();
            return false;
        }
        if !platform::has_background_access() {
            self.status = "Chọn Quản lý chi tiêu và đặt Không tối ưu pin.".into();
            platform::background_access();
            return false;
        }
        true
    }

    fn bank_permission_actions(&self, options: &mut Vec<Line>) {
        let notifications = platform::has_access();
        let background = platform::has_background_access();
        for (id, title, detail, granted) in [
            ("notification-access", "Quyền đọc thông báo", "", notifications),
            ("background-access", "Cho phép chạy nền", "Không tối ưu pin", background),
        ] {
            options.push(line(id, title, detail, if granted { "Đã cấp" } else { "Chưa cấp" }));
        }
        for (key, label) in [("bankMb", "MB Bank"), ("bankVcb", "VCB Digibank")] {
            let status = match (self.setting(key, "false") == "true", notifications && background) {
                (false, _) => "Tắt",
                (true, true) => "Bật",
                (true, false) => "Chờ quyền",
            };
            options.push(line(&format!("toggle:{key}"), label, "", status));
        }
    }

    fn setting(&self, key: &str, default: &str) -> String {
        self.store
            .setting(key)
            .ok()
            .flatten()
            .unwrap_or_else(|| default.to_owned())
    }

    fn value(&self, key: &str) -> &str {
        self.fields.get(key).map_or("", String::as_str)
    }

    fn field(&mut self, key: &str, value: impl ToString) {
        self.fields.insert(key.into(), value.to_string());
    }

    fn number(&self, key: &str) -> Result<i64> {
        let input = self.value(key).trim();
        if input.is_empty() {
            return Ok(0);
        }
        if !input
            .chars()
            .all(|c| c.is_ascii_digit() || matches!(c, '.' | ',' | ' '))
        {
            bail!("Kiểm tra lại số tiền");
        }
        let value = input
            .chars()
            .filter(char::is_ascii_digit)
            .collect::<String>()
            .parse::<i64>()?;
        if value > f::MAX {
            bail!("Số tiền vượt giới hạn");
        }
        Ok(value)
    }

    fn write(&mut self, name: &str, value: Value) -> Result<()> {
        self.store.action(name, &value)?;
        self.snapshot = self.store.snapshot()?;
        platform::reconcile_alerts(&self.store);
        if matches!(
            name,
            "save_entry" | "duplicate_entry" | "insert_entries" | "confirm_entry"
                | "confirm_selected" | "save_budget" | "pay_bill"
        ) {
            platform::budget_notice(&mut self.store, &self.snapshot);
        }
        if matches!(name, "save_bill" | "delete_bill" | "restore") {
            platform::schedule(&self.snapshot);
        }
        Ok(())
    }

    fn entry_editor(&mut self, entry: Value) {
        let kind = fld(&entry, "type");
        self.fields.clear();
        self.field("id", fld(&entry, "id"));
        self.field("type", if kind.is_empty() { "EXPENSE" } else { kind });
        self.field(
            "amount",
            if entry["amount"].is_null() {
                String::new()
            } else {
                num(&entry, "amount").to_string()
            },
        );
        self.field(
            "date",
            if entry["at"].is_null() {
                f::day(f::now())
            } else {
                f::day(num(&entry, "at"))
            },
        );
        let category = fld(&entry, "category");
        self.field(
            "category",
            if category.is_empty() {
                f::NONE
            } else {
                category
            },
        );
        self.field("note", fld(&entry, "note"));
        self.field(
            "tags",
            rows(&entry, "tags")
                .iter()
                .filter_map(Value::as_str)
                .collect::<Vec<_>>()
                .join(", "),
        );
        let parts = rows(&entry, "allocations");
        self.field("splitting", !parts.is_empty());
        self.field("parts", parts.len());
        for (i, part) in parts.iter().enumerate() {
            self.field(&format!("part-category:{i}"), fld(part, "category"));
            self.field(&format!("part-amount:{i}"), num(part, "amount"));
        }
        self.field("original", entry);
        self.open("editor");
    }

    fn tool_editor(&mut self, kind: &str, entry: Value) {
        self.fields.clear();
        self.field("tool", kind);
        for key in [
            "id", "name", "category", "amount", "keyword", "target", "saved", "due", "cadence",
            "date", "bank", "cash",
        ] {
            if let Some(value) = entry.get(key).filter(|v| !v.is_null()) {
                self.field(
                    key,
                    value
                        .as_str()
                        .map_or_else(|| value.to_string(), str::to_owned),
                );
            }
        }
        self.field("original", entry);
        self.open("tool");
    }

    fn item(&mut self, id: &str) -> Result<()> {
        let snapshot = &self.snapshot;
        match self.page.as_str() {
            "overview" | "pending" | "entries" | "uncategorized" | "report-entries" => {
                if let Some(entry) = rows(snapshot, "entries")
                    .iter()
                    .find(|r| fld(r, "id") == id)
                    .cloned()
                {
                    self.entry_editor(entry);
                }
            }
            "budgets" | "bills" | "rules" | "goals" => {
                let kind = self.page.clone();
                let key = match kind.as_str() {
                    "budgets" => "category",
                    "rules" => "keyword",
                    _ => "id",
                };
                if let Some(entry) = rows(snapshot, &kind)
                    .iter()
                    .find(|r| fld(r, key) == id)
                    .cloned()
                {
                    self.tool_editor(&kind, entry);
                }
            }
            "preview" => {
                if !self.preview_selection.remove(id) {
                    self.preview_selection.insert(id.into());
                }
            }
            _ => self.navigate(id),
        }
        Ok(())
    }

    fn invoke(&mut self, command: &str) -> Result<()> {
        if let Some(id) = command.strip_prefix("confirm-quick:") {
            self.write("confirm_entry", json!({"id":id}))?;
            self.status = "Đã xác nhận giao dịch".into();
            return Ok(());
        }
        if let Some(index) = command.strip_prefix("chart:") {
            let index: usize = index.parse()?;
            let groups = self.report_groups();
            if index < 5 || groups.len() <= 6 {
                self.report_category = groups.get(index).map(|(label, _)| label.clone());
                self.navigate("report-entries");
            }
            return Ok(());
        }
        if let Some(amount) = command.strip_prefix("amount:") {
            self.field("amount", amount);
            return Ok(());
        }
        if let Some(tag) = command.strip_prefix("tag:") {
            let mut tags: Vec<String> = self
                .value("tags")
                .split(',')
                .map(str::trim)
                .filter(|x| !x.is_empty())
                .map(str::to_owned)
                .collect();
            if let Some(index) = tags.iter().position(|x| x == tag) {
                tags.remove(index);
            } else {
                tags.push(tag.into());
            }
            self.field("tags", tags.join(", "));
            return Ok(());
        }
        if let Some(index) = command.strip_prefix("remove-part:") {
            let index: usize = index.parse()?;
            let count = self.value("parts").parse::<usize>().unwrap_or(0);
            if index < count {
                for i in index..count - 1 {
                    for key in ["category", "amount"] {
                        let value = self.value(&format!("part-{key}:{}", i + 1)).to_owned();
                        self.field(&format!("part-{key}:{i}"), value);
                    }
                }
                self.field("parts", count - 1);
            }
            return Ok(());
        }
        if let Some(kind) = command.strip_prefix("kind:") {
            self.field("type", kind);
            return Ok(());
        }
        if let Some(day) = command.strip_prefix("pay-bill:") {
            if self.page == "tool" && self.value("tool") == "bills" {
                self.write("pay_bill", json!({"id":self.value("id"), "date":day}))?;
                self.navigate("back");
                self.status = format!("Đã xác nhận thanh toán kỳ {day}.");
            }
            return Ok(());
        }
        if let Some(kind) = command.strip_prefix("filter:") {
            if kind == "pending-filter" {
                return self.invoke("pending-filter");
            }
            if self.page == "pending" {
                self.navigate("entries");
            }
            self.entry_filter = kind.into();
            return Ok(());
        }
        if let Some(kind) = command.strip_prefix("report:") {
            self.report_filter = kind.into();
            return Ok(());
        }
        if let Some(period) = command.strip_prefix("period:") {
            self.period = period.into();
            self.report_dates = None;
            return Ok(());
        }
        if let Some(setting) = command.strip_prefix("toggle:") {
            let current = self.setting(
                setting,
                if setting == "floating" {
                    "true"
                } else {
                    "false"
                },
            );
            let enabled = current != "true";
            let bank_source = matches!(setting, "bankMb" | "bankVcb");
            if bank_source && enabled && !self.require_bank_access() {
                return Ok(());
            }
            self.store
                .set_setting(setting, if enabled { "true" } else { "false" })?;
            if bank_source && enabled {
                platform::recover_bank_notifications();
            }
            if setting == "floating" {
                platform::reconcile_alerts(&self.store);
                if enabled && !platform::notifications_enabled() {
                    platform::notification_permission();
                }
            }
            return Ok(());
        }
        if let Some(theme) = command.strip_prefix("theme:") {
            return self.theme(theme);
        }
        match command {
            "back" => self.navigate("back"),
            "new-entry" => self.entry_editor(Value::Null),
            "new-tool" => {
                let kind = self.page.clone();
                self.tool_editor(&kind, Value::Null);
            }
            "report-prev" | "report-next" => {
                if self.report_dates.is_none() {
                    let step = if command == "report-prev" { -1 } else { 1 };
                    self.report_anchor = shift_period(self.report_anchor, &self.period, step);
                }
            }
            "report-dates" => {
                let (from, until) = self.report_bounds();
                self.navigate("report-dates");
                self.field("from", from);
                self.field("until", until);
            }
            "apply-report-dates" => {
                let from = chrono::NaiveDate::parse_from_str(self.value("from"), "%Y-%m-%d")?;
                let until = chrono::NaiveDate::parse_from_str(self.value("until"), "%Y-%m-%d")?;
                if until < from {
                    bail!("Ngày kết thúc phải từ ngày bắt đầu");
                }
                self.report_dates = Some((from, until));
                self.navigate("back");
            }
            "report-show-all" => {
                self.report_category = None;
                self.navigate("report-entries");
            }
            "entry-filters" => {
                self.history_filters_open = !self.history_filters_open;
                self.fields = self.filters.clone();
            }
            "pending-filter" => {
                let target = if self.page == "pending" {
                    "entries"
                } else {
                    "pending"
                };
                self.navigate(target);
            }
            "apply-filters" => {
                let parse_date = |key| -> Result<Option<chrono::NaiveDate>> {
                    let value = self.value(key).trim();
                    if value.is_empty() {
                        return Ok(None);
                    }
                    let date = chrono::NaiveDate::parse_from_str(value, "%Y-%m-%d")
                        .context("Ngày phải có dạng YYYY-MM-DD")?;
                    if date.to_string() != value {
                        bail!("Ngày phải có dạng YYYY-MM-DD");
                    }
                    Ok(Some(date))
                };
                if parse_date("from")?.zip(parse_date("until")?).is_some_and(|(from, until)| from > until) {
                    bail!("Ngày kết thúc phải từ ngày bắt đầu");
                }
                self.filters = self.fields.clone();
                self.history_filters_open = false;
            }
            "clear-filters" => {
                self.filters.clear();
                self.fields.clear();
            }
            "save-entry" => self.save_entry()?,
            "split-entry" | "add-part" => {
                self.field("splitting", true);
                let count = self.value("parts").parse::<usize>().unwrap_or(0);
                let additional = if count == 0 { 2 } else { 1 };
                if count + additional > f::MAX_ALLOCATION_PARTS {
                    bail!("Chỉ có thể chia tối đa {} phần", f::MAX_ALLOCATION_PARTS);
                }
                for i in count..count + additional {
                    let category = if i == 0 {
                        self.value("category").to_owned()
                    } else {
                        f::NONE.into()
                    };
                    self.field(&format!("part-category:{i}"), category);
                    self.field(&format!("part-amount:{i}"), "");
                }
                self.field("parts", count + additional);
            }
            "clear-parts" => {
                self.field("splitting", false);
                self.field("parts", 0);
            }
            "duplicate-entry" => {
                let mut original: Value = serde_json::from_str(self.value("original"))?;
                original["id"] = Value::Null;
                original["source"] = Value::Null;
                original["fingerprint"] = Value::Null;
                original["pending"] = json!(false);
                original["at"] = json!(f::now());
                self.navigate("back");
                self.entry_editor(original);
            }
            "confirm-entry" | "delete-entry" => {
                let action = command.replace('-', "_");
                self.write(&action, json!({"id":self.value("id")}))?;
                self.navigate("back");
            }
            "confirm-all" | "confirm-selected" if self.page == "pending" => {
                let selected_only = command == "confirm-selected";
                let ids: Vec<_> = self.filtered_entries()
                    .into_iter()
                    .map(|row| fld(row, "id"))
                    .filter(|id| !selected_only || self.pending_selection.contains(*id))
                    .map(str::to_owned)
                    .collect();
                if ids.is_empty() {
                    bail!("Không có giao dịch phù hợp để xác nhận");
                }
                self.field("review-ids", json!(ids));
                self.open("confirm-review");
            }
            "confirm-review-apply" if self.page == "confirm-review" => {
                let ids: Vec<String> = serde_json::from_str(self.value("review-ids"))?;
                self.write("confirm_selected", json!({"ids": &ids}))?;
                for id in ids {
                    self.pending_selection.remove(&id);
                }
                self.navigate("back");
                self.status = "Đã cập nhật giao dịch cần xem lại.".into();
            }
            "toggle-pending" => {
                let id = self.value("id").to_owned();
                if !self.pending_selection.remove(&id) {
                    self.pending_selection.insert(id);
                }
                self.navigate("back");
            }
            "assets" => self.tool_editor("assets", self.snapshot["assets"].clone()),
            "save-tool" => self.save_tool()?,
            "delete-tool" => {
                let tool = self.value("tool");
                let action = match tool {
                    "budgets" => "delete_budget",
                    "bills" => "delete_bill",
                    "rules" => "delete_rule",
                    "goals" => "delete_goal",
                    _ => return Ok(()),
                };
                let original: Value = serde_json::from_str(self.value("original"))?;
                self.write(action, original)?;
                self.navigate("back");
            }
            "save-theme" => {
                let value = self.value("color").to_owned();
                if theme_hex(&value).is_some() {
                    self.theme(&value)?;
                }
            }
            "notification-access" => platform::notification_access(),
            "background-access" => platform::background_access(),
            "scan-notifications" => {
                if self.setting("bankMb", "false") != "true" && self.setting("bankVcb", "false") != "true" {
                    self.status = "Bật MB Bank hoặc VCB Digibank để quét thông báo.".into();
                } else if self.require_bank_access() {
                    platform::scan_notifications();
                }
            }
            "notification-permission" => platform::notification_permission(),
            "notification-settings" => platform::notification_settings(),
            "sample-notification" => platform::sample(),
            "open-statement" => platform::open(
                1,
                "text/*,application/csv,application/vnd.ms-excel,application/octet-stream",
            ),
            "open-backup" => platform::open(2, "application/json,text/*,application/octet-stream"),
            "export-backup" => platform::save(
                3,
                "application/json",
                "chi-tieu-sao-luu.json",
                self.snapshot.to_string().as_bytes(),
            ),
            "export-csv" => platform::save(
                4,
                "text/csv",
                "giao-dich.csv",
                f::csv(&self.snapshot).as_bytes(),
            ),
            "restore-backup" => {
                let backup = serde_json::from_str(self.value("backup-data"))?;
                self.write("restore", backup)?;
                self.navigate("back");
                self.status = "Đã khôi phục sao lưu".into();
            }
            "import-statement" => {
                let entries: Vec<_> = self
                    .preview
                    .as_ref()
                    .ok_or_else(|| anyhow!("Hãy chọn sao kê"))?
                    .entries
                    .iter()
                    .filter(|r| self.preview_selection.contains(fld(r, "id")))
                    .cloned()
                    .collect();
                if entries.is_empty() {
                    bail!("Chọn ít nhất một dòng sao kê");
                }
                self.write("insert_entries", json!({"entries":entries}))?;
                self.navigate("pending");
                self.status = format!("Đã nhập {} dòng sao kê", entries.len());
            }
            "save-label" => {
                let label = self.value("label").trim().to_owned();
                if label.is_empty() {
                    bail!("Nhập tên danh mục");
                }
                self.write("save_label",json!({"group":if self.value("label-group")=="tag" {"tag"}else{"category"},"name":label}))?;
                self.field("label", "");
                self.status = "Đã lưu danh mục".into();
            }
            "label-income" => self.field("label-group", "income"),
            "label-expense" => self.field("label-group", "expense"),
            "label-tag" => self.field("label-group", "tag"),
            other => self.navigate(other),
        }
        Ok(())
    }

    fn theme(&mut self, value: &str) -> Result<()> {
        let hex = theme_hex(value).ok_or_else(|| anyhow!("Nhập mã màu dạng #RRGGBB"))?;
        self.store
            .set_setting("themeColor", &hex.to_ascii_uppercase())
    }

    fn save_entry(&mut self) -> Result<()> {
        let amount = self.number("amount")?;
        if amount <= 0 {
            bail!("Nhập số tiền lớn hơn 0");
        }
        let kind = self.value("type");
        let original: Value = serde_json::from_str(self.value("original"))?;
        let date = self.value("date");
        let date_ms = if date == f::day(num(&original, "at")) {
            num(&original, "at")
        } else {
            f::at(date).ok_or_else(|| anyhow!("Ngày phải có dạng YYYY-MM-DD"))?
        };
        let count = if self.value("splitting") == "true" {
            self.value("parts").parse::<usize>().unwrap_or(0)
        } else {
            0
        };
        let parts=(0..count).map(|i|Ok(json!({"category":self.value(&format!("part-category:{i}")).trim(),"amount":self.number(&format!("part-amount:{i}"))?}))).collect::<Result<Vec<_>>>()?;
        let parts = json!(parts);
        if !f::allocations_valid(amount, kind, &parts) {
            bail!("Tổng các khoản chia phải bằng số tiền giao dịch");
        }
        let category = if self.value("category").trim().is_empty() {
            f::category(self.value("note"), kind, &self.snapshot)
        } else {
            self.value("category").trim().into()
        };
        self.write("save_entry",json!({"id":original["id"],"type":kind,"at":date_ms,"amount":amount,"category":category,
            "note":self.value("note"),"tags":self.value("tags").split(',').map(str::trim).filter(|x|!x.is_empty()).collect::<Vec<_>>(),
            "source":original["source"],"pending":false,"fingerprint":original["fingerprint"],"allocations":parts}))?;
        self.navigate("back");
        self.status = if pending(&original) {
            "Đã xác nhận giao dịch"
        } else {
            "Đã lưu giao dịch"
        }
        .into();
        Ok(())
    }

    fn save_tool(&mut self) -> Result<()> {
        let old: Value = serde_json::from_str(self.value("original"))?;
        let (action, value) = match self.value("tool") {
            "assets" => (
                "save_assets",
                json!({"bank":self.number("bank")?,"cash":self.number("cash")?}),
            ),
            "budgets" => (
                "save_budget",
                json!({"originalCategory":old["category"],"category":self.value("category"),"amount":self.number("amount")?}),
            ),
            "rules" => (
                "save_rule",
                json!({"originalKeyword":old["keyword"],"keyword":self.value("keyword"),"category":self.value("category")}),
            ),
            "goals" => (
                "save_goal",
                json!({"id":old["id"],"name":self.value("name"),"target":self.number("target")?,
                "saved":self.number("saved")?,"due":Some(self.value("due")).filter(|x|!x.is_empty())}),
            ),
            "bills" => {
                let date = self.value("date");
                let date = if date.is_empty() {
                    f::day(f::now())
                } else {
                    date.into()
                };
                let cadence = match f::fold(self.value("cadence")).as_str() {
                    "yearly" | "nam" => "YEARLY",
                    "weekly" | "tuan" => "WEEKLY",
                    _ => "MONTHLY",
                };
                (
                    "save_bill",
                    json!({"id":old["id"],"name":self.value("name"),"amount":self.number("amount")?,
                    "category":self.value("category"),"cadence":cadence,"date":date,
                    "anchorDay":date.rsplit('-').next().and_then(|d|d.parse::<u32>().ok()).unwrap_or(1)}),
                )
            }
            _ => bail!("Mục không hợp lệ"),
        };
        self.write(action, value)?;
        self.navigate("back");
        self.status = "Đã lưu".into();
        Ok(())
    }

    fn filtered_entries(&self) -> Vec<&Value> {
        let q = f::fold(&self.query);
        rows(&self.snapshot, "entries")
            .iter()
            .filter(|r| {
                let kind = fld(r, "type");
                if self.page == "uncategorized"
                    && (pending(r)
                        || (fld(r, "category") != f::NONE
                            && !rows(r, "allocations")
                                .iter()
                                .any(|part| fld(part, "category") == f::NONE)))
                {
                    return false;
                }
                if self.page == "pending" && !needs_review(r) {
                    return false;
                }
                if self.page == "entries" && self.entry_filter != "ALL" && self.entry_filter != kind
                {
                    return false;
                }
                if matches!(self.page.as_str(), "entries" | "pending") && !self.matches_filters(r) {
                    return false;
                }
                q.is_empty()
                    || [
                        fld(r, "note"),
                        fld(r, "category"),
                        fld(r, "source"),
                        &num(r, "amount").to_string(),
                    ]
                    .iter()
                    .any(|s| f::fold(s).contains(&q))
                    || rows(r, "tags")
                        .iter()
                        .filter_map(Value::as_str)
                        .any(|s| f::fold(s).contains(&q))
            })
            .collect()
    }

    fn matches_filters(&self, row: &Value) -> bool {
        let filter = |key| self.filters.get(key).map_or("", String::as_str).trim();
        let date = f::day(num(row, "at"));
        let category = f::fold(filter("category"));
        let source = f::fold(filter("source"));
        let tags: Vec<_> = filter("tags")
            .split(',')
            .map(str::trim)
            .filter(|tag| !tag.is_empty())
            .map(f::fold)
            .collect();
        (category.is_empty()
            || f::fold(fld(row, "category")) == category
            || rows(row, "allocations")
                .iter()
                .any(|part| f::fold(fld(part, "category")) == category))
            && (source.is_empty() || f::fold(fld(row, "source")) == source)
            && (tags.is_empty()
                || rows(row, "tags")
                    .iter()
                    .filter_map(Value::as_str)
                    .any(|tag| tags.contains(&f::fold(tag))))
            && (filter("from").is_empty() || date.as_str() >= filter("from"))
            && (filter("until").is_empty() || date.as_str() <= filter("until"))
    }

    fn entry_rows(&self) -> Vec<Line> {
        self.filtered_entries()
            .into_iter()
            .map(|entry| {
                let mut row = display_entry(entry);
                if self.pending_selection.contains(fld(entry, "id")) {
                    row.title = format!("✓ {}", row.title).into();
                }
                row
            })
            .collect()
    }

    fn period_entries(&self, period: &str) -> Vec<&Value> {
        let today = f::day(f::now());
        let today_date = chrono::NaiveDate::parse_from_str(&today, "%Y-%m-%d").ok();
        rows(&self.snapshot, "entries")
            .iter()
            .filter(|r| {
                if pending(r) {
                    return false;
                }
                let date = f::day(num(r, "at"));
                match period {
                    "all" => true,
                    "week" => {
                        use chrono::Datelike;
                        let other = chrono::NaiveDate::parse_from_str(&date, "%Y-%m-%d").ok();
                        today_date
                            .zip(other)
                            .is_some_and(|(a, b)| a.iso_week() == b.iso_week())
                    }
                    "day" => date == today,
                    "year" => date.get(..4) == today.get(..4),
                    _ => date.get(..7) == today.get(..7),
                }
            })
            .collect()
    }

    fn report_bounds(&self) -> (chrono::NaiveDate, chrono::NaiveDate) {
        self.report_dates
            .unwrap_or_else(|| period_bounds(self.report_anchor, &self.period))
    }

    fn report_rows(&self) -> Vec<&Value> {
        let (from, until) = self.report_bounds();
        rows(&self.snapshot, "entries")
            .iter()
            .filter(|entry| {
                !pending(entry)
                    && chrono::NaiveDate::parse_from_str(&f::day(num(entry, "at")), "%Y-%m-%d")
                        .is_ok_and(|date| (from..=until).contains(&date))
            })
            .collect()
    }

    fn report_groups(&self) -> Vec<(String, i64)> {
        let mut groups = HashMap::new();
        for entry in self
            .report_rows()
            .into_iter()
            .filter(|r| fld(r, "type") == self.report_filter)
        {
            let parts = rows(entry, "allocations");
            if parts.is_empty() {
                *groups
                    .entry(fld(entry, "category").to_owned())
                    .or_insert(0i64) += num(entry, "amount");
            } else {
                for part in parts {
                    *groups
                        .entry(fld(part, "category").to_owned())
                        .or_insert(0i64) += num(part, "amount");
                }
            }
        }
        let mut groups: Vec<_> = groups.into_iter().collect();
        groups.sort_by(|(a, av), (b, bv)| bv.cmp(av).then_with(|| a.cmp(b)));
        groups
    }

    fn render_editor(&self, ui: &ExpenseWindow) {
        use chrono::Datelike;
        let original: Value = serde_json::from_str(self.value("original")).unwrap_or_default();
        let edit = !self.value("id").is_empty();
        let is_pending = pending(&original);
        let is_income = self.value("type") == "INCOME";
        let splitting = self.value("splitting") == "true";
        let date = self
            .value("date")
            .parse::<chrono::NaiveDate>()
            .unwrap_or_else(|_| local_today());
        platform::can_go_back(true);
        ui.set_editor_heading(
            if is_pending {
                "Duyệt giao dịch"
            } else if edit {
                "Chi tiết giao dịch"
            } else {
                "Thêm giao dịch"
            }
            .into(),
        );
        ui.set_editor_source(fld(&original, "source").into());
        ui.set_editor_status(self.status.as_str().into());
        ui.set_editor_income(is_income);
        ui.set_editor_pending(is_pending);
        ui.set_editor_splitting(splitting);
        ui.set_editor_year(date.year());
        ui.set_editor_month(date.month() as i32);
        ui.set_editor_day(date.day() as i32);
        let mut actions = Vec::new();
        let mut form = Vec::new();
        for (key, label) in [("EXPENSE", "Chi"), ("INCOME", "Thu")] {
            actions.push(line(
                &format!("kind:{key}"),
                label,
                "",
                if self.value("type") == key { "✓" } else { "" },
            ));
        }
        let amount = self.number("amount").ok().filter(|value| *value > 0);
        let base = amount.filter(|value| *value <= 999).unwrap_or(10);
        for suggestion in [base * 1_000, base * 10_000, base * 100_000] {
            let title = money(suggestion);
            actions.push(line(
                &format!("amount:{suggestion}"),
                title.trim_end_matches(" ₫"),
                "",
                "",
            ));
        }
        let mut categories: Vec<String> = [
            "Ăn uống",
            "Đi lại",
            "Mua sắm",
            "Hóa đơn",
            "Sức khỏe",
            "Giải trí",
            "Thu nhập",
            "Khác",
            f::NONE,
        ]
        .into_iter()
        .map(str::to_owned)
        .collect();
        for label in rows(&self.snapshot, "labels")
            .iter()
            .filter(|r| fld(r, "group") == "category")
        {
            let label = fld(label, "name").to_owned();
            if !categories.contains(&label) {
                categories.push(label);
            }
        }
        for (i, name) in categories.iter().enumerate() {
            actions.push(line(&format!("category:{i}"), name, "", ""));
        }
        for tag in rows(&self.snapshot, "labels")
            .iter()
            .filter(|r| fld(r, "group") == "tag")
        {
            let name = fld(tag, "name");
            actions.push(line(&format!("tag:{name}"), name, "", ""));
        }
        for (key, label, hint) in [
            ("amount", "Số tiền", "VND"),
            ("date", "Ngày giao dịch", "YYYY-MM-DD"),
            ("category", "Danh mục", ""),
            ("note", "Ghi chú", ""),
            ("tags", "Tag, cách nhau bằng dấu phẩy", ""),
        ] {
            form.push(Control {
                id: key.into(),
                label: label.into(),
                hint: hint.into(),
                value: self.value(key).into(),
            });
        }
        let mut allocation_valid = true;
        if !is_income {
            if splitting {
                let count = self.value("parts").parse::<usize>().unwrap_or(0);
                let mut sum = 0;
                for i in 0..count {
                    let category = format!("part-category:{i}");
                    let amount = format!("part-amount:{i}");
                    for (key, label) in [(category, "Danh mục"), (amount.clone(), "Số tiền")]
                    {
                        form.push(Control {
                            id: key.as_str().into(),
                            label: label.into(),
                            hint: "".into(),
                            value: self.value(&key).into(),
                        });
                    }
                    let value = self.number(&amount).unwrap_or(0);
                    allocation_valid = allocation_valid
                        && value > 0
                        && !self.value(&format!("part-category:{i}")).is_empty();
                    sum += value;
                    actions.push(line(
                        &format!("remove-part:{i}"),
                        "Xóa phần",
                        &format!("part-amount:{i}"),
                        "",
                    ));
                }
                ui.set_editor_allocation_status(
                    format!(
                        "Đã chia {} / {}",
                        money(sum),
                        money(self.number("amount").unwrap_or(0))
                    )
                    .into(),
                );
                let difference = amount.unwrap_or(0) - sum;
                ui.set_editor_allocation_status(
                    (if difference > 0 {
                        format!("Còn {} chưa phân bổ", money(difference))
                    } else if difference < 0 {
                        format!("Phân bổ vượt {}", money(-difference))
                    } else {
                        format!("Đã phân bổ {}", money(sum))
                    })
                    .into(),
                );
                allocation_valid = allocation_valid && difference == 0 && (2..=f::MAX_ALLOCATION_PARTS).contains(&count);
                if count < f::MAX_ALLOCATION_PARTS {
                    actions.push(line("add-part", "Thêm phần", "", ""));
                }
                actions.push(line("clear-parts", "Bỏ chia", "", ""));
            } else {
                actions.push(line("split-entry", "Chia khoản chi", "", ""));
            }
        }
        actions.push(line(
            "save-entry",
            if is_pending { "Xác nhận" } else { "Lưu" },
            "",
            "",
        ));
        if edit {
            if !is_pending {
                actions.push(line("duplicate-entry", "Sao chép giao dịch", "", ""));
            }
            actions.push(line("delete-entry", "Xóa giao dịch", "", ""));
            if is_pending {
                actions.push(line("toggle-pending", "Đánh dấu để xác nhận", "", ""));
            }
        }
        ui.set_editor_actions(lines(actions));
        ui.set_editor_save(amount.is_some() && allocation_valid);
        let mut active = self.editor_model.borrow_mut();
        if let Some(model) = active.as_ref().filter(|model| {
            model.row_count() == form.len()
                && form
                    .iter()
                    .enumerate()
                    .all(|(index, row)| model.row_data(index).is_some_and(|old| old.id == row.id))
        }) {
            for (index, row) in form.into_iter().enumerate() {
                if model
                    .row_data(index)
                    .is_some_and(|old| old.value != row.value)
                {
                    model.set_row_data(index, row);
                }
            }
        } else {
            let model = Rc::new(VecModel::from(form));
            ui.set_editor_controls(ModelRc::from(model.clone()));
            *active = Some(model);
        }
    }

    fn render(&self, ui: &ExpenseWindow) {
        ui.global::<Motion>()
            .set_enabled(platform::animations_enabled());
        let selected = self.setting("themeColor", "FFC44D");
        if let Ok(rgb) = u32::from_str_radix(selected.trim_start_matches('#'), 16) {
            ui.set_primary(Color::from_rgb_u8(
                (rgb >> 16) as u8,
                (rgb >> 8) as u8,
                rgb as u8,
            ));
        }
        ui.set_dark(self.setting("dark", "false") == "true");
        let review_count = rows(&self.snapshot, "entries")
            .iter()
            .filter(|row| needs_review(row))
            .count();
        ui.set_pending_review_count(i32::try_from(review_count).unwrap_or(i32::MAX));
        ui.set_editor_open(self.page == "editor");
        if self.page == "editor" {
            self.render_editor(ui);
            return;
        }
        let modal = matches!(
            self.page.as_str(),
            "appearance"
                | "statement"
                | "preview"
                | "backup"
                | "restore"
                | "budgets"
                | "bills"
                | "rules"
                | "goals"
                | "tool"
                | "report-dates"
                | "confirm-review"
        );
        ui.set_modal_open(modal);
        if !modal {
            ui.set_screen(SharedString::from(self.page.as_str()));
        }
        ui.set_query(self.query.as_str().into());
        ui.set_searchable(matches!(
            self.page.as_str(),
            "entries" | "pending" | "uncategorized"
        ));
        ui.set_show_back(!matches!(
            self.page.as_str(),
            "overview" | "entries" | "reports" | "settings"
        ));
        platform::can_go_back(!self.history.is_empty());
        ui.set_status(self.status.as_str().into());
        ui.set_history_filters_open(self.history_filters_open);
        let mut options = Vec::new();
        let mut list = Vec::new();
        let mut form = Vec::new();
        let mut subtitle = String::new();
        let add =
            |target: &mut Vec<Line>, key: &str, name: &str| target.push(line(key, name, "", ""));
        let input = |key: &str, label: &str, hint: &str| Control {
            id: key.into(),
            label: label.into(),
            value: self.value(key).into(),
            hint: hint.into(),
        };
        let form_fields = |target: &mut Vec<Control>, def: &[(&str, &str, &str)]| {
            target.extend(def.iter().map(|(k, l, h)| input(k, l, h)));
        };
        let main_title = match self.page.as_str() {
            "overview" => {
                let month_entries = self.period_entries("month");
                let (income, expense) = totals(&month_entries);
                ui.set_balance(signed_balance(income - expense).into());
                ui.set_income(money(income).into());
                ui.set_expense(money(expense).into());
                let month = f::day(f::now());
                if let Some((year, month)) = month.get(..7).and_then(|value| value.split_once('-'))
                {
                    subtitle = format!("Tháng {} / {year}", month.trim_start_matches('0'));
                }
                if !platform::notifications_enabled() {
                    add(
                        &mut options,
                        "notification-permission",
                        "Cho phép thông báo nhắc việc",
                    );
                }
                let assets = &self.snapshot["assets"];
                options.push(line(
                    "assets",
                    "Tài sản ban đầu",
                    &money(num(assets, "bank")),
                    &money(num(assets, "cash")),
                ));
                for budget in rows(&self.snapshot, "budgets") {
                    let name = fld(budget, "category");
                    let limit = num(budget, "amount");
                    let spent = f::spent_by_category(&month_entries, name);
                    let remaining = if spent <= limit {
                        format!("Còn {}", money(limit - spent))
                    } else {
                        format!("Vượt {}", money(spent - limit))
                    };
                    let mut budget = line(
                        "dashboard-budget",
                        name,
                        &remaining,
                        &format!("{} / {}", money(spent), money(limit)),
                    );
                    budget.progress = if limit > 0 {
                        (spent as f32 / limit as f32).clamp(0.0, 1.0)
                    } else {
                        0.0
                    };
                    options.push(budget);
                }
                list = rows(&self.snapshot, "entries")
                    .iter()
                    .take(8)
                    .map(display_entry)
                    .collect();
                "Tổng quan"
            }
            "uncategorized" => {
                list = self.entry_rows();
                "Chưa phân loại"
            }
            "entries" | "pending" => {
                add(&mut options, "entry-filters", "Bộ lọc");
                options.push(line(
                    "filter:pending-filter",
                    "Cần xem lại",
                    "",
                    if self.page == "pending" { "✓" } else { "" },
                ));
                if self.page == "pending" {
                    add(&mut options, "confirm-all", "Xác nhận kết quả đang xem");
                    add(&mut options, "confirm-selected", "Xác nhận mục đã đánh dấu");
                } else {
                    for (key, label) in [
                        ("ALL", "Tất cả"),
                        ("EXPENSE", "Chi"),
                        ("INCOME", "Thu"),
                        ("TRANSFER", "Chuyển"),
                    ] {
                        options.push(line(
                            &format!("filter:{key}"),
                            label,
                            "",
                            if self.entry_filter == key { "✓" } else { "" },
                        ));
                    }
                }
                {
                    form_fields(
                        &mut form,
                        &[
                            ("from", "Từ ngày", "YYYY-MM-DD"),
                            ("until", "Đến ngày", "YYYY-MM-DD"),
                            ("category", "Danh mục", "Tất cả"),
                            ("source", "Nguồn", "Tất cả"),
                            ("tags", "Tag", "Ngăn cách bằng dấu phẩy"),
                        ],
                    );
                    if self.history_filters_open {
                        add(&mut options, "apply-filters", "Áp dụng");
                        add(&mut options, "clear-filters", "Bỏ lọc");
                    }
                }
                list = self.entry_rows();
                if self.page == "pending" {
                    "Cần xem lại"
                } else {
                    "Giao dịch"
                }
            }
            "confirm-review" => {
                let ids: Vec<String> = serde_json::from_str(self.value("review-ids")).unwrap_or_default();
                subtitle = format!("Xác nhận {} giao dịch trong danh sách đang xem?", ids.len());
                if !ids.is_empty() {
                    add(&mut options, "confirm-review-apply", "Xác nhận");
                }
                "Xác nhận giao dịch"
            }
            "reports" => {
                let (income, expense) = totals(&self.report_rows());
                ui.set_income(money(income).into());
                ui.set_expense(money(expense).into());
                ui.set_balance(signed_balance(income - expense).into());
                let (from, until) = self.report_bounds();
                ui.set_report_range(
                    if from == until {
                        from.format("%d/%m/%Y").to_string()
                    } else {
                        format!("{} – {}", from.format("%d/%m/%Y"), until.format("%d/%m/%Y"))
                    }
                    .into(),
                );
                ui.set_report_shift(self.report_dates.is_none());
                let chi = self.report_filter == "EXPENSE";
                ui.set_chart_kind(if chi { "chi" } else { "thu" }.into());
                ui.set_chart_title(
                    if chi {
                        "Chi theo danh mục"
                    } else {
                        "Thu theo danh mục"
                    }
                    .into(),
                );
                let total = if chi { expense } else { income };
                ui.set_chart_total(money(total).into());
                let mut groups = self.report_groups();
                let overflow = groups.len() > 6;
                if overflow {
                    let other = groups.drain(5..).map(|(_, value)| value).sum();
                    groups.push(("Nhóm còn lại".into(), other));
                }
                ui.set_chart_overflow(overflow);
                let colors = [0xF79545, 0x52A88A, 0x6094CE, 0xA482BD, 0xDF7892, 0x9EA7B1];
                let chart: Vec<_> = groups
                    .into_iter()
                    .enumerate()
                    .map(|(index, (label, value))| {
                        let rgb = colors[index];
                        ChartSegment {
                            label: label.into(),
                            amount: money(value).into(),
                            fraction: if total > 0 {
                                value as f32 / total as f32
                            } else {
                                0.0
                            },
                            color: Color::from_rgb_u8(
                                (rgb >> 16) as u8,
                                (rgb >> 8) as u8,
                                rgb as u8,
                            ),
                        }
                    })
                    .collect();
                ui.set_chart_segments(ModelRc::from(Rc::new(VecModel::from(chart))));
                for (key, label) in [("EXPENSE", "Chi"), ("INCOME", "Thu")] {
                    options.push(line(
                        &format!("report:{key}"),
                        label,
                        "",
                        if self.report_filter == key { "✓" } else { "" },
                    ));
                }
                for (key, label) in [
                    ("day", "Ngày"),
                    ("week", "Tuần"),
                    ("month", "Tháng"),
                    ("year", "Năm"),
                ] {
                    options.push(line(
                        &format!("period:{key}"),
                        label,
                        "",
                        if self.report_dates.is_none() && self.period == key {
                            "✓"
                        } else {
                            ""
                        },
                    ));
                }
                "Thống kê"
            }
            "report-dates" => {
                form_fields(
                    &mut form,
                    &[
                        ("from", "Từ ngày", "YYYY-MM-DD"),
                        ("until", "Đến ngày", "YYYY-MM-DD"),
                    ],
                );
                add(&mut options, "apply-report-dates", "Áp dụng");
                "Chọn khoảng ngày"
            }
            "report-entries" => {
                list = self
                    .report_rows()
                    .into_iter()
                    .filter(|entry| {
                        fld(entry, "type") == self.report_filter
                            && self.report_category.as_deref().is_none_or(|name| {
                                fld(entry, "category") == name
                                    || rows(entry, "allocations")
                                        .iter()
                                        .any(|p| fld(p, "category") == name)
                            })
                    })
                    .map(display_entry)
                    .collect();
                self.report_category
                    .as_deref()
                    .unwrap_or("Giao dịch trong kỳ")
            }
            "settings" => {
                for (key, label) in [
                    ("appearance", "Giao diện và bảng màu"),
                    ("bank", "Thông báo ngân hàng"),
                    ("assets", "Tài sản ban đầu"),
                    ("budgets", "Ngân sách theo danh mục"),
                    ("bills", "Hóa đơn định kỳ"),
                    ("statement", "Đối soát sao kê"),
                    ("rules", "Quy tắc tự phân loại"),
                    ("goals", "Mục tiêu tiết kiệm"),
                    ("labels", "Danh mục và nhãn"),
                    ("backup", "Sao lưu và khôi phục"),
                ] {
                    add(&mut options, key, label);
                }
                self.bank_permission_actions(&mut options);
                options.push(line(
                    "toggle:floating",
                    "Thông báo nổi",
                    "",
                    if self.setting("floating", "true") == "true" { "Bật" } else { "Tắt" },
                ));
                add(
                    &mut options,
                    "notification-settings",
                    "Cài đặt thông báo Android",
                );
                if !platform::notifications_enabled() {
                    add(&mut options, "notification-permission", "Cho phép app gửi thông báo");
                }
                add(&mut options, "scan-notifications", "Quét thông báo đang hiển thị");
                if platform::debug_sample_enabled() {
                    add(&mut options, "sample-notification", "Thêm thông báo mẫu");
                }
                "Cài đặt"
            }
            "labels" => {
                form.push(input("label", "Tên danh mục", ""));
                add(&mut options, "label-expense", "Chi");
                add(&mut options, "label-income", "Thu");
                add(&mut options, "label-tag", "Nhãn");
                add(&mut options, "save-label", "Thêm danh mục");
                list = rows(&self.snapshot, "labels")
                    .iter()
                    .map(|r| line("", fld(r, "name"), fld(r, "group"), ""))
                    .collect();
                "Danh mục và nhãn"
            }
            "appearance" => {
                for (key, label) in [
                    ("FFC44D", "Cam mặc định"),
                    ("26846A", "Xanh lá"),
                    ("3278BD", "Xanh dương"),
                    ("8357B5", "Tím"),
                    ("BE557E", "Hồng"),
                    ("DB625A", "San hô"),
                    ("C18C28", "Vàng"),
                    ("758346", "Ô liu"),
                    ("23858E", "Xanh ngọc"),
                    ("505CBA", "Chàm"),
                    ("A14535", "Đỏ gạch"),
                    ("8C644F", "Nâu"),
                    ("53A587", "Bạc hà"),
                    ("5797C2", "Xanh da trời"),
                    ("65758D", "Xám đá"),
                ] {
                    let mut swatch = line(
                        &format!("theme:{key}"),
                        label,
                        "",
                        if selected.eq_ignore_ascii_case(key) {
                            "✓"
                        } else {
                            ""
                        },
                    );
                    let rgb = u32::from_str_radix(key, 16).expect("valid theme swatch");
                    swatch.accent =
                        Color::from_rgb_u8((rgb >> 16) as u8, (rgb >> 8) as u8, rgb as u8);
                    if selected.eq_ignore_ascii_case(key) {
                        subtitle = label.into();
                    }
                    options.push(swatch);
                }
                if subtitle.is_empty() {
                    subtitle = format!("Màu tùy chỉnh · #{selected}");
                }
                form.push(input("color", "Màu tùy chỉnh", "#RRGGBB"));
                add(&mut options, "save-theme", "Áp dụng màu");
                options.push(line(
                    "toggle:dark",
                    "Giao diện tối",
                    "",
                    if self.setting("dark", "false") == "true" {
                        "Bật"
                    } else {
                        "Tắt"
                    },
                ));
                "Giao diện"
            }
            "bank" => {
                subtitle = "Cấp hai quyền bên dưới để tự động ghi giao dịch khi đóng app.".into();
                add(
                    &mut options,
                    "notification-permission",
                    "Cho phép gửi thông báo",
                );
                add(
                    &mut options,
                    "notification-settings",
                    "Cài đặt thông báo Android",
                );
                if platform::debug_sample_enabled() {
                    add(&mut options, "sample-notification", "Gửi thông báo thử");
                }
                self.bank_permission_actions(&mut options);
                options.push(line(
                    "toggle:floating",
                    "Thông báo nổi",
                    "",
                    if self.setting("floating", "true") == "true" { "Bật" } else { "Tắt" },
                ));
                "Thông báo ngân hàng"
            }
            "budgets" | "bills" | "rules" | "goals" => {
                add(&mut options, "new-tool", "＋ Thêm");
                list = rows(&self.snapshot, &self.page)
                    .iter()
                    .map(|entry| match self.page.as_str() {
                        "budgets" => {
                            let category = fld(entry, "category");
                            let spent = f::spent_by_category(&self.period_entries("month"), category);
                            line(
                                category,
                                category,
                                &format!("Đã chi {}", money(spent)),
                                &money(num(entry, "amount")),
                            )
                        }
                        "bills" => line(
                            fld(entry, "id"),
                            fld(entry, "name"),
                            fld(entry, "date"),
                            &money(num(entry, "amount")),
                        ),
                        "rules" => line(
                            fld(entry, "keyword"),
                            fld(entry, "keyword"),
                            fld(entry, "category"),
                            "",
                        ),
                        _ => line(
                            fld(entry, "id"),
                            fld(entry, "name"),
                            &format!("Đã góp {}", money(num(entry, "saved"))),
                            &money(num(entry, "target")),
                        ),
                    })
                    .collect();
                match self.page.as_str() {
                    "budgets" => "Ngân sách",
                    "bills" => "Hóa đơn định kỳ",
                    "rules" => "Quy tắc phân loại",
                    _ => "Mục tiêu tiết kiệm",
                }
            }
            "tool" => {
                let tool = self.value("tool");
                let defs: &[(&str, &str, &str)] = match tool {
                    "assets" => &[
                        ("bank", "Tiền tài khoản", "VND"),
                        ("cash", "Ví tiền mặt", "VND"),
                    ],
                    "budgets" => &[
                        ("category", "Danh mục", ""),
                        ("amount", "Hạn mức tháng", "VND"),
                    ],
                    "rules" => &[("keyword", "Từ khóa", ""), ("category", "Danh mục", "")],
                    "goals" => &[
                        ("name", "Tên mục tiêu", ""),
                        ("target", "Số tiền mục tiêu", "VND"),
                        ("saved", "Đã góp", "VND"),
                        ("due", "Hạn mục tiêu", "YYYY-MM-DD"),
                    ],
                    _ => &[
                        ("name", "Tên hóa đơn", ""),
                        ("amount", "Số tiền", "VND"),
                        ("category", "Danh mục", ""),
                        ("cadence", "Lặp lại", "Tháng, năm hoặc tuần"),
                        ("date", "Ngày đến hạn", "YYYY-MM-DD"),
                    ],
                };
                form_fields(&mut form, defs);
                add(&mut options, "save-tool", "Lưu");
                if !matches!(self.value("original"), "" | "null") && tool != "assets" {
                    add(&mut options, "delete-tool", "Xóa");
                }
                if tool == "bills" && !self.value("id").is_empty() {
                    let prefix = format!("bill:{}:", self.value("id"));
                    let mut due: Vec<_> = rows(&self.snapshot, "entries").iter()
                        .filter(|row| pending(row) && fld(row, "source") == "Định kỳ")
                        .filter_map(|row| fld(row, "id").strip_prefix(&prefix)
                            .filter(|day| *day == f::day(num(row, "at"))))
                        .collect();
                    due.sort_unstable();
                    for day in due {
                        add(&mut options, &format!("pay-bill:{day}"), &format!("Đã thanh toán kỳ {day}"));
                    }
                }
                match tool {
                    "assets" => "Tài sản ban đầu",
                    "budgets" => "Ngân sách",
                    "rules" => "Quy tắc phân loại",
                    "goals" => "Mục tiêu tiết kiệm",
                    _ => "Hóa đơn định kỳ",
                }
            }
            "statement" => {
                add(&mut options, "open-statement", "Chọn sao kê CSV");
                subtitle = "Chọn tệp có ngày giao dịch, số tiền và chiều Thu hoặc Chi.".into();
                "Đối soát sao kê"
            }
            "preview" => {
                if let Some(preview) = &self.preview {
                    subtitle = format!(
                        "{} dòng có thể nhập · {} trùng hoặc có thể trùng · {} bỏ qua",
                        preview.entries.len(),
                        preview.duplicates,
                        preview.skipped
                    );
                    list = preview
                        .entries
                        .iter()
                        .map(|row| {
                            let mut l = display_entry(row);
                            let selected = self.preview_selection.contains(fld(row, "id"));
                            l.detail = format!(
                                "{} · {}",
                                if selected {
                                    "Đã chọn"
                                } else {
                                    "Bỏ chọn"
                                },
                                if row["possibleDuplicate"] == true {
                                    "Có thể trùng"
                                } else {
                                    fld(row, "category")
                                }
                            )
                            .into();
                            l
                        })
                        .collect();
                    add(&mut options, "import-statement", "Nhập các dòng đã chọn");
                }
                "Xem trước sao kê"
            }
            "backup" => {
                add(&mut options, "export-backup", "Tạo bản sao lưu JSON");
                add(&mut options, "open-backup", "Chọn bản sao lưu để khôi phục");
                add(&mut options, "export-csv", "Xuất giao dịch CSV");
                "Sao lưu và khôi phục"
            }
            "restore" => {
                subtitle =
                    "Khôi phục sẽ thay thế dữ liệu tài chính hiện tại bằng dữ liệu trong tệp."
                        .into();
                add(&mut options, "restore-backup", "Xác nhận khôi phục");
                "Khôi phục dữ liệu"
            }
            _ => "Quản lý chi tiêu",
        };
        if modal {
            if self.page == "appearance" {
                let (swatches, actions): (Vec<_>, Vec<_>) = options
                    .into_iter()
                    .partition(|line| line.id.starts_with("theme:"));
                ui.set_modal_swatches(lines(swatches));
                options = actions;
            }
            ui.set_modal_apply_enabled(
                self.page == "appearance" && theme_hex(self.value("color")).is_some(),
            );
            ui.set_modal_kind(self.page.as_str().into());
            ui.set_modal_title(main_title.into());
            ui.set_modal_description(subtitle.into());
            ui.set_modal_status(self.status.as_str().into());
            ui.set_modal_items(lines(list));
            ui.set_modal_actions(lines(options));
            ui.set_modal_controls(controls(form));
            return;
        }
        ui.set_heading(main_title.into());
        ui.set_subtitle(subtitle.into());
        ui.set_controls(controls(form));
        ui.set_items(lines(list));
        ui.set_actions(lines(options));
    }
}

fn local_today() -> chrono::NaiveDate {
    f::day(f::now()).parse().expect("valid local date")
}

fn shift_period(date: chrono::NaiveDate, period: &str, step: i32) -> chrono::NaiveDate {
    let months = match period {
        "month" => 1,
        "year" => 12,
        _ => 0,
    };
    if months == 0 {
        date + chrono::Duration::days(i64::from(step) * if period == "week" { 7 } else { 1 })
    } else {
        let count = chrono::Months::new(months);
        if step < 0 {
            date - count
        } else {
            date + count
        }
    }
}

fn period_bounds(date: chrono::NaiveDate, period: &str) -> (chrono::NaiveDate, chrono::NaiveDate) {
    use chrono::Datelike;
    let from = match period {
        "week" => date - chrono::Duration::days(i64::from(date.weekday().num_days_from_monday())),
        "month" => date.with_day(1).unwrap_or(date),
        "year" => date.with_ordinal(1).unwrap_or(date),
        _ => date,
    };
    (
        from,
        shift_period(from, period, 1) - chrono::Duration::days(1),
    )
}

fn signed_balance(amount: i64) -> String {
    let value = money(amount);
    if amount > 0 {
        format!("+{value}")
    } else {
        value
    }
}

fn totals(values: &[&Value]) -> (i64, i64) {
    values
        .iter()
        .fold((0i64, 0i64), |(income, expense), r| match fld(r, "type") {
            "INCOME" => (income.saturating_add(num(r, "amount")), expense),
            "EXPENSE" => (income, expense.saturating_add(num(r, "amount"))),
            _ => (income, expense),
        })
}

fn needs_review(entry: &Value) -> bool {
    pending(entry) && matches!(fld(entry, "type"), "INCOME" | "EXPENSE")
}

fn display_entry(entry: &Value) -> Line {
    let kind = fld(entry, "type");
    let amount = num(entry, "amount");
    let category = fld(entry, "category");
    let note = fld(entry, "note");
    let label = if note.is_empty() { category } else { note };
    let detail = format!("{} · {}", f::day(num(entry, "at")), category);
    let value = match kind {
        "EXPENSE" => money(-amount),
        "INCOME" => format!("+{}", money(amount)),
        _ => money(amount),
    };
    let mut row = line(fld(entry, "id"), label, &detail, &value);
    row.pending = needs_review(entry);
    row.icon = match f::fold(category).as_str() {
        "an uong" => "food",
        "di lai" => "travel",
        "mua sam" => "bag",
        "hoa don" => "entries",
        "suc khoe" => "health",
        "giai tri" => "games",
        "thu nhap" => "wallet",
        _ => "category",
    }
    .into();
    row
}

fn theme_hex(value: &str) -> Option<&str> {
    let value = value.trim();
    let hex = value.strip_prefix('#').unwrap_or(value);
    (hex.len() == 6 && hex.bytes().all(|byte| byte.is_ascii_hexdigit())).then_some(hex)
}
