#!/usr/bin/env bash
# 在模擬器上跑 app 的自動測試，並把 logcat、截圖留下來
adb logcat -c
set -o pipefail
gradle :app:connectedDebugAndroidTest --no-daemon --stacktrace 2>&1 | tee test.log
code=${PIPESTATUS[0]}
adb logcat -d > logcat.txt
mkdir -p shots
{ echo "== run-as ls"; adb shell run-as com.archiekuo.localmusic ls -la files files/shots 2>&1; echo "== pm"; adb shell pm list packages | grep archiekuo; } > shots-debug.txt 2>&1
for f in $(adb shell run-as com.archiekuo.localmusic ls files/shots 2>/dev/null | tr -d '\r'); do
  adb exec-out run-as com.archiekuo.localmusic cat "files/shots/$f" > "shots/$f" 2>/dev/null || true
done
ls -la shots
exit $code
