#!/bin/bash
# Fails if the built APK lost its Arabic text (e.g. compiler read sources as ASCII).
set -e
APK=${1:-/workspace/walkie/walkie-3.2.apk}
cd /workspace/walkie
unzip -p "$APK" classes.dex > /tmp/check.dex
python3 - "$APK" <<'PY'
import sys
apk=sys.argv[1]
d=open('/tmp/check.dex','rb').read()
bad=d.count(b'\xef\xbf\xbd')
need=['ووكي توكي','اضغط واتكلم','في الطابور','اسمح للتطبيق بالمايك']
missing=[n for n in need if n.encode('utf-8') not in d]
print('replacement chars (U+FFFD):', bad)
print('missing literals:', missing)
if bad>0 or missing:
    print('FAIL: Arabic text is broken in', apk)
    sys.exit(1)
import zipfile
z=zipfile.ZipFile(apk)
ui=z.read('assets/ui.json')
ui_bad=ui.count(b'\xef\xbf\xbd')
need_ui=['ووكي توكي','إضافة رقم','اتصل','إرسال','قبول','إنهاء المكالمة']
missing_ui=[n for n in need_ui if n.encode('utf-8') not in ui]
print('bundle: replacement chars', ui_bad, 'missing', missing_ui)
if ui_bad>0 or missing_ui:
    print('FAIL: bundle Arabic is broken')
    sys.exit(1)
print('OK: Arabic text inside', apk, 'is intact')
PY
