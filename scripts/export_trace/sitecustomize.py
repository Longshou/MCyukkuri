"""Read tracer for export runs: records every path a Python process opens or lists.

export.py puts this directory on PYTHONPATH and sets EXPORT_TRACE_DIR for one exporter run; every Python
process of that run (the exporter and its Python children) appends to its own py-<pid>.txt there.
Lines are `<kind>\t<absolute path>`: R read, W write, L directory listing, P subprocess program.
"""
import os
import sys

_DIR = os.environ.get('EXPORT_TRACE_DIR')
if _DIR:
    try:
        _OUT = open(os.path.join(_DIR, 'py-%d.txt' % os.getpid()), 'a', encoding='utf-8', buffering=1)
    except OSError:
        _OUT = None
    if _OUT is not None:
        _SEEN = set()
        _WRITE = os.O_WRONLY | os.O_RDWR | os.O_CREAT | os.O_TRUNC | os.O_APPEND

        def _log(kind, target):
            try:
                if isinstance(target, int) or target is None:
                    return
                text = os.path.abspath(os.fsdecode(target)).replace('\\', '/')
                key = (kind, text)
                if key not in _SEEN:
                    _SEEN.add(key)
                    _OUT.write('%s\t%s\n' % (kind, text))
            except Exception:
                pass

        def _hook(event, args):
            if event == 'open':
                mode, flags = args[1], args[2]
                if isinstance(mode, str):
                    writing = any(c in mode for c in 'wax')
                else:
                    writing = bool(isinstance(flags, int) and flags & _WRITE)
                _log('W' if writing else 'R', args[0])
            elif event in ('os.listdir', 'os.scandir'):
                # The import system lists every sys.path folder it searches; the module it then loads is traced as a
                # read, so its listing is not an input (a new file in scripts/ must not stale every family).
                if not sys._getframe(1).f_code.co_filename.startswith('<frozen importlib'):
                    _log('L', args[0] if args[0] is not None else '.')
            elif event == 'os.rename':
                _log('W', args[1])
            elif event in ('os.remove', 'os.rmdir'):
                _log('W', args[0])
            elif event == 'subprocess.Popen':
                try:
                    command = args[0] or args[1]
                    if not isinstance(command, (str, bytes, os.PathLike)):
                        command = command[0]
                    command = os.fsdecode(command).strip()
                    if command[:1] in ('"', "'"):
                        program = command[1:command.find(command[0], 1)]
                    else:
                        program = command.split(' ')[0]
                    _OUT.write('P\t%s\n' % os.path.basename(program.replace(chr(92), '/')))
                except Exception:
                    pass

        sys.addaudithook(_hook)

        def _probe(original):
            """Existence probes raise no audit event: record a probed path that is absent (the file appearing changes
            the run). os.path.exists/isfile/isdir are native on Windows and bypass os.stat, so they are wrapped too."""
            def probe(path, *args, **kwargs):
                try:
                    found = original(path, *args, **kwargs)
                except FileNotFoundError:
                    _log('R', path)
                    raise
                if found is False:
                    _log('R', path)
                return found
            for group in (os.supports_dir_fd, os.supports_fd, os.supports_follow_symlinks):
                if original in group:
                    group.add(probe)
            return probe

        os.stat = _probe(os.stat)
        for _name in ('exists', 'lexists', 'isfile', 'isdir'):
            setattr(os.path, _name, _probe(getattr(os.path, _name)))
