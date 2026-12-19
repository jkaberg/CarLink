#!/usr/bin/env bash
# Records one drive on the head unit, to tell whether sound and picture lag comes from the link, the car's
# Wi-Fi searches, a change of channel or the car itself. Turn on Performance logging in CarLink first, or the
# delay lines are missing. Only reads; the files stay on the car until fetched, at most about 40 MB.
#
#   scripts/drive_log.sh <ip:port> start        record on the car, also after adb disconnects (not over a restart)
#   scripts/drive_log.sh <ip:port> fetch <dir>  copy the files here; they hold device names and addresses: keep them out of git
#   scripts/drive_log.sh <ip:port> stop         end it and remove the files from the car
#   scripts/drive_log.sh <ip:port> try          print to this screen for 30 s, storing nothing
set -euo pipefail
[ $# -ge 2 ] || { sed -n '2,11p' "$0"; exit 2; }
ADB="${ADB:-$HOME/android-sdk/platform-tools/adb}"; CAR="$1"; DIR=/data/local/tmp/carlink-drive

# CarLink's own lines, and the radio's: searches, channel changes, the car's own network and its frequency.
OWN='OPENHU:V CarLink:V CarLink-Session:V CarLink-BT:V DiPlay:V AndroidRuntime:E *:S'
RADIO='CTRL-EVENT-(SCAN-STARTED|CHANNEL-SWITCH|CONNECTED|DISCONNECTED)|CH_SWITCH|GO move|AP-STA-|Scan included frequencies|startScan uid|updateConnectedBand|WiFiConnectivityManager'
# Every 30 s: the phone's group, and who asked for the last searches. Not `dumpsys wifi`: 13 000 lines a time would disturb the drive.
STATE='while :; do echo "== $(date +"%m-%d %T")"
dumpsys wifip2p | grep -E "groupFormed|^ *frequency: [1-9]" | sort -u | tr "\n" " "; echo
dumpsys wifiscanner | grep -E "addSingleScanRequest|singleScanResults" | tail -6 | grep -oE "^[^ ]+ - (addSingleScanRequest|singleScanResults)|Id=[0-9]+|WorkSource\{[^}]*\}|results=[0-9]+" | tr "\n" " "; echo
sleep 30; done'

car() { "$ADB" -s "$CAR" shell "$@" </dev/null; }
case "$2" in
  try)
    car "timeout 30 logcat -T 1 -v threadtime -s $OWN & timeout 30 logcat -T 1 -v threadtime -e '$RADIO' & timeout 30 sh -c '$STATE'; wait" || true ;;
  start)
    car "[ -f $DIR/pids ] && kill \$(cat $DIR/pids) 2>/dev/null; mkdir -p $DIR
      nohup logcat -f $DIR/own.log -r 4096 -n 5 -v threadtime -s $OWN >/dev/null 2>&1 & echo \$! > $DIR/pids
      nohup logcat -f $DIR/radio.log -r 2048 -n 5 -v threadtime -e '$RADIO' >/dev/null 2>&1 & echo \$! >> $DIR/pids
      nohup sh -c '$STATE' >> $DIR/state.log 2>&1 & echo \$! >> $DIR/pids
      sleep 1; kill -0 \$(cat $DIR/pids) && echo recording" ;;
  fetch) [ $# = 3 ] || { echo "fetch needs a folder" >&2; exit 2; }; "$ADB" -s "$CAR" pull "$DIR" "$3" ;;
  stop) car "[ -f $DIR/pids ] && kill \$(cat $DIR/pids); rm -rf $DIR; echo stopped" ;;
  *) sed -n '2,11p' "$0"; exit 2 ;;
esac
