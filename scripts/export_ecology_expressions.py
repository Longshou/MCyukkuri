"""Export approved runtime faces without rebuilding bodies; --check is read-only.

Usage:
    <py> scripts/export_ecology_expressions.py [--bases] [--check]

Reads `standards/yukkuri-library/expressions/runtime.json` and `registry.json` (`frame_ticks`, `frame_of`,
`open_mouth`) via `runtime_face_library.py`. When adding a new standard face, run `--bases` first, rebuild
rare forms (`export.py --family source:standards/yukkuri-library/subspecies/rare-forms/build.py --family rare-forms`),
then run full export. `--check` also runs `face_usage.py` (`FaceUsage.java` AST scan + runtime `expression_spans`),
`check_face_registry.py` and `check_face_parts.py`.
"""
import argparse

# Existing body selectors import this stable five-face subset.
IDS = ['closed_smile','chewing','chewing_closed','satisfied','open_smile']


def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--check',action='store_true')
    parser.add_argument('--bases',action='store_true',help='write only the face textures of the base models: first step of a new face, before rare-forms derives its atlases')
    args=parser.parse_args()
    from runtime_face_library import outputs as library_outputs
    from face_usage import ASSETS, emitted_faces, check_coverage
    import json
    if args.bases:
        for path,data in library_outputs(bases=True).items(): path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(data)
        print('Base face textures written; rebuild the derived forms, then export again');return
    selected = library_outputs()
    usage = emitted_faces()
    metadata = ASSETS/'yukkuri_presentation/face_library.json'
    check_coverage(json.loads(selected[metadata]),usage,selected)
    if args.check:
        check_coverage(json.loads(metadata.read_text(encoding='utf-8')),usage)
    if args.check:
        from check_face_registry import problems
        found = problems(usage)
        assert not found, 'Face registry: ' + '; '.join(found[:12])
        from check_face_parts import problems as part_problems
        bad_parts = part_problems()
        assert not bad_parts, 'Face parts: ' + '; '.join(bad_parts[:12])
    for path,data in selected.items():
        if args.check: assert path.is_file() and path.read_bytes()==data,'Outdated ecology expression: '+str(path)
        else:path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(data)
    print('Ecology expressions and full approved face library: '+('verified' if args.check else 'selected and exported'))
    print(f'Emitted face coverage: {len(usage)} ids on every runtime model (Java call sites/providers + all clip face-spans)')


if __name__=='__main__':main()
