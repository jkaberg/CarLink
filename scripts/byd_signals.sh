#!/usr/bin/env bash
# Finds which BYD value follows the headlights, and whether the odometer is readable (jkaberg/CarLink#3).
# Only reads: `service call autoservice 5` is getInt. Park the car, run it, then switch the lights
# auto > off > side lights > low beam, about ten seconds each, and say the position out loud or note the
# time: every change is printed with the car's clock. Ctrl-C ends it.
#
#   scripts/byd_signals.sh <ip:port>
#
# Ids: BYDAutoFeatureIds (github.com/tonysmith1sme/Car-Staus-Helper), device 1004 = light, 1014 = statistic.
# The small numbers are the CAN cars' (DiLink 3), the large ones mostly CAN-FD's; which answer is the question.
set -euo pipefail
[ $# = 1 ] || { sed -n '2,10p' "$0"; exit 2; }
ADB="${ADB:-$HOME/android-sdk/platform-tools/adb}"

# As an argument, not on stdin: Android's `settings` would read the rest of the script.
car=$(cat <<'CAR'
get() { service call autoservice 5 i32 "$1" i32 "$2" | sed -n "s/.*Parcel(0*\([0-9a-f]*\) \([0-9a-f]\{8\}\).*/\1:\2/p"; }
lights="small_light=1222 low_beams=1214 illumination=1210 turn_signals=1224 side=950009864 low_beam=950009866 \
high_beam=950009868 day_running_auto=985661476 day_running_cmd=1231040528 auto_switch=321912880 front_fog=321912846"
echo "protocol: $(getprop ro.car.protocol) $(getprop sys.car.protocol)"
echo "odometer 1014/1246765072 (exception:value, hex): $(get 1014 1246765072)"
echo "settings: $(settings list system | grep -iE 'light|night|ill' | tr '\n' ' ')"
echo "watching the lights; a value is exception:value in hex, an empty exception means it was answered"
while :; do
  for l in $lights; do
    v=$(get 1004 "${l#*=}")
    k=$(echo "${l%%=*}" | tr -d ' ')
    eval "old=\${last_$k:-none}"
    if [ "$v" != "$old" ]; then echo "$(date +%T) $k $old -> $v"; eval "last_$k=\$v"; fi
  done
  n=$(settings list system | grep -iE 'light|night|ill')
  if [ "${sys:-$n}" != "$n" ]; then echo "$(date +%T) settings: $(echo "$n" | tr '\n' ' ')"; fi
  sys=$n
done
CAR
)
"$ADB" -s "$1" shell "$car" </dev/null
