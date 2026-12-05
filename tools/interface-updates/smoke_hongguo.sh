#!/usr/bin/env bash
set -euo pipefail
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
adb shell am start -W -n com.xiaohei.tv/.HongguoSmokeActivity
for attempt in {1..36}; do
    result=$(adb logcat -d -s HongguoSmoke | tail -20)
    if [[ "$result" == *PLAYBACK_OK* ]]; then
        printf '%s\n' "$result"
        exit 0
    fi
    if [[ "$result" == *FAILED* ]]; then
        printf '%s\n' "$result" >&2
        exit 1
    fi
    sleep 5
done
echo '红果模拟器播放验证超时' >&2
exit 1
