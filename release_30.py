import io
import json
import shutil
import urllib.request

ROOT = '/workspace/walkie'
gh = open('/home/sandbox/.vault/nafe3store1-github-token-73f3ad/password').read().strip()


def req(url, data=None, method='GET', ctype='application/json'):
    r = urllib.request.Request(
        url,
        data=None if data is None else (data if isinstance(data, bytes) else json.dumps(data).encode()),
        headers={'Authorization': 'Bearer ' + gh, 'Accept': 'application/vnd.github+json',
                 'Content-Type': ctype},
        method=method)
    return json.load(urllib.request.urlopen(r))


body = (
    "3.0 turns the app into a shell plus a signed data bundle.\n\n"
    "* The screens (onboarding, contact list, chat, call) are now described in ui.json and drawn by a native "
    "renderer. No WebView, no JavaScript, nothing is executed from the file.\n"
    "* A closed vocabulary of 18 actions is all a bundle can trigger; unknown element types and unknown actions "
    "are ignored silently.\n"
    "* Bundles are published to nafe3store1/walkie-bundles and verified in this order before they take effect: "
    "ECDSA P-256 signature over the exact bytes, then the declared sha256, then a parse check. Any failure keeps "
    "the previous bundle, which is kept for rollback.\n"
    "* The private signing key is not in the app and not in any public repository; only the public key is compiled in.\n"
    "* APK updates keep working exactly as before, for native changes (audio, permissions, notifications).\n\n"
    "Signing certificate SHA-256: eed50ba9f4b016c838a4bf1fa24f6a8c813db25d78d0e66a8fbf386548145c39 "
    "(same key for every build from 1.0 to 3.0, so 3.0 installs straight over 2.4)."
)
rel = req('https://api.github.com/repos/nafe3store1/walkie-talkie/releases',
          {'tag_name': 'v3.0', 'name': 'Walkie Talkie 3.0 - shell and signed bundle', 'body': body}, 'POST')
apk = open(ROOT + '/walkie-3.0.apk', 'rb').read()
up = req('https://uploads.github.com/repos/nafe3store1/walkie-talkie/releases/%d/assets?name=walkie-3.0.apk' % rel['id'],
         apk, 'POST', 'application/vnd.android.package-archive')
print(rel.get('tag_name'), up.get('browser_download_url'), up.get('size'))
shutil.copy(ROOT + '/walkie-3.0.apk', '/downloads/walkie-3.0.apk')
print('copied')
