#!/usr/bin/env python
"""General behaviour-rule checker over server logs containing [trace] records.

Usage:
    <py> scripts/behaviour_rules.py <log-or-.log.gz>... [--scene ID] [--output report.json] [--include-hints] [--json]
    <py> scripts/behaviour_rules.py --explain <RULE>
    <py> scripts/behaviour_rules.py --list-rules

Input: any server log with `[trace]` JSON rows (both `dense` smoke logs and `light` playtest logs).
Reuses `smoke_checks.py` for fate/loop/progress/stutter/jump/orphan/churn findings and `demo_digest.py`
constants/call-frame helpers, plus the exported runtime presentation tables under
`src/main/resources/assets/mcyukkuri/yukkuri_presentation/` (available both locally and on Colab VMs).

Report-only: never gates a smoke run or exits non-zero on rule hits (exit 1 only on bad args / unreadable log).
"""
import argparse
from bisect import bisect_left, bisect_right
from collections import Counter, defaultdict, deque
from functools import lru_cache
import json
import math
from pathlib import Path
import re
import sys

sys.dont_write_bytecode = True
SCRIPTS = Path(__file__).resolve().parent
if str(SCRIPTS) not in sys.path:
    sys.path.insert(0, str(SCRIPTS))

import demo_digest
import smoke_checks
import timeline

ROOT = SCRIPTS.parent
RUNTIME_PRES = ROOT / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation'

SEV_RANK = {'high': 3, 'med': 2, 'low': 1, 'hint': 0}

# Exact everyday lines from dialogue/NativeDialogue.java:161 (small talk & lane manners silenced in strong moments).
EVERYDAY_EVENTS = frozenset((
    'yield_way', 'yield_pass', 'lane_blocked', 'lane_blocked_sleep', 'lane_giveup',
    'hello', 'peer', 'known_peer', 'idle', 'house_peek',
))

# Thanks/gratitude events from dialogue/NativeDialogue.java that imply a prior gift/help/meal/return.
THANKS_EVENTS = frozenset((
    'beg_thanks', 'badge_thanks', 'rule_thanks', 'rule_grateful', 'request_thanks',
    'contest_thanks', 'junk_thanks',
))

# Receipt events/categories that legitimately precede a thanks line.
GIFT_EVIDENCE_RE = re.compile(
    r'\b(?:received|given|fed|treated|offered|returned|pickup|hand(?:ed)?|grant(?:ed)?|forgiven|gentle|petted|stroked|cleaned|washed|cured|healed)\b'
    r'|beat=thanks|item=.*holder=mouth|junk equipped',
    re.I,
)

# Offensive attack clips/actions where a fear/cry/sad face contradicts the body's act (unless row-paired).
OFFENSIVE_CLIPS = frozenset(('lunge_ram', 'ram', 'bite', 'predator_bite', 'predator_dive', 'swipe'))
PLAY_CLIPS = frozenset(('sumo_shove', 'sumo_ready', 'rump_dance', 'joy_hop', 'play_bounce', 'song', 'sing'))
SONG_CLIPS = frozenset(('sing', 'song', 'rump_dance_song', 'hum'))
SUPINE_CLIPS = frozenset(('supine', 'supine_struggle', 'supine_dazed', 'downed', 'sleep', 'dying', 'death'))
SORROW_SEMS = ('sad.dying', 'sad.kin_died', 'sad.lost_', 'sad.grief', 'sad.parting', 'sad.hat_sever')

# Wake-daze/startle/groggy faces valid right after being struck awake from sleep.
WAKE_DAZE_FACES = frozenset((
    'blank_confused', 'dazed', 'surprise', 'horrified', 'confused_small',
    'grumpy_wake', 'sleepy', 'groggy', 'half_lidded', 'blink', 'dull', 'stare_blank',
))
AWAKE_ASSERTIVE_FACES = frozenset((
    'angry', 'angry_stare', 'puff', 'puff_open', 'snarl', 'crooked_sneer',
    'happy', 'open_smile', 'smug', 'laugh', 'sparkle', 'proud_beam', 'braced_glare',
))

# Events that can genuinely precipitate a strong emotion/reaction within the prior window.
CAUSE_CATS = frozenset((
    'threat', 'water', 'needs', 'body', 'punishment', 'cannibal', 'headwear', 'hat',
    'family', 'home', 'territory', 'cold', 'storm', 'weather', 'predator', 'interaction',
    'bout', 'care', 'meal',
))
CAUSE_MSG_RE = re.compile(
    r'struck|damage|wound|died|dying|death|killed|birth|born|landed|puff|threat|attack|human|'
    r'give_way_notice|pile_thief|pile_shout|corpse|carrion|stench|scold|punish|lost|missing|'
    r'water|drown|rain|thunder|cold|freeze|mold|pain|fall|drop|rock|grab|snatch|contest|sumo|'
    r'roar|alarm|flee|chase|hungry|starv|toilet|leak|wet|bad_food|inWall|sleep|woken|shout|'
    r'shaken|exile|sever|divorce|parting|reunion|found|orphan|abandoned|hurt',
    re.I,
)
PLAYER_PERCEIVED_RE = re.compile(
    r'give_way_notice.*person=true|pile_shout_human|pile_press_human|pile_plead_human|'
    r'addr_human_|struck .*attacker=|source=player|drive evaluated .*to=social:human',
    re.I,
)
NON_PRECIP_LEISURE = frozenset(('SING', 'DANCE', 'NUZZLE', 'PLAY', 'SUNBATHE', 'REST_PLAY'))

# Rule catalogue: every rule cites the user complaint / PERFORMANCE_RULES.md item it enforces.
RULES = {
    'face_clip_mismatch': dict(
        severity='high', tier='rule',
        source='playtest-1226 MD38/sumo/FM34; PERFORMANCE_RULES E1/E3/E4/E5/G1; verdicts #222/#267/#268/#271',
        summary='Body wears a face contradicting its act (afraid/sad while attacking or playing sumo, smile during acute grief/threat, sad while singing, predator puff, unscoped bully).',
        checks='Reads `ev[presentation] fit reason=clip`, `ev[action]` starts (`lunge_ram`, etc.), `fs` changes and `pf` rows; exempts pairings explicitly authored by the active performance row in `moments.json` and `bittersweet` faces.',
    ),
    'false_speech_claim': dict(
        severity='high', tier='rule',
        source='playtest-1226 MD38 ("has it gone" while player near); brief false-claim rule',
        summary='Speaker makes a factual claim contradicted by its own trace knowledge (asks if threat is gone right after perceiving it, counts more children than exist, thanks without a prior gift/help).',
        checks='Checks `shaken_check` vs `st.seen`/`st.person` when present (or `[-200, +40]` ticks on legacy logs without perception snapshots) for the same `about` target; `count_children_<N>` vs known living children; `*_thanks` vs preceding meal/gift/care/pet/return in 120 ticks.',
    ),
    'wrong_occasion_line': dict(
        severity='high', tier='rule',
        source='playtest-1226 BD37 (carrion uses stench); PERFORMANCE_RULES S3; family_search',
        summary='Speech event does not fit the current occasion (ordinary `stench` right after entering carrion feeding, everyday small talk during an acute strong moment, contest loser/winner mismatched line or face).',
        checks='Checks `cannibal` `mode=CARRION` followed by `stench` within 200t; `NativeDialogue.everyday` lines during `terror`/`grief`/`parting` peak, `struck`, `dying`, `labor`, or `reunion`; `contest beat=sumo_push_out role=loser face=angry` or winner with fear/sad face.',
    ),
    'sleep_danger_anomaly': dict(
        severity='high', tier='rule',
        source='playtest-1226 FM34; docs/TODO.md TN-99',
        summary='Abnormal sleep under danger (going back to sleep while terrified/grieving/freshly struck, rapid wake-sleep bounce at high energy, sleeping through a blow, or waking angry/happy with no daze).',
        checks='Uses `ev[sleep]` (`begin`, `stopped`, `interrupted`, `woken by danger`), `ev[threat] struck`, `ev[body] wound`, `ev[emotion] course`, and `fs` changes.',
    ),
    'bad_context_bout_or_leisure': dict(
        severity='high', tier='rule',
        source='playtest-1226 couples sumo / scared sumo / FM34; docs/TODO.md nursing sumo; PERFORMANCE_RULES M2/E6',
        summary='Inappropriate bout or leisure (sumo play between mates, leisure/sumo/sukkiri while frightened/grieving/hurt/dying/in labor or postpartum, or sumo under fear/sad face).',
        checks='Tracks partnerships from `ev[family] partnership formed` and shared `born` parents; checks `ev[bout]`, `ev[social] bout reserved kind=SUMO`, `ev[daily] session reserved`, `sukkiri` clips against active distress/postpartum/newborn/low-HP windows.',
    ),
    'unreacted_strong_event': dict(
        severity='med', tier='rule',
        source='playtest-1226 human intervention / FM32; PERFORMANCE_RULES G2/P2; verdicts #155/#343',
        summary='Actor perceived a strong event (own blow, kin dying/struck nearby, corpse eater seen, puff threat) but showed zero face/performance/emotion/speech/threat reaction within 60 ticks.',
        checks='Excludes sleeping, dead, and inert actors; requires at least one of `fs`, `pf`, `ev[emotion]`, `ev[threat]`, `ev[arbiter] speech queued` within `[t, t+60]`.',
    ),
    'strong_reaction_no_cause': dict(
        severity='med', tier='hint',
        source='playtest-1226 human intervention; PERFORMANCE_RULES G2',
        summary='Strong emotion/terror/grief/rage course started with no logged precipitating event or perceived person in the preceding 200 ticks.',
        checks='Hint on legacy logs lacking `pl`/`st.seen`; active `med` rule when `TraceRecorder` emits `pl`/`st.seen`/`st.person`.',
    ),
    'disproportionate_feeling': dict(
        severity='med', tier='rule',
        source='playtest-1226 FM32 (tears after brief separation); PERFORMANCE_RULES G3/E1/T1; verdicts #139/#164/#165',
        summary='Feeling out of proportion to its trigger: tears/cry on minor events (yield, rule change, greeting, wait), tears on reunion after <20s apart, or abrupt joy <-> sad/fear face jump without bridge or blow.',
        checks='Uses `presentation_fit.json` `faces`/`rungs`/`poles`, `demo_digest.POSITIVE`/`NEGATIVE`, `pf`/`ev[social]`/`ev[family]`/`st` positions for separation duration; attributes minor-performance tears only to matching `row`/`reaction`/`linger` sources (or legacy `ch`/`st`), not background `mind`/`state`/`activity` faces.',
    ),
    'goal_oscillation': dict(
        severity='med', tier='rule',
        source='brief thrashing rule; docs/TODO.md carry_home/family_tether',
        summary='Two drives/goals swap back and forth (A -> B -> A -> B) within 200 ticks with little progress (<0.5 blocks).',
        checks='Reads `ev drive evaluated from=A to=B` and `st.drive.current` transitions; ignores transitions separated by >=0.5 blocks of movement.',
    ),
    'pushing_occupied_target': dict(
        severity='med', tier='rule',
        source='playtest-1226 FM32 (pushing into occupied kin); docs/TODO.md SP-13/carry_home',
        summary='Repeated blocked walks (`NO_PATH`/`blocked`) under the same owner (>=3 times within 120 ticks) at virtually the same spot (<0.6 blocks).',
        checks='Reads `ev[action] end id=walk outcome=BLOCKED` with owner and coordinates; complements `smoke_checks.loops` (which fires at >=5 repeats over 1200t).',
    ),
    'floating_body': dict(
        severity='high', tier='rule',
        source='brief standing-in-air rule; PERFORMANCE_RULES M6; verdicts #156/#159/#161',
        summary='Non-flying, free-standing body stays airborne (`g=false`, `w=false`, `att.kind=free`, `veh=null`, `|vy|<0.05`) for >=25 consecutive dense ticks.',
        checks='Requires dense `st` samples; excludes `predator_*` clips, `hop`/`launch`/`airborne`, and dead bodies.',
    ),
    'clip_bounce': dict(
        severity='med', tier='rule',
        source='playtest-1226 birth_land_caught postpartum/waddle bounce; demo_digest repeat-clip',
        summary='Actor rapidly toggles between two clips (A -> B -> A -> B, >=4 switches) within 100 ticks.',
        checks='Reads `ev[family] birth presentation`, `ch[behavior.animation]`, or dense `st.animation`; complements `demo_digest` repeat-clip (which ignores `BASE_CLIPS`).',
    ),
    'repeated_remark': dict(
        severity='med', tier='rule',
        source='playtest-1226 FM01 (counting repeated many times with 3 kids); brief repetition rule',
        summary='Same remark event queued/spoken repeatedly (>=3 times by one actor in 1200t, or >=4 `count_*` remarks by the same family in 1600t).',
        checks='Reads `ev[arbiter] speech queued event=...` and `ev[social] ... speech ... event=...`; skips `mouth_muffle`.',
    ),
    'frozen_face': dict(
        severity='med', tier='rule',
        source='demo_digest stiff-face; brief same-face-for-minutes rule; verdicts #119/#340',
        summary='Same non-sleep, non-body-state face held for >=1200 ticks (60s) while awake, or >=8s across >=2 own events/lines/drive changes (reusing `demo_digest` thresholds).',
        checks='Uses `fs` changes (and dense `st.face` when present), skipping `STATE_FAMILIES` (`body`, `vacant`) and `neutral`/`sleep` while sleeping, and capping runs at `k=life` exit events (`scope_exit`/`unloaded`/`changed_dimension`/`discarded`/`killed`).',
    ),
    'silent_strong_scene': dict(
        severity='low', tier='hint',
        source='brief silence-through-strong-scene rule; playtest-1226 family_search',
        summary='A long (>=600t) scene window with strong events (struck, dying, death, birth, bout, terror/grief, family_search) produced zero speech events across all actors.',
        checks='Hint only: checks `ev[arbiter] speech queued`, `ev[social] ... speech ... spoken=true`, and non-empty `pf.facts.line`.',
    ),
    'excessive_speech_lost': dict(
        severity='low', tier='hint',
        source='docs/TODO.md arbiter speech lost; brief repetition/silence rule',
        summary='An actor lost the same queued speech event >=3 times (or >=6 lines total in one window) via `ev[arbiter] speech lost`.',
        checks='Reads `ev[arbiter] speech lost event=... reason=...` including `(suppressed=N)` counts.',
    ),
    'young_left_in_flight': dict(
        severity='high', tier='rule',
        source='playtest-1226 FM34/kid_sails_independent; docs/TODO.md PD-45',
        summary='Parent flees a danger leaving dependent young uncarried and far behind (>10 blocks) without any carry/protect/rescue attempt recorded.',
        checks='Links `ev[threat] flight away`/`stance=FLEE` with dependent children (`st.dep=true` and parent in `st.parents`); complements `smoke_checks.orphans`.',
    ),
    'newborn_far_from_parents': dict(
        severity='high', tier='rule',
        source='playtest-1226 FM01 (newborns travelling far from parents)',
        summary='A newborn (`stage=newborn`) is free on the ground more than 8 blocks from every known living parent for >=40 ticks (outside active birth-launch flight).',
        checks='Uses `st.p`, `st.stage`, `st.parents`, `st.att.kind`, `st.veh`, and `ev[family] born`/`birth landed`.',
    ),
    'no_return_to_hurt_kin': dict(
        severity='med', tier='rule',
        source='playtest-1226 FM32 (nobody comes back for attacked kin after danger leaves)',
        summary='A kin member (partner/parent/child) was struck and left injured; after >=400 ticks with no new strikes and danger eased, no living family member returned within 4 blocks before window end.',
        checks='Requires window tail >=600 ticks after last strike on the hurt victim; excludes victims that died or left the window.',
    ),
    'supine_drift': dict(
        severity='med', tier='rule',
        source='verdicts #470 (drifting while lying down); PERFORMANCE_RULES M6/M9',
        summary='Actor in a downed/supine/sleeping clip drifts horizontally >0.35 blocks over 20 ticks without a carrier, vehicle, or knockback strike.',
        checks='Uses dense `st.p`, `st.animation`, `st.att.kind`, `st.veh`; ignores ticks within 15t of `struck`/`damage`.',
    ),
    'ungrounded_puff_word': dict(
        severity='med', tier='rule',
        source='verdicts #256 (saying puff without puffing); PERFORMANCE_RULES S1/M1',
        summary='Actor queues/speaks a `puff` line without playing a `puff` clip/animation within [-40, +20] ticks.',
        checks='Checks `ev[arbiter] speech queued event=puff` (or `pf` `facts.line=puff`) against `ev[action]`/`ch[behavior.animation]`/`st.animation` containing `puff`.',
    ),
    'pregnant_kin_abandoned': dict(
        severity='high', tier='rule',
        source='playtest-1226 FM32 (attacked pregnant mother, family fled without defending)',
        summary='A pregnant or labouring yukkuri was struck while a living awake mate/parent/adult child was nearby (<=12m), and the kin fled >10m away or showed no protect/comfort/return reaction.',
        checks='Uses `st.preg`/`st.lab`, `st.partner`, `st.parents`, `ev[threat] struck`, and kin positions/reactions in `[t, t+200]`.',
    ),
    'no_reaction_to_person': dict(
        severity='med', tier='rule',
        source='playtest-1226 human presence ignored; PERFORMANCE_RULES G2',
        summary='An awake, free yukkuri perceived a non-spectator person standing within 4 blocks for >=60 ticks with zero face, performance, emotion, threat, social, interaction, or speech reaction.',
        checks='Uses `k=pl` person rows and `st.seen` (or future `st.person`); excludes sleeping, dead, held, eating/labouring actors, owners, and actors that already reacted to that same person within the prior 600t or hold an active course about them.',
    ),
    'sleeping_through_person': dict(
        severity='high', tier='rule',
        source='playtest-1226 FM34 (sleeping on beside a stranger who acts)',
        summary='A sleeping yukkuri stayed asleep within 4 blocks of a non-spectator person who acted (swing, use, or moved >=1.5m in <=20t) with no wake or interrupt within 40 ticks.',
        checks='Uses `k=pl` (`swing`/`use`/movement), `ev[sleep]`, and `st.sleeping`; exempts a pet\'s own owner unless a strike landed within [-20, +20]t (owner petting/tending beside the nest is not a stranger alarm; blows are caught by `sleep_danger_anomaly`).',
    ),
    # Reused checks from smoke_checks.py (no second implementation).
    'fate_fail': dict(
        severity='high', tier='rule',
        source='smoke_checks.fates (reused)',
        summary='Undeclared death, drowning, wall suffocation, starvation, or >=400x refusal loop.',
        checks='Directly wraps `smoke_checks.fates`.',
    ),
    'stuck_loop': dict(
        severity='high', tier='rule',
        source='smoke_checks.loops (reused)',
        summary='Repeated refusal/failed action without progress, or attachment/holder A-B-A flip.',
        checks='Directly wraps `smoke_checks.loops` (`suspect`/`fail` only).',
    ),
    'stutter_rub': dict(
        severity='med', tier='rule',
        source='smoke_checks.progress (reused)',
        summary='Stalled active work or dense stop/go and yaw-reversal stutter cycles (rubbing to and fro).',
        checks='Directly wraps `smoke_checks.progress` (`suspect`/`fail` only).',
    ),
    'motion_jump': dict(
        severity='high', tier='rule',
        source='smoke_checks.jumps (reused)',
        summary='Unexplained single-tick position jump beyond velocity and step slack.',
        checks='Directly wraps `smoke_checks.jumps` (`suspect`/`fail` only).',
    ),
    'orphan_unsafe': dict(
        severity='high', tier='rule',
        source='smoke_checks.orphans (reused)',
        summary='Unsafe dependent left without a nearby carer.',
        checks='Directly wraps `smoke_checks.orphans` (`suspect`/`fail` only).',
    ),
    'face_clip_churn': dict(
        severity='med', tier='rule',
        source='smoke_checks.presentation_churn (reused)',
        summary='Brief 1-2 tick flicker of face or animation in dense traces.',
        checks='Directly wraps `smoke_checks.presentation_churn` (`suspect`/`fail` only).',
    ),
}

# Reused smoke_checks check-name -> behaviour rule ID.
REUSED_MAP = {
    'FATE': 'fate_fail',
    'LOOP': 'stuck_loop',
    'PROGRESS': 'stutter_rub',
    'JUMP': 'motion_jump',
    'ORPHAN': 'orphan_unsafe',
    'PRESENTATION': 'face_clip_churn',
}


@lru_cache(1)
def presentation_data(base=RUNTIME_PRES):
    """Load exported runtime presentation metadata (works locally and in Colab sparse checkouts)."""
    base = Path(base)
    pf = json.loads((base / 'presentation_fit.json').read_text(encoding='utf-8'))
    mm = json.loads((base / 'moments.json').read_text(encoding='utf-8'))
    row_pairs = {}
    for row_id, row in mm.get('moments', {}).items():
        pairs = set()
        for step in row.get('steps', ()):
            clip = step.get('clip')
            for _, face in step.get('faces', ()):
                pairs.add((clip, face))
        row_pairs[row_id] = pairs
    clip_own_faces = {}
    so_path = base / 'state_overrides.json'
    if so_path.is_file():
        so = json.loads(so_path.read_text(encoding='utf-8'))
        for cname, face in (so.get('clip_faces') or {}).items():
            if isinstance(face, str) and face:
                clip_own_faces.setdefault(cname, set()).add(face)
    mc_path = base / 'motion_corrections.json'
    if mc_path.is_file():
        mc = json.loads(mc_path.read_text(encoding='utf-8'))
        for adata in (mc.get('models') or {}).values():
            if not isinstance(adata, dict):
                continue
            for sec in ('clips', 'behavior_clips'):
                for cname, cdata in (adata.get(sec) or {}).items():
                    if not isinstance(cdata, dict):
                        continue
                    for span in (cdata.get('expression_spans') or ()):
                        if isinstance(span, list) and len(span) >= 3 and isinstance(span[2], str) and span[2]:
                            clip_own_faces.setdefault(cname, set()).add(span[2])
    return dict(
        faces=pf.get('faces', {}),
        rungs={k: v[1] for k, v in pf.get('rungs', {}).items()},
        situations=pf.get('situations', {}),
        motions=pf.get('motions', {}),
        poles=pf.get('poles', {}),
        causes=pf.get('causes', {}),
        row_pairs=row_pairs,
        clip_own_faces=clip_own_faces,
        moments=mm.get('moments', {}),
        performances=mm.get('performances', {}),
        behaviors=mm.get('behaviors', {}),
        reactions=mm.get('reactions', {}),
    )


def _pair_contradiction(clip, face, pres, extra_clips=False):
    """Return a short reason string if `(clip, face)` contradicts presentation semantics, else None."""
    if not clip or not face:
        return None
    fam = face_family(face, pres)
    f_info = pres['faces'].get(face) or (pres['faces'].get(face[:-2]) if face.endswith('_b') else None) or {}
    inten = int(f_info.get('intensity', 0))
    if clip in OFFENSIVE_CLIPS and fam in ('fear', 'sad'):
        return f'{fam} face {face} during offensive {clip}'
    if clip in SONG_CLIPS and fam in ('sad', 'anger', 'fear', 'disgust'):
        return f'{fam} face {face} while singing ({clip})'
    if clip in ('sumo_shove', 'sumo_ready') and fam in ('shy', 'fear', 'sad') and face not in ('surprise', 'pursed'):
        return f'{fam} face {face} during active {clip}'
    if clip == 'rump_dance' and fam in ('sad', 'anger', 'fear', 'disgust'):
        return f'{fam} face {face} during joyful {clip}'
    if clip == 'droop' and fam == 'joy' and inten >= 2:
        return f'joy face {face} (i={inten}) on droop clip'
    if clip == 'cower' and fam == 'anger' and face in ('angry', 'angry_stare', 'snarl'):
        return f'anger face {face} on cower clip'
    if clip == 'look_around' and fam == 'joy' and inten >= 3:
        return f'strong joy {face} (i={inten}) on wary look_around'
    if clip == 'doze_off' and fam == 'fear' and face in ('afraid', 'horrified', 'dread'):
        return f'fear face {face} while dozing off'
    if extra_clips:
        if clip in ('joy_hop', 'joy_jump', 'proud', 'swagger_idle', 'play_bounce') and fam in ('sad', 'fear', 'disgust') and face not in ('teary_smile', 'brave_smile', 'surprise'):
            return f'{fam} face {face} on upbeat clip {clip}'
        if clip in ('sleep', 'sunbathe') and fam in ('anger', 'fear') and face not in ('grumpy_wake', 'sleep_teary'):
            return f'{fam} face {face} on restful clip {clip}'
        if clip in ('bereaved', 'hide_face', 'cold_stiff', 'water_struggle', 'labor') and fam == 'joy' and inten >= 2:
            return f'joy face {face} (i={inten}) on distressed clip {clip}'
        if clip == 'puff' and fam == 'joy' and inten >= 2:
            return f'joy face {face} on {clip}'
    return None


def check_moments(pres=None):
    """Static check over `moments.json`: broken face/row references and contradictory (clip, face) pairings."""
    pres = pres or presentation_data()
    moments = pres.get('moments', {})
    faces = pres.get('faces', {})
    issues = []

    def _row_exists(rid):
        if not rid:
            return True
        return rid in moments or rid.split('~', 1)[0] in moments

    for row_id, row in sorted(moments.items()):
        for step_idx, step in enumerate(row.get('steps', ())):
            clip = step.get('clip') or ''
            for _, face in step.get('faces', ()):
                if face and face not in faces and not (face.endswith('_b') and face[:-2] in faces):
                    issues.append(dict(row=row_id, step=step_idx, clip=clip, face=face,
                                       reason=f'unknown face {face!r} (not in presentation_fit.json)'))
                    continue
                why = _pair_contradiction(clip, face, pres, extra_clips=True)
                if why:
                    issues.append(dict(row=row_id, step=step_idx, clip=clip, face=face, reason=why))
    for table_name in ('behaviors', 'reactions'):
        for key, ref in sorted(pres.get(table_name, {}).items()):
            if isinstance(ref, str) and not _row_exists(ref):
                issues.append(dict(row=f'{table_name}.{key}', step=-1, clip='', face='',
                                   reason=f'missing moment row {ref!r}'))
    for perf_id, pdef in sorted(pres.get('performances', {}).items()):
        if not isinstance(pdef, dict):
            continue
        for branch in pdef.get('rows', ()):
            ref = branch.get('row') if isinstance(branch, dict) else None
            if ref and not _row_exists(ref):
                issues.append(dict(row=f'performances.{perf_id}', step=-1, clip='', face='',
                                   reason=f'missing moment row {ref!r}'))
    return issues


def face_family(face, pres):
    if not face:
        return None
    if face in pres['faces']:
        return pres['faces'][face].get('family')
    if face.endswith('_b') and face[:-2] in pres['faces']:
        return pres['faces'][face[:-2]].get('family')
    return None


def face_tags(face, pres):
    if not face:
        return ()
    if face in pres['faces']:
        return tuple(pres['faces'][face].get('tags', ()))
    if face.endswith('_b') and face[:-2] in pres['faces']:
        return tuple(pres['faces'][face[:-2]].get('tags', ()))
    return ()


def face_rung(face, pres):
    if not face:
        return 0.0
    if face in pres['rungs']:
        return float(pres['rungs'][face])
    if face.endswith('_b') and face[:-2] in pres['rungs']:
        return float(pres['rungs'][face[:-2]])
    return 0.0


def face_is_tearful(face, pres):
    if not face:
        return False
    tags = face_tags(face, pres)
    return bool(set(tags) & {'sorrow', 'grief', 'despair', 'pain'}) or any(
        w in face for w in ('teary', 'cry', 'wail', 'sob')
    ) and 'teary_smile' not in face


def nearest_call(frames):
    if not frames:
        return ''
    filtered = demo_digest.call_frames(frames)
    best = filtered[0] if filtered else frames[0]
    return best.removeprefix(demo_digest.JAVA)


def make_hit(rule, tick, actor, evidence, call_site='', win='', actor_label='', severity=None, extra=None, tier=None):
    meta = RULES[rule]
    hit = dict(
        rule=rule,
        severity=severity or meta['severity'],
        tier=tier or meta['tier'],
        win=win or '',
        tick=int(tick) if tick is not None else -1,
        actor=actor or '',
        actor_label=actor_label or '',
        evidence=list(evidence[:2]),
        call_site=call_site or '',
    )
    if extra:
        hit.update(extra)
    return hit


def _actor_labels(records):
    labels = {}
    for r in records:
        if r['k'] == 'pr' and r.get('u'):
            labels[r['u']] = f'{r.get("form") or r.get("species", "?")}/{r.get("stage", "?")}'
    return labels


def _short_uid(uid):
    return (uid or '-')[:8]


def _dist(a, b):
    return math.dist(a, b) if a is not None and b is not None else math.inf


def _parse_kv(msg, key):
    m = re.search(rf'\b{re.escape(key)}=([^\s,;)]+)', msg)
    return m[1] if m else None


def _parse_suppressed(msg):
    m = smoke_checks.SUPPRESSED.search(msg)
    return int(m[1]) if m else 0


def _index_actor_positions(samples):
    pos = defaultdict(list)
    for r in samples:
        p = r['state'].get('p')
        if p is not None:
            pos[r['u']].append((r['t'], p, r['state']))
    ticks = {u: [item[0] for item in items] for u, items in pos.items()}
    return pos, ticks


def _state_at(pos, ticks, uid, t):
    ts = ticks.get(uid)
    if not ts:
        return None
    i = bisect_right(ts, t) - 1
    return pos[uid][i] if i >= 0 else None


def _extract_face_timeline(records, samples):
    """Unified face timeline per actor: [(t, face, from_kind, id, want, call_site)]. Works in both light and dense traces."""
    by_actor = defaultdict(list)
    for r in records:
        u = r.get('u')
        if not u:
            continue
        if r['k'] == 'fs' and r.get('face'):
            by_actor[u].append((r['t'], r['face'], r.get('from', ''), r.get('id', ''), r.get('want'), ''))
        elif r['k'] == 'ch' and r.get('key') == 'behavior.expression' and r.get('b') and r['b'] != 'none':
            # Only add ch fallback when no fs row exists at the same tick.
            by_actor[u].append((r['t'], r['b'], 'ch', '', None, ''))
    # Deduplicate same tick preferring fs over ch.
    out = {}
    for u, rows in by_actor.items():
        rows.sort(key=lambda x: (x[0], 0 if x[2] != 'ch' else 1))
        dedup = []
        for item in rows:
            if dedup and dedup[-1][0] == item[0] and item[2] == 'ch':
                continue
            if dedup and dedup[-1][1] == item[1] and item[2] == 'ch':
                continue
            dedup.append(item)
        out[u] = dedup
    # In dense traces lacking fs rows for an actor, populate from st.face transitions.
    if samples:
        for u, rows in smoke_checks.actor_samples(samples).items():
            if u in out and any(x[2] != 'ch' for x in out[u]):
                continue
            last_face = None
            synth = []
            for r in rows:
                f = r['state'].get('face')
                if f and f != last_face:
                    synth.append((r['t'], f, 'st', '', None, ''))
                    last_face = f
            if synth:
                out[u] = synth
    return out


def _latest_face(face_tl, u, t):
    rows = face_tl.get(u)
    if not rows:
        return None
    best = None
    for item in rows:
        if item[0] > t:
            break
        best = item
    return best


def _extract_courses(records):
    """Per actor active emotion courses: [(t, verb, kind, stage, strength, length, about, call_site)]."""
    out = defaultdict(list)
    for r in records:
        if r['k'] != 'ev' or r.get('cat') != 'emotion':
            continue
        msg = r.get('msg', '')
        m = re.match(r'course (begun|renewed|stage|ended|resolved)\b(.*)', msg)
        if not m:
            continue
        verb, rest = m[1], m[2]
        kind = _parse_kv(rest, 'kind') or ''
        stage = _parse_kv(rest, 'stage') or ('onset' if verb == 'begun' else '')
        strength_s = _parse_kv(rest, 'strength')
        strength = float(strength_s) if strength_s and re.fullmatch(r'[\d.]+', strength_s) else 0.0
        length_s = _parse_kv(rest, 'length')
        length = int(length_s) if length_s and length_s.isdigit() else 0
        about = _parse_kv(rest, 'about')
        if about == 'null':
            about = None
        out[r['u']].append((r['t'], verb, kind, stage, strength, length, about, nearest_call(r.get('at'))))
    return out


def _course_at(courses, u, t):
    """Active course dict at tick t, or None."""
    active = None
    for ev_t, verb, kind, stage, strength, length, about, call_site in courses.get(u, ()):
        if ev_t > t:
            break
        if verb in ('ended', 'resolved'):
            if active is None or not kind or active['kind'] == kind:
                active = None
        else:
            if active and verb == 'stage' and active['kind'] == kind:
                active = dict(active, stage=stage or active['stage'])
            else:
                active = dict(start=ev_t, kind=kind, stage=stage or 'onset', strength=strength,
                              length=length, about=about, call_site=call_site)
    if active and active.get('length') and t > active['start'] + active['length'] + 40:
        return None
    return active


def _build_family_graph(records, samples):
    """Partnerships (symmetric sets), parents (child -> set of parents), children (parent -> set of children), newborn births."""
    partners = defaultdict(set)
    parents = defaultdict(set)
    children = defaultdict(set)
    born_at = {}
    for r in records:
        if r['k'] == 'ev' and r.get('cat') == 'family':
            msg = r.get('msg', '')
            if msg.startswith('partnership formed '):
                p = _parse_kv(msg, 'partner')
                if p and p != 'null' and r.get('u'):
                    partners[r['u']].add(p)
                    partners[p].add(r['u'])
            elif msg.startswith('born '):
                child = r.get('u')
                if child:
                    born_at[child] = r['t']
                for role in ('mother', 'father'):
                    par = _parse_kv(msg, role)
                    if par and par != 'null' and child:
                        parents[child].add(par)
                        children[par].add(child)
                mo, fa = _parse_kv(msg, 'mother'), _parse_kv(msg, 'father')
                if mo and fa and mo != 'null' and fa != 'null':
                    partners[mo].add(fa)
                    partners[fa].add(mo)
    for r in samples:
        u = r['u']
        st = r['state']
        partner = st.get('partner')
        if isinstance(partner, str) and partner:
            partners[u].add(partner)
            partners[partner].add(u)
        ps = st.get('parents')
        if isinstance(ps, dict):
            for par in ps.values():
                if par:
                    parents[u].add(par)
                    children[par].add(u)
        elif isinstance(ps, list):
            for par in ps:
                if par:
                    parents[u].add(par)
                    children[par].add(u)
    return partners, parents, children, born_at


def _kept_off_person(st_obj, min_alert=0.4):
    """Return `st.person` dict when the body actively perceives and shuns a person with high alert."""
    person = st_obj.get('person') if isinstance(st_obj, dict) else None
    if not isinstance(person, dict) or not person.get('perceived') or not person.get('id'):
        return None
    if str(person.get('att') or '').upper() != 'KEEP_OFF':
        return None
    alert = person.get('alert')
    if alert is not None and float(alert) < min_alert:
        return None
    return person


def _extract_people(records, samples):
    """Index `k=pl` person snapshots and detect whether this trace includes person/seen awareness."""
    pl_by_u = defaultdict(list)
    has_seen_field = False
    has_person_field = False
    for r in records:
        if r['k'] == 'pl' and r.get('u') and r.get('p') is not None:
            pl_by_u[r['u']].append((r['t'], r))
    for u in pl_by_u:
        pl_by_u[u].sort(key=lambda x: x[0])
    pl_ticks = {u: [item[0] for item in items] for u, items in pl_by_u.items()}
    for r in samples:
        st = r['state']
        if 'seen' in st:
            has_seen_field = True
        if 'person' in st:
            has_person_field = True
    return pl_by_u, pl_ticks, (bool(pl_by_u) or has_seen_field or has_person_field), has_seen_field, has_person_field


def _seen_at(st, target=None):
    """Set of person UUIDs perceived in this state snapshot (supports `st.seen` and future `st.person`)."""
    out = set()
    if not st:
        return out
    seen = st.get('seen')
    if isinstance(seen, list):
        out.update(x for x in seen if isinstance(x, str))
    person = st.get('person')
    if isinstance(person, dict) and person.get('perceived') and person.get('id'):
        out.add(person['id'])
    return out if target is None else ({target} if target in out else set())


def _person_near(pl_by_u, pl_ticks, actor_pos, t, max_dist=12.0, max_age=80, exclude_spectators=True):
    """Return `(person_uid, dist, pl_row)` for the closest tracked person near `actor_pos` around tick `t`."""
    if actor_pos is None or not pl_by_u:
        return None
    best = None
    for pu, rows in pl_by_u.items():
        ts = pl_ticks[pu]
        i = bisect_right(ts, t) - 1
        if i < 0:
            continue
        pt, row = rows[i]
        if t - pt > max_age:
            continue
        if exclude_spectators and row.get('spec'):
            continue
        d = _dist(actor_pos, row.get('p'))
        if d <= max_dist and (best is None or d < best[1]):
            best = (pu, d, row)
    return best


def _extract_speech(records, raw=''):
    """All queued/spoken speech events per actor: [(t, verb, event, reason, call_site)]."""
    out = defaultdict(list)
    for r in records:
        if r['k'] != 'ev' or not r.get('u'):
            continue
        cat, msg = r.get('cat', ''), r.get('msg', '')
        call = nearest_call(r.get('at'))
        if cat == 'arbiter' and msg.startswith('speech '):
            parts = msg.split()
            verb = parts[1] if len(parts) > 1 else ''
            ev = _parse_kv(msg, 'event') or ''
            reason = _parse_kv(msg, 'reason') or ''
            sup = _parse_suppressed(msg)
            if ev:
                out[r['u']].append((r['t'], verb, ev, reason, call, 1 + sup))
        elif cat == 'social' and (' sumo speech ' in msg or ' contest speech ' in msg):
            ev = _parse_kv(msg, 'event') or ''
            spoken = _parse_kv(msg, 'spoken')
            if ev and spoken == 'true':
                out[r['u']].append((r['t'], 'spoken', ev, 'social', call, 1))
    return out


def _extract_pfs(records):
    out = defaultdict(list)
    for r in records:
        if r['k'] == 'pf' and r.get('u'):
            out[r['u']].append(r)
    return out


def _active_pf_row(pfs, u, t, window=120):
    best = None
    for r in pfs.get(u, ()):
        if r['t'] > t:
            break
        if r.get('shown') is not False and t - r['t'] <= window:
            best = r
    return best


def _extract_strikes(records):
    """[(t, attacker, loss, stance, msg, call_site)] per victim."""
    out = defaultdict(list)
    for r in records:
        if r['k'] != 'ev' or not r.get('u'):
            continue
        cat, msg = r.get('cat', ''), r.get('msg', '')
        if cat == 'threat' and msg.startswith('struck '):
            loss_s = _parse_kv(msg, 'loss')
            loss = float(loss_s) if loss_s and re.fullmatch(r'[\d.]+', loss_s) else 0.0
            out[r['u']].append((r['t'], _parse_kv(msg, 'attacker'), loss, _parse_kv(msg, 'stance') or '', msg, nearest_call(r.get('at'))))
        elif cat == 'body' and msg.startswith('wound placed '):
            out[r['u']].append((r['t'], _parse_kv(msg, 'attacker'), 1.0, 'wound', msg, nearest_call(r.get('at'))))
    for u in out:
        out[u].sort(key=lambda x: x[0])
    return out


def _extract_sleep(records):
    """[(t, verb, reason, energy, msg, call_site)] per actor."""
    out = defaultdict(list)
    for r in records:
        if r['k'] == 'ev' and r.get('cat') == 'sleep' and r.get('u'):
            msg = r.get('msg', '')
            if msg.startswith('begin '):
                verb = 'begin'
            elif msg.startswith('stopped '):
                verb = 'stopped'
            elif msg.startswith('interrupted '):
                verb = 'interrupted'
            elif msg.startswith('woken by danger'):
                verb = 'woken_danger'
            elif msg.startswith('woken '):
                verb = 'woken'
            else:
                continue
            en_s = _parse_kv(msg, 'energy')
            en = float(en_s) if en_s and re.fullmatch(r'[\d.]+', en_s) else None
            out[r['u']].append((r['t'], verb, _parse_kv(msg, 'reason') or '', en, msg, nearest_call(r.get('at'))))
    return out


def _sleeping_at(sleep_evs, samples_by_u, u, t):
    """True/False if known sleeping at tick t."""
    rows = sleep_evs.get(u, ())
    state = None
    for ev_t, verb, *_ in rows:
        if ev_t > t:
            break
        state = verb == 'begin'
    if state is not None:
        return state
    return None


def _is_dead_at(deaths, u, t):
    return u in deaths and t >= deaths[u]


def _extract_deaths(records):
    deaths = {}
    for r in records:
        if (r['k'] == 'life' and r.get('out') == 'killed') or (
            r['k'] == 'ev' and r.get('cat') == 'body'
            and r.get('msg', '').startswith(('death settled into remains;', 'death settled without remains;'))
        ):
            u = r.get('u')
            if u:
                deaths[u] = min(deaths.get(u, r['t']), r['t'])
    return deaths


def _clip_allowed_by_row(row_id, clip, face, pres):
    if not row_id:
        return False
    base_id = row_id.split('~', 1)[0]
    pairs = pres['row_pairs'].get(row_id) or pres['row_pairs'].get(base_id) or set()
    return (clip, face) in pairs or (clip, face[:-2] if face.endswith('_b') else face) in pairs


def _clip_owns_face(clip, face, pres):
    owned = pres.get('clip_own_faces', {}).get(clip) or ()
    return face in owned or (face.endswith('_b') and face[:-2] in owned)


def _check_window(records, samples, raw, win, pres, dense=False, smoke_findings=()):
    hits = []
    labels = _actor_labels(records)
    if not records:
        return hits
    win_start = min(r['t'] for r in records)
    win_end = max(r['t'] for r in records)
    deaths = _extract_deaths(records)
    face_tl = _extract_face_timeline(records, samples)
    courses = _extract_courses(records)
    partners, parents, children, born_at = _build_family_graph(records, samples)
    speech = _extract_speech(records, raw)
    pfs = _extract_pfs(records)
    strikes = _extract_strikes(records)
    sleep_evs = _extract_sleep(records)
    pos, pos_ticks = _index_actor_positions(samples)
    pl_by_u, pl_ticks, has_person_trace, has_seen_field, has_person_field = _extract_people(records, samples)
    profiles = {r['u']: r for r in records if r['k'] == 'pr' and r.get('u')}
    s_by_u = smoke_checks.actor_samples(samples)

    # Pre-index events per actor for quick proximity/cause lookup.
    evs_by_u = defaultdict(list)
    all_evs = []
    for r in records:
        if r['k'] == 'ev':
            all_evs.append(r)
            if r.get('u'):
                evs_by_u[r['u']].append(r)
    ev_ticks_u = {u: [r['t'] for r in rows] for u, rows in evs_by_u.items()}

    # Pre-index player perceived events per actor (and about UUIDs).
    player_seen = defaultdict(list)
    for r in all_evs:
        u = r.get('u')
        if not u:
            continue
        msg = r.get('msg', '')
        if PLAYER_PERCEIVED_RE.search(msg):
            about = (_parse_kv(msg, 'walker') or _parse_kv(msg, 'attacker') or _parse_kv(msg, 'about'))
            player_seen[u].append((r['t'], about, msg[:90], nearest_call(r.get('at'))))
        elif r.get('cat') == 'emotion' and 'course ' in msg:
            about = _parse_kv(msg, 'about')
            if about and about != 'null':
                # Record course about-target only when it reflects a real human/attacker threat, not mere tick renewal.
                pass

    # Track clips per actor (for ungrounded_puff_word, clip_bounce, supine_drift).
    clips_by_u = defaultdict(list)
    for r in records:
        u = r.get('u')
        if not u:
            continue
        if r['k'] == 'ev' and r.get('cat') == 'action' and r.get('msg', '').startswith('start id='):
            cid = _parse_kv(r['msg'], 'id')
            if cid:
                clips_by_u[u].append((r['t'], cid, _parse_kv(r['msg'], 'owner') or '', nearest_call(r.get('at'))))
        elif r['k'] == 'ev' and r.get('cat') == 'family' and r.get('msg', '').startswith('birth presentation '):
            cid = _parse_kv(r['msg'], 'clip')
            if cid:
                clips_by_u[u].append((r['t'], cid, 'birth', nearest_call(r.get('at'))))
        elif r['k'] == 'ch' and r.get('key') == 'behavior.animation' and r.get('b') and r['b'] != 'none':
            clips_by_u[u].append((r['t'], r['b'], 'ch', ''))

    # Pre-index carrion mode starts per actor.
    carrion_starts = defaultdict(list)
    for r in all_evs:
        if r.get('cat') == 'cannibal' and 'started mode=CARRION' in r.get('msg', '') and r.get('u'):
            carrion_starts[r['u']].append((r['t'], r.get('msg', ''), nearest_call(r.get('at'))))

    # Pre-index strong-moment intervals (contest, struck, dying, labor, reunion, grief/terror peak).
    strong_ticks = defaultdict(list)
    for r in all_evs:
        u = r.get('u')
        if not u:
            continue
        cat, msg = r.get('cat', ''), r.get('msg', '')
        if (cat == 'threat' and msg.startswith('struck ')
                or cat == 'family' and ('birth delivery' in msg or 'reunion' in msg or 'pile_' in msg)
                or cat == 'body' and ('dying' in msg or 'death settled' in msg or 'wound placed' in msg)):
            strong_ticks[u].append((r['t'], f'{cat}: {msg[:60]}'))

    # Dedup helper inside this window.
    seen_hits = set()

    def add(rule, tick, u, ev_pair, call='', sev=None, extra=None, dedup_bucket=None, tier=None):
        bucket = (rule, u, dedup_bucket if dedup_bucket is not None else (tick // 200 if tick is not None else 0))
        if bucket in seen_hits:
            return
        seen_hits.add(bucket)
        hits.append(make_hit(rule, tick, u, ev_pair, call, win, labels.get(u, ''), sev, extra, tier=tier))

    # --- 1. face_clip_mismatch ---
    for r in all_evs:
        if r.get('cat') == 'presentation':
            msg = r.get('msg', '')
            m = re.match(r'fit reason=clip rule=\S+ face=(\S+) clip=(\S+) fit=(\S+) family=(\S+) intensity=(\d+)', msg)
            if m:
                face, clip, fit, fam, inten = m[1], m[2], m[3], m[4], int(m[5])
                u, t = r['u'], r['t']
                pf = _active_pf_row(pfs, u, t, window=100)
                if _clip_owns_face(clip, face, pres) or (pf and _clip_allowed_by_row(pf.get('row'), clip, face, pres)):
                    continue
                # Filter out intentional/benign combinations so precision stays high:
                # - mild neutral/task/body faces on confront/look/droop/affection are handled by transitions
                # - crying/wronged during retreat/push-out (`sumo_push_out`) is judged by wrong_occasion_line
                # - doze_off right after waking scared is a sleep_danger_anomaly symptom, not clip-face authorship
                bad = False
                reason = ''
                if clip in OFFENSIVE_CLIPS and fam in ('fear', 'sad'):
                    bad, reason = True, f'{fam} face {face} during offensive {clip}'
                elif clip in SONG_CLIPS and fam in ('sad', 'anger', 'fear', 'disgust'):
                    bad, reason = True, f'{fam} face {face} while singing ({clip})'
                elif clip in ('sumo_shove', 'sumo_ready') and fam in ('shy', 'fear', 'sad') and face not in ('surprise', 'pursed'):
                    bad, reason = True, f'{fam} face {face} during active {clip}'
                elif clip == 'rump_dance' and fam in ('sad', 'anger', 'fear', 'disgust'):
                    bad, reason = True, f'{fam} face {face} during joyful {clip}'
                elif clip == 'droop' and fam == 'joy' and inten >= 2:
                    bad, reason = True, f'joy face {face} (i={inten}) on droop clip'
                elif clip == 'puff' and profiles.get(u, {}).get('species') in ('remilia', 'flandre'):
                    bad, reason = True, f'predator species puffing ({clip})'
                elif clip == 'cower' and fam == 'anger' and face in ('angry', 'angry_stare', 'snarl'):
                    bad, reason = True, f'anger face {face} on cower clip'
                elif clip == 'look_around' and fam == 'joy' and inten >= 3:
                    bad, reason = True, f'strong joy {face} (i={inten}) on wary look_around'
                elif clip == 'doze_off' and fam == 'fear' and face in ('afraid', 'horrified', 'dread'):
                    bad, reason = True, f'fear face {face} while dozing off'
                if bad:
                    add('face_clip_mismatch', t, u,
                        [f'face={face} ({fam}, i={inten}) over clip={clip} (fit={fit})',
                         f'no authoring pf row pairs ({clip}, {face})'],
                        nearest_call(r.get('at')), dedup_bucket=(clip, face, t // 200))

    # Also catch offensive lunge_ram/bite starts while wearing fear/sad face (covers MD38 even without fit log).
    for u, clist in clips_by_u.items():
        for t, cid, owner, call in clist:
            if cid not in OFFENSIVE_CLIPS:
                continue
            fl = _latest_face(face_tl, u, t + 2)
            # Check face during the offensive action [t, t+15] (not just stale tick before).
            sample_faces = [x for x in face_tl.get(u, ()) if t <= x[0] <= t + 15]
            if not sample_faces and fl and t - fl[0] <= 120:
                sample_faces = [fl]
            for ft, face, fsrc, fid, *_ in sample_faces:
                fam = face_family(face, pres)
                if fam in ('fear', 'sad') and face not in ('surprise', 'impact_teary'):
                    pf = _active_pf_row(pfs, u, ft, window=100)
                    if _clip_owns_face(cid, face, pres) or (pf and _clip_allowed_by_row(pf.get('row'), cid, face, pres)):
                        continue
                    add('face_clip_mismatch', t, u,
                        [f'offensive {cid} (owner={owner}) at t={t} with {fam} face={face} (from {fsrc}:{fid})',
                         f'attacker shows fear/sad while lunging/biting'],
                        call, dedup_bucket=(cid, face, t // 200))
                    break

    # Smile during dying_last_words / kin_died / grief.peak / terror.peak, and unscoped bully face / predator puff.
    for u, frows in face_tl.items():
        species = profiles.get(u, {}).get('species', '')
        form = profiles.get(u, {}).get('form', '')
        for ft, face, fsrc, fid, *_ in frows:
            fam = face_family(face, pres)
            if 'bully' in face and form not in ('reimu_deibu', 'reimu_wasa_deibu'):
                add('face_clip_mismatch', ft, u,
                    [f'exclusive bully face={face} shown on form={form or species}',
                     f'source={fsrc}:{fid}'], '', dedup_bucket=('bully', face))
            if fam == 'joy' and face_rung(face, pres) >= 0.5:
                course = _course_at(courses, u, ft)
                if course and course['kind'] in ('grief', 'parting', 'terror') and course['stage'] in ('onset', 'peak'):
                    if fsrc != 'row' or not any(k in fid for k in ('brave', 'tearful', 'reliev')):
                        add('face_clip_mismatch', ft, u,
                            [f'joy face={face} (from {fsrc}:{fid}) during {course["kind"]}.{course["stage"]}',
                             f'course started at t={course["start"]} (strength={course["strength"]})'],
                            course['call_site'], dedup_bucket=('joy_in_course', course['kind'], ft // 200))
            if face in ('pin_cry', 'blank_cry') and fsrc != 'course':
                course = _course_at(courses, u, ft)
                if not (course and course['kind'] == 'grief'):
                    # Check if a fresh hit happened without grief/loss — E9 gray pupils only for mental breakdown.
                    recent_hit = next((s for s in strikes.get(u, ()) if 0 <= ft - s[0] <= 100), None)
                    recent_dying = any(r['t'] <= ft <= r['t'] + 100 and 'dying' in r.get('msg', '') for r in evs_by_u.get(u, ()))
                    if recent_hit and not recent_dying:
                        add('face_clip_mismatch', ft, u,
                            [f'gray-pupil/breakdown face={face} (from {fsrc}:{fid}) after plain blow at t={recent_hit[0]}',
                             f'loss={recent_hit[2]} stance={recent_hit[3]} (no grief/loss course)'],
                            recent_hit[5], sev='med', dedup_bucket=('e9', face, ft // 200))

    # --- 2. false_speech_claim ---
    # Track total known living children per parent (living = born or traced, not dead before t).
    for u, srows in speech.items():
        for st, verb, ev, reason, call, count in srows:
            if verb not in ('queued', 'spoken'):
                continue
            # 2a. "has it gone?" (shaken_check) while speaker still perceives the threat/player
            if ev == 'shaken_check':
                course = _course_at(courses, u, st)
                about = course['about'] if course else None
                st_now = _state_at(pos, pos_ticks, u, st)
                fresh_sense = bool(st_now and st - st_now[0] <= 40 and (has_seen_field or has_person_field))
                lo_seen = st_now[0] if fresh_sense else st - 200
                recent = [p for p in player_seen.get(u, ()) if lo_seen <= p[0] <= st + 40
                          and 'event=shaken_check' not in p[2]
                          and (about is None or p[1] is None or p[1] == about)]
                # Also check `st.seen` / `st.person` and recent strike by same attacker (when no fresh perception snapshot supersedes it).
                seen_now = _seen_at(st_now[2]) if st_now and st - st_now[0] <= 40 else set()
                seen_match = bool(seen_now and (about is None or about in seen_now))
                near_pl = _person_near(pl_by_u, pl_ticks, st_now[1] if st_now else None, st, max_dist=10.0) if (st_now and not has_seen_field) else None
                recent_strike = [s for s in strikes.get(u, ()) if lo_seen <= s[0] <= st
                                 and (about is None or s[1] == about)]
                if recent:
                    pt, pabout, pmsg, pcall = recent[-1]
                    add('false_speech_claim', st, u,
                        [f'speaks shaken_check ("has it gone?") at t={st} (about={_short_uid(about)})',
                         f'perceived threat/human at t={pt}: {pmsg}'],
                        call or pcall, dedup_bucket=('gone', st // 200))
                elif seen_match:
                    who = about if (about and about in seen_now) else sorted(seen_now)[0]
                    pobj = st_now[2].get('person') if st_now else None
                    att_note = f' (person.att={pobj.get("att")})' if isinstance(pobj, dict) and pobj.get('id') == who and pobj.get('perceived') else ''
                    add('false_speech_claim', st, u,
                        [f'speaks shaken_check ("has it gone?") at t={st} (about={_short_uid(about)})',
                         f'still perceives person {_short_uid(who)}{att_note} in st.seen/st.person at t={st_now[0]}'],
                        call, dedup_bucket=('gone', st // 200))
                elif near_pl and (about is None or near_pl[0] == about):
                    add('false_speech_claim', st, u,
                        [f'speaks shaken_check ("has it gone?") at t={st} (about={_short_uid(about)})',
                         f'person {_short_uid(near_pl[0])} still only {near_pl[1]:.1f}m away at t={near_pl[2]["t"]}'],
                        call, dedup_bucket=('gone', st // 200))
                elif recent_strike:
                    rt, ratt, _, _, rmsg, rcall = recent_strike[-1]
                    add('false_speech_claim', st, u,
                        [f'speaks shaken_check ("has it gone?") at t={st} (about={_short_uid(about)})',
                         f'struck by {_short_uid(ratt)} only {st - rt}t earlier at t={rt}'],
                        call or rcall, dedup_bucket=('gone', st // 200))
            # 2b. count_children_<N> exceeding actual living children
            cm = re.fullmatch(r'count_children_(\d+)', ev)
            if cm:
                claimed = int(cm[1])
                living = {c for c in children.get(u, ()) if not _is_dead_at(deaths, c, st)}
                if claimed > len(living):
                    add('false_speech_claim', st, u,
                        [f'speaks {ev} claiming {claimed} children at t={st}',
                         f'only {len(living)} living child(ren) traced for parent {_short_uid(u)}'],
                        call, dedup_bucket=('count', ev, st // 200))
            # 2c. thanks without prior gift/help/meal/care/pet/forgive
            if ev in THANKS_EVENTS:
                prior = [r for r in evs_by_u.get(u, ()) if 0 <= st - r['t'] <= 120
                         and GIFT_EVIDENCE_RE.search(r.get('msg', ''))]
                prior_pf = [p for p in pfs.get(u, ()) if 0 <= st - p['t'] <= 120
                            and any(k in p.get('sem', '') for k in ('thank', 'gift', 'fed', 'treat', 'gentle', 'forgiv', 'request'))]
                if not prior and not prior_pf:
                    add('false_speech_claim', st, u,
                        [f'speaks {ev} at t={st} with no prior gift/meal/care/help event in 120t',
                         f'preceding pf/ev window has no receipt for {_short_uid(u)}'],
                        call, dedup_bucket=('thanks', ev, st // 200))

    # --- 3. wrong_occasion_line ---
    for u, srows in speech.items():
        for st, verb, ev, reason, call, count in srows:
            if verb not in ('queued', 'spoken'):
                continue
            # 3a. BD37: ordinary stench line emitted right after entering carrion feeding
            if ev == 'stench':
                carr = next((c for c in reversed(carrion_starts.get(u, ())) if 0 <= st - c[0] <= 200), None)
                if carr:
                    add('wrong_occasion_line', st, u,
                        [f'speaks ordinary stench line at t={st} during active CARRION feeding',
                         f'started mode=CARRION at t={carr[0]}: {carr[1][:85]}'],
                        call or carr[2], dedup_bucket=('carrion_stench', st // 200))
            # 3b. S3: everyday small talk during strong moment
            if ev in EVERYDAY_EVENTS:
                course = _course_at(courses, u, st)
                in_strong_course = course and course['kind'] in ('terror', 'grief', 'parting') and course['stage'] in ('onset', 'peak')
                near_strong = next((x for x in reversed(strong_ticks.get(u, ())) if 0 <= st - x[0] <= 100), None)
                if in_strong_course or near_strong:
                    why = f'{course["kind"]}.{course["stage"]} course' if in_strong_course else near_strong[1]
                    add('wrong_occasion_line', st, u,
                        [f'speaks everyday line {ev} at t={st} during strong moment',
                         f'active context: {why}'],
                        call, sev='med', dedup_bucket=('everyday_strong', ev, st // 200))

    # Contest loser/winner face & occasion check (FM30 / T6)
    for r in all_evs:
        if r.get('cat') == 'social' and r.get('msg', '').startswith('contest beat='):
            msg = r['msg']
            beat = _parse_kv(msg, 'beat')
            role = _parse_kv(msg, 'role')
            face = _parse_kv(msg, 'face')
            line = _parse_kv(msg, 'line')
            u, t = r['u'], r['t']
            if beat == 'sumo_push_out' and role == 'loser' and face == 'angry':
                add('wrong_occasion_line', t, u,
                    [f'contest loser pushed out with generic angry face (beat={beat} line={line})',
                     f'msg: {msg[:90]}'],
                    nearest_call(r.get('at')), sev='med', dedup_bucket=('loser_angry', t // 200))
            elif role == 'winner' and face_family(face, pres) in ('fear', 'sad'):
                add('wrong_occasion_line', t, u,
                    [f'contest winner shows {face_family(face, pres)} face={face} (beat={beat} line={line})',
                     f'winner must not look frightened/defeated'],
                    nearest_call(r.get('at')), sev='high', dedup_bucket=('winner_fear', t // 200))

    # --- 4. sleep_danger_anomaly ---
    for u, rows in sleep_evs.items():
        last_stop = None
        for t, verb, reason, en, msg, call in rows:
            if verb in ('stopped', 'interrupted', 'woken', 'woken_danger'):
                last_stop = (t, verb, reason, en)
            if verb == 'begin':
                course = _course_at(courses, u, t)
                recent_strike = next((s for s in reversed(strikes.get(u, ())) if 0 <= t - s[0] <= 600), None)
                recent_woken = last_stop if last_stop and last_stop[1] == 'woken_danger' and 0 <= t - last_stop[0] <= 600 else None
                st_now = _state_at(pos, pos_ticks, u, t)
                kept_off = _kept_off_person(st_now[2], min_alert=0.5) if st_now else None
                if course and course['kind'] in ('terror', 'grief', 'rage') and course['stage'] in ('onset', 'peak', 'easing'):
                    # Exhaustion sleep (energy < 30) deep into a long grief course (>60s) is natural, not a danger bounce.
                    exhaustion_grief = (course['kind'] == 'grief' and course['stage'] == 'easing'
                                        and en is not None and en < 30.0 and t - course['start'] >= 1200)
                    if not exhaustion_grief:
                        add('sleep_danger_anomaly', t, u,
                            [f'falls asleep at t={t} while {course["kind"]}.{course["stage"]} course is active (energy={en})',
                             f'course started t={course["start"]} length={course["length"]}'],
                            call or course['call_site'], dedup_bucket=('resleep_course', t // 400))
                elif recent_strike or recent_woken:
                    why = (f'struck {t - recent_strike[0]}t ago at t={recent_strike[0]}' if recent_strike
                           else f'woken by danger {t - recent_woken[0]}t ago at t={recent_woken[0]}')
                    add('sleep_danger_anomaly', t, u,
                        [f'falls asleep at t={t} shortly after danger ({why})',
                         f'sleep begin energy={en} msg={msg[:80]}'],
                        call, dedup_bucket=('resleep_danger', t // 400))
                elif kept_off:
                    add('sleep_danger_anomaly', t, u,
                        [f'falls asleep at t={t} while perceiving shunned person {_short_uid(kept_off["id"])} (att=KEEP_OFF alert={kept_off.get("alert")})',
                         f'sleep begin energy={en} msg={msg[:80]}'],
                        call, dedup_bucket=('resleep_person', kept_off['id'], t // 400))
                elif last_stop and last_stop[1] == 'stopped' and 0 <= t - last_stop[0] <= 80 and en is not None and en >= 95:
                    add('sleep_danger_anomaly', t, u,
                        [f'sleep bounce: woke at t={last_stop[0]} (energy={last_stop[3]}) and re-slept {t - last_stop[0]}t later (energy={en})',
                         f'msg={msg[:90]}'],
                        call, sev='med', dedup_bucket=('sleep_bounce', t // 400))
            elif verb == 'woken_danger' and reason == 'damage':
                # Check for wake-daze face before jumping to an assertive/angry/happy face.
                after_faces = [x for x in face_tl.get(u, ()) if t < x[0] <= t + 60]
                saw_daze = False
                for ft, face, fsrc, fid, *_ in after_faces:
                    if face in WAKE_DAZE_FACES or face_family(face, pres) == 'fear' and face not in ('afraid',):
                        saw_daze = True
                        break
                    if face == 'impact_teary':
                        continue
                    if face in AWAKE_ASSERTIVE_FACES and not saw_daze:
                        add('sleep_danger_anomaly', ft, u,
                            [f'woken by damage at t={t}, jumped straight to {face} ({fsrc}:{fid}) at t={ft} (+{ft - t}t)',
                             f'no daze/confused/groggy face shown first'],
                            call, dedup_bucket=('no_daze', t))
                        break

    # Slept through a blow: strike while sleeping with no woken/interrupted event within 2 ticks.
    for u, srows in strikes.items():
        for t, att, loss, stance, msg, call in srows:
            if stance == 'wound' and loss <= 0:
                continue
            was_sleeping = _sleeping_at(sleep_evs, s_by_u, u, t - 1)
            if was_sleeping is True:
                woke = any(et >= t - 1 and et <= t + 2 and v in ('woken_danger', 'woken', 'interrupted', 'stopped')
                           for et, v, *_ in sleep_evs.get(u, ()))
                if not woke:
                    add('sleep_danger_anomaly', t, u,
                        [f'struck at t={t} (loss={loss}, att={_short_uid(att)}) while sleeping',
                         f'no wake/interrupt sleep event within 2 ticks'],
                        call, dedup_bucket=('slept_through', t // 100))

    # --- 5. bad_context_bout_or_leisure ---
    for r in all_evs:
        cat, msg, u, t = r.get('cat', ''), r.get('msg', ''), r.get('u'), r['t']
        if not u:
            continue
        is_bout = (cat == 'social' and msg.startswith('bout reserved ')) or (
            cat == 'bout' and 'drive evaluated' in msg and 'to=bout:sumo' in msg)
        is_leisure = cat == 'daily' and msg.startswith('session reserved ')
        if is_bout:
            kind = _parse_kv(msg, 'kind') or ('SUMO' if 'to=bout:sumo' in msg else '')
            peer = _parse_kv(msg, 'peer')
            if not peer and 'to=bout:sumo@' in msg:
                peer = msg.split('to=bout:sumo@', 1)[1].split()[0]
            if kind == 'SUMO' and peer and peer in partners.get(u, ()):
                add('bad_context_bout_or_leisure', t, u,
                    [f'mates entered SUMO play bout at t={t} ({_short_uid(u)} vs partner {_short_uid(peer)})',
                     f'msg: {msg[:90]}'],
                    nearest_call(r.get('at')), dedup_bucket=('mate_sumo', tuple(sorted((u, peer))), t // 400))
            if kind == 'SUMO':
                course = _course_at(courses, u, t)
                recent_hit = next((s for s in reversed(strikes.get(u, ())) if 0 <= t - s[0] <= 200), None)
                recent_birth = any(0 <= t - bt <= 600 for child, bt in born_at.items() if u in parents.get(child, ()))
                st_now = _state_at(pos, pos_ticks, u, t)
                hp = st_now[2].get('hp') if st_now else None
                kept_off = _kept_off_person(st_now[2], min_alert=0.4) if st_now else None
                if course and course['kind'] in ('terror', 'grief', 'parting', 'rage') and course['stage'] in ('onset', 'peak', 'easing'):
                    add('bad_context_bout_or_leisure', t, u,
                        [f'entered SUMO bout at t={t} while {course["kind"]}.{course["stage"]} course active',
                         f'course started t={course["start"]} length={course["length"]}'],
                        nearest_call(r.get('at')), dedup_bucket=('distressed_sumo', t // 300))
                elif recent_hit or recent_birth or (hp is not None and hp <= 2.0):
                    why = (f'struck at t={recent_hit[0]}' if recent_hit
                           else 'newborn/postpartum within 600t' if recent_birth
                           else f'dying hp={hp}')
                    add('bad_context_bout_or_leisure', t, u,
                        [f'entered SUMO bout at t={t} while {why}',
                         f'msg: {msg[:90]}'],
                        nearest_call(r.get('at')), dedup_bucket=('bad_sumo', t // 300))
                elif kept_off:
                    add('bad_context_bout_or_leisure', t, u,
                        [f'entered SUMO bout at t={t} while perceiving shunned person {_short_uid(kept_off["id"])} (att=KEEP_OFF alert={kept_off.get("alert")})',
                         f'msg: {msg[:90]}'],
                        nearest_call(r.get('at')), dedup_bucket=('person_sumo', kept_off['id'], t // 300))
        elif is_leisure:
            lkind = _parse_kv(msg, 'kind') or ''
            if lkind in NON_PRECIP_LEISURE:
                course = _course_at(courses, u, t)
                recent_hit = next((s for s in reversed(strikes.get(u, ())) if 0 <= t - s[0] <= 200), None)
                st_now = _state_at(pos, pos_ticks, u, t)
                hp = st_now[2].get('hp') if st_now else None
                kept_off = _kept_off_person(st_now[2], min_alert=0.4) if st_now else None
                if (course and course['kind'] in ('terror', 'grief', 'parting') and course['stage'] in ('onset', 'peak')) or (hp is not None and hp <= 2.0):
                    why = f'{course["kind"]}.{course["stage"]} course' if course else f'dying hp={hp}'
                    add('bad_context_bout_or_leisure', t, u,
                        [f'started leisure kind={lkind} at t={t} while {why}',
                         f'msg: {msg[:90]}'],
                        nearest_call(r.get('at')), dedup_bucket=('distressed_leisure', lkind, t // 300))
                elif recent_hit and lkind in ('SING', 'DANCE', 'PLAY'):
                    add('bad_context_bout_or_leisure', t, u,
                        [f'started leisure kind={lkind} at t={t} only {t - recent_hit[0]}t after being struck',
                         f'strike at t={recent_hit[0]} loss={recent_hit[2]}'],
                        nearest_call(r.get('at')), dedup_bucket=('hurt_leisure', lkind, t // 300))
                elif kept_off:
                    add('bad_context_bout_or_leisure', t, u,
                        [f'started leisure kind={lkind} at t={t} while perceiving shunned person {_short_uid(kept_off["id"])} (att=KEEP_OFF alert={kept_off.get("alert")})',
                         f'msg: {msg[:90]}'],
                        nearest_call(r.get('at')), dedup_bucket=('person_leisure', lkind, kept_off['id'], t // 300))

    # --- 6. unreacted_strong_event & strong_reaction_no_cause (hint) ---
    def _has_reaction(u, t0, t1):
        if any(t0 <= ft <= t1 for ft, *_ in face_tl.get(u, ())):
            return True
        if any(t0 <= p['t'] <= t1 for p in pfs.get(u, ())):
            return True
        if any(t0 <= s[0] <= t1 and s[1] in ('queued', 'spoken') for s in speech.get(u, ())):
            return True
        ts = ev_ticks_u.get(u, ())
        for r in evs_by_u.get(u, ())[bisect_left(ts, t0):bisect_right(ts, t1)]:
            if r.get('cat') in ('emotion', 'threat') and not r.get('msg', '').startswith('struck '):
                return True
        return False

    for u, srows in strikes.items():
        for t, att, loss, stance, msg, call in srows:
            if _is_dead_at(deaths, u, t + 5):
                continue
            if stance == 'wound' and loss <= 0:
                continue
            if _sleeping_at(sleep_evs, s_by_u, u, t - 1) is True:
                continue  # handled by sleep_danger_anomaly
            if not _has_reaction(u, t, t + 60):
                add('unreacted_strong_event', t, u,
                    [f'actor struck at t={t} (loss={loss}, att={_short_uid(att)})',
                     f'no face, pf, emotion, threat or speech reaction in [t, t+60]'],
                    call, dedup_bucket=('unreacted_strike', t // 100))

    # Kin struck nearby (within 8 blocks) while parent/partner is awake and alive.
    for victim, srows in strikes.items():
        kin = set(partners.get(victim, ())) | set(parents.get(victim, ()))
        if not kin:
            continue
        for t, att, loss, stance, msg, call in srows:
            if loss <= 0 or stance == 'wound':
                continue
            vp = _state_at(pos, pos_ticks, victim, t)
            if not vp:
                continue
            for member in kin:
                if member == att or _is_dead_at(deaths, member, t + 5):
                    continue
                if _sleeping_at(sleep_evs, s_by_u, member, t) is True:
                    continue
                mp = _state_at(pos, pos_ticks, member, t)
                if mp and _dist(mp[1], vp[1]) <= 8.0 and not _has_reaction(member, t, t + 60):
                    add('unreacted_strong_event', t, member,
                        [f'kin {_short_uid(victim)} struck at t={t} ({_dist(mp[1], vp[1]):.1f}m away)',
                         f'no reaction (fs/pf/emotion/threat/speech) in 60t'],
                        call, sev='med', dedup_bucket=('unreacted_kin', victim, t // 200))

    # strong_reaction_no_cause (rule when person/seen trace is present, else hint on legacy logs)
    for u, crows in courses.items():
        for t, verb, kind, stage, strength, length, about, call in crows:
            if verb != 'begun' or kind not in ('terror', 'grief', 'rage') or strength < 0.4:
                continue
            if t < win_start + 40:
                continue
            if about and about != 'null':
                continue
            # Look for any cause event on u or any kin in [t-200, t+5].
            found_cause = False
            check_us = {u} | set(partners.get(u, ())) | set(parents.get(u, ())) | set(children.get(u, ()))
            for cu in check_us:
                ts = ev_ticks_u.get(cu, ())
                for r in evs_by_u.get(cu, ())[bisect_left(ts, t - 200):bisect_right(ts, t + 5)]:
                    if r.get('cat') == 'emotion':
                        continue
                    if r.get('cat') in CAUSE_CATS and CAUSE_MSG_RE.search(r.get('msg', '')):
                        found_cause = True
                        break
                if found_cause:
                    break
            if not found_cause and has_person_trace:
                # Check whether the actor perceived any person (or stood near one when `seen` is absent) in [t-200, t+5].
                for st_t, st_p, st_obj in pos.get(u, ()):
                    if t - 200 <= st_t <= t + 5:
                        if _seen_at(st_obj):
                            found_cause = True
                            break
                        if not has_seen_field and _person_near(pl_by_u, pl_ticks, st_p, st_t, max_dist=16.0):
                            found_cause = True
                            break
            if not found_cause:
                add('strong_reaction_no_cause', t, u,
                    [f'course begun kind={kind} strength={strength} at t={t} (about=null)',
                     f'no logged cause event or perceived person on actor/kin in [t-200, t+5]'],
                    call, sev='med' if has_person_trace else 'hint',
                    tier='rule' if has_person_trace else 'hint',
                    dedup_bucket=('no_cause', kind, t // 400))

    # --- 6b. pregnant_kin_abandoned ---
    for victim, srows in strikes.items():
        if not srows:
            continue
        kin = set(partners.get(victim, ())) | set(parents.get(victim, ())) | {
            ch for ch in children.get(victim, ())
            if (cs := _state_at(pos, pos_ticks, ch, srows[0][0])) and cs[2].get('stage') == 'adult'
        }
        if not kin:
            continue
        for t, att, loss, stance, msg, call in srows:
            if loss <= 0 or stance == 'wound' or _is_dead_at(deaths, victim, t + 5):
                continue
            vst = _state_at(pos, pos_ticks, victim, t)
            if not vst or not (vst[2].get('preg') or vst[2].get('lab')):
                continue
            state_name = 'labour' if vst[2].get('lab') else 'pregnant'
            for member in kin:
                if member == att or _is_dead_at(deaths, member, t + 5):
                    continue
                if _sleeping_at(sleep_evs, s_by_u, member, t) is True:
                    continue
                mp0 = _state_at(pos, pos_ticks, member, t)
                if not mp0 or _dist(mp0[1], vst[1]) > 12.0:
                    continue
                mp1 = _state_at(pos, pos_ticks, member, min(t + 200, win_end))
                vp1 = _state_at(pos, pos_ticks, victim, min(t + 200, win_end))
                fled_far = bool(mp1 and vp1 and _dist(mp1[1], vp1[1]) > 10.0)
                defended = any(
                    t - 10 <= er['t'] <= t + 200
                    and re.search(r'protect|sacrifice|defend|stand|comfort|kin_comfort|kin_stand|attack', er.get('msg', ''))
                    for er in evs_by_u.get(member, ())
                )
                if fled_far and not defended:
                    add('pregnant_kin_abandoned', t, member,
                        [f'{state_name} kin {_short_uid(victim)} struck at t={t} (loss={loss})',
                         f'{_short_uid(member)} ended {_dist(mp1[1], vp1[1]):.1f}m away with no protect/defend/comfort in 200t'],
                        call, dedup_bucket=('preg_abandoned', victim, t // 300))

    # Track assigned pet owners from both `st.owner` and `ev` rows (`owner=<uuid>`) so pets calmly beside their own owner
    # are not falsely flagged as ignoring a stranger (PersonAwareness.java:25,101 excludes a pet's owner).
    owners_of = defaultdict(set)
    for u, rows in pos.items():
        for _, _, st_obj in rows:
            ow = st_obj.get('owner')
            if ow:
                owners_of[u].add(ow)
    for r in all_evs:
        if r.get('u') and r.get('cat') in ('lesson', 'command', 'pet', 'owner'):
            ow = _parse_kv(r.get('msg', ''), 'owner')
            if ow and ow != 'none' and ow != 'null':
                owners_of[r['u']].add(ow)

    # --- 6c. no_reaction_to_person & sleeping_through_person (requires k=pl trace) ---
    if pl_by_u:
        # Pre-compute rushing persons (moved >= 1.5m within <= 20t).
        person_active = defaultdict(list)
        for pu, prows in pl_by_u.items():
            for i, (pt, prow) in enumerate(prows):
                if prow.get('spec'):
                    continue
                if prow.get('swing') or prow.get('use'):
                    person_active[pu].append((pt, 'swing' if prow.get('swing') else 'use', prow.get('p')))
                    continue
                if i > 0:
                    prev_t, prev_row = prows[i - 1]
                    if 0 < pt - prev_t <= 20 and _dist(prev_row.get('p'), prow.get('p')) >= 1.5:
                        person_active[pu].append((pt, 'rush', prow.get('p')))
        for u, urows in pos.items():
            if not urows or (u in s_by_u and smoke_checks.is_prop(s_by_u[u][0]['state'])):
                continue
            # Sleeping through an acting stranger within 4m.
            for pu, acts in person_active.items():
                for pt, act_kind, pp in acts:
                    if pu in owners_of.get(u, ()) and (
                        act_kind == 'rush' or not any(pt - 20 <= s[0] <= pt + 20 for s in strikes.get(u, ()))
                    ):
                        continue
                    ust = _state_at(pos, pos_ticks, u, pt)
                    if not ust or _is_dead_at(deaths, u, pt) or _dist(ust[1], pp) > 4.0:
                        continue
                    sleeping = ust[2].get('sleeping') is True or _sleeping_at(sleep_evs, s_by_u, u, pt) is True
                    if not sleeping:
                        continue
                    woke = any(
                        pt <= et <= pt + 40 and v in ('woken_danger', 'woken', 'interrupted', 'stopped')
                        for et, v, *_ in sleep_evs.get(u, ())
                    ) or any(
                        pt <= st_t <= pt + 40 and st_obj.get('sleeping') is False
                        for st_t, _, st_obj in urows if st_t <= pt + 40
                    )
                    if not woke:
                        add('sleeping_through_person', pt, u,
                            [f'slept on while person {_short_uid(pu)} acted ({act_kind}) {_dist(ust[1], pp):.1f}m away at t={pt}',
                             f'no wake/interrupt within 40t'],
                            '', dedup_bucket=('sleep_person', pu, pt // 200))
            # Awake, free body perceiving a person <=4m for >=60t with zero reaction.
            if has_seen_field or has_person_field:
                close_since = {}
                for st_t, st_p, st_obj in urows:
                    if _is_dead_at(deaths, u, st_t) or st_obj.get('sleeping') is True or _sleeping_at(sleep_evs, s_by_u, u, st_t) is True:
                        close_since.clear()
                        continue
                    if (st_obj.get('att') or {}).get('kind', 'free') != 'free' or st_obj.get('lab'):
                        close_since.clear()
                        continue
                    seen_now = _seen_at(st_obj)
                    active_close = set()
                    for pu in seen_now:
                        if pu == st_obj.get('owner') or pu in owners_of.get(u, ()):
                            continue
                        prow = _person_near({pu: pl_by_u[pu]} if pu in pl_by_u else {}, pl_ticks, st_p, st_t, max_dist=4.0)
                        if prow is None:
                            continue
                        active_close.add(pu)
                        start_t = close_since.setdefault(pu, st_t)
                        if st_t - start_t >= 60:
                            ts = ev_ticks_u.get(u, ())
                            reacted = _has_reaction(u, start_t, st_t) or any(
                                r.get('cat') in ('person', 'social', 'interaction', 'lead')
                                for r in evs_by_u.get(u, ())[bisect_left(ts, start_t):bisect_right(ts, st_t)]
                            )
                            if not reacted:
                                course = _course_at(courses, u, st_t)
                                if course and course.get('about') == pu:
                                    reacted = True
                                elif any(
                                    pu in r.get('msg', '') and (
                                        r.get('cat') in ('person', 'lead')
                                        or r.get('cat') == 'social' and 'human ' in r.get('msg', '')
                                    )
                                    for r in evs_by_u.get(u, ())[bisect_left(ts, start_t - 600):bisect_left(ts, start_t)]
                                ):
                                    reacted = True
                            if not reacted:
                                add('no_reaction_to_person', st_t, u,
                                    [f'perceived person {_short_uid(pu)} within {prow[1]:.1f}m for {st_t - start_t}t since t={start_t}',
                                     f'no face, pf, person, emotion, threat, social or speech reaction'],
                                    '', dedup_bucket=('no_react_person', pu, start_t // 400))
                    for pu in list(close_since):
                        if pu not in active_close:
                            del close_since[pu]

    # --- 7. disproportionate_feeling ---
    # 7a. Cry/teary on minor events (yield, rule_change, rule_breed_allowed, greeting, wait, play).
    MINOR_CAUSES = ('give_way', 'yield', 'rule_breed_allowed', 'rule_change_other', 'greeting', 'play_content', 'bed_claim')
    for u, plist in pfs.items():
        for p in plist:
            sem = p.get('sem', '')
            if not any(m in sem for m in MINOR_CAUSES):
                continue
            t = p['t']
            p_row = (p.get('row') or '').split('~', 1)[0]
            p_line = ((p.get('facts') or {}).get('line') or '').strip()
            for ft, face, fsrc, fid, *_ in face_tl.get(u, ()):
                if not (t <= ft <= t + 20) or not face_is_tearful(face, pres) or _course_at(courses, u, ft):
                    continue
                # Only blame the minor performance for a face it authored, not background mind/state/activity faces.
                if fsrc == 'row':
                    if p_row and (fid or '').split('~', 1)[0] != p_row:
                        continue
                elif fsrc in ('reaction', 'linger'):
                    if fid and fid not in (p_line, sem):
                        continue
                elif fsrc not in ('ch', 'st'):
                    continue
                add('disproportionate_feeling', ft, u,
                    [f'tearful face={face} during minor performance {sem} (t={t})',
                     f'no active grief/terror/pain course justifies tears'],
                    nearest_call(p.get('at')), dedup_bucket=('minor_cry', sem, ft // 200))
                break

    # 7b. Tears after brief separation (<400t apart before reunion).
    # Track last tick each parent-child or partner pair was within 4 blocks.
    pair_last_near = {}
    sample_times = sorted({r['t'] for r in samples})
    if len(sample_times) <= 5000:
        for t in sample_times:
            pts = [(u, _state_at(pos, pos_ticks, u, t)) for u in parents.keys() | children.keys()]
            pts = [(u, s[1]) for u, s in pts if s is not None and t - s[0] <= 40]
            for i in range(len(pts)):
                ui, pi = pts[i]
                for j in range(i + 1, len(pts)):
                    uj, pj = pts[j]
                    if uj in parents.get(ui, ()) or ui in parents.get(uj, ()) or uj in partners.get(ui, ()):
                        if _dist(pi, pj) <= 4.0:
                            pair_last_near[tuple(sorted((ui, uj)))] = t
    for u, plist in pfs.items():
        for p in plist:
            sem = p.get('sem', '')
            if 'reunion' not in sem and 'kin_comfort' not in sem:
                continue
            t = p['t']
            # Find kin near u at t and check if they were near recently.
            up = _state_at(pos, pos_ticks, u, t)
            if not up:
                continue
            kin = set(partners.get(u, ())) | set(parents.get(u, ())) | set(children.get(u, ()))
            best_gap = None
            for ku in kin:
                kp = _state_at(pos, pos_ticks, ku, t)
                if kp and _dist(up[1], kp[1]) <= 6.0:
                    key = tuple(sorted((u, ku)))
                    # Use last near tick prior to t - 20 so reunion tick itself doesn't zero the gap.
                    last_t = pair_last_near.get(key)
                    if last_t is not None and 20 < t - last_t < 400:
                        best_gap = (t - last_t, ku)
            if best_gap:
                gap, ku = best_gap
                tears = any(t <= ft <= t + 40 and face_is_tearful(face, pres) for ft, face, *_ in face_tl.get(u, ()))
                if tears:
                    add('disproportionate_feeling', t, u,
                        [f'tearful reunion ({sem}) at t={t} with {_short_uid(ku)}',
                         f'pair was within 4m only {gap}t ({gap / 20:.1f}s) earlier'],
                        nearest_call(p.get('at')), dedup_bucket=('brief_reunion', ku, t // 400))

    # 7c. Extreme face jump (joy <-> sad/anger) in <10t with no bridge or blow.
    for u, frows in face_tl.items():
        for a, b in zip(frows, frows[1:]):
            dt = b[0] - a[0]
            if dt <= 0 or dt >= 10:
                continue
            fa, fb = face_family(a[1], pres), face_family(b[1], pres)
            ra, rb = face_rung(a[1], pres), face_rung(b[1], pres)
            opposite = (fa in demo_digest.POSITIVE and fb in demo_digest.NEGATIVE) or (
                fa in demo_digest.NEGATIVE and fb in demo_digest.POSITIVE)
            if opposite and abs(ra - rb) >= 1.0:
                # Ignore abrupt switch caused by a physical blow in that window.
                if any(a[0] - 2 <= s[0] <= b[0] + 2 for s in strikes.get(u, ())):
                    continue
                if b[2] == 'state' or a[2] == 'state':
                    continue
                add('disproportionate_feeling', b[0], u,
                    [f'abrupt extreme face jump {a[1]} ({fa},{ra:+.1f}) -> {b[1]} ({fb},{rb:+.1f}) in {dt}t',
                     f'sources: {a[2]}:{a[3]} -> {b[2]}:{b[3]} (no blow or bridge)'],
                    '', dedup_bucket=('face_jump', b[0] // 40))

    # 7d. Cheerful mood_good / joy_hop right after fright/fear reaction (<80t, no reunion/relief/treat).
    for u, srows in speech.items():
        for st, verb, ev, reason, call, cnt in srows:
            if verb in ('queued', 'spoken') and ev == 'mood_good':
                recent_fear = next(
                    (p for p in reversed(pfs.get(u, ()))
                     if 0 <= st - p['t'] <= 80 and p.get('sem', '').startswith(('fear.', 'sad.protect', 'sad.dying', 'sad.kin_died'))),
                    None,
                )
                if recent_fear:
                    add('disproportionate_feeling', st, u,
                        [f'cheerful mood_good at t={st} only {st - recent_fear["t"]}t after {recent_fear["sem"]}',
                         f'fear/distress row={recent_fear.get("row")} at t={recent_fear["t"]}'],
                        call, sev='med', dedup_bucket=('mood_after_fear', st // 200))

    # --- 8. goal_oscillation ---
    for u, rows in evs_by_u.items():
        trans = []
        for r in rows:
            msg = r.get('msg', '')
            if 'drive evaluated ' in msg:
                frm = _parse_kv(msg, 'from')
                to = _parse_kv(msg, 'to')
                if frm and to and frm != to and frm != 'null' and to != 'null':
                    trans.append((r['t'], frm.split('@')[0], to.split('@')[0], nearest_call(r.get('at'))))
        win_q = deque()
        for t, frm, to, call in trans:
            win_q.append((t, frm, to, call))
            while win_q and t - win_q[0][0] > 200:
                win_q.popleft()
            if len(win_q) >= 4:
                pair_seq = [(x[1], x[2]) for x in win_q]
                for i in range(len(pair_seq) - 3):
                    a1, b1 = pair_seq[i]
                    a2, b2 = pair_seq[i + 1]
                    a3, b3 = pair_seq[i + 2]
                    a4, b4 = pair_seq[i + 3]
                    if a1 == b2 == a3 == b4 and b1 == a2 == b3 == a4 and a1 != b1:
                        p0 = _state_at(pos, pos_ticks, u, win_q[i][0])
                        p1 = _state_at(pos, pos_ticks, u, t)
                        moved = _dist(p0[1], p1[1]) if (p0 and p1) else 0.0
                        if moved < 0.5:
                            add('goal_oscillation', t, u,
                                [f'drives swapped {a1} <-> {b1} 4 times in {t - win_q[i][0]}t',
                                 f'net displacement {moved:.2f}m (<0.5m)'],
                                call, dedup_bucket=('osc', tuple(sorted((a1, b1))), t // 200))
                            break

    # --- 9. pushing_occupied_target ---
    for u, rows in evs_by_u.items():
        blocked = defaultdict(deque)
        for r in rows:
            if r.get('cat') == 'action' and r.get('msg', '').startswith('end id=walk outcome=BLOCKED '):
                msg = r['msg']
                owner = _parse_kv(msg, 'owner') or ''
                # Pair with most recent start id=walk to read owner if end omits it.
                if not owner:
                    prior_walks = [c for c in reversed(clips_by_u.get(u, ())) if c[1] == 'walk' and c[0] <= r['t']]
                    owner = prior_walks[0][2] if prior_walks else 'walk'
                p = r.get('pos')
                q = blocked[owner]
                q.append((r['t'], p, msg, nearest_call(r.get('at'))))
                while q and r['t'] - q[0][0] > 120:
                    q.popleft()
                if len(q) >= 3:
                    p0, p1 = q[0][1], q[-1][1]
                    moved = _dist(p0, p1) if (p0 and p1) else 0.0
                    if moved < 0.6:
                        add('pushing_occupied_target', r['t'], u,
                            [f'walk BLOCKED {len(q)}x in {r["t"] - q[0][0]}t (owner={owner}, moved={moved:.2f}m)',
                             f'last: {msg[:90]}'],
                            q[-1][3], dedup_bucket=('push_block', owner, r['t'] // 120))

    # --- 10. floating_body (dense only) ---
    if dense:
        for u, rows in s_by_u.items():
            if smoke_checks.is_prop(rows[0]['state']):
                continue
            air_start = None
            last_t = None
            for r in rows:
                s = r['state']
                if s.get('alive') is False or s.get('hp', 1) <= 0:
                    air_start = None
                    continue
                anim = s.get('animation') or ''
                act = (s.get('act') or {}).get('id') or ''
                att = (s.get('att') or {}).get('kind') or 'free'
                v = s.get('v') or (0, 0, 0)
                flying = anim.startswith('predator_') or act in ('hop', 'launch', 'flight', 'pinned') or att != 'free' or bool(s.get('veh'))
                airborne = (not flying and s.get('g') is False and s.get('w') is False
                            and s.get('wr') is False and abs(v[1]) < 0.05)
                if airborne:
                    if air_start is None or (last_t is not None and r['t'] != last_t + 1):
                        air_start = r
                    elif r['t'] - air_start['t'] >= 25:
                        add('floating_body', r['t'], u,
                            [f'off-ground (g=false, |vy|={abs(v[1]):.3f}, att=free) for {r["t"] - air_start["t"]}t since t={air_start["t"]}',
                             f'pos={s.get("p")} anim={anim} act={act}'],
                            '', dedup_bucket=('float', air_start['t'] // 200))
                else:
                    air_start = None
                last_t = r['t']

    # --- 11. clip_bounce ---
    # Skip internal motor actions (`face`, `await`, `walk`, `turn`) that are not visible body-animation clips.
    internal_acts = {'idle', 'walk', 'waddle', 'face', 'turn', 'await', 'look_around', 'none'}
    for u, clist in clips_by_u.items():
        seq = [(t, c, call) for t, c, src, call in clist
               if c not in ('face', 'await', 'none') and (src != 'ch' or c != 'idle')]
        dedup = []
        for item in seq:
            if not dedup or dedup[-1][1] != item[1]:
                dedup.append(item)
        q = deque()
        for t, c, call in dedup:
            q.append((t, c, call))
            while q and t - q[0][0] > 100:
                q.popleft()
            if len(q) >= 4:
                names = [x[1] for x in q]
                if names[-4] == names[-2] and names[-3] == names[-1] and names[-4] != names[-3]:
                    if not ({names[-4], names[-3]} <= internal_acts):
                        add('clip_bounce', t, u,
                            [f'clips toggled {names[-4]} <-> {names[-3]} 4 times in {t - q[-4][0]}t',
                             f'sequence: {" -> ".join(names[-4:])}'],
                            call, dedup_bucket=('bounce', tuple(sorted((names[-4], names[-3]))), t // 100))

    # --- 12. repeated_remark ---
    # Calling a lost child every ~15-20s is expected creature behaviour; only flag rapid bursts for call/answer lines.
    family_counts = defaultdict(list)
    reported_fam = set()
    for u, srows in speech.items():
        by_ev = defaultdict(deque)
        for st, verb, ev, reason, call, cnt in srows:
            if verb not in ('queued', 'spoken') or ev in ('mouth_muffle', 'birth'):
                continue
            window = 200 if ev.startswith(('child_call_', 'child_answer_')) else 1200
            q = by_ev[ev]
            q.append((st, call))
            while q and st - q[0][0] > window:
                q.popleft()
            if len(q) >= 3:
                add('repeated_remark', st, u,
                    [f'remark {ev} queued/spoken {len(q)}x by {_short_uid(u)} within {st - q[0][0]}t',
                     f'ticks: {[x[0] for x in q]}'],
                    call, dedup_bucket=('rep', ev, st // 1200))
            if ev.startswith('count_'):
                fam_key = tuple(sorted(partners.get(u, ())) + [u])
                grp = min(fam_key) if partners.get(u) else u
                family_counts[(grp, ev)].append((st, u, call))
    for (grp, ev), items in family_counts.items():
        items.sort()
        q = deque()
        for st, u, call in items:
            q.append((st, u, call))
            while q and st - q[0][0] > 1600:
                q.popleft()
            if len(q) >= 4 and (grp, ev, st // 1600) not in reported_fam:
                reported_fam.add((grp, ev, st // 1600))
                add('repeated_remark', st, u,
                    [f'family repeated {ev} {len(q)}x within {st - q[0][0]}t across {len({x[1] for x in q})} actor(s)',
                     f'ticks: {[x[0] for x in q]}'],
                    call, dedup_bucket=('fam_rep', grp, ev, st // 1600))

    # --- 13. frozen_face (reuses demo_digest STIFF_SECONDS / STIFF_EVENTS / STATE_FAMILIES) ---
    scope_ends = defaultdict(list)
    for r in records:
        if r['k'] == 'life' and r.get('u') and r.get('out') in (
            'scope_exit', 'unloaded', 'changed_dimension', 'discarded', 'killed'
        ):
            scope_ends[r['u']].append(r['t'])
    for u in scope_ends:
        scope_ends[u].sort()
    for u, frows in face_tl.items():
        if not frows:
            continue
        ev_ts = sorted({s[0] for s in speech.get(u, ()) if s[1] in ('queued', 'spoken')}
                       | {s[0] for s in strikes.get(u, ())}
                       | {c[0] for c in courses.get(u, ()) if c[1] in ('begun', 'stage')})
        ends = scope_ends.get(u)
        runs = [(frows[i][0], frows[i + 1][0] if i + 1 < len(frows) else win_end, frows[i][1], frows[i][2], frows[i][3])
                for i in range(len(frows))]
        for a, b, face, fsrc, fid in runs:
            if ends:
                ei = bisect_left(ends, a)
                if ei < len(ends) and ends[ei] < b:
                    b = ends[ei]
            if _is_dead_at(deaths, u, a):
                continue
            if fsrc == 'state' and fid in ('death', 'dying', 'sleep', 'sleep_teary'):
                continue
            fam = face_family(face, pres)
            if fam in demo_digest.STATE_FAMILIES or face in ('sleep', 'sleep_teary', 'dying', 'dead'):
                continue
            if _sleeping_at(sleep_evs, s_by_u, u, a) is True:
                continue
            dur = b - a
            inside = [e for e in ev_ts if a < e < b]
            # Calmly cradled babies wearing closed_smile with no events are resting peacefully, not frozen.
            if fsrc == 'clip' and fid == 'hat_cradle' and not inside:
                continue
            if dur >= 1200 and face != 'neutral':
                add('frozen_face', a, u,
                    [f'non-neutral face={face} ({fsrc}:{fid}) held {dur}t ({dur / 20:.0f}s) from t={a} to t={b}',
                     f'same face for over a minute while awake'],
                    '', dedup_bucket=('long_face', face, a // 1200))
            elif dur >= demo_digest.STIFF_SECONDS * 20:
                if len(inside) >= max(demo_digest.STIFF_EVENTS, 3):
                    add('frozen_face', a, u,
                        [f'face={face} ({fsrc}:{fid}) stayed fixed for {dur / 20:.1f}s across {len(inside)} events',
                         f'event ticks inside run: {inside[:5]}'],
                        '', sev='med', dedup_bucket=('stiff_face', face, a // 400))

    # --- 14. silent_strong_scene (hint) ---
    total_spoken = sum(1 for rows in speech.values() for s in rows if s[1] in ('queued', 'spoken'))
    total_pf_lines = sum(1 for rows in pfs.values() for p in rows if (p.get('facts') or {}).get('line'))
    has_strong = bool(strikes) or bool(deaths) or bool(born_at) or any(
        c[2] in ('terror', 'grief', 'parting') for rows in courses.values() for c in rows
    )
    if win_end - win_start >= 600 and has_strong and total_spoken == 0 and total_pf_lines == 0:
        add('silent_strong_scene', win_start, None,
            [f'window {win} lasted {win_end - win_start}t ({(win_end - win_start) / 20:.0f}s) with strong events',
             f'zero queued/spoken speech events and zero pf lines across {len(profiles)} actors'],
            '', dedup_bucket=('silent', win))

    # --- 15. excessive_speech_lost (hint) ---
    for u, srows in speech.items():
        lost_by_ev = Counter()
        for st, verb, ev, reason, call, cnt in srows:
            if verb == 'lost':
                lost_by_ev[ev] += cnt
        for ev, n in lost_by_ev.items():
            if n >= 3:
                add('excessive_speech_lost', win_start, u,
                    [f'speech event={ev} lost {n}x for {_short_uid(u)}',
                     f'see ev[arbiter] speech lost reasons in window {win}'],
                    '', dedup_bucket=('lost', ev))

    # --- 16. young_left_in_flight ---
    for r in all_evs:
        u, t, cat, msg = r.get('u'), r['t'], r.get('cat', ''), r.get('msg', '')
        if not u or not (cat == 'threat' and (msg.startswith('flight away ') or 'stance=FLEE' in msg)):
            continue
        kids = [c for c in children.get(u, ()) if not _is_dead_at(deaths, c, t)]
        if not kids:
            continue
        up0 = _state_at(pos, pos_ticks, u, t)
        up1 = _state_at(pos, pos_ticks, u, min(t + 200, win_end))
        if not up0 or not up1:
            continue
        for c in kids:
            cs0 = _state_at(pos, pos_ticks, c, t)
            cs1 = _state_at(pos, pos_ticks, c, min(t + 200, win_end))
            if not cs0 or not cs1 or not cs0[2].get('dep'):
                continue
            att = (cs1[2].get('att') or {}).get('kind')
            if att == 'held' or cs1[2].get('veh') == u:
                continue
            d0, d1 = _dist(up0[1], cs0[1]), _dist(up1[1], cs1[1])
            if d0 <= 8.0 and d1 > 10.0:
                tried_help = any(
                    t - 20 <= er['t'] <= t + 200 and re.search(r'carry pickup|carry flight|protect|sacrifice|braid_rescue', er.get('msg', ''))
                    for er in evs_by_u.get(u, ())
                )
                if not tried_help:
                    add('young_left_in_flight', t, u,
                        [f'fled at t={t} leaving dependent {_short_uid(c)} behind ({d0:.1f}m -> {d1:.1f}m)',
                         f'no carry/protect/rescue attempt in [t-20, t+200]'],
                        nearest_call(r.get('at')), dedup_bucket=('left_young', c, t // 300))

    # --- 17. newborn_far_from_parents ---
    for u, rows in s_by_u.items():
        if smoke_checks.is_prop(rows[0]['state']):
            continue
        far_since = None
        for r in rows:
            s = r['state']
            if s.get('stage') != 'newborn' or s.get('alive') is False or _is_dead_at(deaths, u, r['t']):
                far_since = None
                continue
            att = (s.get('att') or {}).get('kind') or 'free'
            if att != 'free' or s.get('veh'):
                far_since = None
                continue
            if u in born_at and r['t'] - born_at[u] < 40:
                far_since = None
                continue
            pars = [p for p in parents.get(u, ()) if not _is_dead_at(deaths, p, r['t'])]
            p_states = [_state_at(pos, pos_ticks, p, r['t']) for p in pars]
            p_states = [ps for ps in p_states if ps is not None and r['t'] - ps[0] <= 80]
            if not p_states or not s.get('p'):
                far_since = None
                continue
            dist = min(_dist(s['p'], ps[1]) for ps in p_states)
            if dist > 8.0:
                if far_since is None:
                    far_since = (r['t'], dist)
                elif r['t'] - far_since[0] >= 40:
                    add('newborn_far_from_parents', r['t'], u,
                        [f'free newborn {_short_uid(u)} is {dist:.1f}m from every parent since t={far_since[0]} ({r["t"] - far_since[0]}t)',
                         f'parents={[p[:6] for p in pars]}'],
                        '', dedup_bucket=('newborn_far', far_since[0] // 200))
            else:
                far_since = None

    # --- 18. no_return_to_hurt_kin ---
    for victim, srows in strikes.items():
        if not srows:
            continue
        kin = [k for k in (set(partners.get(victim, ())) | set(parents.get(victim, ())))
               if not _is_dead_at(deaths, k, win_end)]
        if not kin:
            continue
        last_strike_t = srows[-1][0]
        if win_end - last_strike_t < 600 or _is_dead_at(deaths, victim, win_end):
            continue
        # Only check if some kin member was near at the strike (witnessed/nearby).
        vp_at = _state_at(pos, pos_ticks, victim, last_strike_t)
        if not vp_at:
            continue
        saw = [k for k in kin if (kp := _state_at(pos, pos_ticks, k, last_strike_t)) and _dist(kp[1], vp_at[1]) <= 12.0]
        if not saw:
            continue
        # Check if anyone from saw returned within 4m after last_strike_t + 200.
        returned = False
        for k in saw:
            for kt, kp, _ in pos.get(k, ()):
                if kt < last_strike_t + 200:
                    continue
                vp_k = _state_at(pos, pos_ticks, victim, kt)
                if vp_k and _dist(kp, vp_k[1]) <= 4.0:
                    returned = True
                    break
            if returned:
                break
        if not returned:
            # Verify victim actually ended >4m away from kin (not already together without a sample).
            last_v = _state_at(pos, pos_ticks, victim, win_end)
            min_end = min((_dist(last_v[1], kp[1]) for k in saw if (kp := _state_at(pos, pos_ticks, k, win_end))), default=0.0)
            if min_end > 4.0:
                add('no_return_to_hurt_kin', last_strike_t + 400, victim,
                    [f'hurt kin {_short_uid(victim)} last struck t={last_strike_t}; window ran {win_end - last_strike_t}t more',
                     f'no witnessing kin ({[k[:6] for k in saw]}) returned within 4m (end dist={min_end:.1f}m)'],
                    srows[-1][5], dedup_bucket=('no_return', victim))

    # --- 19. supine_drift (dense only) ---
    if dense:
        for u, rows in s_by_u.items():
            if smoke_checks.is_prop(rows[0]['state']) or len(rows) < 20:
                continue
            for i in range(0, len(rows) - 20, 5):
                a, b = rows[i], rows[i + 20]
                sa, sb = a['state'], b['state']
                if sa.get('alive') is False or sb.get('alive') is False:
                    continue
                anim_a, anim_b = sa.get('animation') or '', sb.get('animation') or ''
                if anim_a not in SUPINE_CLIPS or anim_b not in SUPINE_CLIPS:
                    continue
                if sa.get('veh') or sb.get('veh') or (sa.get('att') or {}).get('kind') != 'free' or (sb.get('att') or {}).get('kind') != 'free':
                    continue
                if any(a['t'] - 15 <= s[0] <= b['t'] for s in strikes.get(u, ())):
                    continue
                pa, pb = sa.get('p'), sb.get('p')
                if pa and pb:
                    hd = math.hypot(pb[0] - pa[0], pb[2] - pa[2])
                    if hd > 0.35:
                        add('supine_drift', b['t'], u,
                            [f'drifted {hd:.2f}m horizontally over {b["t"] - a["t"]}t while in {anim_a}',
                             f'pos {pa} -> {pb} (no knockback/carrier/vehicle)'],
                            '', dedup_bucket=('supine', b['t'] // 200))

    # --- 20. ungrounded_puff_word ---
    for u, srows in speech.items():
        for st, verb, ev, reason, call, cnt in srows:
            if verb in ('queued', 'spoken') and ev in ('puff', 'contest_puff', 'contest_puff_raid'):
                saw_puff = any(st - 40 <= ct <= st + 20 and 'puff' in cid for ct, cid, *_ in clips_by_u.get(u, ()))
                saw_puff = saw_puff or any(
                    st - 40 <= ft <= st + 20 and 'puff' in face for ft, face, *_ in face_tl.get(u, ())
                )
                if not saw_puff:
                    add('ungrounded_puff_word', st, u,
                        [f'speaks {ev} at t={st} without any puff clip or puff face in [t-40, t+20]',
                         f'clips near t={st}: {[c[1] for c in clips_by_u.get(u, ()) if abs(c[0] - st) <= 60][:4]}'],
                        call, dedup_bucket=('ungrounded_puff', st // 200))

    # --- 21. Reused smoke_checks findings (no second implementation!) ---
    for f in smoke_findings:
        if f.get('verdict') not in ('suspect', 'fail'):
            continue
        rule = REUSED_MAP.get(f.get('check'))
        if not rule:
            continue
        detail = f.get('detail', '')
        # Only emit fate_fail for actual fate failures (death/drown/in_wall/starve/400x loop), not non-fatal damage lines.
        if f.get('check') == 'FATE' and f.get('verdict') != 'fail':
            continue
        sev = 'high' if f['verdict'] == 'fail' else 'med'
        extra = {k: v for k, v in f.items() if k in ('duration', 'cycles', 'repeats', 'flips', 'residual', 'items', 'count')}
        sev = 'high' if f['verdict'] == 'fail' else 'med'
        tier = 'rule'
        # Precision tuning from 26-scene Colab audit (wp-night-watch-1226):
        # - face_clip_churn: single/double 1-2t dips (45/54 hits) are mostly invisible transition frames; keep count>=3 active.
        if rule == 'face_clip_churn' and f['verdict'] != 'fail' and int(f.get('count') or 0) < 3:
            sev, tier = 'low', 'hint'
        # - stutter_rub: keep fail, cycles>=4, and non-watch_home stalls active; down-rank borderline cycles<=3 and stationary watch_home.
        elif rule == 'stutter_rub' and f['verdict'] != 'fail':
            st_at = _state_at(pos, pos_ticks, f.get('actor'), f.get('t') or win_start)
            drv = ((st_at[2].get('drive') or {}).get('current') or '') if st_at else ''
            if detail == 'dense stutter cycles' and int(f.get('cycles') or 0) <= 3:
                sev, tier = 'low', 'hint'
            elif detail == 'no observed progress' and drv.startswith('family:watch_home'):
                sev, tier = 'low', 'hint'
        # - stuck_loop: keep fail (>=20 repeats) and visible action loops active; down-rank low-repeat internal face/await replacements.
        elif rule == 'stuck_loop' and f['verdict'] != 'fail' and int(f.get('repeats') or 0) < 10:
            ts = ev_ticks_u.get(f.get('actor'), ())
            t0 = (f.get('t') or win_start)
            near_evs = evs_by_u.get(f.get('actor'), ())[bisect_left(ts, t0):bisect_right(ts, t0)]
            if any(re.search(r'end id=(?:face|await)\b.*INTERRUPTED', r.get('msg', '')) for r in near_evs):
                sev, tier = 'low', 'hint'
        add(rule, f.get('t') if f.get('t') is not None else win_start, f.get('actor'),
            [f'smoke_checks {f["check"]} ({f["verdict"]}): {detail}',
             f'extras={extra}' if extra else f'window={win}'],
            '', sev=sev, tier=tier, extra=extra, dedup_bucket=(detail[:40], (f.get('t') or 0) // 200))

    hits.sort(key=lambda h: (-SEV_RANK.get(h['severity'], 0), h['tick'], h['rule'], h['actor']))
    return hits


DRIVE_EVAL_RE = re.compile(r'drive evaluated .*?from=(\S+) to=(\S+)(?: top=\[(.*?)\])?')
DRIVE_END_RE = re.compile(r'drive ended key=(\S+) reason=(\S+) held=(\d+)')
DRIVE_DECLINED_RE = re.compile(r'drive declined key=(\S+) refused=(\w+)')
INTENT_END_RE = re.compile(r'^end id=(\S+) (?:result|outcome)=(\w+)')
SPEECH_LINE_RE = re.compile(r'\[speech\] [^\n]*?uuid=([0-9a-f-]+) t=(\d+) [^\n]*? line event=(\S+) ')
VALID_SWITCH_TO_PREFIXES = (
    'weather:flood', 'hot_floor', 'life:flee', 'person:keep_off',
    'threat:', 'predator:', 'water:', 'rescue:', 'combat:', 'hurt:', 'danger:', 'safety:',
)
VALID_END_REASONS = frozenset({'done', 'urgent', 'danger', 'hurt', 'flee', 'panicked', 'water'})


def _classify_short_switch(from_key, to_key, end_reason, to_urgent):
    """True when a <3s drive switch is right (act finished, danger/blow/urgent override, or meal handoff), False for churn."""
    if end_reason in VALID_END_REASONS or to_urgent:
        return True
    if any(to_key.startswith(p) for p in VALID_SWITCH_TO_PREFIXES):
        return True
    return from_key == 'forage:graze' and to_key == 'life:resume'


def compute_persistence_metrics(records, raw=''):
    """Measure drive churn (<3s drops split valid vs fault with end reasons, A->B->A, null<->graze), declines, interrupts, and line repeats."""
    drive_by_u = defaultdict(list)
    ends_by_u = defaultdict(list)
    declines_by_u = defaultdict(list)
    declined_by_key = Counter()
    seen_drive = set()
    ends = Counter()
    seen_end = set()
    seen_drive_end = set()
    seen_declined = set()
    said = {}
    spoken = {}
    ticks_min = ticks_max = None

    for r in records:
        t = r.get('t')
        u = r.get('u')
        if t is None:
            continue
        t = int(t)
        ticks_min = t if ticks_min is None else min(ticks_min, t)
        ticks_max = t if ticks_max is None else max(ticks_max, t)
        kind = r.get('k')
        if kind == 'ev' and u:
            msg = r.get('msg', '')
            if 'drive evaluated ' in msg:
                m = DRIVE_EVAL_RE.search(msg)
                if m and (u, t) not in seen_drive:
                    seen_drive.add((u, t))
                    to_raw = m[2]
                    top_s = m[3] or ''
                    top_first = top_s.split(',', 1)[0].strip() if top_s else ''
                    to_short = to_raw.split(':', 1)[-1]
                    to_urgent = '!urgent' in top_first and (top_first.startswith(to_short + ':') or top_first.startswith(to_raw + ':'))
                    drive_by_u[u].append((t, m[1].split('@')[0], to_raw.split('@')[0], to_urgent))
            elif 'drive ended ' in msg:
                m = DRIVE_END_RE.search(msg)
                if m:
                    k_clean = m[1].split('@')[0]
                    if (u, t, k_clean, m[2]) not in seen_drive_end:
                        seen_drive_end.add((u, t, k_clean, m[2]))
                        ends_by_u[u].append((t, k_clean, m[2], int(m[3])))
            elif 'drive declined ' in msg:
                m = DRIVE_DECLINED_RE.search(msg)
                if m:
                    k_clean = m[1].split('@')[0]
                    if (u, t, k_clean) not in seen_declined:
                        seen_declined.add((u, t, k_clean))
                        declines_by_u[u].append((t, k_clean, m[2]))
                        declined_by_key[k_clean] += 1
            elif r.get('cat') == 'intent':
                m = INTENT_END_RE.match(msg)
                if m and (u, t, m[1]) not in seen_end:
                    seen_end.add((u, t, m[1]))
                    ends[(m[1], m[2])] += 1
        elif kind == 'pf' and u and r.get('shown'):
            line = (r.get('facts') or {}).get('line')
            if line:
                said[(u, t, line)] = True

    if raw:
        for m in SPEECH_LINE_RE.finditer(raw):
            u, t, event = m.group(1), int(m.group(2)), m.group(3)
            if (ticks_min is None or ticks_min <= t <= ticks_max) and event:
                spoken[(u, t, event)] = True

    switches = 0
    under_3s = 0
    under_3s_valid = 0
    under_3s_fault = 0
    short_pairs = Counter()
    fault_pairs = Counter()
    back_forth = 0
    null_graze = 0
    for u, rows in drive_by_u.items():
        rows.sort(key=lambda x: x[0])
        u_ends = sorted(ends_by_u.get(u, ()), key=lambda x: x[0])
        u_decl = sorted(declines_by_u.get(u, ()), key=lambda x: x[0])
        for row in rows:
            if (row[1] == 'null' and row[2] == 'forage:graze') or (row[1] == 'forage:graze' and row[2] == 'null'):
                null_graze += 1
        for a, b in zip(rows, rows[1:]):
            dt = b[0] - a[0]
            if b[1] != a[2] or a[2] == 'null' or b[2] == 'null' or dt > 2400:
                continue
            switches += 1
            if dt < 60:
                under_3s += 1
                short_pairs[(a[2], b[2])] += 1
                reason = 'unknown'
                for et, ek, er, _ in reversed(u_ends):
                    if a[0] <= et <= b[0] and ek == a[2]:
                        reason = er
                        break
                if reason == 'unknown':
                    for dt_t, dk, _ in reversed(u_decl):
                        if a[0] <= dt_t <= b[0] and dk == a[2]:
                            reason = 'declined'
                            break
                if _classify_short_switch(a[2], b[2], reason, b[3]):
                    under_3s_valid += 1
                else:
                    under_3s_fault += 1
                    fault_pairs[(a[2], b[2], reason)] += 1
        for a, b, c in zip(rows, rows[1:], rows[2:]):
            if a[2] == c[2] != b[2] and c[0] - a[0] < 200:
                back_forth += 1

    ends_by_kind = defaultdict(dict)
    interrupted_by_kind = Counter()
    for (intent_id, outcome), count in ends.items():
        ends_by_kind[intent_id][outcome] = count
        if outcome == 'INTERRUPTED':
            interrupted_by_kind[intent_id] += count

    def _repeat_stats(events):
        last_seen = {}
        by_line = Counter()
        gaps = []
        for u, t, line in sorted(events.keys(), key=lambda k: (k[1], k[0], k[2])):
            prev = last_seen.get((u, line))
            if prev is not None and t - prev < 600:
                by_line[line] += 1
                gaps.append(t - prev)
            last_seen[(u, line)] = t
        gaps.sort()
        median_s = None
        if gaps:
            mid = len(gaps) // 2
            med = gaps[mid] if len(gaps) % 2 else (gaps[mid - 1] + gaps[mid]) / 2
            median_s = round(med / 20.0, 2)
        return dict(by_line.most_common()), gaps, median_s

    rep_by_line, rep_gaps_sorted, median_gap_s = _repeat_stats(said)
    spoken_by_line, spoken_gaps_sorted, spoken_median_s = _repeat_stats(spoken)
    window_ticks = (ticks_max - ticks_min + 1) if ticks_min is not None else 0

    return dict(
        window_ticks=window_ticks,
        drive_switches=switches,
        drive_switches_under_3s=under_3s,
        drive_switches_under_3s_valid=under_3s_valid,
        drive_switches_under_3s_fault=under_3s_fault,
        drive_back_and_forth_10s=back_forth,
        drive_null_graze=null_graze,
        drive_aborted_pairs=[[a, b, n] for (a, b), n in short_pairs.most_common(15)],
        drive_fault_pairs=[[a, b, reason, n] for (a, b, reason), n in fault_pairs.most_common(20)],
        drive_declined_total=sum(declined_by_key.values()),
        drive_declined_by_key=dict(declined_by_key.most_common(15)),
        intent_interrupted_total=sum(interrupted_by_kind.values()),
        intent_interrupted_by_kind=dict(interrupted_by_kind.most_common()),
        intent_ends_by_kind={k: dict(v) for k, v in sorted(ends_by_kind.items())},
        lines_shown=len(said),
        lines_per_minute=round(len(said) / (window_ticks / 1200.0), 2) if window_ticks > 0 else 0.0,
        same_line_within_30s=sum(rep_by_line.values()),
        same_line_within_30s_by_line=rep_by_line,
        same_line_median_gap_s=median_gap_s,
        same_line_gap_ticks=rep_gaps_sorted,
        spoken_lines=len(spoken),
        spoken_same_line_within_30s=sum(spoken_by_line.values()),
        spoken_same_line_within_30s_by_line=spoken_by_line,
        spoken_same_line_median_gap_s=spoken_median_s,
        spoken_same_line_gap_ticks=spoken_gaps_sorted,
    )


def merge_persistence_metrics(items):
    """Aggregate per-window or per-run persistence metric dicts into one comparable summary."""
    window_ticks = 0
    switches = under_3s = under_3s_valid = under_3s_fault = back_forth = null_graze = lines = rep_30s = spoken_lines = spoken_rep_30s = 0
    short_pairs = Counter()
    fault_pairs = Counter()
    declined_by_key = Counter()
    interrupted = Counter()
    ends = defaultdict(Counter)
    rep_lines = Counter()
    spoken_rep_lines = Counter()
    gaps = []
    spoken_gaps = []
    for m in items:
        if not isinstance(m, dict):
            continue
        window_ticks += int(m.get('window_ticks') or 0)
        switches += int(m.get('drive_switches') or 0)
        under_3s += int(m.get('drive_switches_under_3s') or 0)
        under_3s_valid += int(m.get('drive_switches_under_3s_valid') or 0)
        under_3s_fault += int(m.get('drive_switches_under_3s_fault') or 0)
        back_forth += int(m.get('drive_back_and_forth_10s') or 0)
        null_graze += int(m.get('drive_null_graze') or 0)
        lines += int(m.get('lines_shown') or 0)
        rep_30s += int(m.get('same_line_within_30s') or 0)
        spoken_lines += int(m.get('spoken_lines') or 0)
        spoken_rep_30s += int(m.get('spoken_same_line_within_30s') or 0)
        for row in m.get('drive_aborted_pairs') or ():
            if isinstance(row, (list, tuple)) and len(row) == 3:
                short_pairs[(str(row[0]), str(row[1]))] += int(row[2])
        for row in m.get('drive_fault_pairs') or ():
            if isinstance(row, (list, tuple)) and len(row) == 4:
                fault_pairs[(str(row[0]), str(row[1]), str(row[2]))] += int(row[3])
        for k, v in (m.get('drive_declined_by_key') or {}).items():
            declined_by_key[str(k)] += int(v)
        for k, v in (m.get('intent_interrupted_by_kind') or {}).items():
            interrupted[str(k)] += int(v)
        for k, outcomes in (m.get('intent_ends_by_kind') or {}).items():
            if isinstance(outcomes, dict):
                for r, v in outcomes.items():
                    ends[str(k)][str(r)] += int(v)
        for k, v in (m.get('same_line_within_30s_by_line') or {}).items():
            rep_lines[str(k)] += int(v)
        for k, v in (m.get('spoken_same_line_within_30s_by_line') or {}).items():
            spoken_rep_lines[str(k)] += int(v)
        gaps.extend(int(g) for g in (m.get('same_line_gap_ticks') or ()))
        spoken_gaps.extend(int(g) for g in (m.get('spoken_same_line_gap_ticks') or ()))
    gaps.sort()
    spoken_gaps.sort()
    median_gap_s = None
    if gaps:
        mid = len(gaps) // 2
        median_gap = gaps[mid] if len(gaps) % 2 else (gaps[mid - 1] + gaps[mid]) / 2
        median_gap_s = round(median_gap / 20.0, 2)
    spoken_median_s = None
    if spoken_gaps:
        mid = len(spoken_gaps) // 2
        med = spoken_gaps[mid] if len(spoken_gaps) % 2 else (spoken_gaps[mid - 1] + spoken_gaps[mid]) / 2
        spoken_median_s = round(med / 20.0, 2)
    return dict(
        window_ticks=window_ticks,
        drive_switches=switches,
        drive_switches_under_3s=under_3s,
        drive_switches_under_3s_valid=under_3s_valid,
        drive_switches_under_3s_fault=under_3s_fault,
        drive_back_and_forth_10s=back_forth,
        drive_null_graze=null_graze,
        drive_aborted_pairs=[[a, b, n] for (a, b), n in short_pairs.most_common(15)],
        drive_fault_pairs=[[a, b, reason, n] for (a, b, reason), n in fault_pairs.most_common(20)],
        drive_declined_total=sum(declined_by_key.values()),
        drive_declined_by_key=dict(declined_by_key.most_common(15)),
        intent_interrupted_total=sum(interrupted.values()),
        intent_interrupted_by_kind=dict(interrupted.most_common()),
        intent_ends_by_kind={k: dict(v) for k, v in sorted(ends.items())},
        lines_shown=lines,
        lines_per_minute=round(lines / (window_ticks / 1200.0), 2) if window_ticks > 0 else 0.0,
        same_line_within_30s=rep_30s,
        same_line_within_30s_by_line=dict(rep_lines.most_common()),
        same_line_median_gap_s=median_gap_s,
        same_line_gap_ticks=gaps,
        spoken_lines=spoken_lines,
        spoken_same_line_within_30s=spoken_rep_30s,
        spoken_same_line_within_30s_by_line=dict(spoken_rep_lines.most_common()),
        spoken_same_line_median_gap_s=spoken_median_s,
        spoken_same_line_gap_ticks=spoken_gaps,
    )


def analyze_records(records, raw='', issues=(), only=None, dense=False, smoke_reports=None, pres=None):
    """Analyze parsed trace records across windows; reuses smoke_checks.observations when not supplied."""
    pres = pres or presentation_data()
    all_hits = []
    windows = []
    window_metrics = []
    by_scope = defaultdict(list)
    for r in records:
        by_scope[timeline.scope(r)].append(r)
    for key, scoped in by_scope.items():
        win = scoped[0]['win']
        if only is not None and win != only:
            continue
        windows.append(win)
        window_metrics.append(compute_persistence_metrics(scoped, raw))
        samples = timeline.states(scoped)
        is_dense = dense or any('animation' in r['state'] or 'face' in r['state'] for r in samples[:50])
        if smoke_reports is not None:
            s_findings = [f for rep in smoke_reports if rep.get('scope') == key or rep.get('scene') == win
                          for f in rep.get('findings', ())]
        else:
            t0, t1 = min(r['t'] for r in scoped), max(r['t'] for r in scoped)
            actors = {r['u'] for r in scoped if r.get('u') is not None}
            legacy = ''.join(
                line for line in raw.splitlines(keepends=True)
                if (ev := smoke_checks.EVENT.search(line))
                and ev['uuid'] in actors
                and t0 <= int(re.search(r'\bt=(\d+)', line)[1]) <= t1
                and f'dim={key[1]} ' in line
            )
            obs = smoke_checks.observations(scoped, issues, legacy, dense=is_dense)
            s_findings = obs.get('findings', ())
        all_hits.extend(_check_window(scoped, samples, raw, win, pres, dense=is_dense, smoke_findings=s_findings))

    by_rule = Counter(h['rule'] for h in all_hits)
    by_sev = Counter(h['severity'] for h in all_hits)
    return dict(
        schema=1,
        windows=windows,
        issues=list(issues),
        summary=dict(total=len(all_hits), by_severity=dict(by_sev), by_rule=dict(by_rule.most_common())),
        metrics=merge_persistence_metrics(window_metrics),
        hits=all_hits,
    )


def analyze_logs(paths, only=None, dense=False, smoke_reports=None):
    records, issues = timeline.read(paths)
    raw = ''.join(line for line in timeline.lines(paths) if '[trace]' not in line)
    return analyze_records(records, raw=raw, issues=issues, only=only, dense=dense, smoke_reports=smoke_reports)


def format_table(report, include_hints=False):
    hits = [h for h in report['hits'] if include_hints or h['tier'] != 'hint']
    lines = [
        f'behaviour_rules: {len(hits)} hit(s) shown ({report["summary"]["total"]} total incl. hints) '
        f'across {len(report["windows"])} window(s)'
    ]
    if report['summary']['by_rule']:
        lines.append('counts: ' + ' '.join(f'{k}={v}' for k, v in report['summary']['by_rule'].items()))
    if not hits:
        return '\n'.join(lines)
    lines.append(f'{"SEV":<4} {"RULE":<26} {"WIN":<22} {"TICK":>7} {"ACTOR":<20} {"CALL":<34} EVIDENCE')
    for h in hits:
        uid4 = (h['actor'] or '')[:4]
        actor = f'{h["actor_label"]}#{uid4}' if h['actor_label'] and uid4 else (h['actor_label'] or _short_uid(h['actor']))
        actor = actor[:20]
        ev0 = h['evidence'][0][:90] if h['evidence'] else ''
        ev1 = h['evidence'][1][:90] if len(h['evidence']) > 1 else ''
        lines.append(f'{h["severity"]:<4} {h["rule"]:<26} {h["win"][:22]:<22} {h["tick"]:>7} {actor:<20} {h["call_site"][:34]:<34} {ev0}')
        if ev1:
            lines.append(f'{"":<118} {ev1}')
    return '\n'.join(lines)


def explain(rule):
    meta = RULES.get(rule)
    if not meta:
        raise ValueError(f'Unknown rule {rule!r}. Use --list-rules.')
    return '\n'.join([
        f'Rule: {rule}',
        f'Severity: {meta["severity"]}  Tier: {meta["tier"]}',
        f'Source: {meta["source"]}',
        f'Summary: {meta["summary"]}',
        f'How it checks: {meta["checks"]}',
    ])


def main(argv=None):
    sys.stdout.reconfigure(encoding='utf-8')
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('logs', nargs='*', type=Path)
    ap.add_argument('--scene', help='Restrict analysis to one scene window id.')
    ap.add_argument('--output', type=Path, help='Write JSON report to this path.')
    ap.add_argument('--json', action='store_true', help='Print JSON report to stdout instead of the table.')
    ap.add_argument('--include-hints', action='store_true', help='Include hint-tier findings in the table.')
    ap.add_argument('--dense', action='store_true', help='Force dense-mode checks (floating_body, supine_drift).')
    ap.add_argument('--explain', metavar='RULE', help='Explain one rule and exit.')
    ap.add_argument('--list-rules', action='store_true', help='List all rules and exit.')
    ap.add_argument('--check-moments', action='store_true', help='Statically validate moments.json rows and cross-references.')
    args = ap.parse_args(argv)

    if args.check_moments:
        issues = check_moments()
        if args.json:
            print(json.dumps(dict(schema=1, count=len(issues), issues=issues), ensure_ascii=False, indent=2))
        else:
            print(f'moments.json static check: {len(issues)} issue(s)')
            for it in issues:
                print(f'  {it["row"]} step={it["step"]} ({it["clip"]}, {it["face"]}): {it["reason"]}')
        return 0

    if args.list_rules:
        for name, meta in sorted(RULES.items()):
            print(f'{name:<28} {meta["severity"]:<4} {meta["tier"]:<4} {meta["summary"]}')
        return 0
    if args.explain:
        try:
            print(explain(args.explain))
            return 0
        except ValueError as err:
            print(f'ERROR: {err}', file=sys.stderr)
            return 1
    if not args.logs:
        ap.error('log path(s) required (or use --explain / --list-rules)')
    try:
        report = analyze_logs(args.logs, only=args.scene, dense=args.dense)
    except (OSError, UnicodeError, ValueError) as err:
        print(f'ERROR: {err}', file=sys.stderr)
        return 1
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    if args.json:
        print(json.dumps(report, ensure_ascii=False, indent=2))
    else:
        print(format_table(report, include_hints=args.include_hints))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
