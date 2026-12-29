import base64
import hashlib
import io
import json
import subprocess
import tempfile
import urllib.request

TOKEN = open('/home/sandbox/.vault/nafe3store1-github-token-73f3ad/password').read().strip()


def api(path):
    url = 'https://api.github.com/repos/nafe3store1/walkie-bundles/contents/' + path
    r = urllib.request.Request(url, headers={'Authorization': 'Bearer ' + TOKEN,
                                             'Accept': 'application/vnd.github+json'})
    with urllib.request.urlopen(r) as resp:
        return base64.b64decode(json.load(resp)['content'])


man = json.loads(api('latest.json'))
ui = api('ui.json')
print('manifest version', man['version'])
print('bundle bytes  ', len(ui))
print('sha256 match  ', hashlib.sha256(ui).hexdigest() == man['sha256'])

with tempfile.NamedTemporaryFile(suffix='.json', delete=False) as f:
    f.write(ui)
    ui_path = f.name
with tempfile.NamedTemporaryFile(suffix='.sig', delete=False) as f:
    f.write(base64.b64decode(man['sig']))
    sig_path = f.name

out = subprocess.run(['openssl', 'dgst', '-sha256', '-verify', '/workspace/walkie/keys/bundle-ec-pub.der',
                      '-keyform', 'DER', '-signature', sig_path, ui_path],
                     capture_output=True, text=True)
print('signature    ', out.stdout.strip() or out.stderr.strip())

# tamper: flip one byte and confirm openssl rejects
bad = bytearray(ui)
bad[len(bad) // 2] ^= 0x01
with open(ui_path, 'wb') as f:
    f.write(bad)
out2 = subprocess.run(['openssl', 'dgst', '-sha256', '-verify', '/workspace/walkie/keys/bundle-ec-pub.der',
                       '-keyform', 'DER', '-signature', sig_path, ui_path],
                      capture_output=True, text=True)
print('tampered     ', out2.stdout.strip() or out2.stderr.strip())

screens = json.loads(ui.decode('utf-8'))['screens']
print('screens      ', sorted(screens))
diag = [e for e in screens['call']['body'] if e.get('label') == '{{diag}}'][0]
print('diag size    ', diag['size'], 'color', diag['color'])
