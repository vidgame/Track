//! Intègre la configuration Firebase (si présente) et, sous Windows, l'icône et les métadonnées.

fn main() {
    let out = std::env::var("OUT_DIR").expect("OUT_DIR");
    let config = std::fs::read_to_string("firebase-config.json").unwrap_or_else(|_| "{}".to_owned());
    std::fs::write(std::path::Path::new(&out).join("firebase-config.json"), config).expect("écriture de la configuration");
    println!("cargo:rerun-if-changed=firebase-config.json");
    println!("cargo:rerun-if-changed=assets/track.ico");

    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("windows") {
        let mut res = winresource::WindowsResource::new();
        res.set_icon("assets/track.ico")
            .set("ProductName", "Track Analytics")
            .set("FileDescription", "Track Analytics")
            .set("LegalCopyright", "Copyright (C) 2026 Louis Zanoni — GPL-3.0");
        if let Err(e) = res.compile() {
            println!("cargo:warning=Ressources Windows non intégrées : {e}");
        }
    }
}
