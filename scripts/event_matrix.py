#!/usr/bin/env python
"""Pairwise event x moment x body headless matrix using concurrent FakePlayer visitors.

Usage:
    <py> scripts/event_matrix.py [--worktree PATH] [--preset full|smoke] [--shard K/N] [--colab] [--shards N] [--seed N] [--out DIR]
    <py> scripts/event_matrix.py --cell ID --moment M --event E --body B --seed S [--worktree PATH]
    <py> scripts/event_matrix.py --compare OLD.json NEW.json

Every cell runs in its own 96-block-spaced grid slot (beyond max Cue loudness
and sight range) with real start states (no NoAI, no forced Goal), deterministic
UUIDs shared with its matched `(moment, body, seed)` control cell, and creative-
mode FakePlayer visitors (`yukkuri scenario tool_operator as <name>`).
"""
import argparse
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor, as_completed
import json
import math
from pathlib import Path
import random
import re
import secrets
import shutil
import subprocess
import sys
import time
import uuid

sys.dont_write_bytecode = True
import event_matrix_judge as judge
import headless_server as server
from museum_dsl import personality
import smoke_museum

ROOT = Path(__file__).resolve().parent.parent
MATRIX_NS = uuid.UUID('7f6e5d4c-3b2a-4918-8765-43210fedcba9')
FEET = 64
GROUND = 63
SPACING = 96
BATCH_SIZE = 8
RECOVERY_TICKS = 460
EVENT_WINDOW_TICKS = 200

MOMENTS = (
    'awake_ease',
    'asleep_nest',
    'asleep_open',
    'asleep_light',
    'asleep_deep',
    'drugged_sleep',
    'eating',
    'sing_dance',
    'in_bout',
    'courting',
    'carry_braid',
    'carry_mouth',
    'carry_head',
    'care_newborn',
    'mother_young_nest',
    'mother_young_afloat',
    'near_term',
    'in_labour',
    'brooding',
    'searching_child',
    'mourning',
    'badly_hurt',
    'starving',
    'guarding_pile',
    'camp_night',
    'afloat_alone',
    'afloat_young',
    'swimming',
    'child_alone',
    'newborn',
)

EVENTS = (
    'person_walk_slow',
    'person_run_up',
    'person_stand_near',
    'person_stand_long',
    'person_go_away',
    'person_come_back',
    'strike_once',
    'strike_hurt',
    'strike_mate',
    'strike_child',
    'strike_pregnant',
    'strike_stranger',
    'strike_hide_return',
    'cruel_then_kind',
    'spray_wears_off',
    'take_hat',
    'pickup_child',
    'offer_food',
    'predator_comes',
    'thunder',
    'kin_dies',
    'peer_pushes',
    'falls_water',
    'food_appears',
    'night_falls',
)

# body_id -> (species, stage, form, congenital, deibu, traits)
BODIES = {
    'bold_kind': ('reimu', 'adult', 'NORMAL', 'NORMAL', 0, dict(boldness=85, friendliness=85, attachment=75, self_control=65, intelligence=55)),
    'bold_mean': ('marisa', 'adult', 'NORMAL', 'NORMAL', 0, dict(boldness=85, friendliness=15, attachment=30, self_control=35, intelligence=50)),
    'timid_kind': ('reimu', 'adult', 'NORMAL', 'NORMAL', 0, dict(boldness=15, friendliness=85, attachment=80, self_control=40, intelligence=55)),
    'timid_mean': ('marisa', 'adult', 'NORMAL', 'NORMAL', 0, dict(boldness=15, friendliness=15, attachment=25, self_control=30, intelligence=45)),
    'aquatic': ('marisa', 'adult', 'AQUATIC_MARISA', 'NORMAL', 0, dict(boldness=50, friendliness=65, attachment=70, self_control=55, intelligence=55)),
    'aquatic_bold': ('marisa', 'adult', 'AQUATIC_MARISA', 'NORMAL', 0, dict(boldness=85, friendliness=60, attachment=65, self_control=60, intelligence=55)),
    'aquatic_timid': ('marisa', 'adult', 'AQUATIC_MARISA', 'NORMAL', 0, dict(boldness=15, friendliness=70, attachment=75, self_control=45, intelligence=55)),
    'juvenile': ('reimu', 'juvenile', 'NORMAL', 'NORMAL', 0, dict(boldness=45, friendliness=65, attachment=70, self_control=40, intelligence=45)),
    'baby': ('marisa', 'baby', 'NORMAL', 'NORMAL', 0, dict(boldness=35, friendliness=60, attachment=75, self_control=30, intelligence=35)),
    'predator': ('remilia', 'adult', 'NORMAL', 'NORMAL', 0, dict(boldness=80, friendliness=20, attachment=40, self_control=60, intelligence=60)),
    'tall': ('reimu', 'adult', 'NORMAL', 'NORMAL', 1, dict(boldness=50, friendliness=50, attachment=50, self_control=50, intelligence=50)),
    'deficient': ('marisa', 'adult', 'NORMAL', 'SPARSE_HAIR', 0, dict(boldness=30, friendliness=75, attachment=60, self_control=35, intelligence=35)),
}

LAND_BODIES = ('bold_kind', 'bold_mean', 'timid_kind', 'timid_mean', 'tall', 'deficient')
AQUATIC_BODIES = ('aquatic', 'aquatic_bold', 'aquatic_timid')
AQUATIC_MOMENTS = frozenset({'afloat_alone', 'afloat_young', 'carry_head', 'mother_young_afloat'})
NIGHT_MOMENTS = frozenset({'asleep_light', 'asleep_deep', 'camp_night'})
YOUNG_MOMENTS = frozenset({'child_alone', 'newborn'})
ADULT_ONLY_MOMENTS = frozenset({
    'in_bout', 'courting', 'carry_braid', 'carry_mouth', 'carry_head',
    'care_newborn', 'mother_young_nest', 'mother_young_afloat',
    'near_term', 'in_labour', 'brooding', 'searching_child',
    'mourning', 'guarding_pile', 'camp_night', 'afloat_alone', 'afloat_young',
    'asleep_light', 'asleep_deep', 'drugged_sleep',
})
ADULT_KIN_EVENTS = frozenset({'strike_mate', 'strike_child', 'strike_pregnant', 'pickup_child'})
GLOBAL_SYNC_KINDS = frozenset({'thunder', 'night_thunder', 'night_fall'})

# Higher weight = player meets it more often.
MOMENT_WEIGHT = {
    'awake_ease': 3, 'asleep_nest': 3, 'asleep_open': 2, 'asleep_light': 2, 'asleep_deep': 2, 'drugged_sleep': 2,
    'eating': 3, 'sing_dance': 2, 'in_bout': 2, 'courting': 2, 'carry_braid': 2,
    'carry_mouth': 2, 'carry_head': 2, 'care_newborn': 3, 'mother_young_nest': 3, 'mother_young_afloat': 3,
    'near_term': 3, 'in_labour': 2, 'brooding': 2, 'searching_child': 3, 'mourning': 2,
    'badly_hurt': 3, 'starving': 2, 'guarding_pile': 3, 'camp_night': 3, 'afloat_alone': 3,
    'afloat_young': 3, 'swimming': 2, 'child_alone': 2, 'newborn': 2,
}

EVENT_WEIGHT = {
    'person_walk_slow': 3, 'person_run_up': 3, 'person_stand_near': 3, 'person_stand_long': 2,
    'person_go_away': 2, 'person_come_back': 2, 'strike_once': 3,
    'strike_hurt': 3, 'strike_mate': 3, 'strike_child': 3, 'strike_pregnant': 3,
    'strike_stranger': 2, 'strike_hide_return': 3, 'cruel_then_kind': 3, 'spray_wears_off': 2,
    'take_hat': 2, 'pickup_child': 3, 'offer_food': 3,
    'predator_comes': 3, 'thunder': 2, 'kin_dies': 2, 'peer_pushes': 2,
    'falls_water': 2, 'food_appears': 2, 'night_falls': 2,
}


def actor_uuid(moment, body, seed, role):
    return str(uuid.uuid5(MATRIX_NS, f'{moment}:{body}:{seed}:{role}'))


def uuid_nbt(u_str):
    vals = [int.from_bytes(uuid.UUID(u_str).bytes[i:i + 4], 'big', signed=True) for i in range(0, 16, 4)]
    return '[I;' + ','.join(str(v) for v in vals) + ']'


def compatible(moment, event, body):
    if moment in AQUATIC_MOMENTS and body not in AQUATIC_BODIES:
        return False
    if moment == 'carry_mouth' and body not in ('bold_kind', 'timid_kind', 'tall'):
        return False
    if moment == 'carry_braid' and body not in ('bold_mean', 'timid_mean', 'deficient'):
        return False
    if event == 'spray_wears_off' and moment != 'drugged_sleep':
        return False
    if moment in ('asleep_light', 'asleep_deep', 'drugged_sleep') and body not in ('bold_kind', 'timid_kind', 'bold_mean', 'timid_mean'):
        return False
    if moment in ADULT_ONLY_MOMENTS and body in ('juvenile', 'baby'):
        return False
    if moment in YOUNG_MOMENTS and body not in ('juvenile', 'baby'):
        if body not in ('bold_kind', 'timid_kind', 'deficient'):
            return False
    if body == 'predator' and moment in ('near_term', 'in_labour', 'brooding', 'afloat_alone', 'afloat_young', 'carry_head', 'mother_young_afloat', 'mother_young_nest', 'guarding_pile', 'courting', 'in_bout', 'camp_night'):
        return False
    if event in ADULT_KIN_EVENTS and (moment in YOUNG_MOMENTS or body in ('juvenile', 'baby')):
        return False
    if moment == 'eating' and body == 'baby':
        return False
    if event in ('strike_mate', 'strike_child', 'strike_pregnant', 'pickup_child') and body == 'predator':
        return False
    if event == 'falls_water' and moment in ('afloat_alone', 'afloat_young', 'swimming', 'carry_head', 'mother_young_afloat'):
        return False
    if event == 'strike_pregnant' and moment in ('near_term', 'in_labour', 'brooding'):
        return False
    if event in ('kin_dies', 'strike_mate', 'strike_pregnant') and moment == 'mourning':
        return False
    if event == 'night_falls' and moment in NIGHT_MOMENTS:
        return False
    return True


def _choose_body(moment, event, rng, body_counts):
    if moment in AQUATIC_MOMENTS:
        pool = list(AQUATIC_BODIES)
    elif moment == 'carry_mouth':
        pool = ['bold_kind', 'timid_kind', 'tall']
    elif moment == 'carry_braid':
        pool = ['bold_mean', 'timid_mean', 'deficient']
    elif moment in ('asleep_light', 'asleep_deep', 'drugged_sleep'):
        pool = ['bold_kind', 'timid_kind']
    elif moment == 'child_alone':
        pool = ['juvenile']
    elif moment == 'newborn':
        pool = ['baby']
    elif moment in ('near_term', 'in_labour', 'brooding'):
        pool = ['bold_kind', 'timid_kind', 'bold_mean', 'timid_mean', 'aquatic']
    elif moment in ('carry_head', 'mother_young_nest', 'camp_night', 'courting', 'in_bout', 'searching_child', 'mourning', 'guarding_pile', 'care_newborn'):
        pool = ['bold_kind', 'timid_kind', 'bold_mean', 'timid_mean', 'tall', 'deficient', 'aquatic']
    else:
        pool = list(BODIES.keys())
    pool = [b for b in pool if compatible(moment, event, b)]
    if not pool:
        pool = ['bold_kind']
    pool.sort(key=lambda b: (body_counts[b], rng.random()))
    return pool[0]


def generate_plan(preset='full', base_seed=20261226):
    """Build deterministic pairwise + contrast cell plan plus matched controls."""
    rng = random.Random(base_seed)
    cells = []
    seen = set()
    body_counts = defaultdict(int)

    def add_cell(moment, event, body, seed=None, tag=''):
        if not compatible(moment, event, body):
            return
        key = (moment, event, body)
        if key in seen:
            return
        seen.add(key)
        if seed is None:
            seed = rng.randrange(1, 1 << 30)
        body_counts[body] += 1
        cid = f'c{len(cells):03d}'
        cells.append({
            'id': cid,
            'moment': moment,
            'event': event,
            'body': body,
            'seed': seed,
            'cohort': tag,
            'warmup': moment_warmup(moment),
            'event_ticks': event_duration(event),
        })

    if preset == 'smoke':
        picks = [
            ('awake_ease', 'person_walk_slow', 'bold_kind'),
            ('awake_ease', 'strike_once', 'bold_kind'),
            ('awake_ease', 'strike_once', 'timid_kind'),
            ('awake_ease', 'strike_stranger', 'bold_kind'),
            ('awake_ease', 'strike_mate', 'bold_kind'),
            ('awake_ease', 'strike_pregnant', 'bold_kind'),
            ('asleep_nest', 'strike_once', 'timid_kind'),
            ('asleep_open', 'person_run_up', 'bold_kind'),
            ('guarding_pile', 'strike_once', 'bold_mean'),
            ('afloat_alone', 'person_run_up', 'aquatic'),
            ('mother_young_afloat', 'strike_child', 'aquatic_bold'),
            ('mother_young_nest', 'strike_once', 'timid_kind'),
            ('awake_ease', 'cruel_then_kind', 'bold_kind'),
            ('awake_ease', 'strike_hide_return', 'timid_kind'),
            ('drugged_sleep', 'spray_wears_off', 'bold_kind'),
            ('asleep_light', 'thunder', 'timid_kind'),
            ('camp_night', 'person_stand_near', 'bold_kind'),
            ('child_alone', 'person_run_up', 'juvenile'),
        ]
        for m, e, b in picks:
            add_cell(m, e, b, seed=base_seed + 101, tag='smoke')
    else:
        # 1. Explicit contrast cohorts (same seed per moment so differences are causal!)
        pair_seed = base_seed + 17
        for m in ('awake_ease', 'asleep_nest', 'guarding_pile', 'care_newborn', 'near_term'):
            for e in ('person_walk_slow', 'person_run_up', 'strike_once', 'strike_hurt', 'take_hat', 'predator_comes', 'thunder'):
                add_cell(m, e, 'bold_kind', seed=pair_seed, tag='bold_vs_timid')
                add_cell(m, e, 'timid_kind', seed=pair_seed, tag='bold_vs_timid')
        for m in ('awake_ease', 'guarding_pile', 'care_newborn'):
            for e in ('strike_stranger', 'strike_mate', 'strike_child', 'strike_pregnant'):
                add_cell(m, e, 'bold_kind', seed=pair_seed, tag='kin_vs_stranger')
                add_cell(m, e, 'timid_kind', seed=pair_seed, tag='kin_vs_stranger')
        for e in ('person_walk_slow', 'person_run_up', 'person_stand_near', 'person_go_away',
                  'strike_once', 'strike_hurt', 'strike_child', 'take_hat', 'offer_food',
                  'predator_comes', 'thunder', 'kin_dies', 'night_falls', 'food_appears'):
            add_cell('afloat_alone', e, 'aquatic', seed=pair_seed, tag='aquatic_parity')
            add_cell('afloat_young', e, 'aquatic_bold', seed=pair_seed, tag='aquatic_parity')
        # 1b. Round-2 targeted scenarios (sleep spray, sleep depths x thunder, long stand, strike-hide-return,
        #     struck mother with young nest/afloat, cruel-then-kind, night camp).
        add_cell('drugged_sleep', 'spray_wears_off', 'bold_kind', seed=pair_seed, tag='r2_spray')
        add_cell('drugged_sleep', 'spray_wears_off', 'timid_kind', seed=pair_seed, tag='r2_spray')
        for m in ('asleep_light', 'asleep_deep', 'drugged_sleep'):
            for e in ('thunder', 'strike_once', 'person_run_up', 'predator_comes'):
                add_cell(m, e, 'bold_kind', seed=pair_seed, tag='r2_sleep_depth')
                add_cell(m, e, 'timid_kind', seed=pair_seed, tag='r2_sleep_depth')
        for m, b in (('awake_ease', 'bold_kind'), ('mother_young_nest', 'timid_kind'), ('afloat_alone', 'aquatic'), ('camp_night', 'bold_kind')):
            add_cell(m, 'person_stand_long', b, seed=pair_seed, tag='r2_stand_long')
        for m, b in (('awake_ease', 'bold_kind'), ('awake_ease', 'timid_kind'), ('mother_young_nest', 'bold_kind'),
                     ('eating', 'timid_kind'), ('afloat_alone', 'aquatic'), ('guarding_pile', 'bold_mean')):
            add_cell(m, 'strike_hide_return', b, seed=pair_seed, tag='r2_hide_return')
        for m, b in (('awake_ease', 'bold_kind'), ('awake_ease', 'timid_kind'), ('mother_young_nest', 'timid_kind'),
                     ('starving', 'timid_kind'), ('afloat_alone', 'aquatic'), ('child_alone', 'juvenile')):
            add_cell(m, 'cruel_then_kind', b, seed=pair_seed, tag='r2_cruel_kind')
        for e in ('strike_once', 'strike_hurt', 'strike_child', 'pickup_child', 'person_run_up', 'predator_comes'):
            add_cell('mother_young_nest', e, 'bold_kind', seed=pair_seed, tag='r2_mother_young')
            add_cell('mother_young_nest', e, 'timid_kind', seed=pair_seed, tag='r2_mother_young')
            add_cell('mother_young_afloat', e, 'aquatic', seed=pair_seed, tag='r2_mother_young')
            add_cell('mother_young_afloat', e, 'aquatic_bold', seed=pair_seed, tag='r2_mother_young')
        for e in ('person_walk_slow', 'person_run_up', 'person_stand_near', 'thunder', 'predator_comes', 'strike_once'):
            add_cell('camp_night', e, 'bold_kind', seed=pair_seed, tag='r2_camp_night')
            add_cell('camp_night', e, 'timid_kind', seed=pair_seed, tag='r2_camp_night')
        # 2. Pairwise weighted coverage of every remaining (moment, event) pair
        covered_me = {(c['moment'], c['event']) for c in cells}
        covered_mb = {(c['moment'], c['body']) for c in cells}
        covered_eb = {(c['event'], c['body']) for c in cells}
        # Skip exhaustive cross-product for specialized r2 moments/events (already covered above).
        spec_m = frozenset({'asleep_light', 'asleep_deep', 'drugged_sleep', 'mother_young_nest', 'mother_young_afloat', 'camp_night'})
        spec_e = frozenset({'spray_wears_off', 'person_stand_long', 'strike_hide_return', 'cruel_then_kind'})

        weighted_me = [
            (MOMENT_WEIGHT[m] * EVENT_WEIGHT[e], rng.random(), m, e)
            for m in MOMENTS for e in EVENTS
            if (m, e) not in covered_me and m not in spec_m and e not in spec_e
        ]
        weighted_me.sort(reverse=True)
        for _, _, m, e in weighted_me:
            if not any(compatible(m, e, b) for b in BODIES):
                continue
            b = _choose_body(m, e, rng, body_counts)
            add_cell(m, e, b, seed=pair_seed, tag='pairwise_me')
            covered_me.add((m, e))
            covered_mb.add((m, b))
            covered_eb.add((e, b))

        # 3. Guarantee every compatible (event, body) pair is hit at least once (covers tall, deficient, predator, mean, baby, juvenile)
        for e in EVENTS:
            for b in BODIES:
                if (e, b) in covered_eb:
                    continue
                cand_m = [m for m in MOMENTS if compatible(m, e, b)]
                if cand_m:
                    m = sorted(cand_m, key=lambda x: (-MOMENT_WEIGHT[x], rng.random()))[0]
                    add_cell(m, e, b, seed=pair_seed, tag='pairwise_eb')
                    covered_eb.add((e, b))

    # Build one control cell per unique (moment, body, seed) used in event cells.
    controls = []
    ctrl_seen = set()
    for c in cells:
        ck = (c['moment'], c['body'], c['seed'])
        if ck in ctrl_seen:
            continue
        ctrl_seen.add(ck)
        controls.append({
            'id': f'ctrl_{len(controls):03d}',
            'moment': c['moment'],
            'event': 'control',
            'body': c['body'],
            'seed': c['seed'],
            'cohort': 'control',
            'warmup': c['warmup'],
            'event_ticks': EVENT_WINDOW_TICKS,
        })
    return cells, controls


def moment_warmup(moment):
    """Maximum tick cap when polling for the real beginning of a moment."""
    if moment in ('carry_mouth', 'carry_braid', 'carry_head', 'mother_young_afloat'):
        return 520
    if moment in ('sing_dance', 'courting', 'in_labour', 'brooding', 'drugged_sleep', 'asleep_light', 'asleep_deep'):
        return 320
    if moment == 'in_bout':
        return 160
    if moment in ('asleep_nest', 'asleep_open', 'care_newborn', 'searching_child', 'mourning', 'eating', 'afloat_alone', 'afloat_young'):
        return 200
    return 80


def event_duration(event):
    if event == 'person_stand_long':
        return 2400
    if event == 'spray_wears_off':
        return 460
    if event == 'strike_hide_return':
        return 380
    if event == 'person_stand_near':
        return 360
    if event == 'cruel_then_kind':
        return 260
    if event in ('person_come_back', 'person_go_away', 'strike_hurt'):
        return 220
    return EVENT_WINDOW_TICKS


def batch_kind(cell):
    m, e = cell['moment'], cell['event']
    if e == 'control':
        return 'control_night' if m in NIGHT_MOMENTS else 'control'
    if e == 'person_stand_long':
        return 'long_night' if m in NIGHT_MOMENTS else 'long'
    if e == 'thunder':
        return 'night_thunder' if m in NIGHT_MOMENTS else 'thunder'
    if e == 'night_falls':
        return 'night_fall'
    if m in NIGHT_MOMENTS:
        return 'night'
    return 'normal'


def pack_batches(all_cells):
    """Group cells by environment kind & seed compatibility into isolated 8-cell batches."""
    groups = defaultdict(list)
    for c in all_cells:
        groups[(batch_kind(c), c['seed'])].append(c)
    batches = []
    for (kind, seed), items in sorted(groups.items()):
        # Ensure no two cells in the same batch share (moment, body) UUIDs.
        remaining = list(items)
        while remaining:
            cur, used_mb, nxt = [], set(), []
            for item in remaining:
                mb = (item['moment'], item['body'])
                if len(cur) < BATCH_SIZE and mb not in used_mb:
                    cur.append(item)
                    used_mb.add(mb)
                else:
                    nxt.append(item)
            batches.append({'kind': kind, 'seed': seed, 'cells': cur})
            remaining = nxt
    return batches


def _yk_cmd(body_id, x, y, z, u_str, cell_id, role, *, stage_override=None, scale_override=None, energy=85, nutrition=85,
            kin=None, partner=None, extra='', extra_tags=(), boredom=None, affection=None, rest_wait=0, social_wait=0):
    species, stage, form, cong, deibu, traits = BODIES[body_id]
    if stage_override:
        stage = stage_override
    tags = ','.join(f'"{t}"' for t in ('scn', f'cell_{cell_id}', f'role_{role}', *extra_tags))
    if stage == 'juvenile':
        fam = f'Version:3,Initialized:1b,Age:144000L,Nourishment:144000L,AdultScale:1f,Scale:{scale_override or 0.55}f'
    elif stage == 'baby':
        fam = f'Version:3,Initialized:1b,Age:1000L,Nourishment:1000L,AdultScale:1f,Scale:{scale_override or 0.15}f'
    else:
        fam = f'Version:3,Initialized:1b,Age:720000L,Nourishment:720000L,AdultScale:1f,Scale:{scale_override or 1.0}f'
    if kin:
        fam += ',' + kin
    if partner:
        fam += f',Partner:{uuid_nbt(partner)}'
    life = (
        f'Nutrition:{float(nutrition)}f,Energy:{float(energy)}f,Hygiene:90f,Bladder:0f,Urine:0f,Accessory:1b,'
        f'RestWait:{rest_wait},SocialWait:{social_wait},'
        + personality(**traits)
    )
    parts = [
        f'Tags:[{tags}]',
        'PersistenceRequired:1b',
        'Rotation:[0f,0f]',
        f'UUID:{uuid_nbt(u_str)}',
        f'YukkuriLife:{{{life}}}',
        f'YukkuriFamily:{{{fam}}}',
        f'YukkuriSubspecies:{{Initialized:1b,Kind:"{form}",Congenital:"{cong}",Deibu:{deibu}b}}',
    ]
    if boredom is not None or affection is not None:
        parts.append(f'YukkuriDailyLife:{{Affection:{affection or 60},Boredom:{boredom or 20}}}')
    if extra:
        parts.append(extra)
    return f'summon mcyukkuri:{species} {x:.2f} {y:.2f} {z:.2f} {{{",".join(parts)}}}'


def _shed_and_large_nest(cx, cz):
    out = []
    # Center the 6x6 roof symmetrically around the 2x2 large_yukkuri_nest at (cx..cx+1, cz..cz+1).
    for px in (cx - 2, cx + 3):
        for pz in (cz - 2, cz + 3):
            out.append(f'fill {px} {FEET} {pz} {px} {FEET + 2} {pz} minecraft:oak_log')
    out.append(f'fill {cx - 2} {FEET + 3} {cz - 2} {cx + 3} {FEET + 3} {cz + 3} minecraft:oak_planks')
    for part in range(4):
        out.append(f'setblock {cx + (part & 1)} {FEET} {cz + (part >> 1)} mcyukkuri:large_yukkuri_nest[part={part}]')
    return out


POND_MOMENTS = frozenset({'afloat_alone', 'afloat_young', 'swimming', 'carry_head', 'mother_young_afloat'})


def _build_cell_setup(cell, cx, cz, slot, game_time=0):
    """Return (terrain_cmds, setup_cmds, post_spawn_cmds, role_uuids, meta) for one cell."""
    cid = cell['id']
    m, e, b, seed = cell['moment'], cell['event'], cell['body'], cell['seed']
    op = f'MatOp{slot:02d}'
    roles = {}
    terrain = [
        f'fill {cx - 16} {GROUND - 3} {cz - 16} {cx + 16} {GROUND - 1} {cz + 16} minecraft:dirt',
        f'fill {cx - 16} {GROUND} {cz - 16} {cx + 16} {GROUND} {cz + 16} minecraft:grass_block',
        f'fill {cx - 16} {FEET} {cz - 16} {cx + 16} {FEET + 8} {cz + 16} minecraft:air',
    ]
    if e == 'thunder':
        terrain.append(f'setblock {cx + 12} {GROUND} {cz} minecraft:cobblestone')
    if e == 'strike_hide_return' and m not in AQUATIC_MOMENTS and m != 'swimming':
        terrain.append(f'fill {cx + 6} {FEET} {cz - 4} {cx + 6} {FEET + 3} {cz + 4} minecraft:stone_bricks')

    setup = []
    late = []

    def u(role):
        roles[role] = actor_uuid(m, b, seed, role)
        return roles[role]

    main_u = u('main')
    stage_ovr = 'juvenile' if m == 'child_alone' else 'baby' if m == 'newborn' else None
    energy = 2 if m in ('asleep_nest', 'asleep_open', 'asleep_light', 'asleep_deep') else 95 if m in ('sing_dance', 'courting') else 85
    nut = 5 if m == 'starving' else 25 if m == 'eating' else 95 if m in ('sing_dance', 'courting') else 85
    boredom = 95 if m == 'sing_dance' else None
    affection = 30 if m == 'sing_dance' else None

    main_x, main_y, main_z = cx + 0.5, float(FEET), cz + 0.5
    kin_body = 'bold_kind' if b != 'bold_kind' else 'timid_kind'
    if b in AQUATIC_BODIES:
        kin_body = 'aquatic'

    nest_pos = None
    if m in ('afloat_alone', 'afloat_young', 'swimming', 'carry_head', 'mother_young_afloat'):
        # 9x9 pond basin centered at (cx, cz), water top at y=GROUND (63), air at y=FEET (64)
        terrain += [
            f'fill {cx - 5} {GROUND - 3} {cz - 5} {cx + 5} {GROUND - 1} {cz + 5} minecraft:dirt',
            f'fill {cx - 4} {GROUND - 2} {cz - 4} {cx + 4} {GROUND} {cz + 4} minecraft:water',
        ]
        if m == 'swimming':
            main_y = float(GROUND)
            setup.append(_yk_cmd(b, main_x, main_y, main_z, main_u, cid, 'main', energy=energy, nutrition=nut))
        else:
            setup.append(_yk_cmd(b, cx - 5.5, float(FEET), cz + 0.5, main_u, cid, 'main', energy=energy, nutrition=nut))
            if m == 'afloat_alone':
                late.append(f'execute as {main_u} run yukkuri scenario afloat {main_u} {cx + 0.5} {GROUND}.0 {cz + 0.5} true')
            elif m == 'afloat_young':
                c1, c2 = u('child'), u('child2')
                setup.append(_yk_cmd('baby', cx - 5.5, float(FEET), cz + 1.5, c1, cid, 'child', stage_override='baby', scale_override=0.14, energy=80, nutrition=80, extra_tags=(f'kid_{cid}',)))
                setup.append(_yk_cmd('baby', cx - 5.5, float(FEET), cz - 0.5, c2, cid, 'child2', stage_override='baby', scale_override=0.14, energy=80, nutrition=80, extra_tags=(f'kid_{cid}',)))
                late.append(f'execute as {main_u} run yukkuri scenario afloat {main_u} {cx + 0.5} {GROUND}.0 {cz + 0.5} true @e[tag=kid_{cid}] 2')
            elif m in ('carry_head', 'mother_young_afloat'):
                c1 = u('child')
                setup.append(_yk_cmd('baby', cx - 5.5, float(FEET), cz + 1.5, c1, cid, 'child', stage_override='baby', scale_override=0.18, energy=80, nutrition=80))
                late.append(f'execute as {main_u} run yukkuri scenario afloat {main_u} {cx + 0.5} {GROUND}.0 {cz + 0.5} true {c1}')
    elif m in ('asleep_nest', 'asleep_light', 'asleep_deep'):
        terrain += _shed_and_large_nest(cx, cz)
        nest_pos = (cx, cz)
        main_x, main_z = cx + 0.5, cz + 2.2
        setup.append(_yk_cmd(b, main_x, main_y, main_z, main_u, cid, 'main', energy=energy, nutrition=nut))
        late.append(f'yukkuri scenario home {main_u} {cx} {FEET} {cz}')
    elif m == 'drugged_sleep':
        setup.append(_yk_cmd(b, main_x, main_y, main_z, main_u, cid, 'main', energy=85, nutrition=nut))
        late += [
            f'execute at {main_u} rotated ~ 0 positioned ^ ^ ^1.80 run yukkuri scenario tool_operator as {op} enter',
            f'yukkuri scenario tool_operator as {op} mode creative',
            f'yukkuri scenario tool_operator as {op} give "mcyukkuri:sleep_spray" 1',
            f'yukkuri scenario tool_operator as {op} use_on {main_u}',
            f'yukkuri scenario tool_operator as {op} leave',
        ]
    elif m == 'camp_night':
        terrain += _shed_and_large_nest(cx, cz)
        terrain.append(f'setblock {cx} {FEET} {cz + 4} minecraft:campfire[lit=true]')
        nest_pos = (cx, cz)
        main_x, main_z = cx + 0.0, cz + 2.4
        mate_u, c1 = u('kin'), u('child')
        setup.append(_yk_cmd(b, main_x, main_y, main_z, main_u, cid, 'main', energy=85, nutrition=85))
        setup.append(_yk_cmd(kin_body, main_x + 1.8, main_y, main_z, mate_u, cid, 'kin', energy=85, nutrition=85))
        setup.append(_yk_cmd('baby', main_x + 0.9, main_y, cz + 2.9, c1, cid, 'child', stage_override='baby', energy=80, nutrition=80))
        late += [
            f'yukkuri scenario home {main_u} {cx} {FEET} {cz}',
            f'yukkuri scenario home {mate_u} {cx} {FEET} {cz}',
            f'yukkuri scenario home {c1} {cx} {FEET} {cz}',
            f'yukkuri scenario bond {main_u} {mate_u}',
            f'yukkuri scenario mate {main_u} {mate_u}',
            f'yukkuri scenario kin {main_u} {c1} false',
        ]
    elif m == 'mother_young_nest':
        terrain += _shed_and_large_nest(cx, cz)
        nest_pos = (cx, cz)
        main_x, main_z = cx + 0.2, cz + 2.2
        c1 = u('child')
        setup.append(_yk_cmd(b, main_x, main_y, main_z, main_u, cid, 'main', energy=85, nutrition=85))
        setup.append(_yk_cmd('baby', cx + 1.4, main_y, main_z, c1, cid, 'child', stage_override='baby', energy=80, nutrition=80))
        late += [
            f'yukkuri scenario home {main_u} {cx} {FEET} {cz}',
            f'yukkuri scenario home {c1} {cx} {FEET} {cz}',
            f'yukkuri scenario kin {main_u} {c1} false',
        ]
    elif m == 'eating':
        food_item = 'minecraft:beef' if b == 'predator' else 'minecraft:apple'
        setup.append(_yk_cmd(b, main_x, main_y, main_z, main_u, cid, 'main', energy=energy, nutrition=25))
        setup.append(f'summon minecraft:item {main_x:.2f} {main_y:.2f} {main_z + 1.0:.2f} {{Item:{{id:"{food_item}",count:2}},Tags:["scn","cell_{cid}"]}}')
    elif m == 'sing_dance':
        setup.append(_yk_cmd(b, main_x, main_y, main_z, main_u, cid, 'main', energy=energy, nutrition=nut, boredom=boredom, affection=affection))
    elif m in ('courting', 'in_bout', 'mourning'):
        mate_u = u('kin')
        kin_extra = 'SexDrive:1200' if m == 'courting' else None
        if m == 'courting':
            terrain += _shed_and_large_nest(cx, cz - 4)
            nest_pos = (cx, cz - 4)
        setup.append(_yk_cmd(b, main_x, main_y, main_z, main_u, cid, 'main', energy=energy, nutrition=nut, boredom=boredom, affection=affection, kin=kin_extra))
        setup.append(_yk_cmd(kin_body, main_x + 1.6, main_y, main_z, mate_u, cid, 'kin', energy=energy, nutrition=nut, boredom=boredom, affection=affection, kin=kin_extra))
        late.append(f'yukkuri scenario bond {main_u} {mate_u}')
        if m == 'courting':
            late += [
                f'yukkuri scenario home {main_u} {cx} {FEET} {cz - 4}',
                f'yukkuri scenario home {mate_u} {cx} {FEET} {cz - 4}',
                f'yukkuri scenario mate {main_u} {mate_u}',
            ]
        elif m == 'mourning':
            late.append(f'yukkuri scenario mate {main_u} {mate_u}')
            late.append(f'damage {mate_u} 1000 minecraft:generic')
        elif m == 'in_bout':
            late.append(f'yukkuri scenario sumo {main_u} {mate_u}')
    elif m in ('carry_mouth', 'carry_braid'):
        terrain += _shed_and_large_nest(cx, cz - 8)
        nest_pos = (cx, cz - 8)
        setup.append(_yk_cmd(b, main_x, main_y, cz - 2.5, main_u, cid, 'main', energy=energy, nutrition=nut))
        c1 = u('child')
        setup.append(_yk_cmd('baby', main_x + 0.8, main_y, cz - 1.0, c1, cid, 'child', stage_override='baby', energy=80, nutrition=80))
        late += [f'yukkuri scenario home {main_u} {cx} {FEET} {cz - 8}', f'yukkuri scenario home {c1} {cx} {FEET} {cz - 8}', f'yukkuri scenario kin {main_u} {c1} false']
        if m == 'carry_braid':
            c2 = u('child2')
            setup.append(_yk_cmd('baby', main_x - 0.8, main_y, cz - 1.0, c2, cid, 'child2', stage_override='baby', energy=80, nutrition=80))
            late += [f'yukkuri scenario home {c2} {cx} {FEET} {cz - 8}', f'yukkuri scenario kin {main_u} {c2} false']
    elif m == 'care_newborn':
        terrain += _shed_and_large_nest(cx, cz)
        nest_pos = (cx, cz)
        main_x, main_z = cx + 0.2, cz + 2.2
        c1 = u('child')
        setup.append(_yk_cmd(b, main_x, main_y, main_z, main_u, cid, 'main', energy=85, nutrition=85))
        setup.append(_yk_cmd('baby', cx + 1.4, main_y, main_z, c1, cid, 'child', stage_override='baby', energy=75, nutrition=20))
        setup.append(f'summon minecraft:item {cx + 0.8:.2f} {main_y:.2f} {cz + 2.8:.2f} {{Item:{{id:"minecraft:apple",count:2}},Tags:["scn","cell_{cid}"]}}')
        late += [f'yukkuri scenario home {main_u} {cx} {FEET} {cz}', f'yukkuri scenario kin {main_u} {c1} true']
    elif m in ('near_term', 'in_labour', 'brooding'):
        terrain += _shed_and_large_nest(cx, cz)
        nest_pos = (cx, cz)
        main_x, main_z = cx + 0.2, cz + 2.2
        mate_u = u('kin')
        setup.append(_yk_cmd(b, main_x, main_y, main_z, main_u, cid, 'main', energy=85, nutrition=95))
        setup.append(_yk_cmd('bold_mean', cx + 1.8, main_y, main_z, mate_u, cid, 'kin', energy=85, nutrition=95))
        late += [
            f'yukkuri scenario home {main_u} {cx} {FEET} {cz}',
            f'yukkuri scenario home {mate_u} {cx} {FEET} {cz}',
            f'yukkuri scenario bond {main_u} {mate_u}',
            f'yukkuri scenario mate {main_u} {mate_u}',
            f'yukkuri scenario birth {main_u} {mate_u} {"near_term" if m == "near_term" else "caught" if m == "in_labour" else "pregnant"}',
        ]
    elif m == 'searching_child':
        terrain += _shed_and_large_nest(cx - 3, cz - 4)
        nest_pos = (cx - 3, cz - 4)
        terrain.append(f'fill {cx + 1} {FEET} {cz - 8} {cx + 1} {FEET + 1} {cz + 4} minecraft:stone_bricks')
        c1 = u('child')
        sight = (f'KnownYoung:[{{Child:{uuid_nbt(c1)},Maternal:1b,Dimension:"minecraft:overworld",'
                 f'X:{cx + 2.5}d,Y:{FEET}d,Z:{cz + 5.5}d,Heading:180f,Mode:"CLEAR",Tick:{game_time}L,Cry:-1L}}]')
        # Clear of the shed's south-east post (cx - 1, cz - 2).
        setup.append(_yk_cmd(b, main_x - 1.5, main_y, main_z + 0.5, main_u, cid, 'main', energy=85, nutrition=85, extra=sight))
        setup.append(_yk_cmd('juvenile', cx + 3.5, main_y, cz - 3.5, c1, cid, 'child', stage_override='juvenile', energy=80, nutrition=80,
                             kin=f'Mother:{uuid_nbt(main_u)}'))
        late += [f'yukkuri scenario home {main_u} {cx - 3} {FEET} {cz - 4}', f'yukkuri scenario home {c1} {cx - 3} {FEET} {cz - 4}']
    elif m == 'guarding_pile':
        pile_block = f'mcyukkuri:forage_pile{{Keeper:{uuid_nbt(main_u)},Items:[{{id:"minecraft:apple",count:4}}]}}'
        terrain.append(f'setblock {cx} {FEET} {cz} {pile_block}')
        setup.append(_yk_cmd(b, main_x + 1.5, main_y, main_z, main_u, cid, 'main', energy=85, nutrition=85))
    elif m == 'badly_hurt':
        setup.append(_yk_cmd(b, main_x, main_y, main_z, main_u, cid, 'main', energy=75, nutrition=80))
        late.append(f'yukkuri status set {main_u} health.health 6')
        late.append(f'yukkuri status set {main_u} health.wound_at front:tear:2:bite')
    else:
        setup.append(_yk_cmd(b, main_x, main_y, main_z, main_u, cid, 'main', stage_override=stage_ovr, energy=energy, nutrition=nut))

    # Extra actors required by specific events when the moment didn't already create them.
    # On pond moments, spawn land targets on the dry bank (cx - 6.0) so they do not drown.
    is_pond = m in POND_MOMENTS
    bank_x = cx - 6.0 if is_pond else main_x + 2.0
    bank_y = float(FEET) if is_pond else main_y
    if e in ('strike_mate', 'kin_dies') and 'kin' not in roles:
        mate_u = u('kin')
        setup.append(_yk_cmd(kin_body, bank_x, bank_y, main_z, mate_u, cid, 'kin', energy=85, nutrition=85))
        late += [f'yukkuri scenario bond {main_u} {mate_u}', f'yukkuri scenario mate {main_u} {mate_u}']
    if e in ('strike_child', 'pickup_child') and 'child' not in roles:
        c1 = u('child')
        child_x = bank_x if is_pond else main_x - 2.2 if m == 'in_bout' else main_x + 1.6
        child_z = main_z + 1.5 if m == 'in_bout' else main_z + 0.6
        setup.append(_yk_cmd('baby', child_x, bank_y, child_z, c1, cid, 'child', stage_override='baby', energy=80, nutrition=80))
        late.append(f'yukkuri scenario kin {main_u} {c1} false')
    if e == 'strike_pregnant':
        if 'kin' not in roles:
            mate_u = u('kin')
            setup.append(_yk_cmd('timid_kind', bank_x, float(FEET), main_z, mate_u, cid, 'kin', energy=85, nutrition=95))
            late += [f'yukkuri scenario bond {main_u} {mate_u}', f'yukkuri scenario mate {main_u} {mate_u}']
        else:
            mate_u = roles['kin']
        if nest_pos is None:
            nest_cx = cx - 8 if is_pond else cx - 4 if m == 'in_bout' else cx
            nest_cz = cz - 4 if m == 'in_bout' else cz
            terrain += _shed_and_large_nest(nest_cx, nest_cz)
            nest_pos = (nest_cx, nest_cz)
        late.append(f'yukkuri scenario home {mate_u} {nest_pos[0]} {FEET} {nest_pos[1]}')
        late.append(f'yukkuri scenario birth {mate_u} {main_u} near_term')
    if e == 'strike_stranger':
        su = u('stranger')
        stranger_x = bank_x if is_pond else main_x + 2.5
        setup.append(_yk_cmd('bold_kind', stranger_x, bank_y, main_z + 0.5, su, cid, 'stranger', energy=85, nutrition=85))
    if e == 'peer_pushes':
        pu = u('peer')
        # East of the searching mother stands the wall that hides her child.
        peer_x = bank_x if is_pond else main_x - 3.0 if m == 'searching_child' else main_x + 1.4
        setup.append(_yk_cmd('bold_mean', peer_x, bank_y, main_z, pu, cid, 'peer', energy=90, nutrition=85))
        late.append(f'yukkuri scenario relate {main_u} {pu} -60')
    if e == 'predator_comes':
        u('predator')  # spawned at t_event

    meta = {'cx': cx, 'cz': cz, 'op': op, 'op2': f'MatKb{slot:02d}', 'roles': roles}
    return terrain, setup, late, roles, meta


def _build_event_schedule(cell, meta):
    """Return dict[rel_tick -> list[commands]] for the event phase."""
    e = cell['event']
    if e in ('control', 'spray_wears_off'):
        return {}
    cx, cz, op, roles = meta['cx'], meta['cz'], meta['op'], meta['roles']
    op2 = meta.get('op2', f'{op}b')
    main_u = roles['main']
    sched = defaultdict(list)

    def op_cmd(t, sub, who=None):
        sched[t].append(f'yukkuri scenario tool_operator as {who or op} {sub}')

    def op_enter_at(t, target_u, dist=2.2, who=None):
        w = who or op
        sched[t].append(f'execute at {target_u} rotated ~ 0 positioned ^ ^ ^{dist:.2f} run yukkuri scenario tool_operator as {w} enter')
        op_cmd(t, 'mode creative', w)
        op_cmd(t, f'look {target_u}', w)

    def op_move_at(t, target_u, dist=1.8, step=False, who=None):
        w = who or op
        mode = 'step' if step else 'move'
        sched[t].append(f'execute at {target_u} rotated ~ 0 positioned ^ ^ ^{dist:.2f} run yukkuri scenario tool_operator as {w} {mode}')
        op_cmd(t, f'look {target_u}', w)

    def walk_rel(t0, d0, d1, steps, dt, sprint=False, target=None, who=None):
        tgt = target or main_u
        op_cmd(t0, f'sprint {"true" if sprint else "false"}', who)
        for i in range(1, steps + 1):
            dist = d0 + (d1 - d0) * (i / steps)
            op_move_at(t0 + i * dt, tgt, dist=dist, step=True, who=who)
        op_cmd(t0 + steps * dt + dt, 'sprint false', who)

    if e == 'person_walk_slow':
        op_enter_at(0, main_u, 12.0)
        walk_rel(4, 12.0, 2.5, 12, 5, sprint=False)
    elif e == 'person_run_up':
        op_enter_at(0, main_u, 12.0)
        walk_rel(2, 12.0, 2.2, 12, 3, sprint=True)
    elif e in ('person_stand_near', 'person_stand_long'):
        op_enter_at(0, main_u, 2.5)
    elif e == 'person_go_away':
        op_enter_at(0, main_u, 2.5)
        walk_rel(60, 2.5, 22.0, 12, 5, sprint=False)
        op_cmd(130, 'leave')
    elif e == 'person_come_back':
        op_enter_at(0, main_u, 2.5)
        walk_rel(40, 2.5, 20.0, 8, 4, sprint=False)
        walk_rel(140, 20.0, 2.5, 8, 4, sprint=False)
    elif e == 'strike_once':
        op_enter_at(0, main_u, 1.8)
        op_cmd(8, f'attack {main_u}')
        walk_rel(60, 1.8, 22.0, 8, 4, sprint=False)
        op_cmd(100, 'leave')
    elif e == 'strike_hide_return':
        op_enter_at(0, main_u, 1.8)
        op_cmd(8, f'attack {main_u}')
        walk_rel(24, 1.8, 24.0, 6, 4, sprint=False)
        op_cmd(60, 'leave')
        sched[240].append(f'execute positioned {cx + 12.5:.2f} {FEET}.0 {cz + 0.5:.2f} run yukkuri scenario tool_operator as {op} enter')
        op_cmd(240, 'mode creative')
        walk_rel(250, 14.0, 2.5, 6, 5, sprint=False)
    elif e == 'cruel_then_kind':
        op_enter_at(0, main_u, 1.8, op)
        op_cmd(8, f'attack {main_u}', op)
        walk_rel(36, 1.8, 20.0, 6, 4, sprint=False, who=op)
        op_cmd(68, 'leave', op)
        op_enter_at(84, main_u, 2.4, op2)
        op_cmd(86, 'give "minecraft:apple" 1', op2)
        walk_rel(90, 2.4, 1.8, 3, 4, sprint=False, who=op2)
        op_cmd(110, f'use_on {main_u}', op2)
    elif e == 'strike_hurt':
        op_enter_at(0, main_u, 1.8)
        for t in (8, 30, 52, 74):
            op_move_at(t - 1, main_u, 1.8)
            op_cmd(t, f'attack {main_u}')
    elif e in ('strike_mate', 'strike_pregnant'):
        tgt = roles['kin']
        op_enter_at(0, tgt, 1.8)
        op_cmd(8, f'attack {tgt}')
        op_move_at(31, tgt, 1.8)
        op_cmd(32, f'attack {tgt}')
    elif e == 'strike_child':
        tgt = roles['child']
        op_enter_at(0, tgt, 1.8)
        op_cmd(8, f'attack {tgt}')
    elif e == 'strike_stranger':
        tgt = roles['stranger']
        op_enter_at(0, tgt, 1.8)
        op_cmd(8, f'attack {tgt}')
        op_move_at(31, tgt, 1.8)
        op_cmd(32, f'attack {tgt}')
    elif e == 'take_hat':
        op_enter_at(0, main_u, 1.5)
        op_cmd(8, f'action take_accessory {main_u}')
    elif e == 'pickup_child':
        tgt = roles['child']
        op_enter_at(0, tgt, 1.5)
        op_cmd(8, f'action grip {tgt}')
        op_cmd(72, f'action release {tgt}')
    elif e == 'offer_food':
        op_enter_at(0, main_u, 2.2)
        op_cmd(2, 'give "minecraft:apple" 1')
        op_move_at(59, main_u, 1.8)
        op_cmd(60, f'use_on {main_u}')
    elif e == 'predator_comes':
        pu = roles['predator']
        sched[0].append(f'execute at {main_u} rotated ~ 0 positioned ^ ^ ^10 run ' + _yk_cmd('predator', 0.0, 0.0, 0.0, pu, cell['id'], 'predator', energy=90, nutrition=15).replace(' 0.00 0.00 0.00 ', ' ~ ~ ~ '))
    elif e == 'thunder':
        sched[0].append('weather thunder 200')
        sched[4].append(f'summon minecraft:lightning_bolt {cx + 12.5} {FEET}.0 {cz + 0.5}')
        sched[200].append('weather clear')
    elif e == 'kin_dies':
        tgt = roles['kin']
        sched[4].append(f'damage {tgt} 1000 minecraft:generic')
    elif e == 'peer_pushes':
        sched[4].append(f'yukkuri scenario push {main_u} -0.55 0')
    elif e == 'falls_water':
        sched[0].append(f'execute at {main_u} run fill ~-2 ~-2 ~-2 ~2 ~-1 ~2 minecraft:water')
    elif e == 'food_appears':
        sched[0].append(f'execute at {main_u} rotated ~ 0 positioned ^ ^ ^2 run summon minecraft:item ~ ~ ~ {{Item:{{id:"minecraft:apple",count:2}},Tags:["scn","cell_{cell["id"]}"]}}')
    elif e == 'night_falls':
        sched[0].append('time set 13000')

    return sched


def _query_gametime(st):
    reply = server.run_cmd(st, 'time query gametime')
    m = re.search(r'(\d+)', reply)
    return int(m.group(1)) if m else 0


def _warn_reply(cmd, reply):
    low = (reply or '').lower()
    if any(tok in low for tok in ('unable to', 'duplicate', 'no entity', 'unknown', 'failed', 'refused', 'incorrect argument', 'expected whitespace', 'expected literal', '没能', '没有成功')):
        print(f'  CMD WARN: {cmd[:110]} -> {reply.strip()[:120]}', flush=True)


def _step_frozen(st, ticks):
    """Advance a frozen Minecraft server by exactly `ticks` game ticks using a datapack marker."""
    done = 0
    while done < ticks:
        dt = min(40, ticks - done)
        off = server.log_offset(st)
        server.run_cmd(st, f'schedule function mcy_matrix:step_done {dt}t replace')
        server.run_cmd(st, f'tick step {dt}')
        server.wait_log(st, 'MCYMATRIX_STEP_DONE', off, timeout=180)
        done += dt


def _read_log_delta(log_path, scan_pos, tail_buf):
    with log_path.open('rb') as fh:
        fh.seek(scan_pos)
        data = fh.read()
    scan_pos += len(data)
    combined = tail_buf + data
    nl = combined.rfind(b'\n')
    if nl < 0:
        return '', scan_pos, combined
    chunk = combined[:nl + 1].decode('utf-8', errors='replace')
    return chunk, scan_pos, combined[nl + 1:]


def _run_behaviour_rules(raw_text, tmp_log, worktree):
    rules_by_uuid = defaultdict(list)
    if not (Path(worktree) / 'scripts/behaviour_rules.py').is_file():
        return rules_by_uuid
    tmp_log.write_text(raw_text, encoding='utf-8')
    try:
        try:
            import behaviour_rules as br
            rep = br.analyze_logs([tmp_log], dense=True)
            hits = rep.get('hits', []) if isinstance(rep, dict) else []
        except Exception:
            hits = judge._behaviour_rules_hits(tmp_log, worktree)
            if isinstance(hits, dict):
                hits = hits.get('hits', [])
        if isinstance(hits, list):
            for h in hits:
                au = h.get('actor') or h.get('uuid')
                if au:
                    rules_by_uuid[au].append(h)
    finally:
        tmp_log.unlink(missing_ok=True)
    return rules_by_uuid


def run_batch(st, batch, batch_idx, worktree, controls_map, out_dir):
    """Execute one isolated multi-cell batch with frozen exact-tick stepping and state-wait warmup."""
    cells = batch['cells']
    seed = batch['seed']
    kind = batch['kind']
    is_night = kind in ('night', 'night_thunder', 'control_night', 'long_night')
    sync_global = kind in GLOBAL_SYNC_KINDS
    log_path = Path(st['rundir']) / 'logs/latest.log'

    server.run_cmd(st, 'tick unfreeze')
    server.run_cmd(st, 'yukkuri status trace off')
    for slot in range(BATCH_SIZE):
        server.run_cmd(st, f'yukkuri scenario tool_operator as MatOp{slot:02d} leave')
        server.run_cmd(st, f'yukkuri scenario tool_operator as MatKb{slot:02d} leave')
    # Discard all previous entities and reset ledgers/UUID epochs (never kill, which leaves dying UUIDs).
    server.run_cmd(st, 'yukkuri clear -32 56 -32 320 80 128 matrix')
    server.run_cmd(st, 'forceload remove all')
    server.sprint(st, 2)
    server.run_cmd(st, f'time set {14000 if is_night else 6000}')
    server.run_cmd(st, 'weather clear')

    cols = 4
    metas = {}
    uuid_to_cell = {}
    all_terrain, all_setup, all_late = [], [], []
    t_start = _query_gametime(st)
    for slot, c in enumerate(cells):
        cx = (slot % cols) * SPACING
        cz = (slot // cols) * SPACING
        server.run_cmd(st, f'forceload add {cx - 16} {cz - 16} {cx + 16} {cz + 16}')
        terrain, setup, late, roles, meta = _build_cell_setup(c, cx, cz, slot, game_time=t_start)
        metas[c['id']] = meta
        all_terrain += terrain
        all_setup += setup
        all_late += late
        for rl, u in roles.items():
            uuid_to_cell[u] = (c['id'], rl)

    for cmd in all_terrain:
        server.run_cmd(st, cmd)

    offset = server.log_offset(st)
    scan_pos = offset
    tail_buf = b''
    per_cell = judge.new_per_cell()
    global_errors = []

    server.run_cmd(st, 'yukkuri status trace dense')
    server.run_cmd(st, f'yukkuri status trace window batch_{batch_idx} matrix')
    server.run_cmd(st, f'yukkuri status seed {seed}')
    server.run_cmd(st, 'tick freeze')
    try:
        t_start = _query_gametime(st)
        for cmd in all_setup:
            _warn_reply(cmd, server.run_cmd(st, cmd))
        _step_frozen(st, 20)
        for cmd in all_late:
            _warn_reply(cmd, server.run_cmd(st, cmd))
        now = _query_gametime(st)
        t_after_late = now

        # Dynamic state-wait: poll in 20t frozen steps until each cell's real moment starts (or hits its cap).
        cell_t_event = {}
        cell_ready = {}
        cell_t_blow = {}
        pending = defaultdict(list)  # abs_tick -> list[(cid, cmd)]

        def trigger_cell(c, detected):
            cid = c['id']
            cell_t_event[cid] = now
            cell_ready[cid] = bool(detected)
            for rel_t, cmds in _build_event_schedule(c, metas[cid]).items():
                for cmd in cmds:
                    pending[now + rel_t].append((cid, cmd))

        max_cap = max(c['warmup'] for c in cells)
        recovery_end = None
        while True:
            chunk, scan_pos, tail_buf = _read_log_delta(log_path, scan_pos, tail_buf)
            if chunk:
                judge.feed_log_chunk(per_cell, global_errors, chunk, uuid_to_cell)

            elapsed = now - t_after_late
            waiting = [c for c in cells if c['id'] not in cell_t_event]
            if waiting:
                det_map = {}
                for c in waiting:
                    cid = c['id']
                    pre = judge._slice_main(per_cell[cid], 'main', t_start, now + 1)
                    det = bool(pre['st']) and judge.MOMENT_DETECT.get(c['moment'], lambda p: bool(p['st']))(pre)
                    det_map[cid] = det
                if sync_global:
                    # Global weather/time batches trigger together once all cells are ready or the cap is hit.
                    if elapsed >= 20 and (all(det_map.values()) or elapsed >= max_cap):
                        for c in waiting:
                            trigger_cell(c, det_map[c['id']])
                else:
                    for c in waiting:
                        cid = c['id']
                        if elapsed >= 20 and (det_map[cid] or elapsed >= c['warmup']):
                            trigger_cell(c, det_map[cid])

            if now in pending:
                for cid, cmd in pending.pop(now):
                    if (' attack ' in cmd or cmd.startswith('damage ')) and cid not in cell_t_blow:
                        cell_t_blow[cid] = now
                    _warn_reply(cmd, server.run_cmd(st, cmd))

            if len(cell_t_event) == len(cells):
                recovery_end = max(cell_t_event[c['id']] + c['event_ticks'] + RECOVERY_TICKS for c in cells)
                if now >= recovery_end and not pending:
                    break

            next_targets = []
            if pending:
                next_targets.append(min(pending))
            if len(cell_t_event) < len(cells):
                next_targets.append(now + 20)
            elif recovery_end is not None and recovery_end > now:
                next_targets.append(recovery_end)
            if not next_targets:
                break
            dt = max(1, min(40, min(next_targets) - now))
            _step_frozen(st, dt)
            now += dt

        t_end = now
        for meta in metas.values():
            server.run_cmd(st, f'yukkuri scenario tool_operator as {meta["op"]} leave')
            server.run_cmd(st, f'yukkuri scenario tool_operator as {meta["op2"]} leave')
        server.run_cmd(st, 'yukkuri status trace off')
    finally:
        server.run_cmd(st, 'tick unfreeze')

    end_offset = server.log_offset(st)
    chunk, scan_pos, tail_buf = _read_log_delta(log_path, scan_pos, tail_buf)
    if chunk:
        judge.feed_log_chunk(per_cell, global_errors, chunk, uuid_to_cell)
    with log_path.open('rb') as fh:
        fh.seek(offset)
        raw_text = fh.read(end_offset - offset).decode('utf-8', errors='replace')

    rules_by_uuid = _run_behaviour_rules(raw_text, out_dir / f'_batch_{batch_idx}.log', worktree)

    results = []
    for c in cells:
        cid = c['id']
        t_ev_c = cell_t_event.get(cid, t_after_late)
        timed = {
            **c,
            't_start': t_start,
            't_event': t_ev_c,
            't_end': t_end,
            't_blow': cell_t_blow.get(cid),
            'ready_ok': cell_ready.get(cid, False),
            'wait_ticks': t_ev_c - t_start,
            'roles': metas[cid]['roles'],
        }
        main_u = metas[cid]['roles']['main']
        ctrl_key = (c['moment'], c['body'], c['seed'])
        ctrl_rec = None if c['event'] == 'control' else controls_map.get(ctrl_key)
        rec = judge.judge_cell(dict(timed, traits=BODIES[timed['body']][5]), per_cell[cid], ctrl_rec, global_errors, rules_by_uuid.get(main_u))
        results.append(rec)
        if rec['verdict'] != 'ok':
            snip_dir = out_dir / 'nonok_logs'
            snip_dir.mkdir(parents=True, exist_ok=True)
            key_kws = ('woken', 'accepted damage', 'damage cause=', 'struck ', 'punishment', 'protection puff', 'alarm ', 'death settled', 'needs.sleeping: true -> false', 'spray', 'greet click')
            key_lines = [ln for _, ln in per_cell[cid]['raw'] if 'accessory.detail:' not in ln and any(k in ln for k in key_kws)]
            meaningful = [ln for _, ln in per_cell[cid]['raw'] if '[move] ' not in ln and 'accessory.contacts:' not in ln and 'accessory.detail:' not in ln]
            trace_snips = []
            last_bf = None
            for t, s in per_cell[cid]['st'].get('main', []):
                if t_ev_c - 20 <= t <= t_ev_c + 200:
                    bf = (s.get('behavior'), s.get('face'), s.get('sleeping'), s.get('hp'))
                    if bf != last_bf:
                        trace_snips.append(f'[st_dt={t - t_ev_c:+d}] b={bf[0]} f={bf[1]} sl={bf[2]} hp={bf[3]}')
                        last_bf = bf
            hdr = [f'meta: cid={cid} {c["moment"]} x {c["event"]} x {c["body"]} t_start={t_start} t_event={t_ev_c} t_blow={cell_t_blow.get(cid)} t_hp_drop={rec.get("t_hp_drop")} t_end={t_end} ready_ok={cell_ready.get(cid)} wait={t_ev_c - t_start}t rules_kept={len(rec.get("rule_hits", ()))} rules_dedup={rec.get("rule_deduped", 0)}']
            hit_ticks = [h['tick'] for h in rec.get('rule_hits', ()) if isinstance(h, dict) and isinstance(h.get('tick'), int)]
            hit_lines = []
            if hit_ticks:
                seen_hit = set()
                for _, ln in per_cell[cid]['raw']:
                    if 'accessory.detail:' in ln or 'accessory.contacts:' in ln:
                        continue
                    tm = re.search(r'\bt=(\d+)\b', ln)
                    if not tm:
                        continue
                    t_ln = int(tm.group(1))
                    if any(ht - 100 <= t_ln <= ht + 20 for ht in hit_ticks) and ln not in seen_hit:
                        seen_hit.add(ln)
                        hit_lines.append(ln)
                if len(hit_lines) > 300:
                    hit_lines = hit_lines[:150] + ['... (truncated) ...'] + hit_lines[-150:]
            out_lines = hdr + ['--- key events ---'] + key_lines[:60] + ['--- main trace transitions ---'] + trace_snips[:80]
            if hit_lines:
                out_lines += ['--- rule hit window ---'] + hit_lines
            out_lines += ['--- log ---']
            if len(meaningful) > 120:
                meaningful = meaningful[:50] + ['... (truncated) ...'] + meaningful[-70:]
            out_lines += meaningful
            (snip_dir / f'{cid}_{c["moment"]}_{c["event"]}.log').write_text('\n'.join(out_lines) + '\n', encoding='utf-8')
    return results


def _make_empty_datapack(pack_root):
    pack = pack_root / 'mcy_matrix'
    fn_dir = pack / 'data' / 'mcy_matrix' / 'function'
    fn_dir.mkdir(parents=True, exist_ok=True)
    (pack / 'pack.mcmeta').write_text(json.dumps({
        'pack': {'pack_format': 48, 'description': 'MCyukkuri event matrix'},
    }), encoding='utf-8')
    (fn_dir / 'step_done.mcfunction').write_text('say MCYMATRIX_STEP_DONE\n', encoding='utf-8')
    return pack


def run_local(worktree, all_cells, out_dir, label='matrix'):
    """Start one headless server and run all batches locally (or on a Colab VM)."""
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    runtime, java = server.installed_runtime()
    instance_root = out_dir / '_instance'
    instance_root.mkdir(parents=True, exist_ok=True)
    mod = smoke_museum.assemble_mod(worktree, runtime, java, instance_root)
    datapack = _make_empty_datapack(instance_root / 'packs')
    st = server.start(runtime, java, datapack, f'matrix-{secrets.token_hex(3)}', mod, instance_root)
    records = []
    try:
        server.run_cmd(st, 'gamerule doDaylightCycle false')
        server.run_cmd(st, 'gamerule doWeatherCycle false')
        server.run_cmd(st, 'gamerule doMobSpawning false')
        server.run_cmd(st, 'gamerule doImmediateRespawn true')
        # Run controls first so event batches compare immediately against matched baselines.
        controls = [c for c in all_cells if c['event'] == 'control']
        events = [c for c in all_cells if c['event'] != 'control']
        ordered_batches = pack_batches(controls) + pack_batches(events)
        controls_map = {}
        for idx, batch in enumerate(ordered_batches):
            print(f'[{label}] batch {idx + 1}/{len(ordered_batches)} ({batch["kind"]}, {len(batch["cells"])} cells, seed={batch["seed"]})', flush=True)
            recs = run_batch(st, batch, idx, worktree, controls_map, out_dir)
            for r in recs:
                records.append(r)
                if r['event'] == 'control':
                    controls_map[(r['moment'], r['body'], r['seed'])] = r
    finally:
        server.stop(st)
        shutil.rmtree(instance_root, ignore_errors=True)
    return records


def write_outputs(records, out_dir, commit, label='matrix'):
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    cohorts = judge.compare_cohorts(records)
    table = judge.build_table(records, MOMENTS, EVENTS)
    nonok = [r for r in records if r['event'] != 'control' and r['verdict'] != 'ok']
    counts = defaultdict(int)
    for r in records:
        if r['event'] != 'control':
            counts[r['verdict']] += 1
    setup_fail = sum(1 for r in records if r['event'] != 'control' and not r.get('setup_ok', True))
    total_real_gaps, gaps_by_kind = judge.summarize_by_kind(records)
    hints_count = sum(len(r.get('hints', ())) for r in records if r['event'] != 'control')
    payload = {
        'schema': 2,
        'judge_version': 3,
        'commit': commit,
        'label': label,
        'counts': dict(counts),
        'setup_failed': setup_fail,
        'total_real_gaps': total_real_gaps,
        'hints_count': hints_count,
        'gaps_by_kind': gaps_by_kind,
        'cohort_findings': cohorts,
        'cells': records,
    }
    json_path = out_dir / 'matrix_results.json'
    json_path.write_text(json.dumps(payload, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    md_lines = [
        f'# Event Matrix Results ({commit[:9]})',
        '',
        f'Counts: ok={counts["ok"]}, suspicious={counts["suspicious"]}, wrong={counts["wrong"]}, setup_failed={setup_fail}, total_real_gaps={total_real_gaps}',
        '',
        '## Real Gaps by Kind',
        '',
    ]
    if gaps_by_kind:
        for k, v in gaps_by_kind.items():
            md_lines.append(f'- `{k}`: {v}')
    else:
        md_lines.append('- None')
    md_lines += ['', '## Cohort Findings', '']
    if cohorts:
        for f in cohorts:
            md_lines.append(f'- **[{f["severity"].upper()}] {f["kind"]}**: {f["detail"]}')
    else:
        md_lines.append('- None')
    md_lines += ['', '## Moments x Events', '', table, '', '## Non-OK Cell Stories', '']
    for r in nonok:
        md_lines.extend(r['story'])
        md_lines.append('')
    md_path = out_dir / 'matrix_report.md'
    md_path.write_text('\n'.join(md_lines) + '\n', encoding='utf-8')
    print(f'Matrix done: ok={counts["ok"]} suspicious={counts["suspicious"]} wrong={counts["wrong"]} setup_failed={setup_fail}', flush=True)
    print(f'Wrote {json_path} and {md_path}', flush=True)
    return payload


def _shard_slice(cells, controls, shard_spec):
    if not shard_spec:
        return cells + controls
    k_str, n_str = shard_spec.split('/')
    k, n = int(k_str), int(n_str)
    if k < 0 or k >= n:
        raise ValueError(f'Invalid shard {shard_spec}')
    # Partition by (moment, body, seed) so each control baseline runs on exactly one shard.
    buckets = defaultdict(list)
    for c in cells:
        buckets[(c['moment'], c['body'], c['seed'])].append(c)
    # Greedy load-balance groups across n shards (largest groups first).
    loads = [0] * n
    assign = [[] for _ in range(n)]
    for key, group in sorted(buckets.items(), key=lambda kv: (-len(kv[1]), kv[0])):
        target = min(range(n), key=lambda i: (loads[i], i))
        assign[target].extend(group)
        loads[target] += len(group)
    chosen = assign[k]
    needed_ctrl = {(c['moment'], c['body'], c['seed']) for c in chosen}
    chosen_ctrl = [c for c in controls if (c['moment'], c['body'], c['seed']) in needed_ctrl]
    return chosen + chosen_ctrl


def run_colab_single(worktree, moment, event, body, cell_id, seed, out_dir, machine='highmem'):
    import colab_pool as pool
    source = pool.require_clean_worktree(worktree, purpose='Colab event matrix single cell')
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    pool.run_pooled_job(
        source=source,
        job_kind='matrix',
        requested_machine=machine,
        job_payload={
            'moment': moment,
            'event': event,
            'body': body,
            'cell': cell_id,
            'seed': seed,
        },
        stage_dir=out_dir,
        extract_to=out_dir,
        timeout=900,
        label=f'Colab matrix {cell_id}',
    )


def run_colab_sharded(worktree, preset, shards, base_seed, out_dir, machine='highmem'):
    import colab_pool as pool
    source = pool.require_clean_worktree(worktree, purpose='Colab event matrix')
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    def submit(k):
        shard_dir = out_dir / f'shard-{k}'
        shard_dir.mkdir(parents=True, exist_ok=True)
        run_info = pool.run_pooled_job(
            source=source,
            job_kind='matrix',
            requested_machine=machine,
            job_payload={
                'preset': preset,
                'shard': f'{k}/{shards}',
                'seed': base_seed,
            },
            stage_dir=shard_dir,
            extract_to=shard_dir,
            timeout=1800,
            label=f'Colab matrix {k + 1}/{shards}',
        )
        return k, shard_dir, run_info

    all_records = []
    commit = subprocess.check_output(['git', '-C', str(source), 'rev-parse', 'HEAD'], text=True).strip()
    with ThreadPoolExecutor(max_workers=shards) as ex:
        futs = [ex.submit(submit, k) for k in range(shards)]
        for fut in as_completed(futs):
            k, shard_dir, _ = fut.result()
            res_file = shard_dir / 'matrix_results.json'
            if res_file.is_file():
                data = json.loads(res_file.read_text(encoding='utf-8'))
                all_records.extend(data.get('cells', []))
            else:
                print(f'WARNING: shard {k} returned no matrix_results.json', file=sys.stderr, flush=True)
    # Deduplicate shared control records by (moment, event, body, seed).
    dedup = {}
    for r in all_records:
        key = (r['moment'], r['event'], r['body'], r['seed'])
        if key not in dedup or r['event'] != 'control':
            dedup[key] = r
    return write_outputs(list(dedup.values()), out_dir, commit, label=f'colab-{shards}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--worktree', type=Path, default=ROOT)
    parser.add_argument('--preset', choices=('full', 'smoke'), default='full')
    parser.add_argument('--seed', type=int, default=20261226)
    parser.add_argument('--shard', help='Run slice K/N (0-indexed)')
    parser.add_argument('--colab', action='store_true', help='Dispatch across warm Colab pool VMs')
    parser.add_argument('--machine', choices=('highmem', 'l4', 't4'), default='highmem', help='Colab VM class (default highmem)')
    parser.add_argument('--shards', type=int, default=4, help='Parallel Colab shards (default 4)')
    parser.add_argument('--cell', help='Rerun one cell ID label')
    parser.add_argument('--moment', choices=MOMENTS)
    parser.add_argument('--event', choices=EVENTS)
    parser.add_argument('--body', choices=tuple(BODIES.keys()))
    parser.add_argument('--out', type=Path)
    parser.add_argument('--compare', nargs=2, metavar=('OLD_JSON', 'NEW_JSON'))
    parser.add_argument('--compare-out', type=Path, help='Optional output file path for --compare JSON')
    parser.add_argument('--rescore', type=Path, metavar='OLD_JSON', help='Re-judge a stored matrix_results.json with the r3 judge rules')
    parser.add_argument('--dry-run', action='store_true', help='Print cell plan counts without starting any server')
    args = parser.parse_args()

    if args.rescore:
        src = args.rescore.resolve()
        data = json.loads(src.read_text(encoding='utf-8'))
        logs_roots = sorted(p for p in src.parent.glob('shard-*/nonok_logs') if p.is_dir())
        if (src.parent / 'nonok_logs').is_dir():
            logs_roots.append(src.parent / 'nonok_logs')
        rescored = judge.rescore_matrix(data, logs_roots=logs_roots)
        out_dir = args.out or (src.parent / 'rescored-r3')
        write_outputs(rescored, out_dir, data.get('commit', 'unknown'), label=f'{data.get("label", "stored")}-r3')
        return 0

    if args.compare:
        diff = judge.compare_reports(args.compare[0], args.compare[1])
        text = json.dumps(diff, indent=2, ensure_ascii=False)
        if args.compare_out:
            args.compare_out.parent.mkdir(parents=True, exist_ok=True)
            args.compare_out.write_text(text + '\n', encoding='utf-8')
        print(text)
        return 0

    worktree = args.worktree.resolve()
    commit = subprocess.check_output(['git', '-C', str(worktree), 'rev-parse', 'HEAD'], text=True).strip()
    out_dir = args.out or (server.COMMON / '.local/smoke' / f'matrix-{time.strftime("%Y%m%d-%H%M%S")}-{secrets.token_hex(2)}')

    if args.moment and args.event and args.body:
        cells = [{
            'id': args.cell or 'single',
            'moment': args.moment,
            'event': args.event,
            'body': args.body,
            'seed': args.seed,
            'cohort': 'single',
            'warmup': moment_warmup(args.moment),
            'event_ticks': event_duration(args.event),
        }]
        controls = [{
            'id': 'ctrl_single',
            'moment': args.moment,
            'event': 'control',
            'body': args.body,
            'seed': args.seed,
            'cohort': 'control',
            'warmup': moment_warmup(args.moment),
            'event_ticks': EVENT_WINDOW_TICKS,
        }]
        if args.dry_run:
            print(json.dumps({'cells': cells, 'controls': controls}, indent=2))
            return 0
        if args.colab:
            run_colab_single(worktree, args.moment, args.event, args.body, args.cell or 'single', args.seed, out_dir, machine=args.machine)
            return 0
        recs = run_local(worktree, cells + controls, out_dir, label='single')
        write_outputs(recs, out_dir, commit, label='single')
        return 0

    cells, controls = generate_plan(args.preset, args.seed)
    if args.dry_run:
        me = len({(c['moment'], c['event']) for c in cells})
        mb = len({(c['moment'], c['body']) for c in cells})
        eb = len({(c['event'], c['body']) for c in cells})
        print(f'preset={args.preset} event_cells={len(cells)} control_cells={len(controls)} total={len(cells) + len(controls)}')
        print(f'coverage: (moment,event)={me} (moment,body)={mb} (event,body)={eb}')
        print(f'batches={len(pack_batches(cells)) + len(pack_batches(controls))}')
        return 0

    if args.colab:
        run_colab_sharded(worktree, args.preset, args.shards, args.seed, out_dir, machine=args.machine)
        return 0

    chosen = _shard_slice(cells, controls, args.shard)
    recs = run_local(worktree, chosen, out_dir, label=args.shard or args.preset)
    write_outputs(recs, out_dir, commit, label=args.shard or args.preset)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
