//! Rapport PDF (provisoire).

use crate::page::Page;

pub struct Report {
    pub page: Page,
    pub notices: Vec<String>,
    pub footer: String,
}

pub fn render(_report: &Report) -> Result<Vec<u8>, String> {
    Err("Rapport PDF indisponible.".into())
}
