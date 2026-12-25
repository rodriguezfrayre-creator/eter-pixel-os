# .eter OS en Pixel 1

El equipo es un Pixel sailfish con Android 10, Magisk 27 y Debian 12 ARM64. El inicio predeterminado ahora es `os.eter.home/.HomeActivity`. Android dibuja las vistas y reconoce los gestos. La app obtiene los paquetes e iconos de Android y usa la API local en el puerto 8090 para el estado del equipo y las acciones privilegiadas. WebView Kiosk sigue instalado como alternativa.

La barra cambia de página con 一, 二, 三 y 四. También puedes deslizar el cuaderno a los lados. En Control, una pulsación larga sobre Wi-Fi o Bluetooth abre sus ajustes. Fondos y apariencia permite elegir el fondo y el modo de color. En los ajustes rápidos del sistema, la estrella .eter regresa a Inicio.

## Fondos y foto de perfil

Toca el fondo de Inicio o entra por Control y abre Fondos y apariencia. En la barra superior de Light Cones, pulsa **＋ Agregar**. El selector de Android concede acceso a la imagen elegida. Puedes arrastrarla, pellizcar para acercar o usar los botones de zoom. El recuadro vertical corresponde al fondo de 1080 × 1920.

Al terminar cada ajuste, el editor analiza la zona visible. Propone un color de acento y muestra hasta cinco muestras de tonos distintos. Toca una para elegirla. El modo Auto selecciona papel claro u oscuro según el brillo del encuadre. Un modo manual conserva tu preferencia. El botón **Agregar** guarda la copia en el carrusel y **Equipar** la aplica a Inicio y al bloqueo de Android. La paleta de .eter se comparte con el cuaderno superior y los avisos emergentes. Para quitar una copia importada, equipa otro fondo y pulsa **Quitar** y **Confirmar** en la tarjeta de la copia. El archivo de origen queda intacto.

Toca la foto de perfil en Inicio o Control. Pulsa **Elegir otra foto**, encuadra y pulsa **Guardar**. Puedes volver a editar el encuadre. **Original** y **Guardar** recuperan el avatar inicial de .eter. El avatar solo identifica el perfil local de .eter.

Las copias se almacenan en el directorio privado de `os.eter.home`. Se conserva una versión redimensionada de la foto para ajustar el zoom y una versión recortada de cada fondo. No se necesita acceso a toda la galería. El servidor de la red local y el kiosco de respaldo solo manejan los fondos incluidos. Borrar los datos de la aplicación o desinstalarla elimina las copias privadas. El despliegue normal las conserva.

## Cuaderno superior

Con el teléfono desbloqueado, desliza hacia abajo desde el centro del borde superior. También se abre al bajar desde la píldora en Inicio. Sube el cuaderno, toca el fondo, pulsa Atrás o toca la cruz para regresar. La estrella .eter abre Inicio y el botón de paisaje abre Fondos. El círculo bicolor alterna Auto, Claro, Oscuro y Más oscuro.

El panel usa el mismo código de color y las preferencias del launcher. Se actualiza al equipar un fondo en Light Cones. La parte superior pertenece a una actividad nativa privada de .eter, independiente de la app que estuvieras usando. La vista previa enseña el último aviso descartable y, si solo quedan avisos fijos, el más reciente de ellos. El contador incluye ambas clases de avisos activos. Las esquinas superiores conservan el acceso a la bandeja de Android.

### Notificaciones

Toca la vista previa, Notificaciones o la campana de Control para entrar en la lista. Toca una tarjeta para abrir su destino o su icono para filtrar por aplicación. «Ver todas» quita el filtro. La cruz de cada tarjeta descarta el aviso en Android. «Limpiar» pide confirmación y se aplica al grupo seleccionado, incluidos los avisos que quedan fuera de la pantalla. Las tarjetas de «En curso» permanecen fijas. La flecha de Control vuelve a los ajustes rápidos del cuaderno.

El servicio nativo `os.eter.home/.Notices` usa el acceso a notificaciones de Android, que permite leer y descartar avisos. La lista completa se consulta solo mientras el panel está visible y el Pixel desbloqueado. Los cambios se reciben por eventos. El launcher no escribe un historial ni envía el contenido por HTTP. No se incluye el texto de los avisos en la API de estado.

### Avisos emergentes de .eter

Con el Pixel desbloqueado, los avisos nuevos aparecen bajo la barra, hasta tres a la vez. La tarjeta usa el papel y el acento del fondo equipado. Tócala para abrir el aviso. La cruz descarta la notificación en Android. Desliza la tarjeta a un lado o espera cinco segundos para ocultarla y conservar el aviso en el cuaderno. Si mantienes el dedo encima, se pausa el temporizador.

El servicio usa el permiso «Mostrar sobre otras aplicaciones». Android puede impedir estas ventanas sobre pantallas protegidas. Se omiten los resúmenes de grupo, los avisos permanentes, los canales de importancia baja o mínima y los avisos con acción de pantalla completa. Con No molestar o la pantalla apagada no se muestran tarjetas.

El ajuste global `heads_up_notifications_enabled` se desactiva para evitar que aparezcan dos banners. Se guarda su valor anterior en `/data/local/eter/style-before/heads_up`. Si quitas permisos o desinstalas .eter, restaura antes los banners de Android. Para hacerlo sin cambiar el cuaderno, ejecuta este comando desde una consola root del Pixel.

```sh
/system/bin/sh /data/local/eter/style.sh restore-popups
```

Para volver a usar los avisos de .eter, ejecuta `/system/bin/sh /data/local/eter/style.sh popups` desde esa consola con el acceso a notificaciones habilitado. El despliegue ordinario respeta los permisos existentes.

### Acceso a notificaciones

Puedes habilitar o revocar el permiso en Ajustes, Aplicaciones y notificaciones, Acceso especial, Acceso a notificaciones, .eter · Cuaderno. El despliegue conserva la decisión. Para retirar el acceso por ADB, ejecuta lo siguiente.

```bash
adb shell cmd notification disallow_listener os.eter.home/os.eter.home.Notices 0
```

El proceso eter-edge se inicia desde `/data/adb/service.d/eter-edge.sh` y recibe gestos en una franja de 18 dp. Deja libres 20 dp en cada extremo. No abre el cuaderno con la pantalla bloqueada. Si el proceso termina, Android recupera la zona. Para desactivarlo sin alterar el tema, desde una consola root del Pixel ejecuta este bloque.

```sh
touch /data/local/eter/edge.disabled
for pid in $(/system/bin/pgrep -f '^eter-edge([[:space:]]|$)'); do kill "$pid"; done
```

Para volver a activarlo desde esa misma consola, ejecuta lo siguiente.

```sh
rm -f /data/local/eter/edge.disabled
/system/bin/sh /data/adb/service.d/eter-edge.sh
```

## Componentes

- `android/home/` contiene las vistas, los gestos y la paleta del cuaderno. El acento cambia con el fondo.
- `android/wallpaper/` aplica los fondos y proporciona el botón del panel de Android.
- `android/rom/` genera el módulo Magisk `eter-paper` con fuentes, animación y recursos para Android, SystemUI y Ajustes. La bandeja de notificaciones de respaldo usa la paleta cian clara y oscura. Las aplicaciones que dibujan sus propios controles pueden conservar su apariencia.
- `eter-os-server.py` usa solo la biblioteca estándar. La interfaz de respaldo está en `assets/`. Los datos de estado se pueden leer en la red local. Mantén el puerto 8090 en una red de confianza.
- `service.sh` corresponde a `/data/adb/service.d/eter-core.sh` y `android/debian` a `/data/local/bin/debian`. Mantén una única instancia del supervisor. El montaje de X11 se comprueba en `/proc/self/mountinfo` porque origen y destino comparten sistema de archivos.

## Actualizar el inicio y el servidor

Para volver a compilar las APK se requieren JDK 17, SDK 34, Build Tools 34.0.0, fontTools con Brotli, las fuentes locales indicadas en los scripts y la clave original. Configura JAVA_HOME, ANDROID_HOME, ETER_KEY y ETER_PASS en el entorno local y mantén las credenciales privadas.

```bash
./android/home/build.sh
./android/edge/build.sh
./android/build.sh
```

Con las APK ya compiladas y el Pixel conectado por USB con ADB autorizado, ejecuta desde la carpeta del proyecto lo siguiente.

```bash
python3 -m py_compile eter-os-server.py
./deploy.sh --capture
```

El despliegue actualiza los recursos, reinicia el servidor, instala las APK que cambiaron y selecciona el inicio .eter. La captura se guarda en `preview.png`. También instala el gesto superior en service.d y conserva el supervisor de Debian y el módulo de recursos. Para compilar el módulo aparte, usa `python3 android/rom/build.py DIRECTORIO_DE_SALIDA` con ImageMagick y el entorno de firma. El instalador del módulo está pensado para la primera instalación y rechaza sobrescribir el módulo activo.

## Verificación

```bash
adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
adb shell cmd overlay list --user 0 | grep os.eter.paper
curl -fsS http://<PIXEL_IP>:8090/api/status
```

Se esperan HomeActivity, tres recursos marcados con [x] y los campos swarm, cameras, ssh y debian activos. Tras un reinicio, espera a que Android complete el arranque y el supervisor inicie los servicios.

## Recuperar la apariencia anterior

Estas instrucciones son opcionales y específicas de este Pixel. El estado anterior se guardó en `/data/local/eter/style-before/`. La reversión completa no se ha ensayado. Los archivos .bak de arranque son históricos y restaurarlos podría volver a causar montajes duplicados o conflictos de procesos.

Para volver solo al inicio de fábrica, selecciona Pixel Launcher en las aplicaciones predeterminadas o ejecuta por ADB lo siguiente.

```bash
adb shell cmd package set-home-activity --user 0 com.google.android.apps.nexuslauncher/.NexusLauncherActivity
adb shell input keyevent KEYCODE_HOME
```

El inicio que usaba este equipo antes del cambio era `uk.nktnet.webviewkiosk.debug/uk.nktnet.webviewkiosk.HomeActivity`. Puedes sustituir el componente de Pixel Launcher por ese identificador para recuperar el kiosco. El servidor seguirá sirviendo la interfaz web actualizada.

Para retirar también el tema, revoca el acceso a notificaciones como se indica arriba y ejecuta el siguiente bloque desde Bash con ADB autorizado. Conserva el módulo eter-core, Debian y sus datos. El script intenta recuperar el fondo animado original Timelapse y los ajustes guardados.

```bash
root=(sh)
if [[ "$(adb shell id -u | tr -d '\r')" != 0 ]]; then root=(su -c sh); fi
adb shell -T "${root[@]}" <<'ANDROID'
set -e
cd /data/local/eter
test -d style-before
test -d /data/adb/modules/eter-paper
touch /data/adb/modules/eter-paper/disable
for part in systemui settings framework; do
  cmd overlay disable --user 0 "os.eter.paper.$part"
done
/system/bin/sh style.sh restore
ANDROID
```

Comprueba el resultado antes de reiniciar. El siguiente reinicio normal retirará las fuentes y la animación del módulo. Durante el reinicio se interrumpen temporalmente Swarm, las cámaras y SSH.
