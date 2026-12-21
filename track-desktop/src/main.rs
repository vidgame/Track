//! Track Analytics — point d'entrée de l'application PC.

#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]

use eframe::egui;
use std::path::PathBuf;
use std::sync::Arc;
use track_desktop::backend::Backend;
use track_desktop::cloud::{CloudConfig, NetHttp};
use track_desktop::instance::{self, Instance};
use track_desktop::prefs::WindowState;
use track_desktop::storage::{KeyStore, Storage, SystemKeyring};
use track_desktop::ui::{self, App, FileDialogs, NativeDialogs};

const ICON: &[u8] = include_bytes!("../assets/track.png");

/// Options du test de fumée : uniquement dans les builds de développement, comme Electron
/// (`!app.isPackaged`).
fn smoke_dir() -> Option<PathBuf> {
    if !cfg!(debug_assertions) {
        return None;
    }
    let args: Vec<String> = std::env::args().collect();
    if !args.iter().any(|a| a == "--smoke-test") {
        return None;
    }
    let dir = args.iter().find_map(|a| a.strip_prefix("--smoke-dir=")).map(PathBuf::from);
    Some(dir.unwrap_or_else(|| std::env::temp_dir().join("track-smoke")))
}

/// Fichier donné au lancement : « Ouvrir avec Track Analytics », ou un export déposé sur l'icône
/// de l'exécutable. Les options (`--…`) sont ignorées.
fn file_argument() -> Option<PathBuf> {
    std::env::args_os().skip(1).map(PathBuf::from).find(|p| !p.to_string_lossy().starts_with("--") && p.is_file())
}

fn main() {
    let smoke = smoke_dir();
    let open_file = if smoke.is_none() { file_argument() } else { None };
    let Some(profile) = (match &smoke {
        Some(dir) => Some(std::path::absolute(dir).unwrap_or_else(|_| dir.clone())),
        None => Storage::default_dir(),
    }) else {
        eprintln!("Dossier de profil introuvable.");
        std::process::exit(1);
    };

    // Une seule fenêtre : une seconde instance réveille la première (en lui passant son fichier)
    // puis se ferme.
    let mut primary = None;
    if smoke.is_none() {
        match instance::acquire(&profile, open_file.as_deref()) {
            Instance::Primary(p) => primary = Some(p),
            Instance::Secondary => return,
        }
    }

    let keys: Box<dyn KeyStore> = if smoke.is_some() { Box::new(track_desktop::storage::MemoryKeyring::default()) } else { Box::new(SystemKeyring) };
    let backend = Arc::new(Backend::new(
        Storage::new(profile.clone(), keys),
        CloudConfig::load(Some(&profile)),
        Arc::new(NetHttp::new()),
        Box::new(track_desktop::login::open_in_browser),
    ));

    let (smoke_state, dialogs): (Option<ui::smoke::Smoke>, Box<dyn FileDialogs>) = match &smoke {
        Some(dir) => match ui::smoke::Smoke::new(&profile) {
            Ok((s, d)) => (Some(s), Box::new(d)),
            Err(e) => {
                eprintln!("Test de fumée impossible ({}) : {e}", dir.display());
                std::process::exit(1);
            }
        },
        None => (None, Box::new(NativeDialogs)),
    };

    // Taille et agrandissement du dernier arrêt ; au tout premier lancement, l'app s'adapte à l'écran.
    let window = if smoke.is_none() { WindowState::load(&profile) } else { None };
    let mut viewport = egui::ViewportBuilder::default()
        .with_title("Track Analytics")
        .with_app_id("track-analytics")
        .with_inner_size(window.map_or(WindowState::DEFAULT, |w| w.size))
        .with_min_inner_size(WindowState::MIN)
        .with_maximized(window.is_some_and(|w| w.maximized));
    let fit_window = window.is_none() && smoke.is_none();
    if let Ok(icon) = eframe::icon_data::from_png_bytes(ICON) {
        viewport = viewport.with_icon(Arc::new(icon));
    }
    let options = eframe::NativeOptions {
        viewport,
        // Pas d'anticrénelage multi-échantillon ni de tampon de profondeur : egui n'en a pas besoin.
        multisampling: 0,
        depth_buffer: 0,
        stencil_buffer: 0,
        persist_window: false,
        ..Default::default()
    };

    let (files_tx, files_rx) = std::sync::mpsc::channel();
    let guard = &mut primary;
    let result = eframe::run_native(
        "Track Analytics",
        options,
        Box::new(move |cc| {
            if let Some(p) = guard.as_mut() {
                let ctx = cc.egui_ctx.clone();
                let opened = files_tx.clone();
                p.serve(move |file| {
                    if let Some(path) = file {
                        let _ = opened.send(path);
                    }
                    ctx.send_viewport_cmd(egui::ViewportCommand::Minimized(false));
                    ctx.send_viewport_cmd(egui::ViewportCommand::Visible(true));
                    ctx.send_viewport_cmd(egui::ViewportCommand::Focus);
                    ctx.request_repaint();
                });
            }
            let mut app = App::new(cc, backend, dialogs, smoke_state);
            // Taille d'affichage choisie au dernier lancement (Ctrl + / Ctrl −, Ctrl 0).
            if let Some(w) = window {
                app.restore_zoom(w.zoom);
            }
            app.receive_files(files_rx);
            if let Some(path) = open_file {
                app.open_on_start(path);
            }
            if fit_window {
                app.fit_window_to_screen();
            }
            Ok(Box::new(app))
        }),
    );
    // Le verrou d'instance est gardé jusqu'à la fermeture de la fenêtre.
    drop(primary);
    if let Err(e) = result {
        eprintln!("Impossible d'ouvrir la fenêtre : {e}");
        std::process::exit(1);
    }
    if smoke.is_some() {
        std::process::exit(ui::smoke::EXIT_CODE.load(std::sync::atomic::Ordering::SeqCst));
    }
}
