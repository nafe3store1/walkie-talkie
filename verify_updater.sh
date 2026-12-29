#!/bin/bash
# Simulates exactly what the app's updater does.
B=https://api.github.com/repos/nafe3store1/walkie-talkie/releases/latest
UA='walkie-app'

echo "== latest release as the app sees it"
curl -s -H "User-Agent: $UA" -H 'Accept: application/vnd.github+json' "$B" | python3 -c '
import sys,json
d=json.load(sys.stdin)
tag=d.get("tag_name","")
assets=d.get("assets",[])
apk=[a for a in assets if a["name"].endswith(".apk")]
print("tag:", tag)
print("assets:", [(a["name"], a["size"]) for a in apk])
print("download url:", apk[0]["browser_download_url"] if apk else None)
'

echo "== download the asset the way the app does (follow redirects)"
URL=$(curl -s -H "User-Agent: $UA" "$B" | python3 -c 'import sys,json;d=json.load(sys.stdin);print([a["browser_download_url"] for a in d["assets"] if a["name"].endswith(".apk")][0])')
curl -sL -H "User-Agent: $UA" -o /tmp/dl.apk "$URL"
ls -l /tmp/dl.apk
/workspace/android/dl/bt/android-15/apksigner verify --print-certs /tmp/dl.apk 2>/dev/null | head -3
/workspace/android/dl/bt/android-15/aapt2 dump badging /tmp/dl.apk 2>/dev/null | head -1
md5sum /tmp/dl.apk /workspace/walkie/walkie-2.4.apk
