#!/system/bin/sh
# Entrada independiente de Magisk. Al salir el proceso vuelve el gesto de Android.
export PATH=/system/bin:/system/xbin:/sbin:/vendor/bin
unset LD_LIBRARY_PATH LD_PRELOAD
cd /data/local/eter || exit 1
[ "$(getprop ro.product.device)" = sailfish ] && [ "$(getprop ro.build.version.sdk)" = 29 ] || exit 1
[ -f Edge.dex ] && [ ! -f edge.disabled ] || exit 0
(
    while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 3; done
    [ ! -f edge.disabled ] || exit 0
    /system/bin/pgrep -f '^eter-edge([[:space:]]|$)' >/dev/null && exit 0
    pm path os.eter.home | grep -q '^package:' || exit 1
    export CLASSPATH=/data/local/eter/Edge.dex
    exec /system/bin/app_process /system/bin --nice-name=eter-edge Edge
) </dev/null >edge.log 2>&1 &
