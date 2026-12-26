//! Fenetre de l'application : WebView2 affiche l'interface React et appelle le moteur Rust directement, sans serveur ni port reseau.
#![windows_subsystem = "windows"]
#![recursion_limit = "256"]

mod api;
mod base;
mod catalog;
mod config;
mod docx;
mod import;
mod layout;
mod pdf;
mod pricing;
mod quotes;
mod words;
mod xlsx;

use serde_json::json;
use std::borrow::Cow;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use tao::dpi::LogicalSize;
use tao::event::{Event, WindowEvent};
use tao::event_loop::{ControlFlow, EventLoopBuilder, EventLoopProxy};
use tao::platform::windows::IconExtWindows;
use tao::window::{Icon, WindowBuilder};
use webview2_com::Microsoft::Web::WebView2::Win32::{ICoreWebView2_7, ICoreWebView2Environment6};
use webview2_com::PrintToPdfCompletedHandler;
use windows_core::{HSTRING, Interface};
use wry::http::{Request, Response};
use wry::{NewWindowResponse, PageLoadEvent, WebContext, WebView, WebViewBuilder, WebViewExtWindows};

pub const LOGO: &[u8] = include_bytes!("../logo.png");
const ORIGIN: &str = "http://nas.localhost";

enum Action {
    /// Telechargement demande par l'interface : devis et format (pdf, docx, xlsx)
    Export(i64, String),
    /// La page a imprimer est chargee
    Loaded,
    Printed(Result<PathBuf, String>),
}

type Shared = Arc<Mutex<api::App>>;

/// « /api/quotes/12/pdf » -> (12, "pdf")
fn export_of(url: &str) -> Option<(i64, String)> {
    let (id, format) = url.strip_prefix(ORIGIN)?.strip_prefix("/api/quotes/")?.split_once('/')?;
    ["pdf", "docx", "xlsx"].contains(&format).then_some((id.parse().ok()?, format.to_owned()))
}

fn serve(app: &Shared, request: Request<Vec<u8>>) -> Response<Cow<'static, [u8]>> {
    let target = request.uri().path_and_query().map_or("/", |p| p.as_str());
    let (status, kind, body): (u16, String, Cow<'static, [u8]>) = if let Some(path) = target.strip_prefix("/api/") {
        let content_type = request.headers().get("content-type").and_then(|v| v.to_str().ok()).unwrap_or_default();
        let r = api::handle(&mut app.lock().unwrap(), request.method().as_str(), path, content_type, request.body());
        (r.status, r.content_type, r.body.into())
    } else if let Some(id) = target.strip_prefix("/print/") {
        let html = id.parse().ok().and_then(|id| quotes::load(&app.lock().unwrap().db, id).ok()).map(|q| pdf::html(&q));
        (if html.is_some() { 200 } else { 404 }, "text/html; charset=utf-8".into(), html.unwrap_or_default().into_bytes().into())
    } else {
        let (kind, body): (&str, &'static [u8]) = match target {
            "/app.js" => ("text/javascript; charset=utf-8", include_bytes!("../ui/app.js")),
            "/app.css" => ("text/css; charset=utf-8", include_bytes!("../ui/app.css")),
            "/logo.png" => ("image/png", LOGO),
            _ => ("text/html; charset=utf-8", include_bytes!("../ui/index.html")), // toutes les pages de l'interface
        };
        (200, kind.into(), body.into())
    };
    Response::builder()
        .status(status)
        .header("Content-Type", kind)
        .header("Cache-Control", "no-store")
        .header("X-Content-Type-Options", "nosniff")
        .header("Content-Security-Policy", "default-src 'self'; img-src 'self' blob: data:; style-src 'self' 'unsafe-inline'")
        .body(body)
        .unwrap()
}

/// Dossier Telechargements ; un fichier existant (peut-etre retouche dans Word) n'est jamais ecrase : « nom (2).docx ».
fn free_path(name: &str, extension: &str) -> Result<PathBuf, String> {
    let dir = PathBuf::from(std::env::var_os("USERPROFILE").ok_or("dossier de l'utilisateur introuvable")?).join("Downloads");
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let candidate = |n: u32| dir.join(if n == 1 { format!("{name}.{extension}") } else { format!("{name} ({n}).{extension}") });
    Ok((1..).map(candidate).find(|p| !p.exists()).unwrap())
}

fn export_office(app: &Shared, id: i64, format: &str) -> Result<PathBuf, String> {
    let q = load_quote(app, id)?;
    let bytes = if format == "docx" { docx::render(&q)? } else { xlsx::render(&q)? };
    let path = free_path(&q.number, format)?;
    std::fs::write(&path, bytes).map_err(|e| e.to_string())?;
    Ok(path)
}

fn load_quote(app: &Shared, id: i64) -> Result<quotes::Quote, String> {
    quotes::load(&app.lock().unwrap().db, id).map_err(|e| e.1["detail"].as_str().unwrap_or_default().to_owned())
}

fn print(view: &WebView, path: PathBuf, proxy: EventLoopProxy<Action>) -> windows_core::Result<()> {
    let file = HSTRING::from(path.as_os_str());
    let done = PrintToPdfCompletedHandler::create(Box::new(move |error, printed| {
        let result = if error.is_ok() && printed { Ok(path) } else { Err("l'impression a échoué".to_owned()) };
        let _ = proxy.send_event(Action::Printed(result));
        Ok(())
    }));
    // SAFETY: appels COM sur le fil de la fenetre, avec des objets que `view` garde en vie
    unsafe {
        let settings = view.environment().cast::<ICoreWebView2Environment6>()?.CreatePrintSettings()?;
        settings.SetShouldPrintBackgrounds(true)?;
        settings.SetPageWidth(8.27)?; // A4, en pouces ; les marges viennent de la page (@page)
        settings.SetPageHeight(11.69)?;
        view.webview().cast::<ICoreWebView2_7>()?.PrintToPdf(&file, &settings, &done)
    }
}

/// Message affiche par l'interface (components/notice.tsx).
fn notice(view: &WebView, text: &str, error: bool) {
    let _ = view.evaluate_script(&format!("window.dispatchEvent(new CustomEvent('notice', {{ detail: {} }}))", json!({ "text": text, "error": error })));
}

fn report(view: &WebView, result: Result<PathBuf, String>) {
    match result {
        Ok(path) => {
            notice(view, &format!("Enregistré dans Téléchargements : {}", path.file_name().unwrap_or_default().to_string_lossy()), false);
            let _ = std::process::Command::new("explorer").arg(path).spawn(); // ouvre avec le programme habituel
        }
        Err(e) => notice(view, &format!("Document non créé : {e}."), true),
    }
}

/// Base et reglages ; le second element est un message a montrer au demarrage.
fn start(dir: &Path) -> Result<(api::App, Option<(String, bool)>), String> {
    std::fs::create_dir_all(dir).map_err(|e| e.to_string())?;
    let config = config::Config::load(&dir.join("config.json"))?;
    let mut db = base::open(&dir.join("devis.db")).map_err(|e| format!("base de données : {e}"))?;
    let mut args = std::env::args_os().skip(1);
    let message = (args.next().is_some_and(|a| a == "--import")).then(|| {
        let file = args.next().ok_or("indiquez le fichier à importer")?;
        import::run(&mut db, &std::fs::read_to_string(file).map_err(|e| e.to_string())?)
    });
    let message = message.map(|r: Result<_, String>| match r {
        Ok((quotes, materials)) => (format!("Import terminé : {quotes} factures proforma et {materials} articles."), false),
        Err(e) => (format!("Import impossible : {e}."), true),
    });
    Ok((api::App { db, config }, message))
}

fn main() {
    // NASIMMOBILIER_DATA : autre dossier de donnees (essais)
    let dir = std::env::var_os("NASIMMOBILIER_DATA").map(PathBuf::from).unwrap_or_else(|| PathBuf::from(std::env::var_os("LOCALAPPDATA").unwrap_or_default()).join("NAS-SARRA Immobilier"));
    let started = start(&dir);

    let events = EventLoopBuilder::<Action>::with_user_event().build();
    let window = WindowBuilder::new()
        .with_title("NAS-SARRA Immobilier — Factures proforma")
        .with_inner_size(LogicalSize::new(1280.0, 860.0))
        .with_window_icon(Icon::from_resource(1, None).ok())
        .build(&events)
        .expect("fenetre");
    let mut context = WebContext::new(Some(dir.join("webview")));

    let (app, message) = match started {
        Ok((app, message)) => (Arc::new(Mutex::new(app)), message),
        Err(e) => {
            let html = format!("<meta charset=utf-8><body style='font:16px Segoe UI;padding:3em'><h2>L'application ne peut pas démarrer</h2><p>{}</p><p>Dossier : {}</p>", docx::escape(&e), docx::escape(&dir.to_string_lossy()));
            let view = WebViewBuilder::new_with_web_context(&mut context).with_html(html).build(&window).expect("WebView2");
            events.run(move |event, _, flow| {
                let _keep = (&view, &window);
                *flow = if matches!(event, Event::WindowEvent { event: WindowEvent::CloseRequested, .. }) { ControlFlow::Exit } else { ControlFlow::Wait };
            })
        }
    };

    let served = app.clone();
    let (on_link, on_window) = (events.create_proxy(), events.create_proxy());
    let ask = |proxy: &EventLoopProxy<Action>, url: &str| export_of(url).map(|(id, format)| proxy.send_event(Action::Export(id, format))).is_some();
    let startup = message.map_or(json!(null), |(text, error)| json!({ "text": text, "error": error }));
    let view = WebViewBuilder::new_with_web_context(&mut context)
        .with_custom_protocol("nas".into(), move |_, request| serve(&served, request))
        .with_initialization_script(format!("window.startupNotice = {startup}"))
        .with_navigation_handler(move |url| !ask(&on_link, &url) && url.starts_with(ORIGIN))
        .with_new_window_req_handler(move |url, _| {
            ask(&on_window, &url);
            NewWindowResponse::Deny
        })
        .with_url(ORIGIN)
        .build(&window)
        .expect("WebView2");

    let proxy = events.create_proxy();
    let mut printer: Option<(WebView, PathBuf)> = None; // page invisible, creee le temps d'une impression
    events.run(move |event, _, flow| {
        *flow = ControlFlow::Wait;
        match event {
            Event::WindowEvent { event: WindowEvent::CloseRequested, .. } => {
                window.set_visible(false);
                // l'arret de WebView2 a deja traine plusieurs minutes : au-dela de 3 s, on force (les ecritures sont deja sur le disque)
                std::thread::spawn(|| {
                    std::thread::sleep(std::time::Duration::from_secs(3));
                    std::process::exit(0);
                });
                *flow = ControlFlow::Exit;
            }
            Event::UserEvent(Action::Export(id, format)) if format == "pdf" => {
                if printer.is_some() {
                    return; // double clic : l'impression en cours suffit
                }
                let (served, loaded) = (app.clone(), proxy.clone());
                let page = load_quote(&app, id).and_then(|q| free_path(&q.number, "pdf")).and_then(|path| {
                    WebViewBuilder::new_with_web_context(&mut context)
                        .with_custom_protocol("nas".into(), move |_, request| serve(&served, request))
                        .with_visible(false)
                        .with_on_page_load_handler(move |e, _| {
                            if matches!(e, PageLoadEvent::Finished) {
                                let _ = loaded.send_event(Action::Loaded);
                            }
                        })
                        .with_url(format!("{ORIGIN}/print/{id}"))
                        .build_as_child(&window)
                        .map(|w| (w, path))
                        .map_err(|e| e.to_string())
                });
                match page {
                    Ok(p) => printer = Some(p),
                    Err(e) => report(&view, Err(e)),
                }
            }
            Event::UserEvent(Action::Export(id, format)) => report(&view, export_office(&app, id, &format)),
            Event::UserEvent(Action::Loaded) => {
                if let Some(Err(e)) = printer.as_ref().map(|(w, path)| print(w, path.clone(), proxy.clone())) {
                    printer = None;
                    report(&view, Err(e.to_string()));
                }
            }
            Event::UserEvent(Action::Printed(result)) => {
                printer = None;
                report(&view, result);
            }
            _ => {}
        }
    });
}
