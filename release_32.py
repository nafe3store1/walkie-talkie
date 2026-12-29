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
    "3.2 adds a requests board outside the conversation.\n\n"
    "* A \u00ab\u0627\u0644\u0637\u0644\u0628\u0627\u062a\u00bb button on the home screen with the open count, opening a board with two sections: "
    "open and done.\n"
    "* Every request keeps its time and date, and shows who sent it. Marking one done records who marked it and when, "
    "and the mark syncs to the other phone through a new /done endpoint.\n"
    "* Whoever receives the request sees the \u2713 button; either side can undo. The log always says who did it.\n"
    "* The board is a bundle screen like the rest: a generic ScreenActivity host plus a navigation action mean new "
    "screens no longer need an app build.\n"
    "* Local database upgrade is additive (three new columns); no message is touched.\n\n"
    "3.0 and 3.1 stay published. Same signing key as every build from 1.0 to 3.2 "
    "(SHA-256 eed50ba9f4b016c838a4bf1fa24f6a8c813db25d78d0e66a8fbf386548145c39)."
)
rel = req('https://api.github.com/repos/nafe3store1/walkie-talkie/releases',
          {'tag_name': 'v3.2', 'name': 'Walkie Talkie 3.2 - requests board', 'body': body}, 'POST')
apk = open(ROOT + '/walkie-3.2.apk', 'rb').read()
up = req('https://uploads.github.com/repos/nafe3store1/walkie-talkie/releases/%d/assets?name=walkie-3.2.apk' % rel['id'],
         apk, 'POST', 'application/vnd.android.package-archive')
print(rel.get('tag_name'), up.get('browser_download_url'), up.get('size'))
shutil.copy(ROOT + '/walkie-3.2.apk', '/downloads/walkie-3.2.apk')
print('copied')
