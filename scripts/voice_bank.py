"""Compact agent-native Yukkuri voice bank CLI (dialogue-only, zero-plot, register-gated).

Reads structured JSON/JSONL under art/dialogue/voice-bank/ (zero external dependencies).
Supports first-class '*' wildcard entries, canonical glossary lookup, scene/emotion/register
filtering (daily / repro / abuse_pain / anti_pattern), and deterministic red-line linting.

Examples:
  python scripts/voice_bank.py --glossary 都会派
  python scripts/voice_bank.py --query --species marisa --identity pet --stage juvenile --scene scold_rules
  python scripts/voice_bank.py --query --species "*" --scene sukkiri_repro --register repro
  python scripts/voice_bank.py --query --species reimu --emotion pain_cry --register abuse_pain
  python scripts/voice_bank.py --search 船桨先森 --include-raw --register all
  python scripts/voice_bank.py --lint --species myon --identity pet --stage adult --zh "找到木棍先生了"
  python scripts/voice_bank.py --stats
  python scripts/voice_bank.py --check
"""
import argparse
import json
import os
import re
import subprocess
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BANK = ROOT / "art/dialogue/voice-bank"


def _shared_root() -> Path:
    try:
        common = subprocess.check_output(
            ["git", "rev-parse", "--path-format=absolute", "--git-common-dir"],
            cwd=ROOT, text=True, stderr=subprocess.DEVNULL,
        ).strip()
        if common:
            return Path(common).parent
    except Exception:
        pass
    return ROOT


RAW_DIR = Path(os.environ.get("MCYUKKURI_VOICE_RAW", _shared_root() / ".local/voice-corpus/raw"))

BASE_SPECIES = {
    "aquatic_marisa": "marisa",
    "house_marisa": "marisa",
    "dos_marisa": "marisa",
    "shell_marisa": "marisa",
    "kotatsu_marisa": "marisa",
}
STAGE_FALLBACK = {
    "baby": ["baby", "juvenile", "young", "adult"],
    "juvenile": ["juvenile", "young", "baby", "adult"],
    "young": ["young", "juvenile", "adult", "baby"],
    "adult": ["adult", "young", "juvenile", "baby"],
}
QTYPE_TAG = {"novel": "NOVEL", "manga": "MANGA", "wiki": "WIKI", "project_ref": "PROJ", "oyp_note": "OYP_EN"}

ERROR_RULES = [
    ("ren_for_yukkuri", re.compile(r"让人|人家|油家"), "指代油库里一律用「油」，不说「让人/人家/油家」"),
    ("age_sex_human_addr", re.compile(r"老头|老太婆|老太太|大叔|大妈|大婶|叔叔|阿姨|爷爷|奶奶|じじい|ばばあ|おじさん|おばさん"), "对人统一称「人类」（骂作「粪人类/粪奴隶」），禁用年龄性别称呼"),
    ("alice_term", re.compile(r"都市派|都凯哈"), "统一用「都会派」，禁用「都市派/都凯哈」"),
    ("xinghu_typo", re.compile(r"幸乎"), "幼语口音写作「幸胡」而非「幸乎」"),
    ("human_body_zh", re.compile(r"腮帮子?|脸颊|胸口|喉咙|胳膊|膝盖|手指"), "避免人类专属部位词（腮帮/脸颊/胸口/喉咙/胳膊/膝盖/手指）"),
    ("human_body_ja", re.compile(r"ほっぺ|頬|むね|胸|のど|喉|ひざ|膝|うで|腕"), "避免日文人体部位词（ほっぺ/むね/のど/ひざ/うで）"),
    ("untranslated_ze", re.compile(r"哒ze|ze!|nanoje", re.I), "中文台词避免混留未译罗马音（哒ze/ze!/nanoje）"),
]
WARN_RULES = [
    ("self_narration", re.compile(r"正在.{0,6}(做|铺|摆|放|洗|吃|走|睡|跑)|我现在|要把.{0,6}(放|铺|摆)|从地上举|举到了半空|准备闭上"), "疑似白描自身动作（12-29：偶尔可允许，但勿持续白描/报幕）"),
    ("robot_tone", re.compile(r"根据.{0,6}(分析|观察|阅读|评估)|阈值|效率|机制|参数|检索|指标|语义偏差|热量储备|建议立刻|请您协助|合规|权限"), "疑似机器人/说明书/职场腔，请压缩为油库里短句与直白利害"),
    ("over_polite_n21", re.compile(r"感谢您|深感荣幸|非常抱歉|合格的宠物|元气满满地活动|请发发慈悲|施舍一点"), "疑似 N21 过度拟人播音腔/敬语（非敬畏型帕秋莉时应去客套）"),
    ("fear_heights", re.compile(r"好高好怕|恐高|怕摔下去|掉下去会"), "油库里不恐高/不怕坠落（用户 12-28），改写真正介意的事"),
    ("greet_shy", re.compile(r"害羞|脸红|不好意思打招呼|难为情"), "打招呼是本能反射，不会害羞脸红（用户 12-28）"),
]
MYON_STICK = re.compile(r"木棍|树枝|棍子|棒さん|Mr\.\s*Stick", re.I)
MIYO_RE = re.compile(r"咪呦|みょん|みょ")
KINBAO_RE = re.compile(r"金寶|金宝|ちーんぽ|ちんぽ")


def load_jsonl(name: str, base: Path = BANK) -> list[dict]:
    p = base / name
    if not p.is_file():
        return []
    return [json.loads(ln) for ln in p.read_text(encoding="utf-8").splitlines() if ln.strip()]


def load_raw_jsonl(name: str) -> list[dict]:
    return load_jsonl(name, RAW_DIR)


def load_json(name: str):
    p = BANK / name
    return json.loads(p.read_text(encoding="utf-8")) if p.is_file() else {}


def register_ok(row_reg: str, want_reg: str) -> bool:
    if want_reg == "all":
        return row_reg != "anti_pattern"
    if row_reg == "anti_pattern":
        return False
    return row_reg == want_reg


def score_match(row: dict, species: str, identity: str | None, stage: str | None,
                scene: str | None, emotion: str | None, text_kw: str) -> int:
    rsp = row.get("species") or "*"
    if species == "*":
        sp_pts = 80 if rsp == "*" else 50
    else:
        base = BASE_SPECIES.get(species, species)
        if rsp == species:
            sp_pts = 100
        elif rsp == base:
            sp_pts = 72
        elif rsp == "*":
            sp_pts = 62  # universal pool is first-class!
        elif BASE_SPECIES.get(rsp) == base:
            sp_pts = 40
        else:
            return -1

    ridn = row.get("identity") or "*"
    if not identity or identity == "*":
        id_pts = 12 if ridn == "*" else 8
    elif ridn == identity:
        id_pts = 30
    elif ridn == "*":
        id_pts = 20
    else:
        id_pts = 4

    rst = row.get("stage") or "*"
    if not stage or stage == "*":
        st_pts = 10 if rst == "*" else 6
    elif rst == stage:
        st_pts = 20
    elif rst == "*":
        st_pts = 14
    else:
        order = STAGE_FALLBACK.get(stage, [stage])
        st_pts = max(2, 14 - 4 * order.index(rst)) if rst in order else 2

    sc_pts = 0
    if scene:
        rsc = row.get("scene") or "general"
        if rsc == scene:
            sc_pts = 35
        elif scene in (row.get("tags") or []):
            sc_pts = 20
    em_pts = 0
    if emotion:
        rem = row.get("emotion") or "neutral"
        if rem == emotion:
            em_pts = 28

    kw_pts = 0
    if text_kw:
        hay = " ".join(str(row.get(k, "")) for k in ("orig", "zh_gloss", "cue", "bad_zh", "good_zh", "tone_mechanic", "why", "scene")).lower()
        for tok in text_kw.lower().split():
            if tok in hay:
                kw_pts += 12
    return sp_pts + id_pts + st_pts + sc_pts + em_pts + kw_pts


def cmd_glossary(args):
    g = load_json("glossary.json")
    terms = g.get("canonical_terms", [])
    q = (args.glossary or "").strip().lower()
    if q and q != "all":
        terms = [t for t in terms if q in json.dumps(t, ensure_ascii=False).lower()]
    if args.format == "json":
        print(json.dumps(terms, ensure_ascii=False, indent=2))
        return
    print(f"# GLOSSARY ({len(terms)} terms | priority: {g.get('rule_priority', '')})")
    for t in terms:
        ja_txt = f" | ja:{','.join(v['text'] for v in t.get('allowed_ja', []))}" if t.get('allowed_ja') else ""
        note_txt = f" ({t['note']})" if t.get('note') else ""
        print(f"- [{t['status']} | {t['species']}] {t['id']} -> {t['canonical_zh']}{ja_txt}{note_txt}")


def cmd_query(args):
    profiles = load_jsonl("profiles.jsonl")
    quotes = load_jsonl("quotes.jsonl")
    contrasts = load_jsonl("contrasts.jsonl")
    conflicts = load_json("conflicts.json")

    sp = (args.species or "*").strip().lower()
    idn = args.identity.strip().lower() if args.identity else None
    st = args.stage.strip().lower() if args.stage else None
    scene = args.scene.strip().lower() if args.scene else None
    emotion = args.emotion.strip().lower() if args.emotion else None
    reg = args.register
    text_kw = (args.text or "").strip()

    best_p, best_sc = None, -1
    if sp != "*":
        for p in profiles:
            sc = score_match(p, sp, idn, st, None, None, "")
            if sc > best_sc:
                best_sc, best_p = sc, p

    q_ranked, anti = [], []
    for q in quotes:
        if q.get("register") == "anti_pattern" or q.get("polarity") == "anti_pattern":
            if sp in ("*", "reimu", "marisa") and (not idn or idn in ("*", "pet")):
                anti.append(q)
            continue
        if not register_ok(q.get("register", "daily"), reg):
            continue
        sc = score_match(q, sp, idn, st, scene, emotion, text_kw)
        if sc >= 55:
            q_ranked.append((sc, q))
    q_ranked.sort(key=lambda x: (
        -x[0],
        0 if x[1].get("lang") == "zh_native" else 1 if x[1]["source_type"] == "novel" else 2 if x[1]["source_type"] == "manga" else 3,
        x[1]["id"],
    ))

    c_ranked = []
    if reg in ("daily", "all"):
        for c in contrasts:
            sc = score_match(c, sp, idn, st, scene, emotion, text_kw)
            if sp == "*" and scene and c.get("scene_cat") != scene:
                continue
            if sc >= 55:
                c_ranked.append((sc, c))
        c_ranked.sort(key=lambda x: (-x[0], x[1]["id"]))

    base = BASE_SPECIES.get(sp, sp)
    rel_cf = [cf for cf in conflicts if sp in cf.get("species", []) or base in cf.get("species", [])] if sp != "*" else []

    picked_q = [x[1] for x in q_ranked[: args.max_quotes]]
    picked_c = [x[1] for x in c_ranked[: args.max_contrasts]]

    if args.format == "json":
        print(json.dumps({
            "query": {"species": sp, "identity": idn, "stage": st, "scene": scene, "emotion": emotion, "register": reg},
            "profile": best_p, "conflicts": rel_cf, "quotes": picked_q, "anti_patterns": anti[:2], "contrasts": picked_c,
        }, ensure_ascii=False, indent=2))
        return

    out = []
    if best_p:
        out.append(f"# VOICE: {best_p['id']} — {best_p['label']}")
        out.append(f"- Rhythm: {best_p['rhythm']}")
        out.append(f"- Anchors: {' / '.join(best_p['lexical_anchors'])}")
        out.append(f"- Avoid: {'；'.join(best_p['forbidden_drift'][:4])}")
        if best_p.get("coverage_note"):
            out.append(f"- Note: {best_p['coverage_note']}")
    else:
        out.append(f"# VOICE: universal ({sp}/{idn or '*'}/{st or '*'}) | reg={reg}")

    if rel_cf:
        out.append("\n## CONFLICTS")
        for cf in rel_cf:
            out.append(f"- [{cf['severity'].upper()}] {cf['summary']}")

    out.append(f"\n## QUOTES ({len(picked_q)} | reg={reg}, scene={scene or '*'}, emo={emotion or '*'})")
    for q in picked_q:
        tag = f"{QTYPE_TAG.get(q['source_type'], q['source_type'])} {q['source']} | {q['species']}.{q['identity']}.{q['stage']} | {q['scene']}/{q['emotion']} | {q['register']}"
        out.append(f"- [{tag}] {q['orig']}")
        if q.get("zh_gloss") and q["zh_gloss"] != q["orig"]:
            out.append(f"  => {q['zh_gloss']}")
        if q.get("cue"):
            out.append(f"  cue: {q['cue']} | {q.get('tone_mechanic', '')}")
    if not picked_q:
        out.append("- (None for this filter — try --register all or --species '*')")

    if anti and reg in ("daily", "all"):
        out.append("\n## ANTI-PATTERN (DO NOT IMITATE)")
        for q in anti[:2]:
            out.append(f"- [{q['source']}] {q['orig']} => {q['zh_gloss']}")

    if picked_c:
        out.append(f"\n## CONTRASTS (P project-original, {len(picked_c)})")
        for c in picked_c:
            out.append(f"- [{c.get('scene', '')}] BAD: {c['bad_zh']}  ||  GOOD: {c['good_zh']}")
    print("\n".join(out))


def cmd_search(args):
    kw = args.search.lower()
    sp = args.species.lower() if args.species else None
    reg = args.register
    hits = []
    for q in load_jsonl("quotes.jsonl"):
        if sp and sp != "*" and q["species"] not in (sp, "*", BASE_SPECIES.get(sp)):
            continue
        if q.get("register") != "anti_pattern" and not register_ok(q.get("register", "daily"), reg):
            continue
        hay = f"{q['orig']} {q.get('zh_gloss','')} {q.get('cue','')} {q.get('scene','')} {q.get('emotion','')}".lower()
        if kw in hay:
            hits.append(("curated", q["source"], f"{q['species']}.{q['identity']}.{q['stage']}|{q['register']}", q["orig"], q.get("zh_gloss", "")))
    if args.include_raw:
        raw_rows = load_raw_jsonl("novels_raw.jsonl")
        if not raw_rows:
            print(f"(local raw pool absent at {RAW_DIR / 'novels_raw.jsonl'})")
        for r in raw_rows:
            if sp and sp != "*" and r["species"] not in (sp, "*", BASE_SPECIES.get(sp)):
                continue
            if not register_ok(r.get("register", "daily"), reg):
                continue
            if kw in r["line"].lower() or kw in r.get("scene", "").lower() or kw in r.get("emotion", "").lower():
                tag = "ANTI" if r.get("register") == "anti_pattern" else "raw"
                hits.append((tag, r["novel_id"], f"{r['species']}.{r['identity']}.{r['stage']}|{r['register']}|{r['scene']}/{r['emotion']}", r["line"], ""))
    for kind, src, ctx, orig, gloss in hits[: args.limit]:
        extra = f" => {gloss}" if (kind == "curated" and gloss and gloss != orig) else ""
        print(f"[{kind} | {src} | {ctx}] {orig}{extra}")
    print(f"-- {min(len(hits), args.limit)} / {len(hits)} matches")


def lint_one(item: dict) -> list[tuple[str, str, str]]:
    sp = (item.get("species") or "").lower()
    idn = (item.get("identity") or "").lower()
    zh = item.get("zh") or item.get("chinese") or ""
    ja = item.get("ja") or item.get("japanese") or ""
    blob = f"{zh}\n{ja}"
    issues = []
    for rid, rx, msg in ERROR_RULES:
        if rid == "human_body_ja":
            if ja and rx.search(ja):
                issues.append(("ERROR", rid, msg))
        elif rid == "untranslated_ze":
            if zh and rx.search(zh):
                issues.append(("ERROR", rid, msg))
        elif rx.search(blob):
            issues.append(("ERROR", rid, msg))
    if sp == "myon":
        if MYON_STICK.search(blob):
            issues.append(("ERROR", "myon_stick", "妖梦认知里叼着的是「楼观剑」，禁止称木棍/树枝/棒さん/Mr. Stick（用户 12-27）"))
        if MIYO_RE.search(blob) and KINBAO_RE.search(blob):
            issues.append(("ERROR", "myon_mixed_tic", "妖梦 miyo 与 kinbao 口癖严格互斥，禁止混用"))
        if idn == "special" and len(zh.strip("。.！!？?…~～ ")) > 6:
            issues.append(("ERROR", "myon_redeye_speech", "红眼妖梦不会说话，只发短音（用户 12-27）"))
    for rid, rx, msg in WARN_RULES:
        if zh and rx.search(zh):
            issues.append(("WARN", rid, msg))
    return issues


def cmd_lint(args):
    items = json.loads(Path(args.file).read_text(encoding="utf-8")) if args.file else [
        {"id": "cli", "species": args.species or "", "identity": args.identity or "", "stage": args.stage or "", "zh": args.zh or "", "ja": args.ja or ""}
    ]
    if isinstance(items, dict):
        items = [items]
    errs = warns = 0
    for it in items:
        ident = it.get("id") or f"{it.get('species')}.{it.get('stage')}"
        for lvl, rid, msg in lint_one(it):
            if lvl == "ERROR": errs += 1
            else: warns += 1
            print(f"[{lvl}] {ident} {rid}: {msg}")
    print(f"-- LINT DONE: items={len(items)} errors={errs} warnings={warns}")
    if errs:
        sys.exit(1)


def cmd_stats(_args):
    profiles = load_jsonl("profiles.jsonl")
    quotes = load_jsonl("quotes.jsonl")
    contrasts = load_jsonl("contrasts.jsonl")
    raw = load_raw_jsonl("novels_raw.jsonl")
    oyp = load_raw_jsonl("oyp_notes.jsonl")
    raw_note = f"{len(raw)}" if raw else f"0 (local pool absent: {RAW_DIR})"
    print(f"Profiles: {len(profiles)} | Curated quotes: {len(quotes)} | Contrasts: {len(contrasts)} | Clean utterance pool: {raw_note} | OYP notes: {len(oyp)}")
    print("Curated by register:", dict(Counter(q.get("register") for q in quotes)))
    print("Curated by species :", dict(Counter(q.get("species") for q in quotes)))
    print("Curated by scene   :", dict(Counter(q.get("scene") for q in quotes)))
    print("Curated by emotion :", dict(Counter(q.get("emotion") for q in quotes)))
    print("Raw pool by register:", dict(Counter(r.get("register") for r in raw)))
    print("Raw pool by species :", dict(Counter(r.get("species") for r in raw)))
    print("Raw pool by scene   :", dict(Counter(r.get("scene") for r in raw).most_common(12)))


def cmd_check(_args):
    errors = []
    g = load_json("glossary.json")
    tax = g.get("taxonomy", {})
    profiles = load_jsonl("profiles.jsonl")
    quotes = load_jsonl("quotes.jsonl")
    contrasts = load_jsonl("contrasts.jsonl")
    raw = load_raw_jsonl("novels_raw.jsonl")
    conflicts = load_json("conflicts.json")

    def uniq(rows, name):
        seen = set()
        for r in rows:
            rid = r.get("id")
            if not rid or rid in seen:
                errors.append(f"{name}: missing/duplicate id {rid!r}")
            seen.add(rid)

    uniq(profiles, "profiles.jsonl")
    uniq(quotes, "quotes.jsonl")
    uniq(contrasts, "contrasts.jsonl")
    uniq(raw, "novels_raw.jsonl")
    uniq(conflicts, "conflicts.json")

    valid_sc = set(tax.get("scene", []))
    valid_em = set(tax.get("emotion", []))
    valid_rg = set(tax.get("register", []))
    for q in quotes:
        if q.get("source_type") not in QTYPE_TAG:
            errors.append(f"quotes[{q['id']}]: invalid source_type {q.get('source_type')!r}")
        if valid_sc and q.get("scene") not in valid_sc:
            errors.append(f"quotes[{q['id']}]: invalid scene {q.get('scene')!r}")
        if valid_em and q.get("emotion") not in valid_em:
            errors.append(f"quotes[{q['id']}]: invalid emotion {q.get('emotion')!r}")
        if valid_rg and q.get("register") not in valid_rg:
            errors.append(f"quotes[{q['id']}]: invalid register {q.get('register')!r}")
        if not q.get("orig") or not q.get("source"):
            errors.append(f"quotes[{q['id']}]: empty orig or source")
    for r in raw:
        if not isinstance(r.get("line"), str) or not r["line"].strip():
            errors.append(f"novels_raw[{r.get('id')}]: empty line")
        if valid_rg and r.get("register") not in valid_rg:
            errors.append(f"novels_raw[{r['id']}]: invalid register {r.get('register')!r}")
    for c in contrasts:
        if not c.get("bad_zh") or not c.get("good_zh"):
            errors.append(f"contrasts[{c['id']}]: empty bad_zh or good_zh")
    if errors:
        for e in errors[:25]:
            print("ERR:", e)
        sys.exit(1)
    print(f"VOICE_BANK_OK profiles={len(profiles)} quotes={len(quotes)} contrasts={len(contrasts)} raw={len(raw)} glossary={len(g.get('canonical_terms', []))} conflicts={len(conflicts)}")


def main():
    ap = argparse.ArgumentParser(description="Agent-native Yukkuri voice bank CLI")
    gm = ap.add_mutually_exclusive_group(required=True)
    gm.add_argument("--query", action="store_true")
    gm.add_argument("--glossary", nargs="?", const="all", metavar="TERM")
    gm.add_argument("--search", metavar="KEYWORD")
    gm.add_argument("--lint", action="store_true")
    gm.add_argument("--stats", action="store_true")
    gm.add_argument("--check", action="store_true")

    ap.add_argument("--species", default="*")
    ap.add_argument("--identity")
    ap.add_argument("--stage")
    ap.add_argument("--scene")
    ap.add_argument("--emotion")
    ap.add_argument("--register", choices=["daily", "repro", "abuse_pain", "all"], default="daily")
    ap.add_argument("--text")
    ap.add_argument("--max-quotes", type=int, default=5)
    ap.add_argument("--max-contrasts", type=int, default=3)
    ap.add_argument("--format", choices=["md", "json"], default="md")
    ap.add_argument("--include-raw", action="store_true")
    ap.add_argument("--limit", type=int, default=12)
    ap.add_argument("--zh")
    ap.add_argument("--ja")
    ap.add_argument("--file")

    args = ap.parse_args()
    if args.glossary is not None:
        cmd_glossary(args)
    elif args.query:
        cmd_query(args)
    elif args.search is not None:
        cmd_search(args)
    elif args.lint:
        cmd_lint(args)
    elif args.stats:
        cmd_stats(args)
    elif args.check:
        cmd_check(args)


if __name__ == "__main__":
    main()
