"""Authoring script for the care wheel's icons: one 16x16 sprite for every wheel key, drawn from the yukkuri's face and the player's hand.

Writes art/props/ui/wheel/<key>.png and copies each to src/main/resources/assets/mcyukkuri/textures/gui/wheel/<key>.png.
Each letter of a sprite is a fill from PAL; the dark outline is put round the fills.
"""
import io, sys
from pathlib import Path
from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
OUTPUTS = (HERE / 'wheel', ROOT / 'src/main/resources/assets/mcyukkuri/textures/gui/wheel')

OUTLINE = (28, 24, 22, 255)
PAL = dict(c=(250, 240, 214), g=(255, 209, 102), r=(226, 86, 78), p=(244, 170, 176), b=(126, 176, 240),
           n=(120, 196, 120), w=(255, 255, 255), k=(40, 34, 30), t=(176, 124, 78), s=(240, 200, 164))

ICONS = {
    # categories
    'warm': ["..rr....rr....", ".rppr..rrrr...", "rppprrrrrrrr..", "rpprrrrrrrrr..", "rrrrrrrrrrrr..", ".rrrrrrrrrr...",
             "..rrrrrrrr....", "...rrrrrr.....", "....rrrr......", ".....rr......."],
    'talk': [".cccccccccc...", "cccccccccccc..", "cckkcckkcckk..", "cckkcckkcckk..", "cccccccccccc..", "cccccccccccc..",
             ".cccccccccc...", "...ccc........", "..cc..........", ".c............"],
    'command': ["..........r...", "........ggr...", "......gggg.rr.", "....gggggg....", "gggggggggg.rrr", "gggggggggg....",
                "....gggggg.rr.", "......gggg....", "........ggr...", "..........r..."],
    'wear': ["..bbb..bbb....", ".bbbbwwbbbb...", "bbbbbbbbbbbb..", "bbbbbbbbbbbb..", "bb.bbbbbb.bb..", "...bbbbbb.....",
             "...bbbbbb.....", "...bbbbbb.....", "...bwwwwb.....", "...bbbbbb....."],
    'discipline': ["..r.....r.....", "..rr...rr.....", "...rr.rr......", ".rr.....rr....", "rrr.....rrr...", "..............",
                   "rrr.....rrr...", ".rr.....rr....", "...rr.rr......", "..rr...rr.....", "..r.....r....."],
    'play': ["....ggggggg...", "....ggggggg...", "....gg...gg...", "....gg...gg...", "....gg...gg...", "....gg...gg...",
             "..gggg.gggg...", ".ggggg.gggg...", ".gggg..ggg....", "..gg....g....."],
    'profile': ["tttttttttt....", "tccccccccct...", "tckkkkkcctc...", "tccccccccct...", "tckkkkkkctc...", "tccccccccct...",
                "tckkkkcccct...", "tccccccccct...", "tttttttttttt..", ".tcccccccct...", ".ttttttttt...."],
    # warm
    'rub': ["......sss.....", "....ssssss....", "..ssssssss....", ".ss.ss.ss.....", ".s..s..s......", "..............",
            "...kkkkkk.....", "..kkkkkkkk....", ".kccccccckk...", ".kckcckcck....", ".kcccccccc....", "..ccccccc....."],
    'lift': ["......g.......", ".....ggg......", "....ggggg.....", "......g.......", "...kkkkkkk....", "..kccccccck...",
             "..kckccckck...", "..ccccccccc...", "...ccccccc....", "ss.........ss.", "sssssssssssss.", "..sssssssss..."],
    'praise': ["......gg......", "......gg......", ".....gggg.....", "gggggggggggg..", ".gggggggggg...", "..gggggggg....",
               "...gggggg.....", "..gggggggg....", "..ggg..ggg....", ".gg......gg..."],
    # talk
    'ask': ["....gggg......", "...gg..gg.....", "...gg..gg.....", ".......gg.....", "......gg......", ".....gg.......",
            ".....gg.......", "..............", ".....gg.......", ".....gg......."],
    'ask_good': ["..............", "...........n..", "..........nn..", ".........nn...", ".nn.....nn....", ".nnn...nn.....",
                 "..nnn.nn......", "...nnnn.......", "....nn........"],
    'question': ["...bbbb.......", "..b....b......", ".b......b.....", ".b......b.....", ".b......b.....", "..b....b......",
                 "...bbbbtt.....", "........ttt...", ".........ttt..", "..........t..."],
    'decline_event': ["...kkkkkk.....", "..kkkkkkkk....", ".kcccccccck...", ".kckcccckc....", ".kcccccccc....",
                      "..cccccc......", "......rr...rr.", ".......rr.rr..", "........rrr...", ".......rr.rr..", "......rr...rr."],
    # command
    'cmd_come': ["..........nn..", "..kkkk...nnn..", ".kccck..nnn...", ".ckck..nnn....", ".cccc.nnnnnn..", "..cc..nnnnn...",
                 "......nnnn....", "......nnn.....", "..............", ".bbb..........", ".bbb...bbb....", ".bbbb..bbbb..."],
    'cmd_follow': ["..............", ".......bbbb...", ".......bbbb...", ".......bbbb...", ".kkkk..bbbb...", "kcccck.bbbb...",
                   "ckcckc.b..b...", "cccccc.b..b...", ".cccc..b..b...", "..............", "nnnnnnnnnnnn.."],
    'cmd_stay': ["....kkkkk.....", "...kccccck....", "...ckccckc....", "...ccccccc....", "....ccccc.....", "..............",
                 "..gggggggg....", ".gg......gg...", "gg........gg..", ".gg......gg...", "..gggggggg...."],
    'cmd_point': ["..............", "..........r...", ".ssssssss.r.r.", "sssssssssr....", ".sssss....r.r.", "sssssss...r...",
                  "ssssss........", "sssssss.......", "ssssss........", "..bbb.........", "..bbb........."],
    'cmd_nest': ["......rr......", ".....rrrr.....", "....rrrrrr....", "...rrrrrrrr...", "..rrrrrrrrrr..", "...tttttttt...",
                 "...ttkkkktt...", "...tkkkkkkt...", "...tkkkkkkt...", "..gggggggggg.."],
    'allow_eat': ["...kkkk.......", "..kkkkkk......", ".kccccckk.....", ".kckcckck..n..", ".kcccccck.nt..", "..cccccc.rrrr.",
                  ".......rrrrrr.", ".......rrrrrr.", "........rrrr..", "ssssssssssssss"],
    # wear
    'take_accessory': ["rrr.....rrr...", "rrrr...rrrr...", "rrrrr.rrrrr...", "rrrrrwrrrrr...", "rrrrr.rrrrr...",
                       "rrrr...rrrr...", "rrr.....rrr..."],
    'remove_badge': ["..rr...rr.....", "..rr...rr.....", "...rr.rr......", "....ggg.......", "...ggggg......", "..ggwwggg.....",
                     "..ggwgggg.....", "...ggggg......", "....ggg......."],
    'unwrap': ["...kkkkk......", "..kkkkkkk.....", ".kcccccckk....", ".kckccckc.....", ".kccccccc..w..", "..ccccc...ww..",
               ".wwwwwwwwwww..", "wwwwwwwwwww...", ".wwwwwwwww....", "..wwwwwww....."],
    'remove_raincoat': [".....gg.......", "...gggggg.....", "..gggggggg....", "..ggccccgg....", "..gckcckcg....",
                        "..gcccccccg...", ".gggggggggg...", ".gggggwggggg..", "gggggggggggg..", "..gg....gg...."],
    'release': ["tttt.....tttt.", "tttt.....tttt.", "..ttt...ttt...", "...tt...tt....", "..............", "..g..kkk..g...",
                "...gkkkkkg....", "...kcccccck...", "...kckcckc....", "...cccccc....."],
    # discipline
    'cold': ["..............", "kkk.......kkk.", ".kkkk...kkkk..", "...kkk.kkk....", "..............", ".rr.......rr..",
             ".rr.......rr..", "..............", "...rrrrrrr....", "..rr.....rr..."],
    'flick': ["..............", "ss............", "ssssss....r...", "sssssss.r.r.r.", "ssss..ss.rrr..", "sssss..s.r.r..",
              "ssssss........", "sssss.........", "bbb..........."],
    'dislike': ["..rr....rr....", "..rrrrrrrr....", "..rrkkkkrr....", ".kkkkkkkkkk...", "kkkkkkkkkkkk..", "kkkkkkkkkkkk..",
                ".kkkkkkkkkk...", "..cccccccc....", "..............", "..b..b..b....."],
    'lay_down': ["....g.........", "....g.........", "..ggggg.......", "...ggg........", "....g.........", "..............",
                 ".kcccccccc....", ".kckcccckc....", ".kcccccccc...."],
    # play
    'sing': ["....ggggggg...", "....gg...gg...", "....gg...gg...", "..gggg.gggg...", ".ggggg.gggg...", "..ggg...gg...."],
    'exercise': ["..n....n......", ".nnn..nnn.....", "..n....n......", "...kkkk.......", "..kcccck......", "..ckcckc......",
                 "..cccccc......", "..............", ".nnnnnnnn....."],
    'lie_command': ["..........b...", ".......bbb....", "........b.....", "....b..bbb....", "..bbb.........", "...b..........",
                    "..bbb.........", ".kkccccccc....", ".kkckkckkc....", ".kkcccccccc..."],
    'show_rump': ["..g........g..", "...g......g...", "....kkkkkk....", "g..kkkkkkkk..g", ".gkkkkkkkkkkg.", "..kkkkkkkkkk..",
                  "..cccc..cccc..", ".cccccccccccc.", ".cccccccccccc.", "..cccc..cccc.."],
    # around the wheel
    'hail': [".....s.s......", "...s.s.s..g...", "...s.s.s...g..", "...s.s.s.g.g..", "s..ssssss..g..", "ss.sssssssg...",
             ".ssssssss.....", "..sssssss.....", "...sssss......", "....bbb.......", "....bbb......."],
    'adopt': ["...rr..rr.....", "..rrrrrrrr....", "..rrrrrrrr....", "...rrrrrr.....", "....rrrr......", "...kkkkkk.....",
              "..kccccccck...", "..kckccckck...", "..ccccccccc...", "ssssssssssss.."],
    'pet': ["...kkkkkk.....", "..kkkkkkkk....", ".kkkkkkkkkk...", ".kcccccccck...", "kcckcccckcck..", "kcckcccckcck..",
            "kcpccccccpck..", ".cccckkcccc...", "..cccccccc....", "...cccccc....."],
    'full_wheel': ["....ggg.......", "..gg...gg.....", ".g.......g....", "g...ccc...g...", "g...ccc...g...", "g...ccc...g...",
                   ".g.......g....", "..gg...gg.....", "....ggg......."],
    'rollcall': ["kkkk..........", "kcck..gggggg..", "ckkc..........", "cccc..........", "..............", "kkkk..........",
                 "kcck..gggggg..", "ckkc..........", "cccc.........."],
    'yard': [".....g....g...", "..g...g....g..", "...g..g....g..", "..g...g....g..", ".....g....g...", "kkkk..........",
             "kkkkkk........", "cccccc........", "ckccck...t..t.", "cccccc..tttttt", ".cccc....t..t."],
}
# Category and entry keys that share one drawing.
ALIASES = {'roll': 'lay_down'}


def icon(rows):
    image = Image.new('RGBA', (16, 16))
    px = image.load()
    rows = [row.ljust(14, '.') for row in rows]
    top = (16 - len(rows)) // 2
    for y, row in enumerate(rows):
        for x, letter in enumerate(row[:14]):
            if letter in PAL:
                px[x + 1, y + top] = PAL[letter] + (255,)
    out = image.copy()
    o = out.load()
    for y in range(16):
        for x in range(16):
            if px[x, y][3] == 0 and any(0 <= x + a < 16 and 0 <= y + b < 16 and px[x + a, y + b][3]
                                        for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                o[x, y] = OUTLINE
    return out


def sprites():
    out = {}
    for key, rows in ICONS.items():
        stream = io.BytesIO()
        icon(rows).save(stream, format='PNG')
        out[key] = stream.getvalue()
    for alias, key in ALIASES.items():
        out[alias] = out[key]
    return out


if __name__ == '__main__':  # --check: compare the sprites without writing
    check = '--check' in sys.argv[1:]
    for key, data in sprites().items():
        for folder in OUTPUTS:
            path = folder / (key + '.png')
            if check:
                assert path.is_file() and path.read_bytes() == data, 'Outdated wheel icon: ' + str(path)
            else:
                folder.mkdir(parents=True, exist_ok=True)
                path.write_bytes(data)
    print('wheel icons match their source' if check else 'ok')
