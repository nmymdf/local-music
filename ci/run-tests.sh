#!/usr/bin/env bash
# 在模擬器上跑 app 的自動測試，並把 logcat、截圖留下來
adb logcat -c
set -o pipefail
gradle :app:connectedDebugAndroidTest --no-daemon --stacktrace 2>&1 | tee test.log
code=${PIPESTATUS[0]}
adb logcat -d > logcat.txt
mkdir -p shots
adb exec-out run-as com.archiekuo.localmusic tar -c -C files shots > shots.tar 2>/dev/null && tar -xf shots.tar -C . 2>/dev/null || true
exit $code
