"""Vocabulary of the playground scenarios: command-text helpers and real-individual spawn commands.

A scenario function runs ``positioned`` at its anchor (the block the individuals stand around), so every spawn
uses coordinates relative to it (``~dx ~ ~dz``). Nothing here touches the world; the functions only return
command strings that ``build_museum_full.py`` writes into the data pack.

Individuals are summoned the way the game would create them: ordinary AI, no NoAI, no invulnerability, no fixed
actor tag. Only the real starting state (hunger, tiredness, life stage, accessory, badge grade) is written into
their NBT; relationships, homes, conception and the like are set by ``yukkuri scenario ...`` afterwards.
"""
import hashlib
import json
import sys
from pathlib import Path

sys.dont_write_bytecode = True
from furniture_placement import joined as _joined, state as _state  # noqa: E402

SCN = 'scn'                 # tag carried by every scenario individual, item and prop entity
OBJ = 'museum'
PREDATOR_VARIANTS = ('remilia', 'flandre')   # YukkuriVariant.isPredator(); real remains carry it as "Predator"
HOLD_TICKS = 80             # every scene holds its mobs this long after the player arrives (3-2-1 on the action bar, released at the end); smoke times count from the start, so they carry it
MATURITY = 336000            # default loaded ticks from birth to maturity (family/GrowthTiming)
LIFESPAN = 1056000
# life stage -> (saved family stage, first age, next age, body scale)
STAGES = {'baby': ('BABY', 0, 72000, .18), 'child': ('JUVENILE', 72000, 216000, .40), 'teen': ('JUVENILE', 216000, 336000, .72)}
def aquatic_spawn(dx, dz, count=1):
    return f'yukkuri scenario spawn ~{dx} ~ ~{dz} {count}'


SCENE_LABEL_MARKER = 'mcyukkuri:scene_label'


def _text(value, color='white', insertion=None, command=None):
    body = {'text': value, 'color': color}
    if command:   # run by a click on the line in the open chat
        body['clickEvent'] = {'action': 'run_command', 'value': '/' + command}
    if insertion:
        body['insertion'] = insertion
    return json.dumps(body, ensure_ascii=False, separators=(',', ':'))


def scene_label_nbt(label):
    """SNBT fields for a display-only museum scene label (overhead tag visible, ignored by dialogue {self})."""
    return f'CustomName:{_q(_text(label, insertion=SCENE_LABEL_MARKER))},CustomNameVisible:1b'


def _q(value):
    return "'" + value.replace('\\', '\\\\').replace("'", "\\'") + "'"


def personality(intelligence=55, friendliness=70, boldness=55, attachment=60, self_control=70):
    """The five behavior axes in their authoritative saved order."""
    axes = (intelligence, friendliness, boldness, attachment, self_control)
    return ('Personality:{Version:1,Innate:[I;' + ','.join(str(v) for v in axes)
            + '],Experience:[I;0,0,0,0,0],ExperienceProgress:[I;0,0,0,0,0]}')


def uid(scenario, slot):
    """A fixed UUID (four signed ints) for one individual of one scenario, so that kin can be written into NBT before anything spawns."""
    digest = hashlib.md5(f'{scenario}/{slot}'.encode()).digest()
    return [int.from_bytes(digest[i:i + 4], 'big', signed=True) for i in range(0, 16, 4)]


def uuid_nbt(values):
    return '[I;' + ','.join(str(v) for v in values) + ']'


def family(stage, share=None, kin='', adult_scale=1):
    """YukkuriFamily compound. ``kin`` is extra text such as ``Mother:[I;..],Father:[I;..]`` (real parents written into NBT)."""
    extra = (',' + kin) if kin else ''
    if stage in STAGES:
        name, start, end, scale = STAGES[stage]
        value = (start + end) // 2 if share is None else min(end - 1, max(start, int(MATURITY * share)))
        return (f'YukkuriFamily:{{Version:2,Initialized:1b,Stage:"{name}",Age:{value}L,Nourishment:{value}L,Maturity:{MATURITY}L,'
                f'Lifespan:{LIFESPAN}L,AdultScale:1f,Scale:{scale}f{extra}}}')
    return (f'YukkuriFamily:{{Version:2,Initialized:1b,Stage:"ADULT",Age:{MATURITY * 2}L,Nourishment:{MATURITY * 2}L,Maturity:{MATURITY}L,'
            f'Lifespan:{LIFESPAN}L,AdultScale:{adult_scale}f,Scale:{adult_scale}f{extra}}}')


def tag(name):
    return f'{SCN}_{name}'


def sel(name, radius=48):
    """The scenario individual with this tag (the function runs positioned at the anchor)."""
    return f'@e[tag={tag(name)},distance=..{radius},limit=1]'


def sel_all(name, radius=48):
    return f'@e[tag={tag(name)},distance=..{radius}]'


def yk(kind, dx, dz, name, *, dy=0, stage='adult', share=None, yaw=180, label=None, nutrition=90, energy=95, bladder=0, urine=0, hygiene=100,
       rest_wait=1200, social_wait=2400, accessory=True, aquatic=False, grade=None, affection=None, boldness=55, lead=False,
       childhood=None, also=(), extra='', uuid=None, kin='', fam=None, form=None, congenital="NORMAL",
       intelligence=55, friendliness=70, attachment=60, self_control=70, kit=None, picky=None, identity=None,
       skills=None, cap=None, adult_scale=1, deibu=False):
    """``summon`` for one real yukkuri. ``name`` is its selector tag (scn_<name>); ``label`` an optional visible custom name.
    Varied actors require a fixed ``uid(scene, slot)``. Species, form, congenital shape and identity accept pools;
    the five axes, picky, nutrition and energy accept (lo, hi). Split multiline results before prefixing commands.
    grade: pet badge grade (1 bronze, 2 silver) written the way the shop writes a freshly issued badge.
    skills: ability keys mapped to practice points. cap: counting capacity.
    form: a subspecies kind (``SubspeciesLife.Kind``, e.g. LONGTAIL_CHEN) instead of NORMAL / AQUATIC_MARISA.
    kit: an item id tucked into the worn hat (a Marisa's stick, ``HatCustody`` Kit), as one picked up earlier would be."""
    variation = {}

    def pinned(key, value):
        if isinstance(value, (tuple, list)):
            variation[key] = [float(v) for v in value] if key in ('nutrition', 'energy') else value
            return value[0]
        return value

    intelligence = pinned('intelligence', intelligence)
    friendliness = pinned('friendliness', friendliness)
    boldness = pinned('boldness', boldness)
    attachment = pinned('attachment', attachment)
    self_control = pinned('self_control', self_control)
    picky = pinned('picky', picky)
    nutrition = pinned('nutrition', nutrition)
    energy = pinned('energy', energy)
    if isinstance(form, (tuple, list)):
        variation['form'], form = form, None
    if isinstance(congenital, (tuple, list)):
        variation['congenital'], congenital = congenital, 'NORMAL'
    if identity is not None:
        variation['identity'] = (identity,) if isinstance(identity, str) else identity
    pooled = isinstance(kind, (tuple, list))
    if (pooled or variation) and uuid is None:
        raise ValueError(f'{name}: varied actor requires a fixed UUID')
    tags = [SCN, tag(name)] + ([tag('lead')] if lead else []) + [tag(t) for t in also]
    parts = ['Tags:[' + ','.join(f'"{t}"' for t in tags) + ']', 'PersistenceRequired:1b', f'Rotation:[{float(yaw)}f,0f]']
    if label:
        parts.append(scene_label_nbt(label))
    parts.append('YukkuriLife:{' + f'Nutrition:{nutrition}f,Energy:{energy}f,Hygiene:{hygiene}f,Bladder:{bladder}f,Urine:{urine}f,Accessory:{1 if accessory else 0}b,'
                 f'RestWait:{rest_wait},SocialWait:{social_wait},' + personality(intelligence, friendliness, boldness, attachment, self_control)
                 + (f',HatCustody:{{State:"WORN",Kit:{{id:"{kit}",count:1}}}}' if kit else '')
                 + (f',Pickiness:{float(picky)}f' if picky is not None else '') + '}')
    parts.append('YukkuriFamily:{' + fam + (',' + kin if kin else '') + '}' if fam else family(stage, share, kin, adult_scale))
    if uuid:
        parts.append('UUID:' + uuid_nbt(uuid))
    parts.append('YukkuriSubspecies:{Initialized:1b,Kind:"' + (form or ('AQUATIC_MARISA' if aquatic else 'NORMAL')) + '",Congenital:"' + congenital + f'",Deibu:{int(deibu)}b}}')
    if affection is not None:
        parts.append(f'YukkuriDailyLife:{{Affection:{affection},Boredom:20}}')
    if childhood:
        parts.append('YukkuriChildhood:{' + childhood + '}')
    if grade is not None:
        parts.append('YukkuriPet:{Grade:' + str(grade) + ',Worn:1b,IssuedAt:0L,Source:3,'
                     'Cooldown:0,History:[],Permits:[]}')
        if skills is None:
            skills = dict.fromkeys(('wait', 'toilet', 'food_guard', 'greeting'), 5)
        if cap is None:
            cap = 5
    if skills is not None or cap is not None:
        points = ','.join(f'{key}:{value}' for key, value in (skills or {}).items())
        parts.append('YukkuriSkills:{Points:{' + points + '}' + (f',Cap:{cap}' if cap is not None else '') + '}')
    if extra:
        parts.append(extra)
    summon = f'yukkuri scenario summon "{",".join(kind)}"' if pooled else f'summon mcyukkuri:{kind}'
    command = f'{summon} ~{dx + .5} ~{dy} ~{dz + .5} {{' + ','.join(parts) + '}'
    if variation:
        spec = ','.join(f'{key}:{json.dumps(value, separators=(",", ":"))}' for key, value in variation.items())
        command += f'\nyukkuri scenario vary {sel(name)} {{{spec}}}'
    return command


def remains(dx, dz, name, *, variant='reimu', food=6, capacity=6, rot=0, ident=None, partner=None, offered_to=None, kept=False,
            accessory=True, core_hurt=False, dy=0, soak=0, cause=None, category=None, age='adult', scale=1, dimensions=None,
            food_left=None, sweetness=None):
    """Remains lying on the ground, in the form a real death leaves them (``RemainsEntity.snapshot``). ``rot`` is the decay clock
    (3600 stale, 10800 rotten; body/RemainsRot); ``soak`` the water clock (at size 1: 600 softened, 1600 dissolving, 2400 gone, body/RemainsWater); ``cause``/``category`` the
    damage ID and cause category a death of that kind stores; ``ident`` the dead one's UUID, which relatives recognise before making their
    own eating or guarding decision; ``age`` its age stage at death (baby, juvenile, subadult, adult); ``sweetness`` the dead body's own
    frozen sweetness (0-100, body/BodyFood#tastedSweetness) a predator's bite tastes (wp-pred-relish)."""
    stage = 2 if rot >= 10800 else 1 if rot >= 3600 else 0
    data = [f'Variant:"{variant}"', f'Model:"{variant}"', f'Predator:{1 if variant in PREDATOR_VARIANTS else 0}b', f'FoodRemaining:{food}f', f'FoodCapacity:{capacity}f', f'Rot:{rot}L', f'RotStage:{stage}',
            f'Accessory:{1 if accessory else 0}b', f'Kept:{1 if kept else 0}b', f'RenderScale:{scale}f', f'SourceScale:{scale}f', 'DiedAt:0L', f'Stage:"{age}"',
            'Body:{CoreHurt:' + ('1b' if core_hurt else '0b') + '}']
    if sweetness is not None:
        data.append(f'FoodSweetness:{sweetness}')
    if dimensions:
        width, height = dimensions
        data.extend([f'Width:{width}f', f'Height:{height}f'])
    if soak:
        data += [f'Soak:{soak}L', f'WaterStage:{2 if soak >= 1600 else 1 if soak >= 600 else 0}']
    if cause:
        data.append(f'Cause:"{cause}"')
    if category:
        data.append(f'CauseCategory:"{category}"')
    if ident:
        data.append('Identity:' + uuid_nbt(ident))
    if partner:
        data.append('Partner:' + uuid_nbt(partner))
    if offered_to:
        data += ['Offered:1b', 'OfferedTo:' + uuid_nbt(offered_to)]
    elif category == 'offered':
        data.append('Offered:1b')
    if food_left is not None:
        data.append(f'FoodLeft:{food_left}f')
    return (f'summon mcyukkuri:yukkuri_remains ~{dx + .5} ~{dy} ~{dz + .5} {{Tags:["{SCN}","{tag(name)}"],'
            'Remains:{id:"mcyukkuri:yukkuri_remains",count:1,components:{"minecraft:custom_data":{' + ','.join(data) + '}}}}')


def human(kind, dx, dz, name, job, *, yaw=180, label=None, attitude=1, grain=0, dy=0):
    tags = ','.join(f'"{t}"' for t in (SCN, tag(name)))
    parts = [f'Tags:[{tags}]', 'PersistenceRequired:1b', f'Rotation:[{float(yaw)}f,0f]', f'HumanJob:{job}',
             f'HumanAttitude:{attitude}', 'HumanInitialized:1b', f'CareFood:{grain}']
    if label:
        parts.append(scene_label_nbt(label))
    return f'summon mcyukkuri:{kind} ~{dx + .5} ~{dy} ~{dz + .5} {{' + ','.join(parts) + '}'


def item(item_id, count, dx, dz, name='item', dy=.05, *, lasting=False):
    """A loose stack on the ground, collected by ordinary pickup goals (or by the player). `lasting` keeps it past the five minutes
    an item entity lives (a long scene's finite food heap must not rot away under the chain it feeds)."""
    age = 'Age:-32768s,' if lasting else ''
    return (f'summon minecraft:item ~{dx + .5} ~{dy} ~{dz + .5} {{Tags:["{SCN}","{tag(name)}"],PickupDelay:0s,{age}Motion:[0d,0d,0d],'
            f'Item:{{id:"{item_id}",count:{count}}}}}')


def doll(item_id, dx, dz, name='doll', *, dy=0, yaw=180):
    """A doll standing in the world as a placeable prop; no walk-over takes it and a hand click gives it back."""
    return (f'summon mcyukkuri:placed_doll ~{dx + .5} ~{dy} ~{dz + .5} '
            f'{{Tags:["{SCN}","{tag(name)}"],Rotation:[{float(yaw)}f,0f],Item:{{id:"{item_id}",count:1}}}}')


def rolling_toy(item_id, dx, dz, name='toy', *, dy=0):
    """A round toy (yarn ball or glass marble) set in the world: rolls with inertia when pushed and is picked up on right-click."""
    return (f'summon mcyukkuri:rolling_toy ~{dx + .5} ~{dy} ~{dz + .5} '
            f'{{Tags:["{SCN}","{tag(name)}"],Item:{{id:"{item_id}",count:1}}}}')


def kept_treasure(item_id, dx, dz, owner, name='treasure', *, yaw=180):
    """One kept treasure lying flat on the ground, belonging to owner (a uid list); a hand click pops it out."""
    return (f'summon mcyukkuri:placed_treasure ~{dx} ~ ~{dz} {{Tags:["{SCN}","{tag(name)}"],Rotation:[{float(yaw)}f,0f],'
            f'Owner:{uuid_nbt(owner)},Item:{{id:"{item_id}",count:1}}}}')


def block(dx, dy, dz, state):
    return f'setblock ~{dx} ~{dy} ~{dz} {state}'


def yk_on_nest(kind, dx, dz, name, *, large=False, aerie=False, dy=0, **kwargs):
    """A real initial body on the authored cushion, centred on the placed blocks even at a fractional field anchor.
    ``aerie``: the predator's flat 2x2 platform (life/LargeNestBlock "predator_nest"), whose 3.0u collision top is
    generated (no care_collision.json entry to read, unlike the authored pet and wild large-nest shells). ``dy``: the
    tree or floor level the nest block itself sits on, added to the platform's own standing height."""
    if aerie:
        height = 3.0 / 16
    else:
        source = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/care_collision.json'
        shape = json.loads(source.read_text(encoding='utf-8'))['large_yukkuri_nest' if large else 'pet_nest_0']
        height = max(b[4] for b in shape['boxes'] if b[0] <= 0 <= b[2] and b[1] <= 0 <= b[3]) / 16
    offset = .5 if large or aerie else 0
    return '\n'.join('execute align xz run ' + line for line in yk(kind, dx + offset, dz + offset, name, dy=dy + height, **kwargs).splitlines())


def large_nest(dx, dz, block, *, dy=0):
    """A 2x2 family nest (life/LargeNestBlock) as the game places it: part 0 at (dx, dy, dz), parts 1-3 on the +x, +z and
    +x+z cells; its centre is the shared corner, ``yk`` offset (dx + .5, dy, dz + .5)."""
    return [f'setblock ~{dx + (part & 1)} ~{dy} ~{dz + (part >> 1)} {block}[part={part}]' for part in range(4)]


def box(dx1, dy1, dz1, dx2, dy2, dz2, state, mode=''):
    return f'fill ~{dx1} ~{dy1} ~{dz1} ~{dx2} ~{dy2} ~{dz2} {state}' + (' ' + mode if mode else '')


def furniture(kind, y, cells, axis='x', relative=True):
    """A wooden bench (along ``axis``; one cell is a stool) over the (x, z) cells, written with the joins the blocks compute; a
    table is a solid oak plank block at the same height. ``relative`` places at the scenario anchor, otherwise at world coordinates."""
    at = '~' if relative else ''
    if kind == 'table':
        return [f'setblock {at}{x} {at}{y} {at}{z} minecraft:oak_planks' for x, z in cells]
    return [f'setblock {at}{x} {at}{y} {at}{z} mcyukkuri:wooden_bench{_state(props)}'
            for (x, z), props in _joined('wooden_bench', cells, axis).items()]


def shed(dx, dz, half=2, height=3):
    """A small roofed shelter with a yukkuri nest in its middle (a nest needs a covered neighbouring standing cell)."""
    out = []
    for px in (dx - half, dx + half):
        for pz in (dz - half, dz + half):
            out.append(box(px, 0, pz, px, height - 1, pz, 'minecraft:oak_log'))
    out.append(box(dx - half, height, dz - half, dx + half, height, dz + half, 'minecraft:oak_planks'))
    out.append(block(dx, 0, dz, 'mcyukkuri:yukkuri_nest'))
    return out


def home(name, dx, dz):
    return f'yukkuri scenario home {sel(name)} ~{dx} ~ ~{dz}'


def say(text, color='aqua', radius=120):
    """Message to the players near the anchor (the scenario's own observer)."""
    return f'tellraw @a[distance=..{radius}] {_text(text, color)}'


def ticks(seconds):
    return int(seconds * 20)
