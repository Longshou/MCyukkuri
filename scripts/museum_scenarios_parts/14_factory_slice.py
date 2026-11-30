# The processing-plant slice smoke: expectations and fate declarations of the scenes in 09b_factory_scenes.py.
_PLANT = BY_ID['plant']
_PX, _PZ = _PLANT.cx, _PLANT.cz


def _plant_barrel(u, v):
    return f'data get block {_PX + u} {FEET} {_PZ + v} Items'


# --------------------------------------------------------------------------------------------------- smoke
_PLANT_FORBID = [r'\[plant\][^\n]* plant_stall', r'\[plant\][^\n]* arm_load_refused', r'\[plant\][^\n]* arm_grab_refused',
                 r'\[plant\][^\n]* guard_refused_boarding', r'nudge refused', r'rawInWall', r'suffocat']


def _chain(window, who, steps):
    """The lines of one body, in order: each step is a regex searched after the previous one's end."""
    at = 0
    for step in steps:
        hit = re.compile(rf'\[plant\][^\n]* uuid={who} [^\n]*{step}').search(window, at)
        if hit is None and step.startswith('hair_cut'):
            hit = re.compile(rf'\[body\][^\n]* uuid={who} [^\n]*{step}').search(window, at)
        if hit is None:
            return f'{who}: missing {step!r} after offset {at}'
        at = hit.end()
    return None


def _first_grab(window):
    hit = re.search(r'\[plant\][^\n]* uuid=(\S+) [^\n]*arm_grab gap=', window)
    return hit[1] if hit else None


def _barrel_count(readout, item):
    return sum(int(c) for c in re.findall(rf'id: "{item}", count: (\d+)', readout)) + (
        1 if re.search(rf'id: "{item}"(?!, count)', readout) else 0)


def _verify_line(window):
    lead = _first_grab(window)
    if lead is None:
        return 'no arm_grab at all'
    return _chain(window, lead, ['arm_grab gap=', 'arm_trial', 'arm_load gap=', 'station_start 2A', 'station_done 2A', 'station_start 2B',
                                 'hair_cut by=plant_shaver', 'station_done 2B', 'arm_grab gap=', 'arm_place drop=', 'arm_grab gap=',
                                 'arm_load gap=', 'arm_grab gap=', 'arm_place drop=', 'stasis_start'])


def _verify_line_readout(readout):
    return None if _barrel_count(readout, r'mcyukkuri:(?:small|large)_yukkuri_manju') == 1 else f'barrel does not hold exactly one manju: {readout[-300:]}'


_smoke('factory_line', 2600, [r'\[plant\][^\n]* cart_depart from=', r'\[plant\][^\n]* stasis_commit body=\S+ token=\S+ item=mcyukkuri:'],
       forbid=_PLANT_FORBID, readout=[_plant_barrel(17, 0)])
_fl = next(s for s in S if s.id == 'factory_line').smoke
_fl['verify'] = _verify_line
_fl['verify_readout'] = _verify_line_readout

_smoke('factory_back_half', 1500, [r'\[plant\][^\n]* stasis_commit body=\S+ token=\S+ item=mcyukkuri:'], forbid=_PLANT_FORBID,
       readout=[_plant_barrel(17, 0)])
_bh = next(s for s in S if s.id == 'factory_back_half').smoke
_bh['verify'] = lambda window: (None if (_first_grab(window) and _chain(window, _first_grab(window), ['arm_grab gap=', 'arm_load gap=', 'arm_grab gap=', 'arm_place drop=', 'stasis_start']) is None)
                                else 'back half chain broken')
_bh['verify_readout'] = _verify_line_readout

_smoke('factory_cull', 2600, [r'\[plant\][^\n]* cart_depart from=', r'\[plant\][^\n]* press stage=1', r'\[plant\][^\n]* press stage=2',
                              r'\[plant\][^\n]* press_done portions='], forbid=_PLANT_FORBID, readout=[_plant_barrel(-5, 16)])
_fc = next(s for s in S if s.id == 'factory_cull').smoke


def _verify_cull(window):
    lead = _first_grab(window)
    if lead is None:
        return 'no arm_grab at all'
    return _chain(window, lead, ['arm_grab gap=', 'arm_trial', 'arm_load gap=', 'arm_grab gap=', 'arm_place drop=', 'press_start'])


def _verify_cull_readout(readout):
    meal = re.search(r'count: (\d+), Slot: \d+b, id: "minecraft:bone_meal"', readout)
    return None if meal else f'no bone meal in the barrel: {readout[-300:]}'


_fc['verify'] = _verify_cull
_fc['verify_readout'] = _verify_cull_readout
_fc['allow_fate'] = [dict(kind='death', who=f'uuid={_uuid_text("factory_cull", slot)} ', match=r'cramming', why='the press victim')
                     for slot in ('lead', 'pen_a', 'pen_b')]

_smoke('factory_exits', 1500, [r'\[plant\][^\n]* release cause=cart_gone', r'\[plant\][^\n]* release cause=arm_removed'], forbid=[
    r'\[plant\][^\n]* plant_stall', r'nudge refused', r'rawInWall', r'suffocat'])

# The exits are real losses done to a running line: a loaded cart is killed the moment it carries a rider, a new cart is supplied
# for the second body, and the arm block is taken away while its claw carries that body.
_fx = next(s for s in S if s.id == 'factory_exits').smoke
_arm_a1 = f'{_PX - 28} {FEET + 6} {_PZ}'
_fx['commands'] = [
    # the cart of the near line (v 14) is killed once it carries a rider; the arm of the far line (v 0) is removed while its claw carries one
    *[(t, 'execute positioned ~-16.5 ~ ~14.5 run kill @e[type=minecraft:minecart,tag=plant_cart,nbt={Passengers:[{}]},limit=1,distance=..3]')
      for t in range(100, 700, 3)],
    *[(t, f'execute positioned ~-22 ~ ~.5 if entity @e[type=mcyukkuri:arm_claw,nbt={{Passengers:[{{}}]}},distance=..12] run setblock {_arm_a1} minecraft:air')
      for t in range(100, 700, 3)],
]
