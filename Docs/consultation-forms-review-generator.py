# Builds Docs/consultation-forms-review.html: every consultation form, its sub-forms and their questions,
# for a clinician to check. Generated from the same JSON the app reads, so it always matches the app.
import json, sys, html, datetime
root = sys.argv[1]
S = {s['code']: s for s in json.load(open(root + '/Backend/src/main/resources/clinical-forms/consultation/sections.json', encoding='utf-8'))}
F = json.load(open(root + '/Backend/src/main/resources/clinical-forms/consultation/forms.json', encoding='utf-8'))
LINKS = {
    'ADULT_MINOR_AILMENTS': 'Minor Ailments', 'CHILD_YOUNG_INFANT': 'Minor Ailments, IMCI', 'CHILD_2M_TO_5Y': 'Minor Ailments, IMCI',
    'CHILD_6_TO_15Y': 'Minor Ailments, IMCI', 'CONFIRMATION_OF_PREGNANCY': 'Confirmation of Pregnancy', 'UNIVERSAL_TEST_AND_TREAT': 'Universal Test and Treat',
    'ADULT_ART_INITIATION': 'ART', 'ADULT_ART_FOLLOW_UP': 'ART', 'CHILD_ART_INITIATION': 'ART', 'CHILD_ART_FOLLOW_UP': 'ART',
    'TB_DS_INITIATION': 'Tuberculosis', 'TB_DS_FOLLOW_UP': 'Tuberculosis', 'TB_DR_INITIATION': 'Tuberculosis', 'TB_DR_FOLLOW_UP': 'Tuberculosis',
    'TB_DS_RESULTS': 'Tuberculosis', 'TB_DR_RESULTS': 'Tuberculosis', 'NCD_MANAGEMENT': 'Chronic Care: Other', 'MENTAL_HEALTH': 'Mental Health',
    'ASTHMA': 'Asthma', 'HYPERTENSION': 'Hypertension', 'DIABETES_MELLITUS': 'Diabetes Mellitus', 'EPILEPSY': 'Epilepsy',
    'FAMILY_PLANNING': 'Family Planning', 'REPRODUCTIVE_HEALTH': 'Reproductive Health', 'WELL_BABY': 'Expanded Programme on Immunisation (EPI)',
    'ANTENATAL_CARE': 'Ante-natal Care', 'POSTNATAL_CARE': 'Post-natal Care', 'PMTCT': 'Prevention of Mother to Child Transmission',
    'GENERAL_CONSULTATION': 'Any reason with no form for the patient, and streams without reasons',
}
TYPE = {'YES_NO': 'Yes / No', 'CHOICE': 'Choose one', 'MULTI': 'Choose any', 'TEXT': 'Short text', 'LONG_TEXT': 'Notes',
        'NUMBER': 'Number', 'YEAR': 'Year', 'DATE': 'Date', 'ROWS': 'Table', 'DIAGNOSES': 'Diagnoses (ICD-10 list)'}
STEP = [('subjective', 'Subjective'), ('objective', 'Objective'), ('assessment', 'Assessment'), ('plan', 'Plan')]
e = html.escape


def who(a):
    if not a: return 'Everyone'
    sex = {'FEMALE': 'Women and girls', 'MALE': 'Men and boys'}.get(a.get('sex'), '')
    if 'maxMonths' in a and 'minMonths' not in a: age = f"under {a['maxMonths'] + 1} months"
    elif 'minMonths' in a and 'maxAge' in a: age = f"{a['minMonths']} months to {a['maxAge']} years"
    elif 'minAge' in a and 'maxAge' in a: age = f"{a['minAge']} to {a['maxAge']} years"
    elif 'minAge' in a: age = f"{a['minAge']} and over"
    elif 'maxAge' in a: age = f"under {a['maxAge'] + 1}"
    else: age = ''
    return ' '.join(x for x in [sex or ('Ages' if age and not age.startswith('under') and 'months' not in age else 'Children' if age else ''), age] if x) or 'Everyone'


def field_rows(f, indent=''):
    detail = TYPE[f['type']]
    if f.get('options'): detail += ': ' + ' · '.join(o['label'] for o in f['options'])
    if f.get('allowFuture'): detail += ' (may be in the future)'
    if f.get('showWhen'): detail += f" — shown when “{f['showWhen']['field']}” is {f['showWhen']['equals'].lower()}"
    out = [f'<tr><td class="q">{indent}{e(f["label"])}</td><td>{e(detail)}</td><td class="tick"></td><td class="note"></td></tr>']
    for c in f.get('columns') or []:
        out += field_rows(c, indent + '&nbsp;&nbsp;↳ ')
    return out


def section_html(code, seen):
    s = S[code]
    if code in seen:
        return f'<p class="seen">{e(s["title"])} <span>(shared — questions listed under {e(seen[code])})</span></p>'
    seen[code] = current_form[0]
    rows = ''.join(r for f in s['fields'] for r in field_rows(f))
    shared = ' <span class="tag">shared by several forms</span>' if s.get('shared') else ''
    return (f'<details open><summary>{e(s["title"])}{shared} <span class="count">{len(s["fields"])} questions</span></summary>'
            f'<table><thead><tr><th>Question</th><th>Answer</th><th>OK?</th><th>Change needed</th></tr></thead><tbody>{rows}</tbody></table></details>')


current_form = ['']
seen = {}
body = []
toc = []
total_q = sum(len(s['fields']) for s in S.values())
for f in F:
    current_form[0] = f['title']
    toc.append(f'<li><a href="#{f["code"]}">{e(f["title"])}</a> <span>{e(who(f.get("audience")))}</span></li>')
    parts = [f'<section id="{f["code"]}"><h2>{e(f["title"])}</h2>',
             f'<p class="meta"><b>For:</b> {e(who(f.get("audience")))} &nbsp;·&nbsp; <b>Opened by:</b> {e(LINKS.get(f["code"], "—"))} &nbsp;·&nbsp; '
             f'<b>Layout:</b> {"Subjective / Objective / Assessment / Plan" if f["layout"] == "SOAP" else "one list (no steps)"}</p>']
    if f.get('notYetAvailable'):
        parts.append(f'<p class="later"><b>Not built yet (Tshwane has them):</b> {e(", ".join(f["notYetAvailable"]))}</p>')
    groups = [(lbl, f['steps'].get(k, [])) for k, lbl in STEP] if f['layout'] == 'SOAP' else [('All parts', f['items'])]
    for lbl, items in groups:
        parts.append(f'<h3>{lbl}</h3>')
        if not items:
            parts.append('<p class="seen">Nothing in this step.</p>')
        for it in items:
            if it.get('view'):
                parts.append(f'<p class="seen">{"Allergies" if it["view"] == "ALLERGIES" else "Vital signs"} <span>(shown from the vitals reading, read-only)</span></p>')
            else:
                parts.append(section_html(it['section'], seen))
    parts.append('</section>')
    body.append(''.join(parts))

doc = f'''<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><title>Consultation forms — clinical review</title>
<style>
body{{font:14px/1.45 system-ui,Segoe UI,sans-serif;color:#1c2430;max-width:1100px;margin:0 auto;padding:24px}}
h1{{font-size:24px;margin:0 0 4px}} h2{{font-size:19px;border-bottom:2px solid #1f7a6c;padding-bottom:4px;margin-top:40px}}
h3{{font-size:14px;text-transform:uppercase;letter-spacing:.04em;color:#1f7a6c;margin:18px 0 6px}}
.intro{{background:#f2f7f6;border:1px solid #cfe3df;border-radius:10px;padding:14px 18px}}
.meta{{color:#46505c}} .later{{background:#fff7e8;border:1px solid #f1d9a6;border-radius:8px;padding:8px 12px}}
details{{border:1px solid #dde2e8;border-radius:8px;margin:6px 0}} summary{{cursor:pointer;padding:7px 12px;font-weight:600;background:#f6f8fa;border-radius:8px}}
.count{{font-weight:400;color:#6b7480;font-size:12px;margin-left:6px}} .tag{{font-weight:500;font-size:11px;background:#e3f1ee;color:#1f7a6c;border-radius:10px;padding:1px 7px}}
table{{width:100%;border-collapse:collapse}} th,td{{border-top:1px solid #eef1f4;padding:5px 10px;text-align:left;vertical-align:top}}
th{{font-size:12px;color:#6b7480;font-weight:600}} td.q{{width:36%}} td.tick{{width:48px;border-left:1px solid #eef1f4}} td.note{{width:26%;border-left:1px solid #eef1f4}}
.seen{{color:#46505c;margin:6px 0 6px 12px}} .seen span{{color:#8a939e}}
ol.toc{{columns:2;padding-left:20px}} ol.toc span{{color:#6b7480;font-size:12px}}
@media print{{details{{break-inside:avoid-page}} summary{{background:#f6f8fa}} a{{color:inherit;text-decoration:none}}}}
</style></head><body>
<h1>Consultation forms — clinical review</h1>
<p class="meta">Patient Care → Consultation · {len(F)} forms · {len(S)} parts · {total_q} questions · generated {datetime.date.today().isoformat()}</p>
<div class="intro">
<p><b>What this is.</b> Every consultation form the system offers, with each part and every question exactly as the clinician sees it. The forms were copied from the City of Tshwane system (e-health.tshwane.gov.za) and tidied: a part that Tshwane repeats on many forms (an examination, presenting complaints, progress notes) is defined once and recorded once per visit.</p>
<p><b>Please check.</b> For each question, tick <b>OK?</b> or write what should change: wording, a missing or extra answer option, a question that should only show after another answer, or a question that is missing altogether. Also check <b>For</b> (who the form is offered to) and <b>Opened by</b> (which visit reason opens it). Admins can change “Opened by” themselves in Settings → Streams.</p>
<p><b>Already decided.</b> Pregnancy forms are offered to women and girls aged 10 and over (Tshwane: 15 and over). Children under 15 get the child forms. A reason with no form for the patient’s age and sex opens the General consultation form.</p>
</div>
<h2>Forms</h2><ol class="toc">{"".join(toc)}</ol>
{"".join(body)}
</body></html>'''
open(root + '/Docs/consultation-forms-review.html', 'w', encoding='utf-8', newline='\n').write(doc)
print('forms', len(F), 'sections', len(S), 'questions', total_q, 'bytes', len(doc))
