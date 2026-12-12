fn main() {
    #[cfg(feature = "ui")]
    slint_build::compile("ui/app.slint").expect("compile Slint UI");
}
