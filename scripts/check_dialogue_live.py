"""Find dead dialogue events and verify owner-address rules in the runtime catalog (read-only).

1. Every event in the generated catalog must be reachable from `src/main/java`: either the exact string literal appears
   outside `NativeDialogue.java` (whose priority table alone does not cue anything), or the event extends a literal that
   the code builds ids from — a literal followed by `+` (`"narrate_" + kind`) or a `static final String` constant.
2. Owner-address catalog check:
   - No line of an unmarked shared event reachable by the owner may contain 家伙 / 人类 / 你这 (unless explicitly gated
     to a non-pet identity variant such as `wild` or `stray*`).
   - Owner-routed events (`SpeechAddress.ownerEvent` targets) may contain 家伙 / 人类 / 你这 only on `variant="hostile"`
     (which `DialogueStyle.forRelation` unlocks exclusively for `OWNER_HOSTILE`).
   - Non-owner events must not declare `variant="hostile"`.

Run: python scripts/check_dialogue_live.py --check
"""
import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CATALOG = ROOT / 'src/main/resources/assets/mcyukkuri/dialogue/catalog.json'
ZH_CN = ROOT / 'src/main/resources/assets/mcyukkuri/lang/zh_cn.json'
SPEECH_ADDRESS = ROOT / 'src/main/java/io/github/longshou/mcyukkuri/dialogue/SpeechAddress.java'
JAVA = ROOT / 'src/main/java'
PRIORITY_TABLE = 'NativeDialogue.java'
LITERAL = re.compile(r'"([a-z][a-z0-9_]*)"')
CONCAT = re.compile(r'"([a-z][a-z0-9_]*)"\s*\+')
CONSTANT = re.compile(r'static\s+final\s+String\s+[^;]*?=\s*"([a-z][a-z0-9_]*)"')
CONSTANT_LIST = re.compile(r'static\s+final\s+String\s+([^;]+);')
SPEAKING = re.compile(r'\b(speak\w*|say\w*|showReaction\w*|act|cue\w*|line)\s*\(', re.IGNORECASE)
ROUTED_CASE = re.compile(r'case\s+"([a-z0-9_]+)"\s*->\s*"([a-z0-9_]+)"\s*;')

FORBIDDEN_OWNER_TERMS = ('家伙', '人类', '你这')

# Shared events explicitly NOT addressed to a pet's own owner (stranger/hostile human greetings,
# shop/exam/elder/stray-only calls, wild-only kin defense, peer/predator/kin-only chatter, ambient self-talk).
NON_OWNER_EVENTS = frozenset({
    # Stranger / hostile human address and unowned-only human interactions
    'addr_human_kind', 'addr_human_hostile_wary', 'addr_human_hostile_man', 'addr_human_hostile_old',
    'human_food_ask', 'human_food_demand', 'lead_stranger_on', 'lead_struggle',
    'plea_sad', 'elder_warn', 'elder_kind', 'shop_appeal', 'shop_bought', 'exam_pass',
    # Wild / non-owner parent defense (KinWitness owned branch uses kin_plea_nuzzle / kin_plea_kowtow)
    'kin_charge', 'kin_charge_more', 'kin_plea_cry', 'kin_plea_cry_more',
    # Peer, predator, kin-to-kin, or ambient self-talk (no human owner listener)
    'badge_proud', 'beg_curse',
    'corpse_eater_defiant', 'corpse_eater_seen', 'corpse_eater_unwilling',
    'corpse_guard_drive', 'corpse_guard_give_up', 'corpse_guard_relent',
    'date_fond', 'family_alarm_call', 'family_alarm_calm',
    'hatless_jeer', 'hatless_sanction', 'hatless_sanction_drive',
    'hatless_scorn', 'hatless_shoo', 'hatless_whisper',
    'idle', 'kin_comfort_received', 'mold_scorn', 'mold_shun_unaware',
    'protect_taunt', 'quarrel_apology_answered', 'sever_cold_scoff', 'sibling_sever_cold',
    # Its own food heap: an owner may take from it, so these meet strangers and other yukkuri only
    'pile_shout_human', 'pile_shout_yukkuri', 'pile_press_human', 'pile_press_yukkuri', 'pile_plead_human', 'pile_plead_yukkuri',
    'pile_scold_away', 'pile_whimper', 'pile_call_others', 'pile_mourn', 'pile_thief_seen', 'pile_look_after',
    # Food held out by a stranger (FoodAnswer: an owner is met with neither pride nor suspicion)
    'food_proud', 'food_suspicious',
})


def routed_owner_map():
    """Parse shared -> owner event routing from SpeechAddress.ownerEvent."""
    text = SPEECH_ADDRESS.read_text(encoding='utf-8')
    start = text.find('ownerEvent(')
    if start < 0:
        return {}
    end = text.find('default ->', start)
    block = text[start:end if end > start else len(text)]
    return dict(ROUTED_CASE.findall(block))


def direct_owner_events():
    """Parse owner-only event ids from SpeechAddress.isOwnerEvent."""
    text = SPEECH_ADDRESS.read_text(encoding='utf-8')
    start = text.find('isOwnerEvent(')
    if start < 0:
        return set()
    end = text.find('default ->', start)
    block = text[start:end if end > start else len(text)]
    return set(LITERAL.findall(block))


def catalog_events(catalog_path=CATALOG):
    events = set()
    for entry in json.loads(catalog_path.read_text(encoding='utf-8')):
        value = entry.get('events') or entry.get('event') or []
        events.update([value] if isinstance(value, str) else value)
    return events


def java_literals():
    exact, prefixes = set(), set()
    for path in JAVA.rglob('*.java'):
        if path.name == PRIORITY_TABLE:
            continue
        text = path.read_text(encoding='utf-8')
        exact.update(LITERAL.findall(text))
        # Built ids count only where speech is built: a concatenation on a speaking line, or a constant in the dialogue package
        # (log tags such as "family_" + kind would otherwise keep every family_* event alive).
        for line in text.splitlines():
            if SPEAKING.search(line):
                prefixes.update(CONCAT.findall(line))
        if path.parent.name == 'dialogue':
            prefixes.update(CONSTANT.findall(text))
            for declaration in CONSTANT_LIST.findall(text):  # `String FOOD = "count_food", STOCK = "count_stock"`
                prefixes.update(LITERAL.findall(declaration))
    return exact, prefixes


def dead_events(catalog_path=CATALOG):
    exact, prefixes = java_literals()
    def live(event):
        return event in exact or any(
            (p.endswith('_') and event.startswith(p)) or event.startswith(p + '_') for p in prefixes)
    return sorted(e for e in catalog_events(catalog_path) if not live(e))


def owner_address_errors(catalog_path=CATALOG, zh_path=ZH_CN):
    """Validate owner-address rules across the runtime catalog."""
    errors = []
    routing = routed_owner_map()
    if not routing:
        return ['SpeechAddress.ownerEvent routing table could not be parsed']
    routed_shared = set(routing.keys())
    owner_events = set(routing.values()) | direct_owner_events()

    catalog = json.loads(catalog_path.read_text(encoding='utf-8'))
    zh = json.loads(zh_path.read_text(encoding='utf-8'))

    non_hostile_counts = {ev: 0 for ev in owner_events}
    for entry in catalog:
        key = entry.get('key', '')
        ident = entry.get('id', key)
        variant = entry.get('variant')
        text = zh.get(key, '')
        hits = [term for term in FORBIDDEN_OWNER_TERMS if term in text]
        raw_events = entry.get('events') or entry.get('event') or []
        ev_list = [raw_events] if isinstance(raw_events, str) else raw_events
        non_pet_variant = variant in ('wild', 'stray') or (isinstance(variant, str) and variant.startswith('stray_'))

        for ev in ev_list:
            if ev in owner_events:
                if variant != 'hostile':
                    non_hostile_counts[ev] += 1
                    if hits:
                        errors.append(
                            f'owner event {ev} line {ident} (variant={variant}) contains {hits} without variant=hostile: {text}'
                        )
            else:
                if variant == 'hostile':
                    errors.append(f'non-owner event {ev} line {ident} uses variant=hostile (reserved for owner events)')
                if ev in routed_shared or ev in NON_OWNER_EVENTS:
                    continue
                if hits and not non_pet_variant:
                    errors.append(
                        f'owner-reachable shared event {ev} line {ident} (variant={variant}) contains {hits}: {text}'
                    )

    for ev, count in sorted(non_hostile_counts.items()):
        if count == 0:
            errors.append(f'owner event {ev} has no non-hostile line in catalog')
    return errors


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument('--check', action='store_true', help='exit non-zero when a dead event or owner-address violation exists')
    parser.add_argument('--catalog', type=Path, default=CATALOG, help='catalog.json path (for testing)')
    parser.add_argument('--zh', type=Path, default=ZH_CN, help='zh_cn.json path (for testing)')
    args = parser.parse_args()
    dead = dead_events(args.catalog)
    for event in dead:
        print(f'dead dialogue event: {event} (no cue in src/main/java outside {PRIORITY_TABLE})')
    addr_errors = owner_address_errors(args.catalog, args.zh)
    for err in addr_errors:
        print(f'owner address violation: {err}')
    if not dead and not addr_errors:
        print('dialogue events: all reachable; owner-address rules: clean')
    return 1 if args.check and (dead or addr_errors) else 0


if __name__ == '__main__':
    sys.exit(main())
