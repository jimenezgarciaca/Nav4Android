#!/usr/bin/env bash
# Instala un APK en el emulador, lo arranca en frío cinco veces (am start -W tras force-stop) y
# comprueba que sigue vivo y sin cierres. Escribe la mediana de TotalTime y, si se cierra, solo la
# pila del cierre de la propia app (el emulador no tiene datos personales).
# Uso: arranque.sh <apk> <etiqueta>
set -euo pipefail
apk="$1"
label="$2"
tools=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -n 1)
pkg=$("$tools/aapt2" dump packagename "$apk")

adb install -r "$apk" >/dev/null
comp=$(adb shell cmd package resolve-activity --brief "$pkg" | tr -d '\r' | tail -n 1)
adb logcat -c -b all || true

times=()
for _ in 1 2 3 4 5; do
  adb shell am force-stop "$pkg"
  sleep 2
  t=$(adb shell am start -W -n "$comp" | tr -d '\r' | sed -n 's/^TotalTime: //p')
  times+=("${t:-0}")
  sleep 4
done
sleep 8

median=$(printf '%s\n' "${times[@]}" | sort -n | sed -n '3p')
size=$(stat -c %s "$apk")
echo "$label: APK $size bytes; arranque en frío (ms): ${times[*]}; mediana $median"
echo "$label|$size|$median" >> "${RESULTADOS:-/dev/null}"

pid=$(adb shell pidof "$pkg" | tr -d '\r' || true)
crashes=$(adb logcat -d -b crash | grep -c "Process: $pkg" || true)
adb uninstall "$pkg" >/dev/null || true
if [ -z "$pid" ] || [ "$crashes" != 0 ]; then
  echo "::error::$label se cierra al arrancar"
  adb logcat -d -b crash | grep -A 40 "Process: $pkg" | head -n 80 || true
  exit 1
fi
