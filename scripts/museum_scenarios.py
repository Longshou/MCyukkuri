"""Scenarios of the playground: one question each, answered by real individuals under their ordinary AI.

A scenario is a list of commands run positioned at the scenario's anchor block (see museum_dsl). It only creates the
individuals and props and sets their real starting state (hunger, tiredness, life stage, kin, home, conception, a
wound, a hat set down ...). After that nothing is scripted, fixed or invulnerable: the observer watches, speeds the
clock up, flies to the lead, or clears the field and starts again.

Fields hold the terrain (museum_fields.py); each scenario names its field and the spot of that field it stands around.
The ``TOPICS`` mapping at the end connects user concerns to scenarios; docs/TODO.md owns progress and completion criteria.
Scenario definitions and readouts live here; AGENTS.md covers navigation and shared operations.
"""
import re
import json
import math
import sys
import uuid
from itertools import pairwise
from pathlib import Path

sys.dont_write_bytecode = True
from museum_dsl import (yk, yk_on_nest, human, item, doll, rolling_toy, kept_treasure, block, large_nest, box, shed, furniture, home, sel, sel_all, tag, say, uid, uuid_nbt, family, remains, aquatic_spawn, _text, scene_label_nbt)  # noqa: E402
from museum_fields import FIELDS, BY_ID, FEET, den  # noqa: E402
import hand_timeline  # noqa: E402,F401  (for the scene parts: what the original shows in the hand)
from smoke_expect import AnyOf  # noqa: E402,F401  (for the scene parts: one expect entry met by any of several patterns)

# Scene numbers: the field's code and a two-digit index (``PD-03``), so a visitor can name a scene out loud. The file is the
# registry of them: its ``numbers`` entries are appended in field order and are never reordered or renumbered, so a scene
# keeps its number when other scenes are added, removed or the deck is reordered (a removed scene keeps its line and its
# number is not given to another one). Field codes are fixed there too, one per field.
NUMBERS = json.loads((Path(__file__).with_name('museum_scene_numbers.json')).read_text(encoding='utf-8'))
# Scene id -> what the player does there, one entry per step ("动作 → 会看到什么"), for every scene that needs the player's own hand.
STEPS_AT_ONCE = 5   # a step takes about two lines, and the open chat shows twenty
STEPS = json.loads((Path(__file__).with_name('museum_steps.json')).read_text(encoding='utf-8'))

# Landed and fed, with newborn care finished. Hopping is not learned (a landed newborn can hop: ChildhoodLife.canJump); the
# crawled flag only gates walking practice and lessons, so it decides no seat.
CHILDHOOD_CRAWLING_READY = 'Version:2,Newborn:1b,Landed:1b,FirstMealDone:1b,FirstToiletDone:1b,Crawled:0b'
CHILDHOOD_HOPPING = 'Version:2,Newborn:1b,Landed:1b,FirstMealDone:1b,FirstToiletDone:1b,Crawled:1b,CrawlDistance:0.75d'
OWNED = 'NeoForgeData.HumanCommerce'
# A subadult in the fixed age interval, ready to live independently.
TEEN_FAMILY = ('Version:2,Initialized:1b,Stage:"JUVENILE",Age:276000L,Nourishment:276000L,Maturity:336000L,Lifespan:1056000L,AdultScale:1f,Scale:0.72f')
LATE_COMMANDS = ('yukkuri scenario home', 'yukkuri scenario twigs', 'yukkuri scenario birth', 'yukkuri scenario eggs', 'yukkuri scenario afloat')
# Commands that only need the summoned bodies already grounded: run immediately on start-hold release before free roam separates pairs. A
# `hold ... on` there keeps one group of the scene waiting longer than the rest.
RELEASE_COMMANDS = ('yukkuri scenario sumo', 'yukkuri scenario hold')
PENDING = '修复中'     # a scenario whose helper behaviour is not wired in yet: the sign says so, the button and terrain stay
# A rider crushed into a block is never a pond outcome: whichever scene has a young on a hat brim, its smoke window forbids the death.
_POND_SMOKE_FORBID = r'\[body\][^\n]* death settled [^\n]*cause=inWall\b'


class Retry:
    """A late command that a refusal does not end: after ``first`` ticks it is tried every ``every`` ticks, at most ``tries`` times,
    until the game accepts it. ``guard`` is an entity selector that must match before an attempt is made (the way a refusal is
    kept off the chat: the attempt waits until the thing it needs, say a mother seated in her boat, is really there)."""
    def __init__(self, command, guard, tries=16, every=50, first=60):
        self.command, self.guard, self.tries, self.every, self.first = command, guard, tries, every, first


class Scenario:
    def __init__(self, sid, field, title, hint, watch, wait, lines, give=(), env=None, spot=None, retry='按 M，在「实用」里重开',
                 asks='', note='', sub=None, vantage=(0, 14), reads=(), late=(), at_spawn=(), smoke=None, capture=None, protagonists=(), demo_ticks=None, demo_stop=None, demo_offset=None, demo_track=(), demo_tracks=(), life_area=False):
        self.id, self.field, self.title, self.hint = sid, field, title, hint
        self.life_area = life_area
        # self.number is set once every scenario exists (``_number_scenes``), so that the pond tour order is known.
        self.watch, self.wait, self.retry, self.asks, self.note = watch, wait, retry, asks, note
        # Set from HANDS_ON once every scenario exists (below): the player must act to see the scene even without an item.
        self.hands_on = False
        self.steps = [f'{i}. {step}' for i, step in enumerate(STEPS.get(sid, ()), 1)]
        self.lines, self.give, self.env = surface_demo_lines(sid,lines), list(give), env or {}
        # settings that need the individuals to stand on the ground (a conception, a boat, a landing-dependent survey) run two seconds after the start hold is released;
        # `at_spawn` is only for commands that need no grounded body (a home works on a just-summoned one)
        deferred = [i for i, line in enumerate(self.lines) if line.startswith(LATE_COMMANDS)]
        on_release = [i for i, line in enumerate(self.lines) if line.startswith(RELEASE_COMMANDS)]
        self.late_lines = [self.lines[i] for i in deferred]
        self.release_lines = [self.lines[i] for i in on_release]
        # ``at_spawn``: commands run in the same tick as the summons, so the setting is in force before the first plan
        # (a home a scene gives its bodies, which would otherwise first head for the nearest free nest)
        skip = set(deferred) | set(on_release)
        self.lines = [line for i, line in enumerate(self.lines) if i not in skip] + surface_demo_lines(sid, at_spawn)
        f = BY_ID[field]
        self.anchor = f.spots[spot] if spot else f.anchor
        self.plot = f.plot_rect(*self.anchor)
        self.sub = sub                 # name of the plot cleared before this scenario (default: the whole field)
        self.vantage = vantage         # (dx, dz[, yaw[, pitch[, dy]]]), using terrain height unless dy is given
        self.reads = list(reads)       # (caption, command) readouts that belong to this scenario
        self.smoke = smoke             # optional {ticks, expect (patterns or AnyOf), forbid}; runner only, never emitted into the pack
        # Scenario tags (the yk name) of the individuals the scene is about, most important first: a recorded demo follows them
        # (up to two at once, side by side) and no one else; empty = the demo picks from the scene's lead and its scripted actors
        self.protagonists = tuple(protagonists)
        self.demo_track = demo_track   # (tick after release, actor) cuts for the first camera. The second keeps its protagonist.
        self.demo_ticks = demo_ticks   # ticks the story takes when that is shorter than the smoke window (which waits for slow verdicts)
        self.demo_stop = demo_stop     # optional (regex_with_tick_group, tail_ticks): trim demo tail_ticks after first matching beat
        self.demo_offset = demo_offset # optional (left, up, front) of a demo's follow camera when the default close-up would be filled by a second body
        self.demo_tracks = demo_tracks # per view, (scene tick, eye, aim) shots with world-axis offsets from the followed body's feet
        if field == 'pond' and self.smoke is not None:
            self.smoke = {**self.smoke, 'forbid': [*self.smoke.get('forbid', ()), _POND_SMOKE_FORBID]}
        self.capture = capture if capture is not None else dict(shots=(1, 40, 200, 600), sequences=((60, 160, 2),))
        self.late = self.late_lines + surface_demo_lines(sid,late)   # commands that need the individuals to stand on the ground first: run two seconds after the release
        self.layout_ticks = max([40] + [40 + r.first + (r.tries - 1) * 20 for r in self.late if isinstance(r, Retry) and r.command.startswith('summon ')])

    @property
    def label(self):
        """How the scene is written wherever the player reads it: its number, then the name."""
        return f'{self.number} {self.title}'

    @property
    def tag(self):
        return PENDING if self.note.startswith(PENDING) else ('待验证' if self.note.startswith('待验证') else '')

    @property
    def step_groups(self):
        """The steps as they are said at once: at most STEPS_AT_ONCE, evenly shared out. No steps: no group."""
        count = -(-len(self.steps) // STEPS_AT_ONCE)
        return [self.steps[len(self.steps) * i // count:len(self.steps) * (i + 1) // count] for i in range(count)]

    @property
    def menu_text(self):
        """What the menu shows of the scene: the first steps where the player has to act, else what there is to see."""
        groups = self.step_groups
        more = [f'……共 {len(self.steps)} 步，进场后一段一段说'] if len(groups) > 1 else []
        return '\n'.join(groups[0] + more) if groups else self.watch

    def intro(self):
        """What ``steps/<id>`` says, one list of commands per group of steps: whether the player has to act, then the steps, one
        line each; a scene without steps has one list, what there is to see."""
        groups, again = self.step_groups, '按 M，在「实用」点「再说一遍怎么玩」'
        spans = [f'第 {sum(map(len, groups[:i])) + 1}–{sum(map(len, groups[:i + 1]))} 步' for i in range(len(groups))]
        said = []
        for i, steps in enumerate(groups):
            several = len(groups) > 1
            which = f'（{spans[i]}，共 {len(self.steps)} 步）' if several else ''
            following = (f'{"接着看" if i + 1 < len(groups) else "从头再看"}{spans[(i + 1) % len(groups)]}：按 T 打开聊天点这一行，或{again}'
                         if several else f'忘了步骤：{again}')
            said.append(['tellraw @s ' + _text(f'【{self.label}】这个场景要你自己动手，照着做{which}：', 'gold'),
                         *('tellraw @s ' + _text(step, 'aqua') for step in steps),
                         'tellraw @s ' + _text(f'{following}。没反应：{self.retry}。', 'yellow',
                                               command=f'function mcylab:steps/{self.id}' if several else None)])
        if not said:
            if self.life_area:
                said.append(['tellraw @s ' + _text(text, color) for text, color in
                             ((f'【{self.label}】生活区：自由逛看或打扰，没有脚本。', 'gold'),
                              (self.watch, 'aqua'),
                              ('按 M 打开菜单回大厅、重开或去别处。', 'yellow'))])
                return said
            # Until every hand scene has its steps, one that hands the player an item or is listed in HANDS_ON does not claim to run by
            # itself, unless it was seen to (RUNS_ALONE).
            spare = '给你的东西用不用都行。' if self.give else ''
            lines = ([(f'【{self.label}】自己会演，站着看就行。{spare}时间：{self.wait}。', 'gold'), (f'看点：{self.watch}', 'aqua'),
                      (f'没反应：{self.retry}。', 'yellow')] if watch_only(self) or self.id in RUNS_ALONE else
                     [(f'【{self.label}】看点：{self.watch}', 'aqua'), (f'预计：{self.wait}。没反应：{self.retry}。', 'yellow')])
            said.append(['tellraw @s ' + _text(text, color) for text, color in lines])
        return said

    def body(self):
        """Commands of ``scn/<id>``: the scenario itself, items for the player."""
        return self.lines + [f'give @s {g}' for g in self.give]


def surface_demo_lines(sid, lines):
    """Preset skin demonstrations face the observer; explicit body-region comparisons retain their regions."""
    result = []
    comparisons = {'wound_materials', 'thermal_body', 'wound_sources', 'wound_leak', 'hatless_monster', 'core_exposed'}
    for line in (part for entry in lines for part in (entry.splitlines() if isinstance(entry, str) else [entry])):
        if not isinstance(line,str):
            result.append(line)
            continue
        match = re.match(r'(yukkuri status set .+?) (marks\.(?:dirt|scars)|health\.mold) ',line)
        if match:
            result.append(match[1] + ' marks.face true')
        if sid not in comparisons and ' health.wound_at ' in line:
            line = re.sub(r'( health.wound_at )(side|back|top):',r'\1front:',line)
        result.append(line)
    return result


def own(name):
    """Make the executing player the owner of this scenario pet (a companion), the way the shop writes it."""
    return [f'data modify entity {sel(name)} {OWNED} set value {{Use:"companion"}}',
            f'data modify entity {sel(name)} {OWNED}.Owner set from entity @s UUID']


OPERATOR = '@p[name=MuseumOperator,distance=..128]'   # the check's own hand


def for_visitor(lines):
    """Scene lines about the player who starts it (``@s``): how its pets stand to it, the rules it gave them. A smoke run is started by a
    marker, which skips them."""
    return [f'execute if entity @s[type=minecraft:player] run {line}' for line in lines]


def for_operator(tick, lines):
    """The same lines for the check's hand, said once it has taken the pets over: the check starts from what the visitor gets."""
    return [(tick, f'execute as {OPERATOR} run {line}') for line in lines]


def close(name, score):
    """How close this pet is to ``@s`` (-100..100; from 10 it takes up an invitation to play). For the two functions above."""
    return f'yukkuri status relate {sel(name)} @s {score}'


def dread(name, score):
    """How much this pet fears ``@s`` (0..100; 50 as after a few blows). For the two functions above."""
    return f'yukkuri status fear {sel(name)} @s {score}'


def house_rules(name, mask, secret=None, shies=True):
    """This pet knows the house rules of ``@s`` (``mask``: HouseRule bits); with ``secret`` it broke that one 15 s ago, unseen. Without
    ``shies`` it does not give itself away when it meets the owner, and waits to be asked. For the two functions above."""
    told = f'HasRules:1b,RulesMask:{mask},RuleVersion:1,Version:1'
    guilt = f',Rule:"{secret}",Guilt:"SECRET",Evidence:0,At:1L,ReactAfter:{0 if shies else 99999999}L' if secret else ''
    lines = [f'data modify storage mcylab:rules c set value {{{told}{guilt}}}',
             *(f'data modify storage mcylab:rules c.{key} set from entity @s UUID' for key in ('RulesOwner', 'ToldOwner', *(('Owner',) if secret else ())))]
    if secret:
        lines += ['execute store result score #rules_now museum run time query gametime',
                  'scoreboard players remove #rules_now museum 300',
                  'execute if score #rules_now museum matches ..0 run scoreboard players set #rules_now museum 1',
                  'execute store result storage mcylab:rules c.At long 1 run scoreboard players get #rules_now museum']
    return [*lines, f'data modify entity {sel(name)} YukkuriPet.Conscience set from storage mcylab:rules c']


def pair_ready():
    return dict(nutrition=100, energy=100, hygiene=100)


S = []


def add(*args, **kw):
    scenario = Scenario(*args, **kw)
    S.append(scenario)
    BY_ID[scenario.field].scenarios.append(scenario)
    return scenario


def _uuid_text(sid, slot):
    return str(uuid.UUID(bytes=b''.join((n & 0xffffffff).to_bytes(4, 'big') for n in uid(sid, slot))))


DAY = {'time': 'noon'}
LEAD_ANY = 'tag @e[type=#mcylab:yukkuri,distance=..70,limit=1,sort=random] add scn_lead'


def kin_of(**parents):
    return ','.join(f'{role}:{uuid_nbt(u)}' for role, u in parents.items())


def set_status(name, key, value):
    return f'yukkuri status set {sel(name)} {key} {value}'

_PARTS_DIR = Path(__file__).with_name('museum_scenarios_parts')
_PARTS = (
    '01_wild_shelters.py',
    '02_vagrants_foraging.py',
    '03_settlements_meadow.py',
    '04_family_growth.py',
    '05_weather_predators.py',
    '06_house_town_street.py',
    '07_town_park_shop.py',
    '08_new_round_colony.py',
    '09_pond_core.py',
    '09b_factory_scenes.py',
    '09c_sweetness.py',
    '10_pond_life_topics.py',
    '11_smoke_verifiers_a.py',
    '12_smoke_verifiers_b.py',
    '13_fates_and_ends.py',
    '14_factory_slice.py',
    '15_life_areas.py',
    '16_life_marks.py',
)
for _part_name in _PARTS:
    _part_path = _PARTS_DIR / _part_name
    exec(compile(_part_path.read_text(encoding='utf-8'), str(_part_path), 'exec'), globals())
del _part_name, _part_path

# Scenes whose point needs the player's own hand even though the scene hands them no item: an option picked in the interaction
# wheel, a right-click, a rule toggled there, a prop broken or a doll picked up. A demo recorded without a player cannot show
# these, so they stay in the in-game playtest instead of being accepted from the inbox demo collection (lead.md).
HANDS_ON = frozenset("""
home_greedy pile_guard attack_witness doll_take return_jealousy kin_comfort sweet_sleep
rule_song_hold rule_song_sneak rule_song_interrupt rule_ask_innocent rule_question_lie rule_yard rule_dance_sneak
certify_bronze rump_dance rump_dance_shy rump_dance_loose rump_dance_aq
pet_call_come pet_call_follow pet_call_stay pet_call_nest pet_tidy_yard pet_answers pet_wake_scold pet_sandbox_yard
pet_ladder pet_ladder_innocent wheel_gripped wheel_carried wheel_verdict wheel_afar grip_kin grip_kin_wild
""".split())
assert HANDS_ON <= {s.id for s in S}, HANDS_ON - {s.id for s in S}
assert not any(s.give for s in S if s.id in HANDS_ON), 'an item already keeps the scene in the in-game playtest'
# Scenes that hand the player an item or stand in HANDS_ON, yet show all their text promises to a visitor who only stands there
# (measured with smoke_museum.py --as-played).
RUNS_ALONE = frozenset("""
den_mold_exile den_mold_child_exile den_mold_keep colony_mold_exile cold_stiff_negative need_tell nutrition_age hurt meet
first_toilet cold_stiff_reload adult_pairing pentup_heat alice_hunt aftermath_growth aftermath_depletion
magma_sole juice_bath park_rolling_toys leaf_swaddle family_nests graze remains_forms offering feed sweet_hold non_yukkuri_death
""".split())
assert RUNS_ALONE <= {s.id for s in S if not s.steps}, RUNS_ALONE - {s.id for s in S if not s.steps}
for _scene in S:
    _scene.hands_on = _scene.id in HANDS_ON or bool(_scene.steps)
del _scene


def watch_only(scene):
    """The player is handed nothing and asked to do nothing: a demo recorded without a player shows the whole scene."""
    return not scene.give and not scene.hands_on
