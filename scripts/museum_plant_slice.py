"""The processing-plant slice for the museum field ``plant``: a stone floor, two runnable lines of real machine blocks and their jobs.

Local coordinates: u east and v south of the field centre, h up from the standing level (FEET). The overhead rails of the arms run at
h = RAIL, one cell wide, along the lanes: the arm's claw can only reach what lies under its rail, so every pen is a one-body-wide lane.

 Line D (v = 0): pen lane u -27..-20 (4 bodies) -> arm A1 -> cart S0 (u -17) -> dry brush 2A (u -13) -> shaver 2B (u -9) -> S1 (u -6)
   -> arm A2 lifts the rider into the group room (u -4..3, console at u 4) and later lifts an admitted body onto the cart at S2 (u 8)
   -> S3 (u 13) -> arm A3 sets it on the stasis chiller (u 15, v 2, round a corner of the rail) -> hopper -> barrel (u 16, v 2).
 Line K (v = 14): pen lane u -27..-20 -> arm A4 -> cart S4 (u -17) -> S5 (u -9) -> arm A5 sets the rider into the press vat (u -5..-4)
   -> hopper under the vat -> barrel.
The slice is stone and iron bars only (no villager workstation, no power): the machines are placed blocks with block entity data.
"""
import sys
from pathlib import Path

sys.dont_write_bytecode = True
from museum_fields import FEET, GROUND, fill  # noqa: E402

RAIL = 6   # height of the arm rails and drive boxes over the standing level
LANE_BARS = 3


class Slice:
    def __init__(self, cx, cz):
        self.cx, self.cz = cx, cz
        self.out = []

    def x(self, u): return self.cx + u
    def z(self, v): return self.cz + v
    def y(self, h): return FEET + h

    def cell(self, u, h, v): return f'{self.x(u)} {self.y(h)} {self.z(v)}'

    def put(self, u, h, v, block): self.out.append(f'setblock {self.cell(u, h, v)} {block}')

    def line(self, u1, h1, v1, u2, h2, v2, block, mode=''):
        self.out.append(fill(self.x(min(u1, u2)), self.y(min(h1, h2)), self.z(min(v1, v2)),
                             self.x(max(u1, u2)), self.y(max(h1, h2)), self.z(max(v1, v2)), block, mode))

    def nbt(self, u, h, v, data): self.out.append(f'data merge block {self.cell(u, h, v)} {data}')

    # ------------------------------------------------------------------------------------------------ pieces
    def floor(self, u1, v1, u2, v2):
        self.out.append(fill(self.x(u1), GROUND, self.z(v1), self.x(u2), GROUND, self.z(v2), 'minecraft:stone_bricks'))

    def lane(self, u1, u2, v):
        """A one-body-wide pen: iron bars three high on both sides and at both ends; the floor is the stone."""
        self.line(u1 - 1, 0, v - 1, u2 + 1, LANE_BARS - 1, v - 1, 'minecraft:iron_bars')
        self.line(u1 - 1, 0, v + 1, u2 + 1, LANE_BARS - 1, v + 1, 'minecraft:iron_bars')
        self.line(u1 - 1, 0, v, u1 - 1, LANE_BARS - 1, v, 'minecraft:iron_bars')
        self.line(u2 + 1, 0, v, u2 + 1, LANE_BARS - 1, v, 'minecraft:iron_bars')

    def cart_rail(self, u1, u2, v):
        self.line(u1, 0, v, u2, 0, v, 'minecraft:rail[shape=east_west]')

    def arm(self, controller_u, last_u, v, jobs, posts=None):
        """A loading arm: the drive box at ``controller_u`` and rail cells out to ``last_u`` (east or west of it), shaped like the rails
        shape themselves from their neighbours (the last cell is an end stop)."""
        step = 1 if last_u > controller_u else -1
        cells = list(range(controller_u + step, last_u + step, step))
        self.put(controller_u, RAIL, v, 'mcyukkuri:loading_arm[working=false]')
        for index, u in enumerate(cells):
            last = index == len(cells) - 1
            shape = ('end_west' if step > 0 else 'end_east') if last else 'east_west'
            self.put(u, RAIL, v, f'mcyukkuri:loading_arm_rail[shape={shape}]')
        self.nbt(controller_u, RAIL, v, '{Jobs:[' + ','.join(jobs) + ']}')
        self.gantry(posts if posts is not None else [controller_u] + cells[3::4] + [cells[-1]], v)

    def gantry(self, us, v, sides=(-2, 2)):
        """Iron-bar posts from the floor to the rail height at v+-2 with a bar across to the rail cell: the portal frames that hold an
        arm's rail up (the cart lane and the lane between the posts stay clear)."""
        for u in us:
            for side in sides:
                self.line(u, 0, v + side, u, RAIL, v + side, 'minecraft:iron_bars')
                self.put(u, RAIL, v + side // 2, 'minecraft:iron_bars')

    def at(self, u, h, v):
        return f'[I;{self.x(u)},{self.y(h)},{self.z(v)}]'

    def load_job(self, pick, stop, nxt, v, gates=(), admit=False):
        (pu1, pu2), (su, nu) = pick, (stop, nxt)
        return ('{Kind:"LOAD",PickMin:' + self.at(pu1, 0, v) + ',PickMax:' + self.at(pu2, 0, v) + ',Stop:' + self.at(su, 0, v)
                + ',Next:' + self.at(nu, 0, v) + (',Admit:1b' if admit else '') + ',Gates:[' + ','.join(gates) + ']}')

    def unload_job(self, stop, drop, v, sink=None, gates=()):
        du, dh, dv = drop
        return ('{Kind:"UNLOAD",Stop:' + self.at(stop, 0, v) + ',Drop:' + f'[{self.x(du) + .5}d,{self.y(dh)}d,{self.z(dv) + .5}d]'
                + (',Sink:' + self.at(*sink) if sink else '') + ',Gates:[' + ','.join(gates) + ']}')

    def free(self, u, v): return '{Kind:"STOP_FREE",At:' + self.at(u, 0, v) + '}'
    def sink_free(self, u, h, v): return '{Kind:"SINK_FREE",At:' + self.at(u, h, v) + '}'
    def below(self, u1, u2, v, count):
        return '{Kind:"BELOW",At:' + self.at(u1, 0, v) + ',Max:' + self.at(u2, 1, v) + f',Count:{count}' + '}'

    def station(self, block, u, v, nxt_u):
        self.put(u, 2, v, f'mcyukkuri:{block}[facing=east,active=false]')
        self.nbt(u, 2, v, '{Next:' + self.at(nxt_u, 0, v) + '}')
        for side in (-1, 1):   # posts under the machine on both sides of the rail
            self.line(u, 0, v + side, u, 1, v + side, 'minecraft:iron_bars')

    # ------------------------------------------------------------------------------------------------ the two lines
    def build(self):
        self.floor(-29, -4, 19, 20)
        d, k = 0, 14
        # ---- line D
        self.lane(-27, -20, d)
        self.put(-18, 0, d, 'minecraft:stone_bricks')                     # the bumper behind S0
        self.cart_rail(-17, -6, d)                                         # S0 -17, 2A -13, 2B -9, S1 -6
        self.station('dry_brush_cleaner', -13, d, -9)
        self.station('auto_shaver', -9, d, -6)
        # the group room: walls on both sides of the lane, the S1 bumper doubling as the west wall, the console as the east wall
        self.line(-5, 0, d - 1, 4, 1, d - 1, 'minecraft:stone_bricks')
        self.line(-5, 0, d + 1, 4, 1, d + 1, 'minecraft:stone_bricks')
        self.line(-5, 2, d - 1, 4, 2, d - 1, 'minecraft:glass_pane')
        self.line(-5, 2, d + 1, 4, 2, d + 1, 'minecraft:glass_pane')
        self.line(-5, 0, d, -5, 2, d, 'minecraft:stone_bricks')
        self.put(4, 0, d, 'mcyukkuri:trauma_chamber[facing=west,stage=0]')
        self.line(4, 1, d, 4, 2, d, 'minecraft:stone_bricks')
        self.cart_rail(8, 13, d)                                           # S2 8 -> S3 13
        self.put(14, 0, d, 'minecraft:stone_bricks')                       # the bumper behind S3
        # the chiller stands round the corner of A3's rail (the rail turns south at u 15): hopper under it, barrel beside the hopper
        self.put(15, 0, d + 2, 'minecraft:hopper[facing=east]')
        self.put(15, 1, d + 2, 'mcyukkuri:stasis_chiller[facing=east,active=false]')
        self.put(16, 0, d + 2, 'minecraft:barrel[facing=up]')
        self.arm(-28, -17, d, [self.load_job((-27, -20), -17, -13, d,
                                             gates=(self.free(-13, d), self.free(-9, d), self.free(-6, d)))])
        self.arm(-7, 8, d, [self.unload_job(-6, (-2, 0, d), d, gates=(self.below(-4, 3, d, 6),)),
                            self.load_job((-4, 3), 8, 13, d, gates=(self.free(13, d), self.sink_free(15, 1, d + 2)), admit=True)])
        # arm A3: east along the cart lane's line, then a corner south (turntable) to the chiller
        self.put(12, RAIL, d, 'mcyukkuri:loading_arm[working=false]')
        self.put(13, RAIL, d, 'mcyukkuri:loading_arm_rail[shape=east_west]')
        self.put(14, RAIL, d, 'mcyukkuri:loading_arm_rail[shape=east_west]')
        self.put(15, RAIL, d, 'mcyukkuri:loading_arm_rail[shape=south_west]')
        self.put(15, RAIL, d + 1, 'mcyukkuri:loading_arm_rail[shape=north_south]')
        self.put(15, RAIL, d + 2, 'mcyukkuri:loading_arm_rail[shape=end_north]')
        self.nbt(12, RAIL, d, '{Jobs:[' + self.unload_job(13, (15, 2, d + 2), d, sink=(15, 1, d + 2)) + ']}')
        self.gantry([12], d)
        # the corner leg is held from the east only: a post west of it would stand in the stop cell's corridor (the claw clears every block near its path)
        self.line(17, 0, d + 1, 17, RAIL, d + 1, 'minecraft:iron_bars')
        self.put(16, RAIL, d + 1, 'minecraft:iron_bars')
        # ---- line K
        self.lane(-27, -20, k)
        self.put(-18, 0, k, 'minecraft:stone_bricks')
        self.cart_rail(-17, -9, k)                                          # S4 -17 -> S5 -9
        self.put(-8, 0, k, 'minecraft:stone_bricks')
        self.arm(-28, -17, k, [self.load_job((-27, -20), -17, -9, k, gates=(self.free(-9, k),))])
        # the press vat: south-west part carries the machine; the plinth and the hopper hold it one block up
        self.line(-5, 0, k, -4, 0, k, 'minecraft:stone_bricks')
        self.put(-4, 0, k + 1, 'minecraft:stone_bricks')
        self.put(-5, 0, k + 1, 'minecraft:hopper[facing=south]')
        self.put(-5, 0, k + 2, 'minecraft:barrel[facing=up]')
        for part, (pu, pv) in {'nw': (-5, k), 'ne': (-4, k), 'sw': (-5, k + 1), 'se': (-4, k + 1)}.items():
            self.put(pu, 1, pv, f'mcyukkuri:press_vat[part={part},stage=0]')
        self.arm(-10, -4, k, [self.unload_job(-9, (-4.5, 1 + 2 / 16, k), k, sink=(-5, 1, k + 1))])
        return self.out


def features(cx, cz):
    return Slice(cx, cz).build()
