"""Page builder for `preview.py presentation-atoms`: the proposed atom / assembly / classification model shown over the real data.

Tabs: atoms and the one rule, classification axes, form x capability matrix, emotion families, worked examples (same emotion on
different forms and stats, playable), the 168 audit findings re-sorted, migration packages and the checker. Design text lives in
.local/refactor/designs/presentation-atoms.md; this page shows what the data says.
"""
import html
import json
from collections import Counter, defaultdict

import build_face_catalog as F
import face_catalog_audit as A
import face_catalog_data as D
import presentation_atoms_data as P

E = html.escape

CSS = F.CSS + '''
.flow{display:flex;flex-wrap:wrap;gap:8px;align-items:stretch;margin:10px 0}
.flow .box{background:#2c2c2c;border:1px solid #555;border-radius:6px;padding:8px 10px;min-width:170px;max-width:290px;font-size:13px}
.flow .box b{display:block;margin-bottom:3px;color:#8cf}.flow .arrow{align-self:center;font-size:22px;color:#888}
.rule{border-left:5px solid #6aa84f;background:#26302a;padding:8px 12px;margin:10px 0;max-width:980px}
td.ok{background:#1f3a1f;text-align:center}td.no{background:#3a1f1f;text-align:center;color:#c88}td.dot{text-align:center}
.matrix th.v{writing-mode:vertical-rl;white-space:nowrap;height:130px;padding:4px}
.matrix td,.matrix th{font-size:12px;padding:3px 5px}
.hard{background:#7b2d2d}.soft{background:#2d527b}.over{background:#6b5a1f}
.k{display:inline-block;padding:0 7px;border-radius:9px;font-size:12px;color:#fff}
.hold{display:flex;gap:14px;flex-wrap:wrap;margin:6px 0}.hold div{background:#2c2c2c;border:1px solid #444;border-radius:6px;padding:4px 10px;font-size:13px}
.fb{color:#f6b26b}
'''


def box(title, text):
    return f'<div class="box"><b>{E(title)}</b>{text}</div>'


def overview_tab():
    atoms = [
        ('脸', '<code>expressions/registry.json</code>：ID、双帧、情绪族、梯子档位（现在分散在 FaceMood／FaceGate／CourseFaces）'),
        ('动作片段', '片段数据：长度、循环、标记点；带 <code>requires</code> 能力标签与 <code>base</code> 回退（现在分在 YukkuriAction 枚举与片段数据两处）'),
        ('脸时间线', '<code>[t, 脸]</code>，只写在片段或演出行的一步里；平静回落与过程阶段不再另存'),
        ('提示', '符号／粒子／声音，演出行的步字段；EmoteCue 的特例进数据'),
        ('停留', '<code>holds.json</code> 三档范围；行写 <code>hold</code> 档位，Java 不传 Tier 与 tick'),
        ('循环', '片段属性，行继承，不在调用里写'),
    ]
    flow = ''.join(box(a, t) for a, t in atoms)
    pipeline = (box('演出行（装配）', '步骤＝片段＋tempo＋幅度＋脸时间线＋提示；加 <code>hold</code>、<code>requires</code>、情绪族与强度、<code>lean</code>（哪项数值驱动）')
                + '<div class="arrow">&rarr;</div>'
                + box('选择器', '语义 ID（如 <code>fear.startled</code>）＋ 事实 → 行。条件只用固定词汇：能力标签、成长阶段、身体状态、数值档、是否被目击、关系')
                + '<div class="arrow">&rarr;</div>'
                + box('一个入口', '<code>Performances.play(身体, "语义ID", 事实)</code>：Java 只许传语义 ID 和事实，不许写脸、片段、时长、Tier 的字面量；台词事件与演出 ID 分开'))
    return ('<h2>六个原子，各只在一处定义</h2><div class="flow">' + flow + '</div>'
            '<h2>装配与调用</h2><div class="flow">' + pipeline + '</div>'
            '<div class="rule"><b>唯一规则</b>：代码想要一段表现，只说“什么情绪族、什么情境（语义 ID）”和当前的事实；脸、动作、时长、符号、能不能演、缺能力怎么回退，全部由数据与共享层决定。'
            '同一情绪在不同形态、不同数值下的差异是数据里的选择规则，不是调用点各写各的。</div>'
            '<h2>三层优先级（沿用 FacePrecedence，表进数据）</h2><ul>'
            '<li><b>身体状态覆盖</b>（硬覆盖）：僵硬、濒死、发作、被按住/被拎、窒息、疼痛……整段替换，不参与选择；现在写死在 PresentationArbiter。</li>'
            '<li><b>演出</b>（选择器选出的行）：反应、行为、活动，带数值驱动的停留与梯子档位。</li>'
            '<li><b>底色</b>：片段自带脸、疲倦、饥饿等持续状态。</li></ul>'
            '<p class="note">本页每个标签都由真实数据算出：能力矩阵来自 24 个形态的片段集合与 lore 配方的 <code>groups</code>，情绪族来自注册表与 FaceMood，审计重分类来自上一页的 168 条发现。</p>')


AXES = [
    ('1', '形体结构', 'hard', '硬门（能不能）',
     '<code>requires</code> 标签：辫子、帽子、尾巴、翅膀、颊囊、帽船、家油体型、缩减体型（稀毛／歪脸／豆形）。在<b>行为选择处</b>先判，演出层只做覆盖检查。',
     '魔理沙 210 个片段、灵梦 152、家油 109–112、豆形 128：<code>aquatic_marisa</code> 43 个片段只有 1 个形态有；<code>marisa_hat</code> 10 个、<code>marisa_braid</code> 5 个同理。'),
    ('2', '成长阶段', 'hard', '硬门＋软选脸',
     '<code>stage</code> 事实（赤体／幼体／成体）。动作与行为按阶段门控；同一情绪的脸按阶段取梯子档位。',
     '<code>panicFace()</code>：新生儿哭、虚弱含泪、其余受惊；<code>breeding</code>/<code>live_birth</code> 只成体；<code>FaceGate</code> 对幼体的上限不同。'),
    ('3', '身体状态', 'over', '覆盖层（压过演出）',
     '状态覆盖表：<code>状态 → 脸/动作、优先级、是否豁免 FaceGate</code>。不参与选择，整段替换。',
     'coldStiff 的 frozen、濒死 blank_cry、非油症 non_yukkuri_rave、被按住的 pin_cry、握持 pressed_cry、翻滚 flick_dull：PresentationArbiter 里 80 处字面量。'),
    ('4', '情绪族与强度', 'soft', '软选择（选哪一级）',
     '注册表给每张脸 <code>family</code> 与 <code>rung</code>；行写（族，强度），梯子按档位取脸；平静回落、梯子上限都读同一张梯子。',
     '现在有三份梯子：<code>FaceMood.calming</code>、<code>FaceGate.UPPER</code>、<code>CourseFaces.ROWS</code>，各写各的。'),
    ('5', '性格数值', 'soft', '软权重（偏多少）',
     '行写 <code>lean</code>（依恋／自制／胆量／亲和）；停留在档位范围内按 lean 取值；条件分流用数值档 <code>when</code>。',
     '<code>FaceTier.lean</code> 已是这样；<code>EmotionCourse.personal()</code> 只对 TERROR＋SHAKEN 做了一次，应推广为通用。'),
    ('6', '情境', 'soft', '感知门＋软选择',
     '是否被目击（目击原则：没看见就不反应）、野生/宠物、对象关系（主人／亲属／陌生）。感知由共享感知层判，选择器只读结果。',
     '<code>lead_stranger_on/off</code> 陌生人，<code>caregiver</code> 的亲疏，<code>hello</code> 的亲和度。'),
    ('7', '物种风格', 'soft', '视觉替换（不改动作）',
     '行的 <code>style_by</code>：捕食种换脸表、红瞳虎牙属贴图层。物种的行为系数（SpeciesTraits）作为数值修正，不是单独一条轴。',
     '<code>predator_faces</code>（closed_smile→happy…）；Remilia/Flandre 的 <code>expression_yield</code>。'),
]

FALLBACK = [
    ('片段缺失', '先走片段的 <code>base</code> 链（共享基础动作），再走家族默认行 <code>&lt;族&gt;.default</code>，最后 idle＋族默认脸；每个（形态，行）只记一次日志 <code>presentation_fallback</code>。不静默丢弃，不瞬移，不改成功状态。'),
    ('脸不在该形态可选', '按注册表 <code>face_fallback</code> 链退到同族低一档；现在 24 形态全覆盖，检查器保持为 0。'),
    ('硬门不满足', '行为层不会请求（有帽才会滑落、能繁殖才会生产）。演出层不回退，检查器核对“能请求的形态”都有数据。'),
    ('规则', '回退只许下降到更基础的动作，不许换情绪；重试必须改变条件（AGENTS.md：手段而非关卡）。'),
]


def axes_tab(matrix):
    rows = ''
    for n, name, cls, kind, how, cases in AXES:
        rows += (f'<tr><td>{n}</td><td><b>{name}</b></td><td><span class="k {cls}">{kind}</span></td><td>{how}</td><td>{cases}</td></tr>')
    fb = ''.join(f'<tr><td><b>{k}</b></td><td>{v}</td></tr>' for k, v in FALLBACK)
    return ('<p class="note">分类依据：先问“这是能力（做不做得到）、身体状态（被迫的）、还是偏好（做得怎样）”。能力是硬门，且在行为选择处判，不在演出里补；'
            '身体状态是覆盖层；其余是软选择，必须落到数值或事实上，才能数据化。</p>'
            '<table><thead><tr><th></th><th>轴</th><th>性质</th><th>怎么落到数据</th><th>真实依据（目录与代码）</th></tr></thead><tbody>' + rows + '</tbody></table>'
            '<h2>缺能力时的回退</h2><table><tbody>' + fb + '</tbody></table>'
            '<h2>两类演出，两种覆盖要求</h2><ul><li><b>情绪反应</b>（害怕、悲伤、开心…）：任何形态都可能被请求，所以<b>24 个形态都必须有</b>，检查器逐形态核对。</li>'
            '<li><b>能力绑定演出</b>（帽子、辫子、生产、划船）：只由已判过能力的行为请求，覆盖要求是“能请求的形态都有”。</li></ul>')


def matrix_tab(matrix, caps, partial):
    groups = [g for g in caps if g != 'all']
    head = ''.join(f'<th class="v">{E(P.GROUP_LABEL.get(g, g))}（{len(caps[g]["clips"])}片段）</th>' for g in groups)
    body = ''
    for m in matrix:
        cells = ''.join(f'<td class="{"ok" if m["member"][g] else "dot"}">{"●" if m["member"][g] else ""}</td>' for g in groups)
        body += (f'<tr><td><a href="../player.html?entry=model-{E(m["id"])}">{E(m["name"])}</a> <span class="dim">{E(m["id"])}</span></td>'
                 f'<td>{E(m["group"])}</td>{cells}<td class="num">{m["clips"]}</td><td class="num">{m["playable"]}/{len(D.moments()["moments"])}</td></tr>')
    cls = P.clip_class()
    universal = sum(len(v) for k, v in cls.items() if len(k) == len(matrix))
    limited = sum(len(v) for k, v in cls.items() if len(k) < len(matrix))
    only_one = sum(len(v) for k, v in cls.items() if len(k) == 1)
    partial_rows = ''.join(
        f'<tr><td><b>{E(r)}</b></td><td>{len(ok)}/{len(matrix)}</td><td>{E("、".join(missing))}</td><td>{E("、".join(clips))}</td></tr>'
        for r, ok, missing, clips in partial)
    return (f'<p class="note">来自 24 个形态的片段集合与 lore 配方的 <code>groups</code>。共 {universal+limited} 个片段：{universal} 个所有形态都有，{limited} 个只部分形态有（其中 {only_one} 个只有一个形态有，多为魔理沙帽船与辫子）。'
            '圆点＝该形态属于这个能力组。右侧是该形态用自己的片段能直接播放的演出行数。</p>'
            f'<table class="matrix"><thead><tr><th>形态</th><th>类别</th>{head}<th>片段数</th><th>可直接播放的行</th></tr></thead><tbody>{body}</tbody></table>'
            f'<h2>有形态不能直接播放的演出行 <span class="dim">{len(partial)}</span></h2>'
            '<p class="note">这些行目前由行为层的门挡住，没有回退；新模型要求：硬门类（帽子、生产、划船）保持由行为层门控，非硬门类（如 <code>behavior_cold_shiver</code>、<code>behavior_hat_slipping</code>、各种呼唤）必须给回退或补片段。</p>'
            '<table><thead><tr><th>演出行</th><th>能播</th><th>不能播的形态</th><th>缺的片段</th></tr></thead><tbody>' + partial_rows + '</tbody></table>')


def families_tab(index, have):
    fam, pending = P.faces_by_family(index)
    body = ''
    for name in P.FAMILY_ORDER:
        rows = fam.get(name)
        if not rows:
            continue
        cards = ''
        for e in rows:
            near = f'<div class="dim">近似：{E("、".join(o for o, _ in e["near"][:2]))}</div>' if e['near'] else ''
            val = f'{e["valence"]:+.1f}' if e['valence'] is not None else '—'
            cards += (f'<div class="face">{F.face_img(e["id"], have)}<div class="id">{E(e["id"])}</div><div class="lab">{E(e["label"])}</div>'
                      f'<div>{F.mood_chip(e["mood"])}<span class="dim">档位 {val}</span></div>{near}</div>')
        body += f'<h2>{E(name)} <span class="dim">{len(rows)}</span></h2><div class="grid">{cards}</div>'
    pend = ''.join(f'<tr><td><b>{E(i)}</b></td><td>{E(a)}</td><td>{E(b)}</td><td>{E(c)}</td></tr>' for i, a, b, c in pending)
    dups = [(e['id'], e['near']) for e in index if e['near'] and not e['frame_of']]
    seen, dup_html = set(), ''
    for face, near in dups:
        key = tuple(sorted([face] + [o for o, _ in near]))
        if key in seen:
            continue
        seen.add(key)
        dup_html += f'<li>{E(" / ".join(key))}：{E("、".join(sorted({w for _, w in near})))}</li>'
    return ('<p class="note">现状：脸的“族”只写在预设的艺术分组里（共 8 组，其中“特殊状态”一组放了 29 张），情绪在 Java 的 FaceMood 表里，两边对不上。'
            '新模型：注册表给每张脸两个属性——<b>族</b>（它表达什么）和<b>情境</b>（身体在什么处境下才显示它，如被按住、濒死）；梯子档位 <code>rung</code> 也写在注册表里，'
            '替换 FaceMood／FaceGate／CourseFaces 的三份表。下面按当前艺术分组排列，档位取自 FaceMood 的愉悦度。</p>' + body +
            f'<h2>族与情绪对不上，待归类 <span class="dim">{len(pending)}</span></h2><p class="note">例如 pin_cry、tongue_cry 在“特殊状态”，实际表达悲伤，只是情境是被按住；这类应分成（族＝悲伤，情境＝被按住）。</p>'
            '<table><thead><tr><th>脸</th><th>现在的艺术分组</th><th>FaceMood</th><th>问题</th></tr></thead><tbody>' + pend + '</tbody></table>'
            f'<h2>相近或重复的脸</h2><p class="note">“完全相同”指眼、眉、嘴贴图与几何都相同；泪层与效果层不同的算不同的脸。完全相同的只留一张，调用处迁移后删除（不留别名，见标准表情规则）；眼位近的归同一族同一档，由梯子选一。</p><ul>{dup_html}</ul>')


def stats_html(holds, mood, tier):
    items = ''.join(f'<div>{E(label)}：<b>{ticks} tick</b>（{ticks/20:.1f} 秒）</div>' for label, ticks in holds)
    return f'<div class="hold"><span class="dim">脸的停留（{D.MOOD_LABEL.get(mood, mood)}，{tier} 档，由 lean 取值）</span>{items}</div>'


def example_block(example, rows_by_id, entries, have):
    row, per_form, holds = P.example_rows(example, rows_by_id, entries, D.moments()['predator_faces'], None)
    ident = example[0]
    head = '<tr><th>形态</th><th>动作与脸</th><th></th></tr>'
    body = ''
    for item in per_form:
        steps = ''
        for s in item['steps']:
            clip = f'<b>{E(s["clip"])}</b> {s["seconds"]:.2f}s' if s['ok'] else f'<span class="fb">✗ {E(s["clip"])}（该形态没有）→ 回退 {E(s["fallback"])}</span>'
            faces = F.timeline_html(s['faces'], have, s['seconds']) if s['faces'] else '<span class="dim">沿用片段/状态脸</span>'
            steps += f'<div class="step">{clip}{faces}</div>'
        from build_player_entries import moment_entry_id
        ident_e = moment_entry_id(row['id'])
        play = (f'<button class="play" data-src="{E(F.player_url(ident_e, item["form"]))}" onclick="play(this)">&#9654; 播放</button>'
                if item['playable'] else '<span class="dim">放映室无此形态</span>')
        body += f'<tr><td>{E(item["name"])}<br><span class="dim">{E(item["group"])}</span></td><td>{steps}</td><td>{play}</td></tr>'
    return (f'<h2 id="{ident}">{E(example[1])}</h2><p class="note">演出行 <code>{E(row["id"])}</code>（总长 {row["seconds"]:.2f}s）。{E(example[6])}</p>'
            f'{stats_html(holds, example[3], example[4])}<table><thead>{head}</thead><tbody>{body}</tbody></table>')


def examples_tab(rows_by_id, entries, have):
    intro = ('<p class="note">每个例子是同一个演出行，在不同形态上逐步骤解析：动作有没有、缺了回退到什么、脸时间线（捕食种经 predator_faces 换脸）、停留由数值档取多长。'
             '点“播放”在本页展开放映室的实时播放器（带形态参数）。回退行显示的是新模型的规则，当前游戏尚未实现回退。</p>')
    return intro + ''.join(example_block(e, rows_by_id, entries, have) for e in P.EXAMPLES)


def audit_tab(findings):
    groups = P.reclassified(findings)
    total = len(findings)
    body = f'<p class="note">上一页的 {total} 条发现，按新模型重新归类：每一类说明它变成什么（数据行、共享层查表、保留的选择规则、删除的重复原子）。事件重载按“跨文件数、是否同处按数值分流”预分三桶，是初判，落地时逐处复核。</p>'
    summary = ''
    for cid, title, becomes, owner, _ in P.CATEGORIES:
        items = groups.get(cid, [])
        summary += f'<tr><td><a href="#cat-{cid}">{cid}</a></td><td>{E(title)}</td><td>{len(items)}</td><td>{E(owner)}</td><td>{E(becomes)}</td></tr>'
    body += '<table><thead><tr><th></th><th>新分类</th><th>条数</th><th>落点</th><th>变成什么</th></tr></thead><tbody>' + summary + '</tbody></table>'
    stats = P.event_stats()
    for cid, title, becomes, owner, _ in P.CATEGORIES:
        items = groups.get(cid, [])
        if not items:
            continue
        extra = ''
        if cid.startswith('C5'):
            extra = '<p class="note">' + '；'.join(f'{E(i["ids"][0])}（{stats[i["ids"][0]][0]} 处／{stats[i["ids"][0]][1]} 个文件）' for i in items) + '</p>'
        body += (f'<h2 id="cat-{cid}">{cid} {E(title)} <span class="dim">{len(items)} 条 · {E(owner)}</span></h2><p class="note">{E(becomes)}</p>{extra}'
                 f'<details><summary>逐条（{len(items)}）</summary>' + ''.join(F.finding_html(f) for f in items) + '</details>')
    return body


PACKAGES = [
    ('P0', '数据基座', '注册表加 family／rung／情境；新增 holds.json；YukkuriAction 删时长循环改读 ClipMarkers；检查器上线，基线＝现状只降不升', '中', '否（只改长度，冒烟＋CI）', 'C1 C6'),
    ('P1', '入口与选择器', '共享 Performances.play、事实词汇、回退链与日志；迁移“害怕”一条链（含 PredatorLife 的片段不一致与四条时长字面量）', '中', '是：害怕链', 'C2'),
    ('P2', '身体状态覆盖表', 'PresentationArbiter 的 80 处姿态/状态→脸变成数据表，仲裁器读表；外观应与现在等价', '大', '冒烟＋抽检（被按住、握持、濒死、冻僵）', 'C3'),
    ('P3', '反应迁移（分情绪族，约 6 包）', '喜悦·问候与进食；悲伤·失亲与分离；生气·争执；惊吓·受惊与受击；害羞·羞愧；其余。每包拆事件重载，调用只传语义 ID', '大（每包中）', '每包都要试玩', 'C2 C5a C5b C5c C8'),
    ('P4', '活动脸提供者', '30 个文件的 activityFace／expression 提供者改为声明演出 ID', '中', '冒烟＋抽检', 'C4'),
    ('P5', '梯子与重复脸', 'FaceMood.calming／FaceGate／CourseFaces 改读注册表梯子；删完全重复的脸，合并眼位近的脸', '中', '是：平静回落与梯子', 'C7 C9'),
    ('P6', '清理与锁定', '删孤行、死键、过时说明；检查器基线归零后改为严格', '小', '否', 'C7'),
]


def plan_tab(sites):
    literal = Counter()
    ticks = 0
    for s in sites:
        if not s['dynamic_face']:
            literal[s['file'].split('mcyukkuri/', 1)[-1]] += 1
        if s['tick_value']:
            ticks += 1
    top = ''.join(f'<tr><td>{E(f)}</td><td>{n}</td></tr>' for f, n in literal.most_common(15))
    packs = ''.join(f'<tr><td><b>{a}</b></td><td>{E(b)}</td><td>{E(c)}</td><td>{E(d)}</td><td>{E(e)}</td><td>{E(f)}</td></tr>' for a, b, c, d, e, f in PACKAGES)
    return ('<h2>检查器：让它保持统一</h2><ul>'
            '<li><b>Java 侧</b>（接入 <code>check_architecture.py</code> 的新规则 <code>presentation-literal</code>）：共享层以外，禁止向 <code>showReaction／forceReaction／holdReaction／showAmbient／startReaction／struckReaction／showReactionDelayed</code> 传字面量脸 ID、整数 tick、<code>FaceTier.Tier</code>；禁止新增 <code>YukkuriAction</code> 时长；禁止在 <code>face()</code> 链里写脸 ID 字面量。</li>'
            '<li><b>基线</b>：<code>scripts/presentation_unified_allow.json</code> 记录每个文件现有字面量数，只降不升；新代码必须零。</li>'
            '<li><b>数据侧</b>（扩展 <code>check_face_fit.py</code>）：每个演出行×“能请求它的形态”都能解析（动作可用或有回退）；每张脸有 family＋rung；没有完全相同的脸；每个语义 ID 在选择器里可达；<code>--calming</code> 改读注册表梯子。</li>'
            '<li><b>导出</b>：<code>export_moments.py --check</code> 增加以上数据侧检查。</li></ul>'
            f'<h2>现状基线（用同一份扫描算出）</h2><p class="note">Java 反应调用 {len(sites)} 处，其中脸是字面量的 {sum(literal.values())} 处，写了 tick 字面量或常量的 {ticks} 处。字面量最多的文件：</p>'
            f'<table style="width:auto"><thead><tr><th>文件</th><th>字面量脸</th></tr></thead><tbody>{top}</tbody></table>'
            '<h2>迁移包（顺序）</h2><table><thead><tr><th></th><th>包</th><th>内容</th><th>成本</th><th>要试玩吗</th><th>清掉的审计类</th></tr></thead><tbody>' + packs + '</tbody></table>')


def build(stage, render, cache, refresh, entries, links):
    index = D.face_index()
    rows = D.moment_rows()
    findings = A.audit(index, rows)
    have = F.thumbs(stage, index, render, cache, refresh)
    sites = D.reaction_sites(frozenset(D.registry()))
    matrix = P.form_matrix()
    caps = P.capability_groups()
    partial = P.partial_rows()
    rows_by_id = {r['id']: r for r in rows}
    tabs = [('overview', '原子与规则'), ('axes', '分类轴'), ('matrix', '形态×能力'), ('families', '情绪族'), ('examples', '装配示例'),
            ('audit', '审计重分类'), ('plan', '检查器与迁移包')]
    contents = dict(overview=overview_tab() + '<h2>相关页面</h2><ul>' + ''.join(f'<li>{l}</li>' for l in links) + '</ul>',
                    axes=axes_tab(matrix), matrix=matrix_tab(matrix, caps, partial), families=families_tab(index, have),
                    examples=examples_tab(rows_by_id, entries, have), audit=audit_tab(findings), plan=plan_tab(sites))
    nav = '<div class="tabs">' + ''.join(f'<button data-t="{k}" onclick="tab(\'{k}\')">{v}</button>' for k, v in tabs) + '</div>'
    sections = ''.join(f'<section class="tab" id="t-{k}">{contents[k]}</section>' for k, _ in tabs)
    reclass = {cid: [f['title'] for f in items] for cid, items in P.reclassified(findings).items()}
    (stage/'reclassified.json').write_text(json.dumps(reclass, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')
    return f'<style>{CSS}</style>{nav}{sections}<script>{F.JS}</script>', dict(findings=findings, groups=P.reclassified(findings))
