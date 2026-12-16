"""The expression / motion / performance part of the wiki, rendered from the asset index (`asset_index.py`): the category pages,
the entity pages, the cards the rest of the wiki embeds, the index entry page and the artist worklists.

Every label comes from the names beside their definitions (`asset_index.names()`) through the index; an internal id is shown only as small grey
secondary text (`class="aid"`) or inside <code>, which is what `asset_index.py --check --pages` holds the generated pages to.
The page shell (`render_page`, navigation, home) stays in `build_wiki_pages.py`.
"""
from collections import defaultdict
import html
import re

E = html.escape


def W():
    import build_wiki_pages
    return build_wiki_pages


def slugify(value):
    return re.sub(r'[^a-zA-Z0-9._-]+', '_', str(value)).strip('_') or 'item'


def href(url):
    return E(url, quote=True)


def aid(ident):
    return f'<small class="aid">{E(str(ident))}</small>'


def cat_label(data, cid):
    """The wiki category's own label (preview/hub/categories.json), so breadcrumbs and back links match the navigation."""
    return data['wikiCatById'][cid]['label']


def vname(ix, kind, ident):
    rec = ix['vocab'].get(kind, {}).get(ident)
    return rec['name'] if rec else ident


def vdesc(ix, kind, ident):
    rec = ix['vocab'].get(kind, {}).get(ident)
    return rec['desc'] if rec else ''


def secs(value):
    return f'{value:g} 秒' if value is not None else '—'


# ---- view records (the shape the rest of the wiki reads) ----------------------------------------------------------------------

PERF_CATEGORY_RULES = [
    ('body', re.compile(r'wound|scratch|mold|hurt|pain|dying|dead|remains|cold|freeze|stiff|shiver|seize|non_yukkuri|hat_jostle|hat_slip|hatless|pin_|fright|leak|vomit|sneeze|weak|frail|sanction|flick', re.I)),
    ('family', re.compile(r'birth|labor|sukkiri|pair|court|rapem|child|baby|newborn|feed_child|first_toilet|swaddle|sever|indep|mourn|family|kin|parent|stem|call_child', re.I)),
    ('life', re.compile(r'eat|meal|food|drink|sleep|wake|sunbathe|juice|soak|toilet|wash|clean|rub|nuzzle|groom|rest|idle|yawn|drool|content', re.I)),
    ('ecology', re.compile(r'rain|thunder|water|boat|hat_climb|hat_pull|hat_over|paddle|shore|swim|drown|wet|house_|nest_|forage|dig|shelter|predator|sumo|migrate|den|bark|branch', re.I)),
    ('human', re.compile(r'pet|owner|shop|badge|exam|park|play|toy|doll|slide|trampoline|pool|tunnel|window|leash|lead|street|bin|bench|rule|confess|lie|hide|scold|praise|boast', re.I)),
]


def show_id(ix, sid):
    """The view id of a showcase: its own id, or prefixed when a row has the same id (it plays that row with captions)."""
    return ('show-' if sid in ix['rows'] else '') + sid


def records(ix, models_by_id, entries_by_id):
    """faces, clips, performances as lists of view dicts (index record + the fields the shell reads), and the by-id maps."""
    from build_player_entries import moment_entry_id
    for f in ix['forms']:
        f['name'] = models_by_id[f['id']]['name']      # the wiki's display name of the form (species pages)
    faces = []
    for fid, r in ix['faces'].items():
        faces.append(dict(r, id=fid, label=r['name'], meaning=r['desc'], code_sites=r['code'], code='',
                          familyLabel=vname(ix, 'family', r['family']), situationLabel=vname(ix, 'situation', r['situation']) if r['situation'] else '',
                          kindLabel=vname(ix, 'face_kind', r['kind']), thumb=(r['image'] or {}).get('src'),
                          bFrameId=r['frames'][1] if len(r['frames']) > 1 else None, bThumb=(r.get('image_b') or {}).get('src'),
                          performances=list(r['rows']), models=r['forms']))
    clips = []
    for cid, r in ix['clips'].items():
        clips.append(dict(r, id=cid, slug=slugify(cid), title=r['name'], familyLabel=vname(ix, 'motion_family', r['family']),
                          tierLabel=vname(ix, 'motion_tier', r['tier']), models=r['forms'], duration=r['seconds'] or 0,
                          performances=list(r['rows']), topics=[]))
    perfs = []
    for rid, r in ix['rows'].items():
        direct = [f for f, s in r['play'].items() if s == 'direct']
        entry = moment_entry_id(rid)
        text = ' '.join([rid, *[k['key'] for k in r['keys']], *r['clips']])
        perfs.append(dict(r, id=rid, slug=slugify(rid), title=r['name'], featured=False, momentId=rid, entry=entry,
                          variants=direct, defaultModel='reimu' if 'reimu' in direct else (direct[0] if direct else 'reimu'),
                          duration=r['seconds'], partner=None, mapTables=sorted({k['table'] for k in r['keys']}),
                          gameplayCategory=next((c for c, rx in PERF_CATEGORY_RULES if rx.search(text)), 'motions'),
                          playable=entry in entries_by_id))
    for sid, s in ix['showcases'].items():
        text = ' '.join([sid, s['row'] or '', *s['clips']])
        perfs.append(dict(s, id=show_id(ix, sid), slug=slugify(show_id(ix, sid)), title=s['name'], featured=True, momentId=s['row'] or '', entry=sid,
                          kind='showcase', variants=s['models'], defaultModel=s['models'][0] if s['models'] else 'reimu',
                          duration=s['seconds'], steps=s['steps'], mapTables=[], loop=s['loop'],
                          gameplayCategory=next((c for c, rx in PERF_CATEGORY_RULES if rx.search(text)), 'motions'),
                          playable=sid in entries_by_id))
    for p in perfs:
        p['steps'] = [dict(st, clipTitle=ix['clips'].get(st['clip'], {}).get('name', '')) for st in p['steps']]
        for vid in p['variants']:
            if vid in models_by_id and (p['featured'] or len(p['variants']) <= 8):
                models_by_id[vid]['performances'].append(p['id'])
    return faces, clips, perfs


# ---- small pieces ----------------------------------------------------------------------------------------------------------------

def face_img(f, to_out, cls='face-thumb', b=False):
    src = f.get('bThumb') if b else f.get('thumb')
    return (f'<img loading="lazy" class="{cls}" src="{href(to_out + src)}" alt="{E(f["label"])}">' if src
            else '<div class="img-placeholder">未出图</div>')


def face_chip(f, to_out, to_wiki, note=''):
    return (f'<a class="tl-chip ai-face fam-{E(f["family"] or "neutral")}" href="{href(to_wiki + "expression/" + f["id"] + ".html")}">'
            f'{face_img(f, to_out)}<strong>{E(f["label"])}</strong>{aid(f["id"])}'
            + (f'<small>{note}</small>' if note else '') + '</a>')


def clip_strip(c, to_out, cls='ai-strip'):
    if c and c.get('image'):
        return f'<img loading="lazy" class="{cls}" src="{href(to_out + c["image"]["src"])}" alt="{E(c["title"])}">'
    return '<div class="img-placeholder">未出图</div>'


def form_pills(data, ids, to_out, to_wiki):
    out = []
    for mid in ids:
        m = data['modelsById'].get(mid)
        if not m:
            continue
        out.append(f'<a class="avatar-pill" href="{href(to_wiki + "species/" + mid + ".html")}">'
                   + (f'<img loading="lazy" src="{href(to_out + m["thumb"])}" alt="{E(m["name"])}">' if m['thumb'] else '')
                   + f'<span>{E(m["name"])}</span></a>')
    return '<div class="avatar-strip">' + ''.join(out) + '</div>'


def code_table(sites, label_kind=True):
    """file:line sites grouped by file."""
    if not sites:
        return '<p class="muted-note">代码里没有直接写到它。</p>'
    kinds = dict(call='反应调用', provider='提供脸', compare='比较或集合', table='表格', other='其他', enum='枚举引用', literal='字符串', behavior='同名行为编号')
    by_file = defaultdict(list)
    for s in sites:
        by_file[s[0]].append(s)
    rows = []
    for file, items in sorted(by_file.items()):
        lines = '、'.join(f'{s[1]}' + (f'（{kinds.get(s[2], s[2])}）' if label_kind and len(s) > 2 else '') for s in items)
        rows.append(f'<tr><td><code>{E(file.removeprefix("src/main/java/io/github/longshou/mcyukkuri/"))}</code></td><td>{len(items)}</td><td>{E(lines)}</td></tr>')
    return ('<div class="table-wrap"><table class="wiki-table"><thead><tr><th>文件</th><th>处数</th><th>行号</th></tr></thead><tbody>'
            + ''.join(rows) + '</tbody></table></div>')


def scenes_block(data, sids, to_out, to_wiki):
    scns = [data['scenariosById'][s] for s in sids if s in data['scenariosById']]
    if not scns:
        return ''
    return (f'<section class="wiki-section"><h2>试玩场景 <span class="sec-count">{len(scns)}</span></h2>'
            '<p class="muted-note">场景的冒烟期望或说明在日志字段里写到了它。</p>'
            '<div class="card-grid">' + ''.join(W().scene_card(s, to_out, to_wiki) for s in scns) + '</div></section>')


def section(title, count, body, sid=None, sub=''):
    ident = f' id="{E(sid)}"' if sid else ''
    return (f'<section class="wiki-section"{ident}><div class="sec-head"><h2>{E(title)} <span class="sec-count">{count}</span></h2>'
            + (f'<span class="sec-sub">{sub}</span>' if sub else '') + f'</div>{body}</section>')


# ---- cards (also embedded by the shell) -----------------------------------------------------------------------------------------

def face_card(f, to_out, to_wiki, compact=False):
    badges = []
    if f['bFrameId']:
        badges.append('<span class="tag tag-ab">双帧</span>')
    if f['situationLabel']:
        badges.append(f'<span class="tag tag-sit">{E(f["situationLabel"])}</span>')
    sub = f'{len(f["rows"])} 演出 · {len(f["clips"])} 片段 · {len(f["code_sites"])} 代码处'
    ftxt = f'{f["id"]} {f["label"]} {f["familyLabel"]} {f["situationLabel"]} {f["meaning"]}'.lower()
    cls = 'vcard vcard-face vcard-compact' if compact else 'vcard vcard-face'
    return (
        f'<a class="{cls} fam-{E(f["family"] or "neutral")}" href="{href(to_wiki + "expression/" + f["id"] + ".html")}" '
        f'data-filter-text="{href(ftxt)}" data-family="{href(f["family"] or "")}" data-kind="{href(f["kind"])}" '
        f'data-situation="{href(f["situation"] or "none")}">'
        f'<div class="vcard-media ai-face-media">{face_img(f, to_out)}</div>'
        f'<div class="vcard-body"><strong>{E(f["label"])}</strong>{aid(f["id"])}'
        + ('' if compact else f'<small>{E(sub)}</small>')
        + (f'<div class="tag-row">{"".join(badges)}</div>' if badges else '')
        + '</div></a>'
    )


def motion_card(c, to_wiki, to_out=None):
    to_out = to_out if to_out is not None else to_wiki.replace('wiki/', '', 1) if to_wiki.endswith('wiki/') else '../' + to_wiki
    ftxt = f'{c["title"]} {c["id"]} {c["familyLabel"]} {c["tierLabel"]} {c["desc"]}'.lower()
    return (
        f'<a class="vcard ai-clip-card" href="{href(to_wiki + "motion/" + c["slug"] + ".html")}" '
        f'data-filter-text="{href(ftxt)}" data-family="{href(c["family"])}" data-tier="{href(c["tier"])}" '
        f'data-tags="{href(" ".join(c["requires"]) or "none")}">'
        f'<div class="vcard-media ai-strip-media">{clip_strip(c, to_out)}</div>'
        f'<div class="vcard-body"><strong>{E(c["title"])}</strong>{aid(c["id"])}'
        f'<small>{E(secs(c["seconds"]))}{" · 循环" if c["loop"] else ""} · {len(c["forms"])} 形态 · {len(c["rows"])} 演出</small>'
        f'<div class="tag-row"><span class="tag">{E(c["familyLabel"])}</span><span class="tag tag-soft">{E(c["tierLabel"])}</span></div>'
        '</div></a>'
    )


def perf_card(p, data, to_out, to_wiki):
    first = data['clipsById'].get(p['steps'][0]['clip']) if p['steps'] else None
    tags = []
    if p['featured']:
        tags.append('<span class="tag tag-accent">放映室组合</span>')
    else:
        tags.append(f'<span class="tag tag-soft">{E(data["assetIndex"]["vocab"]["row_kind"][p["kind"]]["name"])}</span>')
    if p.get('loop'):
        tags.append('<span class="tag">循环</span>')
    faces = []
    for fid in list(dict.fromkeys(f for s in p['steps'] for _, f in s['faces']))[:4]:
        f = data['facesById'].get(fid)
        if f and f['thumb']:
            faces.append(f'<img loading="lazy" src="{href(to_out + f["thumb"])}" alt="{E(f["label"])}" title="{E(f["label"])}">')
    ftxt = f'{p["title"]} {p["id"]} {" ".join(p["clips"])} {" ".join(p.get("faces", []))}'.lower()
    return (
        f'<a class="vcard vcard-perf ai-row-card" href="{href(to_wiki + "performance/" + p["slug"] + ".html")}" '
        f'data-filter-text="{href(ftxt)}" data-map="{href(" ".join(p["mapTables"]) or p["kind"])}" data-kind="{href(p["kind"])}">'
        f'<div class="vcard-media ai-row-media">{clip_strip(first, to_out, "ai-strip ai-strip-first")}</div>'
        f'<div class="vcard-body"><strong>{E(p["title"])}</strong>{aid(p["id"])}'
        f'<small>{len(p["steps"])} 步 · {E(secs(p["duration"]))}</small>'
        + (f'<div class="ai-face-row">{"".join(faces)}</div>' if faces else '')
        + f'<div class="tag-row">{"".join(tags)}</div></div></a>'
    )


# ---- categories ------------------------------------------------------------------------------------------------------------------

def index_links(to_wiki):
    return (f'<div class="jump-pills"><a href="{href(to_wiki + "cat/asset-index.html")}">素材关系目录（总览与规则）</a>'
            f'<a href="{href(to_wiki + "cat/asset-worklists.html")}">美术待办清单</a></div>')


def build_expressions_category(data):
    to_out, to_wiki, _ = W().prefix_for(2)
    ix = data['assetIndex']
    fams = [k for k in ix['vocab']['family'] if any(f['family'] == k for f in data['faces'])]
    fam_buttons = ''.join(f'<button type="button" class="filter-btn" data-fk="family" data-fv="{E(k)}">{E(vname(ix, "family", k))}</button>' for k in fams)
    sits = sorted({f['situation'] for f in data['faces'] if f['situation']})
    sit_buttons = ''.join(f'<button type="button" class="filter-btn" data-fk="situation" data-fv="{E(k)}">{E(vname(ix, "situation", k))}</button>' for k in sits)
    filter_bar = (
        '<div class="filter-bar" data-filter-target=".vcard-face">'
        '<input type="search" class="local-search" placeholder="筛选表情名、编号、描述…">'
        '<button type="button" class="filter-btn on" data-fk="family" data-fv="">全部情绪族</button>' + fam_buttons
        + '<span class="filter-count"></span></div>'
        '<div class="filter-bar filter-bar-sub" data-filter-target=".vcard-face">'
        '<button type="button" class="filter-btn on" data-fk="situation" data-fv="">全部情境</button>'
        '<button type="button" class="filter-btn" data-fk="situation" data-fv="none">任何身体</button>' + sit_buttons + '</div>'
    )
    sections = []
    for k in fams:
        rows = sorted([f for f in data['faces'] if f['family'] == k], key=lambda x: (-(x['rung'] or 0), x['label']))
        sections.append(section(vname(ix, 'family', k), len(rows),
                                '<div class="card-grid card-grid-faces">' + ''.join(face_card(f, to_out, to_wiki) for f in rows) + '</div>',
                                sid='fam-' + k, sub=E(vdesc(ix, 'family', k))))
    use = defaultdict(int)
    for r in ix['rows'].values():
        for s in r['steps']:
            if s['emote']:
                use[s['emote']] += 1
    emotes = ''.join(
        f'<div class="emote-card"><img loading="lazy" class="pixel-art" src="{href(to_out + em["image"])}" alt="{E(vname(ix, "cue", em["id"]))}">'
        f'<div><strong>{E(vname(ix, "cue", em["id"]))}</strong>{aid(em["id"])}<small>{E(vdesc(ix, "cue", em["id"]))} · {use[em["id"]]} 演出行</small></div></div>'
        for em in data['emotes'])
    body = (
        f'<div class="cat-header"><h1>{E(cat_label(data, "expressions"))}</h1><p>按情绪族分组，族内从开心到难过排列。每张图都用同一个渲染器、同一机位、同一参考形态（灵梦）画出；'
        '点进去看它被哪些演出行、动作片段、代码位置和试玩场景用到。</p>' + index_links(to_wiki) + '</div>'
        + filter_bar + ''.join(sections)
        + section('提示符号', len(data['emotes']), f'<div class="emote-grid">{emotes}</div>', sid='cues', sub='演出步骤里头顶出现的符号')
    )
    return W().render_page(data, title=cat_label(data, 'expressions'), depth=2, active_cat='expressions',
                           breadcrumbs=[(cat_label(data, 'expressions'), None)], body=body)


def build_motions_category(data):
    to_out, to_wiki, _ = W().prefix_for(2)
    ix = data['assetIndex']
    clips = data['clips']
    fams = [k for k in ix['vocab']['motion_family'] if any(c['family'] == k for c in clips)]
    tiers = [k for k in ix['vocab']['motion_tier'] if any(c['tier'] == k for c in clips)]
    clip_filter = (
        '<div class="filter-bar" data-filter-target="#sec-clips .ai-clip-card">'
        '<input type="search" class="local-search" placeholder="筛选动作名、编号、描述…">'
        '<button type="button" class="filter-btn on" data-fk="family" data-fv="">全部动作族</button>'
        + ''.join(f'<button type="button" class="filter-btn" data-fk="family" data-fv="{E(k)}">{E(vname(ix, "motion_family", k))}</button>' for k in fams)
        + '<span class="filter-count"></span></div>'
        '<div class="filter-bar filter-bar-sub" data-filter-target="#sec-clips .ai-clip-card">'
        '<button type="button" class="filter-btn on" data-fk="tier" data-fv="">全部分级</button>'
        + ''.join(f'<button type="button" class="filter-btn" data-fk="tier" data-fv="{E(k)}">{E(vname(ix, "motion_tier", k))}</button>' for k in tiers)
        + '<button type="button" class="filter-btn on" data-fk="tags" data-fv="">全部能力</button>'
        + ''.join(f'<button type="button" class="filter-btn" data-fk="tags" data-fv="{E(k)}">{E(vname(ix, "tag", k))}</button>'
                  for k in ix['vocab']['tag'] if any(k in c['requires'] for c in clips))
        + '</div>'
    )
    clip_secs = []
    for k in fams:
        group = sorted([c for c in clips if c['family'] == k], key=lambda c: (list(ix['vocab']['motion_tier']).index(c['tier']), c['title']))
        clip_secs.append(f'<h3 class="field-subhead" id="mf-{E(k)}">{E(vname(ix, "motion_family", k))}（{len(group)}）'
                         f'<span class="muted"> {E(vdesc(ix, "motion_family", k))}</span></h3>'
                         '<div class="card-grid ai-clip-grid">' + ''.join(motion_card(c, to_wiki, to_out) for c in group) + '</div>')
    rows = [p for p in data['performances'] if not p['featured']]
    kinds = [k for k in ix['vocab']['row_kind'] if any(p['kind'] == k for p in rows)]
    row_filter = (
        '<div class="filter-bar" data-filter-target="#sec-rows .ai-row-card">'
        '<input type="search" class="local-search" placeholder="筛选演出名、编号、动作、表情…">'
        '<button type="button" class="filter-btn on" data-fk="kind" data-fv="">全部类别</button>'
        + ''.join(f'<button type="button" class="filter-btn" data-fk="kind" data-fv="{E(k)}">{E(vname(ix, "row_kind", k))}</button>' for k in kinds)
        + '<span class="filter-count"></span></div>'
    )
    row_secs = []
    for k in kinds:
        group = sorted([p for p in rows if p['kind'] == k], key=lambda p: p['title'])
        row_secs.append(f'<h3 class="field-subhead">{E(vname(ix, "row_kind", k))}（{len(group)}）<span class="muted"> {E(vdesc(ix, "row_kind", k))}</span></h3>'
                        '<div class="card-grid">' + ''.join(perf_card(p, data, to_out, to_wiki) for p in group) + '</div>')
    entries = ''.join(
        f'<tr><td><strong>{E(e["name"])}</strong>{aid(sid)}</td><td>{E(vname(ix, "family", e["family"]))}</td><td>{E(e["desc"])}</td><td>'
        + '<br>'.join(row_link(ix, r['row'], to_wiki, r.get('when')) for r in e['rows']) + f'</td><td>{len(e["code"])}</td></tr>'
        for sid, e in ix['entries'].items())
    shows = [p for p in data['performances'] if p['featured']]
    body = (
        f'<div class="cat-header"><h1>{E(cat_label(data, "motions"))}</h1><p>动作片段是原子：一段身体动作，每段用同一机位画四个关键帧。演出行把片段、节奏、表情时间线和提示排成步骤；'
        '演出入口是代码按事实选行的语义编号。点进任意条目看双向关系和可直接播放的形态。</p>' + index_links(to_wiki)
        + f'<div class="jump-pills"><a href="#sec-clips">动作片段（{len(clips)}）</a><a href="#sec-rows">演出行（{len(rows)}）</a>'
          f'<a href="#sec-entries">演出入口（{len(ix["entries"])}）</a><a href="#sec-shows">放映室组合（{len(shows)}）</a></div></div>'
        + section('动作片段', len(clips), clip_filter + ''.join(clip_secs), sid='sec-clips')
        + section('演出行', len(rows), row_filter + ''.join(row_secs), sid='sec-rows')
        + section('演出入口', len(ix['entries']),
                  '<div class="table-wrap"><table class="wiki-table"><thead><tr><th>入口</th><th>情绪族</th><th>说明</th><th>按事实选到的演出行</th><th>代码处</th></tr></thead>'
                  f'<tbody>{entries}</tbody></table></div>', sid='sec-entries', sub='代码只传语义编号与事实，选行在数据里')
        + section('放映室组合', len(shows), '<div class="card-grid">' + ''.join(perf_card(p, data, to_out, to_wiki) for p in shows) + '</div>',
                  sid='sec-shows', sub='只在放映室组合播放的演示，不是游戏数据行')
    )
    return W().render_page(data, title=cat_label(data, 'motions'), depth=2, active_cat='motions',
                           breadcrumbs=[(cat_label(data, 'motions'), None)], body=body)


WHEN_LABEL = dict(stage='成长阶段', state='身体状态', band='数值档', witnessed='目击', relation='关系', capability='能力')


def row_link(ix, rid, to_wiki, when=None):
    r = ix['rows'].get(rid)
    cond = ''
    if when:
        cond = '当 ' + '、'.join(f'{WHEN_LABEL.get(k, k)}为<code>{E(str(v))}</code>' for k, v in when.items()) + '：'
    if not r:
        return cond + f'<code>{E(rid)}</code>（不存在）'
    return cond + f'<a href="{href(to_wiki + "performance/" + slugify(rid) + ".html")}">{E(r["name"])}</a>'


# ---- entity pages ----------------------------------------------------------------------------------------------------------------

def infobox(pairs):
    return '<dl class="infobox">' + ''.join(f'<dt>{E(k)}</dt><dd>{v}</dd>' for k, v in pairs if v not in (None, '')) + '</dl>'


def build_expression_page(f, data):
    to_out, to_wiki, _ = W().prefix_for(2)
    ix = data['assetIndex']
    form_note = ''
    if f['image'] and f['image']['form'] != 'reimu':
        form_note = f'<p class="muted-note">参考形态没有这张脸，图用 {E(data["modelsById"].get(f["image"]["form"], {}).get("name", f["image"]["form"]))} 画。</p>'
    if f['bFrameId']:
        ticks = f['frame_ticks'] or []
        visual = (f'<div class="ab-pair"><figure>{face_img(f, to_out, "face-hero-img")}<figcaption>第一帧'
                  + (f'（{ticks[0]} 刻）' if ticks else '') + f'</figcaption></figure>'
                  f'<figure>{face_img(f, to_out, "face-hero-img", b=True)}<figcaption>第二帧' + (f'（{ticks[1]} 刻）' if len(ticks) > 1 else '')
                  + '</figcaption></figure></div>')
    else:
        visual = f'<div class="face-single">{face_img(f, to_out, "face-hero-img")}</div>'
    first = 'reimu' if 'reimu' in f['models'] else (f['models'][0] if f['models'] else 'reimu')
    box = infobox([
        ('编号', f'<code>{E(f["id"])}</code>'),
        ('情绪族', f'<a href="{href(W().cat_href("expressions", to_wiki) + "#fam-" + (f["family"] or ""))}">{E(f["familyLabel"])}</a>'),
        ('身体情境', E(f['situationLabel']) or '任何身体'),
        ('梯子档位', f'{f["rung"]:+g}（从哭喊 −1 到开怀 +1）' if f['rung'] is not None else ''),
        ('来源', E(f['kindLabel'])),
        ('含物时', '嘴里叼着东西时换成含泪皱眉' if f['open_mouth'] else ''),
        ('可用形态', f'{len(f["models"])} / {len(data["models"])}'),
        ('保留原因', f'登记表备注 <small class="aid">{E(f["reserved"])}</small>' if f['reserved'] else ''),
    ])
    hero = (
        '<section class="entity-hero"><div class="hero-visual"><div class="visual-stage face-stage">' + visual
        + '<div class="stage-actions">'
        f'<a class="btn-primary" href="{href(to_out + "player.html?entry=model-" + first)}">在放映室的模型上换这张脸</a></div></div>{form_note}</div>'
        f'<div class="hero-info"><h1>{E(f["label"])}</h1><p class="lead">{E(f["meaning"])}</p>{box}</div></section>'
    )
    parts = [hero]
    # rows: where in each row the face appears
    used = []
    for rid in f['rows']:
        r = ix['rows'][rid]
        beats = []
        for i, s in enumerate(r['steps'], 1):
            for t, face in s['faces']:
                if face in f['frames']:
                    beats.append(f'第 {i} 步 {t:g} 秒')
        if r.get('condition_face') in f['frames']:
            beats.append('条件脸')
        used.append(f'<tr><td>{row_link(ix, rid, to_wiki)}{aid(rid)}</td><td>{E(vname(ix, "row_kind", r["kind"]))}</td><td>{E("、".join(beats))}</td></tr>')
    if used:
        parts.append(section('用到它的演出行', len(used), '<div class="table-wrap"><table class="wiki-table"><thead><tr><th>演出行</th><th>类别</th><th>出现在</th></tr></thead><tbody>'
                             + ''.join(used) + '</tbody></table></div>'))
    shows = [data['perfsById'][show_id(ix, s)] for s in f['showcases'] if show_id(ix, s) in data['perfsById']]
    if shows:
        parts.append(section('放映室组合', len(shows), '<div class="card-grid">' + ''.join(perf_card(p, data, to_out, to_wiki) for p in shows) + '</div>'))
    spans = []
    for cid in f['clips']:
        c = data['clipsById'][cid]
        at = '、'.join(f'{s["t0"]:g}–{s["t1"]:g} 秒' for s in c['faces'] if s['face'] in f['frames'])
        spans.append(f'<tr><td><a href="{href(to_wiki + "motion/" + c["slug"] + ".html")}">{E(c["title"])}</a>{aid(cid)}</td><td>{E(at)}</td></tr>')
    if spans:
        parts.append(section('自带它的动作片段', len(spans), '<div class="table-wrap"><table class="wiki-table"><thead><tr><th>动作片段</th><th>时间段</th></tr></thead><tbody>'
                             + ''.join(spans) + '</tbody></table></div>'))
    parts.append(section('代码位置', len(f['code_sites']), code_table(f['code_sites']),
                         sub='Java 直接写这张脸的地方，迁到演出数据后会减少'))
    extra = []
    if f['data']:
        extra.append('其他演出数据：' + '、'.join(f'<code>{E(d)}</code>' for d in f['data']))
    if f['dynamic']:
        extra.append('由死因拼出名字使用（遗骸）')
    for a, b in f['predator']:
        other = b if a == f['id'] else a
        o = data['facesById'].get(other)
        word = '捕食种换成' if a == f['id'] else '捕食种由此换来'
        extra.append(f'{word} ' + (f'<a href="{href(to_wiki + "expression/" + other + ".html")}">{E(o["label"])}</a>' if o else f'<code>{E(other)}</code>'))
    for p in ix['identical']:
        if f['id'] in p:
            other = p[1] if p[0] == f['id'] else p[0]
            extra.append(f'与 <a href="{href(to_wiki + "expression/" + other + ".html")}">{E(data["facesById"][other]["label"])}</a> 完全相同（待合并）')
    if extra:
        parts.append(section('其他用途', len(extra), '<ul class="clean-list">' + ''.join(f'<li>{x}</li>' for x in extra) + '</ul>'))
    parts.append(scenes_block(data, f['scenes'], to_out, to_wiki))
    if f['models']:
        parts.append(section('可用形态', len(f['models']), form_pills(data, f['models'], to_out, to_wiki)))
    same = sorted([o for o in data['faces'] if o['id'] != f['id'] and o['family'] == f['family']], key=lambda x: (-(x['rung'] or 0), x['label']))
    if same:
        parts.append(section(f'同族表情（{f["familyLabel"]}）', len(same),
                             '<div class="card-grid card-grid-faces">' + ''.join(face_card(o, to_out, to_wiki, compact=True) for o in same) + '</div>'))
    return W().render_page(data, title=f'{f["label"]}（表情）', depth=2, active_cat='expressions',
                           breadcrumbs=[(cat_label(data, 'expressions'), W().cat_href('expressions', to_wiki)),
                                        (f['familyLabel'], W().cat_href('expressions', to_wiki) + '#fam-' + (f['family'] or '')), (f['label'], None)],
                           body=''.join(parts), page_class='page-entity page-expression')


def player_stage(to_out, embed, full, poster, label, switcher=''):
    return (f'<div class="visual-stage" data-embed-src="{href(embed)}" data-auto-embed="1">{poster}'
            '<div class="stage-actions">'
            f'<button type="button" class="btn-primary" data-toggle-player="">▶ 播放{E(label)}</button>'
            f'<a class="btn-secondary" data-full-link="" href="{href(full)}">放映室全屏</a></div></div>' + switcher)


def switcher(data, ids, make, default):
    if len(ids) < 2:
        return ''
    pills = ''.join(
        f'<button type="button" class="model-pill{" on" if mid == default else ""}" data-player-src="{href(make(mid, True))}" data-full-src="{href(make(mid, False))}">'
        f'{E(data["modelsById"][mid]["name"])}</button>' for mid in ids if mid in data['modelsById'])
    return f'<div class="model-switcher"><span class="muted">切换形态：</span>{pills}</div>'


def build_motion_page(c, data):
    to_out, to_wiki, _ = W().prefix_for(2)
    ix = data['assetIndex']
    forms = c['forms']
    default = 'reimu' if 'reimu' in forms else (forms[0] if forms else None)
    if default:
        make = lambda mid, embed: to_out + f'player.html?entry=motion-{c["id"]}-{mid}&autoplay=1' + ('&embed=1' if embed else '')
        visual = player_stage(to_out, make(default, True), make(default, False), clip_strip(c, to_out, 'ai-strip ai-strip-hero'), '动作',
                              switcher(data, forms, make, default))
    else:
        visual = '<div class="visual-stage"><div class="img-placeholder">没有任何运行形态带这个片段</div></div>'
    pic_note = ''
    if c['image']:
        pic_note = f'<p class="muted-note">四个关键帧：{E(data["modelsById"].get(c["image"]["form"], {}).get("name", c["image"]["form"]))}，' + \
                   ('循环片段取 0、¼、½、¾ 处' if c['loop'] else '单次片段取开头、⅓、⅔、结尾') + '。</p>'
    base = data['clipsById'].get(c['base']) if c['base'] else None
    box = infobox([
        ('编号', f'<code>{E(c["id"])}</code>'),
        ('动作族', E(c['familyLabel'])),
        ('分级', E(c['tierLabel'])),
        ('时长', E(secs(c['seconds'])) + (' · 循环' if c['loop'] else ' · 单次')),
        ('能力要求', '<div class="tag-row">' + ''.join(f'<span class="tag tag-soft" title="{href(vdesc(ix, "tag", t))}">{E(vname(ix, "tag", t))}</span>' for t in c['requires']) + '</div>'
         if c['requires'] else '不在世界观配方里'),
        ('缺片段时回退到', f'<a href="{href(to_wiki + "motion/" + base["slug"] + ".html")}">{E(base["title"])}</a>' if base else ''),
        ('可用形态', f'{len(forms)} / {len(data["models"])}'),
        ('尚未接入', f'配方备注 <small class="aid">{E(c["library_only"])}</small>' if c['library_only'] else ''),
    ])
    hero = (f'<section class="entity-hero"><div class="hero-visual">{visual}{pic_note}</div>'
            f'<div class="hero-info"><h1>{E(c["title"])}</h1><p class="lead">{E(c["desc"])}</p>{box}</div></section>')
    parts = [hero]
    if c['faces']:
        chips = []
        for s in c['faces']:
            f = data['facesById'].get(s['face'])
            note = f'{s["t0"]:g}–{s["t1"]:g} 秒'
            chips.append(face_chip(f, to_out, to_wiki, E(note)) if f else f'<span class="tl-chip"><code>{E(s["face"])}</code><small>{E(note)}（不存在）</small></span>')
        parts.append(section('片段自带的表情时间线', len(c['faces']), '<div class="tl-strip">' + ''.join(chips) + '</div>'))
    perfs = [data['perfsById'][r] for r in c['rows'] if r in data['perfsById']] + \
            [data['perfsById'][show_id(ix, s)] for s in c.get('showcases', []) if show_id(ix, s) in data['perfsById']]
    if perfs:
        parts.append(section('用到它的演出', len(perfs), '<div class="card-grid">' + ''.join(perf_card(p, data, to_out, to_wiki) for p in perfs) + '</div>'))
    # per-form coverage
    rows = []
    for fm in ix['forms']:
        has = fm['id'] in forms
        allowed = set(c['requires']) <= set(fm['tags']) if c['requires'] else has
        state = '有' if has else ('缺（该有）' if allowed and not c['library_only'] else '不要求')
        cls = 'ok' if has else ('ai-miss' if state.startswith('缺') else 'no')
        rows.append(f'<tr><td><a href="{href(to_wiki + "species/" + fm["id"] + ".html")}">{E(fm["name"])}</a></td>'
                    f'<td>{E(vname(ix, "tier", fm["tier"]))}</td><td class="{cls}">{state}</td></tr>')
    parts.append(section('各形态有没有', len(forms), '<div class="table-wrap"><table class="wiki-table matrix-table"><thead><tr><th>形态</th><th>覆盖级</th><th>片段</th></tr></thead><tbody>'
                         + ''.join(rows) + '</tbody></table></div>', sub='能力标签决定哪些形态该有'))
    parts.append(section('代码位置', len(c['code']), code_table(c['code']), sub='动作枚举、同名行为编号与播放处的字符串'))
    parts.append(scenes_block(data, c['scenes'], to_out, to_wiki))
    topics = [data['topicsById'][t] for t in c['topics'] if t in data['topicsById']]
    if topics:
        parts.append(W().render_related_blocks(data, topics=topics, to_out=to_out, to_wiki=to_wiki))
    return W().render_page(data, title=f'{c["title"]}（动作）', depth=2, active_cat='motions',
                           breadcrumbs=[(cat_label(data, 'motions'), W().cat_href('motions', to_wiki)),
                                        (c['familyLabel'], W().cat_href('motions', to_wiki) + '#mf-' + c['family']), (c['title'], None)],
                           body=''.join(parts), page_class='page-entity page-motion')


def steps_block(p, data, to_out, to_wiki):
    ix = data['assetIndex']
    cards = []
    for i, st in enumerate(p['steps'], 1):
        c = data['clipsById'].get(st['clip'])
        clip_html = (f'<a href="{href(to_wiki + "motion/" + c["slug"] + ".html")}"><strong>{E(c["title"])}</strong></a>{aid(st["clip"])}'
                     if c else f'<code>{E(st["clip"])}</code>（不存在）')
        bits = [secs(st.get('seconds') or st.get('duration'))]
        if st.get('tempo', 1) != 1:
            bits.append(f'节奏 ×{st["tempo"]:g}')
        if st.get('intensity', 1) != 1:
            bits.append(f'幅度 ×{st["intensity"]:g}')
        cues = []
        if st.get('emote'):
            em = next((e for e in data['emotes'] if e['id'] == st['emote']), None)
            cues.append('<span class="cue-badge">' + (f'<img class="pixel-art" src="{href(to_out + em["image"])}" alt="">' if em else '')
                        + f'{E(vname(ix, "cue", st["emote"]))}</span>')
        if st.get('particle'):
            cues.append(f'<span class="tag">粒子 <code>{E(st["particle"])}</code></span>')
        if st.get('sound'):
            cues.append(f'<span class="tag">声音 <code>{E(st["sound"])}</code></span>')
        if st.get('caption'):
            cues.append(f'<span class="tag tag-accent">{E(st["caption"])}</span>')
        chips = []
        for t, fid in st['faces']:
            f = data['facesById'].get(fid)
            chips.append(face_chip(f, to_out, to_wiki, f'{t:g} 秒') if f else f'<span class="tl-chip"><code>{E(fid)}</code><small>不存在</small></span>')
        cards.append(
            '<div class="step-card ai-step">'
            f'<div class="ai-step-strip">{clip_strip(c, to_out)}</div>'
            f'<div class="step-head"><span class="step-num">第 {i} 步</span>{clip_html}<span class="muted">{E(" · ".join(bits))}</span></div>'
            + (f'<div class="tag-row">{"".join(cues)}</div>' if cues else '')
            + ('<div class="tl-strip">' + ''.join(chips) + '</div>' if chips else '<p class="muted-note">不换脸：沿用片段自带的脸或当时身体状态的脸。</p>')
            + '</div>')
    return '<div class="step-list">' + ''.join(cards) + '</div>'


PLAY_LABEL = dict(direct=('直接播放', 'ok'), fallback=('走回退链', 'ai-fallback'), gap=('缺片段', 'ai-miss'), never=('不会请求', 'no'))


def build_performance_page(p, data):
    to_out, to_wiki, _ = W().prefix_for(2)
    ix = data['assetIndex']
    default = p['defaultModel']
    if p['playable']:
        make = lambda mid, embed: to_out + f'player.html?entry={p["entry"]}&model={mid}&autoplay=1' + ('&embed=1' if embed else '')
        first = data['clipsById'].get(p['steps'][0]['clip']) if p['steps'] else None
        visual = player_stage(to_out, make(default, True), make(default, False), clip_strip(first, to_out, 'ai-strip ai-strip-hero'),
                              '演出', switcher(data, p['variants'], make, default))
    else:
        visual = '<div class="visual-stage"><div class="img-placeholder">放映室里没有这条演出</div></div>'
    if p['featured']:
        row = ix['rows'].get(p['row']) if p.get('row') else None
        box = infobox([('编号', f'<code>{E(p["id"])}</code>'), ('播放的演出行', row_link(ix, p['row'], to_wiki) if row else '自行组合'),
                       ('时长', E(secs(p['duration']))), ('可播形态', f'{len(p["variants"])} / {len(data["models"])}')])
    else:
        keys = '<br>'.join(f'{E(TABLE_LABEL.get(k["table"], k["table"]))}{aid(k["key"])}' for k in p['keys'])
        ents = '<br>'.join(f'{E(ix["entries"][s]["name"])}{aid(s)}' for s in p['entries'])
        lean = '、'.join(f'{LEAN_LABEL.get(k, k)} {v:+g}' for k, v in (p['lean'] or {}).items())
        box = infobox([
            ('编号', f'<code>{E(p["id"])}</code>'),
            ('类别', E(vname(ix, 'row_kind', p['kind']))),
            ('谁请求它', keys or ents or ('情绪族默认' if p['family'] else '')),
            ('演出入口', ents if keys and ents else ''),
            ('时长', E(secs(p['duration'])) + (' · 循环' if p['loop'] else ' · 单次')),
            ('停留档', f'{E(vname(ix, "hold", p["hold"]))}（{ix["vocab"]["hold"][p["hold"]]["lo"]}–{ix["vocab"]["hold"][p["hold"]]["hi"]} 刻）' if p['hold'] else ''),
            ('停留偏向', E(lean)),
            ('压过当前脸', '是' if p['bound'] else ''),
            ('条件脸', f'{E(CONDITION_LABEL.get(p["condition"], p["condition"]))}时显示' if p['condition'] else ''),
        ])
    hero = (f'<section class="entity-hero"><div class="hero-visual">{visual}</div>'
            f'<div class="hero-info"><h1>{E(p["title"])}</h1><p class="lead">{E(p["desc"])}</p>{box}</div></section>')
    parts = [hero, section('分步时间线', len(p['steps']), steps_block(p, data, to_out, to_wiki))]
    if not p['featured']:
        if p.get('condition_face') and p['condition_face'] in data['facesById']:
            parts.append(section('条件脸', 1, '<div class="tl-strip">' + face_chip(data['facesById'][p['condition_face']], to_out, to_wiki,
                                                                                   E(CONDITION_LABEL.get(p['condition'], p['condition']) + '时')) + '</div>'))
        cells = []
        for fm in ix['forms']:
            label, cls = PLAY_LABEL[p['play'][fm['id']]]
            cells.append(f'<tr><td><a href="{href(to_wiki + "species/" + fm["id"] + ".html")}">{E(fm["name"])}</a></td>'
                         f'<td>{E(vname(ix, "tier", fm["tier"]))}</td><td class="{cls}">{label}</td></tr>')
        parts.append(section('各形态怎么播', sum(1 for s in p['play'].values() if s == 'direct'),
                             '<div class="table-wrap"><table class="wiki-table matrix-table"><thead><tr><th>形态</th><th>覆盖级</th><th>播放</th></tr></thead><tbody>'
                             + ''.join(cells) + '</tbody></table></div>', sub='不会请求：形态没有片段要求的能力标签，行为层不会让它做'))
        parts.append(section('代码位置', len(p['code']), code_table(p['code'], label_kind=False), sub='传入对应对白事件或直接点名这一行的地方'))
        same = next((g for g in ix['worklists']['same_rows'] if p['id'] in g), [])
        if same:
            parts.append(section('步骤完全相同的演出行', len(same) - 1, '<ul class="clean-list">'
                                 + ''.join(f'<li>{row_link(ix, r, to_wiki)}{aid(r)}</li>' for r in same if r != p['id']) + '</ul>'))
        shows = [data['perfsById'][show_id(ix, s)] for s in p['showcases'] if show_id(ix, s) in data['perfsById']]
        if shows:
            parts.append(section('放映室组合', len(shows), '<div class="card-grid">' + ''.join(perf_card(s, data, to_out, to_wiki) for s in shows) + '</div>'))
        parts.append(scenes_block(data, p['scenes'], to_out, to_wiki))
    else:
        faces = [data['facesById'][f] for f in p['faces'] if f in data['facesById']]
        if faces:
            parts.append(section('涉及表情', len(faces), '<div class="tl-strip">' + ''.join(face_chip(f, to_out, to_wiki) for f in faces) + '</div>'))
        if p['variants']:
            parts.append(section('可播形态', len(p['variants']), form_pills(data, p['variants'], to_out, to_wiki)))
    crumb = ('放映室组合', W().cat_href('motions', to_wiki) + '#sec-shows') if p['featured'] else ('演出行', W().cat_href('motions', to_wiki) + '#sec-rows')
    return W().render_page(data, title=f'{p["title"]}（演出）', depth=2, active_cat='motions',
                           breadcrumbs=[(cat_label(data, 'motions'), W().cat_href('motions', to_wiki)), crumb, (p['title'], None)],
                           body=''.join(parts), page_class='page-entity page-performance')


TABLE_LABEL = dict(behaviors='行为', reactions='对白事件', groups='群体动作', conditions='身体状态')
LEAN_LABEL = dict(attachment='依恋', self_control='自制', boldness='胆量', friendliness='友善')
CONDITION_LABEL = dict(moving='移动', urgent_toilet='急着如厕')


# ---- index entry page and worklists ----------------------------------------------------------------------------------------------

def vocab_table(ix, kind, extra=None):
    rows = ''.join(f'<tr><td><strong>{E(v["name"])}</strong>{aid(k)}</td><td>{E(v["desc"])}</td>' + (f'<td>{extra(k, v)}</td>' if extra else '') + '</tr>'
                   for k, v in ix['vocab'][kind].items())
    head = '<th>名称</th><th>说明</th>' + ('<th>数量</th>' if extra else '')
    return f'<div class="table-wrap"><table class="wiki-table"><thead><tr>{head}</tr></thead><tbody>{rows}</tbody></table></div>'


def build_index_page(data):
    to_out, to_wiki, _ = W().prefix_for(2)
    ix = data['assetIndex']
    n = ix['counts']
    faces, clips, rows = ix['faces'], ix['clips'], ix['rows']
    cnt = lambda pred, table: sum(1 for r in table.values() if pred(r))
    stats = [
        ('表情', n['faces'], W().cat_href('expressions', to_wiki)), ('动作片段', n['clips'], W().cat_href('motions', to_wiki) + '#sec-clips'),
        ('演出行', n['rows'], W().cat_href('motions', to_wiki) + '#sec-rows'), ('演出入口', n['entries'], W().cat_href('motions', to_wiki) + '#sec-entries'),
        ('放映室组合', n['showcases'], W().cat_href('motions', to_wiki) + '#sec-shows'),
    ]
    stat_html = ''.join(f'<a class="chip-card" href="{href(u)}"><strong>{E(k)}</strong><small>{v} 项</small></a>' for k, v, u in stats)
    facts = (f'<ul class="clean-list"><li>登记 {n["named"]} 个名称，全部中文，同类不重名。</li>'
             f'<li>自动推出的关系 {n["relations"]} 条，其中代码位置 {n["code_sites"]} 处，关联到 {n["scenes_linked"]} 个试玩场景。</li>'
             f'<li>待办：孤儿表情 {n["orphan_faces"]}、孤儿片段 {n["orphan_clips"]}、无形态片段 {n["formless_clips"]}、悬空引用 {n["dangling"]}、'
             f'未出图 {n["unrendered"]}、图过期 {n["stale_pictures"]}、名称副本不一致 {n["name_copies"]}。'
             f'<a href="{href(to_wiki + "cat/asset-worklists.html")}">查看清单</a></li></ul>')
    how = ('<ul class="clean-list">'
           '<li>名称写在定义编号的那一项的 <code>name</code> 字段：每个编号一个中文名加一句中文说明；位置与命名规则见 <code>standards/yukkuri-library/presentation/README.md</code> 的“命名”。</li>'
           '<li>其余全部在生成时从数据和代码推出：表情注册表、各形态的动作片段、世界观配方、演出数据、提示符号表、Java 源码扫描与试玩场景。</li>'
           '<li>图：同一个离线渲染器、同一机位（正面）、同一尺寸与底色，参考形态灵梦；灵梦没有的用固定顺序里第一个有的形态，图下注明。'
           '表情一张（双帧各一张），动作片段四个关键帧，演出行用它的片段和表情显示。</li>'
           '<li>检查：<code>asset_index.py --check</code> 在缺名、重名、名称带字母、悬空引用或页面露出未翻译编号时报错。</li></ul>')
    tag_forms = {t: [f for f in ix['forms'] if t in f['tags']] for t in ix['vocab']['tag']}
    tier_forms = {t: [f for f in ix['forms'] if (f['aquatic'] if t == 'aquatic' else f['tier'] == t)] for t in ix['vocab']['tier']}
    hold_extra = lambda k, v: f'{v.get("lo", "")}–{v.get("hi", "")} 刻，{cnt(lambda r: r["hold"] == k, rows)} 行'
    body = (
        '<div class="cat-header"><h1>素材关系目录</h1><p>表情、动作片段、演出行和它们的小原子（情绪族、身体情境、停留档、提示符号、能力标签、覆盖级）的统一目录：'
        '一个中文名、双向关系、统一的图和美术待办。</p>'
        f'<div class="chip-grid">{stat_html}<a class="chip-card" href="{href(to_wiki + "cat/asset-worklists.html")}"><strong>美术待办清单</strong><small>要画、要做、要清理的</small></a></div></div>'
        + section('目录怎么来的', 4, how) + section('现在的数字', 3, facts)
        + section('情绪族', len(ix['vocab']['family']), vocab_table(ix, 'family', lambda k, v: f'<a href="{href(W().cat_href("expressions", to_wiki) + "#fam-" + k)}">{cnt(lambda r: r["family"] == k, faces)} 张</a>'))
        + section('身体情境', len(ix['vocab']['situation']), vocab_table(ix, 'situation', lambda k, v: f'{cnt(lambda r: r["situation"] == k, faces)} 张'))
        + section('表情来源', len(ix['vocab']['face_kind']), vocab_table(ix, 'face_kind', lambda k, v: f'{cnt(lambda r: r["kind"] == k, faces)} 张'))
        + section('动作族', len(ix['vocab']['motion_family']), vocab_table(ix, 'motion_family', lambda k, v: f'<a href="{href(W().cat_href("motions", to_wiki) + "#mf-" + k)}">{cnt(lambda r: r["family"] == k, clips)} 段</a>'))
        + section('动作分级', len(ix['vocab']['motion_tier']), vocab_table(ix, 'motion_tier', lambda k, v: f'{cnt(lambda r: r["tier"] == k, clips)} 段'))
        + section('能力标签', len(ix['vocab']['tag']), vocab_table(ix, 'tag', lambda k, v: f'{cnt(lambda r: k in r["requires"], clips)} 段 · '
                                                                         + '、'.join(E(f['name']) for f in tag_forms[k]) if len(tag_forms[k]) < len(ix['forms']) else f'{cnt(lambda r: k in r["requires"], clips)} 段 · 全部形态'))
        + section('覆盖级', len(ix['vocab']['tier']), vocab_table(ix, 'tier', lambda k, v: '、'.join(E(f['name']) for f in tier_forms[k])))
        + section('演出行类别', len(ix['vocab']['row_kind']), vocab_table(ix, 'row_kind', lambda k, v: f'{cnt(lambda r: r["kind"] == k, rows)} 行'))
        + section('停留档', len(ix['vocab']['hold']), vocab_table(ix, 'hold', hold_extra))
        + section('提示符号', len(ix['vocab']['cue']), vocab_table(ix, 'cue', lambda k, v: f'{sum(1 for r in rows.values() for s in r["steps"] if s["emote"] == k)} 步'))
    )
    return W().render_page(data, title='素材关系目录', depth=2, active_cat='expressions', breadcrumbs=[('素材关系目录', None)],
                           body=body, page_class='page-asset-index')


def table(head, rows):
    if not rows:
        return '<p class="empty-msg">现在没有。</p>'
    return ('<div class="table-wrap"><table class="wiki-table"><thead><tr>' + ''.join(f'<th>{E(h)}</th>' for h in head) + '</tr></thead><tbody>'
            + ''.join('<tr>' + ''.join(f'<td>{c}</td>' for c in r) + '</tr>' for r in rows) + '</tbody></table></div>')


def build_worklists_page(data):
    to_out, to_wiki, _ = W().prefix_for(2)
    ix = data['assetIndex']
    w = ix['worklists']
    forms = {f['id']: f for f in ix['forms']}
    fl = lambda fid: E(forms[fid]['name']) if fid in forms else f'<code>{E(fid)}</code>'
    face = lambda fid: (f'<a href="{href(to_wiki + "expression/" + fid + ".html")}">{E(ix["faces"][fid]["name"])}</a>{aid(fid)}' if fid in ix['faces']
                        else f'<code>{E(fid)}</code>')
    clip = lambda cid: (f'<a href="{href(to_wiki + "motion/" + slugify(cid) + ".html")}">{E(ix["clips"][cid]["name"])}</a>{aid(cid)}' if cid in ix['clips']
                        else f'<code>{E(cid)}</code>')
    row = lambda rid: row_link(ix, rid, to_wiki) + aid(rid)
    kind_name = lambda k: E(ix['vocab']['kind'].get(k, {}).get('name', k)) if k in ix['vocab']['kind'] else E(k)

    def item(u):
        k, i = u['kind'], u['id']
        if k == 'face':
            return face(i)
        if k == 'clip':
            return clip(i)
        if k == 'row':
            return row(i)
        return f'<code>{E(i)}</code>'

    def face_or_b(u):
        base = u['id'][:-2] if u['id'].endswith('_b') and u['id'][:-2] in ix['faces'] else u['id']
        return face(base) + ('（第二帧）' if base != u['id'] else '')

    matrix = table(['形态', '覆盖级', '片段数', '直接播放', '走回退链', '缺片段', '不会请求'],
                   [[fl(m['form']), E(vname(ix, 'tier', m['tier'])), m['clips'], m['direct'], m['fallback'], m['gap'], m['never']] for m in w['form_matrix']])
    sections = [
        ('w-gaps', '形态缺动作', len(w['form_gaps']), '完整覆盖的形态能请求却缺片段的、基础覆盖的形态缺共享基础动作或族默认动作的：要画的动作',
         table(['形态', '覆盖级', '缺的片段', '影响的演出行'], [[fl(g['form']), E(vname(ix, 'tier', g['tier'])), clip(g['clip']), '、'.join(row(r) for r in g['rows'][:8])] for g in w['form_gaps']])
         + '<h3 class="field-subhead">各形态播放汇总</h3>' + matrix),
        ('w-later', '基础覆盖以后细化', len(w['basic_later']), '家油与缩减体型现在走回退链的片段，以后细化时补',
         table(['片段', '形态', '演出行'], [[clip(x['clip']), '、'.join(fl(f) for f in x['forms']), '、'.join(row(r) for r in x['rows'][:8])] for x in w['basic_later']])),
        ('w-aquatic', '水生专属演出', len(w['aquatic']), '只要求水生形态能播放',
         table(['演出行', '能直接播放', '缺片段'], [[row(x['row']), '、'.join(fl(f) for f in x['forms']), '、'.join(fl(f) for f in x['missing']) or '—'] for x in w['aquatic']])),
        ('w-unnamed', '未命名', len(w['unnamed']), '名称表里缺名称或说明',
         table(['类型', '编号'], [[kind_name(u['kind']), f'<code>{E(u["id"])}</code>'] for u in w['unnamed']])),
        ('w-unrendered', '未出图', len(w['unrendered']), '运行 <code>asset_index.py --render</code> 补画',
         table(['类型', '条目'], [[kind_name(u['kind']), face_or_b(u) if u['kind'] == 'face' else item(u)] for u in w['unrendered']])),
        ('w-stale', '图过期', len(w['stale_pictures']), '输入（模型、贴图、动作）变了，图没重画',
         table(['类型', '条目'], [[kind_name(u['kind']), face_or_b(u) if u['kind'] == 'face' else item(u)] for u in w['stale_pictures']])),
        ('w-code-only', '只被代码直接使用的表情', len(w['code_only_faces']), '没有演出行或片段用它，只在 Java 里写：迁到演出数据的对象',
         table(['表情', '代码处'], [[face(x['face']), x['sites']] for x in w['code_only_faces']])),
        ('w-code-heavy', '代码写得最多的表情', len(w['code_heavy_faces']), '代码处十处以上：演出迁移时的大头',
         table(['表情', '代码处', '演出行'], [[face(x['face']), x['sites'], x['rows']] for x in w['code_heavy_faces']])),
        ('w-orphan-faces', '没人用的表情', len(w['orphan_faces']), '没有代码、演出行、片段、数据或捕食种映射用到',
         table(['表情', '保留原因'], [[face(x['face']), aid(x['reserved']) if x['reserved'] else '—'] for x in w['orphan_faces']])),
        ('w-orphan-clips', '没人用的动作片段', len(w['orphan_clips']), '没有代码、演出行、登记的调用者、回退或放映室组合用到',
         table(['片段', '形态数'], [[clip(x['clip']), x['forms']] for x in w['orphan_clips']])),
        ('w-formless', '没有进入任何形态的片段', len(w['formless_clips']), '制作源里有，运行模型里没有',
         table(['片段', '在世界观配方里', '说明'], [[clip(x['clip']), '是' if x['in_recipe'] else '否', aid(x['library_only']) if x['library_only'] else '—'] for x in w['formless_clips']])),
        ('w-stray', '形态带着不该有的片段', len(w['stray_clips']), '运行模型带着片段，但形态没有片段要求的能力标签：导出范围或标签要改一边',
         table(['形态', '片段', '缺的能力'], [[fl(x['form']), clip(x['clip']), '、'.join(E(vname(ix, 'tag', t)) for t in x['missing'])] for x in w['stray_clips']])),
        ('w-orphan-rows', '没人请求的演出行', len(w['orphan_rows']), '没有映射键、入口、族默认、代码或放映室组合',
         table(['演出行'], [[row(x['row'])] for x in w['orphan_rows']])),
        ('w-dangling', '悬空引用', len(w['dangling']), '写了却不存在的编号；配方里的表情由导出器退成别的脸，同样要改',
         table(['写在哪里', '缺的'], [[f'<code>{E(d["where"])}</code>', f'<code>{E(d["missing"])}</code>' + ('（导出时退为别的脸）' if d.get('export_fallback') else '')] for d in w['dangling']])),
        ('w-identical', '完全相同的表情', len(w['identical_faces']), '眼、眉、嘴的图和几何都一样，留一张',
         table(['表情', '表情'], [[face(x['a']), face(x['b'])] for x in w['identical_faces']])),
        ('w-near', '近似表情', len(w['near_faces']), '眉嘴相同、眼位很近',
         table(['表情', '表情'], [[face(x['a']), face(x['b'])] for x in w['near_faces']])),
        ('w-same-rows', '步骤完全相同的演出行', len(w['same_rows']), '片段、节奏、幅度、表情和提示都一样：可合并或按情境分化',
         table(['组', '演出行'], [[str(i), '、'.join(row(r) for r in g)] for i, g in enumerate(w['same_rows'], 1)])),
        ('w-copies', '名称副本不一致', len(w['name_copies']), '其他文件里的旧标签与名称表不同；以名称表为准',
         table(['类型', '条目', '文件', '旧标签'], [[kind_name(x['kind']), item(x), f'<code>{E(x["file"])}</code>', E(x['value'])] for x in w['name_copies']])),
    ]
    jump = '<div class="jump-pills">' + ''.join(f'<a href="#{sid}">{E(t)}（{n}）</a>' for sid, t, n, _, _ in sections) + '</div>'
    body = ('<div class="cat-header"><h1>美术待办清单</h1><p>全部由素材关系目录在生成时推出：缺什么、没人用什么、写错了什么、哪里重复。</p>'
            + index_links(to_wiki) + jump + '</div>'
            + ''.join(section(t, n, b, sid=sid, sub=sub) for sid, t, n, sub, b in sections))
    return W().render_page(data, title='美术待办清单', depth=2, active_cat='expressions',
                           breadcrumbs=[('素材关系目录', to_wiki + 'cat/asset-index.html'), ('美术待办清单', None)],
                           body=body, page_class='page-asset-index')
