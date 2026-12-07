"""Page builder for `preview.py face-catalog`: face catalogue by emotion family, fixed emotion presentations (face + motion with
their configured parameters, each playable in the live player), clip-authored faces, and the inconsistency audit.

Everything is generated from the sources by face_catalog_data.py and face_catalog_audit.py; nothing is hand-listed here.
"""
import html
import json
import shutil
from collections import Counter, defaultdict
from pathlib import Path

import face_catalog_audit as A
import face_catalog_data as D

E = html.escape
MOOD_COLOR = dict(SAD='#6fa8dc', ANGRY='#e06666', FEAR='#b4a7d6', JOY='#f6b26b', BITTERSWEET='#d5a6bd', NEUTRAL='#999')
KIND_COLOR = dict(standard='#6aa84f', derived='#3d85c6', adult='#a64d79', corpse='#7f6000', domain='#c27ba0')
RANK = {1: ('玩家会看到不同', '#e06666'), 2: ('写死绕过配置', '#f6b26b'), 3: ('备注/疑似无用', '#999')}
TABLE_LABEL = dict(behaviors='行为', reactions='反应', groups='群体', conditions='身体状态')
RENDER_MODELS = ('reimu', 'alice', 'myon', 'flandre')

CSS = '''
.tabs{position:sticky;top:0;background:#222;padding:8px 0;z-index:5;display:flex;gap:8px;flex-wrap:wrap}
.tabs button,.filters button{background:#333;color:#eee;border:1px solid #555;padding:6px 14px;border-radius:4px;cursor:pointer;font-size:15px}
.tabs button.on,.filters button.on{background:#3d6d99;border-color:#8cf}
section.tab{display:none}section.tab.on{display:block}
.filters{display:flex;gap:6px;flex-wrap:wrap;align-items:center;margin:10px 0}
.filters input[type=search]{background:#111;color:#eee;border:1px solid #555;padding:5px 8px;min-width:200px}
h2{margin:26px 0 6px;border-bottom:1px solid #444}
.grid{display:flex;flex-wrap:wrap;gap:10px}
.face{width:200px;background:#2c2c2c;border:1px solid #444;border-radius:6px;padding:6px;font-size:13px;line-height:1.35}
.face img.th{width:100%;image-rendering:pixelated;background:#111;border-radius:3px;display:block}
.face .id{font-weight:bold;word-break:break-all}.face .lab{color:#ccc}
.chip{display:inline-block;padding:0 6px;border-radius:9px;font-size:12px;color:#111;margin:1px 2px 1px 0}
.face.unused{border-color:#e06666}
.face details{margin-top:4px}.face details div{max-height:220px;overflow:auto;font-size:12px;color:#ccc}
.face .b{display:flex;gap:4px;margin-top:3px;align-items:center;font-size:12px;color:#aaa}.face .b img{width:64px;image-rendering:pixelated}
table{border-collapse:collapse;width:100%}td,th{border:1px solid #444;padding:5px 7px;vertical-align:top;font-size:13px}
th{background:#333;position:sticky;top:46px}
tr.row:target{outline:2px solid #8cf}
.tl{display:flex;flex-wrap:wrap;gap:4px;margin:3px 0}
.tl .f{text-align:center;font-size:11px;color:#bbb;width:62px}.tl .f img{width:62px;image-rendering:pixelated;background:#111;display:block}
.step{border-left:3px solid #555;padding-left:7px;margin:4px 0}
.dim{color:#999}.num{white-space:nowrap}
.play{background:#2d5d2d;color:#fff;border:0;padding:4px 10px;border-radius:4px;cursor:pointer}
tr.player td{background:#181818}iframe{width:100%;height:560px;border:0}
.find{border:1px solid #444;border-left:6px solid #999;border-radius:4px;margin:8px 0;padding:6px 10px;background:#2a2a2a}
.find h4{margin:0 0 4px;font-size:15px}.find dl{margin:0;display:grid;grid-template-columns:90px 1fr;gap:2px 8px;font-size:13px}
.find dt{color:#999}.find dd{margin:0;word-break:break-word}
code{background:#111;padding:0 4px;border-radius:3px;font-size:12px}
.note{color:#bbb;font-size:13px;max-width:980px}
'''

JS = '''
function tab(id){document.querySelectorAll('section.tab').forEach(s=>s.classList.toggle('on',s.id==='t-'+id));
 document.querySelectorAll('.tabs button').forEach(b=>b.classList.toggle('on',b.dataset.t===id));history.replaceState(null,'','#'+id);}
function filt(box){const q=box.querySelector('input[type=search]').value.trim().toLowerCase();
 const on={};box.querySelectorAll('button[data-k]').forEach(b=>{if(b.classList.contains('on'))(on[b.dataset.k]=on[b.dataset.k]||[]).push(b.dataset.v)});
 const sel=box.dataset.target;let shown=0;
 document.querySelectorAll(sel).forEach(el=>{let ok=!q||el.dataset.text.includes(q);
  for(const k in on){const vals=(el.dataset[k]||'').split(' ');if(!on[k].some(v=>vals.includes(v)))ok=false}
  el.style.display=ok?'':'none';if(ok)shown++;
  if(el.tagName==='TR'){const n=el.nextElementSibling;if(n&&n.classList.contains('player'))n.style.display=ok?'':'none'}});
 const c=box.querySelector('.count');if(c)c.textContent=shown;}
function tg(btn){const box=btn.closest('.filters');
 if(btn.dataset.single){box.querySelectorAll('button[data-k="'+btn.dataset.k+'"]').forEach(b=>{if(b!==btn)b.classList.remove('on')});}
 btn.classList.toggle('on');filt(box);}
function play(btn){const tr=btn.closest('tr');let n=tr.nextElementSibling;
 if(n&&n.classList.contains('player')){n.remove();btn.textContent='\\u25b6 播放';return}
 const p=document.createElement('tr');p.className='player';p.innerHTML='<td colspan="'+tr.children.length+'"><iframe loading="lazy" src="'+btn.dataset.src+'" allow="autoplay"></iframe></td>';
 tr.after(p);btn.textContent='\\u25a0 收起';}
document.querySelectorAll('.filters').forEach(filt);
tab((location.hash||'#overview').slice(1)||'overview');
'''


def thumbs(stage, index, render, cache, refresh):
    """Copy library thumbnails and render the faces without one; returns the set of ids that have an image."""
    have = set()
    registry = D.registry()
    for entry in index:
        face = entry['id']
        target = stage/f'f_{face}.png'
        source = D.LIB/f'expressions/thumbnails/{face}.png'
        if source.is_file():
            shutil.copy2(source, target)
        else:
            cached = cache/f'f_{face}.png'
            if refresh or not cached.is_file():
                models = entry['models'] or []
                model = next((m for m in RENDER_MODELS if m in models), models[0] if models else None)
                if not model:
                    continue
                image = render(model, face)
                cached.parent.mkdir(parents=True, exist_ok=True)
                image.convert('RGBA').crop((45, 60, 195, 170)).save(cached)
            shutil.copy2(cached, target)
        have.add(face)
    return have


def chip(text, color):
    return f'<span class="chip" style="background:{color}">{E(text)}</span>'


def mood_chip(mood):
    return chip(D.MOOD_LABEL[mood], MOOD_COLOR[mood])


def face_img(face, have, width=None, title=None):
    base = D.registry().get(face, {}).get('frame_of', face)
    if face not in have and base not in have:
        return f'<div class="f"><div class="dim">无图</div>{E(face)}</div>'
    name = face if face in have else base
    return f'<img class="th" loading="lazy" src="f_{E(name)}.png" title="{E(title or face)}" alt="{E(face)}">'


def chip_face(face, at, have):
    img = f'<img loading="lazy" src="f_{E(face)}.png" alt="">' if face in have else '<div class="dim">无图</div>'
    return f'<div class="f">{img}{at}<br>{E(face)}</div>'


def entry_exists(entries, ident):
    return entries is None or ident in entries


def player_url(ident, model=None):
    return f'../player.html?entry={ident}&autoplay=1' + (f'&model={model}' if model else '')


def usage_html(entry, entries):
    u = entry['usage']
    from build_player_entries import moment_entry_id
    parts = []
    if u['moments']:
        links = ' '.join(f'<a href="#row-{E(m)}" onclick="tab(\'moments\')">{E(m)}</a>' for m in u['moments'][:24])
        parts.append(f'<div><b>演出行 {len(u["moments"])}</b>：{links}{"…" if len(u["moments"]) > 24 else ""}</div>')
    if u['clips']:
        parts.append(f'<div><b>片段自带 {len(u["clips"])}</b>：' + '、'.join(E(f'{c[1]}（{c[0]}）') for c in u['clips'][:24])
                     + ('…' if len(u['clips']) > 24 else '') + '</div>')
    if u['predator']:
        parts.append('<div><b>捕食种映射</b>：' + '、'.join(E(f'{a}→{b}') for a, b in u['predator']) + '</div>')
    if u['data']:
        parts.append('<div><b>运行数据</b>：' + '、'.join(map(E, u['data'])) + '</div>')
    if u['dynamic']:
        parts.append('<div><b>按成因拼贴图名</b>：RemainsAssets</div>')
    if u['java']:
        counts = Counter(k for _, _, k in u['java'])
        lines = '<br>'.join(E(f'{f.split("mcyukkuri/", 1)[-1]}:{n} {k}') for f, n, k in u['java'][:60])
        parts.append(f'<div><b>Java 发出点 {len(u["java"])}</b>（{"、".join(f"{k}{n}" for k, n in counts.items())}）<br>{lines}'
                     + ('<br>…' if len(u['java']) > 60 else '') + '</div>')
    if entry['near']:
        parts.append('<div><b>相近的脸</b>：' + '、'.join(E(f'{o}（{why}）') for o, why in entry['near']) + '</div>')
    return ''.join(parts) or '<div class="dim">无发出点</div>'


def face_card(entry, have, by_id):
    u = entry['usage']
    n_java = len(u['java'])
    counts = f'演出 {len(u["moments"])} · 片段 {len(u["clips"])} · Java {n_java}' + (f' · 数据 {len(u["data"])}' if u['data'] else '')
    used = bool(u['moments'] or u['clips'] or n_java or u['predator'] or u['data'] or u['dynamic'])
    frames = ''
    if entry['frame_ticks']:
        second = f'{entry["id"]}_b'
        img = (f'<img src="f_{E(second)}.png" alt="">' if second in have else '')
        frames = f'<div class="b">{img}<span>两帧 A/B {entry["frame_ticks"][0]}+{entry["frame_ticks"][1]} tick</span></div>'
    flags = ''.join(chip(t, c) for t, c in ((entry['kind_label'], KIND_COLOR[entry['kind']]),)) + mood_chip(entry['mood'])
    if entry['open_mouth']:
        flags += chip('开口脸', '#bbb')
    if entry['reserved']:
        flags += chip('保留', '#ddd')
    if entry['valence'] is not None:
        flags += f'<span class="dim">愉悦度 {entry["valence"]:+.1f}</span>'
    forms = (f'{entry["model_count"]}/24 形态' if entry['model_count'] != 24 else '24/24 形态')
    near = (f'<div class="dim">近似：{E("、".join(o for o, _ in entry["near"][:3]))}</div>' if entry['near'] else '')
    kind_note = f'<div class="dim">{E(entry["builder"].rsplit("/", 1)[-1])}</div>' if entry['builder'] else ''
    text = ' '.join([entry['id'], entry['label'], entry['group'], entry['code'], entry['meaning'], entry['kind_label'],
                     D.MOOD_LABEL[entry['mood']]]).lower()
    return (f'<div class="face{"" if used else " unused"}" data-text="{E(text)}" data-kind="{entry["kind"]}" '
            f'data-mood="{entry["mood"]}" data-used="{"yes" if used else "no"}" id="face-{E(entry["id"])}">'
            f'{face_img(entry["id"], have)}<div class="id">{E(entry["id"])} <span class="dim">{E(entry["code"])}</span></div>'
            f'<div class="lab">{E(entry["label"])}</div><div>{flags}</div>{frames}'
            f'<div class="dim">{counts} · {forms}</div>{near}{kind_note}'
            f'<details><summary>用在哪</summary><div>{usage_html(entry, None)}</div></details></div>')


def faces_tab(index, have):
    by_id = {e['id']: e for e in index}
    shown = [e for e in index if not e['frame_of']]
    order = ['日常', '笑脸', '哭泣', '生气 / 鼓脸', '惊吓 / 困惑', '睡眠 / 生理', '动作表情', '特殊状态', '派生表情', '成年状态', '专属', '遗骸']
    groups = defaultdict(list)
    for e in shown:
        groups[e['group']].append(e)
    kinds = Counter(e['kind'] for e in shown)
    filters = ('<div class="filters" data-target=".face"><input type="search" placeholder="搜索 ID / 名称 / 含义…" oninput="filt(this.closest(\'.filters\'))">'
               + ''.join(f'<button data-k="kind" data-v="{k}" onclick="tg(this)">{D.KIND_LABEL[k]} {n}</button>' for k, n in kinds.items())
               + ''.join(f'<button data-k="mood" data-v="{m}" onclick="tg(this)">{D.MOOD_LABEL[m]}</button>' for m in MOOD_COLOR)
               + '<button data-k="used" data-v="no" onclick="tg(this)">只看没有发出点</button> 共 <b class="count"></b> 张</div>')
    body = ''
    for group in order + [g for g in groups if g not in order]:
        rows = groups.get(group)
        if not rows:
            continue
        rows.sort(key=lambda e: (e['code'] or '~', e['id']))
        body += f'<h2>{E(group)} <span class="dim">{len(rows)}</span></h2><div class="grid">' + ''.join(face_card(e, have, by_id) for e in rows) + '</div>'
    return (f'<p class="note">来源：<code>expressions/registry.json</code>（登记）、<code>index.json</code> 与预设（名称、族）、'
            f'<code>FaceMood.java</code>（情绪与愉悦度）、运行 <code>face_library.json</code>（各形态可选）。缩略图是全形态共用的预设；'
            f'无预设的派生、成年状态、专属与遗骸脸由灵梦／爱丽丝／妖梦／芙兰朵露的运行贴图实绘。族是预设里写的分组，情绪取自 Java 的 <code>FaceMood</code> 表（表外为“平常”）。'
            f'红框 = 全部来源里都没有发出点。双帧的 B 帧附在 A 帧卡上。</p>{filters}{body}')


def timeline_html(faces, have, total):
    return '<div class="tl">' + ''.join(chip_face(f, f'{t:g}s', have) for t, f in faces) + '</div>'


def step_html(step, have, index):
    tier = {'base': '基本', 'composite': '组装', 'special': '特殊'}.get(step['tier'], '')
    bits = [f'<b>{E(step["clip"])}</b>' + (f' <span class="dim">{tier}动作</span>' if tier else ''),
            f'片段 {step["clip_seconds"]:g}s ÷ tempo {step["tempo"]:g} = <b>{step["seconds"]:.2f}s</b>',
            f'幅度 {step["intensity"]:g}', '循环片段' if step['clip_loop'] else '']
    extra = []
    for key, label in (('emote', '符号'), ('particle', '粒子'), ('sound', '声音')):
        if step[key]:
            extra.append(f'{label} <code>{E(step[key])}</code>')
    faces = timeline_html(step['faces'], have, step['seconds']) if step['faces'] else '<div class="dim">无脸时间线（沿用片段自带脸 / 身体状态脸）</div>'
    return f'<div class="step">{" · ".join(b for b in bits if b)}{"<br>" + " · ".join(extra) if extra else ""}{faces}</div>'


def moments_tab(rows, have, entries):
    from build_player_entries import moment_entry_id
    data = D.moments()
    moods = lambda r: sorted({D.mood_of(f) for s in r['steps'] for _, f in s['faces']} - {'NEUTRAL'})
    head = '<tr><th></th><th>演出行</th><th>映射</th><th class="num">总长</th><th>步骤：动作 · 时长 · 脸时间线 · 符号／粒子／声音</th></tr>'
    body = ''
    for r in rows:
        kinds = sorted({t for t, _ in r['maps']}) or ['unmapped']
        mood = moods(r)
        maps = '<br>'.join(f'{TABLE_LABEL[t]}：<code>{E(k)}</code>' for t, k in r['maps']) or '<span class="dim">无映射</span>'
        cond = ''
        if r['condition_face']:
            cond = f'<div class="step">条件脸：<b>{E(r["face_condition"])}</b> 成立时 {E(r["condition_face"])}' \
                   f'{timeline_html([[0, r["condition_face"]]], have, 0)}</div>'
        ident = moment_entry_id(r['id'])
        play = (f'<button class="play" data-src="{E(player_url(ident))}" onclick="play(this)">&#9654; 播放</button>'
                if entry_exists(entries, ident) else '<span class="dim">无放映室条目</span>')
        text = ' '.join([r['id'], *[k for _, k in r['maps']], *[s['clip'] for s in r['steps']],
                         *[f for s in r['steps'] for _, f in s['faces']]]).lower()
        body += (f'<tr class="row" id="row-{E(r["id"])}" data-text="{E(text)}" data-map="{" ".join(kinds)}" '
                 f'data-mood="{" ".join(mood) or "NEUTRAL"}" data-loop="{"loop" if r["loop"] else "once"}" '
                 f'data-faces="{"yes" if any(s["faces"] for s in r["steps"]) else "no"}">'
                 f'<td>{play}</td><td><b>{E(r["id"])}</b><br>{"".join(mood_chip(m) for m in mood)}</td><td>{maps}</td>'
                 f'<td class="num">{r["seconds"]:.2f}s<br><span class="dim">{"循环" if r["loop"] else "单次"}</span></td>'
                 f'<td>{"".join(step_html(s, have, None) for s in r["steps"])}{cond}</td></tr>')
    filters = ('<div class="filters" data-target="tr.row"><input type="search" placeholder="搜索行 / 键 / 片段 / 脸…" oninput="filt(this.closest(\'.filters\'))">'
               + ''.join(f'<button data-k="map" data-v="{k}" onclick="tg(this)">{v}</button>'
                         for k, v in (('behaviors', '行为'), ('reactions', '反应'), ('groups', '群体'), ('conditions', '身体状态'), ('unmapped', '无映射')))
               + ''.join(f'<button data-k="mood" data-v="{m}" onclick="tg(this)">{D.MOOD_LABEL[m]}</button>' for m in MOOD_COLOR if m != 'NEUTRAL')
               + '<button data-k="faces" data-v="no" onclick="tg(this)">无脸时间线</button>'
               + '<button data-k="loop" data-v="once" onclick="tg(this)">单次</button><button data-k="loop" data-v="loop" onclick="tg(this)">循环</button>'
               + ' 共 <b class="count"></b> 行</div>')
    predator = ''.join(f'<li><code>{E(a)}</code> → <code>{E(b)}</code></li>' for a, b in data['predator_faces'].items())
    return (f'<p class="note">来源：<code>presentation/moments.json</code> 的 {len(rows)} 行；总长 = 各步 片段长度 ÷ tempo 之和，片段长度按游戏 <code>ClipMarkers</code> 的读法'
            f'（motion_corrections → 灵梦 clips → 莉米莉亚 behavior_clips）。“映射”是 behaviors / reactions / groups / conditions 表里指向该行的键。'
            f'点“播放”在本页展开放映室的实时播放器，脸、动作、符号、字幕同时播放。一行里与片段自带脸相同的步写成“无脸时间线”。</p>'
            f'{filters}<table><thead>{head}</thead><tbody>{body}</tbody></table>'
            f'<h2>捕食种脸映射 <span class="dim">predator_faces</span></h2><p class="note">捕食种（危险物种）出声时，这些脸被换成右边的脸。</p><ul>{predator}</ul>')


def clips_tab(have, entries):
    items = D.clip_faces()
    tiers = D.tiers()
    head = '<tr><th></th><th>片段</th><th>来源</th><th class="num">时长</th><th>片段自带脸时间线 [起–止 秒]</th></tr>'
    body = ''
    for source, name, duration, loop, spans, yields in sorted(items, key=lambda x: (x[0], x[1])):
        tier = tiers.get(name, {}).get('tier', '')
        tier_label = {'base': '基本', 'composite': '组装', 'special': '特殊'}.get(tier, '')
        chips = '<div class="tl">' + ''.join(chip_face(f, f'{a:g}–{b:g}s', have) for a, b, f in spans) + '</div>'
        ident = f'motion-{name}-reimu'
        play = (f'<button class="play" data-src="{E(player_url(ident))}" onclick="play(this)">&#9654; 播放</button>'
                if entries is not None and ident in entries else '')
        text = ' '.join([name, source, *[f for _, _, f in spans]]).lower()
        yl = f'<br><span class="dim">让位于：{E("、".join(yields))}</span>' if yields else ''
        body += (f'<tr class="clip" data-text="{E(text)}" data-src="{E(source)}"><td>{play}</td><td><b>{E(name)}</b><br><span class="dim">{tier_label}</span></td>'
                 f'<td>{E(source)}</td><td class="num">{duration:g}s<br><span class="dim">{"循环" if loop else "单次"}</span></td><td>{chips}{yl}</td></tr>')
    sources = Counter(i[0] for i in items)
    filters = ('<div class="filters" data-target="tr.clip"><input type="search" placeholder="搜索片段 / 脸…" oninput="filt(this.closest(\'.filters\'))">'
               + ''.join(f'<button data-k="src" data-v="{E(s)}" onclick="tg(this)">{E(s)} {n}</button>' for s, n in sources.items())
               + ' 共 <b class="count"></b> 个</div>')
    return (f'<p class="note">片段本身带的脸（不经过演出行）。来源：lore <code>recipe.json</code> 的 <code>faces</code>、如厕接触配方、'
            f'<code>presentation/expressions.json</code>（演出表情叠加）、捕食种 <code>expression_spans</code>。动作分级来自 <code>motions/tiers.json</code>。'
            f'游戏里这些脸排在反应脸之后、演出行脸之前（见 <code>FacePrecedence</code>）。“播放”用灵梦形态。</p>{filters}'
            f'<table><thead>{head}</thead><tbody>{body}</tbody></table>')


def finding_html(f):
    label, color = RANK[f['rank']]
    where = f'<code>{E(f["file"].split("mcyukkuri/", 1)[-1])}{":" + str(f["line"]) if f["line"] else ""}</code>' if f['file'] else '<span class="dim">数据</span>'
    ids = ' '.join(f['ids'])
    text = ' '.join([f['title'], f['kind'], f['file'], f['does'], f['config'], ids]).lower()
    dl = ''.join(f'<dt>{k}</dt><dd>{v}</dd>' for k, v in (
        ('位置', where), ('代码做了', E(f['does']) or '—'), ('配置说', E(f['config']) or '—'),
        ('玩家看到', E(f['effect'])), ('建议归属', E(f['owner']))))
    return (f'<div class="find" style="border-left-color:{color}" data-text="{E(text)}" data-rank="{f["rank"]}" data-kind="{f["kind"]}">'
            f'<h4>{chip(label, color)} {E(f["title"])} <span class="dim">· {E(A.KINDS[f["kind"]])}</span></h4><dl>{dl}</dl></div>')


def audit_tab(findings):
    ranks = Counter(f['rank'] for f in findings)
    kinds = Counter(f['kind'] for f in findings)
    filters = ('<div class="filters" data-target=".find"><input type="search" placeholder="搜索事件 / 文件 / 脸…" oninput="filt(this.closest(\'.filters\'))">'
               + ''.join(f'<button data-k="rank" data-v="{r}" onclick="tg(this)">{RANK[r][0]} {n}</button>' for r, n in sorted(ranks.items()))
               + '<br>' + ''.join(f'<button data-k="kind" data-v="{k}" onclick="tg(this)">{E(A.KINDS[k])} {n}</button>' for k, n in kinds.most_common())
               + ' 共 <b class="count"></b> 条</div>')
    return (f'<p class="note">本页只列不一致，不修。按玩家看得到的程度排序：①放映室/数据里看到的与游戏里不同（Java 绕开了配置）；②写死的脸或常量，影响看情况；③备注或疑似无用的数据。'
            f'“同一事件用了几种脸”不一定是错（可能按个体数值有意分流），但目前分流写在 Java 字面量里，数据看不到，需要逐处确认后迁成数据。</p>'
            f'{filters}' + ''.join(finding_html(f) for f in findings))


def overview_tab(index, rows, findings, sites, links):
    reg = D.registry()
    kinds = Counter(e['kind'] for e in index if not e['frame_of'])
    ranks = Counter(f['rank'] for f in findings)
    mapped = sum(1 for r in rows if r['maps'])
    clip_items = D.clip_faces()
    sources = [('表情登记', 'standards/yukkuri-library/expressions/registry.json'), ('表情索引与预设', 'standards/yukkuri-library/expressions/index.json'),
               ('各形态选用', 'standards/yukkuri-library/expressions/runtime.json'), ('认可记录', 'standards/yukkuri-library/provenance/standard-expressions.json'),
               ('演出行', 'standards/yukkuri-library/presentation/moments.json'), ('演出表情叠加', 'standards/yukkuri-library/presentation/expressions.json'),
               ('片段自带脸', 'standards/yukkuri-library/motions/variants/lore/recipe.json'), ('动作分级', 'standards/yukkuri-library/motions/tiers.json'),
               ('Java 发出点', 'src/main/java（文本扫描）'), ('情绪表', 'FaceMood.java')]
    sites_n = len(sites)
    dyn = sum(1 for s in sites if s['dynamic_face'])
    forms = Counter()
    for e in index:
        if not e['frame_of']:
            for m in e['models']:
                forms[m] += 1
    form_rows = ''.join(f'<tr><td>{E(m)}</td><td>{n}</td></tr>' for m, n in sorted(forms.items()))
    link_html = ''.join(f'<li>{l}</li>' for l in links)
    return (f'<h2>数量</h2><ul><li>登记表情 <b>{len(reg)}</b> 项（含 {len(reg)-sum(kinds.values())} 个 B 帧）：'
            + '、'.join(f'{D.KIND_LABEL[k]} {n}' for k, n in kinds.items()) + f'（不含 B 帧）</li>'
            f'<li>演出行 <b>{len(rows)}</b> 行，其中 {mapped} 行被 behaviors/reactions/groups/conditions 映射；片段自带脸时间线 <b>{len(clip_items)}</b> 条</li>'
            f'<li>Java 反应发出点 <b>{sites_n}</b> 处（脸是变量或表达式的 {dyn} 处）</li>'
            f'<li>不一致 <b>{len(findings)}</b> 条：' + '、'.join(f'{RANK[r][0]} {n}' for r, n in sorted(ranks.items())) + '</li></ul>'
            f'<h2>怎么看</h2><ul><li>“表情”：按情绪族看每张脸的图、含义、情绪、双帧、哪些形态可选、用在哪。</li>'
            f'<li>“固定演出”：每一行演出的动作、tempo、时长、脸时间线（带图）、符号／粒子／声音与映射，点播放即在本页看实时效果。</li>'
            f'<li>“片段自带脸”：不经过演出行的片段脸时间线。</li><li>“不一致”：Java 绕开配置的地方，可筛选。</li></ul>'
            f'<h2>数据来源</h2><ul>' + ''.join(f'<li>{k}：<code>{E(v)}</code></li>' for k, v in sources)
            + f'</ul><h2>相关页面</h2><ul>{link_html}</ul>'
            f'<h2>重新生成</h2><p><code>python scripts/preview.py face-catalog</code>（加 <code>--refresh-renders</code> 重绘无预设脸的实绘图）。'
            f'本页只读取源，不改游戏代码和数据。</p>'
            f'<details><summary>各形态可选表情数（共 {len([e for e in index if not e["frame_of"]])} 张非 B 帧）</summary><table style="width:auto"><tr><th>形态</th><th>可选</th></tr>{form_rows}</table></details>')


def build(stage, render, cache, refresh, entries, links):
    index = D.face_index()
    rows = D.moment_rows()
    findings = A.audit(index, rows)
    have = thumbs(stage, index, render, cache, refresh)
    sites = D.reaction_sites(frozenset(D.registry()))
    tabs = [('overview', '总览'), ('faces', '表情'), ('moments', '固定演出'), ('clips', '片段自带脸'), ('audit', '不一致')]
    contents = dict(overview=overview_tab(index, rows, findings, sites, links), faces=faces_tab(index, have),
                    moments=moments_tab(rows, have, entries), clips=clips_tab(have, entries), audit=audit_tab(findings))
    nav = '<div class="tabs">' + ''.join(f'<button data-t="{k}" onclick="tab(\'{k}\')">{v}</button>' for k, v in tabs) + '</div>'
    sections = ''.join(f'<section class="tab" id="t-{k}">{contents[k]}</section>' for k, _ in tabs)
    (stage/'findings.json').write_text(json.dumps(findings, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')
    return f'<style>{CSS}</style>{nav}{sections}<script>{JS}</script>', dict(index=index, rows=rows, findings=findings, sites=len(sites))
