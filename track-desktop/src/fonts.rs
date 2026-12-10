//! Polices du système : Inter si elle est installée (police de la version Electron), sinon Segoe UI
//! sous Windows, DejaVu/Noto/Liberation sous Linux, Arial sous macOS. Une police de symboles
//! complète les flèches et pictogrammes. Aucune police n'est embarquée dans l'exécutable ; les
//! fichiers sont lus une seule fois et partagés entre l'interface et le rapport PDF.

use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::{Arc, OnceLock};

#[derive(Clone)]
pub struct FontFile {
    pub bytes: Arc<Vec<u8>>,
    pub path: PathBuf,
}

impl std::fmt::Debug for FontFile {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("FontFile").field("path", &self.path).field("len", &self.bytes.len()).finish()
    }
}

#[derive(Debug, Default)]
pub struct SystemFonts {
    pub regular: Option<FontFile>,
    pub bold: Option<FontFile>,
    pub symbols: Option<FontFile>,
}

const REGULAR: &[&str] = &[
    "Inter-Regular.ttf",
    "Inter-Regular.otf",
    "segoeui.ttf",
    "DejaVuSans.ttf",
    "NotoSans-Regular.ttf",
    "LiberationSans-Regular.ttf",
    "Arial.ttf",
    "arial.ttf",
];
const BOLD: &[&str] = &[
    "Inter-SemiBold.ttf",
    "Inter-SemiBold.otf",
    "seguisb.ttf",
    "segoeuib.ttf",
    "DejaVuSans-Bold.ttf",
    "NotoSans-SemiBold.ttf",
    "NotoSans-Bold.ttf",
    "LiberationSans-Bold.ttf",
    "Arial Bold.ttf",
    "arialbd.ttf",
];
const SYMBOLS: &[&str] = &["seguisym.ttf", "DejaVuSans.ttf", "NotoSansSymbols2-Regular.ttf", "Apple Symbols.ttf"];

fn font_dirs() -> Vec<PathBuf> {
    let mut dirs = Vec::new();
    if cfg!(windows) {
        let windir = std::env::var_os("WINDIR").map_or_else(|| PathBuf::from(r"C:\Windows"), PathBuf::from);
        dirs.push(windir.join("Fonts"));
        if let Some(local) = std::env::var_os("LOCALAPPDATA") {
            dirs.push(PathBuf::from(local).join(r"Microsoft\Windows\Fonts"));
        }
    } else if cfg!(target_os = "macos") {
        if let Some(home) = std::env::var_os("HOME") {
            dirs.push(PathBuf::from(home).join("Library/Fonts"));
        }
        dirs.extend(["/Library/Fonts", "/System/Library/Fonts", "/System/Library/Fonts/Supplemental"].map(PathBuf::from));
    } else {
        if let Some(home) = std::env::var_os("HOME") {
            let home = PathBuf::from(home);
            dirs.push(home.join(".local/share/fonts"));
            dirs.push(home.join(".fonts"));
        }
        if let Some(data) = std::env::var_os("XDG_DATA_HOME") {
            dirs.push(PathBuf::from(data).join("fonts"));
        }
        dirs.extend(["/usr/local/share/fonts", "/usr/share/fonts"].map(PathBuf::from));
    }
    dirs
}

/// Index nom de fichier → chemin des polices recherchées (exploration limitée en profondeur).
fn index(dirs: &[PathBuf]) -> HashMap<String, PathBuf> {
    let wanted: Vec<&str> = REGULAR.iter().chain(BOLD).chain(SYMBOLS).copied().collect();
    let mut found = HashMap::new();
    fn walk(dir: &Path, depth: u32, wanted: &[&str], found: &mut HashMap<String, PathBuf>) {
        let Ok(entries) = std::fs::read_dir(dir) else { return };
        for entry in entries.flatten() {
            let path = entry.path();
            let Ok(kind) = entry.file_type() else { continue };
            if kind.is_dir() {
                if depth < 4 {
                    walk(&path, depth + 1, wanted, found);
                }
            } else if let Some(name) = path.file_name().and_then(|n| n.to_str())
                && wanted.iter().any(|w| w.eq_ignore_ascii_case(name))
            {
                found.entry(name.to_ascii_lowercase()).or_insert(path);
            }
        }
    }
    for d in dirs {
        walk(d, 0, &wanted, &mut found);
    }
    found
}

fn first(found: &HashMap<String, PathBuf>, names: &[&str]) -> Option<FontFile> {
    names.iter().find_map(|n| {
        let path = found.get(&n.to_ascii_lowercase())?;
        let bytes = std::fs::read(path).ok()?;
        ttf_parser::Face::parse(&bytes, 0).ok()?;
        Some(FontFile { bytes: Arc::new(bytes), path: path.clone() })
    })
}

/// Polices trouvées (recherche faite une seule fois).
pub fn system() -> &'static SystemFonts {
    static FONTS: OnceLock<SystemFonts> = OnceLock::new();
    FONTS.get_or_init(|| {
        let found = index(&font_dirs());
        let regular = first(&found, REGULAR);
        // Graisse cohérente : Inter régulière avec Inter semi-grasse, etc.
        let family = regular.as_ref().and_then(|r| r.path.file_name()).and_then(|n| n.to_str()).unwrap_or("");
        let bold_names: Vec<&str> =
            if family.starts_with("Inter") { BOLD.to_vec() } else { BOLD.iter().copied().filter(|n| !n.starts_with("Inter")).collect() };
        let bold = first(&found, &bold_names);
        let symbols = first(&found, SYMBOLS).filter(|s| regular.as_ref().is_none_or(|r| r.path != s.path));
        SystemFonts { regular, bold, symbols }
    })
}
