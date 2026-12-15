#!/usr/bin/env bash
# Post test notifications to a phone connected with adb.
#
#   scripts/test-notify.sh                      plain notification from the shell (com.android.shell)
#   scripts/test-notify.sh direct Mom [+65...]  one-to-one message from "Mom" (optional number)
#   scripts/test-notify.sh group Family Mom     group "Family", message from "Mom"
#
# direct / group need the DEBUG build installed (scripts/install.sh --debug): its test messages
# count as a messaging app ("Test messages (debug)" in Messages from). Extra options are passed on
# to DebugNotifyReceiver, e.g.:
#   scripts/test-notify.sh group Family Bob --es others "Ann,Tom" --ez bundle true
#   scripts/test-notify.sh direct Mom --ei count 3 --ez nochatid true
# (See DebugNotifyReceiver.kt for all of them.)
set -e
PKG=${PKG:-io.github.shakmax26.bedtimemode.debug}
RECEIVER="$PKG/app.bedtimemode.DebugNotifyReceiver"
mode=${1:-plain}
case $mode in
  direct)
    sender=${2:-Mom}; shift $(( $# < 2 ? $# : 2 ))
    number=""
    if [[ $# -gt 0 && $1 != --* ]]; then number=$1; shift; fi
    adb shell am broadcast -n "$RECEIVER" --es kind direct --es sender "'$sender'" --es number "'$number'" \
      --es text "'Test $(date +%T)'" "$@"
    ;;
  group)
    group=${2:-Family}; sender=${3:-Mom}; shift $(( $# < 3 ? $# : 3 ))
    adb shell am broadcast -n "$RECEIVER" --es kind group --es group "'$group'" --es sender "'$sender'" \
      --es text "'Test $(date +%T)'" "$@"
    ;;
  *)
    adb shell cmd notification post -S bigtext -t "Test ${1:-$(date +%T)}" "bedtime-test-${RANDOM}" "Should be hidden during bedtime"
    ;;
esac
