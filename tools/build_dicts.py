#!/usr/bin/env python3
"""Builds dict_en.txt and dict_hy.txt (word \t freq [\t display]) for the keyboard."""
import re, sys, os

OUT = sys.argv[1] if len(sys.argv) > 1 else "out"
os.makedirs(OUT, exist_ok=True)
HERE = os.path.dirname(os.path.abspath(__file__))

# ---------------- English ----------------
def parse_aff(path):
    rules = {}
    lines = open(path, encoding="latin-1").read().splitlines()
    i = 0
    while i < len(lines):
        p = lines[i].split()
        if len(p) >= 4 and p[0] in ("SFX", "PFX") and p[2] in ("Y", "N"):
            kind, flag, cross, n = p[0], p[1], p[2] == "Y", int(p[3])
            entries = []
            for j in range(1, n + 1):
                q = lines[i + j].split()
                strip = "" if q[2] == "0" else q[2]
                add = "" if q[3] == "0" else q[3].split("/")[0]
                cond = q[4] if len(q) > 4 else "."
                rx = re.compile((cond + "$") if kind == "SFX" else ("^" + cond))
                entries.append((strip, add, rx))
            rules[flag] = (kind, cross, entries)
            i += n + 1
        else:
            i += 1
    return rules

def expand(word, flags, rules):
    out = {word}
    sfx_forms = [word]
    for f in flags:
        if f not in rules: continue
        kind, cross, entries = rules[f]
        if kind != "SFX": continue
        for strip, add, rx in entries:
            if rx.search(word) and word.endswith(strip):
                form = word[: len(word) - len(strip)] + add
                out.add(form)
                if cross: sfx_forms.append(form)
    for f in flags:
        if f not in rules: continue
        kind, cross, entries = rules[f]
        if kind != "PFX": continue
        for strip, add, rx in entries:
            for base in ([word] + sfx_forms[1:] if cross else [word]):
                if rx.search(base) and base.startswith(strip):
                    out.add(add + base[len(strip):])
    return out

en = {}
rules = parse_aff("/usr/share/hunspell/en_US.aff")
for line in open("/usr/share/hunspell/en_US.dic", encoding="latin-1").read().splitlines()[1:]:
    if "/" in line: w, fl = line.split("/", 1)
    else: w, fl = line, ""
    w = w.strip()
    if not w or not w.isascii() or not re.fullmatch(r"[a-z][a-z']*", w):
        continue  # skip proper nouns, abbreviations, numbers
    for form in expand(w, fl.strip(), rules):
        if re.fullmatch(r"[a-z]+", form) and len(form) <= 24:
            en[form] = max(en.get(form, 0), 12 if form == w else 6)

rank = 0
for line in open(os.path.join(HERE, "data/en_common.txt"), encoding="utf-8"):
    for w in line.split():
        w = w.lower()
        f = int(400000 / (rank + 8)) + 50
        en[w] = max(en.get(w, 0), f)
        rank += 1
en["i"] = max(en.get("i", 0), 30000)
with open(os.path.join(OUT, "dict_en.txt"), "w", encoding="utf-8") as fo:
    for w, f in sorted(en.items(), key=lambda kv: -kv[1]):
        if w == "i": fo.write(f"i\t{f}\tI\n")
        elif w in ("i'm", "i'll", "i've", "i'd"): fo.write(f"{w}\t{f}\t{'I' + w[1:]}\n")
        else: fo.write(f"{w}\t{f}\n")
print("en words:", len(en))

# ---------------- Armenian ----------------
VOW = "աեէըիոօ"
def syllables(w):
    w = w.replace("ու", "U")
    return sum(1 for c in w if c in VOW or c == "U")

def ends_vowel(w):
    return w.endswith("ու") or (w and w[-1] in "աեէիոօ")

def noun_forms(w):
    f = {w: 1.0}
    def add(x, k): f[x] = max(f.get(x, 0), k)
    add(w + "ը", .3); add(w + "ն", .3)
    if w.endswith("ություն"):
        b = w[:-len("ություն")]
        for s in ("ության", "ությանը", "ությունից", "ությամբ", "ությունում", "ությունս", "ությունդ", "ություններ", "ությունները", "ությունների"):
            add(b + s, .15)
    elif ends_vowel(w) and w[-1] in "աոօ":
        for s in ("յի", "յին", "յից", "յով", "յում"): add(w + s, .15)
    else:
        for s in ("ի", "ին", "ից", "ով", "ում"): add(w + s, .15)
    add(w + "ս", .15); add(w + "դ", .15)
    pl = w + ("եր" if syllables(w) <= 1 else "ներ")
    add(pl, .2)
    for s in ("ը", "ի", "ին", "ից", "ով", "ում", "ս", "դ", "ս", "ով"): add(pl + s, .08)
    return f

def adj_forms(w):
    return {w: 1.0, w + "ը": .1, w + "ն": .1, w + "ս": .05}

IRREG = {
 "լինել": "լինում լինելու եղա եղար եղավ եղանք եղաք եղան եղել եղած կլինեմ կլինես կլինի կլինենք կլինեք կլինեն լինեմ լինես լինի լինենք լինեք լինեն եղիր",
 "գալ": "գալիս եկա եկար եկավ եկանք եկաք եկան եկել եկած կգամ կգաս կգա կգանք կգաք կգան գամ գաս գա արի արեք գալու",
 "տալ": "տալիս տվեցի տվեցիր տվեց տվեցինք տվեցիք տվեցին տվել տված կտամ կտաս կտա կտանք կտաք կտան տամ տաս տա տուր տվեք տալու",
 "ասել": "ասում ասացի ասեցի ասացիր ասաց ասեց ասացինք ասացիք ասացին ասել ասած կասեմ կասես կասի կասենք կասեք կասեն ասեմ ասես ասի ասենք ասա ասեք ասելու",
 "տեսնել": "տեսնում տեսա տեսար տեսավ տեսանք տեսաք տեսան տեսել տեսած կտեսնեմ կտեսնես կտեսնի կտեսնենք տեսնեմ տեսնես տեսնի տես տեսեք տեսնելու",
 "ուտել": "ուտում կերա կերար կերավ կերանք կերաք կերան կերել կերած կուտեմ կուտես կուտի կուտենք ուտեմ ուտես ուտի կեր կերեք ուտելու",
 "անել": "անում արեցի արեցիր արեց արեցինք արեցիք արեցին արել արած կանեմ կանես կանի կանենք կանեք կանեն անեմ անես անի անենք արա արեք անելու",
 "դնել": "դնում դրեցի դրեց դրեցինք դրել դրած կդնեմ կդնես կդնի դիր դրեք",
 "տանել": "տանում տարա տարար տարավ տարանք տարաք տարան տարել տարած կտանեմ կտանես կտանի տար տարեք",
 "գիտենալ": "գիտեմ գիտես գիտի գիտենք գիտեք գիտեն գիտեի գիտեր իմացա իմացար իմացավ իմացանք իմացել չգիտեմ չգիտես չգիտի չգիտենք չգիտեն իմանալ իմանում կիմանամ",
 "ունենալ": "ունեմ ունես ունի ունենք ունեք ունեն ունեի ունեիր ուներ ունեինք ունեին ունեցա ունեցար ունեցավ ունեցանք ունեցել չունեմ չունես չունի չունենք չունեք չունեն կունենամ կունենաս կունենա կունենանք ունենում",
 "թողնել": "թողնում թողեցի թողեց թողեցինք թողել թողած թող թողեք կթողնեմ",
 "լվանալ": "լվանում լվացի լվացիր լվաց լվացինք լվացել լվացած կլվանամ",
 "վերադառնալ": "վերադառնում վերադարձա վերադարձար վերադարձավ վերադարձանք վերադարձել վերադարձած կվերադառնամ",
 "մեռնել": "մեռնում մեռա մեռավ մեռել մեռած",
 "ուզել": "ուզում ուզեցի ուզեցիր ուզեց ուզեցինք ուզել ուզած կուզեմ կուզես կուզի կուզենք ուզեմ ուզես ուզի",
 "կարողանալ": "կարող կարողանում կարողացա կարողացար կարողացավ կարողացանք կարողացել կկարողանամ կկարողանաս կկարողանա",
}
DROP_N = {"տեսնել", "գտնել", "հասնել", "մտնել", "իջնել"}

def verb_forms(w):
    f = {w: 1.0}
    if not (w.endswith("ել") or w.endswith("ալ")):
        return f
    def add(x, k): f[x] = max(f.get(x, 0), k)
    if w in IRREG:
        for x in IRREG[w].split(): add(x, .35)
        return f
    stem = w[:-2]
    add(stem + "ում", .5); add(w + "ու", .15)
    if w.endswith("ել"):
        for s in ("եմ", "ես", "ի", "ենք", "եք", "են"):
            add("կ" + stem + s, .15); add(stem + s, .12)
        add(stem + "եք", .12)
        if w.endswith("ցնել"):
            a = stem[:-1] + "ր"
            for s in ("ի", "իր", "եց", "ինք", "իք", "ին", "ել", "ած"): add(a + s, .2)
        elif w in DROP_N:
            a = stem[:-1]
            for s in ("ա", "ար", "ավ", "անք", "աք", "ան", "ել", "ած"): add(a + s, .2)
        else:
            for s in ("եցի", "եցիր", "եց", "եցինք", "եցիք", "եցին", "ել", "ած"): add(stem + s, .2)
    else:  # -ալ
        for s in ("ամ", "աս", "ա", "անք", "աք", "ան"):
            add("կ" + stem + s, .15); add(stem + s, .12)
        if w.endswith("անալ") or w.endswith("ենալ"):
            base = w[:-4]; v = "ա" if w.endswith("անալ") else "ե"
            for s in ("ցա", "ցար", "ցավ", "ցանք", "ցաք", "ցան", "ցել", "ցած"): add(base + v + s, .2)
        else:
            for s in ("ացի", "ացիր", "աց", "ացինք", "ացիք", "ացին", "ացել", "ացած"): add(stem + s, .2)
    return f

hy, disp = {}, {}
rank = 0
for line in open(os.path.join(HERE, "data/hy_words.txt"), encoding="utf-8"):
    line = line.strip()
    if not line or line.startswith("#"): continue
    tag, words = line.split(":", 1)
    for raw in words.replace("-", " ").split():
        raw = raw.replace("՞", "").replace("՜", "").replace("՛", "")
        if not raw: continue
        w = raw.lower()
        if raw != w: disp[w] = raw
        base = int(400000 / (rank + 8)) + 50
        rank += 1
        forms = {"n": noun_forms, "a": adj_forms, "v": verb_forms}.get(tag.strip(), lambda x: {x: 1.0})(w)
        for form, k in forms.items():
            hy[form] = max(hy.get(form, 0), int(base * k) + 5)
            if raw != w and form != w and form.startswith(w):
                disp[form] = raw + form[len(w):]
with open(os.path.join(OUT, "dict_hy.txt"), "w", encoding="utf-8") as fo:
    for w, f in sorted(hy.items(), key=lambda kv: -kv[1]):
        fo.write(f"{w}\t{f}" + (f"\t{disp[w]}" if w in disp else "") + "\n")
print("hy words:", len(hy))

# ---------------- Russian ----------------
ru = {}
rank = 0
for line in open(os.path.join(HERE, "data/ru_words.txt"), encoding="utf-8"):
    for w in line.replace("-", " ").split():
        w = w.lower()
        ru[w] = max(ru.get(w, 0), int(400000 / (rank + 8)) + 50)
        if "ё" in w: ru[w.replace("ё", "е")] = ru[w]
        rank += 1
with open(os.path.join(OUT, "dict_ru.txt"), "w", encoding="utf-8") as fo:
    for w, f in sorted(ru.items(), key=lambda kv: -kv[1]):
        fo.write(f"{w}\t{f}\n")
print("ru words:", len(ru))
