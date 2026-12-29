#!/usr/bin/env python3
"""Adds the call and onboarding previews, built from the same bundle values."""
import io
import json

ROOT = '/workspace/walkie'
spec = json.load(io.open(ROOT + '/app/src/main/assets/ui.json', encoding='utf-8'))
theme = spec['theme']
FONT = "file:///workspace/walkie/app/src/main/assets/fonts/NotoSansArabic-Regular.ttf"


def page(body, extra_css=''):
    css = """
  @font-face { font-family:'NotoApp'; src:url('%(font)s') format('truetype'); }
  *{margin:0;padding:0;box-sizing:border-box}
  body{font-family:'NotoApp';width:393px;height:873px;overflow:hidden}
  .h{width:100%%;height:76px;background:%(header)s;position:relative}
  .ht{position:absolute;right:16px;top:11px;color:#fff;font-size:19px;font-weight:700}
  .hs{position:absolute;right:16px;top:41px;color:#CFE8E0;font-size:12px;direction:ltr}
  %(extra)s
""" % dict(theme, font=FONT, extra=extra_css)
    return '<!DOCTYPE html><html lang="ar" dir="rtl"><head><meta charset="utf-8"><style>%s</style></head><body>%s</body></html>' % (css, body)


# ---------------- call ----------------
call_css = """
  .call{background:%(headerDark)s;height:873px;padding:56px 20px 28px;display:flex;flex-direction:column;align-items:center;text-align:center}
  .av{width:96px;height:96px;border-radius:48px;background:%(white)s;color:%(header)s;font-size:40px;font-weight:700;
      display:flex;align-items:center;justify-content:center;margin-bottom:16px}
  .cname{color:%(white)s;font-size:24px;font-weight:700}
  .cpeer{color:%(onDark)s;font-size:14px;margin-top:4px;direction:ltr}
  .cstate{color:%(onDarkDim)s;font-size:16px;margin-top:12px}
  .ctimer{color:%(onDarkFaint)s;font-size:15px;margin-top:6px}
  .cdiag{color:#CFE8E0;font-size:13px;margin-top:10px;direction:rtl;line-height:20px}
  .flex{flex:1}
  .talk{width:210px;height:150px;border-radius:70px;background:%(accent)s;color:#fff;font-size:19px;font-weight:700;
        display:flex;align-items:center;justify-content:center;margin-bottom:14px}
  .chint{color:%(onDarkFaint)s;font-size:13px;padding-bottom:22px;line-height:19px}
  .cend{background:%(red)s;color:#fff;font-size:16px;font-weight:700;padding:14px 34px;border-radius:24px}
""" % theme

call_body = """
<div class="call">
  <div class="av">س</div>
  <div class="cname">سيمو</div>
  <div class="cpeer">+201101477509</div>
  <div class="cstate">الخط الحي شغال — اضغط واتكلم</div>
  <div class="ctimer">01:24</div>
  <div class="cdiag">تشخيص: المايك شغال · مرسل 3 · مستلم 3 · مشغّل 3 · كتم 0 · أخطاء 0</div>
  <div class="flex"></div>
  <div class="talk">اضغط واتكلم</div>
  <div class="chint">اضغط واتكلم — وسيب لما تخلص. طول ما أنت ضاغط مش هتسمع الطرف التاني.</div>
  <div class="cend">إنهاء المكالمة</div>
</div>
"""

# ---------------- onboard ----------------
onb_css = """
  .ob{background:%(bg)s;height:873px;padding:0 18px 18px}
  .obh{background:%(header)s;margin:0 -18px;padding:22px 20px;color:#fff}
  .obh .t{font-size:19px;font-weight:700}
  .obh .s{font-size:12px;color:#CFE8E0;margin-top:6px}
  .obt{font-size:20px;font-weight:700;color:%(text)s;margin-top:22px}
  .obs{font-size:14px;color:%(muted)s;margin-top:6px;margin-bottom:18px;line-height:21px}
  .fld{background:#fff;border-radius:14px;padding:14px 16px;font-size:17px;color:%(muted)s;margin-bottom:12px}
  .obbtn{background:%(accent)s;color:#fff;font-size:17px;font-weight:700;text-align:center;padding:16px 0;border-radius:26px;margin-top:20px}
""" % theme

onb_body = """
<div class="ob">
  <div class="obh"><div class="t">ووكي توكي</div><div class="s">جهاز لا سلكي بينك وبين اللي تحبه</div></div>
  <div class="obt">اكتب اسمك ورقمك</div>
  <div class="obs">الرقم هو حسابك — مفيش كود ومفيش تسجيل معقد. اكتبه وادخل.</div>
  <div class="fld">اسمك</div>
  <div class="fld">رقم الموبايل مثال 01000000000</div>
  <div class="obbtn">افتح التطبيق</div>
</div>
"""

io.open(ROOT + '/mock/s30_call.html', 'w', encoding='utf-8').write(page(call_body, call_css))
io.open(ROOT + '/mock/s30_onboard.html', 'w', encoding='utf-8').write(page(onb_body, onb_css))
print('wrote s30_call.html and s30_onboard.html')
