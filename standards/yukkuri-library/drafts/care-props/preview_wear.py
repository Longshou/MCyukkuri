"""Offline preview sheets of the leaf and cloth swaddle worn on the runtime bodies, and of the swaddle icons (not shipped).

Writes the raw textures (entity faces, the leaf sheet, the cloth fabric tiles and trim sheet) and a task file for preview_wear.cjs (the
CareWearRenderer port, which bakes vertex colours into tinted atlas copies), runs node and assembles in .local/previews/swaddle/:
leaf.png (baby and young child at their true scales, front, three-quarter, side and back, mid-hop and asleep, the opened leaf under the
child, one and three stool loads, a family at true sizes), cloth.png (the eight cloth styles on reimu from four sides and on marisa and
alice), fit.png (close-ups of the leaf and cloth under the hair of the sidelock, braid and long-haired species, front, side and back)
and icons.png (the eight swaddle cloth icons at 1x and 4x, the leaf sheet, fabric tiles and trim sheet). Panels are mirrored
left-right so they read as in the game (the review rasterizer is mirror-handed).
Environment: MCYUKKURI_PREVIEWS overrides the preview root.
"""
import json, os, subprocess, sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[4]
ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'
OUT = Path(os.environ.get('MCYUKKURI_PREVIEWS', ROOT / '.local/previews')) / 'swaddle'
WORK = OUT.parent / '_work/swaddle'
W, H = 260, 230
MODELS = ('reimu', 'marisa', 'alice', 'chen', 'patchouli', 'myon', 'remilia', 'flandre')
FACES = ('neutral', 'sleep')
FABRICS = ('knit', 'cotton', 'fleece', 'tiger', 'gingham', 'floral')
STYLES = (('knit', '奶油针织（项目设计）'), ('frill', '荷叶边蝴蝶结（EH30）'), ('letter', '首字母（EH34 第7–8页）'), ('tiger', '虎纹（EH34 第12–14页）'),
          ('outing', '外出款（EH31 第2页）'), ('fleece', '防寒厚绒（N91 用途）'), ('gingham', '格纹（项目设计）'), ('floral', '碎花（项目设计）'))
BG = (226, 228, 222)

# --neglect: each form as a baby (赤油 .18) at the leaf stages of a neglected wrap (LeafSwaddle.wearBits: stage, loads, swelling).
NEGLECT_SCALE = .18
NEGLECT_PANELS = (  # label, azimuth, actor state
    ('0 新叶 3/4', .75, {'stage': 0, 'soil': 0, 'swell': 0}), ('1 积便 正面', .3, {'stage': 1, 'soil': 1, 'swell': 0}),
    ('2 干黄 背面', 3.14159, {'stage': 2, 'soil': 2, 'swell': .3}), ('3 硬褐 3/4', .75, {'stage': 3, 'soil': 3, 'swell': 1}),
    ('3 硬褐 侧面', 1.5708, {'stage': 3, 'soil': 3, 'swell': 1}), ('3 硬褐 背面', 3.14159, {'stage': 3, 'soil': 3, 'swell': 1}),
)


def textures(models=MODELS):
    """Raw RGBA of every texture the port samples, keyed by the names it uses."""
    WORK.mkdir(parents=True, exist_ok=True)
    out = {}

    def raw(name, path):
        image = (path if isinstance(path, Image.Image) else Image.open(path)).convert('RGBA')
        file = WORK / (name.replace(':', '_') + '.rgba')
        file.write_bytes(image.tobytes())
        out[name] = {'file': str(file), 'w': image.width, 'h': image.height}
    for model in models:
        for face in FACES:
            raw(f'entity:{model}:{face}', ASSETS / f'textures/entity/{model}/{face}.png')
    raw('leaf', ASSETS / 'textures/misc/swaddle_leaf_wear.png')
    raw('raincoat', ASSETS / 'textures/misc/raincoat_wear.png')
    raw('trim', ASSETS / 'textures/misc/swaddle_trim.png')
    for fabric in FABRICS:
        raw(fabric, ASSETS / f'textures/misc/swaddle/{fabric}.png')
    return out


VIEWS = (('正面', 0.0), ('3/4', 0.75), ('侧面', 1.5708), ('背面', 3.14159))
STAGES = (('子油', .40), ('赤油', .18))


def leaf_panels():
    panels, rows = [], []
    for stage, scale in STAGES:
        for model in ('reimu', 'marisa'):
            row = []
            for vname, az in VIEWS:
                pid = f'leaf-{stage}-{model}-{len(row)}'
                panels.append({'id': pid, 'azimuth': az, 'span': 11 * scale, 'centerY': 7.5 * scale,
                               'actors': [{'model': model, 'action': 'idle', 'scale': scale, 'wear': 'leaf'}]})
                row.append((pid, f'{stage}({scale}) {model} 树叶襁褓 {vname}'))
            for label, action, phase, face, az in (('跳跃 3/4', 'hop', .4, 'neutral', .75), ('睡眠 侧面', 'sleep', .5, 'sleep', 1.5708)):
                pid = f'leaf-{stage}-{model}-{len(row)}'
                panels.append({'id': pid, 'azimuth': az, 'span': 11 * scale, 'centerY': 7.5 * scale,
                               'actors': [{'model': model, 'action': action, 'phase': phase, 'face': face, 'scale': scale, 'wear': 'leaf'}]})
                row.append((pid, f'{stage} {model} {label}'))
            rows.append(row)
    extra = []
    for pid, actor, az, label in (
            ('open-34', {'model': 'reimu', 'action': 'rear_tuck', 'phase': 0.0, 'wear': 'open', 'scale': .4}, .75, '解开照护：叶片摊开在身下 3/4'),
            ('open-side', {'model': 'marisa', 'action': 'idle', 'wear': 'open', 'scale': .4}, 1.5708, '解开照护：摊开的叶 侧面'),
            ('soil-1', {'model': 'reimu', 'action': 'idle', 'wear': 'leaf', 'soil': 1, 'scale': .4}, 2.4, '积便 1 份：下部染色'),
            ('soil-3', {'model': 'reimu', 'action': 'idle', 'wear': 'leaf', 'soil': 3, 'scale': .4}, 2.4, '积便 3 份：染色更高'),
            ('alice-34', {'model': 'alice', 'action': 'idle', 'wear': 'leaf', 'scale': .4}, .75, '子油 alice 3/4')):
        panels.append({'id': pid, 'azimuth': az, 'span': 11 * .4, 'centerY': 7.5 * .4, 'actors': [actor], 'elevation': .5 if pid.startswith('open') else .12})
        extra.append((pid, label))
    pid = 'family-leaf'
    panels.append({'id': pid, 'azimuth': .25, 'span': 11, 'centerY': 7, 'actors': [
        {'model': 'reimu', 'action': 'idle', 'at': [-10, 0, 0]},
        {'model': 'reimu', 'action': 'idle', 'scale': .4, 'at': [3, 0, 0], 'wear': 'leaf'},
        {'model': 'marisa', 'action': 'idle', 'scale': .18, 'at': [9, 0, 0], 'wear': 'leaf'}]})
    extra.append((pid, '实际大小：成体亲油、子油(.40)、赤油(.18)'))
    rows.append(extra)
    sizes = []
    for pid, az, label in (('true-front', .35, '同一镜头实际大小 正面偏左：子油与赤油'), ('true-side', 1.9, '同一镜头实际大小 侧后：子油与赤油')):
        panels.append({'id': pid, 'azimuth': az, 'span': 5.5, 'centerY': 3, 'actors': [
            {'model': 'reimu', 'action': 'idle', 'scale': .4, 'at': [-3.5, 0, 0], 'wear': 'leaf'},
            {'model': 'marisa', 'action': 'idle', 'scale': .18, 'at': [3.5, 0, -.5], 'wear': 'leaf'}]})
        sizes.append((pid, label))
    rows.append(sizes)
    return panels, rows


def neglect_panels():
    panels, rows = [], []
    for model in MODELS:
        row = []
        for label, az, state in NEGLECT_PANELS:
            actor = {'model': model, 'action': 'idle', 'scale': NEGLECT_SCALE, 'wear': 'leaf', **state}
            pid = f'neglect-{model}-{len(row)}'
            panels.append({'id': pid, 'azimuth': az, 'span': 11 * NEGLECT_SCALE, 'centerY': 6.5 * NEGLECT_SCALE, 'actors': [actor]})
            row.append((pid, f'{model} {label}' if not row else label))
        rows.append(row)
    return panels, rows


def cloth_panels():
    panels, rows = [], []
    for style, label in STYLES:
        row = []
        for model, vname, az in (('reimu', '正面', 0.0), ('reimu', '3/4', .75), ('reimu', '侧面', 1.5708), ('reimu', '背面', 3.14159),
                                 ('marisa', '3/4', .75), ('marisa', '背面', 3.14159), ('alice', '3/4', -.75)):
            pid = f'cloth-{style}-{len(row)}'
            panels.append({'id': pid, 'azimuth': az, 'actors': [{'model': model, 'action': 'idle', 'wear': 'cloth', 'style': style}]})
            row.append((pid, f'{label} {model} {vname}' if not row else f'{model} {vname}'))
        rows.append(row)
    return panels, rows


FIT = (('reimu', '子油', .40, '灵梦 鬓发'), ('reimu', '赤油', .18, '灵梦 鬓发'), ('marisa', '子油', .40, '魔理沙 单辫'),
       ('marisa', '赤油', .18, '魔理沙 单辫'), ('patchouli', '子油', .40, '帕秋莉 长鬓发'), ('flandre', '子油', .40, '芙兰 侧发'),
       ('alice', '子油', .40, '爱丽丝 后发'), ('chen', '赤油', .18, '橙 后发与尾'))
FIT_VIEWS = (('leaf', None, '叶 正面', 0.0), ('leaf', None, '叶 侧面', 1.5708), ('leaf', None, '叶 背面', 3.14159),
             ('cloth', 'knit', '针织 正面', 0.0), ('cloth', 'knit', '针织 3/4', .75), ('cloth', 'knit', '针织 侧面', -1.5708),
             ('cloth', 'knit', '针织 背面', 3.14159), ('cloth', 'fleece', '厚绒 3/4', -.75), ('cloth', 'frill', '荷叶边 3/4', .75))


def fit_panels():
    panels, rows = [], []
    for model, stage, scale, label in FIT:
        row = []
        for wear, style, vname, az in FIT_VIEWS:
            pid = f'fit-{model}-{stage}-{len(row)}'
            actor = {'model': model, 'action': 'idle', 'scale': scale, 'wear': wear}
            if style:
                actor['style'] = style
            panels.append({'id': pid, 'azimuth': az, 'span': 11 * scale, 'centerY': 7 * scale, 'actors': [actor]})
            row.append((pid, f'{stage}({scale}) {label} {vname}' if not row else vname))
        rows.append(row)
    return panels, rows


def grown_panels(models=MODELS, styles=None):
    chosen = STYLES if styles is None else tuple(s for s in STYLES if s[0] in styles)
    views = (('正面', 'idle', 0.0, 'neutral', 0.0), ('侧面', 'idle', 0.0, 'neutral', 1.5708),
             ('背面', 'idle', 0.0, 'neutral', 3.14159), ('跳跃', 'hop', 0.4, 'neutral', 0.75),
             ('睡眠', 'sleep', 0.5, 'sleep', 1.5708))
    panels, rows = [], []
    for model in models:
        for style, slabel in chosen:
            sname = slabel.split('（')[0]
            row = []
            for vname, action, phase, face, az in views:
                pid = f'grown-{model}-{style}-{len(row)}'
                panels.append({'id': pid, 'azimuth': az, 'span': 11.5, 'centerY': 7.5,
                               'actors': [{'model': model, 'action': action, 'phase': phase, 'face': face,
                                           'scale': 1.0, 'wear': 'cloth', 'style': style}]})
                row.append((pid, f'{model} {sname} {vname}' if not row else vname))
            rows.append(row)
    return panels, rows


def grown_matrix_panels():
    panels, rows = [], []
    for model in MODELS:
        row = []
        for style, slabel in STYLES:
            sname = slabel.split('（')[0]
            pid = f'gmat-{model}-{style}'
            az = 0.75 if style not in ('letter', 'tiger') else 3.14159 if style == 'letter' else 0.75
            panels.append({'id': pid, 'azimuth': az, 'span': 11.5, 'centerY': 7.5,
                           'actors': [{'model': model, 'action': 'idle', 'phase': 0.0, 'face': 'neutral',
                                       'scale': 1.0, 'wear': 'cloth', 'style': style}]})
            row.append((pid, f'{model} {sname}' if not row else sname))
        rows.append(row)
    return panels, rows


COAT_VIEWS = (('正面', 0.0, .12), ('3/4 前', .75, .3), ('侧面', 1.5708, .12), ('3/4 后', 2.4, .3), ('背面', 3.14159, .12))


def raincoat_panels(models, moves=(('idle', 0, 'neutral'),), views=COAT_VIEWS, extra=None):
    """One row per model and move; "hatless" and "belly" go through `extra` into the actor."""
    panels, rows = [], []
    for model in models:
        for action, phase, face in moves:
            row = []
            for vname, az, up in views:
                pid = f'coat-{model}-{action}-{phase}-{len(row)}-{len(rows)}'
                high = 'bean' in model
                panels.append({'id': pid, 'azimuth': az, 'elevation': up, 'span': 15 if high else 12.5, 'centerY': 9 if high else 7.5,
                               'actors': [{'model': model, 'action': action, 'phase': phase, 'face': face, 'wear': 'raincoat', **(extra or {})}]})
                row.append((pid, f'{model} {action} {phase} {vname}' if not row else vname))
            rows.append(row)
    return panels, rows


def raincoat_sheet(models, target, title, **options):
    panels, rows = raincoat_panels(models, **options)
    draw(panels, models)
    sheet(rows, title, target)


def draw(panels, models=MODELS):
    task_file = WORK / 'tasks.json'
    WORK.mkdir(parents=True, exist_ok=True)
    task_file.write_text(json.dumps({'width': W, 'height': H, 'work': str(WORK), 'textures': textures(models), 'panels': panels}), encoding='utf-8')
    subprocess.run(['node', str(Path(__file__).with_name('preview_wear.cjs')), '--tasks', str(task_file)], check=True)


def sheet(rows, title, file):
    font = ImageFont.truetype('C:/Windows/Fonts/msyh.ttc', 13)
    cols = max(len(r) for r in rows)
    image = Image.new('RGB', (W * cols, 30 + (H + 4) * len(rows)), BG)
    draw = ImageDraw.Draw(image)
    draw.text((8, 6), title, font=font, fill=(10, 10, 10))
    for r, row in enumerate(rows):
        for c, (pid, label) in enumerate(row):
            tile = Image.frombytes('RGBA', (W, H), (WORK / f'{pid}.rgba').read_bytes())
            bg = Image.new('RGBA', (W, H), BG + (255,))
            bg.alpha_composite(tile)
            d = ImageDraw.Draw(bg)
            d.text((5, 3), label, font=font, fill=(10, 10, 10, 255))
            d.rectangle([0, 0, W - 1, H - 1], outline=(160, 160, 160, 255))
            image.paste(bg.convert('RGB'), (c * W, 30 + r * (H + 4)))
    image.save(OUT / file)
    print(OUT / file)


def icons():
    font = ImageFont.truetype('C:/Windows/Fonts/msyh.ttc', 13)
    goods = ASSETS / 'textures/item'
    names = ['swaddle_cloth'] + [f'swaddle_cloth_{s}' for s, _ in STYLES[1:]]
    image = Image.new('RGB', (900, 640), BG)
    draw = ImageDraw.Draw(image)
    draw.text((8, 6), '襁褓布物品图标（1x 与 4x，同一物品 swaddle_cloth 按款式切换）', font=font, fill=(10, 10, 10))
    for n, name in enumerate(names):
        icon = Image.open(goods / f'{name}.png').convert('RGBA')
        x = 10 + n * 108
        tray = Image.new('RGBA', (100, 100), (139, 139, 139, 255))
        tray.alpha_composite(icon.resize((64, 64), Image.NEAREST), (18, 4))
        tray.alpha_composite(icon, (42, 76))
        image.paste(tray.convert('RGB'), (x, 30))
        draw.text((x, 134), STYLES[n][1].split('（')[0], font=font, fill=(10, 10, 10))
    draw.text((8, 160), '身上贴图：单片树叶（四个失护阶段，各为干净／积便染色，2x）　布料平铺 2×2（8x）　装饰图集（4x）', font=font, fill=(10, 10, 10))
    leaf = Image.open(ASSETS / 'textures/misc/swaddle_leaf_wear.png').convert('RGBA')
    panel = Image.new('RGBA', (256, 512), (110, 110, 110, 255))
    panel.alpha_composite(leaf.resize((64, 512), Image.NEAREST), (96, 0))
    image.paste(panel.convert('RGB').resize((224, 448), Image.NEAREST), (10, 184))
    for n, fabric in enumerate(FABRICS):
        tile = Image.open(ASSETS / f'textures/misc/swaddle/{fabric}.png').convert('RGBA')
        big = Image.new('RGBA', (32, 32))
        for a in range(2):
            for b in range(2):
                big.paste(tile, (a * 16, b * 16))
        image.paste(big.resize((128, 128), Image.NEAREST).convert('RGB'), (250 + n % 3 * 136, 184 + n // 3 * 136))
    trim = Image.open(ASSETS / 'textures/misc/swaddle_trim.png').convert('RGBA')
    panel = Image.new('RGBA', (256, 256), (110, 110, 110, 255))
    panel.alpha_composite(trim.resize((256, 256), Image.NEAREST))
    image.paste(panel.convert('RGB'), (250, 460 - 70))
    image.save(OUT / 'icons.png')
    print(OUT / 'icons.png')


def main():
    if '--raincoat' in sys.argv:
        # the raincoat on every form from five sides, and on the move
        target = OUT.parent / 'raincoat'
        target.mkdir(parents=True, exist_ok=True)
        raincoat_sheet(MODELS, target / 'forms.png', '雨衣五视图（八种成体）')
        raincoat_sheet(('reimu', 'marisa', 'chen'), target / 'moves.png', '雨衣动作（走、跳、转、睡、吃）', moves=(
            ('waddle', .25, 'neutral'), ('hop', .4, 'neutral'), ('turn', .5, 'neutral'), ('sleep', .5, 'sleep'), ('eat', .4, 'neutral')))
        return
    if '--grown' in sys.argv:
        # Render 8x8 matrix overview + per-pair full 5-view sheets for all 8 styles on all 8 grown species.
        mat_panels, mat_rows = grown_matrix_panels()
        pair_defs = (('grown_reimu_marisa', ('reimu', 'marisa')),
                     ('grown_alice_chen', ('alice', 'chen')),
                     ('grown_patchouli_myon', ('patchouli', 'myon')),
                     ('grown_remilia_flandre', ('remilia', 'flandre')))
        all_panels = list(mat_panels)
        pair_rows = []
        for name, mods in pair_defs:
            p, r = grown_panels(mods)
            all_panels += p
            pair_rows.append((name, mods, r))
        tasks = {'width': W, 'height': H, 'work': str(WORK), 'textures': textures(), 'panels': all_panels}
        task_file = WORK / 'tasks.json'
        task_file.write_text(json.dumps(tasks), encoding='utf-8')
        subprocess.run(['node', str(Path(__file__).with_name('preview_wear.cjs')), '--tasks', str(task_file)], check=True)
        target = OUT.parent / 'swaddle-grown'
        target.mkdir(parents=True, exist_ok=True)
        sheet(mat_rows, '成体布襁褓 8×8 总览（8 种成体 × 8 款襁褓布；首字母款示背面）', target / 'matrix.png')
        for name, mods, r in pair_rows:
            sheet(r, f'成体布襁褓五视图（{" / ".join(mods)} × 8 款：正面／侧面／背面／跳跃／睡眠）', target / f'{name}.png')
        return
    if '--neglect' in sys.argv:
        panels, rows = neglect_panels()
        tasks = {'width': W, 'height': H, 'work': str(WORK), 'textures': textures(), 'panels': panels}
        task_file = WORK / 'tasks.json'
        task_file.write_text(json.dumps(tasks), encoding='utf-8')
        subprocess.run(['node', str(Path(__file__).with_name('preview_wear.cjs')), '--tasks', str(task_file)], check=True)
        target = OUT.parent / 'swaddle-neglect-art'
        target.mkdir(parents=True, exist_ok=True)
        sheet(rows, '树叶襁褓失护（各形态赤油）：叶片 0–3 段、潴留肿胀（只向后鼓、头发随身体不外扩）、便秘遗体保留硬叶与肿胀（无遗体图集的形态用睡脸）',
              target / 'neglect.png')
        return
    leaf, leaf_rows = leaf_panels()
    cloth, cloth_rows = cloth_panels()
    fit, fit_rows = fit_panels()
    tasks = {'width': W, 'height': H, 'work': str(WORK), 'textures': textures(), 'panels': leaf + cloth + fit}
    task_file = WORK / 'tasks.json'
    task_file.write_text(json.dumps(tasks), encoding='utf-8')
    subprocess.run(['node', str(Path(__file__).with_name('preview_wear.cjs')), '--tasks', str(task_file)], check=True)
    OUT.mkdir(parents=True, exist_ok=True)
    for old in OUT.glob('*.png'):
        old.unlink()
    sheet(leaf_rows, '树叶襁褓离线预览（CareWearRenderer 逐行移植；姿态取运行动作）：一片叶，叶柄在油菊处，从后兜过底部包到前方排泄口，脸、头发、帽饰外露',
          'leaf.png')
    sheet(cloth_rows, '布襁褓八款离线预览（同一物品 swaddle_cloth，款式存于物品数据）：贴皮肤的包被、头发在外，翻折边／荷叶边、交叠襟与蝴蝶结、背后字母、虎纹、外出胶底与挎包、厚绒绒球',
          'cloth.png')
    sheet(fit_rows, '襁褓贴皮肤、头发在外（近景）：鬓发、单辫、长鬓发、侧发与后发都盖在叶片和布外，不被吞进去也不从布里穿出；子油 .40、赤油 .18',
          'fit.png')
    icons()


if __name__ == '__main__':
    sys.exit(main())
