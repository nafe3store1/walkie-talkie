import io
import json

ROOT = '/workspace/walkie'
spec = json.load(io.open(ROOT + '/app/src/main/assets/ui.json', encoding='utf-8'))
theme = spec['theme']
FONT = "file:///workspace/walkie/app/src/main/assets/fonts/NotoSansArabic-Regular.ttf"


def page(css, body):
    base = """
  @font-face { font-family:'NotoApp'; src:url('%s') format('truetype'); }
  *{margin:0;padding:0;box-sizing:border-box}
  body{font-family:'NotoApp';width:393px;height:873px;overflow:hidden}
""" % FONT
    return '<!DOCTYPE html><html lang="ar" dir="rtl"><head><meta charset="utf-8"><style>%s%s</style></head><body>%s</body></html>' % (base, css, body)


css = """
  .h{width:100%%;height:76px;background:%(header)s;position:relative}
  .ht{position:absolute;right:16px;top:11px;color:#fff;font-size:19px;font-weight:700}
  .hs{position:absolute;right:16px;top:41px;color:#CFE8E0;font-size:12px}
  .back{position:absolute;left:16px;top:21px;height:34px;line-height:34px;width:70px;text-align:center;
        border-radius:17px;background:rgba(255,255,255,.22);color:#fff;font-size:13px;font-weight:700}
  .chips{display:flex;gap:8px;padding:10px 12px 4px;justify-content:flex-start}
  .chip{height:34px;line-height:34px;border-radius:17px;padding:0 16px;font-size:13px;font-weight:700}
  .card{width:365px;margin:10px auto 0;background:#fff;border-radius:16px;padding:12px;
        display:flex;align-items:flex-start;gap:10px}
  .av{width:44px;height:44px;border-radius:22px;background:%(header)s;color:#fff;font-size:17px;font-weight:700;
      display:flex;align-items:center;justify-content:center;flex:0 0 44px}
  .col{flex:1 1 auto;min-width:0}
  .who{font-size:16px;font-weight:700;color:%(text)s}
  .when{font-size:12px;color:%(muted)s;margin-top:2px}
  .txt{font-size:15px;color:%(text)s;margin-top:6px;line-height:21px}
  .note{font-size:11px;color:%(header)s;margin-top:5px}
  .btn{height:34px;line-height:34px;border-radius:17px;padding:0 14px;font-size:13px;font-weight:700;flex:0 0 auto}
""" % theme

BTN = {
    'primary': 'background:%s;color:#fff' % theme['accent'],
    'ghost': 'background:#E6EBEA;color:%s' % theme['muted'],
}
CHIP_ON = 'background:%s;color:#fff' % theme['header']
CHIP_OFF = 'background:#fff;color:%s' % theme['muted']


def header(count_line):
    return ('<div class="h"><div class="ht">الطلبات</div><div class="hs">%s</div>'
            '<div class="back">رجوع</div></div>' % count_line)


def chips(active):
    out = ['<div class="chips">']
    for label, key in (('شغالة', 'open'), ('المنفذة', 'done')):
        out.append('<div class="chip" style="%s">%s</div>' % (CHIP_ON if active == key else CHIP_OFF, label))
    out.append('</div>')
    return ''.join(out)


def card(who, when, text, note='', button=None):
    b = ''
    if button:
        label, style = button
        b = '<div class="btn" style="%s">%s</div>' % (BTN[style], label)
    n = '<div class="note">%s</div>' % note if note else ''
    return ('<div class="card"><div class="av">%s</div><div class="col">'
            '<div class="who">%s</div><div class="when">%s</div>'
            '<div class="txt">%s</div>%s</div>%s</div>'
            % (who[:1], who, when, text, n, b))


open_body = (header('2 شغالة · 1 منفذة') + chips('open')
             + card('سيمو', '29/12 · 9:05 ص', 'هات عيش في السكة', '', ('✓ تم', 'primary'))
             + card('خالد', '29/12 · 8:40 ص', 'افتحلي الباب لما توصل'))

done_body = (header('2 شغالة · 1 منفذة') + chips('done')
             + card('سيمو', '28/12 · 7:15 م', 'روح للدكتور بكرة الصبح',
                    '✓ نفّذها خالد · 28/12 8:02 م', ('↩ رجّع', 'ghost')))

io.open(ROOT + '/mock/s32_req_open.html', 'w', encoding='utf-8').write(page(css, open_body))
io.open(ROOT + '/mock/s32_req_done.html', 'w', encoding='utf-8').write(page(css, done_body))
print('wrote requests previews')
