#[tauri::command]
fn should_open_home() -> bool {
  if std::env::var("OPEN_HOME")
    .map(|v| v == "1" || v.eq_ignore_ascii_case("true"))
    .unwrap_or(false)
  {
    return true;
  }
  std::env::args().any(|a| a == "--home")
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
  tauri::Builder::default()
    .setup(|app| {
      if cfg!(debug_assertions) {
        app.handle().plugin(
          tauri_plugin_log::Builder::default()
            .level(log::LevelFilter::Info)
            .build(),
        )?;
      }
      Ok(())
    })
    .invoke_handler(tauri::generate_handler![should_open_home])
    .run(tauri::generate_context!())
    .expect("error while running tauri application");
}
