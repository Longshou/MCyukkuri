# The processing-plant slice (field `plant`, scenes FA-10..13): real machine blocks, overhead arms and vanilla carts.
# Geometry and the arms' jobs are in museum_plant_slice.py; the starts here are real stock only (bodies in pens, carts on stops).
_PLANT = BY_ID['plant']
_PX, _PZ = _PLANT.cx, _PLANT.cz
_PVANTAGE = (-8, 10, 180, -14)
# The camera follows whatever carries a body: a cart with a rider, then (it wins when both exist) a claw with one.
_PLANT_FOLLOW = ['@e[type=minecraft:minecart,nbt={Passengers:[{}]},limit=1]', '@e[type=mcyukkuri:arm_claw,nbt={Passengers:[{}]},limit=1]']
_PEN = (-26, -25, -23, -22, -21)   # standing cells (u) along the one-body-wide lane


def _plant_cart(u, v):
    return f'summon minecraft:minecart ~{u + .5} ~ ~{v + .5}'


def _plant_barrel(u, v):
    return f'data get block {_PX + u} {FEET} {_PZ + v} Items'


def _factory_pen(sid, row, specs):
    """Pen bodies standing in the lane of row v=row: (slot, kind, u, stage, boldness, accessory)."""
    return [yk(kind, u, row, slot, stage=stage, label=slot, boldness=bold, accessory=accessory, uuid=uid(sid, slot), lead=slot == 'lead')
            for slot, kind, u, stage, bold, accessory in specs]


_line_specs = (('lead', 'reimu', -26, 'teen', 60, True), ('pen_a', 'marisa', -23, 'teen', 35, True),
               ('pen_b', 'reimu', -24, 'teen', 75, False), ('pen_c', 'marisa', -21, 'teen', 50, True))
add('factory_line', 'plant', '加工所：从围栏到馒头', '加工所：从围栏到馒头',
    '站在两排机械的中间看北面的一排：左端围栏里四只带毛的灵梦／魔理沙。顶上轨道的吊爪下落抓走一只（受惊的脸），提升一格停一下，'
    '沿轨道运到第一辆矿车上；车依次停进滚刷（头饰被毁、身上变干）和剃毛机（全剃），推到群处室边，第二台吊臂把它吊进玻璃围起的群处室，'
    '稍后再抓起放上第二辆车，第三台吊臂把它放上冷冻台，台冒冷雾，最后变成馒头滚进右端的木桶。',
    '约一分半。可用「实用」里的快进',
    [_plant_cart(-17, 0), _plant_cart(8, 0), *_factory_pen('factory_line', 0, _line_specs)],
    late=[set_status('lead', 'needs.wetness', 80), set_status('pen_a', 'needs.wetness', 5)],
    env=DAY, vantage=_PVANTAGE, capture=dict(views={'': dict(follow=_PLANT_FOLLOW[1], follow_first=[_PLANT_FOLLOW[0]], camera=(2.5, 3.2, 2.5))}, shots=tuple(range(60, 1400, 10)), sequences=()),
    reads=[('读带队个体', f'yukkuri status {sel("lead")} raw'), ('读冷冻台出料桶', _plant_barrel(16, 2))])

_back_specs = (('lead', 'reimu', -2, 'teen', 60, False), ('mate', 'marisa', 1, 'teen', 40, False))
add('factory_back_half', 'plant', '加工所：群处室到馒头', '加工所：群处室到馒头',
    '群处室里已是两只剃净、没有头饰的幼体（上半条线交来的真实起点）。第二台吊臂把其中一只抓起放上右边的矿车，'
    '车到冷冻台边，第三台吊臂把它放上去，冒雾后变成馒头进木桶。',
    '约半分钟到一分钟',
    [_plant_cart(8, 0), *[yk(kind, u, 0, slot, stage=stage, label=slot, boldness=bold, accessory=False, uuid=uid('factory_back_half', slot),
                              lead=slot == 'lead', extra='YukkuriBody:{HairLoss:7}') for slot, kind, u, stage, bold, _ in _back_specs]],
    # On top of the group room's south wall (bricks two high, then a glass pane: top 3): the eye above it, looking steeply down into the room.
    env=DAY, vantage=(-1, 1, 180, 70, 3),
    reads=[('读冷冻台出料桶', _plant_barrel(16, 2))])

_cull_specs = (('lead', 'reimu', -26, 'teen', 55, True), ('pen_a', 'marisa', -23, 'teen', 45, True),
               ('pen_b', 'reimu', -24, 'adult', 70, True))
add('factory_cull', 'plant', '加工所：压榨槽线', '加工所：压榨槽线',
    '看南面（画面近处）的一排：围栏里三只个体，吊爪抓走一只放上矿车，车推到压榨槽边，吊爪把它放进敞口的压榨槽；'
    '压板先半降、再全降，被压成残骸后变成骨粉进木桶。',
    '约一分钟到两分钟',
    [_plant_cart(-17, 14), *_factory_pen('factory_cull', 14, _cull_specs)],
    env=DAY, vantage=(-8, 20, 180, -14), capture=dict(views={'': dict(follow=_PLANT_FOLLOW[1], follow_first=[_PLANT_FOLLOW[0]], camera=(2.5, 3.2, 2.5))}, shots=tuple(range(60, 1000, 10)), sequences=()),
    reads=[('读压榨槽出料桶', _plant_barrel(-5, 16))])

add('factory_exits', 'plant', '加工所：车被毁、吊臂被拆', '加工所：车被毁、吊臂被拆',
    '近处一排（压榨线）的个体被抓上车后，车在半路被毁，个体落回地面；远处一排的个体被吊爪抓起后，吊臂被拆，个体直落地面。'
    '看落地后个体都还活着、没有卡进方块。',
    '约一分钟',
    [_plant_cart(-17, 0), _plant_cart(-17, 14),
     *_factory_pen('factory_exits', 0, (('first', 'reimu', -24, 'teen', 60, False),)),
     *_factory_pen('factory_exits', 14, (('second', 'marisa', -24, 'teen', 40, False),))],
    env=DAY, vantage=(-8, 10, 180, -14))
