
# TEMPORARY in-game check of wp-leap-1230; never committed.
def _zz(sid, depth, rim, boldness):
    cmds = [box(-7, -6, -7, 9, -1, 7, rim), box(-7, 0, -7, 9, 4, 7, 'minecraft:air'),
            box(-2, -depth, -2, 2, -1, 2, 'minecraft:air'),
            yk('reimu', 0, 0, 'jumper', dy=-depth, boldness=boldness, nutrition=60, energy=95, also=('leaptest',)),
            item('minecraft:bread', 1, 6, 0, lasting=True)]
    add(sid, 'den', sid, sid, sid, sid, cmds, env=DAY, spot='family', vantage=(0, 12),
        smoke=dict(ticks=1600, expect=[r'leaptest'], forbid=[])).number = 'ZZ-' + sid


_zz('zz_leap_jump', 2, 'minecraft:stone', 90)
_zz('zz_leap_earth', 2, 'minecraft:dirt', 0)
_zz('zz_leap_earth3', 3, 'minecraft:dirt', 0)
