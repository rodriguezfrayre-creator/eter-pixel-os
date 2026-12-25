#!/usr/bin/env bash
# Instalar solo en el Pixel 1 de este proyecto. Reinicio separado de la copia.
set -euo pipefail
[[ "$(adb shell getprop ro.product.device)" == sailfish ]]
[[ "$(adb shell getprop ro.build.version.sdk)" == 29 ]]
stage=$(adb shell mktemp -d /data/local/tmp/eter.XXXXXX)
[[ "$stage" =~ ^/data/local/tmp/eter\.[a-zA-Z0-9]+$ ]]
trap 'adb shell "rm -rf $stage"' EXIT
adb push "$1/eter-paper" "$stage/" >/dev/null
root=(sh)
if [[ "$(adb shell id -u)" != 0 ]]; then root=(su -c sh); fi
adb shell -T "${root[@]}" <<EOF
set -e
cd /data/adb/modules
test ! -e eter-paper
test -d eter-core
cp -R "$stage/eter-paper" /data/adb/eter-paper-new
cd /data/adb/eter-paper-new
chown -R 0:0 .
find . -type f -exec chmod 0644 {} +
find . -type d -exec chmod 0755 {} +
chcon -R u:object_r:system_file:s0 system
chcon -R u:object_r:vendor_overlay_file:s0 system/product/overlay
ls -lZ system/product/overlay
mv /data/adb/eter-paper-new /data/adb/modules/eter-paper
sync
EOF
