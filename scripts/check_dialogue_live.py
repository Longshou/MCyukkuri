"""Find dead dialogue events and verify owner-address rules in the runtime catalog (read-only).

1. Every event in the generated catalog must be reachable from `src/main/java`: either the exact string literal appears
   outside `NativeDialogue.java` (whose priority table alone does not cue anything), or the event extends a literal that
   the code builds ids from — a literal followed by `+` (`"narrate_" + kind`) or a `static final String` constant.
2. Owner-address catalog check:
   - No line of an unmarked shared event reachable by the owner may contain 家伙 / 人类 / 你这 (unless explicitly gated
     to a non-pet identity variant such as `wild` or `stray*`).
   - Owner-routed events (`SpeechAddress.ownerEvent` targets) may contain 家伙 / 人类 / 你这 only on `variant="hostile"`
     (which `DialogueStyle.forRelation` unlocks exclusively for `OWNER_HOSTILE`).
   - 粪人类 / 粪奴隶 may be thrown at the owner too, but only by a rude or crossed speaker: the variants `RUDE_VARIANTS`
     and the events `RUDE_EVENTS`, which only a defiant one speaks. 你这么 / 你这一回 (so much, this once) are no address and never count.
   - Non-owner events must not declare `variant="hostile"`.

Run: python scripts/check_dialogue_live.py --check
"""
import argparse
from collections import Counter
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
RUDE_TERMS = ('粪人类', '粪奴隶')
RUDE_VARIANTS = frozenset({'cocky', 'insolent', 'proud', 'hostile'})
RUDE_EVENTS = frozenset({'basket_refuse_defiant'})

# Shared events explicitly NOT addressed to a pet's own owner (stranger/hostile human greetings,
# shop/exam/elder/stray-only calls, wild-only kin defense, peer/predator/kin-only chatter, ambient self-talk).
NON_OWNER_EVENTS = frozenset({
    # Stranger / hostile human address and unowned-only human interactions
    'addr_human_kind', 'addr_human_hostile_wary', 'addr_human_hostile_rude',
    'human_food_ask', 'human_food_demand', 'lead_stranger_on', 'lead_stranger_off', 'lead_stranger_look', 'lead_struggle',
    'plea_sad', 'plea_sad_shop', 'plea_sad_reserve_lost', 'elder_warn', 'elder_kind', 'shop_appeal', 'shop_bought', 'exam_pass',
    'exam_answer_owner_becoming', 'wild_plea_keep',
    # Wild / non-owner parent defense (KinWitness owned branch uses kin_plea_nuzzle / kin_plea_kowtow)
    'kin_charge', 'kin_charge_more', 'kin_plea_cry', 'kin_plea_cry_more', 'kin_stand', 'kin_beg',
    # Peer, predator, kin-to-kin, or ambient self-talk (no human owner listener)
    'badge_proud', 'badge_mock', 'beg_curse',
    'carrion_drawn', 'carrion_look', 'carrion_stench_retreat',
    'corpse_eater_defiant', 'corpse_eater_seen', 'corpse_eater_unwilling',
    'corpse_eater_tempt', 'corpse_eater_tempt_ashamed', 'corpse_eater_tempt_greedy',
    'corpse_eater_tempt_desperate', 'corpse_eater_tempt_hollow',
    'corpse_guard_warn', 'corpse_guard_drive', 'corpse_guard_give_up', 'corpse_guard_flee', 'corpse_guard_relent',
    'eat_corpse',
    'date_fond', 'family_alarm_call', 'family_alarm_calm',
    'hatless_jeer', 'hatless_sanction', 'hatless_sanction_drive',
    'hatless_scorn', 'hatless_shoo', 'hatless_whisper',
    'idle', 'kin_comfort_received', 'mold_scorn', 'mold_shun_unaware',
    'protect_taunt', 'protect_taunt_predator', 'protect_taunt_peer', 'quarrel_apology_answered', 'sever_cold_scoff', 'sibling_sever_cold',
    # Its own food heap: an owner may take from it, so these meet strangers and other yukkuri only
    'pile_shout_human', 'pile_shout_yukkuri', 'pile_press_human', 'pile_press_yukkuri', 'pile_plead_human', 'pile_plead_yukkuri',
    'pile_scold_away', 'pile_whimper', 'pile_call_others', 'pile_mourn', 'pile_thief_seen', 'pile_look_after',
    # PersonAwareness never takes a pet's own owner as the person near
    'person_stranger_near', 'person_curious_watch', 'person_known_near',
    'person_food_in_hand', 'person_keeps_following', 'person_struck_me', 'person_struck_kin', 'person_struck_known',
    # HumanStreet NPC kick and non-owner lift/hold events (OperationLife routes owner lifts to owner_picked_up / owner_put_down)
    'street_kicked', 'lifted_stranger_start', 'lifted_stranger_hold', 'lifted_known_start',
    # A non-owner lifting its young (KinWitness answers the owner's lift with kin_lift_calm / kin_lift_tense and returns)
    'kin_lift_follow', 'kin_lift_protest', 'kin_lift_plead', 'kin_lift_dare_not',
    # Food held out by a stranger (FoodAnswer: an owner is met with neither pride nor suspicion)
    'food_proud', 'food_suspicious',
    # Insolent reactions toward non-owner humans (never spoken to an owner)
    'person_insolent_near', 'person_insolent_stand', 'person_insolent_food',
    'person_insolent_leave', 'person_insolent_refuse', 'person_insolent_struck',
    # Insolent forced greeting (GreetingReflex never selects greet_angry for a non-hostile owner)
    'greet_angry',
    # Non-owner human encounters (PersonAwareness skips ownedBy; YukkuriSocial routes owner to caregiver)
    'person_stranger_near', 'person_curious_watch',
    # Non-owner child-lift reactions (KinWitness returns early on owned lifts)
    'kin_lift_follow', 'kin_lift_protest', 'kin_lift_plead',
    # Stray-only requests and refusal reactions (PersonGoal runs these only for unowned Identity.STRAY)
    'stray_ask_pester', 'stray_ask_timid', 'stray_ask_hesitate',
    'stray_refuse_curse', 'stray_refuse_slink', 'stray_refuse_droop',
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


def owner_term_hits(text, variant, events):
    """Terms in `text` that this speaker may not say to its owner."""
    text = re.sub('你这[么一次回]', '', text)
    if variant in RUDE_VARIANTS or RUDE_EVENTS.issuperset(events):
        for term in RUDE_TERMS:
            text = text.replace(term, '')
    return [term for term in FORBIDDEN_OWNER_TERMS if term in text]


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
        raw_events = entry.get('events') or entry.get('event') or []
        ev_list = [raw_events] if isinstance(raw_events, str) else raw_events
        hits = owner_term_hits(text, variant, ev_list) if ev_list else []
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


SPECIES_PROFILES = (
    ('reimu', ('',)), ('marisa', ('',)), ('alice', ('',)), ('chen', ('',)),
    ('patchouli', ('',)), ('myon', ('miyo', 'kinbao')), ('remilia', ('',)), ('flandre', ('',)),
)
AGE_TIERS = ('baby', 'juvenile', 'young', 'adult')
SHARED_FILL_BELOW = 3


def _variant_key(variant):
    return 'plain' if not variant else variant


def _lookup_species(events_idx, sp, ag, qk, ev):
    spec = events_idx.get((sp, ag, qk, ev))
    if spec:
        return spec
    if ag in ('baby', 'juvenile'):
        return events_idx.get((sp, 'young', qk, ev))
    if ag == 'young':
        return events_idx.get((sp, 'juvenile', qk, ev))
    return None


def unreachable_lines(catalog_path=CATALOG):
    """Mirror NativeDialogue.resolveChoices across every real (species, age, quirk) profile.

    Returns (species_unreachable, shared_unreachable) where each element is (id, species, age, quirk, variant, events).
    """
    catalog = json.loads(catalog_path.read_text(encoding='utf-8'))
    events_idx = {}
    all_events = set()
    for entry in catalog:
        raw_events = entry.get('events') or entry.get('event') or []
        ev_list = [raw_events] if isinstance(raw_events, str) else raw_events
        if not ev_list:
            continue
        sp = entry.get('species', '*')
        ag = entry.get('age', '*')
        qk = entry.get('quirk') or ''
        for ev in ev_list:
            events_idx.setdefault((sp, ag, qk, ev), []).append(entry)
            all_events.add(ev)

    reachable = set()
    for ev in all_events:
        shared = events_idx.get(('*', '*', '', ev), [])
        for sp, quirks in SPECIES_PROFILES:
            for qk in quirks:
                for ag in AGE_TIERS:
                    spec = _lookup_species(events_idx, sp, ag, qk, ev)
                    if not spec and qk:
                        spec = _lookup_species(events_idx, sp, ag, '', ev)
                    if not spec:
                        pool = shared
                    elif not shared:
                        pool = spec
                    else:
                        own_counts = Counter(_variant_key(ln.get('variant')) for ln in spec)
                        pool = spec + [ln for ln in shared if own_counts[_variant_key(ln.get('variant'))] < SHARED_FILL_BELOW]
                    for ln in pool:
                        reachable.add(ln.get('id', ln.get('key', '')))

    species_dead, shared_dead = [], []
    for entry in catalog:
        raw_events = entry.get('events') or entry.get('event') or []
        ev_list = [raw_events] if isinstance(raw_events, str) else raw_events
        if not ev_list:
            continue
        ident = entry.get('id', entry.get('key', ''))
        if ident in reachable:
            continue
        row = (ident, entry.get('species', '*'), entry.get('age', '*'), entry.get('quirk'), entry.get('variant'), ev_list)
        if row[1] == '*':
            shared_dead.append(row)
        else:
            species_dead.append(row)
    return species_dead, shared_dead


QUIRK_TICS = {
    'myon': ('咪呦', 'みよ', '金寶', 'ちーんぽ', 'ちんぽ'),
}


def quirk_errors(catalog_path=CATALOG, zh_path=ZH_CN):
    """Flag quirked-species lines missing quirk when their text carries a verbal tic."""
    errors = []
    catalog = json.loads(catalog_path.read_text(encoding='utf-8'))
    zh = json.loads(zh_path.read_text(encoding='utf-8'))
    for entry in catalog:
        species = entry.get('species')
        if species not in QUIRK_TICS or entry.get('quirk'):
            continue
        text = zh.get(entry.get('key', ''), '')
        hits = [tic for tic in QUIRK_TICS[species] if tic in text]
        if hits:
            errors.append(f"{species} line {entry.get('id', entry.get('key'))} has quirk=null with tic {hits}: {text}")
    return errors


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument('--check', action='store_true', help='exit non-zero when a dead event or owner-address violation exists')
    parser.add_argument('--strict-unreachable', action='store_true', help='also exit non-zero when any line is unreachable by all profiles')
    parser.add_argument('--catalog', type=Path, default=CATALOG, help='catalog.json path (for testing)')
    parser.add_argument('--zh', type=Path, default=ZH_CN, help='zh_cn.json path (for testing)')
    args = parser.parse_args()
    dead = dead_events(args.catalog)
    for event in dead:
        print(f'dead dialogue event: {event} (no cue in src/main/java outside {PRIORITY_TABLE})')
    addr_errors = owner_address_errors(args.catalog, args.zh)
    for err in addr_errors:
        print(f'owner address violation: {err}')
    q_errors = quirk_errors(args.catalog, args.zh)
    for err in q_errors:
        print(f'quirk violation: {err}')
    species_dead, shared_dead = unreachable_lines(args.catalog)
    if species_dead or shared_dead:
        print(f'unreachable lines: {len(species_dead)} species, {len(shared_dead)} superseded shared */*')
        for ident, sp, ag, qk, var, evs in species_dead[:20]:
            print(f'  unreachable species line: {ident} ({sp}/{ag}/quirk={qk}, variant={var}, events={evs})')
    if not dead and not addr_errors and not q_errors:
        print('dialogue events: all reachable; owner-address rules: clean; quirk rules: clean')
    fail = bool(dead or addr_errors or q_errors) or (args.strict_unreachable and bool(species_dead or shared_dead))
    return 1 if args.check and fail else 0


if __name__ == '__main__':
    sys.exit(main())
