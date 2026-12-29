"""Live pet-interaction map extractor, drift checker, and compact agent query CLI.

Parses authoritative Java sources + live dialogue catalog directly (no hand-copied snapshots).
Outputs:
  - docs/features/pet-interactions-graph.json  (structured machine-readable graph + SHA-256 hashes)
  - docs/features/pet-interactions-agent.md    (compact agent/developer reference index)

Usage:
  python scripts/pet_interaction_map.py --build
  python scripts/pet_interaction_map.py --check
  python scripts/pet_interaction_map.py --query rub
  python scripts/pet_interaction_map.py --query takeStew
"""
import argparse
import hashlib
import json
import re
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PKG = ROOT / "src/main/java/io/github/longshou/mcyukkuri"
CATALOG = ROOT / "src/main/resources/assets/mcyukkuri/dialogue/catalog.json"
OUT_JSON = ROOT / "docs/features/pet-interactions-graph.json"
OUT_MD = ROOT / "docs/features/pet-interactions-agent.md"

SOURCES = {
    "CareAction": PKG / "interaction/CareAction.java",
    "CareWheel": PKG / "interaction/CareWheel.java",
    "HandHold": PKG / "interaction/HandHold.java",
    "WheelService": PKG / "interaction/WheelService.java",
    "WheelAnswers": PKG / "interaction/WheelAnswers.java",
    "AnswerBeat": PKG / "interaction/AnswerBeat.java",
    "OperationRules": PKG / "interaction/OperationRules.java",
    "OperationLife": PKG / "interaction/OperationLife.java",
    "InteractionDispatch": PKG / "interaction/InteractionDispatch.java",
    "YukkuriInteractions": PKG / "entity/YukkuriInteractions.java",
    "OwnerHandReaction": PKG / "pet/OwnerHandReaction.java",
    "PetRequests": PKG / "pet/PetRequests.java",
    "HouseRule": PKG / "pet/rules/HouseRule.java",
    "Interrogation": PKG / "pet/rules/Interrogation.java",
    "RulesMath": PKG / "pet/rules/RulesMath.java",
    "GreetingReflex": PKG / "social/GreetingReflex.java",
    "OwnerFear": PKG / "social/OwnerFear.java",
    "SpeechAddress": PKG / "dialogue/SpeechAddress.java",
}


def rel(p: Path) -> str:
    return p.relative_to(ROOT).as_posix()


def sha256_file(p: Path) -> str:
    return hashlib.sha256(p.read_bytes()).hexdigest()[:16]


def read_text(p: Path) -> str:
    return p.read_text(encoding="utf-8")


def find_enum_block(text: str, name: str) -> str:
    m = re.search(rf"\benum\s+{re.escape(name)}\s*\{{", text)
    if not m:
        return ""
    i = m.end()
    depth = 1
    while i < len(text) and depth > 0:
        if text[i] == "{":
            depth += 1
        elif text[i] == "}":
            depth -= 1
        i += 1
    body = text[m.end():i - 1]
    return body.split(";", 1)[0]


def strip_comments(s: str) -> str:
    s = re.sub(r"/\*.*?\*/", "", s, flags=re.S)
    s = re.sub(r"//.*", "", s)
    return s


def parse_enum_names(text: str, name: str) -> list[str]:
    head = strip_comments(find_enum_block(text, name))
    out = []
    for m in re.finditer(r"(?:^|,)\s*([A-Z][A-Z0-9_]*)\s*(?:\([^)]*\))?(?=\s*(?:,|$))", head):
        out.append(m.group(1))
    return out


def parse_numeric_consts(text: str) -> dict[str, str]:
    out = {}
    for m in re.finditer(r"\bstatic\s+final\s+(?:int|double|float|long)\s+([^;]+);", text):
        stmt = m.group(1)
        for assign in stmt.split(","):
            am = re.match(r"\s*([A-Z][A-Z0-9_]*)\s*=\s*(.+?)\s*$", assign)
            if am:
                out[am.group(1)] = am.group(2)
    return out


def parse_methods(text: str, file_rel: str) -> list[dict]:
    lines = text.splitlines()
    methods = []
    pat = re.compile(r"^\s*(?:public|private|protected)?\s*(?:static\s+)?(?:final\s+)?(?:[\w.<>\[\]?]+)\s+([a-z][a-zA-Z0-9_]*)\s*\(([^)]*)\)\s*(?:\{|throws)")
    skip = {"if", "for", "while", "switch", "return", "new", "catch"}
    for idx, ln in enumerate(lines, 1):
        m = pat.match(ln)
        if m and m.group(1) not in skip:
            methods.append({"name": m.group(1), "line": idx, "sig": f"{m.group(1)}({m.group(2).strip()})", "file": file_rel})
    return methods


def parse_care_actions(text: str) -> list[dict]:
    head = strip_comments(find_enum_block(text, "CareAction"))
    actions = []
    for m in re.finditer(r"\b([A-Z][A-Z0-9_]*)\s*\(\s*(\d+)\s*,\s*([^)]+?)\s*\)", head):
        name, aid, grp = m.group(1), int(m.group(2)), m.group(3).strip()
        actions.append({"enum": name, "key": name.lower(), "id": aid, "group_or_tool": grp})
    return actions


def parse_care_wheel(text: str) -> dict:
    modes = []
    head = strip_comments(find_enum_block(text, "Mode"))
    for m in re.finditer(r"\b([A-Z][A-Z0-9_]*)\s*\(\s*(true|false)\s*\)", head):
        modes.append({"mode": m.group(1), "two_ring_categories": m.group(2) == "true"})

    pet_groups = {}
    pm = re.search(r"PET\s*=\s*List\.of\((.*?)\);", text, re.S)
    if pm:
        for gm in re.finditer(r'new\s+Group\(\s*"([^"]+)"\s*,\s*List\.of\((.*?)\)\s*\)', pm.group(1), re.S):
            pet_groups[gm.group(1)] = re.findall(r'"([^"]+)"', gm.group(2))

    single_modes = {}
    for sm in re.finditer(r"private\s+static\s+final\s+List<Group>\s+([A-Z]+)\s*=\s*single\((.*?)\);", text, re.S):
        toks = []
        for tok in sm.group(2).split(","):
            tok = tok.strip()
            if tok.startswith('"') and tok.endswith('"'):
                toks.append(tok.strip('"'))
            elif tok:
                toks.append(tok)
        single_modes[sm.group(1)] = toks

    pet_state = []
    psm = re.search(r"PET_STATE\s*=\s*Set\.of\((.*?)\);", text, re.S)
    if psm:
        pet_state = re.findall(r'"([^"]+)"', psm.group(1))

    label_remaps = []
    lm = re.search(r"labelKey\(.*?\)\s*\{(.*?)\n\s*\}", text, re.S)
    if lm:
        for ln in lm.group(1).splitlines():
            s = ln.strip()
            if s.startswith("if ") and "return" in s:
                label_remaps.append(s)

    return {
        "modes": modes,
        "pet_groups": pet_groups,
        "single_ring_modes": single_modes,
        "pet_state_clickable_refusals": pet_state,
        "label_remaps": label_remaps,
    }


def parse_greeting(text: str) -> dict:
    states = []
    sblk = strip_comments(find_enum_block(text, "State"))
    for m in re.finditer(r'([A-Z_]+)\(\s*"([^"]+)"\s*,\s*"([^"]+)"\s*,\s*YukkuriAction\.([A-Z_]+)\s*,\s*([^)]+)\)', sblk):
        states.append({
            "state": m.group(1), "event": m.group(2), "face": m.group(3),
            "clip": m.group(4), "after": m.group(5).strip(),
        })
    afters = []
    ablk = strip_comments(find_enum_block(text, "After"))
    for m in re.finditer(r'([A-Z_]+)\(\s*"([^"]+)"\s*,\s*"([^"]+)"\s*,\s*YukkuriAction\.([A-Z_]+)\s*\)', ablk):
        afters.append({"after": m.group(1), "event": m.group(2), "face": m.group(3), "clip": m.group(4)})
    return {"consts": parse_numeric_consts(text), "states": states, "after_beats": afters}


def parse_owner_hand(text: str) -> dict:
    moments = []
    mblk = strip_comments(find_enum_block(text, "Moment"))
    for m in re.finditer(r'([A-Z_]+)\(\s*"([^"]+)"\s*\)', mblk):
        moments.append({"moment": m.group(1), "event": m.group(2)})
    variants = sorted(set(re.findall(r'beat\(\s*Moment\.[A-Z_]+\s*,\s*"([^"]+)"', text)))
    return {"moments": moments, "variants": variants, "intervals": parse_numeric_consts(text)}


def parse_speech_address(text: str) -> dict:
    terms = []
    tblk = strip_comments(find_enum_block(text, "OwnerTerm"))
    for m in re.finditer(r'([A-Z_]+)\(\s*(null|"[^"]+")\s*\)', tblk):
        terms.append({"term": m.group(1), "variant": None if m.group(2) == "null" else m.group(2).strip('"')})
    addr_vars = []
    am = re.search(r"ADDRESS_VARIANTS\s*=\s*Set\.of\((.*?)\);", text, re.S)
    if am:
        addr_vars = re.findall(r'"([^"]+)"', am.group(1))
    return {
        "human_relations": parse_enum_names(text, "HumanRelation"),
        "owner_terms": terms,
        "kin": parse_enum_names(text, "Kin"),
        "address_variants": addr_vars,
    }


def parse_house_rule(text: str) -> dict:
    dm = re.search(r"DEFAULT\s*=\s*Set\.of\(([^)]*)\);", text)
    default = [x.strip() for x in dm.group(1).split(",") if x.strip()] if dm else []
    return {"rules": parse_enum_names(text, "HouseRule"), "default": default}


def parse_answer_beat(text: str) -> dict:
    rub_branches = sorted(set(re.findall(r'new\s+RubBeat\(\s*"([^"]+)"', text)))
    beat_events = sorted(set(re.findall(r'new\s+AnswerBeat\([^;]*?"([a-z][a-z0-9_]+)"', text, re.S)))
    return {
        "consts": parse_numeric_consts(text),
        "rub_branches": rub_branches,
        "beat_tokens": beat_events,
    }


def parse_take_stew_modes(text: str) -> list[str]:
    return sorted(set(re.findall(r"\b(TAKE_HAND|TAKE_BOWL)\b", text)))


def build_graph() -> dict:
    texts = {k: read_text(p) for k, p in SOURCES.items()}
    hashes = {rel(p): sha256_file(p) for p in SOURCES.values()}
    hashes[rel(CATALOG)] = sha256_file(CATALOG)

    cat_rows = json.loads(read_text(CATALOG))
    ev_counts = Counter()
    for row in cat_rows:
        for ev in row.get("events") or []:
            ev_counts[ev] += 1

    # Find all known event IDs referenced as string literals in interaction sources
    all_events = set(ev_counts.keys())
    referenced_events = {}
    for k, txt in texts.items():
        hits = sorted({s for s in re.findall(r'"([a-z][a-z0-9_]{2,})"', txt) if s in all_events})
        if hits:
            referenced_events[k] = {ev: ev_counts[ev] for ev in hits}

    # Methods index for entrypoints
    entrypoints = {
        "YukkuriInteractions": parse_methods(texts["YukkuriInteractions"], rel(SOURCES["YukkuriInteractions"])),
        "InteractionDispatch": parse_methods(texts["InteractionDispatch"], rel(SOURCES["InteractionDispatch"])),
        "WheelService": parse_methods(texts["WheelService"], rel(SOURCES["WheelService"])),
        "WheelAnswers": parse_methods(texts["WheelAnswers"], rel(SOURCES["WheelAnswers"])),
    }

    # Line counts for quick freshness visibility
    line_counts = {k: len(txt.splitlines()) for k, txt in texts.items()}

    return {
        "generator": "scripts/pet_interaction_map.py",
        "source_hashes": hashes,
        "source_line_counts": line_counts,
        "catalog_summary": {"total_lines": len(cat_rows), "unique_events": len(ev_counts)},
        "care_actions": parse_care_actions(texts["CareAction"]),
        "care_wheel": parse_care_wheel(texts["CareWheel"]),
        "hand_hold": {
            "act": parse_enum_names(texts["HandHold"], "Act"),
            "gesture": parse_enum_names(texts["HandHold"], "Gesture"),
            "lasting": parse_enum_names(texts["HandHold"], "Lasting"),
        },
        "house_rules": parse_house_rule(texts["HouseRule"]),
        "pet_requests": {
            "kinds": parse_enum_names(texts["PetRequests"], "Kind"),
            "consts": parse_numeric_consts(texts["PetRequests"]),
        },
        "interrogation": {
            "kinds": parse_enum_names(texts["Interrogation"], "Kind"),
            "outcomes": parse_enum_names(texts["Interrogation"], "Outcome"),
            "mercy": parse_enum_names(texts["Interrogation"], "Mercy"),
            "consts": parse_numeric_consts(texts["Interrogation"]),
        },
        "answer_beat": parse_answer_beat(texts["AnswerBeat"]),
        "owner_hand_reaction": parse_owner_hand(texts["OwnerHandReaction"]),
        "greeting_reflex": parse_greeting(texts["GreetingReflex"]),
        "operation_rules": {"consts": parse_numeric_consts(texts["OperationRules"])},
        "owner_fear": {"consts": parse_numeric_consts(texts["OwnerFear"]), "stances": parse_enum_names(texts["OwnerFear"], "Stance")},
        "speech_address": parse_speech_address(texts["SpeechAddress"]),
        "stew_pickup_modes": parse_take_stew_modes(texts["InteractionDispatch"]),
        "entrypoints": entrypoints,
        "referenced_dialogue_events": referenced_events,
    }


def render_md(g: dict) -> str:
    cw = g["care_wheel"]
    lines = [
        "# 宠物交互线（Agent 开发索引 · 自动生成）",
        "",
        "> 本文件与 [pet-interactions-graph.json](pet-interactions-graph.json) 由 [scripts/pet_interaction_map.py](../../scripts/pet_interaction_map.py) 直接从实时 Java 源码与 `catalog.json` 生成，**不要手工改写数据**。",
        "> 更新与漂移检查：`--build` 重建，`--check` 校验 SHA-256 哈希，`--query <关键词>` 按需查询单个分支。",
        "",
        f"- 权威源文件数：`{len(g['source_hashes']) - 1}` 个 Java + `catalog.json`（`{g['catalog_summary']['total_lines']}` 行 / `{g['catalog_summary']['unique_events']}` 个事件）",
        f"- `CareAction` 动作数：`{len(g['care_actions'])}`｜`CareWheel` 模式数：`{len(cw['modes'])}`｜`HouseRule`：`{len(g['house_rules']['rules'])}`｜`PetRequests`：`{len(g['pet_requests']['kinds'])}`｜`GreetingReflex` 状态：`{len(g['greeting_reflex']['states'])}`",
        "",
        "## 1. CareWheel 模式与分组",
        "",
        "| 模式 | 双环 | 分组 / 选项 |",
        "| --- | --- | --- |",
    ]
    for m in cw["modes"]:
        mn = m["mode"]
        if mn == "PET":
            desc = " · ".join(f"**{k}**: `{', '.join(v)}`" for k, v in cw["pet_groups"].items())
        elif mn == "PINNED":
            desc = f"复用 `BOUND`（`release` 显示为 `release.pin`）"
        elif mn == "ROLLCALL":
            desc = "服务端按听见范围内的自家宠物动态生成"
        else:
            desc = f"`{', '.join(cw['single_ring_modes'].get(mn, []))}`"
        lines.append(f"| `{mn}` | {'是' if m['two_ring_categories'] else '否'} | {desc} |")

    lines += [
        "",
        f"- 可点击（个体状态）拒绝原因：`{', '.join(cw['pet_state_clickable_refusals'])}`",
        "- 语境文案重映射：`labelKey`",
    ]
    for r in cw["label_remaps"]:
        lines.append(f"  - `{r}`")

    lines += [
        "",
        "## 2. 物理交互、家规、请求与盘问",
        "",
        f"- **`HandHold`**：`Act={g['hand_hold']['act']}`｜`Gesture={g['hand_hold']['gesture']}`｜`Lasting={g['hand_hold']['lasting']}`",
        f"- **`InteractionDispatch.takeStew` 取炖菜模式**：`{', '.join(g['stew_pickup_modes']) or '见源码'}`（含空手直接取菜，不仅限于持碗）",
        f"- **`HouseRule`（默认启用 `{', '.join(g['house_rules']['default'])}`）**：`{', '.join(g['house_rules']['rules'])}`",
        f"- **`PetRequests.Kind`**：`{', '.join(g['pet_requests']['kinds'])}`",
        f"  - 关键常量：`{', '.join(f'{k}={v}' for k, v in g['pet_requests']['consts'].items())}`",
        f"- **`Interrogation`**：`Kind={g['interrogation']['kinds']}`｜`Mercy={g['interrogation']['mercy']}`｜`Outcome={g['interrogation']['outcomes']}`",
        f"  - 关键常量：`{', '.join(f'{k}={v}' for k, v in g['interrogation']['consts'].items())}`",
        f"- **`OperationRules`（全局举起反射）**：`{', '.join(f'{k}={v}' for k, v in g['operation_rules']['consts'].items())}`",
        f"- **`OwnerFear`**：`Stance={g['owner_fear']['stances']}`｜`{', '.join(f'{k}={v}' for k, v in g['owner_fear']['consts'].items())}`",
        "",
        "## 3. 反应节拍与关系/称呼",
        "",
        f"- **`AnswerBeat.rub` 分支（E01）**：`{', '.join(g['answer_beat']['rub_branches'])}`",
        f"- **`OwnerHandReaction` 时刻与变体**：{', '.join(f'`{m['moment']}→{m['event']}`' for m in g['owner_hand_reaction']['moments'])}；变体：`{', '.join(g['owner_hand_reaction']['variants'])}`",
        f"- **`SpeechAddress`**：关系 `{', '.join(g['speech_address']['human_relations'])}`；主人固定称呼 `{', '.join(t['term'] + ('(' + str(t['variant']) + ')' if t['variant'] else '(默认饲主)') for t in g['speech_address']['owner_terms'])}`",
        "",
        "### `GreetingReflex`（打招呼必回礼，13 状态）",
        "",
        "| State | Event | Face | Clip | After |",
        "| --- | --- | --- | --- | --- |",
    ]
    for s in g["greeting_reflex"]["states"]:
        lines.append(f"| `{s['state']}` | `{s['event']}` | `{s['face']}` | `{s['clip']}` | `{s['after']}` |")

    lines += [
        "",
        "## 4. 核心入口方法索引（实时行号）",
        "",
    ]
    for cls, ms in g["entrypoints"].items():
        if not ms:
            continue
        lines.append(f"- **`{cls}`**（`{g['source_line_counts'][cls]}` 行）：" + "、".join(f"`{m['name']}:{m['line']}`" for m in ms[:18]) + (" 等" if len(ms) > 18 else ""))

    lines += [
        "",
        "## 5. 按需查询示例",
        "",
        "```powershell",
        "<py> scripts/pet_interaction_map.py --query takeStew",
        "<py> scripts/pet_interaction_map.py --query owner_picked_up",
        "<py> scripts/pet_interaction_map.py --query PENANCE",
        "<py> scripts/pet_interaction_map.py --check",
        "```",
        "",
    ]
    return "\n".join(lines)


def cmd_build():
    g = build_graph()
    OUT_JSON.parent.mkdir(parents=True, exist_ok=True)
    OUT_JSON.write_text(json.dumps(g, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    OUT_MD.write_text(render_md(g), encoding="utf-8")
    print(f"BUILT {rel(OUT_JSON)} & {rel(OUT_MD)} | actions={len(g['care_actions'])} modes={len(g['care_wheel']['modes'])} events_in_catalog={g['catalog_summary']['unique_events']} ref_files={len(g['referenced_dialogue_events'])}")


def cmd_check():
    if not OUT_JSON.is_file() or not OUT_MD.is_file():
        print("MISSING generated files; run --build")
        sys.exit(1)
    saved = json.loads(read_text(OUT_JSON))
    cur = build_graph()
    drift = []
    for k, h in cur["source_hashes"].items():
        if saved.get("source_hashes", {}).get(k) != h:
            drift.append(k)
    if drift:
        print("DRIFT detected in source file(s):")
        for d in drift:
            print("  -", d)
        print("Run: python scripts/pet_interaction_map.py --build")
        sys.exit(1)
    if read_text(OUT_MD) != render_md(cur):
        print("DRIFT in pet-interactions-agent.md; run --build")
        sys.exit(1)
    print(f"PET_MAP_OK sources={len(cur['source_hashes'])} actions={len(cur['care_actions'])} modes={len(cur['care_wheel']['modes'])}")


def cmd_query(kw: str):
    if not OUT_JSON.is_file():
        print("Run --build first")
        sys.exit(1)
    g = json.loads(read_text(OUT_JSON))
    q = kw.lower()
    hits = []
    for a in g["care_actions"]:
        if q in json.dumps(a, ensure_ascii=False).lower():
            hits.append(("CareAction", a))
    for m in g["care_wheel"]["modes"]:
        if q in m["mode"].lower():
            grp = g["care_wheel"]["pet_groups"] if m["mode"] == "PET" else g["care_wheel"]["single_ring_modes"].get(m["mode"], [])
            hits.append(("CareWheel.Mode", {"mode": m, "entries": grp}))
    for k, grp in g["care_wheel"]["pet_groups"].items():
        if q in k.lower() or any(q in x.lower() for x in grp):
            hits.append((f"CareWheel.PET.{k}", grp))
    for s in g["greeting_reflex"]["states"]:
        if q in json.dumps(s, ensure_ascii=False).lower():
            hits.append(("GreetingReflex.State", s))
    for m in g["owner_hand_reaction"]["moments"]:
        if q in json.dumps(m, ensure_ascii=False).lower():
            hits.append(("OwnerHandReaction.Moment", {"moment": m, "variants": g["owner_hand_reaction"]["variants"], "intervals": g["owner_hand_reaction"]["intervals"]}))
    for br in g["answer_beat"]["rub_branches"]:
        if q in br.lower():
            hits.append(("AnswerBeat.RubBranch", br))
    for r in g["house_rules"]["rules"]:
        if q in r.lower():
            hits.append(("HouseRule", {"rule": r, "default": r in g["house_rules"]["default"]}))
    for p in g["pet_requests"]["kinds"]:
        if q in p.lower():
            hits.append(("PetRequests.Kind", p))
    for cls, ms in g["entrypoints"].items():
        for m in ms:
            if q in m["name"].lower() or q in m["sig"].lower():
                hits.append(("Entrypoint", m))
    for cls, evs in g["referenced_dialogue_events"].items():
        for ev, cnt in evs.items():
            if q in ev.lower():
                hits.append((f"DialogueEvent({cls})", {"event": ev, "catalog_lines": cnt}))
    if not hits:
        print(f"No matches for {kw!r}")
        return
    for kind, val in hits[:25]:
        print(f"[{kind}] {json.dumps(val, ensure_ascii=False)}")
    if len(hits) > 25:
        print(f"... ({len(hits) - 25} more)")


def main():
    ap = argparse.ArgumentParser(description="Live pet-interaction map extractor and query CLI")
    g = ap.add_mutually_exclusive_group(required=True)
    g.add_argument("--build", action="store_true")
    g.add_argument("--check", action="store_true")
    g.add_argument("--query", metavar="KEYWORD")
    args = ap.parse_args()
    if args.build:
        cmd_build()
    elif args.check:
        cmd_check()
    else:
        cmd_query(args.query)


if __name__ == "__main__":
    main()
