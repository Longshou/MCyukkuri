#!/usr/bin/env python3
"""One table of the checks a change must pass: workers self-check and `pkg.py land` run the land gates here, CI runs the
ci gates here instead of a hand-copied command.

    <py> scripts/gates.py --changed origin/main            # every gate the branch's changes trigger
    <py> scripts/gates.py --changed origin/main --where ci # what CI runs
    <py> scripts/gates.py --changed origin/main --dry-run  # print the commands, run none
    <py> scripts/gates.py --where land --keep-going        # whole-tree health run: every land gate, all failures listed
    <py> scripts/gates.py --list                           # the whole table, nothing run

A gate is a name, the path globs or directory prefixes that select it (a bare `**` selects every change), the command,
where it runs (`land`, `ci`, both, or `none` to keep an unrunnable test in the table with its reason) and why it exists.
A gate runs when any changed path matches one of its triggers; `--changed` compares the merge base with HEAD plus the
working tree and untracked files. Without `--changed` every gate of the requested place runs (CI falls back to this when
its base commit is unknown). The first failing gate stops the run: one PASS/FAIL line per gate, the failed command's
output above it; `--keep-going` runs every selected gate anyway and ends with the failed gate names. `full_triggers`/
`full_cmd` let one gate widen to a whole-tree run (an incremental check would otherwise only look at the changed files).
"""
import argparse
import json
import re
import subprocess
import sys
import time
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
HERE = Path(__file__).resolve().parent

# The one presentation checker (scripts/check_presentation.py): face timelines and the face geometry they are measured with, the
# face registry against its files and emitters, the presentation atoms and classification; any Java change is in (Java emits faces,
# requests semantic ids and may not name an exclusive face).
PRESENTATION_SOURCES = ('standards/yukkuri-library/presentation/', 'standards/yukkuri-library/expressions/', 'standards/yukkuri-library/motions/',
                        'standards/yukkuri-library/interactions/toilet-contact/', 'standards/yukkuri-library/components/common/face.json',
                        'standards/yukkuri-library/body-standard/recipe.json', 'standards/yukkuri-library/provenance/standard-expressions.json',
                        'standards/yukkuri-library/subspecies/predator/assembled/remilia/animation-rig.json', 'src/main/java/',
                        'src/main/resources/assets/mcyukkuri/textures/entity/', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/',
                        'scripts/check_presentation.py', 'scripts/presentation_fit.py', 'scripts/face_catalog_data.py',
                        'scripts/presentation_atoms_data.py', 'scripts/face_usage.py', 'scripts/FaceUsage.java')
# Runtime face cards, expression textures and the renderer's layer table; a change runs scripts/check_face_layers.py before landing.
FACE_LAYER_SOURCES = ('src/main/resources/assets/mcyukkuri/yukkuri/', 'src/main/resources/assets/mcyukkuri/textures/entity/',
                      'src/main/resources/assets/mcyukkuri/yukkuri_presentation/face_library.json',
                      'src/main/java/io/github/longshou/mcyukkuri/pose/Skin.java',
                      'scripts/check_face_layers.py')
# The face-part standard reads the preset sources, the palette they are checked against and the runtime atlases.
FACE_PARTS_SOURCES = ('standards/yukkuri-library/expressions/', 'standards/yukkuri-library/tools/face_palette.py',
                      'standards/yukkuri-library/presentation/emotions.json',
                      'src/main/resources/assets/mcyukkuri/textures/entity/', 'src/main/resources/assets/mcyukkuri/yukkuri/',
                      'scripts/check_face_parts.py', 'scripts/face_parts_allow.json')
# Exported runtime data the pure Java unit tests load from their classpath; a change must rerun them (the MomentTest
# lesson: freshly exported presentation data failed a test nobody ran because no .java had changed).
JAVA_TEST_DATA = ('src/main/resources/assets/mcyukkuri/yukkuri/', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/',
                  'src/main/resources/assets/mcyukkuri/yukkuri_props/', 'src/main/resources/assets/mcyukkuri/dialogue/',
                  'src/main/resources/assets/mcyukkuri/lang/', 'src/main/resources/data/mcyukkuri/body/',
                  'src/test/resources/')
PROP_MESH_SOURCES = ('src/main/resources/assets/mcyukkuri/yukkuri_props/', 'src/main/resources/assets/mcyukkuri/textures/props/',
                     'art/props/', 'standards/yukkuri-library/drafts/', 'standards/yukkuri-library/ecology/',
                     'scripts/check_prop_meshes.py', 'scripts/prop_mesh_allow.json')
# The captain-relative Marisa braid sweep generated by scripts/motion_braid_sweep.py from these runtime inputs; a change
# runs its --check before landing (the generated output is in the list so a hand edit is caught too).
BRAID_SWEEP_SOURCES = ('src/main/resources/assets/mcyukkuri/yukkuri/marisa.json',
                       'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json',
                       'src/main/resources/assets/mcyukkuri/yukkuri_presentation/placement_fit.json',
                       'src/main/resources/data/mcyukkuri/braid_sweep.json',
                       'scripts/motion_braid_sweep.py')
# The trees, exporters and hand-written Java of export.py's table (`export.table()` sources); test_gates checks the list
# still covers every source. The gate is also selected by the exact input paths the stamps record (stamp_inputs), because
# exporters hash Java and scripts the table does not name: pose_check compiles pose/ and motor/ sources and exporters
# import preview and script modules.
EXPORT_SOURCES = ('standards/', 'art/', 'wiki/hakkei-reference/', 'wiki/art-references/', 'preview/review/pose.js', 'scripts/export*',
                  'scripts/build_ecology_audio.py', 'scripts/check_face_parts.py', 'scripts/face_parts_allow.json',
                  'scripts/motion_braid_sweep.py', 'scripts/motion_compile_cache.py', 'scripts/motion_layout.py', 'scripts/placement_fit.py',
                  'scripts/presentation_fit.py', 'scripts/rounded_wound_surface.cjs',
                  'src/main/java/io/github/longshou/mcyukkuri/body/BodyCavity.java',
                  'src/main/java/io/github/longshou/mcyukkuri/body/BodyLife.java',
                  'src/main/java/io/github/longshou/mcyukkuri/body/BodySigns.java',
                  'src/main/java/io/github/longshou/mcyukkuri/body/BodyWound.java',
                  'src/main/java/io/github/longshou/mcyukkuri/body/InjuryModel.java',
                  'src/main/java/io/github/longshou/mcyukkuri/client/ShelterRenderer.java',
                  'src/main/java/io/github/longshou/mcyukkuri/interaction/OperationLife.java',
                  'src/main/resources/assets/mcyukkuri/sounds/voice/', 'src/main/resources/assets/mcyukkuri/textures/emote/',
                  'src/main/resources/assets/mcyukkuri/textures/entity/', 'src/main/resources/assets/mcyukkuri/textures/props/',
                  'src/main/resources/assets/mcyukkuri/yukkuri/', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/',
                  'src/main/resources/assets/mcyukkuri/yukkuri_props/')
ASSET_INDEX_SOURCES = ('standards/yukkuri-library/presentation/', 'standards/yukkuri-library/expressions/registry.json',
                       'standards/yukkuri-library/motions/variants/lore/recipe.json', 'standards/yukkuri-library/motions/tiers.json',
                       'src/main/resources/assets/mcyukkuri/yukkuri/', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/',
                       'src/main/resources/assets/mcyukkuri/textures/emote/emotes.json', 'scripts/asset_index.py',
                       'scripts/build_player_entries.py', 'scripts/museum_scenarios.py')
STEM_GROWTH_SOURCES = ('art/props/family-life/', 'standards/yukkuri-v1/components/common/stem.json',
                       'standards/yukkuri-v1/profiles/growth.json', 'standards/yukkuri-library/drafts/remains/recipe.json',
                       'standards/yukkuri-library/interactions/marisa-hat-vessel/geometry.json')


@dataclass(frozen=True)
class Gate:
    """One check. `cmd` tokens: {py} this interpreter, {tree} the checkout under test, {here} this script's directory,
    {rev} the --changed revision, {files} the changed files that trigger this gate, {full} `--full` when landing."""
    name: str
    triggers: tuple
    cmd: tuple
    where: str
    why: str
    full_triggers: tuple = ()
    full_cmd: tuple = ()
    cwd: str = ''
    retry_missing_class: bool = False
    ignore: tuple = ()  # changed paths matching these globs never select the gate (documents)
    needs: tuple = ()  # paths a sparse worktree may lack: the gate fails with a clear message instead of a traceback
    traces: bool = False  # also selected by the exact input paths the export stamps record (stamp_inputs)


GATES = (
    Gate('javac', ('**/*.java',) + JAVA_TEST_DATA, ('{py}', '{here}/javac_serial.py', '{tree}', '{full}'), 'land',
         'compiles src/main/java and runs the pure unit tests through the machine-wide queue (incremental for a self-check, '
         'a full compile when landing)', retry_missing_class=True),
    Gate('museum-import', ('scripts/museum_*',), ('{py}', '-c', 'import museum_scenarios'), 'land',
         'the launcher imports museum_scenarios; an import-time assertion stops world generation', cwd='scripts'),
    Gate('museum-pack', ('scripts/museum_*',), ('{py}', 'scripts/check_museum_pack.py'), 'land',
         'read-only check of the generated museum datapack'),
    Gate('dialogue-live', ('**/*.java', 'art/dialogue/', '**/dialogue/catalog.json'), ('{py}', 'scripts/check_dialogue_live.py', '--check'), 'both',
         'no dialogue event is cued by code no more and no pool without a cue is left unheard'),
    Gate('doc-refs', ('**',), ('{py}', 'scripts/check_doc_refs.py', '--check'), 'land',
         'the whole tracked doc set has no dead link, anchor, Java name or scene id; it runs on every land (about 1.5 s), so '
         'a Java rename or a target that became generated is caught by the package that causes it. Land only: the CI sparse '
         'checkout does not fetch docs/, wiki/ or art/CATALOG.md'),
    Gate('todo-format', ('docs/TODO.md', 'scripts/check_todo.py'), ('{py}', 'scripts/check_todo.py', '--check'), 'land',
         'docs/TODO.md stays within the entry length cap, uses only the six statuses, names a real scene on every ready entry and has no 进行中 section'),
    Gate('script-index', ('scripts/**',), ('{py}', 'scripts/build_script_index.py', '--check'), 'both',
         'scripts/README.md script index matches scripts/ and every script has a one-sentence docstring/header'),
    Gate('prop-mesh', PROP_MESH_SOURCES, ('{py}', 'scripts/check_prop_meshes.py', '--check', '--changed', '{rev}'), 'both',
         'prop meshes do not flicker (UV shrinkage, coplanar faces, ground planes)',
         full_triggers=('scripts/check_prop_meshes.py', 'scripts/prop_mesh_allow.json'),
         full_cmd=('{py}', 'scripts/check_prop_meshes.py', '--check', '--all')),
    Gate('presentation', PRESENTATION_SOURCES, ('{py}', 'scripts/check_presentation.py', '--check'), 'land',
         'face timing (FACE-MOTION.md), the face registry and its emitters, presentation atoms, selector reachability, coverage and '
         'classification, every rule at zero; land only: it reads the body standard, the predator rig and runs the project JDK',
         ignore=('**/*.md',), needs=('standards/yukkuri-library/body-standard/recipe.json', 'standards/yukkuri-library/provenance',
                                     'standards/yukkuri-library/subspecies/predator/assembled/remilia/animation-rig.json')),
    Gate('face-layers', FACE_LAYER_SOURCES, ('{py}', 'scripts/check_face_layers.py', '--check'), 'both',
         'no two face slots draw ink on one depth (z-fighting)'),
    Gate('face-parts', FACE_PARTS_SOURCES, ('{py}', 'scripts/check_face_parts.py', '--check'), 'both',
         'the face-part palette, stroke, size, mirroring and alpha standard'),
    Gate('braid-sweep', BRAID_SWEEP_SOURCES, ('{py}', 'scripts/motion_braid_sweep.py', '--check'), 'both',
         'the generated Marisa braid sweep matches its model, motion-correction and placement-fit inputs'),
    Gate('asset-index', ASSET_INDEX_SOURCES, ('{py}', 'scripts/asset_index.py', '--check'), 'land',
         'every face, clip, presentation row, entry and showcase is named once in names.json with no dangling reference',
         ignore=('**/*.md',)),
    Gate('library-validation', ('standards/yukkuri-library/',), ('{py}', 'standards/yukkuri-library/validate.py', '--check'), 'land',
         'library source reuse, reference-only composition, coverage and character atlas bindings',
         ignore=('**/*.md',), needs=('standards/yukkuri-library/body-standard', 'standards/yukkuri-library/provenance')),
    Gate('stem-growth', STEM_GROWTH_SOURCES, ('{py}', 'art/props/family-life/stem_growth.py', '--check'), 'land',
         'growing and withered stem geometry clearance check',
         ignore=('**/*.md',), needs=('art/props/family-life', 'standards/yukkuri-v1')),
    Gate('export-check', EXPORT_SOURCES, ('{py}', 'scripts/export.py', '--check'), 'land',
         'every exported output still matches the stamp of its exporter, inputs and arguments (about 8 s); land runs it itself and re-verifies STALE stamps',
         ignore=('**/*.md',), needs=('art/source', 'standards/yukkuri-library/body-standard'), traces=True),
)

# A test gate runs when its subject `scripts/<name>.py` changes. `subject` replaces the derived subject (a checker whose
# file is not named after the test), `extra` adds what the test reads besides it. `not_ci` keeps a test out of CI with the
# reason --list prints; `off` keeps it out of both. A failing test that reaches land stops the landing.
PY_TEST_SUBJECT = {
    'test_expression_geometry.py': 'scripts/runtime_face_library.py',
    'test_face_layers.py': 'scripts/check_face_layers.py',
    'test_face_parts.py': 'scripts/check_face_parts.py',
    'test_library_validation.py': 'standards/yukkuri-library/validate.py',
    'test_moments.py': 'scripts/export_moments.py',
    'test_presentation.py': 'scripts/check_presentation.py',
    'test_prop_mesh_lint.py': 'scripts/check_prop_meshes.py',
    'test_smoke_end_post.py': 'scripts/smoke_checks.py',
    'test_preview_hub.py': 'scripts/build_preview_hub.py',
    'test_player.py': 'scripts/preview.py',
}
PY_TEST_EXTRA = {
    'test_expression_geometry.py': ('standards/yukkuri-library/body-standard/expression_geometry.py',
                                   'standards/yukkuri-library/character_appearance.py'),
    'test_face_parts.py': ('standards/yukkuri-library/tools/face_palette.py', 'scripts/face_parts_allow.json'),
    'test_preview_hub.py': ('scripts/preview.py',),
    'test_presentation.py': ('scripts/presentation_atoms_data.py', 'scripts/presentation_fit.py', 'scripts/face_catalog_data.py'),
    'test_smoke_end_post.py': ('scripts/museum_scenarios.py',),
    'test_museum_scenarios.py': ('scripts/museum_dsl.py', 'scripts/museum_fields.py'),
    'test_face_part_impact.py': ('scripts/asset_index.py', 'scripts/check_face_parts.py', 'scripts/face_catalog_data.py',
                                 'scripts/presentation_fit.py'),
    'test_motion_diff.py': ('scripts/motion_gate.py',),
    'test_smoke_known.py': ('scripts/smoke_checks.py',),
}
# CI runs only the tests listed here: each passed on a sparse checkout (src, scripts and the small standards dirs python-gates.yml
# fetches) and has no Windows path, Blender, game runtime, built workbench or machine-local tool. A new test defaults to
# land only; add it here after running it in such a checkout.
PY_TEST_CI = ('test_build_script_index.py', 'test_capture_readout.py', 'test_face_layers.py', 'test_face_parts.py',
              'test_gates.py', 'test_moments.py', 'test_motion_diff.py', 'test_museum_scenarios.py',
              'test_prop_mesh_lint.py', 'test_smoke_end_post.py', 'test_smoke_known.py',
              'test_smoke_prune.py', 'test_wiki_fandom.py')
PY_TEST_OFF = {
    'test_player.py': 'needs the preview workbench built by scripts/build_preview_hub.py',
    'test_preview_hub.py': 'needs the preview workbench built by scripts/build_preview_hub.py',
}


def python_test_gates():
    """One gate per scripts/test_*.py; a change to the test, its subject or an extra source selects it."""
    gates = []
    for path in sorted(HERE.glob('test_*.py')):
        name = path.name
        subject = PY_TEST_SUBJECT.get(name, f'scripts/{name.removeprefix("test_")}')
        triggers = (subject, f'scripts/{name}', *PY_TEST_EXTRA.get(name, ()))
        where = 'none' if name in PY_TEST_OFF else 'both' if name in PY_TEST_CI else 'land'
        why = PY_TEST_OFF.get(name, 'python unittest')
        if where == 'land':
            why += '; land only: not run in the CI sparse checkout (reads trees it lacks, or Windows tooling)'
        gates.append(Gate(f'py-test-{path.stem.removeprefix("test_")}', triggers, ('{py}', f'scripts/{name}'), where, why))
    return tuple(gates)


GATES += python_test_gates()


def glob_regex(pattern):
    """A path glob as a regex: `**` crosses directories, `*` and `?` stay inside one."""
    out, i = '', 0
    while i < len(pattern):
        if pattern.startswith('**/', i):
            out, i = out + '(?:.*/)?', i + 3
        elif pattern.startswith('**', i):
            out, i = out + '.*', i + 2
        elif pattern[i] == '*':
            out, i = out + '[^/]*', i + 1
        elif pattern[i] == '?':
            out, i = out + '[^/]', i + 1
        else:
            out, i = out + re.escape(pattern[i]), i + 1
    return out


def matches(path, pattern):
    """True when a repository path is selected by a trigger: a directory prefix, a glob or an exact file."""
    if pattern.endswith('/'):
        return path.startswith(pattern)
    if any(ch in pattern for ch in '*?['):
        return re.fullmatch(glob_regex(pattern), path) is not None
    return path == pattern


def runs(gate, where):
    """A `none` gate stays in the table for its reason but never runs."""
    return gate.where != 'none' and (where is None or gate.where == 'both' or gate.where == where)


@lru_cache(maxsize=None)
def stamp_inputs(tree):
    """Every exact file path the export stamps in `tree` record as an input: each exporter's code closure (Python and
    Node modules and the Java sources pose_check compiles), its packed file inputs and reads, and non-directory read
    patterns. Read once per checkout per run; a sparse checkout without the stamps has none."""
    root = Path(tree).resolve()
    found = set()
    for path in (root/'art/registry/stamps').rglob('*.json'):
        stamp = json.loads(path.read_text(encoding='utf-8'))
        found.update(stamp.get('code', {}))
        for field in ('inputs', 'reads'):
            found.update((stamp.get(field) or {}).get('files', {}))
        found.update(name for name in stamp.get('read_patterns', ()) if not name.endswith('/'))
    return frozenset(found)


def select(changed, where, gates=GATES, tree=ROOT):
    """The gates a place runs; `changed` None means every gate of that place. A gate with `traces` is also selected when
    a changed path is one the export stamps in `tree` record."""
    chosen = [gate for gate in gates if runs(gate, where)]
    if changed is None:
        return chosen
    traced = stamp_inputs(tree) if any(gate.traces for gate in chosen) else frozenset()

    def hits(path, gate):
        if any(matches(path, skip) for skip in gate.ignore):
            return False
        return (any(matches(path, trigger) for trigger in gate.triggers)
                or (gate.traces and path in traced))
    return [gate for gate in chosen if any(hits(path, gate) for path in changed)]


def changed_paths(tree, rev):
    """Paths changed from rev's merge base (a shallow CI clone has no merge base: then rev itself is the base), plus the
    working tree and untracked files."""
    def git(*args):
        done = subprocess.run(['git', *args], cwd=tree, text=True, encoding='utf-8', errors='replace', capture_output=True)
        if done.returncode:
            raise SystemExit(f'gates: git {" ".join(args)} failed: {(done.stderr or done.stdout).strip()}')
        return done.stdout.splitlines()
    base = subprocess.run(['git', 'merge-base', rev, 'HEAD'], cwd=tree, text=True, encoding='utf-8',
                          capture_output=True).stdout.strip() or rev
    # --no-renames: a rename is a delete plus an add, and rename detection would read blobs a filtered CI clone left out.
    paths = set(git('diff', '--name-only', '--no-renames', base))
    paths.update(git('diff', '--name-only', '--no-renames', 'HEAD'))
    paths.update(git('ls-files', '--others', '--exclude-standard'))
    return sorted(paths)


def command_for(gate, changed, tree, rev, where=None):
    """(argv, cwd) for one gate; a full trigger or an unknown changelist runs the wide form, and {full} asks for the whole
    check only when landing (a self-check keeps the incremental compile)."""
    full = changed is None or any(matches(path, trigger) for path in changed for trigger in gate.full_triggers)
    cmd = gate.full_cmd if full and gate.full_cmd else gate.cmd
    files = [path for path in changed or [] if any(matches(path, trigger) for trigger in gate.triggers)]
    argv = []
    for token in cmd:
        if token == '{py}':
            argv.append(sys.executable)
        elif token == '{files}':
            argv.extend(files)
        elif token == '{full}':
            if where == 'land':
                argv.append('--full')
        else:
            argv.append(token.replace('{here}', str(HERE)).replace('{tree}', str(tree)).replace('{rev}', str(rev)))
    return argv, tree / gate.cwd if gate.cwd else tree


def run_command(argv, cwd):
    """Run one gate, print its output as it arrives, and return (exit code, output)."""
    proc = subprocess.Popen(argv, cwd=cwd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding='utf-8', errors='replace')
    lines = []
    for line in proc.stdout:
        sys.stdout.write(line)
        sys.stdout.flush()
        lines.append(line)
    return proc.wait(), ''.join(lines)


def run_gates(changed, where, tree=ROOT, rev=None, dry_run=False, gates=GATES, runner=run_command, skip=(),
              keep_going=False):
    """Run the selected gates in table order; the first failure stops the run unless `keep_going`, which runs every gate
    and ends with the failed gate names. `skip` leaves out gates the caller has already run itself (pkg.py land runs
    export-check to refresh the stamps it verifies). Returns a process exit code."""
    selected = [gate for gate in select(changed, where, gates, tree) if gate.name not in skip]
    if not selected:
        print('gates: no gate applies to these changes')
        return 0
    failed = []
    for gate in selected:
        argv, cwd = command_for(gate, changed, tree, rev, where)
        label = ' '.join(argv)
        absent = [need for need in gate.needs if not (tree / need).exists()]
        if absent and not dry_run:
            print(f'FAIL {gate.name}: {", ".join(absent)} missing from this checkout (sparse worktree?); '
                  'run `git sparse-checkout disable` and rerun')
            if not keep_going:
                return 1
            failed.append(gate.name)
            continue
        if dry_run:
            print(f'DRY-RUN {gate.name} [{gate.where}]: {label}')
            continue
        start = time.monotonic()
        code, output = runner(argv, cwd)
        if code and gate.retry_missing_class and ('ClassNotFound' in output or 'NoClassDefFound' in output):
            # A missing class out of nowhere is a stale class cache, not the package: retry once and print the first failure.
            print('gates: first run failed with a missing class (stale class cache?); retrying once. First failure:', flush=True)
            print('\n'.join(line for line in output.splitlines()
                            if 'ClassNotFound' in line or 'NoClassDefFound' in line)[:2000], flush=True)
            code, output = runner(argv, cwd)
        seconds = time.monotonic() - start
        if code:
            print(f'FAIL {gate.name} (exit {code}, {seconds:.1f}s): {label}')
            if not keep_going:
                return 1
            failed.append(gate.name)
            continue
        print(f'PASS {gate.name} ({seconds:.1f}s)')
    if failed:
        print(f'gates: {len(failed)} of {len(selected)} failed: {", ".join(failed)}')
        return 1
    return 0


def describe(gate):
    triggers = ', '.join(gate.triggers)
    command = ' '.join(gate.cmd)
    line = f'{gate.name} [{gate.where}] {command} | triggers: {triggers} | {gate.why}'
    if gate.full_cmd:
        line += f' | full: {" ".join(gate.full_cmd)} for {", ".join(gate.full_triggers)}'
    return line


def list_gates(gates=GATES):
    for gate in gates:
        print(describe(gate))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--changed', metavar='REV', help='the revision to compare with (merge base, working tree, untracked files)')
    parser.add_argument('--where', choices=('land', 'ci'), help='the place to run for (default: every gate)')
    parser.add_argument('--list', action='store_true', help='print the table and run nothing')
    parser.add_argument('--dry-run', action='store_true', help='print the commands of the selected gates, run none')
    parser.add_argument('--keep-going', action='store_true',
                        help='run every selected gate even after a failure and end with the failed gate names')
    args = parser.parse_args(argv)
    if args.list:
        list_gates()
        return 0
    changed = changed_paths(ROOT, args.changed) if args.changed else None
    return run_gates(changed, args.where, rev=args.changed, dry_run=args.dry_run, keep_going=args.keep_going)


if __name__ == '__main__':
    sys.exit(main())
