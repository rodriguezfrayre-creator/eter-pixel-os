# .eter OS — Pixel 1 (`sailfish`) Mobile Shell & Homelab

Este proyecto controla la interfaz y el comportamiento de **`.eter OS`**, el Home Launcher y sistema de control que corre 24/7 en el **Google Pixel 1 (`sailfish`, Android 10 + Magisk Root v27.0 + Debian 12 ARM64)**.

## Arquitectura en el Pixel (`<PIXEL_IP>`)
- **Resolución de pantalla:** `1080×1920` vertical (WebView Android acelerado por GPU Adreno 530 a 60 FPS, modo inmersivo total sin barras).
- **Home Launcher:** `uk.nktnet.webviewkiosk.debug/uk.nktnet.webviewkiosk.HomeActivity` apuntando a `http://127.0.0.1:8090` (sin barra de URL ni controles flotantes).
- **Daemon principal:** `/data/local/eter/eter-os-server.py` (servidor HTTP Python 3 corriendo como `root` en puerto `8090`, independiente de la app Termux).
- **Watchdog Magisk:** `/data/adb/service.d/eter-core.sh` (mantiene vivos `:8090`, `.eter Swarm :7700`, `go2rtc :1984`, `sshd :2222`, límite hardware 80% de batería, anti-Doze y montaje automático `/mnt/pc`).
- **Wallpaper activo:** `/data/local/eter/wallpaper.jpg` (servido en `GET /wallpaper.jpg`).

## Estética y comportamiento obligatorio (Port fiel de `eter-shell` / Quickshell)
- **Fuente de verdad obligatoria (leer antes de diseñar):** `<ETER_SHELL_DIR>`
  - Sistema de tema dinámico (colores, contraste WCAG, claro/oscuro desde wallpaper): `ui/Theme.qml` + `~/.config/eter/theme.json`
  - Barra superior (`✦ .eter`, kanji `一 二 三 四`, cápsula de música, estado): `ui/Bar.qml`, `ui/MusicCapsule.qml`
  - Cuaderno editorial / Paneles táctiles: `ui/Notebook.qml`, `ui/NotebookHomePage.qml`, `ui/NotebookControlPage.qml`, `ui/BookFrame.qml`, `ui/BookButton.qml`, `ui/BookSwitch.qml`, `ui/LevelSlider.qml`, `ui/EditorialRow.qml`
  - Selector de fondos estilo Light Cones (HSR): `ui/LightConeWallpaperSelector.qml`, `ui/LightConeCard.qml`, `ui/LightConeCarousel.qml`
  - Cajón de apps y paneles laterales: `ui/AppList.qml`, `ui/AppListRow.qml`, `ui/SideCenter.qml`, `ui/SideSwarm.qml`
- **Tipografías de `eter-shell`:** `Readex Pro` (UI), `Space Grotesk` (display/reloj), `JetBrainsMono` (mono/datos).
- **Objetivo:** Que el Pixel 1 (`1080×1920` táctil) se sienta como la **edición móvil nativa de `eter-shell` (Quickshell)**, no como un dashboard web genérico. Cero "AI slop".

## Reglas técnicas críticas (NO ROMPER)
1. **NUNCA llamar `/sbin/su` cuando `os.geteuid() == 0`:** `eter-os-server.py` ya corre como `root`. Invocar `/sbin/su` dispara el logger Java de Magisk y sube el load a >20 trabando el teléfono. Usa siempre `run_root()`.
2. **NUNCA heredar `LD_LIBRARY_PATH` de Termux a comandos de Android (`am`, `pm`, `settings`, `svc`, `cmd`, `monkey`):** `run_root()` ya limpia `LD_LIBRARY_PATH` y fija `PATH=/system/bin:/system/xbin:/sbin:/vendor/bin`. Si se rompe esto, ninguna app Android abrirá (`CANNOT LINK EXECUTABLE "app_process"`).
3. **Cero polling pesado:** leer batería/RAM/load directo de `/sys` y `/proc` en Python; cachear comandos `settings`/`df`/`ip` al menos 30 s.
4. **No usar `pkill -f` contra un patrón que aparezca en el mismo comando shell** (se mata a sí mismo). Usar `pkill -x python3`.
5. **Solo Python stdlib** en `eter-os-server.py` (no depender de paquetes externos).

## Flujo de despliegue y verificación
1. Edita `eter-os-server.py` en esta carpeta (`./`).
2. Valida sintaxis: `python3 -m py_compile eter-os-server.py`.
3. Despliega al Pixel y toma captura real de la pantalla:
   ```bash
   ./deploy.sh --capture
   ```
4. Inspecciona `./preview.png` para verificar que el diseño en `1080×1920` no tenga recortes, saltos de línea feos ni solapamientos.
5. Si quieres probar endpoints sin tocar la pantalla:
   - `curl -s http://<PIXEL_IP>:8090/api/status`
   - `curl -s http://<PIXEL_IP>:8090/api/apps`
   - `ssh -p 2222 root@<PIXEL_IP>` (acceso directo a Debian 12 ARM64 en el Pixel)
