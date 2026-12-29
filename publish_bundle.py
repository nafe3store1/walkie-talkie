#!/usr/bin/env python3
"""Signs the interface bundle and publishes it to the public bundles repo.

latest.json carries: version, url, sha256, sig (base64 DER over the exact ui.json bytes).
The app verifies the signature with the public key baked into the APK before it activates
anything, so the private key never leaves this machine.
"""
import base64
import hashlib
import io
import json
import os
import subprocess
import urllib.request

ROOT = '/workspace/walkie'
REPO = 'nafe3store1/walkie-bundles'
KEY = ROOT + '/keys/bundle-ec.pem'
VERSION = int(os.environ.get('BUNDLE_VERSION', '2'))
TOKEN = io.open('/home/sandbox/.vault/nafe3store1-github-token-73f3ad/password', encoding='utf-8').read().strip()


def gh(url, data=None, method='GET', raw=None, ctype='application/json'):
    body = None
    if raw is not None:
        body = raw
    elif data is not None:
        body = json.dumps(data).encode()
    req = urllib.request.Request(url, data=body, method=method,
                                 headers={'Authorization': 'Bearer ' + TOKEN,
                                          'Accept': 'application/vnd.github+json',
                                          'Content-Type': ctype})
    return json.load(urllib.request.urlopen(req))


def sign(path):
    out = subprocess.run(['openssl', 'dgst', '-sha256', '-sign', KEY, path],
                         capture_output=True, check=True)
    return out.stdout


def put_file(name, content_bytes, message):
    b64 = base64.b64encode(content_bytes).decode()
    url = 'https://api.github.com/repos/%s/contents/%s' % (REPO, name)
    try:
        cur = gh(url)
        sha = cur.get('sha')
    except Exception:
        sha = None
    data = {'message': message, 'content': b64}
    if sha:
        data['sha'] = sha
    return gh(url, data, 'PUT')


def main():
    # make sure the repo exists (public, so raw downloads need no auth)
    try:
        gh('https://api.github.com/repos/' + REPO)
        print('repo exists')
    except Exception:
        gh('https://api.github.com/user/repos',
           {'name': 'walkie-bundles', 'private': False,
            'description': 'Walkie Talkie interface bundles (signed data, no code)'}, 'POST')
        print('repo created')

    ui_path = ROOT + '/app/src/main/assets/ui.json'
    ui = io.open(ui_path, 'rb').read()
    # the version inside the bundle must match the manifest
    obj = json.loads(ui.decode('utf-8'))
    obj['version'] = VERSION
    ui = json.dumps(obj, ensure_ascii=False, indent=2).encode('utf-8')
    io.open(ui_path, 'wb').write(ui)

    sig = sign(ui_path)
    digest = hashlib.sha256(ui).hexdigest()
    raw_url = 'https://raw.githubusercontent.com/%s/main/ui.json' % REPO
    manifest = {'version': VERSION, 'url': raw_url, 'sha256': digest,
                'sig': base64.b64encode(sig).decode()}
    man = json.dumps(manifest, ensure_ascii=False, indent=2).encode('utf-8')

    put_file('ui.json', ui, 'bundle v%d' % VERSION)
    put_file('latest.json', man, 'manifest v%d' % VERSION)
    io.open(ROOT + '/keys/latest.json', 'wb').write(man)
    print('version', VERSION)
    print('sha256', digest)
    print('sig bytes', len(sig))
    print('raw', raw_url)


if __name__ == '__main__':
    main()
