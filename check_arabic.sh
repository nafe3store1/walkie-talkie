#!/bin/bash
# Fails if the built APK lost its Arabic text (e.g. compiler read sources as ASCII).
set -e
APK=${1:-/workspace/walkie/walkie-1.5.apk}
cd /workspace/walkie
unzip -p "$APK" classes.dex > /tmp/check.dex
python3 - "$APK" <<'PY'
import sys
apk=sys.argv[1]
d=open('/tmp/check.dex','rb').read()
bad=d.count(b'\xef\xbf\xbd')
need=['دفتر الأرقام','اضغط واتكلم','إضافة رقم','في الطابور']
missing=[n for n in need if n.encode('utf-8') not in d]
print('replacement chars (U+FFFD):', bad)
print('missing literals:', missing)
if bad>0 or missing:
    print('FAIL: Arabic text is broken in', apk)
    sys.exit(1)
print('OK: Arabic text inside', apk, 'is intact')
PY
