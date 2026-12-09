#!/usr/bin/env python3
"""One table of the checks a change must pass: workers self-check and `pkg.py land` run the land gates here, CI runs the
ci gates here instead of a hand-copied command.

    <py> scripts/gates.py --changed origin/main            # every gate the branch's changes trigger
    <py> scripts/gates.py --changed origin/main --where ci # what CI runs
    <py> scripts/gates.py --changed origin/main --dry-run  # print the commands, run none
    <py> scripts/gates.py --list                           # the whole table, nothing run

A gate is a name, the path globs or directory prefixes that select it, the command, where it runs (`land`, `ci`, both, or
`none` to keep an unrunnable test in the table with its reason) and why it exists. A gate runs when any changed path
matches one of its triggers; `--changed` compares the merge base with HEAD plus the working tree and untracked files.
Without `--changed` every gate of the requested place runs (CI falls back to this when its base commit is unknown). The first failing gate stops the run: one PASS/FAIL line per gate, the failed
command's output above it. `full_triggers`/`full_cmd` let one gate widen to a whole-tree run (an incremental check would
otherwise only look at the changed files).
"""
import argparse
import re
import subprocess
import sys
import time
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
HERE = Path(__file__).resolve().parent

# Sources of face timelines and of the face geometry the checker reads; a change runs scripts/check_face_fit.py before landing.
FACE_FIT_SOURCES = ('standards/yukkuri-library/motions/', 'standards/yukkuri-library/presentation/', 'standards/yukkuri-library/expressions/',
                    'standards/yukkuri-library/interactions/toilet-contact/', 'standards/yukkuri-library/components/common/face.json',
                    'scripts/check_face_fit.py', 'scripts/face_fit_allow.json')
# Presentation atoms (face family/rung, clip requires/base, hold bands, coverage by tier) and the classification gate; any Java
# change is in: new code may not name an exclusive face.
PRESENTATION_SOURCES = ('standards/yukkuri-library/presentation/', 'standards/yukkuri-library/expressions/registry.json',
                        'standards/yukkuri-library/motions/variants/lore/recipe.json', 'standards/yukkuri-library/motions/tiers.json',
                        'src/main/java/', 'scripts/check_presentation.py', 'scripts/presentation_fit.py',
                        'scripts/presentation_literal.py', 'scripts/presentation_unified_allow.json')
# Runtime face cards, expression textures and the renderer's layer table; a change runs scripts/check_face_layers.py before landing.
FACE_LAYER_SOURCES = ('src/main/resources/assets/mcyukkuri/yukkuri/', 'src/main/resources/assets/mcyukkuri/textures/entity/',
                      'src/main/resources/assets/mcyukkuri/yukkuri_presentation/face_library.json',
                      'src/main/java/io/github/longshou/mcyukkuri/pose/Skin.java',
                      'scripts/check_face_layers.py')
# The face-part standard reads the preset sources, the palette they are checked against and the runtime atlases.
FACE_PARTS_SOURCES = ('standards/yukkuri-library/expressions/', 'standards/yukkuri-library/tools/face_palette.py',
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
DOC_TRIGGERS = ('scripts/museum_scene_numbers.json', 'scripts/playtest_watch.json')


@dataclass(frozen=True)
class Gate:
    """One check. `cmd` tokens: {py} this interpreter, {tree} the checkout under test, {here} this script's directory,
    {rev} the --changed revision, {files} the changed files that trigger this gate."""
    name: str
    triggers: tuple
    cmd: tuple
    where: str
    why: str
    full_triggers: tuple = ()
    full_cmd: tuple = ()
    cwd: str = ''
    retry_missing_class: bool = False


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
    Gate('doc-refs', ('**/*.md',) + DOC_TRIGGERS, ('{py}', 'scripts/check_doc_refs.py', '--check', '{files}'), 'land',
         'the changed documents have no dead link, anchor, Java name or scene id'),
    Gate('prop-mesh', PROP_MESH_SOURCES, ('{py}', 'scripts/check_prop_meshes.py', '--check', '--changed', '{rev}'), 'both',
         'prop meshes do not flicker (UV shrinkage, coplanar faces, ground planes)',
         full_triggers=('scripts/check_prop_meshes.py', 'scripts/prop_mesh_allow.json'),
         full_cmd=('{py}', 'scripts/check_prop_meshes.py', '--check', '--all')),
    Gate('face-fit', FACE_FIT_SOURCES, ('{py}', 'scripts/check_face_fit.py', '--check'), 'land',
         'clip and presentation face timelines keep their hold, switch rate and eye anchor'),
    Gate('presentation', PRESENTATION_SOURCES, ('{py}', 'scripts/check_presentation.py', '--check'), 'both',
         'presentation atoms, selector reachability, coverage and the classification gate'),
    Gate('presentation-literal', ('src/main/java/', 'scripts/presentation_literal.py', 'scripts/presentation_unified_allow.json'),
         ('{py}', 'scripts/check_architecture.py', '--only', 'presentation-literal', '--check'), 'both',
         'Java writes no new face, tick count or tier into a reaction call or face provider'),
    Gate('face-layers', FACE_LAYER_SOURCES, ('{py}', 'scripts/check_face_layers.py', '--check'), 'both',
         'no two face slots draw ink on one depth (z-fighting)'),
    Gate('face-parts', FACE_PARTS_SOURCES, ('{py}', 'scripts/check_face_parts.py', '--check'), 'both',
         'the face-part palette, stroke, size, mirroring and alpha standard'),
)

# A test gate runs when its subject `scripts/<name>.py` changes. `subject` replaces the derived subject (a checker whose
# file is not named after the test), `extra` adds what the test reads besides it. `not_ci` keeps a test out of CI with the
# reason --list prints; `off` keeps it out of both. A failing test that reaches land stops the landing.
PY_TEST_SUBJECT = {
    'test_expression_geometry.py': 'scripts/runtime_face_library.py',
    'test_face_fit.py': 'scripts/check_face_fit.py',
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
    'test_face_fit.py': ('scripts/face_fit_allow.json',),
    'test_face_parts.py': ('standards/yukkuri-library/tools/face_palette.py', 'scripts/face_parts_allow.json'),
    'test_preview_hub.py': ('scripts/preview.py',),
    'test_presentation.py': ('scripts/presentation_atoms_data.py', 'scripts/presentation_fit.py', 'scripts/presentation_literal.py'),
    'test_smoke_end_post.py': ('scripts/museum_scenarios.py',),
    'test_museum_scenarios.py': ('scripts/museum_dsl.py', 'scripts/museum_fields.py'),
}
# CI runs only tests that work on a plain Linux checkout: no Windows paths, Blender, game runtime or built workbench.
PY_TEST_NOT_CI = {
    'test_demo_record.py': 'reads standards/yukkuri-library/body-standard, left out of the CI checkout',
    'test_export.py': 'reads standards sources and art trees, left out of the CI checkout',
    'test_expression_geometry.py': 'reads art/source and standards/yukkuri-library/body-standard, left out of the CI checkout',
    'test_face_fit.py': 'reads standards/yukkuri-library/body-standard, left out of the CI checkout',
    'test_library_validation.py': 'reads standards/yukkuri-library/body-standard, left out of the CI checkout',
    'test_preview.py': 'needs the machine-local ffmpeg under .local/tools/video-decode and node',
}
PY_TEST_OFF = {
    'test_playtest_list.py': 'owned by the parallel wp-demo-accept package; fails on main, reported not gated',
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
        where = 'none' if name in PY_TEST_OFF else 'land' if name in PY_TEST_NOT_CI else 'both'
        why = PY_TEST_OFF.get(name, 'python unittest')
        if name in PY_TEST_NOT_CI:
            why += '; land only: ' + PY_TEST_NOT_CI[name]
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


def select(changed, where, gates=GATES):
    """The gates a place runs; `changed` None means every gate of that place."""
    if changed is None:
        return [gate for gate in gates if runs(gate, where)]
    return [gate for gate in gates if runs(gate, where) and any(matches(path, trigger) for path in changed for trigger in gate.triggers)]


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


def run_gates(changed, where, tree=ROOT, rev=None, dry_run=False, gates=GATES, runner=run_command):
    """Run the selected gates in table order; the first failure stops the run. Returns a process exit code."""
    selected = select(changed, where, gates)
    if not selected:
        print('gates: no gate applies to these changes')
        return 0
    for gate in selected:
        argv, cwd = command_for(gate, changed, tree, rev, where)
        label = ' '.join(argv)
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
            return 1
        print(f'PASS {gate.name} ({seconds:.1f}s)')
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
    args = parser.parse_args(argv)
    if args.list:
        list_gates()
        return 0
    changed = changed_paths(ROOT, args.changed) if args.changed else None
    return run_gates(changed, args.where, rev=args.changed, dry_run=args.dry_run)


if __name__ == '__main__':
    sys.exit(main())
