"""The review pictures of the painted squeeze. Run: <py> pictures.py <folder> [name ...]; without names every picture is drawn."""
from pathlib import Path
import sys

from PIL import Image

from draw import Body, Scene, cracks, gush_scene, picture, stain

PAPER = (238, 237, 232)
BODIES = {}
# scale in the world, squeeze (one hand above and below, or two at the sides), camera height, picture half-height, middle
WHO = dict(reimu=('reimu', .55, 'CLAMP', 16, 14.5, 1.2), marisa=('marisa', 1, 'CLAMP', 10, 17.5, 5), baby=('reimu', .2, 'GRIP', 16, 12.6, -.3))
GUSH, STAIN, CRACK = 2, 1, 1     # the ways shown on the whole course of a squeeze


def body(who):
    name = WHO[who][0]
    if name not in BODIES:
        BODIES[name] = Body(name)
    return BODIES[name]


def shot(scene, size, view, centre, span):
    image = scene.render(size, view, centre, span)
    sheet = Image.new('RGB', size, PAPER)
    sheet.paste(image, (0, 0), image)
    return sheet


def row(images, gap=8):
    sheet = Image.new('RGB', (sum(i.width for i in images)+gap*(len(images)-1), images[0].height), (255, 255, 255))
    x = 0
    for image in images:
        sheet.paste(image, (x, 0)); x += image.width+gap
    return sheet


def held(who, size=None, face='squeezed_frown', pressure=1, ink=(), cheek=0, yaw=0):
    _, scale, mode, high, span, mid = WHO[who]
    size = size or ((560, 400) if who == 'baby' else (520, 640))
    scene = Scene()
    scene.body(body(who), scale=scale, face=face, squeeze=dict(mode=mode, pressure=pressure) if pressure else None, ink=list(ink), cheek=cheek, yaw=yaw)
    close = dict(reimu=10.5, marisa=12.5, baby=7.9)[who]
    return shot(scene, size, (0, 6), (0, (7.2 if who == 'marisa' else 5.2)*scale, 0), close*scale)


def near(who, ink, face='squeezed_frown', size=(560, 420), pressure=0, yaw=0):
    _, scale, mode, *_ = WHO[who]
    scene = Scene()
    scene.body(body(who), scale=1, face=face, squeeze=dict(mode=mode, pressure=pressure) if pressure else None, ink=ink, yaw=yaw)
    return shot(scene, size, (0, 4), (0, 3.5, 0), 4.7)


def moment(who, way, tick, size=(520, 780), grades=()):
    size = (560, 640) if who == 'baby' else size
    _, scale, mode, high, span, mid = WHO[who]
    up = (9 if who != 'baby' else 8)*scale
    scene, _ = gush_scene(body(who), way, tick, scale, mode, (0, high), up, ink=cracks(body(who), mode, CRACK, grades) if grades else ())
    scene.floor(-96, 96, -96, 96)
    return shot(scene, size, (0, high), (0, up+mid*scale, -2*scale), span*scale)


def put_down(who, size=(640, 520), yaw=-18):
    _, scale, mode, *_ = WHO[who]
    b, scene = body(who), Scene()
    face = 'teary_frown'
    kept = dict(mode=mode, pressure=0, **{f'kept{mode.title()}': .32})
    scene.body(b, scale=scale, face=face, squeeze=kept, yaw=yaw, ink=[*stain(b, face, STAIN, .85), *cracks(b, mode, CRACK, (3, 2, 1))])
    k = scale
    for n, (x, z, name, wide) in enumerate(((7, -9, 'splat_4a', 6.5), (10, -11.5, 'splat_2b', 3), (4.6, -12, 'splat_3b', 4.4), (9, -7.4, 'splat_1a', 1.8),
                                            (2.2, -10.4, 'splat_1b', 1.6))):
        scene.flat([x*k, (.05+n*.03)*k, z*k], picture(b.id, name), wide*k, n*67)
    scene.floor(-96, 96, -96, 96)
    tall = who == 'marisa'
    return shot(scene, size, (0, 24), (0, (6.5 if tall else 3.2)*k, 0), (13.5 if tall else 9.8)*k)


SPOTS = [(-3.2, 1.2, '3a', 4.6), (.6, -.4, '4a', 6.4), (3.6, 1.6, '3b', 4.4), (-1.2, -2.4, '2a', 3), (2.4, -2.6, '3a', 4.2), (-4.4, -1.4, '2b', 2.9),
         (.2, 2.4, '2b', 3.1), (4.9, -.8, '1a', 1.9), (-.4, .6, '3b', 4.4), (-2.6, 3.2, '1b', 1.7), (1.8, .4, '2a', 2.9)]


def ground(count, turn=0, name='reimu', size=(520, 400)):
    """Overlapping splats in the order they fell; each keeps its own height, whatever falls later and wherever one stands."""
    scene = Scene()
    for n, (x, z, shape, wide) in enumerate(SPOTS[:count]):
        scene.flat([x, .05+n*.03, z], picture(name, 'splat_'+shape), wide, n*67+20)
    scene.floor(-96, 96, -96, 96)
    return shot(scene, size, (turn, 48), (0, 0, 0), 6.2)


def drawings():
    out = {}
    for way in (1, 2, 3):
        out[f'gush-{way}'] = lambda way=way: row([moment('reimu', way, t) for t in (2, 11, 25)])
        out[f'stain-{way}'] = lambda way=way: row([near('reimu', stain(body('reimu'), 'squeezed_frown', way)),
                                                 near('marisa', stain(body('marisa'), 'teary_frown', way), 'teary_frown'),
                                                 near('reimu', stain(body('reimu'), 'squeezed_frown', way), pressure=.8, yaw=-28)])
        out[f'wound-{way}'] = lambda way=way: row([near('reimu', cracks(body('reimu'), 'CLAMP', way, grades))
                                                 for grades in ((1, 1, 0), (2, 2, 1), (3, 3, 2))])
    for who in WHO:
        b, mode = body, WHO[who][2]
        out[f'{who}-press'] = lambda who=who: row([held(who, face='neutral', pressure=0), held(who, pressure=1),
                                                  held(who, face='mouth_full_worried', pressure=1, cheek=.85)])
        out[f'{who}-wounds'] = lambda who=who, mode=mode: row([held(who, ink=cracks(b(who), mode, CRACK, grades)) for grades in ((1, 1, 0), (2, 2, 1), (3, 3, 2))])
        out[f'{who}-gush'] = lambda who=who: row([moment(who, GUSH, t, grades=(2, 1, 0)) for t in (2, 11, 25)])
        out[f'{who}-after'] = lambda who=who, mode=mode: row([held(who, (640, 520), ink=[*stain(b(who), 'squeezed_frown', STAIN), *cracks(b(who), mode, CRACK, (3, 2, 1))]),
                                                             put_down(who)])
    out['side'] = lambda: row([near('reimu', [*stain(body('reimu'), 'squeezed_frown', 1), *cracks(body('reimu'), 'CLAMP', 1, (3, 3, 2))], pressure=1, yaw=y)
                               for y in (-42, 0, 42)])
    out['ground'] = lambda: row([ground(4), ground(8), ground(11), ground(11, 140)])
    return out


def main():
    folder = Path(sys.argv[1]); folder.mkdir(parents=True, exist_ok=True)
    for name, make in drawings().items():
        if len(sys.argv) < 3 or name in sys.argv[2:]:
            make().save(folder/f'{name}.png', optimize=True); print(name, flush=True)


if __name__ == '__main__':
    main()
