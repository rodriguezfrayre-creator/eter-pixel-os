#!/usr/bin/env bash
# Instala juntos el servidor y sus recursos locales. No modifica fondos ni selección.
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
PIXEL_IP="${PIXEL_IP:-192.168.1.100}"
cd "$DIR"
python3 -m py_compile eter-os-server.py nfc_api.py
if ! adb get-state >/dev/null 2>&1; then
  if [[ "${1:-}" == "--capture" ]]; then
    echo "La captura real requiere ADB conectado al Pixel" >&2
    exit 1
  fi
  scp -r -P 2222 eter-os-server.py nfc_api.py assets "root@$PIXEL_IP:/opt/eter-os/"
  echo "Copia en Debian preparada. Conecta ADB para instalar en Android."
  exit 0
fi
[[ "$(adb shell getprop ro.product.device | tr -d '\r')" == sailfish ]] || { echo "El dispositivo no es sailfish"; exit 1; }
echo "[deploy] Pixel 1 · ADB"
# Clave compartida con el PC. Se crea una vez y nunca se imprime.
token="$HOME/.config/eter/nfc-token"
[[ -s "$token" ]] || (umask 077; mkdir -p "${token%/*}"; python3 -c 'import secrets; print(secrets.token_hex(32))' > "$token")
stage=$(adb shell mktemp -d /data/local/tmp/eter.XXXXXX | tr -d '\r')
[[ "$stage" =~ ^/data/local/tmp/eter\.[a-zA-Z0-9]+$ ]]
trap 'adb shell "rm -rf $stage"' EXIT
adb push eter-os-server.py nfc_api.py android/Eter.dex android/Edge.dex android/edge/eter-edge.sh android/style.sh assets "$token" "$stage/" >/dev/null
# El shell ADB habitual es uid 2000. Elevar una sola vez y solo si hace falta.
root=(sh)
if [[ "$(adb shell id -u | tr -d '\r')" != 0 ]]; then root=(su -c sh); fi
adb shell -T "${root[@]}" <<EOF
set -e
cd /data/local/eter
cp -R "$stage/assets" .
cp "$stage/style.sh" "$stage/Eter.dex" .
chmod 444 Eter.dex
(umask 077; cat "$stage/nfc-token" > nfc-token.new)
mv nfc-token.new nfc-token
cp "$stage/nfc_api.py" nfc_api.new
chmod 644 nfc_api.new
mv nfc_api.new nfc_api.py
cp "$stage/eter-os-server.py" server.new
chmod 755 server.new
mv server.new eter-os-server.py
for pid in \$(pgrep -x python3 || true); do
  if grep -aq '/data/local/eter/eter-os-server.py' /proc/\$pid/cmdline; then kill "\$pid"; fi
done
sleep 0.5
LD_LIBRARY_PATH=/data/data/com.termux/files/usr/lib setsid /data/data/com.termux/files/usr/bin/python3 /data/local/eter/eter-os-server.py </dev/null >/data/local/eter/eter-os.log 2>&1 &
EOF
sleep 0.8
port=$(adb forward tcp:0 tcp:8090)
trap 'adb forward --remove tcp:"$port"; adb shell "rm -rf $stage"' EXIT
curl -fsS --retry 5 --retry-all-errors --retry-delay 1 --max-time 8 "http://127.0.0.1:$port/api/status"
echo
for app in Wall Home; do
  apk="android/$app.apk"
  hash=$(sha256sum "$apk" | cut -d' ' -f1)
  pkg="os.eter.${app,,}"
  if ! adb shell pm path "$pkg" | grep -q package: || [[ "$(adb shell cat /data/local/tmp/eter-$app.sha 2>/dev/null || true)" != "$hash" ]]; then
    adb install --no-incremental -r "$apk"
    if [[ "$app" == "Home" ]]; then
      # Compile this launcher at install time, including code outside the ART profile.
      adb shell cmd package compile -m speed -f "$pkg"
    fi
    adb shell "echo $hash > /data/local/tmp/eter-$app.sha"
  fi
done
# El receptor de gestos solo se activa después de instalar su actividad privada.
adb shell -T "${root[@]}" <<EOF
set -e
cd /data/local/eter
test "\$(getprop ro.build.version.sdk)" = 29
test -d /data/adb/service.d
cp "$stage/Edge.dex" Edge.new
chmod 444 Edge.new
mv -f Edge.new Edge.dex
cp "$stage/eter-edge.sh" /data/adb/service.d/eter-edge.sh.new
chmod 755 /data/adb/service.d/eter-edge.sh.new
mv /data/adb/service.d/eter-edge.sh.new /data/adb/service.d/eter-edge.sh
for pid in \$(/system/bin/pgrep -f '^eter-edge([[:space:]]|$)' || true); do
    kill "\$pid" || true
done
sleep .3
/system/bin/sh /data/adb/service.d/eter-edge.sh
sleep 1
if [ ! -f edge.disabled ]; then
    /system/bin/pgrep -f '^eter-edge([[:space:]]|$)' >/dev/null || { cat edge.log; exit 1; }
fi
EOF
adb shell cmd package set-home-activity --user 0 os.eter.home/.HomeActivity
adb shell am force-stop uk.nktnet.webviewkiosk.debug
adb shell input keyevent KEYCODE_WAKEUP
if adb shell dumpsys window policy | grep -q 'secure=false'; then adb shell wm dismiss-keyguard; fi
adb shell input keyevent KEYCODE_HOME
if [[ "${1:-}" == --capture ]]; then
  sleep 4
  adb shell dumpsys activity activities | grep "mResumedActivity.*os.eter.home/" || { echo "El launcher nativo no está en primer plano"; exit 1; }
  adb exec-out screencap -p > preview.png
  file preview.png
fi
