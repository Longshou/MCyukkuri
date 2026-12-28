"""The fields of the playground: open stretches of real ground, rebuilt from scratch by their own ``terrain`` function.

Ground is the flat world's own grass (top block y=63 over two layers of dirt, standing level y=64). A field's ``terrain``
lines put its whole box back into the starting state (the dirt under the turf, grass, features, empty air above and, where
scenes change it, the biome), so "clear this field" is: remove every recorded non-player entity together with the
world records the field left behind (``yukkuri clear``), then run the terrain again. Nothing else is ever left behind.

The scene menu lists fields by theme group (``GROUPS``).
"""
import json
import math
import random
import sys
from pathlib import Path

sys.dont_write_bytecode = True
from museum_dsl import furniture  # noqa: E402

GROUND = 63            # top block of the flat world
FEET = GROUND + 1
SKY = 82               # highest layer that is cleared again
# Theme groups, in menu order: (id, title).
GROUPS = [('wild', '野生与住所'), ('biome', '群系聚落'), ('family', '家庭与成长'), ('react', '天气、伤病与头饰'),
          ('aqua', '水生魔理沙'), ('house', '家油'), ('human', '人类社会'), ('misc', '物种与形态')]


def fill(x1, y1, z1, x2, y2, z2, block, mode=''):
    return f'fill {x1} {y1} {z1} {x2} {y2} {z2} {block}' + (' ' + mode if mode else '')


def fill_boxes(x1, y1, z1, x2, y2, z2, limit=30000):
    """Split along z so every box stays below the vanilla 32768 block limit."""
    per_slice = (x2 - x1 + 1) * (y2 - y1 + 1)
    step = max(1, limit // per_slice)
    z = z1
    while z <= z2:
        zz = min(z2, z + step - 1)
        yield x1, y1, z, x2, y2, zz
        z = zz + 1


def big_fill(x1, y1, z1, x2, y2, z2, block, mode='', limit=30000):
    return [fill(*box, block, mode) for box in fill_boxes(x1, y1, z1, x2, y2, z2, limit)]


def fillbiome_boxes(x1, z1, x2, z2, biome, y1=56, y2=100, limit=30000):
    per_slice = (x2 - x1 + 1) * (y2 - y1 + 1)
    step = max(1, limit // per_slice)
    out, z = [], z1
    while z <= z2:
        zz = min(z2, z + step - 1)
        out.append(f'fillbiome {x1} {y1} {z} {x2} {y2} {zz} {biome}')
        z = zz + 1
    return out


class Field:
    reserved = False

    def __init__(self, fid, title, group, cx, cz, hx, hz, biome, ground='minecraft:grass_block', blurb='',
                 dimension='minecraft:overworld', source_dimension=None, base_y=FEET, load_ring=1):
        self.id, self.title, self.group, self.cx, self.cz, self.hx, self.hz = fid, title, group, cx, cz, hx, hz
        self.biome, self.ground, self.blurb = biome, ground, blurb
        self.dimension, self.source_dimension, self.base_y, self.load_ring = dimension, source_dimension, base_y, load_ring
        self.x1, self.x2, self.z1, self.z2 = cx - hx, cx + hx, cz - hz, cz + hz
        self.scenarios = []
        self.anchor = (cx, cz)    # default block the scenarios stand around

    def rect(self):
        x1, _, z1, x2, _, z2 = self.clear_box()
        return (x1, z1, x2, z2)

    def source_rect(self):
        return self.rect()

    def plot_rect(self, x, z):
        return self.x1, self.z1, self.x2, self.z2

    def chunks(self):
        x1, z1, x2, z2 = self.rect()
        # One chunk ring beyond the field by default: an actor that steps just past the edge in a chase must keep ticking
        # (a frozen body in an unloaded chunk reads as stuck). Fields with roaming/foraging actors may widen load_ring.
        ring = self.load_ring
        return {(x, z) for x in range((x1 // 16 - ring) * 16, (x2 // 16 + ring) * 16 + 1, 16)
                for z in range((z1 // 16 - ring) * 16, (z2 // 16 + ring) * 16 + 1, 16)}

    def source_chunks(self):
        x1, z1, x2, z2 = self.source_rect()
        return {(x, z) for x in range(x1 // 16 * 16, x2 // 16 * 16 + 1, 16)
                for z in range(z1 // 16 * 16, z2 // 16 * 16 + 1, 16)}

    def clear_box(self):
        """Region that ``yukkuri clear`` sweeps: the field and its margin."""
        return (self.x1 - 4, GROUND - 6, self.z1 - 4, self.x2 + 4, SKY + 8, self.z2 + 4)

    def base(self):
        x1, y1, z1, x2, y2, z2 = self.clear_box()
        out = big_fill(x1, y1, z1, x2, GROUND - 1, z2, 'minecraft:dirt')
        out += big_fill(x1, GROUND, z1, x2, GROUND, z2, self.ground)
        out += ['yukkuri clear air ' + ' '.join(map(str, box))
                for box in fill_boxes(x1, GROUND + 1, z1, x2, y2, z2)]
        out += fillbiome_boxes(x1, z1, x2, z2, self.biome, y1, y2)
        return out

    def terrain(self):
        return self.base() + self.features()

    def features(self):
        return []

    def biome_commands(self):
        """Biome of the whole field; run once when the map is built. Fields whose scenes change biomes restore them in their own
        terrain (the biome plots, the kotatsu plot)."""
        return fillbiome_boxes(self.x1 - 2, self.z1 - 2, self.x2 + 2, self.z2 + 2, self.biome)

    def spot(self, name):
        """Named places of a field: name -> (x, z) of the block a scenario stands around."""
        return self.spots[name]


# ----------------------------------------------------------------------------------------------- shared pieces
def tree(x, z, trunk='minecraft:oak_log', leaves='minecraft:oak_leaves', height=5, feet=FEET):
    top = feet + height
    return [fill(x - 2, top - 2, z - 2, x + 2, top - 1, z + 2, f'{leaves}[persistent=true]', 'keep'),
            fill(x - 1, top, z - 1, x + 1, top + 1, z + 1, f'{leaves}[persistent=true]', 'keep'),
            fill(x, feet, z, x, top, z, trunk)]


def scatter_trees(field, count, seed, keep_out=0, trunk='minecraft:oak_log', leaves='minecraft:oak_leaves', margin=4, avoid=(), rect=None,
                  ground=None):
    rng = random.Random(seed)
    x1, z1, x2, z2 = rect or (field.x1, field.z1, field.x2, field.z2)
    out, placed = [], []
    tries = 0
    while len(placed) < count and tries < 4000:
        tries += 1
        x = rng.randint(x1 + margin, x2 - margin)
        z = rng.randint(z1 + margin, z2 - margin)
        if math.hypot(x - (x1 + x2) / 2, z - (z1 + z2) / 2) < keep_out or any(abs(x - px) < 7 and abs(z - pz) < 7 for px, pz in placed):
            continue
        if any(ax1 - 3 <= x <= ax2 + 3 and az1 - 3 <= z <= az2 + 3 for ax1, az1, ax2, az2 in avoid):
            continue
        placed.append((x, z))
        out += tree(x, z, trunk, leaves, rng.randint(4, 6), feet=ground(x, z) if ground else FEET)
    return out


def grass_cover(x1, z1, x2, z2, block='minecraft:short_grass'):
    """A carpet of plants over bare grass (keep: only air cells are filled)."""
    return big_fill(x1, FEET, z1, x2, FEET, z2, block, 'keep')


def den(x0, door_z, half=2, length=5, wall='minecraft:dirt', top='minecraft:grass_block', wall_half=None):
    """A south-facing earth mound with a one-cell open notch at its south edge and a cavity behind it (the recipe the wild shelters
    recognise): the mound is ``2*wall_half+1`` wide and ``length+4`` deep, 4 high; the cavity ``2*half+1`` wide, ``length`` deep, 2 high,
    under a two-block roof. The doorway (first cavity cell, covered) is ``(x0, FEET, door_z - 1)``; the notch ``(x0, door_z)`` is open to the sky.
    Returns (commands, doorway)."""
    wall_half = half + 2 if wall_half is None else wall_half
    z1 = door_z - length - 3
    out = [fill(x0 - wall_half, FEET, z1, x0 + wall_half, FEET + 2, door_z, wall),
           fill(x0 - wall_half, FEET + 3, z1, x0 + wall_half, FEET + 3, door_z, top),
           fill(x0, FEET, door_z, x0, FEET + 3, door_z, 'minecraft:air'),
           fill(x0 - half, FEET, door_z - length, x0 + half, FEET + 1, door_z - 1, 'minecraft:air')]
    return out, (x0, FEET, door_z - 1)


def solid_mound(x0, z0, w=9, d=9, h=4, wall='minecraft:dirt', top='minecraft:grass_block'):
    """A plain earth mound without any hollow (stray yukkuri dig into it). (x0, z0) is its middle."""
    return [fill(x0 - w // 2, FEET, z0 - d // 2, x0 + w // 2, FEET + h - 2, z0 + d // 2, wall),
            fill(x0 - w // 2, FEET + h - 1, z0 - d // 2, x0 + w // 2, FEET + h - 1, z0 + d // 2, top)]


def roof(x0, z0, half=2, height=2, block='minecraft:stone_bricks'):
    """A (2*half+1) square roof on four pillars, open on all sides (shelter from rain, not a home)."""
    out = [fill(x0 - half, FEET + height, z0 - half, x0 + half, FEET + height, z0 + half, block)]
    for px in (x0 - half, x0 + half):
        for pz in (z0 - half, z0 + half):
            out.append(fill(px, FEET, pz, px, FEET + height - 1, pz, 'minecraft:stone_brick_wall'))
    return out


# ----------------------------------------------------------------------------------------------- wild shelters and foraging
class Dens(Field):
    """Wild shelters: four south-facing mounds side by side. Spot x is the notch column, z the notch row."""
    def __init__(self, *args, **kw):
        super().__init__(*args, **kw)
        z = self.cz + 6
        self.spots = {'family': (self.cx - 32, z), 'indep': (self.cx - 14, z), 'small': (self.cx + 4, z), 'big': (self.cx + 18, z)}
        self.doorways = {}
        self.cave_cmds = []
        x, dz = self.spots['family']
        cmds, self.doorways['family'] = den(x, dz)
        self.cave_cmds += cmds
        x, dz = self.spots['indep']
        cmds, self.doorways['indep'] = den(x, dz)
        self.cave_cmds += cmds
        x, dz = self.spots['small']          # three wide so an adult can turn beside every bed; stone: nothing diggable around it
        cmds, self.doorways['small'] = den(x, dz, half=1, length=5, wall='minecraft:stone', top='minecraft:stone', wall_half=2)
        self.cave_cmds += cmds
        x, dz = self.spots['big']            # 25 empty cells
        cmds, self.doorways['big'] = den(x, dz)
        self.cave_cmds += cmds
        self.anchor = self.spots['family']

    def features(self):
        # Grass over the whole field first (parents forage locally); the mound and cavity fills then overwrite it.
        return grass_cover(self.x1 + 1, self.z1 + 1, self.x2 - 1, self.z2 - 1) + self.cave_cmds + scatter_trees(self, 10, 61, margin=3, avoid=[(self.cx - 40, self.cz - 10, self.cx + 28, self.cz + 12)])


class Forage(Field):
    """Village verge on the north edge, with the wild-family mounds and meadow to the south."""
    def __init__(self, *args, **kw):
        super().__init__(*args, **kw)
        cx, cz = self.cx, self.cz
        self.dig_mound = solid_mound(cx - 28, cz)                       # x -32..-24, z -4..+4, 4 high
        self.forage_den, self.forage_door = den(cx + 4, cz + 6)         # a 5x5 hollow; its doorway is the first cavity cell
        self.spots = {'dig': (cx - 28, cz + 10), 'forage': (cx + 4, cz + 6), 'graze': (cx + 26, cz + 8),
                      'street': (cx, cz - 23), 'wall_tuck': (cx + 22, cz - 12)}
        self.anchor = self.spots['dig']

    def features(self):
        cx, cz = self.cx, self.cz
        # The nearby ground is already grazed; a family must walk to the outer meadows for a load.
        out = grass_cover(self.x1 + 1, self.z1 + 1, self.x2 - 1, self.z2 - 1)
        out += [fill(cx - 36, FEET, cz - 36, cx + 36, FEET, cz + 36, 'minecraft:air')]
        out += grass_cover(cx + 21, cz + 3, cx + 34, cz + 13)
        out += self.dig_mound + self.forage_den
        out += [fill(cx - 30, GROUND, cz - 25, cx + 30, GROUND, cz - 18, 'minecraft:cobblestone'),
                fill(cx - 10, FEET, cz - 30, cx + 10, FEET + 2, cz - 30, 'minecraft:oak_planks'),
                fill(cx - 11, FEET + 3, cz - 31, cx + 11, FEET + 3, cz - 29, 'minecraft:spruce_slab'),
                fill(cx - 15, FEET, cz - 17, cx - 15, FEET + 2, cz - 17, 'minecraft:oak_fence'),
                f'setblock {cx - 15} {FEET + 3} {cz - 17} minecraft:lantern']
        return out + scatter_trees(self, 8, 71, margin=3, avoid=[(cx - 36, cz - 32, cx + 32, cz + 14)])


# ----------------------------------------------------------------------------------------------- biome settlements
BIOME_PLOTS = [  # id, biome, ground block, trunk, leaves, title, hill block (None: flat plot)
    # the season follows the biome (docs/FEATURES.md); the forest village digs into its hill, the plains one stands on flat ground
    # with earth mounds, and each hill band shows its own site profile
    ('forest', 'minecraft:forest', 'minecraft:grass_block', 'minecraft:oak_log', 'minecraft:oak_leaves', '森林', 'minecraft:dirt'),
    ('plains', 'minecraft:plains', 'minecraft:grass_block', None, None, '平原', None),
    ('taiga', 'minecraft:taiga', 'minecraft:grass_block', 'minecraft:spruce_log', 'minecraft:spruce_leaves', '针叶林', 'minecraft:dirt'),
    ('cherry', 'minecraft:cherry_grove', 'minecraft:grass_block', 'minecraft:cherry_log', 'minecraft:cherry_leaves', '樱花林', 'minecraft:dirt'),
    ('hills', 'minecraft:windswept_hills', 'minecraft:grass_block', 'minecraft:spruce_log', 'minecraft:spruce_leaves', '风袭丘陵', 'minecraft:stone'),
    ('savanna', 'minecraft:savanna', 'minecraft:grass_block', 'minecraft:acacia_log', 'minecraft:acacia_leaves', '热带草原', 'minecraft:coarse_dirt'),
    # no settlement generates in these two (docs/FEATURES.md): flat plots for the cold / hot season scenes
    ('snow', 'minecraft:snowy_plains', 'minecraft:snow_block', 'minecraft:spruce_log', 'minecraft:spruce_leaves', '雪原', None),
    ('desert', 'minecraft:desert', 'minecraft:sand', None, None, '沙漠', None),
]
COLONY_PLOTS = [  # the plains village of the colony scenes and, 64 blocks east, the empty village it migrates to
    ('colony', 'minecraft:plains', 'minecraft:grass_block', None, None, '族群', None),
    ('colony_dest', 'minecraft:plains', 'minecraft:grass_block', None, None, '迁徙新址', None),
]


class Biomes(Field):
    """63x63 plots in a grid of ``cols`` columns, one biome each; a plot holds a whole village (SiteTier.VILLAGE.bound 29), so
    neighbours never share ground. Plots with a hill block have a slope rising in their north part, its foot five blocks north of
    the plot centre, so a settlement spawned at the centre can dig its burrows into the bank; flat plots get earth mounds. Every
    clear puts the plots' ground, hill, trees and biomes back."""
    HILL_FOOT = 5          # blocks north of the plot centre where the slope begins
    HILL_TOP = 9           # height of the hill crest above the ground
    HALF = 31              # SiteTier.VILLAGE.bound (29, hedge plus meadow ring) and two more
    PITCH = 2 * HALF + 2

    def __init__(self, *args, plots, cols, **kw):
        super().__init__(*args, **kw)
        rows = -(-len(plots) // cols)
        self.plots = []
        for i, plot in enumerate(plots):
            px = self.cx - (cols - 1) * self.PITCH // 2 + i % cols * self.PITCH
            pz = self.cz - (rows - 1) * self.PITCH // 2 + i // cols * self.PITCH
            self.plots.append((plot, px, pz))
        self.spots = {plot[0]: (px, pz) for plot, px, pz in self.plots}
        assert self.PITCH > 2 * self.HALF and all(self.x1 <= x1 and x2 <= self.x2 and self.z1 <= z1 and z2 <= self.z2
                                                  for x1, z1, x2, z2 in (self.plot_rect(px, pz) for _, px, pz in self.plots))

    def plot_rect(self, px, pz):
        return px - self.HALF, pz - self.HALF, px + self.HALF, pz + self.HALF

    def hill_height(self, plot, px, pz, x, z):
        """Blocks of hill above the ground at (x, z): a wavy foot line, 0.8 block up per block (rock 0.9), a flat crest."""
        if not plot[6]:
            return 0
        foot = pz - self.HILL_FOOT + round(1.5 * math.sin((x - px) / 6.0 + px * .37))
        d = foot - z
        return 0 if d < 0 else min(self.HILL_TOP, int(d * (.9 if plot[6] == 'minecraft:stone' else .8)) + 1)

    def plot_base(self, plot, px, pz):
        x1, z1, x2, z2 = self.plot_rect(px, pz)
        out = big_fill(x1, GROUND - 3, z1, x2, GROUND - 1, z2, 'minecraft:sandstone' if 'sand' in plot[2] else 'minecraft:dirt')
        out += big_fill(x1, GROUND, z1, x2, GROUND, z2, plot[2])
        if plot[6]:
            # layer by layer in five-block strips; every layer is the hill block with turf on its exposed edge
            for xa in range(x1, x2 + 1, 5):
                xb = min(x2, xa + 4)
                xm = (xa + xb) // 2
                for k in range(1, self.HILL_TOP + 1):
                    edge = max((z for z in range(z1, z2 + 1) if self.hill_height(plot, px, pz, xm, z) >= k), default=None)
                    if edge is None:
                        continue
                    upper = max((z for z in range(z1, z2 + 1) if self.hill_height(plot, px, pz, xm, z) >= k + 1), default=z1 - 1)
                    if upper >= z1:
                        out.append(fill(xa, GROUND + k, z1, xb, GROUND + k, upper, plot[6]))
                    out.append(fill(xa, GROUND + k, upper + 1, xb, GROUND + k, edge, 'minecraft:grass_block'))
        return out

    def plot_ground(self, plot, px, pz):
        """Standing level of the plot's own ground (the hill included) at a column."""
        strip = lambda x: (x - (px - self.HALF)) // 5 * 5 + (px - self.HALF) + 2
        return lambda x, z: FEET + self.hill_height(plot, px, pz, min(px + self.HALF, strip(x)), z)

    def plot_features(self, plot, px, pz):
        trunk, leaves = plot[3], plot[4]
        if not trunk:
            return []
        return scatter_trees(self, 7, 91 + px + pz, margin=3, keep_out=20, trunk=trunk, leaves=leaves, rect=self.plot_rect(px, pz),
                             ground=self.plot_ground(plot, px, pz))

    def base(self):
        return super().base() + [c for plot, px, pz in self.plots for c in self.plot_base(plot, px, pz)]

    def features(self):
        # Clearing restores each plot's assigned vegetation and biome.
        return [c for plot, px, pz in self.plots for c in self.plot_features(plot, px, pz)] + self.biome_commands()

    def biome_commands(self):
        out = []
        for plot, px, pz in self.plots:
            x1, z1, x2, z2 = self.plot_rect(px, pz)
            out += fillbiome_boxes(x1, z1, x2, z2, plot[1])
        return out


# ----------------------------------------------------------------------------------------------- day life, family, weather
class Meadow(Field):
    """Daily life: a plain meadow with a few trees."""
    def features(self):
        # The broken-kotatsu scene turns the middle snowy; every clear puts plains back.
        return (scatter_trees(self, 8, 11, keep_out=22)
                + fillbiome_boxes(self.cx - 12, self.cz - 12, self.cx + 12, self.cz + 12, 'minecraft:plains'))


class Family(Field):
    """Birth and child care: a meadow with flowers; every scenario has its own corner."""
    def __init__(self, *args, **kw):
        super().__init__(*args, **kw)
        cx, cz = self.cx, self.cz
        self.spots = {'land_caught': (cx - 24, cz - 8), 'land_missed': (cx - 8, cz - 8), 'pet_birth': (cx + 8, cz - 8), 'feed': (cx + 24, cz - 8),
                      'first_toilet': (cx - 24, cz + 8), 'hurt_kin': (cx + 8, cz + 8), 'growth': (cx + 24, cz + 8),
                      'leaf_swaddle': (cx - 10, cz + 18), 'carry_home': (cx, cz - 17)}
        self.anchor = self.spots['land_caught']

    def features(self):
        rng = random.Random(3)
        out = []
        for _ in range(50):
            x, z = rng.randint(self.x1 + 2, self.x2 - 2), rng.randint(self.z1 + 2, self.z2 - 2)
            if all(abs(x - sx) > 5 or abs(z - sz) > 5 for sx, sz in self.spots.values()):
                out.append(f'setblock {x} {FEET} {z} ' + rng.choice(['minecraft:dandelion', 'minecraft:poppy', 'minecraft:short_grass', 'minecraft:short_grass']))
        return out + scatter_trees(self, 8, 13, keep_out=0, margin=3, avoid=[(sx - 5, sz - 5, sx + 5, sz + 5) for sx, sz in self.spots.values()] + [(self.spots['carry_home'][0] - 14, self.spots['carry_home'][1] - 5, self.spots['carry_home'][0] + 14, self.spots['carry_home'][1] + 11)])


class Weather(Field):
    """Weather and predators: bare plains (a clear line of sight), a stone roof on four pillars at the west and, far to the east, open ground."""
    def __init__(self, *args, **kw):
        super().__init__(*args, **kw)
        cx, cz = self.cx, self.cz
        self.roof_at = (cx - 22, cz)
        self.spots = {'shelter': (cx - 22 + 28, cz - 6), 'open': (cx + 26, cz - 6), 'pred': (cx + 2, cz + 14), 'dry_life': (cx, cz - 12),
                      'roaming': (cx, cz), 'roof': self.roof_at}
        self.anchor = self.spots['shelter']

    def features(self):
        return roof(*self.roof_at, half=4)


class Grove(Field):
    """Forest clearing, with log shelves under the crowns of the two central oaks."""

    def __init__(self, *args, **kw):
        super().__init__(*args, **kw)
        self.spots = {'spawn': (self.cx - 8, self.cz - 8), 'build': (self.cx + 7, self.cz - 9)}

    def features(self):
        cx, cz = self.cx, self.cz
        out = grass_cover(cx - 5, cz - 3, cx + 5, cz + 8)
        out.append(fill(cx - 36, GROUND, cz + 29, cx + 36, GROUND, cz + 29, 'minecraft:dirt_path'))
        for rise in range(4):
            r = 6 - rise
            out.append(fill(cx + 28 - r, FEET + rise, cz + 24 - r, cx + 28 + r, FEET + rise,
                            cz + 24 + r, 'minecraft:grass_block'))
        for dx, dz, height, branch, side in [(-11, -8, 11, 5, 1), (11, -9, 13, 7, -1)]:
            x, z = cx + dx, cz + dz
            lo, hi = sorted((x + side, x + 4 * side))
            inner, tip = sorted((x + 2 * side, x + 4 * side))
            out += [fill(x, FEET, z, x, FEET + height - 1, z, 'minecraft:oak_log'),
                    fill(lo, FEET + branch, z, hi, FEET + branch, z + 1, 'minecraft:oak_log[axis=x]'),
                    fill(inner, FEET + branch + 3, z - 1, tip, FEET + branch + 3, z + 2, 'minecraft:oak_leaves[persistent=true]'),
                    fill(x - 3, FEET + height - 3, z - 3, x + 3, FEET + height - 2, z + 3,
                         'minecraft:oak_leaves[persistent=true]', 'keep'),
                    fill(x - 2, FEET + height - 1, z - 2, x + 2, FEET + height, z + 2,
                         'minecraft:oak_leaves[persistent=true]', 'keep'),
                    fill(x + 3 * side, FEET + branch - 1, z + 2, x + 3 * side, FEET + branch - 1, z + 4,
                         'minecraft:oak_leaves[persistent=true]')]
        for dx, dz, height in [(-25, 13, 9), (24, -17, 10)]:
            x, z = cx + dx, cz + dz
            out += [fill(x, FEET, z, x + 1, FEET + height - 1, z + 1, 'minecraft:dark_oak_log'),
                    fill(x - 3, FEET + height - 3, z - 3, x + 4, FEET + height - 2, z + 4,
                         'minecraft:dark_oak_leaves[persistent=true]', 'keep'),
                    fill(x - 2, FEET + height - 1, z - 2, x + 3, FEET + height, z + 3,
                         'minecraft:dark_oak_leaves[persistent=true]', 'keep')]
        for dx, dz, height in [(-28, -19, 12), (29, 4, 14)]:
            x, z = cx + dx, cz + dz
            out.append(fill(x, FEET, z, x, FEET + height - 1, z, 'minecraft:spruce_log'))
            for y, r in [(height - 8, 3), (height - 5, 2), (height - 3, 2), (height - 1, 1), (height, 0)]:
                out.append(fill(x - r, FEET + y, z - r, x + r, FEET + y, z + r,
                                'minecraft:spruce_leaves[persistent=true]', 'keep'))
        for dx, dz, height in [(-19, 6, 5), (15, 11, 6), (-5, 18, 5), (4, -21, 6)]:
            out += tree(cx + dx, cz + dz, height=height)
        return out


class Open(Field):
    """Bare ground with a few trees along the edges: nothing to eat, nothing to hide behind (injuries and remains, headwear)."""
    def features(self):
        return scatter_trees(self, 6, 23, keep_out=min(self.hx, self.hz) - 2, margin=3)


class Species(Field):
    """Species traits and rare forms: open ground; the kotatsu plot in the south-east is put back to plains by every clear
    (its scenarios turn it snowy or desert)."""
    def __init__(self, *args, **kw):
        super().__init__(*args, **kw)
        cx, cz = self.cx, self.cz
        self.spots = {'lineup': (cx - 12, cz - 12), 'patchouli': (cx + 14, cz - 12), 'race': (cx - 22, cz + 10), 'sumo': (cx - 2, cz + 10),
                      'kotatsu': (cx + 22, cz + 12)}
        self.anchor = (cx, cz)

    def features(self):
        kx, kz = self.spots['kotatsu']
        return (scatter_trees(self, 6, 29, margin=3, avoid=[(x - 8, z - 6, x + 8, z + 6) for x, z in self.spots.values()])
                + fillbiome_boxes(kx - 12, kz - 12, kx + 12, kz + 12, 'minecraft:plains'))


class Pond(Field):
    """A pond with a gently sloping shore on its west side. Water blocks are source blocks on the ground layer (y=63) or deeper,
    so a standing yukkuri on the bank (feet y=64) is exactly one block above the water surface cell."""
    RX, RZ = 15, 11

    def __init__(self, *args, **kw):
        super().__init__(*args, **kw)
        self.px, self.pz = self.cx + 4, self.cz
        # first water cell on the row z=pz, scanned from the west
        x = self.px - self.RX - 3
        while self.depth(x, self.pz) == 0:
            x += 1
        self.water = (x, GROUND, self.pz)
        self.bank = (x - 1, FEET, self.pz)
        self.anchor = (self.bank[0], self.bank[2])

    def depth(self, x, z):
        d = ((x - self.px) / self.RX) ** 2 + ((z - self.pz) / self.RZ) ** 2
        if d >= 1:
            return 0
        return 1 + int(3 * (1 - d) ** .5)      # 1 at the rim .. 4 in the middle

    def features(self):
        # Shared bank inlet and a real bank tree: the family uses this shore and the tree's dry cover when returning home. The
        # tree stands south of the shore views so its trunk never cuts a scene's sight line to the bank and the boats.
        z = self.pz + 7
        x = self.px - self.RX - 3
        while self.depth(x, z) == 0 or self.depth(x, z + 1) == 0:
            x += 1
        out = [fill(x - 2, GROUND, z, x - 1, GROUND, z + 1, 'minecraft:water'),
               *tree(self.px - self.RX + 3, self.pz + 12, height=5)]
        for x in range(self.px - self.RX - 2, self.px + self.RX + 3):
            run = None
            for z in range(self.pz - self.RZ - 2, self.pz + self.RZ + 3):
                depth = self.depth(x, z)
                if run and run[0] == depth:
                    run[2] = z
                    continue
                if run:
                    out += self._column(x, *run)
                run = [depth, z, z]
            if run:
                out += self._column(x, *run)
        return out

    def terrain(self):
        # Clearing also removes the preceding winter scene's biome before another family arrives.
        return super().terrain() + self.biome_commands()

    def _column(self, x, depth, z1, z2):
        if depth == 0:
            return []
        return [fill(x, GROUND - depth + 1, z1, x, GROUND, z2, 'minecraft:water')]


class House(Field):
    """A human house with life in it: a bed, kitchen, table, a sheep pen and two hidden corners (walls on two sides, furniture on the
    third, open on the fourth). The whole interior lies inside one aligned 16x16x8 activity cell (see HOUSE_ECOLOGY): x and z are chosen
    so that cx = 8 (mod 16) and cz = 8 (mod 16). East of the cottage sits the fenced pet sandbox yard (spot ``sandbox_yard``)."""
    HX, HZ = 6, 5

    def __init__(self, *args, **kw):
        super().__init__(*args, **kw)
        assert self.cx % 16 == 8 and self.cz % 16 == 8, (self.cx, self.cz)
        self.corners = [(self.cx - self.HX + 1, self.cz - self.HZ + 1), (self.cx + self.HX - 1, self.cz - self.HZ + 1)]
        self.anchor = (self.cx, self.cz - 2)     # a free floor cell inside, between the table and the north wall
        self.spots = {'house': self.anchor, 'sandbox_yard': (self.cx + 36, self.cz + 14)}

    def _sandbox_yard(self):
        """23x19 fenced pet sandbox yard (vanilla blocks only): north 9x7 living cottage with glass windows and solid walls,
        west 5x7 rain-cover tool shed with water cauldron for wash_cloth refill, east 5x7 shade canopy, southwest 3x3 cobble pad,
        south double gate with 6-block outer lawn, and north 24-block departure path."""
        sx, sz = self.spots['sandbox_yard']
        c = _Canvas(sx, sz)
        log = 'minecraft:stripped_oak_log[axis=y]'
        planks = 'minecraft:oak_planks'
        lamp = 'minecraft:lantern[hanging=false]'
        hanging = 'minecraft:lantern[hanging=true]'
        # Ground surfaces (dy=0 is GROUND): cottage planks, tool-shed stone, southwest cobble pad, entry & departure paths.
        c.box(-5, 0, -9, 3, 0, -3, planks)
        c.box(-11, 0, -3, -7, 0, 3, 'minecraft:stone_bricks')
        c.box(-10, 0, 5, -8, 0, 7, 'minecraft:cobblestone')
        c.box(-1, 0, 6, 0, 0, 13, 'minecraft:dirt_path')
        c.box(6, 0, -30, 7, 0, -9, 'minecraft:dirt_path')
        c.box(5, 0, -33, 8, 0, -31, 'minecraft:cobblestone')
        # North living cottage (9x7: dx -5..+3, dz -9..-3; interior dx -4..+2, dz -8..-4).
        for x in (-5, 3):
            for z in (-9, -3):
                c.box(x, 1, z, x, 3, z, log)
        c.box(-4, 1, -9, 2, 3, -9, planks)
        c.box(-5, 1, -8, -5, 3, -4, planks)
        c.box(3, 1, -8, 3, 3, -4, planks)
        for x in (-4, 2):
            c.box(x, 1, -3, x, 3, -3, planks)
        for x in (-3, -2, 0, 1):
            c.box(x, 1, -3, x, 2, -3, 'minecraft:glass')
            c.put(x, 3, -3, planks)
        c.put(-1, 1, -3, 'minecraft:oak_door[facing=south,hinge=left,half=lower,open=true]')
        c.put(-1, 2, -3, 'minecraft:oak_door[facing=south,hinge=left,half=upper,open=true]')
        c.put(-1, 3, -3, planks)
        c.box(-5, 4, -9, 3, 4, -3, 'minecraft:spruce_planks')
        c.put(-3, 3, -6, hanging)
        c.put(1, 3, -6, hanging)
        # West rain-cover tool shed (5x7: dx -11..-7, dz -3..+3), water cauldron for wash_cloth refill (no flowing water).
        for x in (-11, -7):
            for z in (-3, 3):
                c.box(x, 1, z, x, 3, z, log)
        c.box(-11, 1, -2, -11, 3, 2, planks)
        c.box(-11, 4, -3, -7, 4, 3, 'minecraft:spruce_slab[type=bottom]')
        c.put(-9, 3, 0, hanging)
        c.put(-10, 1, -2, 'minecraft:water_cauldron[level=3]')
        # East shade canopy (5x7: dx +6..+10, dz -3..+3).
        for x in (6, 10):
            for z in (-3, 3):
                c.box(x, 1, z, x, 3, z, log)
        c.box(6, 4, -3, 10, 4, 3, 'minecraft:oak_slab[type=bottom]')
        c.put(8, 3, 0, hanging)
        # Perimeter fence (23x19: dx -11..+11, dz -9..+9) with south and north openable double gates.
        for x, z in ((-11, -9), (11, -9), (-11, 9), (11, 9)):
            c.put(x, 1, z, log)
        for x, z in ((-2, 9), (1, 9), (5, -9), (8, -9)):
            c.box(x, 1, z, x, 2, z, log)
            c.put(x, 3, z, lamp)
        for x in (-1, 0):
            c.put(x, 1, 9, 'minecraft:oak_fence_gate[facing=south,open=false]')
        for x in (6, 7):
            c.put(x, 1, -9, 'minecraft:oak_fence_gate[facing=north,open=false]')
        c.box(-11, 1, -8, -11, 1, -4, c.FENCE)
        c.box(-11, 1, 4, -11, 1, 8, c.FENCE)
        c.box(-10, 1, -9, -6, 1, -9, c.FENCE)
        c.put(4, 1, -9, c.FENCE)
        c.box(9, 1, -9, 10, 1, -9, c.FENCE)
        c.box(11, 1, -8, 11, 1, 8, c.FENCE)
        c.box(-10, 1, 9, -3, 1, 9, c.FENCE)
        c.box(2, 1, 9, 10, 1, 9, c.FENCE)
        # Southwest privacy corner around sb_bold's cobble pad (-10..-8, 5..7) for wall-muffled secret singing (Option B).
        # Leave (-6, 6) open so sb_bold has a clear 3-block east entry and owner_at/player approach never hit a dead-end wall.
        c.box(-10, 1, 4, -7, 3, 4, planks)
        c.box(-6, 1, 5, -6, 3, 5, planks)
        # North departure-path lamps (24 blocks north of the yard) and south outer-lawn corner lamps.
        for z in (-17, -25, -33):
            for x in (5, 8):
                c.box(x, 1, z, x, 2, z, c.FENCE)
                c.put(x, 3, z, lamp)
        for x in (-11, 11):
            c.box(x, 1, 15, x, 2, 15, c.FENCE)
            c.put(x, 3, 15, lamp)
        assert all(self.x1 <= sx + x <= self.x2 and self.z1 <= sz + z <= self.z2 for x, _, z in c.cells), 'sandbox yard outside house field'
        return c.commands()

    def features(self):
        cx, cz, hx, hz = self.cx, self.cz, self.HX, self.HZ
        x1, x2, z1, z2 = cx - hx, cx + hx, cz - hz, cz + hz
        out = [fill(x1 - 1, GROUND, z1 - 1, x2 + 1, GROUND, z2 + 1, 'minecraft:stone_bricks'),
               fill(x1, GROUND, z1, x2, GROUND, z2, 'minecraft:oak_planks'),
               fill(x1, FEET, z1, x2, FEET + 3, z2, 'minecraft:oak_planks', 'outline'),
               fill(x1 + 1, FEET, z1 + 1, x2 - 1, FEET + 3, z2 - 1, 'minecraft:air'),
               fill(x1 - 1, FEET + 4, z1 - 1, x2 + 1, FEET + 4, z2 + 1, 'minecraft:spruce_planks'),
               fill(cx - 1, FEET, z2, cx + 1, FEET + 2, z2, 'minecraft:air')]
        for wx in (cx - 3, cx + 3):
            out.append(fill(wx - 1, FEET + 1, z1, wx + 1, FEET + 2, z1, 'minecraft:glass'))
        for wz in (cz - 1, cz + 2):
            out += [fill(x1, FEET + 1, wz, x1, FEET + 2, wz, 'minecraft:glass'), fill(x2, FEET + 1, wz, x2, FEET + 2, wz, 'minecraft:glass')]
        out += [f'setblock {cx - 2} {FEET + 3} {cz} minecraft:lantern[hanging=true]', f'setblock {cx + 2} {FEET + 3} {cz + 1} minecraft:lantern[hanging=true]']
        # hidden corner 1 (north-west): wall north + west, a bookshelf east of the corner cell, open to the south
        (c1x, c1z), (c2x, c2z) = self.corners
        out += [fill(c1x + 1, FEET, c1z, c1x + 1, FEET + 1, c1z, 'minecraft:bookshelf'),
                # corner 2 (north-east): wall north + east, a chest west of the corner cell, open to the south
                f'setblock {c2x - 1} {FEET} {c2z} minecraft:chest[facing=south]', f'setblock {c2x - 1} {FEET + 1} {c2z} minecraft:barrel[facing=up]']
        # bed against the west wall (south part), kitchen along the south-east, table in the middle
        out += [f'setblock {x1 + 1} {FEET} {cz + 2} minecraft:red_bed[facing=north,part=head]', f'setblock {x1 + 1} {FEET} {cz + 3} minecraft:red_bed[facing=north,part=foot]']
        out += [f'setblock {x2 - 1} {FEET} {cz + 3} minecraft:furnace[facing=west]', f'setblock {x2 - 1} {FEET} {cz + 2} minecraft:smoker[facing=west]',
                f'setblock {x2 - 1} {FEET} {cz + 1} minecraft:crafting_table', f'setblock {x2 - 1} {FEET} {cz} minecraft:cauldron']
        out += furniture('table', FEET, [(cx, cz)], relative=False)
        out += furniture('bench', FEET, [(cx - 1, cz)], 'z', relative=False) + furniture('bench', FEET, [(cx + 1, cz)], 'z', relative=False)
        # a small fenced pen with a sheep to shear, south-west of the house
        out += [fill(x1 - 8, FEET, cz - 1, x1 - 4, FEET, cz - 1, 'minecraft:oak_fence'),
                fill(x1 - 8, FEET, cz + 3, x1 - 4, FEET, cz + 3, 'minecraft:oak_fence'),
                fill(x1 - 8, FEET, cz, x1 - 8, FEET, cz + 2, 'minecraft:oak_fence'),
                fill(x1 - 4, FEET, cz, x1 - 4, FEET, cz + 2, 'minecraft:oak_fence'),
                f'setblock {x1 - 6} {FEET} {cz + 3} minecraft:oak_fence_gate[facing=south]']
        out += [f'kill @e[type=minecraft:sheep,tag=scn_prop,x={x1 - 6},y={FEET},z={cz + 1},distance=..4]',
                f'summon minecraft:sheep {x1 - 5.5} {FEET} {cz + 1.5} {{Tags:["scn_prop"],PersistenceRequired:1b}}']
        out += scatter_trees(self, 4, 5, keep_out=0, margin=3, avoid=[(x1 - 10, z1 - 3, x2 + 3, z2 + 3)],
                             rect=(cx - 22, cz - 18, cx + 22, cz + 18))
        out += self._sandbox_yard()
        return out


# ----------------------------------------------------------------------------------------------- human society
class Town(Field):
    def features(self):
        out = [fill(self.cx - 1, GROUND, self.z1, self.cx + 1, GROUND, self.z2, 'minecraft:dirt_path'),
               fill(self.x1, GROUND, self.cz - 1, self.x2, GROUND, self.cz + 1, 'minecraft:dirt_path')]
        for px in (self.cx - 8, self.cx + 8):
            for pz in (self.cz - 8, self.cz + 8):
                out += [fill(px, FEET, pz, px, FEET + 2, pz, 'minecraft:oak_fence'), f'setblock {px} {FEET + 3} {pz} minecraft:lantern']
        for bx in (self.cx - 12, self.cx + 12):
            out += furniture('bench', FEET, [(bx, self.cz + 3), (bx + 1, self.cz + 3)], relative=False)
        out += tree(self.cx - 16, self.cz - 16) + tree(self.cx + 16, self.cz + 16) + tree(self.cx - 16, self.cz + 16, height=4) + tree(self.cx + 16, self.cz - 16, height=4)
        return out


class Lot(Field):
    """An empty building lot with a street along its south edge. A scene clears it before placing the building with ``human build``.
    ``pads`` are the entrance x offsets from the centre (one building per pad); the entrance row is 17 blocks south of the centre."""
    def __init__(self, *args, pads=(0,), **kw):
        super().__init__(*args, **kw)
        self.pads = pads
        self.entrance_z = self.cz + 17
        self.spots = {}

    def features(self):
        return [fill(self.x1, GROUND, self.entrance_z + 1, self.x2, GROUND, self.entrance_z + 3, 'minecraft:dirt_path')]


class Village(Field):
    styles = [('plains', 'minecraft:plains', '平原村庄'), ('desert', 'minecraft:desert', '沙漠村庄'),
              ('savanna', 'minecraft:savanna', '热带草原村庄'), ('snowy', 'minecraft:snowy_plains', '雪原村庄'),
              ('taiga', 'minecraft:taiga', '针叶林村庄')]
    structure_files = tuple(
        Path(__file__).resolve().parents[1] / f'src/main/resources/data/minecraft/worldgen/structure/village_{style}.json'
        for style, _, _ in styles)

    def __init__(self, cx, cz):
        radius = max(json.loads(path.read_text(encoding='utf-8'))['max_distance_from_center'] for path in self.structure_files)
        shift = 16  # Cycle through origins one chunk apart.
        # The rotated town-centre midpoint can shift by 11 blocks. Beard adaptation inflates the placement box by 12.
        reach = radius + 11 + shift + 12
        half = (reach // 4 + 1) * 4  # Include the far edge and align biome paint to quart cells.
        super().__init__('village', '村庄城镇', 'human', cx, cz, half, half, 'minecraft:plains',
                         blurb='在平地生成五种村庄城镇，同一类型可轮换三种布局')
        self.x2 -= 1
        self.z2 -= 1
        self.origins = ((cx, cz), (cx + shift, cz), (cx, cz + shift))

    def clear_box(self):
        # Restore the flat preset's ground band; village pieces stand on the surface and levelling stops at solid ground.
        return self.x1 - 4, GROUND - 6, self.z1 - 4, self.x2 + 4, 319, self.z2 + 4

    def base(self):
        x1, y1, z1, x2, y2, z2 = self.clear_box()
        out = ['yukkuri clear air ' + ' '.join(map(str, box))
               for y in range(FEET, y2 + 1, 16) for box in fill_boxes(x1, y, z1, x2, y + 15, z2)]
        out += big_fill(x1, y1, z1, x2, GROUND - 3, z2, 'minecraft:stone')
        out += big_fill(x1, GROUND - 2, z1, x2, GROUND - 1, z2, 'minecraft:dirt')
        return out + big_fill(x1, GROUND, z1, x2, GROUND, z2, self.ground)

    def biome_commands(self, biome='minecraft:plains'):
        x1, z1, x2, z2 = self.rect()
        # Paint the surface band in chunk-aligned tiles so each chunk is rewritten and sent to clients only once.
        return [command for x in range(x1 // 32 * 32, x2 + 1, 32) for z in range(z1 // 16 * 16, z2 + 1, 16)
                for command in fillbiome_boxes(max(x1, x), max(z1, z), min(x2, x + 31), min(z2, z + 15), biome, 56, 103)]


class PlantSlice(Field):
    """The processing-plant slice: real machine blocks, overhead arm rails and vanilla carts on a stone floor (museum_plant_slice)."""
    def features(self):
        import museum_plant_slice
        return museum_plant_slice.features(self.cx, self.cz)


def _pick(options, x, z, salt=0):
    """A deterministic weighted choice per cell (the village palettes' ``pick``): options = ((block, weight), ...)."""
    total = sum(w for _, w in options)
    roll = ((x * 73856093) ^ (z * 19349663) ^ (salt * 83492791)) % 1009 / 1009 * total
    for block, weight in options:
        roll -= weight
        if roll < 0:
            return block
    return options[-1][0]


class _Canvas:
    """Blocks of an authored layout at (dx, dy, dz) from a centre, dy 0 being the ground layer. A cell is written once (a second write
    is an authoring clash) except by ``soft`` writes (paths, leaves, plants), which only fill empty cells. ``None`` keeps a cell clear."""
    FENCE = 'minecraft:oak_fence'
    LINKS = (FENCE, 'minecraft:stripped_oak_log[axis=y]')

    def __init__(self, cx, cz):
        self.cx, self.cz, self.cells = cx, cz, {}

    def put(self, x, y, z, block, soft=False):
        if (x, y, z) in self.cells:
            assert soft, f'park cell {(x, y, z)}: {self.cells[x, y, z]} and {block}'
            return
        self.cells[x, y, z] = block

    def box(self, x1, y1, z1, x2, y2, z2, block, soft=False):
        for x in range(x1, x2 + 1):
            for y in range(y1, y2 + 1):
                for z in range(z1, z2 + 1):
                    self.put(x, y, z, block, soft)

    def free(self, x, y, z):
        return (x, y, z) not in self.cells

    def state(self, x, y, z):
        """A fence joins its fence and post neighbours, written out as vanilla would update it."""
        block = self.cells[x, y, z]
        if block != self.FENCE:
            return block
        sides = [f'{d}={str(self.cells.get((x + dx, y, z + dz)) in self.LINKS).lower()}'
                 for d, (dx, dz) in (('north', (0, -1)), ('south', (0, 1)), ('west', (-1, 0)), ('east', (1, 0)))]
        return block + '[' + ','.join(sides) + ',waterlogged=false]'

    def commands(self):
        """One fill per run of equal blocks along x."""
        out, rows = [], {}
        for (x, y, z), block in self.cells.items():
            if block is not None:
                rows.setdefault((y, z), []).append(x)
        for (y, z), xs in sorted(rows.items()):
            xs.sort()
            start = prev = xs[0]
            for x in xs[1:] + [None]:
                if x == prev + 1 and self.state(x, y, z) == self.state(prev, y, z):
                    prev = x
                    continue
                out.append(fill(self.cx + start, GROUND + y, self.cz + z, self.cx + prev, GROUND + y, self.cz + z, self.state(start, y, z)))
                start = prev = x
        return out


class Park(Field):
    """A town park on a street, in the plains palette of the village main-street park (art/structures/human-world, author_civic.park):
    a street with sidewalks along the south, an oak fence with a five-wide gate, just inside it a picnic lawn and the playground corner,
    a path to a fountain plaza with benches, a roofed pavilion (rain cover) and tree groves at the back, hedges on the other three sides.
    The lots south of the street are lawn for the scenes' yards.

    Offsets (dx, dz) are from the centre, x east and z south. The four facilities face the street and are written as the blocks
    PlayItem.place sets (the pool filled), not through ``mcy_park_play`` markers, whose placement waits for loaded chunks and so raced
    the field's forceload release; a run enters from the north and leaves to the south, so those cells stay clear. Scenes summon their
    own landmarks: ``mcy_park_walk`` at ``walk``, ``mcy_yard_street`` at ``street``. An owner walks to the nearest landmark within its
    restriction (18 blocks of its home, a yard at ``yard``) and at a park landmark watches the facility nearest to it, the trampoline,
    from a bench 2..9 blocks away (the three-piece one just south of it is the nearest), else from a standing cell: its west side,
    its east side, in front (HumanStreet.beginLinger). The yard faces the gate: an owner's path search does not find the way round the fence from a lot further along the street."""
    FENCE, LANE = 6, (8, 10)
    FACILITIES = (('yukkuri_trampoline', 13, 0, 1), ('yukkuri_slide', 19, -1, 2), ('ceramic_tunnel', 25, 0, 1), ('yukkuri_pool', 30, 0, 1))
    WAIT = ((10, 0), (16, 0))   # the owner's standing cells beside the trampoline, used when no bench is in reach
    OFFSETS = {'gate': (0, 6), 'walk': (8, 1), 'picnic': (5, -1), 'fountain': (0, -13), 'pavilion': (-22, -13),
               'trampoline': (13, 0), 'slide': (19, -1), 'tunnel': (25, 0), 'pool': (30, 0), 'yard': (0, 16), 'street': (-6, 9)}
    VANTAGE = (4, 6, -150, 10)   # from the gate: the lot across the street, over the picnic lawn and playground to the fountain

    def __init__(self, *args, **kw):
        super().__init__(*args, **kw)
        self.spots = {name: (self.cx + dx, self.cz + dz) for name, (dx, dz) in self.OFFSETS.items()}
        self.anchor = self.spots['gate']

    def features(self):
        c = _Canvas(self.cx, self.cz)
        furn = []
        lane = (('minecraft:dirt_path', 86), ('minecraft:coarse_dirt', 8), ('minecraft:gravel', 6))
        paving = (('minecraft:cobblestone', 4), ('minecraft:stone', 3), ('minecraft:andesite', 3))
        flowers = (('minecraft:poppy', 1), ('minecraft:dandelion', 1), ('minecraft:oxeye_daisy', 1), ('minecraft:cornflower', 1),
                   ('minecraft:azure_bluet', 1), ('minecraft:allium', 1))
        log, leaves = 'minecraft:stripped_oak_log[axis=y]', 'minecraft:oak_leaves[persistent=true]'
        fx, fz = self.OFFSETS['fountain']
        px, pz = self.OFFSETS['pavilion']

        def lamp(x, z):
            c.box(x, 1, z, x, 3, z, c.FENCE)
            c.put(x, 4, z, 'minecraft:lantern[hanging=false]')

        def tree(x, z, height=5, kind='oak'):
            leaf = f'minecraft:{kind}_leaves[persistent=true]'
            c.box(x, 1, z, x, height + 1, z, f'minecraft:{kind}_log[axis=y]')
            c.box(x - 2, height - 1, z - 2, x + 2, height, z + 2, leaf, soft=True)
            c.box(x - 1, height + 1, z - 1, x + 1, height + 2, z + 1, leaf, soft=True)

        def seat(kind, cells, axis='x'):
            for x, z in cells:
                c.put(x, 1, z, None)
            furn.append((kind, [(self.cx + x, self.cz + z) for x, z in cells], axis))

        # Playground first: the facility boxes, their run cells, the owner's waiting cells and the walk landmark stay clear on grass.
        for kind, x, z, depth in self.FACILITIES:
            c.box(x - 1, 1, z - depth - 1, x + 1, 2, z - depth - 1, None)
            c.box(x - 1, 1, z + depth + 1, x + 1, 2, z + depth + 1, None)
            for dx in (-1, 0, 1):
                for dz in range(-depth, depth + 1):
                    for dy in (0, 1):
                        part = dx + 2 + 5 * (dz + 2) + 25 * dy        # PlayBlock.part, facing south
                        juice = '{Juice:4}' if kind == 'yukkuri_pool' and part == 12 else ''   # the tub starts full
                        c.put(x + dx, dy + 1, z + dz, f'mcyukkuri:{kind}[facing=south,part={part}]{juice}')
        for x, z in self.WAIT + (self.OFFSETS['walk'],):
            c.box(x, 1, z, x, 2, z, None, soft=True)
        clear_ground = {(x, z) for x, y, z in c.cells}
        # Fountain: a stone-brick basin of one block of water; the pillar's top spills four falls into it.
        c.box(fx - 3, 0, fz - 3, fx + 3, 0, fz + 3, 'minecraft:stone_bricks')
        c.put(fx, 1, fz, 'minecraft:chiseled_stone_bricks')
        c.put(fx, 2, fz, 'minecraft:stone_brick_wall[up=true,north=none,south=none,east=none,west=none,waterlogged=false]')
        c.put(fx, 3, fz, 'minecraft:water')
        c.box(fx - 2, 1, fz - 2, fx + 2, 1, fz + 2, 'minecraft:water', soft=True)
        c.box(fx - 3, 1, fz - 3, fx + 3, 1, fz + 3, 'minecraft:stone_bricks', soft=True)
        c.box(fx - 3, 2, fz - 3, fx + 3, 3, fz + 3, None, soft=True)
        # Pavilion: a 5x5 plank floor, four posts, a hipped oak roof, a bench and a lantern under it.
        c.box(px - 2, 0, pz - 2, px + 2, 0, pz + 2, 'minecraft:oak_planks')
        for x in (px - 2, px + 2):
            for z in (pz - 2, pz + 2):
                c.box(x, 1, z, x, 3, z, log)
        for y, r in ((4, 3), (5, 2)):
            for x in range(px - r, px + r + 1):
                for z in range(pz - r, pz + r + 1):
                    edge = [d for d, on in (('south', z == pz - r), ('north', z == pz + r), ('east', x == px - r), ('west', x == px + r)) if on]
                    c.put(x, y, z, 'minecraft:oak_planks' if not edge else 'minecraft:oak_slab[type=bottom]' if len(edge) > 1
                          else f'minecraft:oak_stairs[facing={edge[0]},half=bottom,shape=straight]')
        c.box(px - 1, 6, pz - 1, px + 1, 6, pz + 1, 'minecraft:oak_slab[type=bottom]')
        c.put(px, 3, pz, 'minecraft:lantern[hanging=true]')
        seat('bench', [(x, pz - 1) for x in (px - 1, px, px + 1)])
        # Street with sidewalks across the whole field.
        for x in range(-self.hx, self.hx + 1):
            for z in (self.FENCE + 1, self.LANE[1] + 1):
                c.put(x, 0, z, _pick(paving, self.cx + x, self.cz + z, 3))
            for z in range(self.LANE[0], self.LANE[1] + 1):
                c.put(x, 0, z, _pick(lane, self.cx + x, self.cz + z, 7))
        # The street side: an oak fence between log posts with the gate at x -2..2 and its two lanterns; hedges round the other sides.
        for x in range(-35, 36):
            if abs(x) > 2:
                c.put(x, 1, self.FENCE, log if abs(x) in (3, 19, 35) else c.FENCE)
        for x in (-3, 3):
            c.put(x, 2, self.FENCE, log)
            c.put(x, 3, self.FENCE, 'minecraft:lantern[hanging=false]')
        c.box(-35, 1, -27, 35, 1, -27, leaves)
        c.box(-35, 1, -26, -35, 1, self.FENCE - 1, leaves)
        c.box(35, 1, -26, 35, 1, self.FENCE - 1, leaves)
        # Paths: the gate spine of path blocks, the plaza paving, the worn lane block west to the pavilion and east to the playground.
        c.box(-1, 0, -5, 1, 0, self.FENCE, 'minecraft:dirt_path', soft=True)
        for x in range(fx - 7, fx + 8):
            for z in range(fz - 7, fz + 8):
                if (x - fx) ** 2 + (z - fz) ** 2 <= 56:
                    c.put(x, 0, z, _pick(paving, self.cx + x, self.cz + z, 5), soft=True)
        for x, z in ([(x, z) for x in range(px + 3, fx - 6) for z in (fz, fz + 1)] + [(x, z) for x in range(fx + 7, 24) for z in (fz, fz + 1)]
                     + [(x, z) for x in (22, 23) for z in range(fz + 2, -5)]):
            c.put(x, 0, z, _pick(lane, self.cx + x, self.cz + z, 7), soft=True)
        # Plaza: benches facing the fountain on three sides, lamps on the diagonals.
        seat('bench', [(x, fz - 7) for x in (-1, 0, 1)])
        seat('bench', [(-6, z) for z in (fz - 4, fz - 3, fz - 2)], 'z')
        seat('bench', [(6, z) for z in (fz - 4, fz - 3, fz - 2)], 'z')
        for x, z in [(-5, fz - 5), (5, fz - 5), (-5, fz + 5), (5, fz + 5)]:
            lamp(x, z)
        # Keep the grass east of the cloth clear for a resident approaching a pet from the trampoline.
        tree(4, -5)
        for x in range(4, 7):
            for z in (-2, -1):
                c.put(x, 1, z, 'minecraft:red_carpet' if (x + z) % 2 else 'minecraft:white_carpet')
        seat('table', [(4, 2), (4, 3)])
        seat('bench', [(3, 2), (3, 3)], 'z')
        seat('bench', [(5, 2), (5, 3)], 'z')
        lamp(-2, -1)
        lamp(2, -1)
        # Playground: a bench just south of the trampoline and one by the slide for the owners, and a lamp; along the east path a bench.
        seat('bench', [(x, 4) for x in (12, 13, 14)])
        seat('bench', [(x, 4) for x in (21, 22, 23)])
        lamp(16, 4)
        seat('bench', [(x, fz - 1) for x in (13, 14, 15)])
        lamp(24, fz - 1)
        # Flower garden west of the spine with a bench facing it, a big oak, a bin by the gate, shrubs along the fence.
        for x in range(-14, -5):
            for z in range(-3, 2):
                c.put(x, 1, z, _pick(flowers, x, z, 13))
        seat('bench', [(x, 3) for x in (-11, -10, -9)])
        c.put(-4, 1, 5, 'mcyukkuri:garbage_bin[facing=east,tipped=false]')
        for i, x in enumerate(range(-32, -16, 3)):
            shrub = ('rose_bush', 'lilac', 'peony')[i % 3]
            c.put(x, 1, 5, f'minecraft:{shrub}[half=lower]')
            c.put(x, 2, 5, f'minecraft:{shrub}[half=upper]')
        tree(-24, -1, 6)
        # Groves at the back, two trees framing the lots, lamps on the lot-side sidewalk.
        for x, z, height, kind in [(-30, -22, 5, 'oak'), (-16, -23, 6, 'birch'), (-31, -11, 5, 'birch'), (-11, -22, 5, 'oak'),
                                   (12, -22, 5, 'oak'), (21, -22, 6, 'birch'), (30, -23, 5, 'oak'), (30, -14, 5, 'birch'),
                                   (16, -18, 4, 'oak'), (31, -7, 4, 'oak'), (-32, 24, 5, 'oak'), (32, 24, 5, 'oak')]:
            tree(x, z, height, kind)
        for x in (-28, -12, 28):
            lamp(x, self.LANE[1] + 1)
        # Short grass and a few flowers over the open lawns, short grass on the lots.
        for x in range(-34, 35):
            for z in list(range(-26, self.FENCE)) + list(range(self.LANE[1] + 2, self.hz)):
                if c.free(x, 1, z) and c.free(x, 0, z):
                    roll = ((self.cx + x) * 73856093 ^ (self.cz + z) * 19349663) % 1009
                    if roll < 90:
                        c.put(x, 1, z, 'minecraft:short_grass')
                    elif roll < 115 and z < self.FENCE:
                        c.put(x, 1, z, _pick(flowers, x, z, 17))
        assert not clear_ground & {(x, z) for x, y, z in c.cells if y == 0}, 'the playground stands on the field grass'
        assert all(-self.hx <= x <= self.hx and -self.hz <= z <= self.hz for x, y, z in c.cells), 'park block outside the field'
        out = c.commands()
        for kind, cells, axis in furn:
            out += furniture(kind, FEET, cells, axis, relative=False)
        return out


class WildField(Field):
    """Real vanilla-noise terrain in a paired dimension: resets clone slices from the read-only source dimension."""
    def __init__(self, fid, title, group, cx, cz, hx, hz, biome, *, box, anchor, base_y,
                 dimension='mcylab:wild', source_dimension='mcylab:wild_source', blurb=''):
        super().__init__(fid, title, group, cx, cz, hx, hz, biome, blurb=blurb,
                         dimension=dimension, source_dimension=source_dimension, base_y=base_y)
        self._box = box
        self.anchor = anchor

    def clear_box(self):
        return self._box

    def terrain(self):
        x1, y1, z1, x2, y2, z2 = self._box
        slices = list(fill_boxes(x1, y1, z1, x2, y2, z2))
        cmds = [f'execute in {self.dimension} run clone from {self.source_dimension} '
                f'{bx1} {by1} {bz1} {bx2} {by2} {bz2} to {self.dimension} {bx1} {by1} {bz1}'
                for bx1, by1, bz1, bx2, by2, bz2 in slices]
        # Vanilla tree bee nests ignore disable_mob_generation and spawn bees inside the reset box.
        cmds += [f'execute in {self.dimension} run fill {bx1} {by1} {bz1} {bx2} {by2} {bz2} minecraft:air replace minecraft:bee_nest'
                 for bx1, by1, bz1, bx2, by2, bz2 in slices]
        cmds.append(f'execute in {self.dimension} run kill @e[type=minecraft:bee,'
                    f'x={x1},y={y1},z={z1},dx={x2 - x1},dy={y2 - y1},dz={z2 - z1}]')
        # Keep the read-only clone source empty so structure/ambient spawns never waste ticks during wild scenes.
        cmds.append(f'execute in {self.source_dimension} run kill @e[type=!minecraft:player,'
                    f'x={x1},y={y1},z={z1},dx={x2 - x1},dy={y2 - y1},dz={z2 - z1}]')
        return cmds

    def biome_commands(self):
        return []


FIELDS = [
    WildField('woodland', '林地', 'wild', 2, -81, 42, 30, 'minecraft:forest',
              box=(-56, 48, -120, 48, 135, -44), anchor=(-4, -100), base_y=68,
              blurb='真实森林与草甸坡地：生成器造出的一处聚落、一户独住家庭与东侧捕食种'),
    WildField('pond_wild', '林间池塘', 'wild', 104, -92, 40, 28, 'minecraft:forest',
              box=(64, 48, -128, 143, 103, -57), anchor=(96, -90), base_y=62,
              blurb='真实林间湖泊：两家水生魔理沙浮在平静湖湾，西岸一户陆生家庭'),
    WildField('village_park', '村庄公园', 'wild', -956, -1066, 44, 30, 'minecraft:plains',
              box=(-972, 56, -1088, -893, 95, -1009), anchor=(-946, -1061), base_y=70,
              blurb='真实平原村庄边缘与主街设施：公园游具、垃圾桶余粮、双纸箱屋、流浪油与路过居民'),
    WildField('riverbank', '河岸混居', 'wild', 98, 56, 40, 32, 'minecraft:birch_forest',
              box=(56, 48, 24, 135, 103, 95), anchor=(96, 56), base_y=62,
              blurb='真实河湾：陆生孕妇家庭、带幼崽家庭、独居老人与对岸帽船水生邻里'),
    WildField('village_wild', '族长村庄', 'wild', -176, 208, 44, 44, 'minecraft:birch_forest',
              box=(-232, 48, 152, -120, 127, 264), anchor=(-176, 208), base_y=78,
              blurb='真实白桦林地：有族长、族规、公仓、嗯嗯坑与四名赤油的村庄，东侧树梢栖着捕食种'),
    WildField('snow_wild', '雪原越冬', 'wild', 624, -176, 40, 40, 'minecraft:snowy_plains',
              box=(568, 48, -232, 680, 119, -120), anchor=(624, -176), base_y=73,
              blurb='真实雪原冬季群系：保暖洞穴与越冬存粮的小群聚落，雨天化雪'),
    Dens('den', '野外住所', 'wild', -900, 300, 44, 36, 'minecraft:plains', blurb='山坡洞穴一家三口、独立、搬往大洞'),
    Forage('forage', '流浪与觅食', 'wild', -750, 300, 96, 72, 'minecraft:plains', blurb='村边纸箱、垃圾桶与挡风处；另有野生家庭演示'),
    Biomes('biomes', '群系聚落', 'biome', -884, 468, 128, 64, 'minecraft:plains', plots=BIOME_PLOTS, cols=4,
           blurb='八个群系的聚落（春夏秋冬各有），各群系的住所、存粮与山脚聚落的嗯嗯坑、嗯嗯奴隶'),
    # 64 blocks of meadow north and south of the plots: the leader's hunting ground lies 32-64 blocks out (CommonHunt.RADIUS).
    Biomes('colony', '族群迁徙与族规', 'biome', -680, 468, 64, 64, 'minecraft:plains', plots=COLONY_PLOTS, cols=2,
           load_ring=3,
           blurb='有族长的村落：公共狩猎、黄昏分粮，全族带着赤油迁往东边的空村'),
    Meadow('meadow', '日常草地', 'family', -600, 300, 28, 28, 'minecraft:plains',
           blurb='回窝、相遇、受伤照料、饿了取食、厕所'),
    Family('family', '出生与成长', 'family', -450, 300, 36, 24, 'minecraft:plains', blurb='陆地接生、育儿、亲子舔舐、成长、宠物生产窝'),
    Weather('weather', '天气与捕食种', 'react', -300, 300, 44, 28, 'minecraft:plains', blurb='雨天躲雨、捕食种反应、挡捕食种、妖梦拔刀、脏污伤痕、橙汁'),
    Grove('grove', '捕食种林地', 'react', -300, 500, 40, 32, 'minecraft:forest', blurb='树冠生成、盘旋选树与衔枝筑巢'),
    Open('body', '伤病与遗体', 'react', -150, 500, 36, 28, 'minecraft:plains', blurb='受击部位、中枢外露与濒死、遗体腐败、食尸、临终遗言、请吃了我'),
    Open('headwear', '头饰与认知', 'react', 0, 500, 28, 24, 'minecraft:plains', blurb='头饰损坏自愈、碎裂拼回、失饰者认不出、鄙视、怪物、欺负'),
    Pond('pond', '池塘与河湾', 'aqua', -150, 300, 36, 28, 'minecraft:plains', blurb='水生魔理沙：出航返岸、亲子上船、落水自救与救援、岸边分娩、帽子翻覆与搁浅'),
    House('house', '家油人类屋', 'house', 8, 296, 56, 38, 'minecraft:plains', blurb='有人类活动的屋子：隐蔽墙角、搬入、筑巢、迁卵；东侧另有宠物自由试玩院'),
    Town('town', '街道', 'human', -900, 700, 36, 28, 'minecraft:plains', blurb='牵宠散步、喂野生油、鬼威惨、徽章、考试、相亲、运输'),
    Lot('shop', '商店', 'human', -750, 700, 26, 22, 'minecraft:plains', blurb='宠物店：临街展舱、捕食种房、后院放养，店员照料、补货、买卖'),
    PlantSlice('plant', '加工所', 'human', -600, 700, 30, 22, 'minecraft:plains',
               blurb='实际机械方块与矿车：吊臂装车、滚刷、剃毛、群处、定型成馒头，另有压榨槽线'),
    Park('park', '公园', 'human', -450, 700, 36, 28, 'minecraft:plains'),
    Village(384, 512),
    Species('species', '物种与稀有形态', 'misc', 150, 500, 36, 28, 'minecraft:plains', blurb='妖梦与楼观剑、稀有形态、暖桌魔理沙、帕琪呕吐、橙速度、魔理沙相扑'),
]
BY_ID = {f.id: f for f in FIELDS}
