"""Generate the static Wiki-style preview workbench from existing catalogues and generators.

Sources (zero hand-maintained duplicate lists):
- `build_review_catalog.catalog()` (24 runtime models, clips, textures, 38k audio lines)
- `build_preview_library.build()` (76 items & blocks, 385 museum scenarios, categories)
- `build_player_entries.write_entries()` (featured/moment/clip live player entries)
- `face_catalog_data` & `presentation_atoms_data` (face registry, emotion families, tiers, capability groups)
- `museum_scenarios` & `museum_fields` (scenario watch notes, NBT actors/items, museum fields)
- `preview/hub/categories.json` (Wiki tree, topic archive regex rules, species-item links, action labels)
- Non-recursive top-level scan of `<out>/` for `demo-*` recordings, specialist tools, and one-off topic pages.
"""
from collections import Counter, defaultdict
from datetime import datetime
import argparse
import html
from html.parser import HTMLParser
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
from urllib.parse import quote, unquote, urlencode, urlsplit

from PIL import Image

import face_catalog_data as FD
import presentation_atoms_data as PA
from build_player_entries import ATTACHMENT_MOMENTS, MOMENTS, moment_entry_id
from museum_actions import NAMES as ACTION_NAMES
import museum_fields
import museum_scenarios

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'
LIB = ROOT / 'standards/yukkuri-library'
E = html.escape

SPECIES_GROUP_ORDER = ['普通种', '亚种', '捕食种', '家油', '不足形态']
SPECIES_GROUP_SLUGS = {
    '普通种': 'normal',
    '亚种': 'subspecies',
    '捕食种': 'predator',
    '家油': 'house',
    '不足形态': 'deficient',
}
BASE_SPECIES_NAMES = {
    'reimu': '灵梦', 'marisa': '魔理沙', 'chen': '橙', 'alice': '爱丽丝',
    'patchouli': '帕秋莉', 'myon': '妖梦', 'remilia': '蕾米莉亚', 'flandre': '芙兰',
}
FACE_FAMILY_LABELS = {
    'neutral': ('平常', '中性、思考与基础神态'),
    'joy': ('喜悦', '开心、满足、自豪与亲昵'),
    'bittersweet': ('苦乐', '含泪而笑的复杂表情'),
    'sad': ('悲伤', '委屈、哭泣、痛楚与哀悼'),
    'anger': ('生气', '鼓腮、不满、鄙视与嫉妒'),
    'fear': ('惊吓与困惑', '受惊、慌乱、发抖与疑惑'),
    'shy': ('害羞与羞愧', '脸红、窘迫与不好意思'),
    'disgust': ('厌恶与难吃', '拒食、反胃与嫌弃'),
    'body': ('生理状态', '睡眠、打哈欠、流口水与发冷'),
    'task': ('动作进行中', '咀嚼、舔舐、饮水与捕咬'),
    'vacant': ('失神、濒死与遗骸', '呆滞、冻僵、非油症、濒死与遗体'),
}
FACE_FAMILY_ORDER = list(FACE_FAMILY_LABELS)
SITUATION_LABELS = {
    'pinned': '被按住', 'held': '被握持／贴窗', 'struck': '受击', 'dying': '濒死',
    'dead': '遗体', 'stiff': '低温僵直', 'cold': '受冷发抖', 'sleep': '睡眠',
    'syndrome': '非油症', 'shattered': '崩溃破裂', 'sukkiri': '素鸡立', 'adult': '成年状态',
}
MOTION_FAMILY_LABELS = {
    'emotion': '情绪反应', 'locomotion': '移动与步态', 'social_greeting': '社交与问候',
    'care_feeding': '照料与进食', 'birth': '繁殖与分娩', 'braid_carry': '辫子与搬运',
    'hat_boat': '帽船与划行', 'water': '涉水与落水', 'other': '其他动作',
}
MOTION_TIER_LABELS = {'base': '基本动作', 'composite': '组装动作', 'special': '特殊动作', '': '运行片段'}
MAP_TABLE_LABELS = {'behaviors': '行为', 'reactions': '反应', 'groups': '群体', 'conditions': '身体状态'}
AGE_LABELS = {'adult': '成体口吻', 'young': '幼语声线', 'juvenile': '子油声线', 'baby': '赤油声线', 'song': '生态哼唱'}
CMD_LABELS = {
    'demo_record': '交互录像', 'video': '对比录像', 'viewer': '三维查看器', 'strip': '渲染条',
    'collection': '专题图集', 'capture': '截图实录', 'moment': '演出入口', 'motion': '动作分镜',
    'faces': '表情对比', 'face-catalog': '表情梳理', 'presentation-atoms': '演出原子',
    'cold-stiff': '专项预览', 'hair': '专项预览', 'static': '专题页',
}
ITEM_SUBGROUP_ORDER = [
    ('life', '饮食、窝铺与日常'),
    ('health', '医疗、伤病与接触工具'),
    ('headwear', '头饰与身份饰物'),
    ('pets', '宠物、玩具、运输与徽章'),
    ('family', '繁殖、襁褓与育幼'),
    ('wild', '野外住所与储粮'),
    ('water', '水上与帽船'),
    ('house', '家油生态'),
    ('human', '人类街道、商店与设施'),
    ('species', '种族与特殊形态用品'),
    ('social', '观察与记录'),
    ('other', '其他'),
]
PERF_CATEGORY_RULES = [
    ('body', re.compile(r'wound|scratch|mold|hurt|pain|dying|dead|remains|cold|freeze|stiff|shiver|seize|non_yukkuri|hat_jostle|hat_slip|hatless|pin_|fright|leak|vomit|sneeze|weak|frail|sanction|flick', re.I)),
    ('family', re.compile(r'birth|labor|sukkiri|pair|court|rapem|child|baby|newborn|feed_child|first_toilet|swaddle|sever|indep|mourn|family|kin|parent|stem|call_child', re.I)),
    ('life', re.compile(r'eat|meal|food|drink|sleep|wake|sunbathe|juice|soak|toilet|wash|clean|rub|nuzzle|groom|rest|idle|yawn|drool|content', re.I)),
    ('ecology', re.compile(r'rain|thunder|water|boat|hat_climb|hat_pull|hat_over|paddle|shore|swim|drown|wet|house_|nest_|forage|dig|shelter|predator|sumo|migrate|den|bark|branch', re.I)),
    ('human', re.compile(r'pet|owner|shop|badge|exam|park|play|toy|doll|slide|trampoline|pool|tunnel|window|leash|lead|street|bin|bench|rule|confess|lie|hide|scold|praise|boast', re.I)),
]


def read_json(path):
    return json.loads(Path(path).read_text(encoding='utf-8'))


def load_event_labels(config):
    """Load Chinese titles for dialogue/sound events from situation corpus plus categories fallback."""
    labels = {}
    sit_path = ROOT / 'art/dialogue/corpus/situation.json'
    if sit_path.is_file():
        try:
            sit = read_json(sit_path)
            for row in sit.get('events', []):
                eid = row.get('event') or row.get('id')
                zh = (row.get('zh') or '').strip()
                if eid and zh:
                    labels[eid] = zh
        except (OSError, ValueError):
            pass
    for eid, zh in config.get('wiki', {}).get('eventLabels', {}).items():
        if zh:
            labels.setdefault(eid, str(zh))
    return labels


def derive_topic_title(name, raw_title, cmd, action_labels, model_names, tool_names):
    """Provide a readable Chinese display title when a topic page only carried its English folder slug."""
    if name in tool_names:
        return tool_names[name][0]
    if raw_title and re.search(r'[\u4e00-\u9fff]', raw_title):
        return raw_title
    if name.startswith('motion-'):
        rest = name[7:]
        matched_model = None
        for mid in sorted(model_names, key=len, reverse=True):
            dash_mid = mid.replace('_', '-')
            if rest.endswith('-' + dash_mid):
                matched_model = mid
                clip_part = rest[:-(len(dash_mid) + 1)]
                break
        if matched_model:
            clip_id = clip_part.replace('-', '_')
            clip_label = action_labels.get(clip_id, action_labels.get(clip_part, clip_id))
            return f'动作渲染条：{model_names[matched_model]} · {clip_label}'
    if name.startswith('demo-'):
        return f'交互录像（历史场景）'
    prefix_hints = (
        ('wp-art-', '美术专项对比'),
        ('wp-hair', '发束与头发专项'),
        ('wp-braid', '辫子动作专项'),
        ('wp-face', '表情专项对比'),
        ('wp-non-yu', '非油症专项对比'),
        ('wp-aquatic', '水生帽船专项'),
        ('wp-hat-board', '帽船登船专项'),
        ('wp-mesh-lint', '模型网格校验'),
        ('pred-tease-', '捕食种戏弄专项'),
        ('pred-', '捕食种专项'),
        ('redo-', '动作重做对比'),
        ('cmp-redo-', '动作新旧对比'),
        ('item-', '物品图标与外观'),
        ('hair-', '发束效果对比'),
        ('braid-', '辫子效果对比'),
        ('face-', '表情对比页'),
        ('selfcheck-', '自查预览页'),
    )
    for pref, zh in prefix_hints:
        if name.startswith(pref):
            return zh
    cmd_zh = CMD_LABELS.get(cmd or 'static', '专题页')
    return raw_title or cmd_zh


def slugify(value):
    return re.sub(r'[^a-zA-Z0-9._-]+', '_', str(value)).strip('_') or 'item'


def display_model_name(ident, raw_name):
    if ident == 'flandre' or raw_name == '弗兰':
        return '芙兰'
    return raw_name


def base_species_of(model_id):
    for prefix in ('house_reimu', 'house_marisa'):
        if model_id == prefix:
            return prefix.split('_', 1)[1]
    for base in BASE_SPECIES_NAMES:
        if model_id == base or model_id.startswith(base + '_'):
            return base
    return model_id


def shared_previews_dir():
    try:
        common = subprocess.check_output(
            ['git', 'rev-parse', '--path-format=absolute', '--git-common-dir'],
            cwd=ROOT, text=True, stderr=subprocess.DEVNULL).strip()
        return Path(common).parent / '.local/previews'
    except Exception:
        return ROOT / '.local/previews'


def extract_scenario_links(scenario, model_ids, item_ids):
    """Extract real species/forms and items referenced by a museum scenario's setup commands."""
    blob = '\n'.join(list(scenario.lines) + list(scenario.late_lines) + [str(g) for g in scenario.give])
    models, items = set(), set()
    for match in re.findall(r'mcyukkuri:([a-z0-9_]+)', blob):
        if match in model_ids:
            models.add(match)
        if match in item_ids:
            items.add(match)
    # Detect explicit subspecies/congenital/deibu NBT tags on summoned entities.
    nbt_map = {
        'WASA_REIMU': 'reimu_wasa',
        'KOTATSU_MARISA': 'marisa_kotatsu',
        'SHELL_MARISA': 'marisa_tsumuri',
        'TSUMURI_MARISA': 'marisa_tsumuri',
        'LONGTAIL_CHEN': 'chen_longtail',
        'ROUNDTAIL_CHEN': 'chen_roundtail',
        'REDEYE_MYON': 'myon_redeye',
    }
    for kind in re.findall(r'Kind:"([^"]+)"', blob):
        if kind in nbt_map and nbt_map[kind] in model_ids:
            models.add(nbt_map[kind])
    if 'Deibu:1b' in blob:
        if 'WASA_REIMU' in blob and 'reimu_wasa_deibu' in model_ids:
            models.add('reimu_wasa_deibu')
        elif 'reimu_deibu' in model_ids:
            models.add('reimu_deibu')
    cong_suffix = {'BEAN_BODY': '_bean', 'SPARSE_HAIR': '_sparse', 'FACE_ASYMMETRY': '_face'}
    for line in list(scenario.lines) + list(scenario.late_lines):
        if 'Congenital:"' in line:
            m_sp = re.search(r'summon\s+mcyukkuri:(reimu|marisa)\b', line)
            m_cg = re.search(r'Congenital:"([^"]+)"', line)
            if m_sp and m_cg and m_cg.group(1) in cong_suffix:
                cand = m_sp.group(1) + cong_suffix[m_cg.group(1)]
                if cand in model_ids:
                    models.add(cand)
    return sorted(models), sorted(items)


def safe_rel_url(path_str):
    """URL-encode spaces or special characters in relative file paths while preserving `/` separators."""
    return quote(str(path_str), safe='/')


def scan_topics(out, topic_rules, scenario_map, lib_cat_to_wiki, action_labels=None, model_names=None):
    """Non-recursive scan of top-level directories in `out` (never recurse into subdirs)."""
    action_labels = action_labels or {}
    model_names = model_names or {}
    topics = []
    demos_by_scene = {}
    tools = {}
    compiled = [(r['category'], re.compile(r['match'], re.I)) for r in topic_rules]
    reserved = {'inbox', 'wiki', 'library'}
    tool_names = {
        'face-catalog': ('表情与固定演出梳理', '按情绪族看全量表情、固定演出行与配置审计'),
        'presentation-atoms': ('演出原子与能力矩阵', '形态×能力矩阵、分类轴与情绪族规范'),
        'kit': ('基础表情与动作目录', '已认可表情引用统计与基础动作速查'),
        'emotes': ('头顶符号图鉴', '9 种头顶情绪符号与触发语境'),
        'models': ('三维模型旧版总览', '全部运行模型与贴图核对列表'),
    }
    if not out.is_dir():
        return topics, demos_by_scene, tools

    for entry in sorted(out.iterdir(), key=lambda p: p.name):
        if not entry.is_dir() or entry.name.startswith('_') or entry.name in reserved:
            continue
        index_html = entry / 'index.html'
        if not index_html.is_file():
            continue
        name = entry.name
        # Non-recursive: direct child files only!
        files = sorted(c.name for c in entry.iterdir() if c.is_file())
        tj_path = entry / 'topic.json'
        cmd, title, inputs = '', '', {}
        if tj_path.is_file():
            try:
                tj = read_json(tj_path)
                cmd = str(tj.get('command') or '')
                title = str(tj.get('title') or '').strip()
                inputs = tj.get('inputs') if isinstance(tj.get('inputs'), dict) else {}
            except (OSError, ValueError):
                pass
        if not title:
            try:
                snippet = index_html.read_text(encoding='utf-8', errors='replace')[:3000]
                m = re.search(r'<title>([^<]+)</title>', snippet, re.I) or re.search(r'<h1[^>]*>([^<]+)</h1>', snippet, re.I)
                if m:
                    title = html.unescape(m.group(1)).strip()
            except OSError:
                pass
        title = derive_topic_title(name, title, cmd, action_labels, model_names, tool_names)
        mtime = index_html.stat().st_mtime
        date_str = datetime.fromtimestamp(mtime).strftime('%Y-%m-%d')
        mp4s = [f for f in files if f.lower().endswith('.mp4')]
        imgs = [f for f in files if f.lower().endswith(('.jpg', '.jpeg', '.png', '.webp', '.gif'))]
        thumb = None
        for preferred in ('thumb.jpg', 'thumb.png', 'compare.png', 'strip.png', 'contact.png', 'emotes.png'):
            if preferred in files:
                thumb = f'{name}/{preferred}'
                break
        if not thumb and imgs:
            thumb = f'{name}/{imgs[0]}'
        if thumb:
            thumb = safe_rel_url(thumb)

        scene_id = None
        wiki_cat = 'archive'
        if name.startswith('demo-'):
            cand_scene = inputs.get('scene') or name[5:]
            if cand_scene in scenario_map:
                scene_id = cand_scene
                scn = scenario_map[scene_id]
                wiki_cat = lib_cat_to_wiki.get(scn['category'], 'demos')
                demos_by_scene[scene_id] = dict(
                    dir=name,
                    title=title,
                    video=safe_rel_url(f'{name}/{mp4s[0]}') if mp4s else None,
                    videos=[safe_rel_url(f'{name}/{m}') for m in mp4s],
                    thumb=thumb,
                    url=safe_rel_url(f'{name}/index.html'),
                    date=date_str,
                    mtime=mtime,
                )
            else:
                wiki_cat = next((c for c, rx in compiled if rx.search(name)), 'demos')
        else:
            wiki_cat = next((c for c, rx in compiled if rx.search(name)), 'archive')

        clip_refs = []
        if isinstance(inputs.get('clip'), str):
            clip_refs.append(inputs['clip'])
        elif isinstance(inputs.get('clip'), list):
            clip_refs.extend(str(c) for c in inputs['clip'])

        item = dict(
            id=name,
            title=title,
            command=cmd or 'static',
            commandLabel=CMD_LABELS.get(cmd or 'static', cmd or '专题页'),
            category=wiki_cat,
            sceneId=scene_id,
            clips=clip_refs,
            date=date_str,
            mtime=mtime,
            url=safe_rel_url(f'{name}/index.html'),
            thumb=thumb,
            videoCount=len(mp4s),
            imageCount=len(imgs),
            firstVideo=safe_rel_url(f'{name}/{mp4s[0]}') if mp4s else None,
            isDemo=name.startswith('demo-') and bool(mp4s),
        )
        topics.append(item)
        if name in tool_names:
            t_label, t_desc = tool_names[name]
            tools[name] = dict(id=name, title=t_label, description=t_desc, url=f'{name}/index.html',
                               thumb=thumb, date=date_str)

    topics.sort(key=lambda t: (-t['mtime'], t['id']))
    return topics, demos_by_scene, tools


def sync_media(out, library_items, face_ids):
    """Copy small static media (item icons, face thumbs, emote sprites) inside `out/wiki/media/` so every link is self-contained and relative."""
    media_root = out / 'wiki/media'
    faces_dir = media_root / 'faces'
    items_dir = media_root / 'items'
    emotes_dir = media_root / 'emotes'
    for d in (faces_dir, items_dir, emotes_dir):
        d.mkdir(parents=True, exist_ok=True)

    shared = shared_previews_dir()
    face_thumbs = {}
    for fid in face_ids:
        candidates = [
            LIB / f'expressions/thumbnails/{fid}.png',
            out / f'face-catalog/f_{fid}.png',
            shared / f'face-catalog/f_{fid}.png',
        ]
        src = next((c for c in candidates if c.is_file()), None)
        if src:
            dst = faces_dir / f'{fid}.png'
            if not dst.is_file() or dst.stat().st_size != src.stat().st_size:
                shutil.copy2(src, dst)
            face_thumbs[fid] = f'wiki/media/faces/{fid}.png'

    item_images = {}
    for row in library_items:
        ident = row['id'].removeprefix('item:')
        img = row.get('image')
        if not img:
            continue
        if img.startswith('/'):
            src = ROOT / img.lstrip('/')
            if src.is_file():
                dst = items_dir / f'{ident}{src.suffix}'
                if not dst.is_file() or dst.stat().st_size != src.stat().st_size:
                    shutil.copy2(src, dst)
                item_images[ident] = f'wiki/media/items/{dst.name}'
        else:
            if (out / img).is_file():
                item_images[ident] = img

    emotes_json = read_json(ASSETS / 'textures/emote/emotes.json')
    atlas_src = ASSETS / 'textures/emote/atlas.png'
    emote_items = []
    if atlas_src.is_file():
        cell_size = int(emotes_json.get('cell_size', 16))
        with Image.open(atlas_src).convert('RGBA') as atlas:
            for row in emotes_json.get('emotes', []):
                cx, cy = row['cell']
                crop = atlas.crop((cx * cell_size, cy * cell_size, (cx + 1) * cell_size, (cy + 1) * cell_size))
                up = crop.resize((64, 64), Image.NEAREST)
                dst = emotes_dir / f"{row['id']}.png"
                up.save(dst)
                emote_items.append(dict(id=row['id'], meaning=row['meaning'], use=row['use'],
                                        image=f"wiki/media/emotes/{row['id']}.png"))
    return face_thumbs, item_images, emote_items


def build_data_model(catalog, library, entries_data, out):
    """Assemble the complete cross-linked Wiki graph from existing generators (no duplicate hand-maintained lists)."""
    config = read_json(ROOT / 'preview/hub/categories.json')
    wiki_cfg = config['wiki']
    wiki_cats = wiki_cfg['categories']
    wiki_cat_by_id = {c['id']: c for c in wiki_cats}
    lib_cat_to_wiki = {}
    for c in wiki_cats:
        for lc in c.get('libraryCategories', []):
            lib_cat_to_wiki[lc] = c['id']
    action_labels = {**ACTION_NAMES, **config.get('actionLabels', {})}

    # --- 1. Models / Species (24 forms) ---
    cap_groups = PA.capability_groups()
    face_lib = FD.face_library()
    reg_data = read_json(LIB / 'expressions/registry.json')
    reg_faces = reg_data['faces']
    face_meta = FD.labels()
    mood_map, valence_map = FD.mood_tables()
    moments_raw = FD.moments()
    moment_rows_list = FD.moment_rows()
    moment_rows_by_id = {r['id']: r for r in moment_rows_list}
    clip_face_rows = FD.clip_faces()
    tiers_map = FD.tiers()

    models = []
    models_by_id = {}
    all_clip_models = defaultdict(list)
    all_clip_meta = {}
    for m in catalog['models']:
        ident = m['id']
        name = display_model_name(ident, m['name'])
        caps = [g for g, info in cap_groups.items() if g != 'all' and ident in info['members']]
        selectable_faces = [f for f in face_lib['models'][ident]['selectable'] if f in reg_faces and not reg_faces[f].get('frame_of')]
        clips_dict = m['clips']
        for cid, cinfo in clips_dict.items():
            all_clip_models[cid].append(ident)
            all_clip_meta.setdefault(cid, dict(duration=cinfo['duration'], loop=cinfo.get('loop', False)))
        thumb_rel = f"models/thumbs/{ident}.png"
        model_rec = dict(
            id=ident,
            name=name,
            group=m['group'],
            baseSpecies=base_species_of(ident),
            formScale=m['formScale'],
            thumb=thumb_rel if (out / thumb_rel).is_file() else None,
            clips=sorted(clips_dict),
            confirmedActions=list(m.get('actions', [])),
            capabilities=caps,
            faces=selectable_faces,
            items=list(wiki_cfg.get('speciesItems', {}).get(ident, [])),
            performances=[],
            scenes=[],
        )
        models.append(model_rec)
        models_by_id[ident] = model_rec

    # --- 2. Items & Blocks (76 registered items) ---
    lib_items = [e for e in library['entries'] if e['kind'] == 'item']
    lib_scenarios = [e for e in library['entries'] if e['kind'] == 'scenario']
    lib_cat_labels = {c['id']: c['label'] for c in config['categories']}

    # --- 3. Expressions / Faces ---
    face_ids_all = list(reg_faces)
    face_thumbs, item_images, emote_items = sync_media(out, lib_items, face_ids_all)

    items = []
    items_by_id = {}
    for row in lib_items:
        ident = row['id'].removeprefix('item:')
        lib_cat = row['category']
        wiki_cat = lib_cat_to_wiki.get(lib_cat, 'items')
        rec = dict(
            id=ident,
            title=row['title'],
            libCategory=lib_cat,
            libCategoryLabel=lib_cat_labels.get(lib_cat, lib_cat),
            wikiCategory=wiki_cat,
            visual=row['visual'],
            summary=row['summary'],
            registration=row.get('registration', ''),
            image=item_images.get(ident),
            isPixelIcon=row['visual'] == '物品图标',
            playerEntry='item-' + ident,
            species=[m['id'] for m in models if ident in m['items']],
            scenes=[],
        )
        items.append(rec)
        items_by_id[ident] = rec

    # --- 4. Clips / Motions ---
    clip_faces_by_clip = defaultdict(list)
    for src, cname, dur, loop, spans, yields in clip_face_rows:
        clip_faces_by_clip[cname].append(dict(source=src, spans=spans, yields=yields))

    recipe_clips = PA.recipe().get('clips', {})
    clip_ids = sorted(set(all_clip_models) | set(tiers_map))
    clips = []
    clips_by_id = {}
    seen_clip_slugs = set()
    for cid in clip_ids:
        sl = slugify(cid)
        assert sl not in seen_clip_slugs, f'Duplicate motion slug: {sl}'
        seen_clip_slugs.add(sl)
        tier_row = tiers_map.get(cid, {})
        rec_row = recipe_clips.get(cid, {})
        meta = all_clip_meta.get(cid, {})
        dur = meta.get('duration') or rec_row.get('duration') or FD.clip_seconds(cid)
        loop = meta.get('loop', rec_row.get('loop', False))
        sup_models = [m['id'] for m in models if cid in m['clips']]
        c_faces = []
        for cf in clip_faces_by_clip.get(cid, []):
            for a, b, fid in cf['spans']:
                c_faces.append(dict(start=a, end=b, face=fid, source=cf['source']))
        rec = dict(
            id=cid,
            slug=sl,
            title=action_labels.get(cid, cid),
            family=tier_row.get('family') or 'other',
            familyLabel=MOTION_FAMILY_LABELS.get(tier_row.get('family') or 'other', '其他动作'),
            tier=tier_row.get('tier') or '',
            tierLabel=MOTION_TIER_LABELS.get(tier_row.get('tier') or '', '运行片段'),
            duration=round(float(dur), 3),
            loop=bool(loop),
            requires=list(rec_row.get('requires') or ([] if len(sup_models) < len(models) else ['all'])),
            fallback=rec_row.get('base') or None,
            models=sup_models,
            faceSpans=c_faces,
            performances=[],
            topics=[],
        )
        clips.append(rec)
        clips_by_id[cid] = rec

    # --- 5. Performances (13 featured + 244 moments from entries_data) ---
    entries_by_id = {e['id']: e for e in entries_data['entries']}
    featured_ids = list(MOMENTS) + list(ATTACHMENT_MOMENTS) + ['family-feed', 'adult-pairing', 'alice-rapem', 'strike_scratches']
    perf_entries = [e for e in entries_data['entries'] if e['category'] == 'performances' and ('steps' in e or e['id'] in featured_ids)]
    performances = []
    perfs_by_id = {}
    perfs_by_moment = {}
    face_to_perfs = defaultdict(list)
    seen_perf_slugs = set()

    for pe in perf_entries:
        pid = pe['id']
        sl = slugify(pid)
        assert sl not in seen_perf_slugs, f'Duplicate performance slug: {sl}'
        seen_perf_slugs.add(sl)
        is_featured = pid in featured_ids
        moment_id = pe.get('moment')
        mrow = moment_rows_by_id.get(moment_id) if moment_id else None
        variants = list(pe.get('variants') or ([pe['model']] if 'model' in pe else []))
        steps_out = []
        used_faces = []
        used_clips = []
        total_sec = 0.0
        for idx, step in enumerate(pe.get('steps', [])):
            cid = step['clip']
            if cid not in used_clips:
                used_clips.append(cid)
            tempo = step.get('tempo', 1) or 1
            base_dur = step.get('duration') or (clips_by_id[cid]['duration'] if cid in clips_by_id else 1.0)
            dur = base_dur / tempo if 'duration' not in step else base_dur
            total_sec += dur
            s_faces = [[t, f] for t, f in step.get('faces', [])]
            for _, f in s_faces:
                if f not in used_faces:
                    used_faces.append(f)
            steps_out.append(dict(
                index=idx + 1,
                clip=cid,
                clipTitle=action_labels.get(cid, cid),
                tempo=tempo,
                duration=round(float(dur), 2),
                faces=s_faces,
                emote=step.get('emote', ''),
                particle=step.get('particle', ''),
                sound=step.get('sound', ''),
                caption=step.get('caption', ''),
                stance=step.get('stance', ''),
            ))
        cond_face = pe.get('condition_face') or (mrow['condition_face'] if mrow else '')
        cond_name = pe.get('face_condition') or (mrow['face_condition'] if mrow else '')
        if cond_face and cond_face not in used_faces:
            used_faces.append(cond_face)
        if pid == 'leak':
            for lf in ('leak_startle', 'leak_flow', 'side_teary'):
                if lf not in used_faces:
                    used_faces.append(lf)
        partner = pe.get('partner')
        if partner:
            for ps in partner.get('steps', []):
                for _, pf in ps.get('faces', []):
                    if pf not in used_faces:
                        used_faces.append(pf)
                if ps['clip'] not in used_clips:
                    used_clips.append(ps['clip'])
            if partner.get('clip') and partner['clip'] not in used_clips:
                used_clips.append(partner['clip'])
        maps = mrow['maps'] if mrow else []
        map_tables = sorted({t for t, _ in maps})
        search_text = ' '.join([pid, moment_id or '', pe['title'], *[k for _, k in maps], *used_clips])
        gameplay_cat = next((c for c, rx in PERF_CATEGORY_RULES if rx.search(search_text)), 'motions')

        rec = dict(
            id=pid,
            slug=sl,
            title=pe['title'],
            featured=is_featured,
            momentId=moment_id or '',
            loop=bool(pe.get('loop')),
            duration=round(total_sec, 2),
            variants=variants,
            defaultModel=variants[0] if variants else 'reimu',
            steps=steps_out,
            partner=partner,
            held=pe.get('held'),
            hat=pe.get('hat'),
            hasLeak=bool(pe.get('leak')),
            hasFilling=bool(pe.get('filling')),
            conditionFace=cond_face,
            conditionName=cond_name,
            maps=maps,
            mapTables=map_tables,
            faces=used_faces,
            clips=used_clips,
            gameplayCategory=gameplay_cat,
        )
        performances.append(rec)
        perfs_by_id[pid] = rec
        if moment_id:
            perfs_by_moment[moment_id] = pid
        for cid in used_clips:
            if cid in clips_by_id and pid not in clips_by_id[cid]['performances']:
                clips_by_id[cid]['performances'].append(pid)
        for fid in used_faces:
            if pid not in face_to_perfs[fid]:
                face_to_perfs[fid].append(pid)
        for vid in variants:
            if vid in models_by_id and (is_featured or len(variants) <= 8):
                models_by_id[vid]['performances'].append(pid)

    # --- 6. Expressions / Faces (105 non-B faces) ---
    predator_map = moments_raw.get('predator_faces', {})
    predator_rev = defaultdict(list)
    for k, v in predator_map.items():
        predator_rev[v].append(k)
    face_to_clips = defaultdict(list)
    for cid, c in clips_by_id.items():
        for sp in c['faceSpans']:
            if cid not in face_to_clips[sp['face']]:
                face_to_clips[sp['face']].append(cid)
    data_refs = FD.data_refs(frozenset(reg_faces))
    dyn_uses = FD.dynamic_uses(frozenset(reg_faces))

    faces = []
    faces_by_id = {}
    for fid, row in reg_faces.items():
        if row.get('frame_of'):
            continue
        meta = face_meta.get(fid, {})
        fam = row.get('family') or 'neutral'
        b_id = f'{fid}_b' if row.get('frame_ticks') and f'{fid}_b' in reg_faces else None
        sup_models = [m['id'] for m in models if fid in m['faces']]
        pred_links = []
        if fid in predator_map:
            pred_links.append((fid, predator_map[fid], '捕食种替换为'))
        for orig in predator_rev.get(fid, []):
            pred_links.append((orig, fid, '捕食种替代自'))
        rec = dict(
            id=fid,
            label=meta.get('label') or fid,
            code=meta.get('code') or '',
            meaning=meta.get('meaning') or '',
            kind=row.get('kind', 'standard'),
            kindLabel=FD.KIND_LABEL.get(row.get('kind', 'standard'), row.get('kind', '')),
            family=fam,
            familyLabel=FACE_FAMILY_LABELS.get(fam, (fam, ''))[0],
            rung=row.get('rung', 0),
            situation=row.get('situation') or '',
            situationLabel=SITUATION_LABELS.get(row.get('situation') or '', row.get('situation') or ''),
            mood=mood_map.get(fid, 'NEUTRAL'),
            moodLabel=FD.MOOD_LABEL.get(mood_map.get(fid, 'NEUTRAL'), '平常'),
            valence=valence_map.get(fid),
            openMouth=bool(row.get('open_mouth')),
            frameTicks=row.get('frame_ticks'),
            bFrameId=b_id,
            bThumb=face_thumbs.get(b_id) if b_id else None,
            thumb=face_thumbs.get(fid),
            models=sup_models,
            performances=list(face_to_perfs.get(fid, [])),
            clips=list(face_to_clips.get(fid, [])),
            predatorLinks=pred_links,
            dataRefs=data_refs.get(fid, []),
            dynamicUse=fid in dyn_uses,
        )
        faces.append(rec)
        faces_by_id[fid] = rec

    # --- 7. Museum Scenarios & Demo Videos ---
    scn_lib_by_id = {e['sceneId']: e for e in lib_scenarios}
    model_names_map = {m['id']: m['name'] for m in models}
    topics, demos_by_scene, tools = scan_topics(
        out, wiki_cfg.get('topicRules', []), scn_lib_by_id, lib_cat_to_wiki,
        action_labels=action_labels, model_names=model_names_map,
    )
    event_labels = load_event_labels(config)

    for t in topics:
        for cid in t['clips']:
            if cid in clips_by_id:
                clips_by_id[cid]['topics'].append(t['id'])

    field_title_map = {f.id: f.title for f in museum_fields.FIELDS}
    field_order = [f.id for f in museum_fields.FIELDS]
    model_id_set = set(models_by_id)
    item_id_set = set(items_by_id)

    scenarios = []
    scenarios_by_id = {}
    for scn in museum_scenarios.S:
        lib_row = scn_lib_by_id.get(scn.id, {})
        lib_cat = lib_row.get('category', 'other')
        wiki_cat = lib_cat_to_wiki.get(lib_cat, 'life')
        demo = demos_by_scene.get(scn.id)
        scn_models, scn_items = extract_scenario_links(scn, model_id_set, item_id_set)
        scn_blob = '\n'.join(list(scn.lines) + list(scn.late_lines))
        rec = dict(
            id=scn.id,
            number=scn.number or '',
            label=scn.label,
            title=scn.title,
            field=scn.field,
            fieldTitle=field_title_map.get(scn.field, scn.field),
            asks=scn.asks,
            libCategory=lib_cat,
            wikiCategory=wiki_cat,
            watch=scn.watch or '',
            wait=scn.wait or '',
            note=scn.note or '',
            retry=scn.retry or '',
            models=scn_models,
            items=scn_items,
            isSettlement='yukkuri settlement spawn' in scn_blob,
            demo=demo,
        )
        scenarios.append(rec)
        scenarios_by_id[scn.id] = rec
        for mid in scn_models:
            models_by_id[mid]['scenes'].append(scn.id)
        for iid in scn_items:
            items_by_id[iid]['scenes'].append(scn.id)

    # --- 8. Sounds summary & partitioned species JSON data ---
    sounds_by_species = defaultdict(list)
    event_counts = Counter()
    age_counts = Counter()
    for a in catalog['audio']:
        sp = a['species']
        rel_ogg = '../../../../' + a['url'].lstrip('/')
        sounds_by_species[sp].append([
            a['zh'] or '',
            a['ja'] or '',
            a['age'],
            a['events'],
            rel_ogg,
            round(float(a.get('duration') or 0), 2),
        ])
        age_counts[a['age']] += 1
        for ev in a['events']:
            event_counts[ev] += 1

    return dict(
        wikiCats=wiki_cats,
        wikiCatById=wiki_cat_by_id,
        libCatToWiki=lib_cat_to_wiki,
        models=models,
        modelsById=models_by_id,
        items=items,
        itemsById=items_by_id,
        faces=faces,
        facesById=faces_by_id,
        emotes=emote_items,
        clips=clips,
        clipsById=clips_by_id,
        performances=performances,
        perfsById=perfs_by_id,
        scenarios=scenarios,
        scenariosById=scenarios_by_id,
        fieldOrder=field_order,
        fieldTitleMap=field_title_map,
        topics=topics,
        topicsById={t['id']: t for t in topics},
        demosByScene=demos_by_scene,
        tools=tools,
        capGroups=cap_groups,
        soundsBySpecies=sounds_by_species,
        soundTotal=len(catalog['audio']),
        soundEvents=event_counts,
        soundAges=age_counts,
        eventLabels=event_labels,
        generatedAt=datetime.now().astimezone().strftime('%Y-%m-%d %H:%M'),
    )


# ---------------------------------------------------------------------------
# HTML Chrome & Shared UI Helpers
# ---------------------------------------------------------------------------

def prefix_for(depth):
    """Return (to_out, to_wiki, home_href) for depth 0 (out/index.html), 1 (out/wiki/*.html), 2 (out/wiki/<dir>/*.html)."""
    if depth == 0:
        return './', './wiki/', './index.html'
    if depth == 1:
        return '../', './', './index.html'
    if depth == 2:
        return '../../', '../', '../index.html'
    raise ValueError(f'Unsupported depth: {depth}')


def media_href(rel_from_out, to_out):
    if not rel_from_out:
        return ''
    return to_out + rel_from_out


def cat_href(cat_id, to_wiki):
    if cat_id == 'sounds':
        return to_wiki + 'sounds/index.html'
    if cat_id == 'archive':
        return to_wiki + 'archive/index.html'
    return to_wiki + f'cat/{cat_id}.html'


def render_page(data, *, title, depth, active_cat, breadcrumbs, body, page_class='', extra_data_attrs='', back_link=None):
    to_out, to_wiki, home_href = prefix_for(depth)
    counts = dict(
        species=len(data['models']),
        expressions=len(data['faces']),
        motions=len(data['clips']),
        items=len(data['items']),
        sounds=data['soundTotal'],
        body=sum(1 for s in data['scenarios'] if s['wikiCategory'] == 'body'),
        life=sum(1 for s in data['scenarios'] if s['wikiCategory'] == 'life'),
        family=sum(1 for s in data['scenarios'] if s['wikiCategory'] == 'family'),
        ecology=sum(1 for s in data['scenarios'] if s['wikiCategory'] == 'ecology'),
        human=sum(1 for s in data['scenarios'] if s['wikiCategory'] == 'human'),
        demos=sum(1 for t in data['topics'] if t['isDemo']),
        archive=len(data['topics']),
    )

    def nav_link(href, label, cid, badge=None):
        cur = ' aria-current="page" class="nav-link active"' if active_cat == cid else ' class="nav-link"'
        b = f'<span class="nav-count">{E(str(badge))}</span>' if badge is not None else ''
        return f'<a href="{E(href, quote=True)}"{cur}><span>{E(label)}</span>{b}</a>'

    def group_links(grp):
        return ''.join(
            nav_link(cat_href(c['id'], to_wiki), c['label'], c['id'], counts.get(c['id']))
            for c in data['wikiCats'] if c['group'] == grp
        )

    sidebar = (
        '<aside id="wiki-sidebar" class="sidebar" aria-label="工作台导航">'
        '<div class="sidebar-drawer-head">'
        '<strong>导航目录</strong>'
        '<button type="button" id="sidebar-close" class="icon-btn drawer-close" aria-label="关闭目录">✕</button>'
        '</div>'
        '<div class="nav-group">'
        '<div class="nav-group-title">工作台入口</div>'
        + f'<a href="{E(to_out + "inbox/index.html", quote=True)}" class="nav-link nav-inbox">'
          '<span>待你查看</span><span class="nav-count pending-badge" data-pending-badge="">—</span></a>'
        + nav_link(home_href, '工作台首页', 'home')
        + nav_link(to_wiki + 'search.html', '全局检索', 'search')
        + '</div>'
        '<div class="nav-group"><div class="nav-group-title">核心图鉴与放映</div>' + group_links('catalog') + '</div>'
        '<div class="nav-group"><div class="nav-group-title">玩法专题</div>' + group_links('gameplay') + '</div>'
        '<div class="nav-group"><div class="nav-group-title">历史留档</div>' + group_links('media') + '</div>'
        '</aside>'
    )

    if not breadcrumbs:
        crumb_trail = '<span aria-current="page">工作台首页</span>'
        right_action = f'<a href="{E(cat_href("demos", to_wiki), quote=True)}" class="crumb-back">场景与录像 →</a>'
    else:
        crumbs = [f'<a href="{E(home_href, quote=True)}">首页</a>']
        last_idx = len(breadcrumbs) - 1
        for idx, (label, href) in enumerate(breadcrumbs):
            if href:
                crumbs.append(f'<a href="{E(href, quote=True)}">{E(label)}</a>')
            elif idx == last_idx:
                crumbs.append(f'<span aria-current="page">{E(label)}</span>')
            else:
                crumbs.append(f'<span class="crumb-mid">{E(label)}</span>')
        crumb_trail = '<span class="crumb-sep" aria-hidden="true">›</span>'.join(crumbs)
        if back_link is None:
            parent = next(((lbl, h) for lbl, h in breadcrumbs if h), None)
            if parent:
                back_link = (f'返回{parent[0]}', parent[1])
            else:
                back_link = ('返回首页', home_href)
        right_action = f'<a href="{E(back_link[1], quote=True)}" class="crumb-back">← {E(back_link[0])}</a>'

    crumb_bar = (
        '<nav class="breadcrumbs" aria-label="面包屑导航">'
        f'<div class="crumb-trail">{crumb_trail}</div>'
        f'<div class="crumb-actions">{right_action}</div>'
        '</nav>'
    )

    topbar = (
        '<header class="topbar">'
        '<div class="topbar-left">'
        '<button type="button" id="sidebar-toggle" class="icon-btn" aria-label="展开或收起目录" aria-controls="wiki-sidebar" aria-expanded="false">☰</button>'
        f'<a class="brand" href="{E(home_href, quote=True)}">油库里工作台</a>'
        '</div>'
        '<div class="search-wrap" role="search">'
        f'<form action="{E(to_wiki + "search.html", quote=True)}" method="get" class="search-form">'
        '<input type="search" id="wiki-search-input" name="q" placeholder="搜索种族、场景、录像、物品、表情、动作、语音…" autocomplete="off" aria-label="全站搜索">'
        '<button type="submit" class="search-btn">搜索</button>'
        '</form>'
        '<div id="wiki-search-results" class="search-dropdown" hidden=""></div>'
        '</div>'
        '<div class="topbar-actions">'
        f'<a href="{E(cat_href("demos", to_wiki), quote=True)}" class="top-chip top-secondary">场景与录像</a>'
        f'<a href="{E(to_out + "inbox/index.html", quote=True)}" class="top-chip top-inbox">待你查看 <b id="pending-total" data-pending-badge="">—</b></a>'
        '</div>'
        '</header>'
    )

    footer = (
        '<footer class="foot">'
        f'<span>油库里工作台 · 由运行资源与目录自动同步（{E(data["generatedAt"])}）</span>'
        '<nav class="foot-links" aria-label="页脚导航">'
        f'<a href="{E(home_href, quote=True)}">首页</a>'
        f'<a href="{E(to_out + "inbox/index.html", quote=True)}">待你查看</a>'
        f'<a href="{E(cat_href("demos", to_wiki), quote=True)}">场景与录像</a>'
        f'<a href="{E(cat_href("archive", to_wiki), quote=True)}">专项归档</a>'
        f'<a href="{E(to_wiki + "search.html", quote=True)}">全局检索</a>'
        '</nav>'
        '</footer>'
    )

    cls = f' class="wiki-body {page_class}"' if page_class else ' class="wiki-body"'
    return (
        '<!doctype html>\n'
        '<html lang="zh-CN">\n'
        '<head>\n'
        '  <meta charset="utf-8">\n'
        '  <meta name="viewport" content="width=device-width, initial-scale=1">\n'
        f'  <title>{E(title)} · 油库里工作台</title>\n'
        f'  <link rel="stylesheet" href="{E(to_wiki + "assets/wiki.css", quote=True)}">\n'
        f'  <script type="module" src="{E(to_wiki + "assets/wiki.js", quote=True)}"></script>\n'
        '</head>\n'
        f'<body{cls} data-to-out="{E(to_out, quote=True)}" data-to-wiki="{E(to_wiki, quote=True)}"{extra_data_attrs}>\n'
        f'{topbar}\n'
        '<div id="sidebar-backdrop" class="sidebar-backdrop" hidden=""></div>\n'
        '<div class="wiki-shell">\n'
        f'{sidebar}\n'
        '<main class="wiki-main" id="main-content">\n'
        f'{crumb_bar}\n'
        f'{body}\n'
        f'{footer}\n'
        '</main>\n'
        '</div>\n'
        '</body>\n'
        '</html>\n'
    )


def model_card(m, to_out, to_wiki, subtitle=None):
    img = (f'<img loading="lazy" decoding="async" src="{E(to_out + m["thumb"], quote=True)}" alt="{E(m["name"])}">'
           if m['thumb'] else '<div class="img-placeholder">无图</div>')
    sub = subtitle if subtitle is not None else f'{m["group"]} · {len(m["clips"])} 动作 · {len(m["faces"])} 表情'
    return (
        f'<a class="vcard vcard-model" href="{E(to_wiki + "species/" + m["id"] + ".html", quote=True)}" '
        f'data-filter-text="{E((m["name"] + " " + m["id"] + " " + m["group"]).lower(), quote=True)}" '
        f'data-group="{E(m["group"], quote=True)}">'
        f'<div class="vcard-media">{img}</div>'
        f'<div class="vcard-body"><strong>{E(m["name"])}</strong><small>{E(sub)}</small></div>'
        '</a>'
    )


def item_card(it, to_out, to_wiki):
    cls = ' pixel-art' if it['isPixelIcon'] else ''
    img = (f'<img loading="lazy" decoding="async" class="{cls.strip()}" src="{E(to_out + it["image"], quote=True)}" alt="{E(it["title"])}">'
           if it['image'] else '<div class="img-placeholder">暂缺离线图</div>')
    return (
        f'<a class="vcard vcard-item" href="{E(to_wiki + "item/" + it["id"] + ".html", quote=True)}" '
        f'data-filter-text="{E((it["title"] + " " + it["id"] + " " + it["libCategoryLabel"]).lower(), quote=True)}" '
        f'data-subcat="{E(it["libCategory"], quote=True)}">'
        f'<div class="vcard-media item-media">{img}</div>'
        f'<div class="vcard-body"><strong>{E(it["title"])}</strong>'
        f'<small>{E(it["libCategoryLabel"])} · {E(it["visual"])}</small></div>'
        '</a>'
    )


def face_card(f, to_out, to_wiki, compact=False):
    img = (f'<img loading="lazy" class="face-thumb" src="{E(to_out + f["thumb"], quote=True)}" alt="{E(f["label"])}">'
           if f['thumb'] else '<div class="img-placeholder">无图</div>')
    badges = []
    if f['bFrameId']:
        badges.append('<span class="tag tag-ab">双帧</span>')
    if f['situationLabel']:
        badges.append(f'<span class="tag tag-sit">{E(f["situationLabel"])}</span>')
    sub = f'{f["familyLabel"]} · 档{f["rung"]}' if compact else f'{f["id"]} · {len(f["performances"])} 演出 · {len(f["clips"])} 片段'
    cls = 'vcard vcard-face vcard-compact' if compact else 'vcard vcard-face'
    ftxt = f'{f["id"]} {f["label"]} {f["familyLabel"]} {f["situationLabel"]} {f["meaning"]} {f["code"]}'.lower()
    return (
        f'<a class="{cls}" href="{E(to_wiki + "expression/" + f["id"] + ".html", quote=True)}" '
        f'data-filter-text="{E(ftxt, quote=True)}" data-family="{E(f["family"], quote=True)}" '
        f'data-kind="{E(f["kind"], quote=True)}">'
        f'<div class="vcard-media face-media">{img}</div>'
        f'<div class="vcard-body"><strong>{E(f["label"])}</strong>'
        f'<small>{E(sub)}</small>'
        + (f'<div class="tag-row">{"".join(badges)}</div>' if badges else '')
        + '</div></a>'
    )


def perf_card(p, data, to_out, to_wiki):
    m = data['modelsById'].get(p['defaultModel'])
    thumb = m['thumb'] if m else None
    img = (f'<img loading="lazy" src="{E(to_out + thumb, quote=True)}" alt="{E(p["title"])}">'
           if thumb else '<div class="img-placeholder">3D</div>')
    tags = []
    if p['featured']:
        tags.append('<span class="tag tag-accent">精选</span>')
    if p['partner']:
        tags.append('<span class="tag tag-pair">双演员</span>')
    if p['loop']:
        tags.append('<span class="tag">循环</span>')
    tags.append(f'<span class="tag">{p["duration"]:g}s</span>')
    ftxt = f'{p["title"]} {p["id"]} {p["momentId"]} {" ".join(p["clips"])} {" ".join(p["faces"])}'.lower()
    m_types = ' '.join(p['mapTables']) if p['mapTables'] else ('featured' if p['featured'] else 'unmapped')
    return (
        f'<a class="vcard vcard-perf" href="{E(to_wiki + "performance/" + p["slug"] + ".html", quote=True)}" '
        f'data-filter-text="{E(ftxt, quote=True)}" data-map="{E(m_types, quote=True)}">'
        f'<div class="vcard-media perf-media">{img}<span class="play-pill">▶ 3D</span></div>'
        f'<div class="vcard-body"><strong>{E(p["title"])}</strong>'
        f'<small>{len(p["steps"])} 步 · {len(p["variants"])} 形态可播</small>'
        f'<div class="tag-row">{"".join(tags)}</div></div>'
        '</a>'
    )


def motion_card(c, to_wiki):
    ftxt = f'{c["title"]} {c["id"]} {c["familyLabel"]} {c["tierLabel"]}'.lower()
    return (
        f'<a class="chip-card" href="{E(to_wiki + "motion/" + c["slug"] + ".html", quote=True)}" '
        f'data-filter-text="{E(ftxt, quote=True)}" data-family="{E(c["family"], quote=True)}" '
        f'data-tier="{E(c["tier"] or "other", quote=True)}">'
        f'<strong>{E(c["title"])}</strong>'
        f'<small>{E(c["id"])} · {c["duration"]:g}s · {len(c["models"])} 形态</small>'
        f'<div class="tag-row"><span class="tag">{E(c["familyLabel"])}</span>'
        f'<span class="tag tag-soft">{E(c["tierLabel"])}</span>'
        + ('<span class="tag">循环</span>' if c['loop'] else '')
        + '</div></a>'
    )


def scene_card(s, to_out, to_wiki, show_field=True, compact=False):
    demo = s['demo']
    has_vid = bool(demo and demo.get('video'))
    media = ''
    if not compact:
        if demo and demo.get('thumb'):
            media = f'<div class="vcard-media video-media"><img loading="lazy" decoding="async" src="{E(to_out + demo["thumb"], quote=True)}" alt="{E(s["label"])}"><span class="play-pill">▶ 录像</span></div>'
        elif has_vid:
            media = '<div class="vcard-media video-media"><div class="img-placeholder">▶ 交互录像</div><span class="play-pill">▶ 录像</span></div>'
    watch_short = (s['watch'][:58] + '…') if len(s['watch']) > 60 else s['watch']
    sub_bits = [s['fieldTitle']] if show_field else []
    status_tag = '<span class="tag tag-video">▶ 含录像</span>' if has_vid else '<span class="tag tag-soft">游戏内试玩</span>'
    extra_tags = [status_tag]
    if s.get('models'):
        extra_tags.append(f'<span class="tag">{len(s["models"])} 形态</span>')
    if s.get('items'):
        extra_tags.append(f'<span class="tag">{len(s["items"])} 物品</span>')
    ftxt = f'{s["label"]} {s["number"]} {s["id"]} {s["fieldTitle"]} {s["watch"]}'.lower()
    cls = 'vcard vcard-scene'
    if has_vid:
        cls += ' has-video'
    if compact:
        cls += ' vcard-scene-compact'
    return (
        f'<a class="{cls}" href="{E(to_wiki + "scene/" + s["id"] + ".html", quote=True)}" '
        f'data-filter-text="{E(ftxt, quote=True)}" data-has-video="{"yes" if has_vid else "no"}" '
        f'data-field="{E(s["field"], quote=True)}">'
        + media
        + f'<div class="vcard-body"><strong>{E(s["label"])}</strong>'
        + (f'<small>{E(" · ".join(sub_bits))}</small>' if sub_bits else '')
        + f'<div class="tag-row">{"".join(extra_tags)}</div>'
        + (f'<p class="card-snippet">{E(watch_short)}</p>' if watch_short else '')
        + '</div></a>'
    )


def topic_card(t, data, to_out, to_wiki):
    cat_label = data['wikiCatById'].get(t['category'], {}).get('short', '专项归档')
    if t['thumb']:
        media = f'<div class="vcard-media topic-media"><img loading="lazy" decoding="async" src="{E(to_out + t["thumb"], quote=True)}" alt="{E(t["title"])}">'
        if t['videoCount']:
            media += f'<span class="play-pill">▶ {t["videoCount"]} 视频</span>'
        media += '</div>'
    elif t['videoCount']:
        media = f'<div class="vcard-media topic-media"><div class="img-placeholder">▶ {t["videoCount"]} 视频</div></div>'
    else:
        media = ''
    badges = [f'<span class="tag">{E(t["date"])}</span>', f'<span class="tag tag-soft">{E(t["commandLabel"])}</span>',
              f'<span class="tag tag-cat">{E(cat_label)}</span>']
    if t['imageCount']:
        badges.append(f'<span class="tag">{t["imageCount"]} 图</span>')
    ftxt = f'{t["id"]} {t["title"]} {t["date"]} {t["commandLabel"]} {cat_label}'.lower()
    return (
        f'<a class="vcard vcard-topic" href="{E(to_out + t["url"], quote=True)}" '
        f'data-filter-text="{E(ftxt, quote=True)}" data-cat="{E(t["category"], quote=True)}" '
        f'data-cmd="{E(t["command"], quote=True)}" data-has-video="{"yes" if t["videoCount"] else "no"}">'
        + media
        + f'<div class="vcard-body"><strong>{E(t["title"])}</strong>'
        + f'<small class="id-sub">{E(t["id"])}</small>'
        + f'<div class="tag-row">{"".join(badges)}</div></div></a>'
    )


def perf_summary_card(p, data, to_out, to_wiki):
    """Distinctive performance summary card for Home/Gameplay/Species pages (avoids repeating idle model thumbs)."""
    face_imgs = []
    seen_faces = set()
    for fid in p.get('faces', ()):
        if fid in seen_faces:
            continue
        f = data['facesById'].get(fid)
        if f and f.get('thumb'):
            seen_faces.add(fid)
            face_imgs.append(f'<img loading="lazy" decoding="async" class="face-thumb" src="{E(to_out + f["thumb"], quote=True)}" alt="{E(f["label"])}">')
            if len(face_imgs) >= 3:
                break
    emotes_by_id = {em['id']: em for em in data['emotes']}
    if not face_imgs:
        for st in p.get('steps', ()):
            em = emotes_by_id.get(st.get('emote', ''))
            if em and em.get('image'):
                face_imgs.append(f'<img loading="lazy" decoding="async" class="pixel-art emote-mini" src="{E(to_out + em["image"], quote=True)}" alt="{E(em["meaning"])}">')
                break
    step_clips = []
    for st in p.get('steps', ()):
        ct = st.get('clipTitle') or st.get('clip') or ''
        if ct and ct not in step_clips:
            step_clips.append(ct)
            if len(step_clips) >= 3:
                break
    if face_imgs:
        media = f'<div class="vcard-media perf-face-strip">{"".join(face_imgs)}<span class="play-pill">▶ 三维</span></div>'
    else:
        badge_txt = ' → '.join(step_clips[:2]) or '动作序列'
        media = f'<div class="vcard-media perf-step-banner"><span>{E(badge_txt)}</span><span class="play-pill">▶ 三维</span></div>'
    tags = []
    if p.get('featured'):
        tags.append('<span class="tag tag-accent">精选</span>')
    if p.get('partner'):
        tags.append('<span class="tag tag-pair">双演员</span>')
    if p.get('loop'):
        tags.append('<span class="tag">循环</span>')
    tags.append(f'<span class="tag">{p["duration"]:g}秒</span>')
    clip_hint = ' → '.join(step_clips) if step_clips else f'{len(p["steps"])} 步'
    ftxt = f'{p["title"]} {p["id"]} {p.get("momentId", "")} {" ".join(p.get("clips", ()))} {" ".join(p.get("faces", ()))}'.lower()
    return (
        f'<a class="vcard vcard-perf vcard-perf-summary" href="{E(to_wiki + "performance/" + p["slug"] + ".html", quote=True)}" '
        f'data-filter-text="{E(ftxt, quote=True)}">'
        f'{media}'
        f'<div class="vcard-body"><strong>{E(p["title"])}</strong>'
        f'<small>{E(clip_hint)} · {len(p["variants"])} 形态</small>'
        f'<div class="tag-row">{"".join(tags)}</div></div>'
        '</a>'
    )


# ---------------------------------------------------------------------------
# Home Page (depth 0 & depth 1)
# ---------------------------------------------------------------------------

def category_preview_thumbs(cid, data, to_out):
    thumbs = []
    seen = set()

    def push(rel):
        if rel and rel not in seen:
            seen.add(rel)
            thumbs.append(to_out + rel)

    if cid == 'species':
        for mid in ('reimu', 'marisa', 'remilia', 'reimu_deibu'):
            m = data['modelsById'].get(mid)
            if m and m['thumb']:
                push(m['thumb'])
    elif cid == 'expressions':
        for fid in ('happy', 'cry', 'cheek_puff', 'surprise'):
            f = data['facesById'].get(fid)
            if f and f['thumb']:
                push(f['thumb'])
    elif cid == 'motions':
        # Prefer 4 distinct real motion strip thumbnails from different clips rather than repeating idle model thumbs.
        used_prefixes = set()
        for t in data['topics']:
            if t['id'].startswith('motion-') and t['thumb']:
                prefix = '-'.join(t['id'].split('-')[:3])
                if prefix not in used_prefixes:
                    used_prefixes.add(prefix)
                    push(t['thumb'])
                    if len(thumbs) >= 4:
                        break
        if len(thumbs) < 4:
            for fid in ('open_smile', 'leak_startle', 'sparkle', 'teary'):
                f = data['facesById'].get(fid)
                if f and f['thumb']:
                    push(f['thumb'])
                    if len(thumbs) >= 4:
                        break
    elif cid == 'items':
        for iid in ('food_bowl', 'orange_juice', 'reimu_ribbon', 'gold_yukkuri_badge'):
            it = data['itemsById'].get(iid)
            if it and it['image']:
                push(it['image'])
    elif cid == 'sounds':
        # Sounds portal renders a dedicated audio-species header instead of repeating static model portraits.
        return []
    elif cid == 'demos':
        for t in data['topics']:
            if t['isDemo'] and t['thumb']:
                push(t['thumb'])
                if len(thumbs) >= 4:
                    break
    elif cid == 'archive':
        for t in data['topics']:
            if not t['isDemo'] and t['thumb']:
                push(t['thumb'])
                if len(thumbs) >= 4:
                    break
    else:
        for s in data['scenarios']:
            if s['wikiCategory'] == cid and s['demo'] and s['demo'].get('thumb'):
                push(s['demo']['thumb'])
                if len(thumbs) >= 4:
                    break
        if len(thumbs) < 4:
            for it in data['items']:
                if it['wikiCategory'] == cid and it['image']:
                    push(it['image'])
                    if len(thumbs) >= 4:
                        break
    return thumbs[:4]


def build_home_html(data, depth):
    to_out, to_wiki, _ = prefix_for(depth)
    demo_scenes = [s for s in data['scenarios'] if s['demo'] and s['demo'].get('video')]
    demo_scenes.sort(key=lambda s: -s['demo']['mtime'])
    featured_perfs = [p for p in data['performances'] if p['featured']]
    recent_topics = [t for t in data['topics'] if not t['isDemo']][:8]

    counts = dict(
        species=f'{len(data["models"])} 形态',
        demos=f'{len(demo_scenes)} 录像 · {len(data["scenarios"])} 场景',
        motions=f'{len(data["clips"])} 动作 · {len(data["performances"])} 演出',
        expressions=f'{len(data["faces"])} 表情 · {len(data["emotes"])} 符号',
        items=f'{len(data["items"])} 物品与方块',
        sounds=f'{data["soundTotal"]} 语音 · {len(data["soundEvents"])} 情境',
        body=f'{sum(1 for s in data["scenarios"] if s["wikiCategory"]=="body")} 场景',
        life=f'{sum(1 for s in data["scenarios"] if s["wikiCategory"]=="life")} 场景',
        family=f'{sum(1 for s in data["scenarios"] if s["wikiCategory"]=="family")} 场景',
        ecology=f'{sum(1 for s in data["scenarios"] if s["wikiCategory"]=="ecology")} 场景',
        human=f'{sum(1 for s in data["scenarios"] if s["wikiCategory"]=="human")} 场景',
        archive=f'{len(data["topics"])} 个专题页',
    )

    portal_cards = []
    for c in data['wikiCats']:
        if c['id'] == 'sounds':
            sp_tags = ''.join(f'<span>{E(BASE_SPECIES_NAMES.get(sp, sp))}</span>' for sp in sorted(data['soundsBySpecies'])[:6])
            strip = f'<div class="portal-thumbs portal-audio"><div class="audio-wave-label">♫ {len(data["soundsBySpecies"])} 物种声线</div><div class="audio-sp-chips">{sp_tags}</div></div>'
        else:
            thumbs = category_preview_thumbs(c['id'], data, to_out)
            strip = (
                '<div class="portal-thumbs">'
                + ''.join(f'<img loading="lazy" decoding="async" src="{E(src, quote=True)}" alt="">' for src in thumbs)
                + '</div>'
            ) if thumbs else '<div class="portal-thumbs empty"><span>图鉴入口</span></div>'
        portal_cards.append(
            f'<a class="portal-card" href="{E(cat_href(c["id"], to_wiki), quote=True)}" data-portal-group="{E(c["group"], quote=True)}">'
            f'{strip}'
            f'<div class="portal-body">'
            f'<div class="portal-head"><strong>{E(c["label"])}</strong><span class="pill">{E(counts[c["id"]])}</span></div>'
            f'<p>{E(c["description"])}</p></div></a>'
        )

    hero = (
        '<section class="home-hero">'
        '<div class="hero-main">'
        '<h1>油库里工作台</h1>'
        f'<p id="status" class="hero-status">已同步：{len(data["models"])} 形态 · {len(demo_scenes)} 交互录像 · '
        f'{len(data["scenarios"])} 试玩场景 · {len(data["clips"])} 动作 · {len(data["faces"])} 表情 · '
        f'{len(data["items"])} 物品 · {data["soundTotal"]} 语音</p>'
        '<div id="filters" class="filter-bar" data-portal-filter="">'
        '<button type="button" class="filter-btn on" data-pg="all">全部板块</button>'
        '<button type="button" class="filter-btn" data-pg="catalog">图鉴与放映</button>'
        '<button type="button" class="filter-btn" data-pg="gameplay">玩法专题</button>'
        '<button type="button" class="filter-btn" data-pg="media">专项归档</button>'
        '</div>'
        '</div>'
        f'<a class="inbox-callout" href="{E(to_out + "inbox/index.html", quote=True)}">'
        '<div class="inbox-callout-title">待你查看</div>'
        '<div class="inbox-callout-num"><span data-pending-badge="">—</span> 项待审</div>'
        '<div class="inbox-callout-sub">试玩清单、决策问题与外观审阅 →</div>'
        '</a>'
        '</section>'
    )

    portal_sec = (
        '<section class="wiki-section">'
        '<div class="sec-head"><h2>分类总览</h2><span class="sec-sub">按常用查阅顺序组织，点击进入各图鉴与玩法专题</span></div>'
        '<div id="catalog" class="portal-grid">' + ''.join(portal_cards) + '</div>'
        '</section>'
    )

    species_strip = (
        '<section class="wiki-section">'
        f'<div class="sec-head"><h2>种族与形态速览</h2><a href="{E(cat_href("species", to_wiki), quote=True)}" class="more-link">全部 {len(data["models"])} 种形态 →</a></div>'
        '<div class="avatar-strip">'
        + ''.join(
            f'<a class="avatar-pill" href="{E(to_wiki + "species/" + m["id"] + ".html", quote=True)}">'
            + (f'<img loading="lazy" decoding="async" src="{E(to_out + m["thumb"], quote=True)}" alt="{E(m["name"])}">' if m['thumb'] else '')
            + f'<span>{E(m["name"])}</span></a>'
            for m in data['models']
        )
        + '</div></section>'
    )

    demos_sec = ''
    if demo_scenes:
        demos_sec = (
            '<section class="wiki-section">'
            f'<div class="sec-head"><h2>最新交互录像</h2><a href="{E(cat_href("demos", to_wiki), quote=True)}" class="more-link">查看全部 {len(demo_scenes)} 条录像与场景 →</a></div>'
            '<div class="card-grid card-grid-video">'
            + ''.join(scene_card(s, to_out, to_wiki) for s in demo_scenes[:8])
            + '</div></section>'
        )

    perfs_sec = (
        '<section class="wiki-section">'
        f'<div class="sec-head"><h2>精选三维演出</h2><a href="{E(cat_href("motions", to_wiki), quote=True)}" class="more-link">全部 {len(data["performances"])} 条演出 →</a></div>'
        '<div class="card-grid">'
        + ''.join(perf_summary_card(p, data, to_out, to_wiki) for p in featured_perfs[:12])
        + '</div></section>'
    )

    recent_sec = ''
    if recent_topics:
        topic_cards = ''.join(topic_card(t, data, to_out, to_wiki) for t in recent_topics)
        recent_sec = (
            '<section class="wiki-section">'
            f'<div class="sec-head"><h2>近期专项归档</h2><a href="{E(cat_href("archive", to_wiki), quote=True)}" class="more-link">全部 {len(data["topics"])} 个专项归档 →</a></div>'
            f'<div class="card-grid">{topic_cards}</div>'
            '</section>'
        )

    return render_page(
        data,
        title='首页',
        depth=depth,
        active_cat='home',
        breadcrumbs=[],
        body=hero + portal_sec + species_strip + demos_sec + perfs_sec + recent_sec,
        page_class='page-home',
    )


# ---------------------------------------------------------------------------
# Category Index Pages (depth 2)
# ---------------------------------------------------------------------------

def build_species_category(data):
    to_out, to_wiki, _ = prefix_for(2)
    jump_bits = []
    groups_html = []
    for grp in SPECIES_GROUP_ORDER:
        rows = [m for m in data['models'] if m['group'] == grp]
        if not rows:
            continue
        gslug = SPECIES_GROUP_SLUGS.get(grp, slugify(grp))
        jump_bits.append(f'<a href="#grp-{E(gslug)}">{E(grp)}（{len(rows)}）</a>')
        groups_html.append(
            f'<section class="wiki-section" id="grp-{E(gslug)}"><h2>{E(grp)} <span class="sec-count">{len(rows)}</span></h2>'
            '<div class="card-grid">' + ''.join(model_card(m, to_out, to_wiki) for m in rows) + '</div></section>'
        )
    # Compact capability matrix
    cap_keys = [g for g in data['capGroups'] if g != 'all']
    th = ''.join(f'<th>{E(PA.GROUP_LABEL.get(g, g))}</th>' for g in cap_keys)
    trs = []
    for m in data['models']:
        tds = ''.join(f'<td class="{"ok" if g in m["capabilities"] else "no"}">{"●" if g in m["capabilities"] else ""}</td>' for g in cap_keys)
        trs.append(
            f'<tr><td><a href="{E(to_wiki + "species/" + m["id"] + ".html", quote=True)}">{E(m["name"])}</a></td>'
            f'<td>{E(m["group"])}</td><td>{len(m["clips"])}</td><td>{len(m["faces"])}</td>{tds}</tr>'
        )
    matrix = (
        '<section class="wiki-section" id="sec-matrix"><details class="wiki-drawer"><summary>展开：24 形态能力矩阵（来自设定配方与运行片段）</summary>'
        f'<div class="table-wrap"><table class="wiki-table matrix-table"><thead><tr><th>形态</th><th>分类</th><th>动作</th><th>表情</th>{th}</tr></thead>'
        f'<tbody>{"".join(trs)}</tbody></table></div></details></section>'
    )
    rel_items = [it for it in data['items'] if it['wikiCategory'] == 'species']
    rel_scns = [s for s in data['scenarios'] if s['wikiCategory'] == 'species']
    demo_scns = sorted([s for s in rel_scns if s['demo'] and s['demo'].get('video')], key=lambda s: -s['demo']['mtime'])
    non_demo_scns = [s for s in rel_scns if not (s['demo'] and s['demo'].get('video'))]
    rel_topics = [t for t in data['topics'] if t['category'] == 'species' and not t['isDemo']]
    demos_html = (
        f'<section class="wiki-section" id="sec-demos"><h2>种族特色交互录像 <span class="sec-count">{len(demo_scns)}</span></h2>'
        '<div class="card-grid card-grid-video">' + ''.join(scene_card(s, to_out, to_wiki) for s in demo_scns) + '</div></section>'
    ) if demo_scns else ''
    body = (
        '<div class="cat-header"><h1>种族与形态</h1><p>24 个实装模型：点击任意形态查看三维模型、可执行动作、表情、相关物品与出场场景。</p>'
        f'<div class="jump-pills">{"".join(jump_bits)}<a href="#sec-matrix">形态能力矩阵</a></div></div>'
        + ''.join(groups_html)
        + demos_html
        + matrix
        + render_related_blocks(data, items=rel_items, scenarios=non_demo_scns, topics=rel_topics,
                                to_out=to_out, to_wiki=to_wiki, archive_cat='species', compact_scenes=True)
    )
    return render_page(data, title='种族与形态', depth=2, active_cat='species', breadcrumbs=[('种族与形态', None)], body=body)


def build_expressions_category(data):
    to_out, to_wiki, _ = prefix_for(2)
    fam_buttons = ''.join(
        f'<button type="button" class="filter-btn" data-fk="family" data-fv="{E(fid)}">{E(FACE_FAMILY_LABELS[fid][0])}</button>'
        for fid in FACE_FAMILY_ORDER if any(f['family'] == fid for f in data['faces'])
    )
    filter_bar = (
        '<div class="filter-bar" data-filter-target=".vcard-face">'
        '<input type="search" class="local-search" placeholder="筛选表情名 / ID / 情境…">'
        '<button type="button" class="filter-btn on" data-fk="family" data-fv="">全部情绪族</button>'
        + fam_buttons
        + '<span class="filter-count"></span></div>'
    )
    sections = []
    for fid in FACE_FAMILY_ORDER:
        rows = sorted([f for f in data['faces'] if f['family'] == fid], key=lambda x: (x['rung'], x['id']))
        if not rows:
            continue
        label, desc = FACE_FAMILY_LABELS[fid]
        sections.append(
            f'<section class="wiki-section" id="fam-{E(fid)}">'
            f'<div class="sec-head"><h2>{E(label)} <span class="sec-count">{len(rows)}</span></h2><span class="sec-sub">{E(desc)}</span></div>'
            '<div class="card-grid card-grid-faces">' + ''.join(face_card(f, to_out, to_wiki) for f in rows) + '</div></section>'
        )

    emotes_sec = ''
    if data['emotes']:
        ecards = ''.join(
            f'<div class="emote-card"><img loading="lazy" class="pixel-art" src="{E(to_out + em["image"], quote=True)}" alt="{E(em["id"])}">'
            f'<div><strong>{E(em["meaning"])}</strong><small>{E(em["id"])} · {E(em["use"])}</small></div></div>'
            for em in data['emotes']
        )
        emotes_sec = f'<section class="wiki-section" id="emotes"><h2>头顶情绪符号 <span class="sec-count">{len(data["emotes"])}</span></h2><div class="emote-grid">{ecards}</div></section>'

    tool_strip = ''.join(
        f'<a class="tool-card" href="{E(to_out + t["url"], quote=True)}"><strong>{E(t["title"])}</strong><small>{E(t["description"])}</small></a>'
        for tid in ('face-catalog', 'presentation-atoms', 'kit', 'emotes')
        if (t := data['tools'].get(tid))
    )
    rel_topics = [t for t in data['topics'] if t['category'] == 'expressions' and t['id'] not in ('face-catalog', 'presentation-atoms', 'kit', 'emotes')]
    body = (
        '<div class="cat-header"><h1>情绪与表情</h1><p>按表情注册表 <code>family</code> 与 <code>rung</code> 归类；点击任意表情查看 A/B 双帧、可用形态与所有使用该表情的演出。</p></div>'
        + (f'<div class="tool-grid">{tool_strip}</div>' if tool_strip else '')
        + filter_bar
        + ''.join(sections)
        + emotes_sec
        + render_related_blocks(data, topics=rel_topics, to_out=to_out, to_wiki=to_wiki)
    )
    return render_page(data, title='情绪与表情', depth=2, active_cat='expressions', breadcrumbs=[('情绪与表情', None)], body=body)


def build_motions_category(data):
    to_out, to_wiki, _ = prefix_for(2)
    featured = [p for p in data['performances'] if p['featured']]
    moments = sorted([p for p in data['performances'] if not p['featured']], key=lambda p: p['title'])

    feat_sec = (
        f'<section class="wiki-section" id="sec-featured"><h2>精选完整演出 <span class="sec-count">{len(featured)}</span></h2>'
        '<div class="card-grid">' + ''.join(perf_card(p, data, to_out, to_wiki) for p in featured) + '</div></section>'
    )

    mom_filter = (
        '<div class="filter-bar" data-filter-target="#sec-moments .vcard-perf">'
        '<input type="search" class="local-search" placeholder="筛选演出名称 / ID / 动作 / 表情…">'
        '<button type="button" class="filter-btn on" data-fk="map" data-fv="">全部</button>'
        '<button type="button" class="filter-btn" data-fk="map" data-fv="behaviors">行为</button>'
        '<button type="button" class="filter-btn" data-fk="map" data-fv="reactions">反应</button>'
        '<button type="button" class="filter-btn" data-fk="map" data-fv="groups">群体</button>'
        '<button type="button" class="filter-btn" data-fk="map" data-fv="conditions">身体状态</button>'
        '<span class="filter-count"></span></div>'
    )
    mom_sec = (
        f'<section class="wiki-section" id="sec-moments"><h2>演出数据行 <span class="sec-count">{len(moments)}</span></h2>'
        + mom_filter
        + '<div class="card-grid">' + ''.join(perf_card(p, data, to_out, to_wiki) for p in moments) + '</div></section>'
    )

    fam_btns = ''.join(
        f'<button type="button" class="filter-btn" data-fk="family" data-fv="{E(fid)}">{E(flabel)}</button>'
        for fid, flabel in MOTION_FAMILY_LABELS.items() if any(c['family'] == fid for c in data['clips'])
    )
    clip_filter = (
        '<div class="filter-bar" data-filter-target="#sec-clips .chip-card">'
        '<input type="search" class="local-search" placeholder="筛选动作片段名 / ID…">'
        '<button type="button" class="filter-btn on" data-fk="family" data-fv="">全部动作族</button>'
        + fam_btns
        + '<span class="filter-count"></span></div>'
    )
    clips_sec = (
        f'<section class="wiki-section" id="sec-clips"><h2>动作片段库 <span class="sec-count">{len(data["clips"])}</span></h2>'
        + clip_filter
        + '<div class="chip-grid">' + ''.join(motion_card(c, to_wiki) for c in data['clips']) + '</div></section>'
    )

    rel_topics = [t for t in data['topics'] if t['category'] == 'motions' and not t['id'].startswith('motion-')]
    motion_strips = [t for t in data['topics'] if t['id'].startswith('motion-')]
    strips_drawer = ''
    if motion_strips:
        strips_drawer = (
            f'<section class="wiki-section"><details class="wiki-drawer"><summary>展开：单动作渲染条专题（{len(motion_strips)} 项，完整列表见专项归档）</summary>'
            '<div class="card-grid">' + ''.join(topic_card(t, data, to_out, to_wiki) for t in motion_strips[:48]) + '</div>'
            + (f'<p class="muted-note"><a href="{E(cat_href("archive", to_wiki), quote=True)}">在专项归档中查看全部 {len(motion_strips)} 项 →</a></p>' if len(motion_strips) > 48 else '')
            + '</details></section>'
        )

    jump = (
        '<div class="jump-pills">'
        f'<a href="#sec-featured">精选演出（{len(featured)}）</a>'
        f'<a href="#sec-moments">演出数据行（{len(moments)}）</a>'
        f'<a href="#sec-clips">动作片段库（{len(data["clips"])}）</a>'
        '</div>'
    )
    body = (
        '<div class="cat-header"><h1>动作与演出</h1><p>全部 3D 实时演出与独立动作片段：点进任意条目即可在页内播放并切换形态。</p>' + jump + '</div>'
        + feat_sec + mom_sec + clips_sec
        + render_related_blocks(data, topics=rel_topics, to_out=to_out, to_wiki=to_wiki)
        + strips_drawer
    )
    return render_page(data, title='动作与演出', depth=2, active_cat='motions', breadcrumbs=[('动作与演出', None)], body=body)


def build_items_category(data):
    to_out, to_wiki, _ = prefix_for(2)
    btns = ''.join(
        f'<button type="button" class="filter-btn" data-fk="subcat" data-fv="{E(k)}">{E(label)}</button>'
        for k, label in ITEM_SUBGROUP_ORDER if any(it['libCategory'] == k for it in data['items'])
    )
    filter_bar = (
        '<div class="filter-bar" data-filter-target=".vcard-item">'
        '<input type="search" class="local-search" placeholder="筛选物品名称或编号…">'
        '<div class="filter-pills">'
        '<button type="button" class="filter-btn on" data-fk="subcat" data-fv="">全部用途</button>'
        + btns
        + '</div><span class="filter-count"></span></div>'
    )
    sections = []
    for k, label in ITEM_SUBGROUP_ORDER:
        rows = [it for it in data['items'] if it['libCategory'] == k]
        if not rows:
            continue
        sections.append(
            f'<section class="wiki-section" id="sub-{E(k)}"><h2>{E(label)} <span class="sec-count">{len(rows)}</span></h2>'
            '<div class="card-grid card-grid-items">' + ''.join(item_card(it, to_out, to_wiki) for it in rows) + '</div></section>'
        )
    rel_topics = [t for t in data['topics'] if t['category'] == 'items']
    body = (
        f'<div class="cat-header"><h1>物品与方块</h1><p>共 {len(data["items"])} 件当前注册物品与方块，按用途分区展示，点击查看关联场景与种族。</p></div>'
        + filter_bar
        + ''.join(sections)
        + render_related_blocks(data, topics=rel_topics, to_out=to_out, to_wiki=to_wiki, archive_cat='items')
    )
    return render_page(data, title='物品与方块', depth=2, active_cat='items', breadcrumbs=[('物品与方块', None)], body=body)


def build_gameplay_category(data, cat):
    to_out, to_wiki, _ = prefix_for(2)
    cid = cat['id']
    scns = [s for s in data['scenarios'] if s['wikiCategory'] == cid]
    demo_scns = sorted([s for s in scns if s['demo'] and s['demo'].get('video')], key=lambda s: -s['demo']['mtime'])
    rel_items = [it for it in data['items'] if it['wikiCategory'] == cid]
    rel_perfs = [p for p in data['performances'] if p['gameplayCategory'] == cid]
    rel_topics = [t for t in data['topics'] if t['category'] == cid and not t['isDemo']]

    jump = []
    if demo_scns:
        jump.append(f'<a href="#sec-demos">交互录像（{len(demo_scns)}）</a>')
    if rel_items:
        jump.append(f'<a href="#sec-items">相关物品（{len(rel_items)}）</a>')
    if rel_perfs:
        jump.append(f'<a href="#sec-perfs">相关演出（{min(len(rel_perfs), 12)}）</a>')
    if scns:
        jump.append(f'<a href="#sec-scenarios">试玩场景目录（{len(scns)}）</a>')
    if rel_topics:
        jump.append(f'<a href="#sec-topics">专项页（{len(rel_topics)}）</a>')

    demos_html = ''
    if demo_scns:
        more_demo = (
            f'<p class="muted-note">本专题共有 {len(demo_scns)} 条录像，此处精选最新 8 条；<a href="#sec-scenarios" data-jump-video-only="">在下方目录筛选全部有录像场景 ↓</a> 或 <a href="{E(cat_href("demos", to_wiki), quote=True)}">进入场景与录像库 →</a></p>'
            if len(demo_scns) > 8 else ''
        )
        demos_html = (
            f'<section class="wiki-section" id="sec-demos"><div class="sec-head"><h2>交互演示录像 <span class="sec-count">{len(demo_scns)}</span></h2>'
            f'<a href="{E(cat_href("demos", to_wiki), quote=True)}" class="more-link">全部交互录像 →</a></div>'
            '<div class="card-grid card-grid-video">' + ''.join(scene_card(s, to_out, to_wiki) for s in demo_scns[:8]) + '</div>'
            + more_demo + '</section>'
        )

    # Group scenarios by Museum Field in official field order (compact cards, collapsible per field to cut DOM bloat)
    by_field = defaultdict(list)
    for s in scns:
        by_field[s['field']].append(s)
    ordered_fields = [f for f in data['fieldOrder'] if f in by_field] + [f for f in by_field if f not in data['fieldOrder']]
    field_btns = ''.join(
        f'<button type="button" class="filter-btn" data-fk="field" data-fv="{E(fid)}">{E(data["fieldTitleMap"].get(fid, fid))}</button>'
        for fid in ordered_fields
    ) if len(ordered_fields) > 1 else ''
    scn_filter = (
        '<div class="filter-bar" data-filter-target="#sec-scenarios .vcard-scene">'
        '<input type="search" class="local-search" placeholder="筛选场景编号、标题或看点…">'
        '<div class="filter-pills">'
        '<button type="button" class="filter-btn on" data-fk="field" data-fv="">全部场地</button>'
        + field_btns
        + '<button type="button" class="filter-btn" data-fk="hasVideo" data-fv="yes">只看有录像</button>'
        + '<button type="button" class="filter-btn" data-fk="hasVideo" data-fv="no">只看暂无录像</button>'
        + '</div><span class="filter-count"></span></div>'
    )
    field_blocks = []
    open_all = len(scns) <= 24
    for idx, fid in enumerate(ordered_fields):
        rows = sorted(by_field[fid], key=lambda s: (0 if (s['demo'] and s['demo'].get('video')) else 1, s['label']))
        ftitle = data['fieldTitleMap'].get(fid, fid)
        vid_cnt = sum(1 for s in rows if s['demo'] and s['demo'].get('video'))
        vid_hint = f' · {vid_cnt} 条录像' if vid_cnt else ' · 暂无录像'
        open_attr = ' open=""' if (open_all or idx < 2) else ''
        field_blocks.append(
            f'<details class="wiki-drawer field-drawer" id="field-{E(fid)}"{open_attr}>'
            f'<summary>{E(ftitle)} <span class="sec-count">{len(rows)} 场景{E(vid_hint)}</span></summary>'
            '<div class="card-grid card-grid-scenes">' + ''.join(scene_card(s, to_out, to_wiki, show_field=False, compact=True) for s in rows) + '</div>'
            '</details>'
        )
    scn_sec = (
        f'<section class="wiki-section" id="sec-scenarios"><h2>试玩场景目录 <span class="sec-count">{len(scns)}</span></h2>'
        + scn_filter + ''.join(field_blocks) + '</section>'
    ) if scns else ''

    body = (
        f'<div class="cat-header"><h1>{E(cat["label"])}</h1><p>{E(cat["description"])}</p>'
        + (f'<div class="jump-pills">{"".join(jump)}</div>' if jump else '')
        + '</div>'
        + demos_html
        + render_related_blocks(data, items=rel_items, perfs=rel_perfs[:12], topics=rel_topics,
                                to_out=to_out, to_wiki=to_wiki, archive_cat=cid)
        + scn_sec
    )
    return render_page(data, title=cat['label'], depth=2, active_cat=cid, breadcrumbs=[(cat['label'], None)], body=body)


def build_demos_category(data):
    to_out, to_wiki, _ = prefix_for(2)
    demo_scenes = sorted([s for s in data['scenarios'] if s['demo'] and s['demo'].get('video')], key=lambda s: -s['demo']['mtime'])
    standalone_demos = [t for t in data['topics'] if t['isDemo'] and not t['sceneId']]

    cat_order = ['body', 'life', 'family', 'ecology', 'human', 'species']
    by_cat = defaultdict(list)
    for s in demo_scenes:
        by_cat[s['wikiCategory']].append(s)

    cat_btns = ''.join(
        f'<button type="button" class="filter-btn" data-fk="cat" data-fv="{E(cid)}">{E(data["wikiCatById"].get(cid, {}).get("short", cid))}</button>'
        for cid in cat_order if by_cat.get(cid)
    )
    filter_bar = (
        '<div class="filter-bar" data-filter-target="#sec-recorded .vcard-scene, #sec-recorded .vcard-topic">'
        '<input type="search" class="local-search" placeholder="筛选录像标题、编号或场地…">'
        '<div class="filter-pills">'
        '<button type="button" class="filter-btn on" data-fk="cat" data-fv="">全部专题</button>'
        + cat_btns
        + '</div><span class="filter-count"></span></div>'
    )
    sections = []
    for cid in cat_order + [c for c in by_cat if c not in cat_order]:
        rows = by_cat.get(cid)
        if not rows:
            continue
        label = data['wikiCatById'].get(cid, {}).get('label', cid)
        cards = ''.join(
            scene_card(s, to_out, to_wiki).replace('data-field="', f'data-cat="{E(cid, quote=True)}" data-field="', 1)
            for s in rows
        )
        sections.append(
            f'<div class="demo-cat-group"><div class="sec-head"><h3>{E(label)} <span class="sec-count">{len(rows)}</span></h3>'
            f'<a href="{E(cat_href(cid, to_wiki), quote=True)}" class="more-link">查看该专题全部场景 →</a></div>'
            f'<div class="card-grid card-grid-video">{cards}</div></div>'
        )
    if standalone_demos:
        sections.append(
            f'<div class="demo-cat-group"><h3>其他独立演示录像 <span class="sec-count">{len(standalone_demos)}</span></h3>'
            '<div class="card-grid card-grid-video">' + ''.join(topic_card(t, data, to_out, to_wiki) for t in standalone_demos) + '</div></div>'
        )
    if not sections:
        sections.append('<p class="empty-msg">当前目录暂无已录制的交互录像（可用 <code>scripts/demo_record.py</code> 录制）。</p>')

    # Field directory so users can reach ALL 396 museum scenarios from 场景与录像 in one click
    field_scns = defaultdict(list)
    for s in data['scenarios']:
        field_scns[s['field']].append(s)
    ordered_fields = [f for f in data['fieldOrder'] if f in field_scns] + [f for f in field_scns if f not in data['fieldOrder']]
    field_cards = []
    for fid in ordered_fields:
        rows = field_scns[fid]
        ftitle = data['fieldTitleMap'].get(fid, fid)
        vid_cnt = sum(1 for s in rows if s['demo'] and s['demo'].get('video'))
        top_cat = Counter(s['wikiCategory'] for s in rows).most_common(1)[0][0]
        top_cat_label = data['wikiCatById'].get(top_cat, {}).get('short', top_cat)
        target_href = cat_href(top_cat, to_wiki) + (f'#field-{fid}' if top_cat in ('body', 'life', 'family', 'ecology', 'human') else '')
        badge = f'<span class="tag tag-video">含 {vid_cnt} 录像</span>' if vid_cnt else '<span class="tag tag-soft">游戏内试玩</span>'
        field_cards.append(
            f'<a class="chip-card field-dir-card" href="{E(target_href, quote=True)}">'
            f'<strong>{E(ftitle)}</strong>'
            f'<small>共 {len(rows)} 个场景 · 归属「{E(top_cat_label)}」</small>'
            f'<div class="tag-row">{badge}</div></a>'
        )
    fields_sec = (
        f'<section class="wiki-section" id="sec-all-fields">'
        f'<div class="sec-head"><h2>按动作博物馆场地浏览全部场景 <span class="sec-count">{len(data["scenarios"])}</span></h2>'
        '<span class="sec-sub">点击场地直接跳至对应玩法专题的场景列表</span></div>'
        f'<div class="chip-grid">{"".join(field_cards)}</div></section>'
    )

    total_vids = len(demo_scenes) + len(standalone_demos)
    jump = (
        '<div class="jump-pills">'
        f'<a href="#sec-recorded">已录制交互录像（{total_vids}）</a>'
        f'<a href="#sec-all-fields">按场地浏览全部场景（{len(data["scenarios"])}）</a>'
        '</div>'
    )
    body = (
        f'<div class="cat-header"><h1>场景与录像</h1><p>共收录 {total_vids} 条带中文字幕的游戏内实录视频与 {len(data["scenarios"])} 个动作博物馆试玩场景。</p>{jump}</div>'
        f'<section class="wiki-section" id="sec-recorded"><h2>已录制交互录像 <span class="sec-count">{total_vids}</span></h2>'
        + filter_bar + ''.join(sections) + '</section>'
        + fields_sec
    )
    return render_page(data, title='场景与录像', depth=2, active_cat='demos', breadcrumbs=[('场景与录像', None)], body=body)


def render_related_blocks(data, *, items=(), perfs=(), scenarios=(), topics=(), to_out, to_wiki, archive_cat=None, compact_scenes=False):
    out = []
    if items:
        out.append(
            f'<section class="wiki-section" id="sec-items"><h2>相关物品与方块 <span class="sec-count">{len(items)}</span></h2>'
            '<div class="card-grid card-grid-items">' + ''.join(item_card(it, to_out, to_wiki) for it in items) + '</div></section>'
        )
    if perfs:
        out.append(
            f'<section class="wiki-section" id="sec-perfs"><h2>相关三维演出 <span class="sec-count">{len(perfs)}</span></h2>'
            '<div class="card-grid">' + ''.join(perf_summary_card(p, data, to_out, to_wiki) for p in perfs) + '</div></section>'
        )
    if scenarios:
        out.append(
            f'<section class="wiki-section" id="sec-rel-scenarios"><h2>相关试玩场景 <span class="sec-count">{len(scenarios)}</span></h2>'
            '<div class="card-grid">' + ''.join(scene_card(s, to_out, to_wiki, compact=compact_scenes) for s in scenarios) + '</div></section>'
        )
    if topics:
        arch_url = cat_href('archive', to_wiki) + (f'?cat={archive_cat}' if archive_cat else '')
        out.append(
            f'<section class="wiki-section" id="sec-topics"><div class="sec-head"><h2>相关专项与对比页 <span class="sec-count">{len(topics)}</span></h2>'
            + (f'<a href="{E(arch_url, quote=True)}" class="more-link">在专项归档查看全部 {len(topics)} 项 →</a>' if len(topics) > 12 else '')
            + '</div><div class="card-grid">' + ''.join(topic_card(t, data, to_out, to_wiki) for t in topics[:12]) + '</div>'
            + '</section>'
        )
    return ''.join(out)


# ---------------------------------------------------------------------------
# Six Consistent Entity Page Templates (depth 2)
# ---------------------------------------------------------------------------

def pick_representative_faces(m_faces, limit=12):
    """Pick up to `limit` faces spanning distinct emotion families first for a fast, informative initial paint."""
    picked, seen = [], set()
    by_fam = defaultdict(list)
    for f in m_faces:
        by_fam[f['family']].append(f)
    for fam in FACE_FAMILY_ORDER:
        rows = sorted(by_fam.get(fam, ()), key=lambda x: (x['rung'], x['id']))
        if rows and rows[0]['id'] not in seen:
            picked.append(rows[0])
            seen.add(rows[0]['id'])
            if len(picked) >= limit:
                return picked
    for f in m_faces:
        if f['id'] not in seen:
            picked.append(f)
            seen.add(f['id'])
            if len(picked) >= limit:
                break
    return picked


def build_species_page(m, data):
    to_out, to_wiki, _ = prefix_for(2)
    player_embed = to_out + f'player.html?entry=model-{m["id"]}&embed=1'
    player_full = to_out + f'player.html?entry=model-{m["id"]}'
    img = (f'<img class="hero-img" src="{E(to_out + m["thumb"], quote=True)}" alt="{E(m["name"])}">'
           if m['thumb'] else '<div class="img-placeholder">无缩略图</div>')
    cap_pills = ''.join(f'<span class="tag tag-soft">{E(PA.GROUP_LABEL.get(g, g))}</span>' for g in m['capabilities']) or '<span class="muted">基础通用</span>'
    gslug = SPECIES_GROUP_SLUGS.get(m['group'], 'normal')
    infobox = (
        '<dl class="infobox">'
        f'<dt>形态编号</dt><dd><code>{E(m["id"])}</code></dd>'
        f'<dt>所属分类</dt><dd><a href="{E(cat_href("species", to_wiki) + "#grp-" + gslug, quote=True)}">{E(m["group"])}</a></dd>'
        f'<dt>体型倍率</dt><dd>{m["formScale"]:g}×</dd>'
        f'<dt>动作片段</dt><dd>{len(m["clips"])} 个</dd>'
        f'<dt>可用表情</dt><dd>{len(m["faces"])} 张</dd>'
        f'<dt>能力标签</dt><dd><div class="tag-row">{cap_pills}</div></dd>'
        '</dl>'
    )
    hero = (
        '<section class="entity-hero">'
        '<div class="hero-visual">'
        f'<div class="visual-stage" data-embed-src="{E(player_embed, quote=True)}">{img}'
        '<div class="stage-actions">'
        '<button type="button" class="btn-primary" data-toggle-player="">▶ 页内旋转三维模型</button>'
        f'<a class="btn-secondary" href="{E(player_full, quote=True)}">放映室全屏打开</a>'
        f'<a class="btn-secondary" href="{E(to_wiki + "sounds/index.html?species=" + m["baseSpecies"], quote=True)}">听此物种语音</a>'
        '</div></div></div>'
        f'<div class="hero-info"><h1>{E(m["name"])}</h1>{infobox}</div>'
        '</section>'
    )

    siblings = [o for o in data['models'] if o['id'] != m['id'] and o['baseSpecies'] == m['baseSpecies']]
    if siblings:
        sib_sec = (
            f'<section class="wiki-section"><h2>同源形态与变体 <span class="sec-count">{len(siblings)}</span></h2>'
            '<div class="card-grid">' + ''.join(model_card(o, to_out, to_wiki) for o in siblings) + '</div></section>'
        )
    else:
        same_group = [o for o in data['models'] if o['id'] != m['id'] and o['group'] == m['group']]
        sib_sec = (
            f'<section class="wiki-section"><h2>同分类其他形态（{E(m["group"])}） <span class="sec-count">{len(same_group)}</span></h2>'
            '<div class="card-grid">' + ''.join(model_card(o, to_out, to_wiki) for o in same_group) + '</div></section>'
        ) if same_group else ''

    # Motions: render up to 12 signature/representative clips statically; lazy-load full searchable paginated list from JSON.
    all_m_clips = [data['clipsById'][c] for c in m['clips'] if c in data['clipsById']]
    sig_clips = [c for c in all_m_clips if len(c['models']) <= 8]
    initial_clips = sig_clips[:12] if sig_clips else all_m_clips[:12]
    initial_clip_heading = f'专属／特色动作（优先展示前 {len(initial_clips)} 项）' if sig_clips else f'代表动作片段（前 {len(initial_clips)} 项）'
    lazy_motions = (
        f'<div class="lazy-panel" data-lazy-species="{E(m["id"], quote=True)}" data-lazy-kind="motions" data-total="{len(all_m_clips)}">'
        '<div class="lazy-bar">'
        f'<button type="button" class="btn-secondary" data-lazy-trigger="">展开全部 {len(all_m_clips)} 个动作片段（支持筛选与分页）</button>'
        f'<a class="more-link" href="{E(cat_href("motions", to_wiki), quote=True)}">前往动作与演出库 →</a>'
        '</div><div class="lazy-mount" hidden=""></div></div>'
    ) if len(all_m_clips) > len(initial_clips) else ''
    motions_sec = (
        f'<section class="wiki-section" id="sec-species-motions"><div class="sec-head"><h2>可执行动作片段 <span class="sec-count">{len(all_m_clips)}</span></h2>'
        f'<span class="sec-sub">{E(initial_clip_heading)}</span></div>'
        '<div class="chip-grid">' + ''.join(motion_card(c, to_wiki) for c in initial_clips) + '</div>'
        + lazy_motions + '</section>'
    )

    # Faces: render 1 representative face per emotion family statically; lazy-load all faces on demand.
    m_faces = [data['facesById'][f] for f in m['faces'] if f in data['facesById']]
    rep_faces = pick_representative_faces(m_faces, limit=12)
    lazy_faces = (
        f'<div class="lazy-panel" data-lazy-species="{E(m["id"], quote=True)}" data-lazy-kind="faces" data-total="{len(m_faces)}">'
        '<div class="lazy-bar">'
        f'<button type="button" class="btn-secondary" data-lazy-trigger="">展开全部 {len(m_faces)} 张可用表情（按情绪族筛选）</button>'
        f'<a class="more-link" href="{E(cat_href("expressions", to_wiki), quote=True)}">前往情绪与表情图鉴 →</a>'
        '</div><div class="lazy-mount" hidden=""></div></div>'
    ) if len(m_faces) > len(rep_faces) else ''
    faces_sec = (
        f'<section class="wiki-section" id="sec-species-faces"><div class="sec-head"><h2>可用表情 <span class="sec-count">{len(m_faces)}</span></h2>'
        f'<span class="sec-sub">首屏按各情绪族各展示 1 张代表表情</span></div>'
        '<div class="card-grid card-grid-faces">' + ''.join(face_card(f, to_out, to_wiki, compact=True) for f in rep_faces) + '</div>'
        + lazy_faces + '</section>'
    )

    m_items = [data['itemsById'][iid] for iid in m['items'] if iid in data['itemsById']]
    m_perfs = [data['perfsById'][pid] for pid in m['performances'] if pid in data['perfsById']]
    m_scns = [data['scenariosById'][sid] for sid in m['scenes'] if sid in data['scenariosById']]
    m_scns.sort(key=lambda s: (0 if (s['demo'] and s['demo'].get('video')) else 1, s['label']))

    extra = render_related_blocks(data, items=m_items, perfs=m_perfs[:8], to_out=to_out, to_wiki=to_wiki)
    if m_scns:
        top_scns = m_scns[:8]
        lazy_scns = (
            f'<div class="lazy-panel" data-lazy-species="{E(m["id"], quote=True)}" data-lazy-kind="scenes" data-total="{len(m_scns)}">'
            '<div class="lazy-bar">'
            f'<button type="button" class="btn-secondary" data-lazy-trigger="">展开全部 {len(m_scns)} 个出场场景（支持筛选录像）</button>'
            f'<a class="more-link" href="{E(cat_href("demos", to_wiki), quote=True)}">查看全部场景与录像 →</a>'
            '</div><div class="lazy-mount" hidden=""></div></div>'
        ) if len(m_scns) > len(top_scns) else ''
        extra += (
            f'<section class="wiki-section" id="sec-species-scenes"><div class="sec-head"><h2>出场试玩场景 <span class="sec-count">{len(m_scns)}</span></h2>'
            '<span class="sec-sub">优先展示含交互录像的场景</span></div>'
            '<div class="card-grid">' + ''.join(scene_card(s, to_out, to_wiki, compact=not (s['demo'] and s['demo'].get('video'))) for s in top_scns) + '</div>'
            + lazy_scns + '</section>'
        )
    else:
        base_m = data['modelsById'].get(m['baseSpecies'])
        base_link = (
            f'<a class="btn-secondary" href="{E(to_wiki + "species/" + base_m["id"] + ".html", quote=True)}">查看同源「{E(base_m["name"])}」出场场景</a>'
            if base_m and base_m['id'] != m['id'] else ''
        )
        extra += (
            '<section class="wiki-section"><h2>出场试玩场景</h2>'
            '<div class="empty-msg"><p>当前试玩场中暂无直接按此形态编号单独召唤的场景。</p>'
            f'<div class="stage-actions">{base_link}'
            f'<a class="btn-secondary" href="{E(cat_href("species", to_wiki), quote=True)}">返回种族与形态专题</a>'
            f'<a class="btn-secondary" href="{E(cat_href("demos", to_wiki), quote=True)}">浏览场景与录像库</a></div></div></section>'
        )

    return render_page(
        data,
        title=m['name'],
        depth=2,
        active_cat='species',
        breadcrumbs=[
            ('种族与形态', cat_href('species', to_wiki)),
            (m['group'], cat_href('species', to_wiki) + '#grp-' + gslug),
            (m['name'], None),
        ],
        body=hero + sib_sec + motions_sec + faces_sec + extra,
        page_class='page-entity page-species',
    )


def build_item_page(it, data):
    to_out, to_wiki, _ = prefix_for(2)
    sys_cat = data['wikiCatById'].get(it['wikiCategory'])
    sys_href = cat_href(sys_cat['id'], to_wiki) if sys_cat else cat_href('items', to_wiki)
    sys_label = sys_cat['label'] if sys_cat else it['libCategoryLabel']
    rel_models = [data['modelsById'][mid] for mid in it['species'] if mid in data['modelsById']]
    rel_scns = sorted([data['scenariosById'][sid] for sid in it['scenes'] if sid in data['scenariosById']],
                      key=lambda s: (0 if (s['demo'] and s['demo'].get('video')) else 1, s['label']))
    siblings = [o for o in data['items'] if o['id'] != it['id'] and o['libCategory'] == it['libCategory']]

    cls = 'hero-img pixel-art' if it['isPixelIcon'] else 'hero-img'
    if it['image']:
        visual_inner = (
            f'<img class="{cls}" src="{E(to_out + it["image"], quote=True)}" alt="{E(it["title"])}">'
            '<div class="stage-actions">'
            f'<a class="btn-primary" href="{E(to_out + "player.html?entry=" + it["playerEntry"], quote=True)}">在放映室放大查看</a>'
            f'<a class="btn-secondary" href="{E(sys_href, quote=True)}">前往「{E(sys_label)}」</a>'
            '</div>'
        )
    else:
        first_scn_btn = (
            f'<a class="btn-primary" href="{E(to_wiki + "scene/" + rel_scns[0]["id"] + ".html", quote=True)}">查看使用场景：{E(rel_scns[0]["label"])}</a>'
            if rel_scns else ''
        )
        visual_inner = (
            '<div class="no-media-panel">'
            f'<span class="status-pill">暂缺离线外观 · {E(it["visual"])}</span>'
            f'<p>{E(it["summary"])}</p>'
            '<div class="stage-actions">'
            + first_scn_btn
            + f'<a class="btn-secondary" href="{E(sys_href, quote=True)}">前往「{E(sys_label)}」专题</a>'
            '</div></div>'
        )

    infobox = (
        '<dl class="infobox">'
        f'<dt>注册编号</dt><dd><code>mcyukkuri:{E(it["id"])}</code></dd>'
        f'<dt>用途分组</dt><dd><a href="{E(cat_href("items", to_wiki) + "#sub-" + it["libCategory"], quote=True)}">{E(it["libCategoryLabel"])}</a></dd>'
        f'<dt>所属专题</dt><dd><a href="{E(sys_href, quote=True)}">{E(sys_label)}</a></dd>'
        f'<dt>外观状态</dt><dd>{E(it["visual"])}</dd>'
        '</dl>'
    )
    hero = (
        '<section class="entity-hero">'
        f'<div class="hero-visual"><div class="visual-stage item-stage">{visual_inner}</div></div>'
        f'<div class="hero-info"><h1>{E(it["title"])}</h1><p class="lead">{E(it["summary"])}</p>{infobox}</div>'
        '</section>'
    )

    parts = [hero]
    if rel_models:
        parts.append(
            f'<section class="wiki-section"><h2>关联种族与形态 <span class="sec-count">{len(rel_models)}</span></h2>'
            '<div class="card-grid">' + ''.join(model_card(m, to_out, to_wiki) for m in rel_models) + '</div></section>'
        )
    if rel_scns:
        top_scns = rel_scns[:12]
        lazy_item_scns = (
            f'<div class="lazy-panel" data-lazy-item-scenes="{E(it["id"], quote=True)}" data-total="{len(rel_scns)}">'
            '<div class="lazy-bar">'
            f'<button type="button" class="btn-secondary" data-lazy-trigger="">展开全部 {len(rel_scns)} 个相关场景（按需加载）</button>'
            '</div><div class="lazy-mount" hidden=""></div></div>'
        ) if len(rel_scns) > 12 else ''
        parts.append(
            f'<section class="wiki-section"><h2>使用此物品的试玩场景与录像 <span class="sec-count">{len(rel_scns)}</span></h2>'
            '<div class="card-grid">' + ''.join(scene_card(s, to_out, to_wiki, compact=not (s['demo'] and s['demo'].get('video'))) for s in top_scns) + '</div>'
            + lazy_item_scns + '</section>'
        )
    else:
        parts.append(
            '<section class="wiki-section"><h2>相关玩法与场景</h2>'
            f'<div class="empty-msg"><p>暂无直接通过发包指令调用此物品的试玩场景，可前往所属玩法专题浏览相关演示。</p>'
            f'<div class="stage-actions"><a class="btn-secondary" href="{E(sys_href, quote=True)}">前往「{E(sys_label)}」→</a>'
            f'<a class="btn-secondary" href="{E(cat_href("demos", to_wiki), quote=True)}">浏览场景与录像库 →</a></div></div></section>'
        )
    if siblings:
        parts.append(
            f'<section class="wiki-section"><h2>同用途物品（{E(it["libCategoryLabel"])}） <span class="sec-count">{len(siblings)}</span></h2>'
            '<div class="card-grid card-grid-items">' + ''.join(item_card(o, to_out, to_wiki) for o in siblings[:12]) + '</div></section>'
        )

    return render_page(
        data,
        title=it['title'],
        depth=2,
        active_cat='items',
        breadcrumbs=[
            ('物品与方块', cat_href('items', to_wiki)),
            (it['libCategoryLabel'], cat_href('items', to_wiki) + '#sub-' + it['libCategory']),
            (it['title'], None),
        ],
        body=''.join(parts),
        page_class='page-entity page-item',
    )


def build_expression_page(f, data):
    to_out, to_wiki, _ = prefix_for(2)
    img_a = (f'<img class="face-hero-img" src="{E(to_out + f["thumb"], quote=True)}" alt="{E(f["label"])}">'
             if f['thumb'] else '<div class="img-placeholder">无缩略图</div>')
    ab_box = ''
    if f['bFrameId']:
        img_b = (f'<img class="face-hero-img" src="{E(to_out + f["bThumb"], quote=True)}" alt="{E(f["bFrameId"])}">'
                 if f['bThumb'] else '<div class="img-placeholder">B 帧</div>')
        ticks = f'{f["frameTicks"][0]}+{f["frameTicks"][1]} tick' if f['frameTicks'] else '双帧交替'
        ab_box = f'<div class="ab-pair"><figure>{img_a}<figcaption>A 帧</figcaption></figure><figure>{img_b}<figcaption>B 帧（{E(ticks)}）</figcaption></figure></div>'
    else:
        ab_box = f'<div class="face-single">{img_a}</div>'

    fc_link = (f'<a class="btn-secondary" href="{E(to_out + "face-catalog/index.html#face-" + f["id"], quote=True)}">在表情梳理审计页查看</a>'
               if 'face-catalog' in data['tools'] else '')
    first_model = f['models'][0] if f['models'] else 'reimu'
    infobox = (
        '<dl class="infobox">'
        f'<dt>表情 ID</dt><dd><code>{E(f["id"])}</code>' + (f' <span class="muted">({E(f["code"])})</span>' if f['code'] else '') + '</dd>'
        f'<dt>情绪族</dt><dd><a href="{E(cat_href("expressions", to_wiki) + "#fam-" + f["family"], quote=True)}">{E(f["familyLabel"])}</a></dd>'
        f'<dt>档位 / 情绪</dt><dd>rung {E(str(f["rung"]))} · {E(f["moodLabel"])}' + (f'（愉悦度 {f["valence"]:+.1f}）' if f['valence'] is not None else '') + '</dd>'
        f'<dt>类型</dt><dd>{E(f["kindLabel"])}' + (' · 开口脸' if f['openMouth'] else '') + '</dd>'
        + (f'<dt>情境</dt><dd>{E(f["situationLabel"])}</dd>' if f['situationLabel'] else '')
        + f'<dt>支持形态</dt><dd>{len(f["models"])} / {len(data["models"])}</dd>'
        + '</dl>'
    )
    hero = (
        '<section class="entity-hero">'
        f'<div class="hero-visual"><div class="visual-stage face-stage">{ab_box}'
        '<div class="stage-actions">'
        f'<a class="btn-primary" href="{E(to_out + "player.html?entry=model-" + first_model, quote=True)}">在 3D 模型中试用表情</a>'
        + fc_link
        + '</div></div></div>'
        f'<div class="hero-info"><h1>{E(f["label"])}</h1>'
        + (f'<p class="lead">{E(f["meaning"])}</p>' if f['meaning'] else '')
        + infobox + '</div></section>'
    )

    parts = [hero]
    if f['predatorLinks']:
        pl_html = ''.join(
            f'<li>{E(why)}：<a href="{E(to_wiki + "expression/" + (b if a == f["id"] else a) + ".html", quote=True)}">'
            f'{E(data["facesById"][b if a == f["id"] else a]["label"])} (<code>{E(b if a == f["id"] else a)}</code>)</a></li>'
            for a, b, why in f['predatorLinks'] if (b if a == f['id'] else a) in data['facesById']
        )
        if pl_html:
            parts.append(f'<section class="wiki-section"><h2>捕食种换脸映射</h2><ul class="clean-list">{pl_html}</ul></section>')

    used_perfs = [data['perfsById'][pid] for pid in f['performances'] if pid in data['perfsById']]
    if used_perfs:
        parts.append(
            f'<section class="wiki-section"><h2>使用此表情的演出 <span class="sec-count">{len(used_perfs)}</span></h2>'
            '<div class="card-grid">' + ''.join(perf_card(p, data, to_out, to_wiki) for p in used_perfs) + '</div></section>'
        )

    used_clips = [data['clipsById'][cid] for cid in f['clips'] if cid in data['clipsById']]
    if used_clips:
        parts.append(
            f'<section class="wiki-section"><h2>自带此表情的动作片段 <span class="sec-count">{len(used_clips)}</span></h2>'
            '<div class="chip-grid">' + ''.join(motion_card(c, to_wiki) for c in used_clips) + '</div></section>'
        )

    same_fam = sorted([o for o in data['faces'] if o['id'] != f['id'] and o['family'] == f['family']], key=lambda x: (x['rung'], x['id']))
    if same_fam:
        parts.append(
            f'<section class="wiki-section"><h2>同情绪族表情（{E(f["familyLabel"])}） <span class="sec-count">{len(same_fam)}</span></h2>'
            '<div class="card-grid card-grid-faces">' + ''.join(face_card(o, to_out, to_wiki, compact=True) for o in same_fam) + '</div></section>'
        )

    sup_models = [data['modelsById'][mid] for mid in f['models'] if mid in data['modelsById']]
    if sup_models:
        parts.append(
            f'<section class="wiki-section"><h2>支持此表情的形态 <span class="sec-count">{len(sup_models)}</span></h2>'
            '<div class="avatar-strip">'
            + ''.join(
                f'<a class="avatar-pill" href="{E(to_wiki + "species/" + m["id"] + ".html", quote=True)}">'
                + (f'<img loading="lazy" src="{E(to_out + m["thumb"], quote=True)}" alt="{E(m["name"])}">' if m['thumb'] else '')
                + f'<span>{E(m["name"])}</span></a>' for m in sup_models
            )
            + '</div></section>'
        )

    return render_page(
        data,
        title=f'{f["label"]}（表情）',
        depth=2,
        active_cat='expressions',
        breadcrumbs=[('情绪与表情', cat_href('expressions', to_wiki)), (f['familyLabel'], cat_href('expressions', to_wiki) + '#fam-' + f['family']), (f['label'], None)],
        body=''.join(parts),
        page_class='page-entity page-expression',
    )


def build_motion_page(c, data):
    to_out, to_wiki, _ = prefix_for(2)
    default_model = 'reimu' if 'reimu' in c['models'] else (c['models'][0] if c['models'] else None)
    embed_url = to_out + f'player.html?entry=motion-{c["id"]}-{default_model}&autoplay=1&embed=1' if default_model else ''
    full_url = to_out + f'player.html?entry=motion-{c["id"]}-{default_model}&autoplay=1' if default_model else ''

    switcher = ''
    if len(c['models']) > 1:
        pills = ''.join(
            f'<button type="button" class="model-pill{" on" if mid == default_model else ""}" '
            f'data-player-src="{E(to_out + f"player.html?entry=motion-{c["id"]}-{mid}&autoplay=1&embed=1", quote=True)}" '
            f'data-full-src="{E(to_out + f"player.html?entry=motion-{c["id"]}-{mid}&autoplay=1", quote=True)}">'
            f'{E(data["modelsById"][mid]["name"])}</button>'
            for mid in c['models'] if mid in data['modelsById']
        )
        switcher = f'<div class="model-switcher"><span class="muted">切换形态：</span>{pills}</div>'

    req_tags = ''.join(f'<span class="tag tag-soft">{E(PA.GROUP_LABEL.get(r, r))}</span>' for r in c['requires']) or '<span class="muted">—</span>'
    fb_html = (f'<a href="{E(to_wiki + "motion/" + data["clipsById"][c["fallback"]]["slug"] + ".html", quote=True)}">{E(data["clipsById"][c["fallback"]]["title"])}</a>'
               if c['fallback'] and c['fallback'] in data['clipsById'] else (f'<code>{E(c["fallback"])}</code>' if c['fallback'] else '—'))
    infobox = (
        '<dl class="infobox">'
        f'<dt>片段 ID</dt><dd><code>{E(c["id"])}</code></dd>'
        f'<dt>动作族</dt><dd>{E(c["familyLabel"])}</dd>'
        f'<dt>分级</dt><dd>{E(c["tierLabel"])}</dd>'
        f'<dt>时长 / 循环</dt><dd>{c["duration"]:g} 秒 · {"循环" if c["loop"] else "单次"}</dd>'
        f'<dt>能力要求</dt><dd><div class="tag-row">{req_tags}</div></dd>'
        f'<dt>基础回退</dt><dd>{fb_html}</dd>'
        f'<dt>支持形态</dt><dd>{len(c["models"])} / {len(data["models"])}</dd>'
        '</dl>'
    )
    if default_model:
        m0 = data['modelsById'][default_model]
        poster = f'<img class="hero-img" src="{E(to_out + m0["thumb"], quote=True)}" alt="{E(c["title"])}">' if m0['thumb'] else '<div class="img-placeholder">3D 动作</div>'
        visual = (
            f'<div class="visual-stage" data-embed-src="{E(embed_url, quote=True)}" data-auto-embed="1">'
            f'{poster}'
            '<div class="stage-actions">'
            '<button type="button" class="btn-primary" data-toggle-player="">▶ 播放 3D 动作</button>'
            f'<a class="btn-secondary" data-full-link="" href="{E(full_url, quote=True)}">放映室全屏</a>'
            '</div></div>'
            + switcher
        )
    else:
        visual = '<div class="visual-stage"><div class="img-placeholder">无直接运行模型绑定</div></div>'

    hero = (
        '<section class="entity-hero">'
        f'<div class="hero-visual">{visual}</div>'
        f'<div class="hero-info"><h1>{E(c["title"])}</h1>{infobox}</div>'
        '</section>'
    )

    parts = [hero]
    if c['faceSpans']:
        tl_cards = []
        for sp in c['faceSpans']:
            f = data['facesById'].get(sp['face'])
            if f:
                img = f'<img loading="lazy" class="face-thumb" src="{E(to_out + f["thumb"], quote=True)}" alt="{E(f["label"])}">' if f['thumb'] else ''
                tl_cards.append(
                    f'<a class="tl-chip" href="{E(to_wiki + "expression/" + f["id"] + ".html", quote=True)}">'
                    f'{img}<strong>{E(f["label"])}</strong><small>{sp["start"]:g}–{sp["end"]:g}s · {E(sp["source"])}</small></a>'
                )
        if tl_cards:
            parts.append(f'<section class="wiki-section"><h2>片段自带表情时间线</h2><div class="tl-strip">{"".join(tl_cards)}</div></section>')

    used_perfs = [data['perfsById'][pid] for pid in c['performances'] if pid in data['perfsById']]
    if used_perfs:
        parts.append(
            f'<section class="wiki-section"><h2>调用此动作的演出 <span class="sec-count">{len(used_perfs)}</span></h2>'
            '<div class="card-grid">' + ''.join(perf_card(p, data, to_out, to_wiki) for p in used_perfs) + '</div></section>'
        )

    sup_models = [data['modelsById'][mid] for mid in c['models'] if mid in data['modelsById']]
    if sup_models:
        parts.append(
            f'<section class="wiki-section"><h2>支持此动作的形态 <span class="sec-count">{len(sup_models)}</span></h2>'
            '<div class="avatar-strip">'
            + ''.join(
                f'<a class="avatar-pill" href="{E(to_wiki + "species/" + m["id"] + ".html", quote=True)}">'
                + (f'<img loading="lazy" src="{E(to_out + m["thumb"], quote=True)}" alt="{E(m["name"])}">' if m['thumb'] else '')
                + f'<span>{E(m["name"])}</span></a>' for m in sup_models
            )
            + '</div></section>'
        )

    rel_topics = [data['topicsById'][tid] for tid in c['topics'] if tid in data['topicsById']]
    if rel_topics:
        parts.append(render_related_blocks(data, topics=rel_topics, to_out=to_out, to_wiki=to_wiki))

    return render_page(
        data,
        title=f'{c["title"]}（动作）',
        depth=2,
        active_cat='motions',
        breadcrumbs=[('动作与演出', cat_href('motions', to_wiki)), (c['familyLabel'], cat_href('motions', to_wiki) + '#sec-clips'), (c['title'], None)],
        body=''.join(parts),
        page_class='page-entity page-motion',
    )


def build_performance_page(p, data):
    to_out, to_wiki, _ = prefix_for(2)
    def_m = p['defaultModel']
    embed_url = to_out + f'player.html?entry={p["id"]}&model={def_m}&autoplay=1&embed=1'
    full_url = to_out + f'player.html?entry={p["id"]}&model={def_m}&autoplay=1'

    switcher = ''
    if len(p['variants']) > 1:
        pills = ''.join(
            f'<button type="button" class="model-pill{" on" if mid == def_m else ""}" '
            f'data-player-src="{E(to_out + f"player.html?entry={p["id"]}&model={mid}&autoplay=1&embed=1", quote=True)}" '
            f'data-full-src="{E(to_out + f"player.html?entry={p["id"]}&model={mid}&autoplay=1", quote=True)}">'
            f'{E(data["modelsById"][mid]["name"])}</button>'
            for mid in p['variants'] if mid in data['modelsById']
        )
        switcher = f'<div class="model-switcher"><span class="muted">切换形态：</span>{pills}</div>'

    map_html = '、'.join(f'{MAP_TABLE_LABELS.get(t, t)}: <code>{E(k)}</code>' for t, k in p['maps']) or '精选演出'
    extras = []
    if p['partner']:
        pm = data['modelsById'].get(p['partner']['model'])
        extras.append(f'双演员（伴侣：{pm["name"] if pm else p["partner"]["model"]}）')
    if p['held']:
        extras.append(f'持物：{p["held"].get("mesh", "")}')
    if p['hat']:
        extras.append(f'帽子：{p["hat"].get("mesh", "")}')
    if p['hasLeak']:
        extras.append('含水流与水洼效果')
    if p['hasFilling']:
        extras.append('含馅料落痕效果')
    gcat = data['wikiCatById'].get(p['gameplayCategory'])
    gcat_link = f'<a href="{E(cat_href(gcat["id"], to_wiki), quote=True)}">{E(gcat["label"])}</a>' if gcat else '动作与演出'

    infobox = (
        '<dl class="infobox">'
        f'<dt>演出 ID</dt><dd><code>{E(p["id"])}</code></dd>'
        + (f'<dt>数据行</dt><dd><code>{E(p["momentId"])}</code></dd>' if p['momentId'] else '')
        + f'<dt>总时长 / 模式</dt><dd>{p["duration"]:g} 秒 · {"循环" if p["loop"] else "单次"} · {len(p["steps"])} 步</dd>'
        + f'<dt>映射</dt><dd>{map_html}</dd>'
        + f'<dt>所属主题</dt><dd>{gcat_link}</dd>'
        + f'<dt>可播形态</dt><dd>{len(p["variants"])} / {len(data["models"])}</dd>'
        + (f'<dt>附带表现</dt><dd>{E(" · ".join(extras))}</dd>' if extras else '')
        + '</dl>'
    )
    m0 = data['modelsById'].get(def_m)
    poster = f'<img class="hero-img" src="{E(to_out + m0["thumb"], quote=True)}" alt="{E(p["title"])}">' if (m0 and m0['thumb']) else '<div class="img-placeholder">3D 演出</div>'
    hero = (
        '<section class="entity-hero">'
        '<div class="hero-visual">'
        f'<div class="visual-stage" data-embed-src="{E(embed_url, quote=True)}" data-auto-embed="1">'
        f'{poster}'
        '<div class="stage-actions">'
        '<button type="button" class="btn-primary" data-toggle-player="">▶ 播放 3D 演出</button>'
        f'<a class="btn-secondary" data-full-link="" href="{E(full_url, quote=True)}">放映室全屏</a>'
        '</div></div>'
        + switcher
        + '</div>'
        f'<div class="hero-info"><h1>{E(p["title"])}</h1>{infobox}</div>'
        '</section>'
    )

    # Visual step timeline
    step_cards = []
    emotes_by_id = {em['id']: em for em in data['emotes']}
    for st in p['steps']:
        c = data['clipsById'].get(st['clip'])
        clip_link = (f'<a href="{E(to_wiki + "motion/" + c["slug"] + ".html", quote=True)}"><strong>{E(st["clipTitle"])}</strong></a>'
                     if c else f'<strong>{E(st["clipTitle"])}</strong>')
        face_strip = ''
        if st['faces']:
            fc_items = []
            for t, fid in st['faces']:
                f = data['facesById'].get(fid)
                if f:
                    img = f'<img loading="lazy" class="face-thumb" src="{E(to_out + f["thumb"], quote=True)}" alt="{E(f["label"])}">' if f['thumb'] else ''
                    fc_items.append(
                        f'<a class="tl-chip" href="{E(to_wiki + "expression/" + f["id"] + ".html", quote=True)}">'
                        f'{img}<strong>{E(f["label"])}</strong><small>{t:g}s</small></a>'
                    )
            face_strip = '<div class="tl-strip">' + ''.join(fc_items) + '</div>'
        else:
            face_strip = '<p class="muted-note">沿用片段自带脸或身体状态脸</p>'
        cues = []
        if st['emote']:
            em = emotes_by_id.get(st['emote'])
            if em:
                cues.append(f'<span class="cue-badge"><img class="pixel-art" src="{E(to_out + em["image"], quote=True)}" alt="">符号：{E(em["meaning"])}</span>')
            else:
                cues.append(f'<span class="tag">符号 {E(st["emote"])}</span>')
        if st['particle']:
            cues.append(f'<span class="tag">粒子 {E(st["particle"])}</span>')
        if st['sound']:
            cues.append(f'<span class="tag">声音 {E(st["sound"])}</span>')
        if st['caption']:
            cues.append(f'<span class="tag tag-accent">{E(st["caption"])}</span>')
        step_cards.append(
            '<div class="step-card">'
            f'<div class="step-head"><span class="step-num">第 {st["index"]} 步</span>{clip_link}'
            f'<span class="muted">{st["duration"]:g}s · tempo {st["tempo"]:g}</span></div>'
            + (f'<div class="tag-row">{"".join(cues)}</div>' if cues else '')
            + face_strip
            + '</div>'
        )
    if p['conditionFace'] and p['conditionFace'] in data['facesById']:
        cf = data['facesById'][p['conditionFace']]
        step_cards.append(
            f'<div class="step-card"><div class="step-head"><span class="step-num">条件脸</span>'
            f'<span>满足 <code>{E(p["conditionName"])}</code> 时显示</span></div>'
            f'<div class="tl-strip"><a class="tl-chip" href="{E(to_wiki + "expression/" + cf["id"] + ".html", quote=True)}">'
            + (f'<img loading="lazy" class="face-thumb" src="{E(to_out + cf["thumb"], quote=True)}" alt="">' if cf['thumb'] else '')
            + f'<strong>{E(cf["label"])}</strong></a></div></div>'
        )
    steps_sec = f'<section class="wiki-section"><h2>分步演出时间线</h2><div class="step-list">{"".join(step_cards)}</div></section>'

    used_faces = [data['facesById'][fid] for fid in p['faces'] if fid in data['facesById']]
    faces_sec = (
        f'<section class="wiki-section"><h2>涉及表情 <span class="sec-count">{len(used_faces)}</span></h2>'
        '<div class="card-grid card-grid-faces">' + ''.join(face_card(f, to_out, to_wiki, compact=True) for f in used_faces) + '</div></section>'
    ) if used_faces else ''

    sup_models = [data['modelsById'][mid] for mid in p['variants'] if mid in data['modelsById']]
    models_sec = (
        f'<section class="wiki-section"><h2>可播放形态 <span class="sec-count">{len(sup_models)}</span></h2>'
        '<div class="avatar-strip">'
        + ''.join(
            f'<a class="avatar-pill" href="{E(to_wiki + "species/" + m["id"] + ".html", quote=True)}">'
            + (f'<img loading="lazy" src="{E(to_out + m["thumb"], quote=True)}" alt="{E(m["name"])}">' if m['thumb'] else '')
            + f'<span>{E(m["name"])}</span></a>' for m in sup_models
        )
        + '</div></section>'
    ) if sup_models else ''

    return render_page(
        data,
        title=f'{p["title"]}（演出）',
        depth=2,
        active_cat='motions',
        breadcrumbs=[('动作与演出', cat_href('motions', to_wiki)), ('精选演出' if p['featured'] else '演出数据行', cat_href('motions', to_wiki) + ('#sec-featured' if p['featured'] else '#sec-moments')), (p['title'], None)],
        body=hero + steps_sec + faces_sec + models_sec,
        page_class='page-entity page-performance',
    )


def build_scene_page(s, data):
    to_out, to_wiki, _ = prefix_for(2)
    cat = data['wikiCatById'].get(s['wikiCategory'], dict(id='demos', label='场景与录像'))
    demo = s['demo']
    scn_models = [data['modelsById'][mid] for mid in s['models'] if mid in data['modelsById']]
    scn_items = [data['itemsById'][iid] for iid in s['items'] if iid in data['itemsById']]

    # Ordered field siblings for prev/next navigation and same-field demo references
    field_all = sorted((o for o in data['scenarios'] if o['field'] == s['field']), key=lambda o: (o['label'], o['id']))
    cur_pos = next((i for i, o in enumerate(field_all) if o['id'] == s['id']), -1)
    prev_scn = field_all[cur_pos - 1] if cur_pos > 0 else None
    next_scn = field_all[cur_pos + 1] if 0 <= cur_pos < len(field_all) - 1 else None
    siblings = [o for o in field_all if o['id'] != s['id']]
    siblings.sort(key=lambda o: (0 if (o['demo'] and o['demo'].get('video')) else 1, o['label']))
    field_demos = [o for o in siblings if o['demo'] and o['demo'].get('video')]
    field_anchor = (cat_href(cat['id'], to_wiki) + '#field-' + s['field']
                    if cat['id'] in ('body', 'life', 'family', 'ecology', 'human')
                    else cat_href('demos', to_wiki) + '#sec-all-fields')

    if demo and demo.get('video'):
        poster_attr = f' poster="{E(to_out + demo["thumb"], quote=True)}"' if demo.get('thumb') else ''
        seg_bar = ''
        if len(demo['videos']) > 1:
            seg_btns = ''.join(
                f'<button type="button" class="model-pill{" on" if i == 0 else ""}" '
                f'data-video-src="{E(to_out + v, quote=True)}">第 {i + 1} 段</button>'
                for i, v in enumerate(demo['videos'])
            )
            seg_bar = f'<div class="model-switcher" data-video-switcher=""><span class="muted">分段录像（共 {len(demo["videos"])} 段）：</span>{seg_btns}</div>'
        visual = (
            f'<div class="video-stage">'
            f'<video controls="" preload="metadata"{poster_attr} src="{E(to_out + demo["videos"][0], quote=True)}"></video>'
            + seg_bar
            + '<div class="stage-actions">'
            f'<a class="btn-primary" href="{E(to_out + demo["url"], quote=True)}">打开原演示页（含完整字幕轴）</a>'
            f'<a class="btn-secondary" href="{E(cat_href("demos", to_wiki), quote=True)}">返回场景与录像</a>'
            '</div></div>'
        )
    else:
        cmd_str = f'/function mcylab:scn/{s["id"]}'
        existing_bits = []
        if scn_models:
            cast_pills = ''.join(
                f'<a class="avatar-pill" href="{E(to_wiki + "species/" + m["id"] + ".html", quote=True)}">'
                + (f'<img loading="lazy" decoding="async" src="{E(to_out + m["thumb"], quote=True)}" alt="{E(m["name"])}">' if m['thumb'] else '')
                + f'<span>{E(m["name"])}</span></a>'
                for m in scn_models[:6]
            )
            existing_bits.append(f'<div class="existing-block"><span class="existing-label">出场形态（点进看三维模型）</span><div class="avatar-strip">{cast_pills}</div></div>')
        elif s.get('isSettlement'):
            existing_bits.append(
                '<div class="existing-block"><span class="existing-label">群落生成说明</span>'
                '<p class="muted-note">本场景由野生聚落生成器按群系随机生成油库里群落（不限定单一固定形态），可在'
                f'<a href="{E(cat_href("species", to_wiki), quote=True)}">种族与形态</a>查看各野外常见形态。</p></div>'
            )
        if scn_items:
            item_pills = ''.join(
                f'<a class="avatar-pill" href="{E(to_wiki + "item/" + it["id"] + ".html", quote=True)}">'
                + (f'<img loading="lazy" decoding="async" class="{"pixel-art" if it["isPixelIcon"] else ""}" src="{E(to_out + it["image"], quote=True)}" alt="{E(it["title"])}">' if it['image'] else '')
                + f'<span>{E(it["title"])}</span></a>'
                for it in scn_items[:6]
            )
            existing_bits.append(f'<div class="existing-block"><span class="existing-label">涉及物品与方块</span><div class="avatar-strip">{item_pills}</div></div>')
        if field_demos:
            ref_links = ''.join(
                f'<a class="ref-video-link" href="{E(to_wiki + "scene/" + o["id"] + ".html", quote=True)}">▶ {E(o["label"])}</a>'
                for o in field_demos[:3]
            )
            existing_bits.append(f'<div class="existing-block"><span class="existing-label">同场地已有录像可先观看</span><div class="ref-video-list">{ref_links}</div></div>')
        visual = (
            '<div class="visual-stage scene-no-video">'
            '<div class="no-video-head">'
            '<span class="status-pill">暂无实录视频</span>'
            '<span class="tag tag-soft">游戏内试玩场景</span>'
            '</div>'
            f'<p class="play-steps">打开方式：运行 <code>启动动作博物馆.cmd</code> → 前往「<strong>{E(s["fieldTitle"])}</strong>」→ 点击「<strong>{E(s["label"])}</strong>」</p>'
            f'<div class="cmd-box"><code>{E(cmd_str)}</code><button type="button" class="copy-btn" data-copy="{E(cmd_str, quote=True)}">复制指令</button></div>'
            + ''.join(existing_bits)
            + '</div>'
        )

    infobox = (
        '<dl class="infobox">'
        + (f'<dt>场景编号</dt><dd><code>{E(s["number"])}</code></dd>' if s['number'] else '')
        + f'<dt>内部编号</dt><dd><code>{E(s["id"])}</code></dd>'
        + f'<dt>所属场地</dt><dd><a href="{E(field_anchor, quote=True)}">{E(s["fieldTitle"])}</a></dd>'
        + f'<dt>所属专题</dt><dd><a href="{E(cat_href(cat["id"], to_wiki), quote=True)}">{E(cat["label"])}</a></dd>'
        + (f'<dt>等待时长</dt><dd>{E(s["wait"])}</dd>' if s['wait'] else '')
        + (f'<dt>重开方式</dt><dd>{E(s["retry"])}</dd>' if s['retry'] else '')
        + f'<dt>实录状态</dt><dd>{"已录制（" + E(demo["date"]) + "）" if (demo and demo.get("video")) else "暂无录像（游戏内试玩）"}</dd>'
        + '</dl>'
    )
    watch_box = (
        '<div class="callout-box">'
        + (f'<p><strong>观察看点：</strong>{E(s["watch"])}</p>' if s['watch'] else '')
        + (f'<p class="muted"><strong>提示：</strong>{E(s["note"])}</p>' if s['note'] else '')
        + '</div>'
    ) if (s['watch'] or s['note']) else ''

    hero = (
        '<section class="entity-hero entity-hero-wide">'
        f'<div class="hero-visual">{visual}</div>'
        f'<div class="hero-info"><h1>{E(s["label"])}</h1>{watch_box}{infobox}</div>'
        '</section>'
    )

    parts = [hero]
    if scn_models:
        parts.append(
            f'<section class="wiki-section"><h2>出场物种与形态 <span class="sec-count">{len(scn_models)}</span></h2>'
            '<div class="card-grid">' + ''.join(model_card(m, to_out, to_wiki) for m in scn_models) + '</div></section>'
        )
    if scn_items:
        parts.append(
            f'<section class="wiki-section"><h2>涉及物品与方块 <span class="sec-count">{len(scn_items)}</span></h2>'
            '<div class="card-grid card-grid-items">' + ''.join(item_card(it, to_out, to_wiki) for it in scn_items) + '</div></section>'
        )
    if siblings:
        parts.append(
            f'<section class="wiki-section"><h2>同场地其他场景（{E(s["fieldTitle"])}） <span class="sec-count">{len(siblings)}</span></h2>'
            '<div class="card-grid card-grid-scenes">' + ''.join(scene_card(o, to_out, to_wiki, show_field=False, compact=not (o['demo'] and o['demo'].get('video'))) for o in siblings[:12]) + '</div></section>'
        )

    pager_bits = []
    if prev_scn:
        pager_bits.append(f'<a class="pager-link pager-prev" href="{E(to_wiki + "scene/" + prev_scn["id"] + ".html", quote=True)}">← 上一个：{E(prev_scn["label"])}</a>')
    else:
        pager_bits.append('<span class="pager-spacer"></span>')
    pager_bits.append(f'<a class="pager-center" href="{E(field_anchor, quote=True)}">回到「{E(s["fieldTitle"])}」</a>')
    if next_scn:
        pager_bits.append(f'<a class="pager-link pager-next" href="{E(to_wiki + "scene/" + next_scn["id"] + ".html", quote=True)}">下一个：{E(next_scn["label"])} →</a>')
    else:
        pager_bits.append('<span class="pager-spacer"></span>')
    parts.append(f'<nav class="entity-pager" aria-label="同场地场景翻页">{"".join(pager_bits)}</nav>')

    return render_page(
        data,
        title=s['label'],
        depth=2,
        active_cat=s['wikiCategory'],
        breadcrumbs=[
            (cat['label'], cat_href(cat['id'], to_wiki)),
            (s['fieldTitle'], field_anchor),
            (s['label'], None),
        ],
        body=''.join(parts),
        page_class='page-entity page-scene',
    )


# ---------------------------------------------------------------------------
# Sounds, Archive & Search Pages
# ---------------------------------------------------------------------------

def build_sounds_page(data):
    to_out, to_wiki, _ = prefix_for(2)
    event_labels = data['eventLabels']
    sorted_species = sorted(data['soundsBySpecies'].items())
    first_sp = sorted_species[0][0] if sorted_species else 'reimu'
    species_btns = ''.join(
        f'<button type="button" class="filter-btn{" on" if i == 0 else ""}" data-sound-species="{E(sp)}">'
        f'{E(BASE_SPECIES_NAMES.get(sp, sp))} <small>({len(rows)})</small></button>'
        for i, (sp, rows) in enumerate(sorted_species)
    )
    age_btns = '<button type="button" class="filter-btn on" data-sound-age="">全部声线</button>' + ''.join(
        f'<button type="button" class="filter-btn" data-sound-age="{E(a)}">{E(AGE_LABELS.get(a, a))}</button>'
        for a in ('adult', 'young', 'juvenile', 'baby', 'song') if data['soundAges'].get(a)
    )
    top_events = ''.join(
        f'<option value="{E(ev)}">{E(event_labels.get(ev, ev))}（{cnt}）</option>'
        for ev, cnt in data['soundEvents'].most_common(200)
    )
    rel_topics = [t for t in data['topics'] if t['category'] == 'sounds']
    body = (
        f'<div class="cat-header"><h1>声音与台词</h1><p>共 {data["soundTotal"]} 条语音与生态哼唱，覆盖 {len(data["soundEvents"])} 种中文情境，按物种分片按需加载试听。</p>'
        f'<div class="jump-pills"><a id="sound-species-link" href="{E(to_wiki + "species/" + first_sp + ".html", quote=True)}">查看「{E(BASE_SPECIES_NAMES.get(first_sp, first_sp))}」形态页 →</a>'
        f'<a href="{E(cat_href("species", to_wiki), quote=True)}">全部种族与形态</a></div></div>'
        + '<section class="wiki-section" id="sounds-browser">'
        f'<div class="filter-bar"><span class="muted">物种：</span><div class="filter-pills">{species_btns}</div></div>'
        f'<div class="filter-bar"><span class="muted">声线：</span><div class="filter-pills">{age_btns}</div></div>'
        '<div class="filter-bar">'
        '<input type="search" id="sound-query" class="local-search" placeholder="搜索中文／日文台词、情境或编号…">'
        f'<select id="sound-event" aria-label="按情境事件筛选"><option value="">全部中文情境（{len(data["soundEvents"])} 种）</option>{top_events}</select>'
        '<span id="sound-count" class="filter-count">正在载入语音目录…</span>'
        '</div>'
        '<div id="sound-list" class="sound-list"></div>'
        '<div class="load-more-wrap"><button type="button" id="sound-more" class="btn-secondary" hidden="">加载更多</button></div>'
        '</section>'
        + (render_related_blocks(data, topics=rel_topics, to_out=to_out, to_wiki=to_wiki, archive_cat='sounds') if rel_topics else '')
    )
    return render_page(
        data,
        title='声音与台词',
        depth=2,
        active_cat='sounds',
        breadcrumbs=[('声音与台词', None)],
        body=body,
        page_class='page-sounds',
    )


def build_archive_page(data):
    to_out, to_wiki, _ = prefix_for(2)
    cat_btns = ''.join(
        f'<button type="button" class="filter-btn" data-acat="{E(c["id"])}">{E(c["short"])}</button>'
        for c in data['wikiCats'] if any(t['category'] == c['id'] for t in data['topics'])
    )
    cmd_counts = Counter(t['command'] for t in data['topics'])
    cmd_btns = ''.join(
        f'<button type="button" class="filter-btn" data-acmd="{E(cmd)}">{E(CMD_LABELS.get(cmd, cmd))} ({n})</button>'
        for cmd, n in cmd_counts.most_common()
    )
    filter_bar = (
        '<div class="filter-bar">'
        '<input type="search" id="archive-query" class="local-search" placeholder="搜索专题标题、目录名或日期（如 2026-12）…">'
        '<div class="filter-pills">'
        '<button type="button" class="filter-btn on" data-acat="">全部分类</button>'
        + cat_btns
        + '<button type="button" class="filter-btn" id="archive-video-only">只看含视频</button>'
        + '</div><span id="archive-count" class="filter-count">'
        + f'显示前 {min(24, len(data["topics"]))} / 共 {len(data["topics"])} 项</span></div>'
        + '<div class="filter-bar filter-bar-sub"><span class="muted">来源类型：</span><div class="filter-pills">'
          '<button type="button" class="filter-btn on" data-acmd="">全部类型</button>'
        + cmd_btns + '</div></div>'
    )
    initial_cards = ''.join(topic_card(t, data, to_out, to_wiki) for t in data['topics'][:24]) or '<p class="empty-msg">当前目录没有独立专题页。</p>'
    more_hidden = '' if len(data['topics']) > 24 else ' hidden=""'
    body = (
        f'<div class="cat-header"><h1>专项与历史归档</h1><p>收录全部 {len(data["topics"])} 个独立专项对比页、渲染条、旧版梳理工具与历史版本（按日期倒序），分页按需加载以保证流畅浏览。</p></div>'
        '<section class="wiki-section" id="archive-browser">'
        + filter_bar
        + f'<div id="archive-grid" class="card-grid">{initial_cards}</div>'
        + f'<div class="load-more-wrap"><button type="button" id="archive-more" class="btn-secondary"{more_hidden}>加载更多（共 {len(data["topics"])} 项）</button></div>'
        + '</section>'
    )
    return render_page(
        data,
        title='专项与历史归档',
        depth=2,
        active_cat='archive',
        breadcrumbs=[('专项与历史归档', None)],
        body=body,
        page_class='page-archive',
    )


def build_search_page(data):
    body = (
        '<div class="cat-header"><h1>全局检索</h1><p>按中文名、场景编号、场地名或英文内部编号即时检索种族形态、场景与录像、动作、演出、表情、物品、语音情境和专项归档。</p></div>'
        '<section class="wiki-section" id="search-page">'
        '<div class="filter-bar">'
        '<input type="search" id="page-search-input" class="local-search search-large" placeholder="输入关键词或编号（如：灵梦、PD-08、漏尿、帽船、橙汁、reimu_ribbon）…">'
        '<div class="filter-pills">'
        '<button type="button" class="filter-btn on" data-stype="">全部</button>'
        '<button type="button" class="filter-btn" data-stype="species">种族形态</button>'
        '<button type="button" class="filter-btn" data-stype="scene">场景与录像</button>'
        '<button type="button" class="filter-btn" data-stype="motion">动作</button>'
        '<button type="button" class="filter-btn" data-stype="performance">演出</button>'
        '<button type="button" class="filter-btn" data-stype="expression">表情</button>'
        '<button type="button" class="filter-btn" data-stype="item">物品</button>'
        '<button type="button" class="filter-btn" data-stype="event">语音情境</button>'
        '<button type="button" class="filter-btn" data-stype="topic">专项归档</button>'
        '</div><span id="page-search-count" class="filter-count"></span>'
        '</div>'
        '<div id="page-search-results" class="search-results-grid"></div>'
        '</section>'
    )
    return render_page(
        data,
        title='全局检索',
        depth=1,
        active_cat='search',
        breadcrumbs=[('全局检索', None)],
        body=body,
        page_class='page-search',
    )


# ---------------------------------------------------------------------------
# Search & Data JSON Payloads
# ---------------------------------------------------------------------------

def write_json_data(data, out):
    data_dir = out / 'wiki/data'
    species_dir = data_dir / 'species'
    species_dir.mkdir(parents=True, exist_ok=True)
    event_labels = data['eventLabels']

    # Compact cross-everything search index (all URLs relative to out/)
    records = []
    for m in data['models']:
        base_zh = BASE_SPECIES_NAMES.get(m['baseSpecies'], '')
        records.append(dict(t='species', tl='种族', id=m['id'], n=m['name'],
                            s=f'{m["group"]} {base_zh}'.strip(),
                            u=f'wiki/species/{m["id"]}.html', i=m['thumb'] or ''))
    for f in data['faces']:
        records.append(dict(t='expression', tl='表情', id=f['id'], n=f['label'],
                            s=f'{f["familyLabel"]} {f["situationLabel"]} {f["code"]}'.strip(),
                            u=f'wiki/expression/{f["id"]}.html', i=f['thumb'] or ''))
    for c in data['clips']:
        records.append(dict(t='motion', tl='动作', id=c['id'], n=c['title'],
                            s=f'{c["familyLabel"]} {c["tierLabel"]}',
                            u=f'wiki/motion/{c["slug"]}.html', i=''))
    for p in data['performances']:
        f_thumb = ''
        for fid in p.get('faces', ()):
            f = data['facesById'].get(fid)
            if f and f.get('thumb'):
                f_thumb = f['thumb']
                break
        if not f_thumb:
            m = data['modelsById'].get(p['defaultModel'])
            f_thumb = (m['thumb'] if m else '') or ''
        records.append(dict(t='performance', tl='演出', id=p['id'], n=p['title'],
                            s=f'{len(p["steps"])}步 · {len(p["variants"])}形态 {p["momentId"]}'.strip(),
                            u=f'wiki/performance/{p["slug"]}.html', i=f_thumb))
    for it in data['items']:
        records.append(dict(t='item', tl='物品', id=it['id'], n=it['title'],
                            s=f'{it["libCategoryLabel"]} · {it["visual"]}',
                            u=f'wiki/item/{it["id"]}.html', i=it['image'] or ''))
    for s in data['scenarios']:
        thumb = s['demo']['thumb'] if (s['demo'] and s['demo'].get('thumb')) else ''
        tag = '录像' if (s['demo'] and s['demo'].get('video')) else '场景'
        num_part = f'{s["number"]} ' if s['number'] and s['number'] not in s['label'] else ''
        records.append(dict(t='scene', tl=tag, id=s['id'], n=s['label'],
                            s=f'{num_part}{s["fieldTitle"]} · {s["watch"][:42]}'.strip(),
                            u=f'wiki/scene/{s["id"]}.html', i=thumb))
    for t in data['topics']:
        if t['sceneId']:
            continue  # Already searchable via its scene page
        cat_label = data['wikiCatById'].get(t['category'], {}).get('short', '专项归档')
        records.append(dict(t='topic', tl=t['commandLabel'], id=t['id'], n=t['title'],
                            s=f'{cat_label} · {t["date"]}', u=t['url'], i=t['thumb'] or ''))
    for ev, cnt in data['soundEvents'].most_common():
        zh = event_labels.get(ev, ev)
        records.append(dict(t='event', tl='语音情境', id=ev, n=zh, s=f'{cnt} 条语音',
                            u=f'wiki/sounds/index.html?event={quote(ev)}', i=''))

    (data_dir / 'search.json').write_text(
        json.dumps(records, ensure_ascii=False, separators=(',', ':')) + '\n', encoding='utf-8')

    # Partitioned sound files per species (lazy-loaded on sounds page)
    meta = dict(
        total=data['soundTotal'],
        species=[dict(id=sp, name=BASE_SPECIES_NAMES.get(sp, sp), count=len(rows), file=f'sounds-{sp}.json')
                 for sp, rows in sorted(data['soundsBySpecies'].items())],
        ages=AGE_LABELS,
        eventLabels={ev: event_labels.get(ev, ev) for ev in data['soundEvents']},
    )
    (data_dir / 'sounds-meta.json').write_text(
        json.dumps(meta, ensure_ascii=False, separators=(',', ':')) + '\n', encoding='utf-8')
    for sp, rows in data['soundsBySpecies'].items():
        (data_dir / f'sounds-{sp}.json').write_text(
            json.dumps(rows, ensure_ascii=False, separators=(',', ':')) + '\n', encoding='utf-8')

    # Lazy-loaded per-species overflow index (keeps species HTML light while keeping every link valid & searchable)
    for m in data['models']:
        m_clips = [data['clipsById'][cid] for cid in m['clips'] if cid in data['clipsById']]
        m_faces = [data['facesById'][fid] for fid in m['faces'] if fid in data['facesById']]
        m_scns = sorted([data['scenariosById'][sid] for sid in m['scenes'] if sid in data['scenariosById']],
                        key=lambda s: (0 if (s['demo'] and s['demo'].get('video')) else 1, s['label']))
        payload = dict(
            motions=[dict(
                id=c['id'], n=c['title'], u=f'wiki/motion/{c["slug"]}.html',
                f=c['family'], fl=c['familyLabel'], tl=c['tierLabel'],
                d=c['duration'], lp=c['loop'], mc=len(c['models']),
            ) for c in m_clips],
            faces=[dict(
                id=f['id'], n=f['label'], u=f'wiki/expression/{f["id"]}.html',
                i=f['thumb'] or '', f=f['family'], fl=f['familyLabel'],
                r=f['rung'], ab=bool(f['bFrameId']), sit=f['situationLabel'],
            ) for f in m_faces],
            scenes=[dict(
                id=s['id'], n=s['label'], u=f'wiki/scene/{s["id"]}.html',
                ft=s['fieldTitle'], w=(s['watch'][:58] + '…') if len(s['watch']) > 60 else s['watch'],
                v=bool(s['demo'] and s['demo'].get('video')),
                i=(s['demo']['thumb'] if (s['demo'] and s['demo'].get('thumb')) else ''),
                mc=len(s['models']), ic=len(s['items']),
            ) for s in m_scns],
        )
        (species_dir / f'{m["id"]}.json').write_text(
            json.dumps(payload, ensure_ascii=False, separators=(',', ':')) + '\n', encoding='utf-8')

    # Lazy-loaded archive index (paginates all ~400 topics smoothly on desktop and phone)
    archive_rows = [dict(
        id=t['id'], n=t['title'], u=t['url'], i=t['thumb'] or '',
        c=t['category'], cl=data['wikiCatById'].get(t['category'], {}).get('short', '专项归档'),
        cmd=t['command'], cmdl=t['commandLabel'], d=t['date'],
        vc=t['videoCount'], ic=t['imageCount'],
    ) for t in data['topics']]
    (data_dir / 'archive.json').write_text(
        json.dumps(archive_rows, ensure_ascii=False, separators=(',', ':')) + '\n', encoding='utf-8')

    # Lazy-loaded overflow scene lists for items referenced by >12 scenarios (e.g. yukkuri_nest)
    item_scenes = {}
    for it in data['items']:
        rel_scns = sorted([data['scenariosById'][sid] for sid in it['scenes'] if sid in data['scenariosById']],
                          key=lambda s: (0 if (s['demo'] and s['demo'].get('video')) else 1, s['label']))
        if len(rel_scns) > 12:
            item_scenes[it['id']] = [dict(
                id=s['id'], n=s['label'], u=f'wiki/scene/{s["id"]}.html',
                ft=s['fieldTitle'], w=(s['watch'][:58] + '…') if len(s['watch']) > 60 else s['watch'],
                v=bool(s['demo'] and s['demo'].get('video')),
                i=(s['demo']['thumb'] if (s['demo'] and s['demo'].get('thumb')) else ''),
            ) for s in rel_scns]
    (data_dir / 'item-scenes.json').write_text(
        json.dumps(item_scenes, ensure_ascii=False, separators=(',', ':')) + '\n', encoding='utf-8')


# ---------------------------------------------------------------------------
# Entry Point: Generate Everything
# ---------------------------------------------------------------------------

def build_wiki(catalog, library, entries_data, out):
    """Build all static Wiki HTML pages, shared assets, media copies, and compact search/sound JSONs."""
    out = Path(out)
    wiki_root = out / 'wiki'
    # Clean previously generated HTML subdirs so deleted items/scenes never leave stale files.
    for sub in ('cat', 'species', 'item', 'expression', 'motion', 'performance', 'scene', 'sounds', 'archive', 'assets', 'data'):
        target = wiki_root / sub
        if target.exists():
            shutil.rmtree(target)
        target.mkdir(parents=True, exist_ok=True)

    # Copy hub stylesheet and script into out/wiki/assets/ so pages are 100% self-contained & relative.
    shutil.copy2(ROOT / 'preview/hub/style.css', wiki_root / 'assets/wiki.css')
    shutil.copy2(ROOT / 'preview/hub/app.js', wiki_root / 'assets/wiki.js')

    data = build_data_model(catalog, library, entries_data, out)
    write_json_data(data, out)

    written = 0

    def emit(path, content):
        nonlocal written
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding='utf-8', newline='\n')
        written += 1

    # Home at BOTH out/index.html (depth 0) and out/wiki/index.html (depth 1)
    emit(out / 'index.html', build_home_html(data, depth=0))
    emit(wiki_root / 'index.html', build_home_html(data, depth=1))
    emit(wiki_root / 'search.html', build_search_page(data))

    # Category pages
    emit(wiki_root / 'cat/species.html', build_species_category(data))
    emit(wiki_root / 'cat/expressions.html', build_expressions_category(data))
    emit(wiki_root / 'cat/motions.html', build_motions_category(data))
    emit(wiki_root / 'cat/items.html', build_items_category(data))
    emit(wiki_root / 'cat/demos.html', build_demos_category(data))
    for cat in data['wikiCats']:
        if cat['group'] == 'gameplay':
            emit(wiki_root / f'cat/{cat["id"]}.html', build_gameplay_category(data, cat))
    emit(wiki_root / 'sounds/index.html', build_sounds_page(data))
    emit(wiki_root / 'archive/index.html', build_archive_page(data))

    # Six entity templates
    for m in data['models']:
        emit(wiki_root / f'species/{m["id"]}.html', build_species_page(m, data))
    for it in data['items']:
        emit(wiki_root / f'item/{it["id"]}.html', build_item_page(it, data))
    for f in data['faces']:
        emit(wiki_root / f'expression/{f["id"]}.html', build_expression_page(f, data))
    for c in data['clips']:
        emit(wiki_root / f'motion/{c["slug"]}.html', build_motion_page(c, data))
    for p in data['performances']:
        emit(wiki_root / f'performance/{p["slug"]}.html', build_performance_page(p, data))
    for s in data['scenarios']:
        emit(wiki_root / f'scene/{s["id"]}.html', build_scene_page(s, data))

    print(f'Built {written} Wiki HTML pages in {wiki_root} (+ {out / "index.html"}).')
    return dict(pages=written, topics=len(data['topics']), demos=len(data['demosByScene']))


# ---------------------------------------------------------------------------
# Built-in Link, HTML, JS & No-127.0.0.1 Self-Checker (`--check`)
# ---------------------------------------------------------------------------

FORBIDDEN_URL_RE = re.compile(r'(?:127\.0\.0\.1|localhost:\d+|file://|[A-Za-z]:[/\\]|/[A-Za-z]:/)', re.I)


class StrictWikiParser(HTMLParser):
    VOID = {'area', 'base', 'br', 'col', 'embed', 'hr', 'img', 'input', 'link', 'meta', 'param', 'source', 'track', 'wbr'}
    LINK_ATTRS = {'href', 'src', 'poster', 'data-embed-src', 'data-player-src', 'data-full-src', 'data-video-src'}

    def __init__(self):
        super().__init__()
        self.stack = []
        self.ids = set()
        self.links = []
        self.errors = []
        self.has_nav = False
        self.has_breadcrumbs = False
        self.has_search = False
        self._in_breadcrumbs = 0
        self.crumb_current_count = 0

    def handle_starttag(self, tag, attrs):
        attr_map = dict(attrs)
        if tag not in self.VOID:
            self.stack.append(tag)
        if 'id' in attr_map:
            ident = attr_map['id']
            if ident in self.ids:
                self.errors.append(f'duplicate id "{ident}"')
            self.ids.add(ident)
        if tag == 'nav':
            self.has_nav = True
            if 'breadcrumbs' in (attr_map.get('class') or '').split():
                self.has_breadcrumbs = True
                self._in_breadcrumbs += 1
            elif self._in_breadcrumbs:
                self._in_breadcrumbs += 1
        elif self._in_breadcrumbs and tag not in self.VOID:
            self._in_breadcrumbs += 1
        if self._in_breadcrumbs and attr_map.get('aria-current') == 'page':
            self.crumb_current_count += 1
        if tag == 'input' and attr_map.get('type') == 'search':
            self.has_search = True
        for k, v in attrs:
            if k in self.LINK_ATTRS and v is not None:
                self.links.append((tag, k, v))

    def handle_endtag(self, tag):
        if tag in self.VOID:
            return
        if self._in_breadcrumbs:
            self._in_breadcrumbs -= 1
        if not self.stack:
            self.errors.append(f'unexpected closing </{tag}>')
            return
        top = self.stack.pop()
        if top != tag:
            self.errors.append(f'mismatched </{tag}> (expected </{top}>)')


def _check_json_rel_targets(rows, label, out, errors):
    for row in rows:
        for field in ('u', 'i'):
            v = row.get(field) or ''
            if not v:
                continue
            if v.startswith('/') or FORBIDDEN_URL_RE.search(v):
                errors.append(f'{label}: non-relative {field}="{v}"')
                continue
            target = (out / unquote(urlsplit(v).path)).resolve()
            if not target.is_file():
                errors.append(f'{label}: broken target {field}="{v}"')


def check_wiki(out, node='node'):
    """Verify every generated Wiki HTML page, relative link, JS file and JSON payload."""
    out = Path(out).resolve()
    errors = []

    html_files = []
    home = out / 'index.html'
    if home.is_file():
        html_files.append(home)
    else:
        errors.append(f'missing home page: {home}')

    wiki_dir = out / 'wiki'
    if wiki_dir.is_dir():
        # Bounded traversal only inside our own generated `out/wiki/` directory (never `.local/` broadly!)
        for sub in [wiki_dir] + [wiki_dir / d for d in ('cat', 'species', 'item', 'expression', 'motion', 'performance', 'scene', 'sounds', 'archive')]:
            if sub.is_dir():
                html_files.extend(sorted(sub.glob('*.html')))
    else:
        errors.append(f'missing wiki directory: {wiki_dir}')

    link_count = 0
    ids_by_page = {}
    anchors_to_check = []
    for page in html_files:
        rel_page = page.relative_to(out).as_posix()
        text = page.read_text(encoding='utf-8')
        if m := FORBIDDEN_URL_RE.search(text):
            errors.append(f'{rel_page}: forbidden host/path pattern "{m.group(0)}"')
        parser = StrictWikiParser()
        parser.feed(text)
        parser.close()
        ids_by_page[page.resolve()] = parser.ids
        if parser.stack:
            errors.append(f'{rel_page}: unclosed tags {parser.stack}')
        for err in parser.errors:
            errors.append(f'{rel_page}: {err}')
        if not parser.has_nav or not parser.has_breadcrumbs or not parser.has_search:
            errors.append(f'{rel_page}: missing required chrome (nav={parser.has_nav}, breadcrumbs={parser.has_breadcrumbs}, search={parser.has_search})')
        if parser.crumb_current_count > 1:
            errors.append(f'{rel_page}: multiple aria-current="page" entries ({parser.crumb_current_count}) inside breadcrumbs')
        if 'wiki-sidebar' in parser.ids:
            missing_drawer = {'sidebar-toggle', 'sidebar-close', 'sidebar-backdrop'} - parser.ids
            if missing_drawer:
                errors.append(f'{rel_page}: missing mobile drawer controls {sorted(missing_drawer)}')
        if page == home:
            missing_ids = {'filters', 'catalog', 'status'} - parser.ids
            if missing_ids:
                errors.append(f'{rel_page}: missing required home IDs {sorted(missing_ids)}')

        for tag, attr, raw in parser.links:
            val = raw.strip()
            if not val:
                continue
            if val.startswith('#'):
                frag = unquote(val[1:])
                if frag:
                    anchors_to_check.append((rel_page, val, page.resolve(), frag))
                continue
            link_count += 1
            if FORBIDDEN_URL_RE.search(val):
                errors.append(f'{rel_page}: forbidden link {attr}="{val}"')
                continue
            if re.match(r'^[a-zA-Z][a-zA-Z0-9+.-]*:', val):
                errors.append(f'{rel_page}: non-relative URI {attr}="{val}"')
                continue
            if val.startswith('/'):
                errors.append(f'{rel_page}: root-absolute link {attr}="{val}" (must be relative)')
                continue
            split = urlsplit(val)
            path_part = unquote(split.path)
            if not path_part:
                continue
            target = (page.parent / path_part).resolve()
            if not target.is_file():
                errors.append(f'{rel_page}: broken relative link {attr}="{val}" -> {target}')
            elif split.fragment:
                anchors_to_check.append((rel_page, val, target, unquote(split.fragment)))

    for rel_page, raw_href, target, frag in anchors_to_check:
        if target in ids_by_page and frag not in ids_by_page[target]:
            errors.append(f'{rel_page}: broken anchor href="{raw_href}" (missing id="{frag}" in {target.relative_to(out).as_posix()})')

    # Check generated JSON files in out/wiki/data/ and out/wiki/data/species/
    data_dir = wiki_dir / 'data'
    if data_dir.is_dir():
        for jf in sorted(data_dir.glob('*.json')):
            raw = jf.read_text(encoding='utf-8')
            if m := FORBIDDEN_URL_RE.search(raw):
                errors.append(f'wiki/data/{jf.name}: forbidden pattern "{m.group(0)}"')
            try:
                payload = json.loads(raw)
            except ValueError as exc:
                errors.append(f'wiki/data/{jf.name}: invalid JSON ({exc})')
                continue
            if jf.name in ('search.json', 'archive.json'):
                _check_json_rel_targets(payload, f'wiki/data/{jf.name}', out, errors)
            elif jf.name == 'item-scenes.json' and isinstance(payload, dict):
                for iid, rows in payload.items():
                    _check_json_rel_targets(rows, f'wiki/data/item-scenes.json[{iid}]', out, errors)
        sp_dir = data_dir / 'species'
        if sp_dir.is_dir():
            for jf in sorted(sp_dir.glob('*.json')):
                raw = jf.read_text(encoding='utf-8')
                if m := FORBIDDEN_URL_RE.search(raw):
                    errors.append(f'wiki/data/species/{jf.name}: forbidden pattern "{m.group(0)}"')
                try:
                    payload = json.loads(raw)
                except ValueError as exc:
                    errors.append(f'wiki/data/species/{jf.name}: invalid JSON ({exc})')
                    continue
                for sec in ('motions', 'faces', 'scenes'):
                    _check_json_rel_targets(payload.get(sec, ()), f'wiki/data/species/{jf.name}:{sec}', out, errors)

    # Check JS syntax (node --check) and forbidden patterns in hub/wiki JS & CSS
    js_files = [
        ROOT / 'preview/hub/app.js',
        wiki_dir / 'assets/wiki.js',
        ROOT / 'preview/review/player.js',
        ROOT / 'preview/review/entries.js',
    ]
    for jf in js_files:
        if not jf.is_file():
            errors.append(f'missing JS file: {jf}')
            continue
        txt = jf.read_text(encoding='utf-8')
        if m := FORBIDDEN_URL_RE.search(txt):
            errors.append(f'{jf.name}: forbidden pattern "{m.group(0)}"')
        res = subprocess.run([node, '--check', str(jf)], capture_output=True, text=True)
        if res.returncode != 0:
            errors.append(f'{jf.name}: JS syntax error: {res.stderr.strip()}')

    css_file = wiki_dir / 'assets/wiki.css'
    if css_file.is_file():
        if m := FORBIDDEN_URL_RE.search(css_file.read_text(encoding='utf-8')):
            errors.append(f'wiki.css: forbidden pattern "{m.group(0)}"')
    else:
        errors.append(f'missing CSS file: {css_file}')

    # Check library.json zero-unclassified items & scenarios
    lib_file = out / 'library.json'
    if lib_file.is_file():
        lib_data = read_json(lib_file)
        unclassified = [e['id'] for e in lib_data.get('entries', []) if e.get('category') == 'other']
        if unclassified:
            errors.append(f'library.json: {len(unclassified)} unclassified entries ({unclassified[:5]})')

    summary = f'Checked {len(html_files)} HTML pages, {link_count} relative links, {len(js_files)} JS files.'
    return errors, summary


def main():
    ap = argparse.ArgumentParser(description='Verify or inspect generated Wiki preview workbench pages.')
    ap.add_argument('--check', action='store_true',
                    help='read-only check: parse HTML/JS/JSON, resolve every relative link, forbid 127.0.0.1/absolute paths')
    ap.add_argument('--out', help='previews directory (default: MCYUKKURI_PREVIEWS or .local/previews)')
    ap.add_argument('--node', default='node')
    args = ap.parse_args()
    default_out = Path(os.environ.get('MCYUKKURI_PREVIEWS', ROOT / '.local/previews')).resolve()
    out = Path(args.out).resolve() if args.out else default_out
    if not (out / 'wiki').is_dir() and not args.out:
        shared = shared_previews_dir()
        if (shared / 'wiki').is_dir():
            out = shared
    if args.check:
        errors, summary = check_wiki(out, node=args.node)
        print(summary)
        for err in errors[:50]:
            print(f'ERROR: {err}', file=sys.stderr)
        if len(errors) > 50:
            print(f'... and {len(errors) - 50} more errors.', file=sys.stderr)
        sys.exit(1 if errors else 0)
    ap.print_help()


if __name__ == '__main__':
    main()
