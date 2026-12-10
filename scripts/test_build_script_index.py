"""Unit tests and negative controls for scripts/build_script_index.py."""
from __future__ import annotations

import contextlib
import io
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))
import build_script_index as idx


def make_fixture(root: Path, scripts: dict[str, str], readme: str | None = None) -> tuple[Path, Path]:
    sdir = root / 'scripts'
    sdir.mkdir(parents=True, exist_ok=True)
    for name, body in scripts.items():
        (sdir / name).write_text(body, encoding='utf-8', newline='\n')
    rd = sdir / 'README.md'
    if readme is None:
        readme = f'# Scripts\n\n{idx.BEGIN}\n{idx.END}\n'
    rd.write_text(readme, encoding='utf-8', newline='\n')
    return sdir, rd


class ExtractTests(unittest.TestCase):
    def test_extracts_first_sentence_across_supported_extensions(self):
        with tempfile.TemporaryDirectory() as tmp:
            sdir = Path(tmp)
            (sdir / 'a.py').write_text('"""First sentence here. Second sentence omitted."""\nx = 1\n', encoding='utf-8')
            (sdir / 'b.cjs').write_text("'use strict';\n/* Block header (e.g. demo). More text. */\n", encoding='utf-8')
            (sdir / 'c.cjs').write_text('// Line comment header.\n// Second line.\nconst x = 1;\n', encoding='utf-8')
            (sdir / 'd.sh').write_text('#!/bin/bash\n# Shell summary sentence.\n# Extra line.\n', encoding='utf-8')
            (sdir / 'e.ps1').write_text('\ufeff# PowerShell BOM header.\nparam($x)\n', encoding='utf-8')
            self.assertEqual(idx.extract_summary(sdir / 'a.py'), 'First sentence here.')
            self.assertEqual(idx.extract_summary(sdir / 'b.cjs'), 'Block header (e.g. demo).')
            self.assertEqual(idx.extract_summary(sdir / 'c.cjs'), 'Line comment header.')
            self.assertEqual(idx.extract_summary(sdir / 'd.sh'), 'Shell summary sentence.')
            self.assertEqual(idx.extract_summary(sdir / 'e.ps1'), 'PowerShell BOM header.')

    def test_format_cell_escapes_pipes_and_strips_backticks(self):
        cell = idx.format_cell('Check `foo` | bar across modes.', limit=60)
        self.assertNotIn('`', cell)
        self.assertIn(r'\|', cell)


class RunAndCheckTests(unittest.TestCase):
    def test_generate_then_check_passes_and_stale_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            sdir, rd = make_fixture(Path(tmp), {
                'export_demo.py': '"""Export demo assets."""\n',
                'test_export_demo.py': '"""Unit tests for export_demo."""\n',
                'tool.ps1': '# Run helper tool locally.\n',
            })
            out, err = io.StringIO(), io.StringIO()
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
                self.assertEqual(idx.run(check=True, scripts_dir=sdir, readme=rd), 1)
                self.assertEqual(idx.run(check=False, scripts_dir=sdir, readme=rd), 0)
                self.assertEqual(idx.run(check=True, scripts_dir=sdir, readme=rd), 0)
            text = rd.read_text(encoding='utf-8')
            self.assertIn('`export_demo.py`', text)
            self.assertIn('`test_export_demo.py`', text)
            self.assertIn('`tool.ps1`', text)

            # Mutating a docstring makes --check fail until regenerated.
            (sdir / 'export_demo.py').write_text('"""Export updated demo assets."""\n', encoding='utf-8')
            with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(err):
                self.assertEqual(idx.run(check=True, scripts_dir=sdir, readme=rd), 1)
            self.assertIn('stale', err.getvalue().lower())

    def test_negative_controls_missing_or_short_docstrings_fail(self):
        cases = {
            'no_doc.py': 'x = 1\n',
            'coding_only.py': '"""-*- coding: utf-8 -*-"""\n',
            'no_header.cjs': "'use strict';\nconst x = 1;\n",
            'no_header.sh': '#!/bin/bash\necho hi\n',
            'short_header.ps1': '# hi\nWrite-Host 1\n',
            'broken.py': 'def f(:\n',
        }
        for name, body in cases.items():
            with self.subTest(name=name), tempfile.TemporaryDirectory() as tmp:
                sdir, rd = make_fixture(Path(tmp), {name: body})
                err = io.StringIO()
                with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(err):
                    code = idx.run(check=True, scripts_dir=sdir, readme=rd)
                self.assertEqual(code, 1)
                self.assertIn(name, err.getvalue())

    def test_missing_markers_fail(self):
        with tempfile.TemporaryDirectory() as tmp:
            sdir, rd = make_fixture(Path(tmp), {'ok.py': '"""Valid summary sentence."""\n'}, readme='# No markers\n')
            err = io.StringIO()
            with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(err):
                self.assertEqual(idx.run(check=True, scripts_dir=sdir, readme=rd), 1)
            self.assertIn('markers', err.getvalue().lower())


if __name__ == '__main__':
    unittest.main(verbosity=2)
