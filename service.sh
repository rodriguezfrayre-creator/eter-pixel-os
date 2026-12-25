#!/system/bin/sh
export PATH=/system/bin:/system/xbin:/sbin:/vendor/bin
unset LD_LIBRARY_PATH
while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 2; done
sleep 6

settings put global wifi_sleep_policy 2
dumpsys deviceidle disable >/dev/null 2>&1
dumpsys deviceidle whitelist +com.termux +com.termux.x11 +com.termux.boot +os.eter.home +uk.nktnet.webviewkiosk.debug >/dev/null 2>&1
echo eter_homelab > /sys/power/wake_lock 2>/dev/null || true

protect_oom() {
  for pid in $(/system/bin/pgrep -f "$1" 2>/dev/null); do
    echo -900 > /proc/$pid/oom_score_adj 2>/dev/null || true
  done
}

# El shell de Magisk usa BusyBox. Leer LISTEN evita confundir el nombre
# del proceso con el del wrapper o lanzar otra copia sobre un puerto activo.
listening() {
  /system/bin/grep -qE ":$1[[:space:]]+[0-9A-F]+:[0-9A-F]+[[:space:]]+0A[[:space:]]" /proc/net/tcp /proc/net/tcp6
}

while true; do
  CAP=$(cat /sys/class/power_supply/battery/capacity 2>/dev/null)
  if [ -n "$CAP" ]; then
    if [ "$CAP" -ge 80 ]; then
      echo 0 > /sys/class/power_supply/battery/battery_charging_enabled 2>/dev/null
    elif [ "$CAP" -le 72 ]; then
      echo 1 > /sys/class/power_supply/battery/battery_charging_enabled 2>/dev/null
    fi
  fi

  if ! listening 1F9A && ! /system/bin/pgrep -x python3 >/dev/null; then
    LD_LIBRARY_PATH=/data/data/com.termux/files/usr/lib setsid /data/data/com.termux/files/usr/bin/python3 /data/local/eter/eter-os-server.py </dev/null >/data/local/eter/eter-os.log 2>&1 &
  fi
  listening 08AE || /data/local/bin/debian "mkdir -p /run/sshd && /usr/sbin/sshd -p 2222"
  listening 07C0 || /data/local/bin/debian "setsid /usr/local/bin/go2rtc -config /etc/go2rtc.yaml </dev/null >/var/log/go2rtc.log 2>&1 &"
  listening 1E14 || /data/local/bin/debian "cd /opt/eter-swarm && setsid /opt/eter-swarm/.venv/bin/python -m uvicorn server:app --host 0.0.0.0 --port 7700 </dev/null >/var/log/eter-swarm.log 2>&1 &"

  if [ -n "${PC_IP:-}" ] && ping -c 1 -W 1 "$PC_IP" >/dev/null 2>&1; then
    /data/local/bin/debian "mountpoint -q /mnt/pc || /usr/local/bin/mount-pc >/dev/null 2>&1"
  else
    /data/local/bin/debian "mountpoint -q /mnt/pc && umount -l /mnt/pc 2>/dev/null || true"
  fi

  protect_oom "eter-os-server.py"
  protect_oom "uvicorn"
  protect_oom "go2rtc"
  protect_oom "sshd"
  sleep 60
done &
