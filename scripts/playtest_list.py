"""Map current TODO items to museum scenes by ID or number.

Markdown on stdout lists open items changed between the last played and installed runtime. Menu JSON lists all
failed retests and items ready for playtest, marking the items from that diff as fresh, and the verdict record that
judges each row now; scenes the player only watches stay out of it and are accepted from their demo on the review inbox
instead (lead.md).

    <py> scripts/playtest_list.py [--since <commit>] [--until <commit>] [--menu-json PATH] [--scenes-json PATH]
                                  [--demo-needed]

Only hands-on scenes (player given an item or listed in `museum_scenarios.HANDS_ON`) enter `--menu-json`, filtered to
the latest two feedback rounds in `docs/TODO.md` plus manual inbox `playtest` cards. A verdict belongs to what it judged
(`resolve_verdict`): a demo's recorded video stays judged until a newer video replaces it, and a hands-on card's runtime
verdict carries over to another runtime with identical game content. Watch hints come from
`scripts/playtest_watch.json` (<= 30 Chinese chars, no quoted raw dialogue). `--demo-needed` prints watch-only
ready scenes lacking a demo recorded at or after the installed runtime commit (checked via `git merge-base`), plus
scenes whose current demo fails and whose own TODO clause records a landed fix newer than that verdict; a grouped
clause whose fix cannot be isolated to the scene is reported on stderr but not listed.
"""
import argparse
import difflib
import functools
import json
import re
import subprocess
import sys
from datetime import datetime
from pathlib import Path

# The review server runs windowless (pythonw); without this every git call flashes a console window on the desktop.
NO_WINDOW = {'creationflags': subprocess.CREATE_NO_WINDOW} if sys.platform == 'win32' else {}

sys.dont_write_bytecode = True
HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

# `已接入待试玩` now comes only from playtest cards the user asked for; the TODO itself waits for the life-area runs.
STATUSES = ('已接入待试玩', '已接入待自动测', '部分接入', '复测失败', '数值通过·演出待补')
RANK = {'复测失败': 0, '已接入待试玩': 1, '已接入待自动测': 2, '部分接入': 3, '数值通过·演出待补': 4}
FIX_COMMIT = re.compile(r'\b[0-9a-f]{7,12}\b')
CLAUSE = re.compile(r'[。；\n]')
MENU = ('复测失败', '已接入待试玩')
# Dashed or compact, with Chinese text allowed alongside the number but no enclosing identifier or path.
SCENE_NUMBER = re.compile(r'(?<![A-Za-z0-9_/-])(?<![A-Za-z0-9_]\.)([A-Z]{1,2})-?([0-9]{2})'
                          r'(?![A-Za-z0-9_/-]|\.[A-Za-z0-9_])')
PLAY_DIR = Path('.local/experimental-map/play-museum')
WATCH_FILE = HERE / 'playtest_watch.json'
WATCH_MAX = 30
FEEDBACK_TITLE = re.compile(r'^(\d{4}-\d{2}-\d{2}).*反馈')
APPEARANCE_TITLE = re.compile(r'^(?:美术|放映室)')
APPEARANCE_POINTERS = ('待看页', '待你查看', '放映室')


def main_root():
    """The main checkout (holds .local); a worktree shares its git directory."""
    common = subprocess.run(['git', '-C', str(HERE), 'rev-parse', '--path-format=absolute', '--git-common-dir'],
                            capture_output=True, text=True, **NO_WINDOW, check=True).stdout.strip()
    return Path(common).parent


ROOT = main_root()


@functools.cache  # commit-addressed, so immutable; the review server reuses it across page loads
def git_show(commit, path):
    r = subprocess.run(['git', '-C', str(HERE), 'show', f'{commit}:{path}'], capture_output=True, text=True, **NO_WINDOW, encoding='utf-8')
    if r.returncode:
        sys.exit(f'git show {commit}:{path} failed: {r.stderr.strip()}')
    return r.stdout


def sessions():
    """[(session id, session json dict)] oldest first."""
    suffix = '.session.json'
    return [(p.name[:-len(suffix)], json.loads(p.read_text(encoding='utf-8-sig'))) for p in sorted((ROOT / PLAY_DIR).glob('*' + suffix))]


def last_played(until):
    """(session id, runtime commit) of the newest session that ran a runtime other than the installed one, else None.
    Launching writes a session for the installed runtime, so skipping those keeps what changed since the previous
    played version marked fresh after the launch too."""
    for sid, data in reversed(sessions()):
        if data['runtimeConfig']['commit'] != until:
            return sid, data['runtimeConfig']['commit']
    return None


def installed_commit():
    return json.loads((ROOT / '.local/experimental-map/museum-runtime.json').read_text(encoding='utf-8-sig'))['commit']


def todo_items(text):
    """[(title, text)] of the TODO: top-level bullets and two-space nested bullets, each with its continuation lines.
    A nested item takes the parent's bold title. Headings, table rows and blank lines end an item."""
    items, title, cur = [], '', None

    def close():
        nonlocal cur
        if cur is not None:
            items.append((cur[0], ' '.join(cur[1]).strip()))
        cur = None

    for line in text.splitlines():
        if re.match(r'(  )?- ', line):
            close()
            body = line.lstrip()[2:]
            if not line.startswith(' '):
                m = re.match(r'\*\*(.+?)\*\*', body)
                title = m.group(1) if m else body[:30]
            cur = (title, [body])
        elif not line.strip() or line.startswith(('#', '|')):
            close()
        elif cur is not None and line.startswith(' '):
            cur[1].append(line.strip())
    close()
    return items


def status_of(text):
    hits = [(text.find(s), s) for s in STATUSES if s in text]
    return min(hits)[1] if hits else None


def appearance_only(item):
    """Whether an item is pure appearance, judged on the preview inbox (see lead.md) and never by playing:
    a 美术…／放映室… title, or text that points the user at 待看页／待你查看／放映室 for its verdict."""
    title, text = item
    label = text.split('：', 1)[0]
    return bool(APPEARANCE_TITLE.match(label) or APPEARANCE_TITLE.match(title)) or any(p in text for p in APPEARANCE_POINTERS)


def norm(s):
    """Comparison form of a title/label: links keep their label, dates and punctuation vanish."""
    s = re.sub(r'\[([^\]]*)\]\([^)]*\)', r'\1', s)
    s = re.sub(r'\d{1,2}-\d{1,2}', '', s)
    return re.sub(r'[^\w\u4e00-\u9fff]+', '', s).lower()


def item_key(title, text):
    """Identity of an item across TODO reworks: the bold title of a top-level bullet, else its leading label.
    A label that only carries a status or a run note says nothing; the parent title identifies the item."""
    if text.startswith('**'):
        return norm(title)
    label = text.split('：', 1)[0]
    if any(s in label for s in STATUSES) or any(w in label for w in ('本机冒烟', '非验收', '版本待核实')) or len(norm(label)) < 4:
        return norm(title)
    return norm(label)


def overlap(a, b):
    return difflib.SequenceMatcher(None, a, b, autojunk=False).find_longest_match(0, len(a), 0, len(b)).size


def resolve(item, current):
    """The current item that says the same thing, or None (deleted or reworded beyond recognition)."""
    until_text = item[1]
    for c in current:
        if c[1] == until_text:
            return c
    key = item_key(*item)
    hits = [c for c in current if item_key(*c) == key]
    inside = [c for c in current if len(item_key(*c)) >= 6 and item_key(*c) in norm(until_text)]
    for pool in (inside, [c for c in hits if status_of(c[1]) in RANK]):
        if len(pool) == 1:
            return pool[0]
    best = sorted(((overlap(key, item_key(*c)), c) for c in current), key=lambda p: -p[0])[:2]
    if len(best) == 2 and best[0][0] >= 6 and best[0][0] > best[1][0]:
        return best[0][1]
    return hits[0] if hits else None


@functools.cache  # commit-addressed, so immutable; the review server reuses it across page loads
def scene_ids_at(commit):
    listed = subprocess.run(
        ['git', '-C', str(HERE), 'ls-tree', '-r', '--name-only', commit, '--',
         'scripts/museum_scenarios.py', 'scripts/museum_scenarios_parts'],
        capture_output=True, text=True, **NO_WINDOW, encoding='utf-8', check=True,
    ).stdout.splitlines()
    paths = [p for p in listed if p.endswith('.py')] or ['scripts/museum_scenarios.py']
    return {sid for path in paths for sid in re.findall(r"^add\('([a-z0-9_]+)'", git_show(commit, path), re.M)}


def display_name(hit):
    """Nested items show their own leading label; the parent's bold title only when the label says nothing."""
    title, text = hit
    if text.startswith('**'):
        return title
    label = text.split('：', 1)[0]
    return label if 8 <= len(label) <= 30 and '｜' not in label and not any(s in label for s in STATUSES) else title


def load_watch():
    """Scene id -> the short, hand-written 看点 (scripts/playtest_watch.json), the only hint source."""
    return json.loads(WATCH_FILE.read_text(encoding='utf-8-sig'))


def load_museum():
    """Scene labels by ID, IDs by scene number, and the field and scene order."""
    import museum_scenarios as ms
    from museum_fields import FIELDS
    scenes = {s.id: (f.title, s.label) for f in FIELDS for s in f.scenarios}
    numbers = {s.number: s.id for s in ms.S}
    return scenes, numbers, [(f.title, [s.id for s in f.scenarios]) for f in FIELDS]


def scene_named(name):
    """The museum scene an inbox card or a document names: its id itself or its number (`WT-13`). Read through the module
    each time: the review server swaps it when a scene source changes."""
    import museum_scenarios

    return (next((s for s in museum_scenarios.S if s.id == name), None)
            or next((s for s in museum_scenarios.S if s.number == name), None))


def watch_only(scene_id):
    """Whether the player is handed nothing and asked to do nothing in this scene, so its demo is the whole show
    (museum_scenarios.HANDS_ON lists the scenes whose point needs the player's hand anyway). A scene number (`WT-13`) names
    the scene too. Read through the module each time: the review server swaps it when a scene source changes."""
    import museum_scenarios

    scene = scene_named(scene_id)
    return scene is not None and museum_scenarios.watch_only(scene) and scene.id not in carded_scenes()


def carded_scenes():
    """The scenes with a manual playtest card on the review inbox: the user checks them in game and the card's own verdict
    accepts them, so they need no demo and count as hands-on whatever their body."""
    return {scene.id for ident in inbox_cards() if (scene := scene_named(ident))}


def playtest_verdict(sid, until=None):
    """The verdict a scene's 通过／不通过 writes: the scene and the installed runtime's first nine digits (lead.md).
    The in-game rows (playtest.js) and a watch-only scene's demo card both use this id."""
    return f'playtest.{sid}.{(until or installed_commit())[:9]}'


def scene_refs(text, scenes, numbers):
    """Scene ids named by a backticked id or a scene number, dashed (TN-29) or compact (TN29)."""
    ids = [i for i in re.findall(r'`([a-z][a-z0-9_]*)`', text) if i in scenes]
    for letters, digits in SCENE_NUMBER.findall(text):
        number = f'{letters}-{digits}'
        if number in numbers:
            ids.append(numbers[number])
    return list(dict.fromkeys(ids))


@functools.cache  # the git common dir never changes
def inbox_items_path():
    common = subprocess.run(['git', '-C', str(HERE), 'rev-parse', '--path-format=absolute', '--git-common-dir'],
                            capture_output=True, text=True, **NO_WINDOW).stdout.strip()
    return Path(common).parent / '.local/previews/inbox/items.json' if common else None


def inbox_playtest_items():
    """The scenes to be played by hand, for the list in the game: `inbox/playtest.json` beside the review page's items (the
    page itself only carries cards with a film or pictures), then playtest cards still on the page, in card order."""
    path = inbox_items_path()
    items = []
    for source in (path.with_name('playtest.json'), path) if path else ():
        try:
            items += json.loads(source.read_text(encoding='utf-8'))
        except (OSError, ValueError):
            pass
    return [item for item in items if isinstance(item, dict) and item.get('kind') == 'playtest' and item.get('scene')]


def inbox_cards():
    return [item['scene'] for item in inbox_playtest_items()]


def inbox_scenes(scenes, numbers):
    """(scene id, card title) of the playtest cards on the review inbox of the main checkout, in card order."""
    out = []
    for item in inbox_playtest_items():
        scene = item['scene']
        sid = scene if scene in scenes else numbers.get(scene)
        if sid:
            title = re.sub(r'^[A-Z]{1,2}-?\d{2}\s*', '', item.get('title') or '')
            out.append((sid, re.sub(r'（[a-z0-9_]+）$', '', title)))
    return out


def recent_feedback(current, scenes, numbers):
    """(scene ids, item texts) of the two latest dated feedback rounds in the TODO (lead.md: only those get listed)."""
    rounds = {m[1] for title, _ in current if (m := FEEDBACK_TITLE.match(title))}
    keep = sorted(rounds)[-2:]
    texts = {text for title, text in current if (m := FEEDBACK_TITLE.match(title)) and m[1] in keep}
    return {i for t in texts for i in scene_refs(t, scenes, numbers)}, texts


def recent_ids(ids, text, recent):
    """The item's scenes inside the recent rounds; None when the item drops out of the list."""
    scene_set, texts = recent
    kept = [i for i in ids if i in scene_set]
    return kept if kept or (not ids and text in texts) else None


def build(since, until):
    old = {t for _, t in todo_items(git_show(since, 'docs/TODO.md'))}
    current = todo_items((ROOT / 'docs/TODO.md').read_text(encoding='utf-8'))
    scenes, numbers, field_order = load_museum()
    recent = recent_feedback(current, scenes, numbers)
    watch = load_watch()
    gone_pool = (scene_ids_at(since) | scene_ids_at(until)) - set(scenes)
    rows, unnamed, gone, skipped = {}, [], {}, []
    items = []
    for item in todo_items(git_show(until, 'docs/TODO.md')):
        text = item[1]
        if not status_of(text) or text in old:
            continue
        hit = resolve(item, current)
        if hit is None or status_of(hit[1]) not in RANK:
            skipped.append(item[0])
            continue
        if appearance_only(hit):
            continue
        if hit in items:
            continue
        title, ctext = hit
        status = status_of(ctext)
        tokens = list(dict.fromkeys(re.findall(r'`([a-z][a-z0-9_]*)`', ctext)))
        ids = recent_ids(scene_refs(ctext, scenes, numbers), ctext, recent)
        if ids is None:
            continue
        items.append(hit)
        name = display_name(hit)
        for token in tokens:
            if token in gone_pool:
                gone.setdefault(token, set()).add(name)
        if not ids:
            unnamed.append((name, status, ''))
            continue
        for i in ids:
            r = rows.setdefault(i, dict(watches=[watch[i]] if i in watch else [], status=status, watch_only=watch_only(i)))
            if RANK[status] < RANK[r['status']]:
                r['status'] = status
    fields = []
    for ftitle, sids in field_order:
        present = [i for i in sids if i in rows]
        if present:
            fields.append((ftitle, present))
    return dict(scenes=scenes, fields=fields, rows=rows, unnamed=unnamed, gone=gone, skipped=skipped, items=items)


def scene_rows(current, fresh_texts, scenes, numbers, field_order):
    """One row per scene: a performance several items point at shows once, with the worst status of its items,
    its one hand-written watch text and fresh if any item is fresh. `watch_only` marks a scene the player only watches."""
    order = {sid: i for i, sid in enumerate(sid for _, ids in field_order for sid in ids)}
    rows = []
    by_scene = {}
    recent = recent_feedback(current, scenes, numbers)
    watch = load_watch()
    for item in current:
        if appearance_only(item):
            continue
        _, text = item
        status = status_of(text)
        if status not in MENU:
            continue
        ids = recent_ids(scene_refs(text, scenes, numbers), text, recent)
        if ids is None:
            continue
        if not ids:
            continue
        for sid in ids:
            r = by_scene.setdefault(sid, dict(status=status, title=scenes[sid][1], watch=watch.get(sid, ''), fresh=False,
                                              watch_only=watch_only(sid),
                                              scenes=[dict(id=sid, label=scenes[sid][1], field=scenes[sid][0])]))
            if RANK[status] < RANK[r['status']]:
                r['status'] = status
            r['fresh'] = r['fresh'] or text in fresh_texts
    # New scenes outside the two feedback rounds are listed by the lead as playtest cards on the review inbox (lead.md).
    for sid, title in inbox_scenes(scenes, numbers):
        r = by_scene.setdefault(sid, dict(status='已接入待试玩', title=scenes[sid][1],
                                          watch=watch.get(sid, '') or title[:WATCH_MAX], fresh=False,
                                          watch_only=watch_only(sid),
                                          scenes=[dict(id=sid, label=scenes[sid][1], field=scenes[sid][0])]))
        r['fresh'] = True
    rows += list(by_scene.values())
    return sorted(rows, key=lambda row: (RANK[row['status']], not row['fresh'], order[row['scenes'][0]['id']]))


def menu(current, fresh_texts, scenes, numbers, field_order):
    """The in-game 待看 rows and the M menu: the scenes that need the player's own hand. A scene the player only watches
    is accepted from its demo on the review inbox instead (lead.md)."""
    return [row for row in scene_rows(current, fresh_texts, scenes, numbers, field_order) if not row['watch_only']]


def demo_digest(directory):
    path = directory/'digest.json'
    return json.loads(path.read_text(encoding='utf-8-sig')) if path.is_file() else {}


def demo_commit(directory):
    """The source commit a recorded demo under .local/previews/demo-<scene> was made from: the Colab job's meta, else the
    digest's recording. None when the recording kept none (a local run)."""
    meta = directory/'colab_meta.json'
    if meta.is_file():
        return json.loads(meta.read_text(encoding='utf-8-sig')).get('commit')
    return (demo_digest(directory).get('recording') or {}).get('commit')


def demo_current(commit, until):
    """Whether a demo's source commit carries the installed runtime's code: the runtime commit itself or a later one
    (demos are recorded from the branch's HEAD, which is usually ahead of the runtime)."""
    return bool(commit) and subprocess.run(
        ['git', '-C', str(HERE), 'merge-base', '--is-ancestor', until, commit], **NO_WINDOW).returncode == 0


@functools.cache  # a commit's time never changes
def commit_time(commit):
    r = subprocess.run(['git', '-C', str(HERE), 'log', '-1', '--format=%cI', commit],
                       capture_output=True, text=True, **NO_WINDOW)
    return r.stdout.strip() if not r.returncode else None


def commit_after(commit, verdict_ts):
    """The commit is an ancestor of HEAD and was made after the verdict; both times are parsed, so offsets compare."""
    if subprocess.run(['git', '-C', str(HERE), 'merge-base', '--is-ancestor', commit, 'HEAD'],
                      capture_output=True, **NO_WINDOW).returncode:
        return False
    made = commit_time(commit)
    try:
        return datetime.fromisoformat(made) > datetime.fromisoformat(verdict_ts)
    except (TypeError, ValueError):
        return False


def clause_scenes(clause, scenes, numbers):
    """Museum scene ids a clause names: a backticked id, a scene number, or a plain lowercase id."""
    return set(scene_refs(clause, scenes, numbers)) | (set(re.findall(r'[a-z][a-z0-9_]*', clause)) & scenes.keys())


def scene_fix(scene, verdict_ts, text, scenes, numbers):
    """fixed / unfixed / ambiguous for one TODO item and one scene. An item about no other scene is the scene's own
    segment (未做 anywhere or no post-verdict 修法 commit leaves it unfixed). In a grouped item only its one clause
    naming this scene alone may decide, and a 修法 there must carry the commit; the rest of the bullet never counts."""
    clauses = [c for c in CLAUSE.split(text) if c.strip()]
    refs = [clause_scenes(c, scenes, numbers) for c in clauses]
    if not any(scene in named for named in refs):
        return None
    if set().union(*refs) == {scene}:
        if '未做' in text:
            return 'unfixed'
        fixes = [c.split('修法', 1)[1] for c in clauses if '修法' in c]
        return 'fixed' if any(commit_after(h, verdict_ts) for s in fixes for h in FIX_COMMIT.findall(s)) else 'unfixed'
    single = [c for c, named in zip(clauses, refs) if named == {scene}]
    if not single:
        return 'ambiguous'
    if any('未做' in c for c in single):
        return 'unfixed'
    fix_clauses = [c for c in single if '修法' in c]
    if len(fix_clauses) != 1:
        return 'ambiguous'
    return 'fixed' if any(commit_after(h, verdict_ts)
                          for h in FIX_COMMIT.findall(fix_clauses[0].split('修法', 1)[1])) else 'unfixed'


def fix_state(scene, verdict_ts, items, scenes, numbers):
    """fixed if any item records a landed fix, else unfixed if one says the scene is 未做, else ambiguous: a grouped
    item names the scene but its fix cannot be isolated to it."""
    states = {s for _, text in items if (s := scene_fix(scene, verdict_ts, text, scenes, numbers))}
    return 'fixed' if 'fixed' in states else 'unfixed' if 'unfixed' in states else 'ambiguous' if states else 'none'


def fix_landed(scene, verdict_ts, items, scenes, numbers):
    """Whether the TODO records a fix for the scene after its demo's fail verdict (see fix_state)."""
    return fix_state(scene, verdict_ts, items, scenes, numbers) == 'fixed'


def demo_scenes():
    """The watch-only scenes waiting for playtest acceptance, in menu order: their demo is where the player accepts them."""
    current = todo_items((ROOT/'docs/TODO.md').read_text(encoding='utf-8'))
    return [row['scenes'][0]['id'] for row in scene_rows(current, set(), *load_museum()) if row['watch_only']]


def inbox_demos(previews):
    """Card ids of the demo collection on the review inbox, in card order."""
    try:
        items = json.loads((previews/'inbox/items.json').read_text(encoding='utf-8-sig'))
    except (OSError, ValueError):
        return []
    return [i['id'] for i in items if isinstance(i, dict) and str(i.get('id', '')).startswith('demo-')]


def verdict_stale(record, recorded):
    """The verdict is older than the card's video, so it reviewed a replaced recording (preview.demo_card)."""
    try:
        return bool(recorded) and datetime.fromisoformat(record['ts']) < datetime.fromisoformat(recorded)
    except (KeyError, TypeError, ValueError):
        return False


@functools.cache  # commit-addressed, so immutable
def content_paths(commit):
    """The paths the runtime package is built from: the CI Build trigger paths of build.yml, as update_museum_runtime reads
    them to judge whether a built runtime matches a checkout."""
    import update_museum_runtime

    return tuple(update_museum_runtime.build_paths(HERE, commit))


@functools.cache  # commit-addressed, so immutable
def same_content(a, b):
    """Whether two runtimes carry identical game content: no Build path differs between them. A commit this repository
    does not hold is never identical (a stale verdict then simply waits again)."""
    # Run at the repository root: the Build paths are root-relative.
    return subprocess.run(['git', '-C', str(ROOT), 'diff', '--quiet', a, b, '--', *content_paths(b)],
                          capture_output=True, **NO_WINDOW).returncode == 0


def runtime_matches(ident, until):
    """The record's runtime is the installed one, or was built from identical game content."""
    sha = ident.rsplit('.', 1)[1]
    return until.startswith(sha) or same_content(sha, until)


def resolve_verdict(scene, records, until=None, recorded=None):
    """The verdict record that judges this card's current content, else None while it waits. A demo card (`recorded`: when
    its video was recorded) shows the newest verdict made after that recording, whatever runtime judged it, and a replaced
    video waits again; a watch-only scene's demo carries the playtest id too, so both id families count. A hands-on card
    (`recorded` None) keeps the installed runtime's verdict and carries over one from a runtime with identical game content,
    so a runtime update alone never reopens it."""
    if recorded is None:
        until = until or installed_commit()
        found = [record for ident, record in records.items()
                 if ident.startswith(f'playtest.{scene}.') and runtime_matches(ident, until)]
    else:
        ids = [f'demo-{scene}'] + ([ident for ident in records if ident.startswith(f'playtest.{scene}.')]
                                   if watch_only(scene) else [])
        found = [records[ident] for ident in ids if ident in records and not verdict_stale(records[ident], recorded)]
    return max(found, key=lambda record: datetime.fromisoformat(record['ts']), default=None)


def demo_needed(until=None, previews=None, notes=None):
    """The watch-only scenes to record: those waiting for acceptance whose demo was not recorded on the installed
    runtime's code, then cards whose current demo fails and whose TODO fix is isolated to the scene and newer than the
    verdict. When `notes` is a list, the scenes left out because their TODO clause cannot be isolated are appended."""
    import review_verdicts

    until = until or installed_commit()
    previews = previews or ROOT/'.local/previews'
    current = todo_items((ROOT/'docs/TODO.md').read_text(encoding='utf-8'))
    scenes, numbers, _ = load_museum()
    accepting = demo_scenes()
    needed = [sid for sid in accepting
              if not (previews/f'demo-{sid}').is_dir() or not demo_current(demo_commit(previews/f'demo-{sid}'), until)]
    records = review_verdicts.latest(previews.parent/'reports/verdicts.jsonl')
    for ident in inbox_demos(previews):
        sid = ident[len('demo-'):]
        directory = previews/ident
        if sid in needed or not directory.is_dir() or not watch_only(sid):
            continue
        recorded = (demo_digest(directory).get('recording') or {}).get('recorded') or ''
        record = resolve_verdict(sid, records, until, recorded)
        if not record or record['verdict'] != 'fail':
            continue
        state = fix_state(sid, record['ts'], current, scenes, numbers)
        if state == 'fixed':
            needed.append(sid)
        elif state == 'ambiguous' and notes is not None:
            notes.append(sid)
    return needed


def life_areas_catalog():
    """The in-game scenes.json catalog: 「生活区」 only (other scenes stay reachable by /yukkuri go <number> and scripts)."""
    import museum_scenarios as ms

    by_id = {s.id: s for s in ms.S}
    scenes = [dict(id=s.id, label=s.label, tag=s.tag, watch=s.menu_text)
              for sid in ms.LIFE_AREAS if (s := by_id.get(sid)) is not None]
    return dict(format=1, groups=[dict(title='生活区', fields=[dict(id='life', title='生活区', scenes=scenes)])])


def menu_payload(since=None, until=None, cards_only=False):
    """The playtest list read from the current TODO (or only open inbox playtest cards when ``cards_only=True`` for the
    in-game playground menu): since defaults to the newest played session of another runtime (none: nothing is fresh),
    until to the installed runtime commit. `verdicts` maps each listed scene to the record that judges its card now
    (resolve_verdict); the inbox page shows that record under the row's own runtime verdict id."""
    import review_verdicts

    until = until or installed_commit()
    records = review_verdicts.latest(ROOT/'.local/reports/verdicts.jsonl')
    if cards_only:
        scenes, numbers, field_order = load_museum()
        order = {sid: i for i, sid in enumerate(sid for _, ids in field_order for sid in ids)}
        watch = load_watch()
        by_scene = {}
        for sid, title in inbox_scenes(scenes, numbers):
            r = by_scene.setdefault(sid, dict(status='已接入待试玩', title=scenes[sid][1],
                                              watch=watch.get(sid, '') or title[:WATCH_MAX], fresh=True,
                                              watch_only=watch_only(sid),
                                              scenes=[dict(id=sid, label=scenes[sid][1], field=scenes[sid][0])]))
            r['fresh'] = True
        items = []
        verdicts = {}
        for sid, row in sorted(by_scene.items(), key=lambda pair: order[pair[0]]):
            record = resolve_verdict(sid, records, until)
            if record and record.get('verdict') == 'pass':
                continue
            if (scene := scene_named(sid)) and scene.steps:
                row['watch'] = scene.menu_text
            items.append(row)
            if record:
                verdicts[sid] = record
        return dict(format=1, since=None, until=until, items=items, verdicts=verdicts)
    if since is None and (played := last_played(until)):
        since = played[1]
    current = todo_items((ROOT / 'docs/TODO.md').read_text(encoding='utf-8'))
    fresh_texts = {text for _, text in build(since, until)['items']} if since else set()
    items = menu(current, fresh_texts, *load_museum())
    for row in items:  # what to do there says more than the short hint
        if (scene := scene_named(row['scenes'][0]['id'])).steps:
            row['watch'] = scene.menu_text
    verdicts = {row['scenes'][0]['id']: record for row in items
                if (record := resolve_verdict(row['scenes'][0]['id'], records, until))}
    return dict(format=1, since=since, until=until, items=items, verdicts=verdicts)


def summary(d):
    n = {s: sum(1 for _, t in d['items'] if status_of(t) == s) for s in STATUSES if any(status_of(t) == s for _, t in d['items'])}
    parts = [f"{len(d['fields'])} 个场地 · {sum(len(s) for _, s in d['fields'])} 个场景 · {len(d['items'])} 条条目"]
    if n:
        parts.append('、'.join(f'{s} {n[s]}' for s in sorted(n, key=lambda s: RANK[s])))
    if d['unnamed']:
        parts.append(f"未指名场景 {len(d['unnamed'])} 条")
    if d['gone']:
        parts.append(f"已不存在场景 {len(d['gone'])} 个")
    return ' ｜ '.join(parts)


def markdown(d, since, until, played_from):
    out = [f'# 试玩清单：{since[:9]}（{played_from}）→ {until[:9]}（已装运行包）', '', summary(d), '']
    if not d['fields'] and not d['unnamed'] and not d['gone']:
        out = [f'# 试玩清单：{since[:9]}（{played_from}）→ {until[:9]}（已装运行包）', '',
               '这两个版本之间没有新增或变化的待试玩条目。']
    for ftitle, sids in d['fields']:
        out.append(f'## {ftitle}')
        out.append('')
        for i in sorted(sids, key=lambda i: RANK[d['rows'][i]['status']]):
            r = d['rows'][i]
            # A watch-only scene is accepted from its demo on the review inbox, not in game (lead.md).
            out.append(f"- {d['scenes'][i][1]}｜{r['status']}{'｜录像验收' if r['watch_only'] else ''}｜{'；'.join(r['watches'])}")
        out.append('')
    if d['gone']:
        out += ['## 其他', '']
        out += [f'- 已不存在的场景：{g}（条目「{"、".join(sorted(titles))}」）' for g, titles in d['gone'].items()]
        out.append('')
    return '\n'.join(out) + '\n'


def main():
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('--since', help='override the last-played commit')
    ap.add_argument('--until', help='override the installed runtime commit')
    ap.add_argument('--menu-json', type=Path, help='write the in-game playtest list')
    ap.add_argument('--scenes-json', type=Path, help='write the in-game scene catalog')
    ap.add_argument('--demo-needed', action='store_true',
                    help='print the watch-only scenes to record: no demo at the installed runtime, or a failed demo whose own TODO clause has a landed fix since')
    a = ap.parse_args()
    if a.demo_needed:
        notes = []
        if needed := demo_needed(a.until, notes=notes):
            print('\n'.join(needed))
        if notes:
            print(f'分组待办条目无法单独判断修法，暂不补录：{"、".join(notes)}', file=sys.stderr)
        return
    if a.scenes_json:
        catalog = life_areas_catalog()
        a.scenes_json.parent.mkdir(parents=True, exist_ok=True)
        a.scenes_json.write_text(json.dumps(catalog, ensure_ascii=False) + '\n', encoding='utf-8')
        print(f'catalog life_areas={len(catalog["groups"][0]["fields"][0]["scenes"])}')
        if not a.menu_json:
            return
    since, played_from = a.since, '--since'
    until = a.until or installed_commit()
    if not since:
        if played := last_played(until):
            since, played_from = played[1], f'会话 {played[0]}'
        elif not a.menu_json:
            sys.exit('no museum session of another runtime under .local/experimental-map/play-museum; pass --since <commit>')
    if a.menu_json:
        payload = menu_payload(since, until, cards_only=True)
        rows = payload['items']
        a.menu_json.parent.mkdir(parents=True, exist_ok=True)
        a.menu_json.write_text(json.dumps(payload, ensure_ascii=False) + '\n', encoding='utf-8')
        print(f'menu items={len(rows)} scenes={sum(len(row["scenes"]) for row in rows)} '
              f'fresh={sum(row["fresh"] for row in rows)}')
        return
    d = build(since, until)
    print(markdown(d, since, until, played_from), end='')
    for title, status, _ in d['unnamed']:
        print(f'待补场景（{status}）：{title}', file=sys.stderr)
    for title in d['skipped']:
        print(f'跳过（当前待办已无对应条目）：{title}', file=sys.stderr)


if __name__ == '__main__':
    main()
