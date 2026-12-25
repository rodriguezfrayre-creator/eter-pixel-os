#!/system/bin/sh
# Para sailfish Q. Ejecutar desde /data/local/eter con Android root.
set -eu
cd /data/local/eter
export PATH=/system/bin:/system/xbin:/sbin:/vendor/bin
unset LD_LIBRARY_PATH LD_PRELOAD
[ "$(id -u)" = 0 ] && [ "$(getprop ro.product.device)" = sailfish ] || exit 1
state=/data/local/eter/style-before
overlays="color.ocean icon.roundedrect icon_pack.rounded.android icon_pack.rounded.systemui icon_pack.rounded.settings"
helper() {
  CLASSPATH=/data/local/eter/Eter.dex app_process /system/bin Eter "$@"
}
# En Android Q, SystemUI también abre un banner para los canales de importancia alta.
# Mantener el ajuste anterior para poder recuperar la presentación original.
restore_popups() {
  if [ -f "$state/heads_up" ]; then
    old=$(cat "$state/heads_up")
    if [ "$old" = null ]; then settings delete global heads_up_notifications_enabled
    else settings put global heads_up_notifications_enabled "$old"; fi
    cmd appops set --user 0 os.eter.home SYSTEM_ALERT_WINDOW default
  fi
}
case "$1" in
  popups)
    [ -d "$state" ] || exit 1
    settings get secure enabled_notification_listeners | grep -Fq 'os.eter.home/os.eter.home.Notices' || exit 1
    if [ ! -f "$state/heads_up" ]; then
      settings get global heads_up_notifications_enabled > "$state/heads_up"
    fi
    cmd appops set --user 0 os.eter.home SYSTEM_ALERT_WINDOW allow
    cmd appops get --user 0 os.eter.home SYSTEM_ALERT_WINDOW | grep -q 'SYSTEM_ALERT_WINDOW: allow' || exit 1
    settings put global heads_up_notifications_enabled 0
    ;;
  restore-popups)
    restore_popups
    ;;
  apply)
    if [ ! -d "$state" ]; then
      umask 077
      mkdir -p "$state.tmp"
      cmd overlay list --user 0 > "$state.tmp/overlays"
      cmd uimode night | awk '{print $NF}' > "$state.tmp/night"
      dumpsys wallpaper | sed -n 's/.*mWallpaperComponent=ComponentInfo{\(.*\)}/\1/p' > "$state.tmp/wall"
      [ "$(cat "$state.tmp/wall")" = com.ustwo.lwp/com.ustwo.lwp.wallpapers.timelapse.TimelapseWallpaperService ] || exit 2
      settings get secure sysui_qs_tiles > "$state.tmp/tiles"
      settings get secure theme_customization_overlay_packages > "$state.tmp/theme"
      for k in window_animation_scale transition_animation_scale animator_duration_scale; do
        settings get global "$k" > "$state.tmp/$k"
      done
      mv "$state.tmp" "$state"
    fi
    settings put secure theme_customization_overlay_packages '{"android.theme.customization.accent_color":"com.android.theme.color.ocean","android.theme.customization.adaptive_icon_shape":"com.android.theme.icon.roundedrect","android.theme.customization.icon_pack.android":"com.android.theme.icon_pack.rounded.android","android.theme.customization.icon_pack.systemui":"com.android.theme.icon_pack.rounded.systemui","android.theme.customization.icon_pack.settings":"com.android.theme.icon_pack.rounded.settings"}'
    for suffix in $overlays; do cmd overlay enable --user 0 "com.android.theme.$suffix"; done
    settings put secure sysui_qs_tiles 'wifi,bt,custom(os.eter.wall/.Notebook),night,flashlight,rotation,dnd,battery,cell,airplane'
    for k in window_animation_scale transition_animation_scale animator_duration_scale; do
      settings put global "$k" 0.75
    done
    cmd uimode night no
    am broadcast --user 0 --include-stopped-packages -n os.eter.wall/.Wall --es id "${2:-original}" | grep -F "result=1"
    touch sync-android
    ;;
  restore)
    [ -d "$state" ] || exit 1
    restore_popups
    touch edge.disabled
    for pid in $(/system/bin/pgrep -f '^eter-edge([[:space:]]|$)' || true); do kill "$pid" || true; done
    rm -f sync-android
    restore_setting() {
      value=$(cat "$state/$3")
      if [ "$value" = null ]; then settings delete "$1" "$2"; else settings put "$1" "$2" "$value"; fi
    }
    restore_setting secure theme_customization_overlay_packages theme
    restore_setting secure sysui_qs_tiles tiles
    for k in window_animation_scale transition_animation_scale animator_duration_scale; do
      restore_setting global "$k" "$k" "$k"
    done
    for suffix in $overlays; do
      if ! grep -Fq "[x] com.android.theme.$suffix" "$state/overlays"; then
        cmd overlay disable --user 0 "com.android.theme.$suffix"
      fi
    done
    cmd uimode night "$(cat "$state/night")"
    helper restore "$(cat "$state/wall")"
    ;;
  *) exit 1;;
esac
