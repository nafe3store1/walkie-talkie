import json
import urllib.request

CF = open('/workspace/walkie/.cf_token').read().strip()
AC = 'bd17d70fb7629497d603a773a4ce205b'
DB = '51abbcac-2c46-4197-bdcf-6c28599decc6'
URL = 'https://api.cloudflare.com/client/v4/accounts/%s/d1/database/%s/query' % (AC, DB)


def q(sql):
    req = urllib.request.Request(URL, data=json.dumps({'sql': sql}).encode(),
                                 headers={'Authorization': 'Bearer ' + CF,
                                          'Content-Type': 'application/json'}, method='POST')
    with urllib.request.urlopen(req) as r:
        return json.load(r)


print('before:', q('SELECT COUNT(*) AS n FROM messages')['result'][0]['results'])
for sql in ['ALTER TABLE messages ADD COLUMN done INTEGER DEFAULT 0',
            'ALTER TABLE messages ADD COLUMN done_at INTEGER',
            'ALTER TABLE messages ADD COLUMN done_by TEXT']:
    try:
        out = q(sql)
        print('ok  ', sql, out.get('success'))
    except Exception as e:
        print('skip', sql, str(e)[:120])

cols = q("SELECT name FROM pragma_table_info('messages')")['result'][0]['results']
print('columns now:', [c['name'] for c in cols])
print('rows still there:', q('SELECT COUNT(*) AS n FROM messages')['result'][0]['results'])
