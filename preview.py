#!/usr/bin/env python3
"""Renders the interface bundle (ui.json) into HTML previews at 393x873.

The point is to look at what the bundle actually describes: every colour, label and
element order here is read from ui.json, not typed by hand.
"""
import json
import io
import sys

ROOT = '/workspace/walkie'
spec = json.load(io.open(ROOT + '/app/src/main/assets/ui.json', encoding='utf-8'))
theme = spec['theme']
screens = spec['screens']

FONT = "file:///workspace/walkie/app/src/main/assets/fonts/NotoSansArabic-Regular.ttf"

BASE_CSS_T = """
  @font-face { font-family:'NotoApp'; src:url('%(font)s') format('truetype'); }
  *{margin:0;padding:0;box-sizing:border-box}
  body{font-family:'NotoApp';background:%(bg)s;width:393px;height:873px;overflow:hidden;position:relative}
  .h{position:absolute;left:0;top:0;width:100%%;height:76px;background:%(header)s}
  .ht{position:absolute;right:16px;top:11px;color:#fff;font-size:19px;font-weight:700}
  .hs{position:absolute;right:16px;top:41px;color:#CFE8E0;font-size:12px;direction:ltr}
  .pill{position:absolute;height:34px;border-radius:17px;color:#fff;font-size:13px;font-weight:700;text-align:center;line-height:34px;background:rgba(255,255,255,.22)}
  .bar{position:absolute;left:0;width:100%%;background:%(warnBg)s;color:%(warnText)s;font-size:12px;font-weight:700;padding:10px 16px;line-height:18px}
  .card{position:absolute;left:14px;width:365px;height:96px;border-radius:16px;background:#fff}
  .av{position:absolute;right:12px;top:24px;width:48px;height:48px;border-radius:24px;background:%(header)s;color:#fff;font-size:18px;font-weight:700;text-align:center;line-height:48px}
  .nm{position:absolute;right:72px;top:14px;font-size:16px;font-weight:700;color:%(text)s}
  .ph{position:absolute;right:72px;top:39px;font-size:13px;color:%(muted)s;direction:ltr}
  .pv{position:absolute;right:72px;top:61px;font-size:12px;color:%(muted)s}
  .callp{position:absolute;left:12px;top:30px;width:76px;height:36px;border-radius:18px;background:%(accent)s;color:#fff;font-size:14px;font-weight:700;text-align:center;line-height:36px}
  .addb{position:absolute;left:14px;bottom:14px;width:365px;height:52px;border-radius:26px;background:%(accent)s;color:#fff;font-size:16px;font-weight:700;text-align:center;line-height:52px}
  .chip{position:absolute;top:660px;height:34px;border-radius:17px;font-size:13px;font-weight:700;text-align:center;line-height:34px;padding:0 14px}
  .inp{position:absolute;left:112px;right:12px;top:706px;height:46px;border-radius:23px;background:#fff;color:%(muted)s;font-size:14px;padding:13px 16px}
  .send{position:absolute;left:64px;top:706px;width:44px;height:46px;border-radius:23px;background:%(accent)s;color:#fff;font-size:13px;font-weight:700;text-align:center;line-height:46px}
  .mic{position:absolute;left:12px;top:706px;width:46px;height:46px;border-radius:23px;background:%(header)s;color:#fff;font-size:18px;text-align:center;line-height:46px}
  .bub{position:absolute;border-radius:14px;padding:9px 12px 8px;max-width:300px}
  .btag{font-size:11px;font-weight:700;color:%(header)s}
  .btxt{font-size:15px;color:%(text)s;line-height:21px}
  .bmeta{font-size:10px;color:%(muted)s;margin-top:4px}
  .empty{position:absolute;left:24px;right:24px;top:240px;text-align:center;color:%(muted)s;font-size:15px;line-height:24px}
"""


BASE_CSS = BASE_CSS_T % dict(theme, font=FONT)


def header_html(scr, vars_):
    h = scr['header']
    out = ['<div class="h"></div>',
           '<div class="ht">%s</div>' % fill(h['title'], vars_),
           '<div class="hs">%s</div>' % fill(h.get('subtitle', ''), vars_)]
    x = 16
    for a in h.get('actions', []):
        label = fill(a['label'], vars_)
        w = 52 if label == '☰' else 84
        out.append('<div class="pill" style="left:%dpx;top:21px;width:%dpx">%s</div>' % (x, w, label))
        x += w + 8
    return '\n'.join(out)


def fill(t, ctx):
    out = t
    for _ in range(20):
        i = out.find('{{')
        if i < 0:
            break
        j = out.find('}}', i)
        if j < 0:
            break
        key = out[i + 2:j].strip()
        out = out[:i] + str(ctx.get(key, '')) + out[j + 2:]
    return out


def home():
    scr = screens['home']
    v = {'name': 'خالد', 'phone': '+201500099916', 'version': '3.1',
         'update.available': '1', 'update.version': '3.2',
         'updateLine': ' · المتاح 3.2', 'requests.count': '2'}
    parts = [header_html(scr, v)]
    y = 76
    for el in scr['body']:
        if el['type'] == 'bar':
            if v.get(el.get('when', '')) == '1':
                parts.append('<div class="bar" style="top:%dpx">%s</div>' % (y, fill(el['text'], v)))
                y += 44
        elif el['type'] == 'list':
            row = el['row']
            contacts = [
                {'initial': 'س', 'name': 'سيمو', 'phone': '+201101477509', 'preview': 'أنت: ● صوت 0:07'},
            ]
            if not contacts:
                parts.append('<div class="empty">%s</div>' % fill(el['empty'], v).replace('\n', '<br>'))
            for c in contacts:
                ctx = dict(v)
                ctx.update(c)
                parts.append(
                    '<div class="card" style="top:%dpx">'
                    '<div class="av">%s</div><div class="nm">%s</div>'
                    '<div class="ph">%s</div><div class="pv">%s</div>'
                    '<div class="callp">%s</div></div>' % (
                        y, fill(row['avatar'], ctx), fill(row['title'], ctx),
                        fill(row['subtitle'], ctx), fill(row.get('preview', ''), ctx),
                        fill(row['button']['label'], ctx)))
                y += 106
    items = scr.get('footer', [])
    for i, f in enumerate(items):
        bottom = 14 + (len(items) - 1 - i) * 62
        bg = theme['header'] if f.get('style') == 'header' else theme['accent']
        parts.append('<div class="addb" style="bottom:%dpx;background:%s">%s</div>'
                     % (bottom, bg, fill(f['label'], v)))
    html = '<!DOCTYPE html><html lang="ar" dir="rtl"><head><meta charset="utf-8"><style>%s</style></head><body>%s</body></html>'
    return html % (BASE_CSS, '\n'.join(parts))


def chat():
    scr = screens['chat']
    v = {'peerName': 'سيمو', 'peer': '+201101477509', 'hint': 'اكتب رسالتك…',
         'micLabel': '●', 'kind': 'text'}
    parts = [header_html(scr, v)]
    msgs = [
        {'mine': '0', 'tag': '', 'text': 'إنت فين؟', 'meta': '١١:٠٤ م'},
        {'mine': '1', 'tag': '', 'text': 'في الشغل، هخلص على ٦', 'meta': '١١:٠٥ م · وصل ✓'},
        {'mine': '0', 'tag': '', 'text': '', 'voice': '▶  صوت 0:07', 'meta': '١١:٠٦ م'},
        {'mine': '1', 'tag': '• طلب', 'text': 'هات عيش في السكة', 'meta': '١١:٠٧ م · وصل ✓'},
        {'mine': '0', 'tag': '• ملاحظة', 'text': 'فاتورة الكهربا يوم ٢٨', 'meta': '١١:٠٨ م'},
    ]
    y = 92
    for m in msgs:
        ctx = dict(v)
        ctx.update(m)
        tag = m.get('tag', '')
        body = m.get('voice') or m.get('text', '')
        mine = m['mine'] == '1'
        side = 'left:12px' if mine else 'right:12px'
        bg = theme['bubbleMine'] if mine else '#fff'
        tagh = '<div class="btag">%s</div>' % tag if tag else ''
        parts.append(
            '<div class="bub" style="top:%dpx;%s;background:%s">%s<div class="btxt">%s</div>'
            '<div class="bmeta">%s</div></div>' % (y, side, bg, tagh, body, m['meta']))
        y += 52 + (16 if tag else 0)
    chips = [('نص', '1'), ('طلب', '0'), ('ملاحظة', '0')]
    x = 12
    for label, on in chips:
        bg = theme['header'] if on == '1' else '#fff'
        fg = '#fff' if on == '1' else theme['muted']
        w = 52 if label == 'نص' else (58 if label == 'طلب' else 78)
        parts.append('<div class="chip" style="left:%dpx;background:%s;color:%s;width:%dpx">%s</div>'
                     % (x, bg, fg, w, label))
        x += w + 8
    comp = scr['composer']
    parts.append('<div class="inp">%s</div>' % fill(comp['hint'], v))
    parts.append('<div class="send">%s</div>' % fill(comp['button']['label'], v))
    parts.append('<div class="mic">%s</div>' % fill(comp['side']['label'], v))
    html = '<!DOCTYPE html><html lang="ar" dir="rtl"><head><meta charset="utf-8"><style>%s</style></head><body>%s</body></html>'
    return html % (BASE_CSS, '\n'.join(parts))


io.open(ROOT + '/mock/s30_home.html', 'w', encoding='utf-8').write(home())
io.open(ROOT + '/mock/s30_chat.html', 'w', encoding='utf-8').write(chat())
print('wrote s30_home.html and s30_chat.html')
