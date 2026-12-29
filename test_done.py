import json
import urllib.error
import urllib.request

BASE = 'https://walkie.systemsn3.workers.dev'
UA = 'walkie-app/3.2 (Android)'
A = '+201000000901'
B = '+201000000902'


def post(path, body, token=None):
    req = urllib.request.Request(BASE + path, data=json.dumps(body).encode(), method='POST',
                                 headers={'Content-Type': 'application/json', 'User-Agent': UA})
    if token:
        req.add_header('X-Token', token)
    with urllib.request.urlopen(req) as r:
        return json.load(r)


def get(path, token):
    req = urllib.request.Request(BASE + path, headers={'User-Agent': UA, 'X-Token': token})
    with urllib.request.urlopen(req) as r:
        return json.load(r)


ta = post('/register', {'phone': A, 'name': 'tester-a'})['token']
tb = post('/register', {'phone': B, 'name': 'tester-b'})['token']
print('registered both')

mid = post('/send', {'to': B, 'kind': 'request', 'text': 'هات عيش في السكة'}, ta).get('id')
print('sent request id', mid)

reqs_b = get('/requests', tb)
print('B sees it:', [(r['id'], r['done'], r['sender']) for r in reqs_b['requests'] if r['id'] == mid])

print('B marks done:', post('/done', {'id': mid, 'done': 1}, tb))
row = [r for r in get('/requests', ta)['requests'] if r['id'] == mid][0]
print('A sees done=', row['done'], '| by=', row['doneBy'], '| at=', row['doneAt'])

print('A undoes:   ', post('/done', {'id': mid, 'done': 0}, ta))
row2 = [r for r in get('/requests', ta)['requests'] if r['id'] == mid][0]
print('after undo: done=', row2['done'], '| by=', row2['doneBy'])

try:
    post('/done', {'id': mid, 'done': 1}, 'not-a-real-token')
    print('BAD: unknown token accepted')
except urllib.error.HTTPError as e:
    print('unknown token rejected with', e.code)

inbox = get('/inbox?since=0', tb)
m = [x for x in inbox['messages'] if x['id'] == mid][0]
print('inbox carries done fields:', 'done' in m, 'doneAt' in m, 'doneBy' in m)

thread = get('/thread?peer=' + B, ta)
t = [x for x in thread['messages'] if x['id'] == mid][0]
print('thread carries done fields:', 'done' in t, t['done'])
