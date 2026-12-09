"""Warm JSON-lines client for pose_check.py, shared by authoring tools."""
import atexit
from collections import deque
import json
import subprocess
import threading
from pose_check import java_command

_server = None
_stderr_tail = deque(maxlen=40)
_stderr_thread = None
_atexit_registered = False


def _drain_stderr(stream, tail):
    try:
        for line in stream:
            tail.append(line.rstrip('\r\n'))
    except (OSError, ValueError):
        pass


def _stop():
    global _server, _stderr_thread
    proc, thread = _server, _stderr_thread
    _server, _stderr_thread = None, None
    code = None
    if proc is not None:
        for pipe in (proc.stdin, proc.stdout):
            if pipe is not None:
                try:
                    pipe.close()
                except OSError:
                    pass
        if proc.poll() is None:
            try:
                proc.wait(timeout=1)
            except subprocess.TimeoutExpired:
                proc.terminate()
                try:
                    proc.wait(timeout=2)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait(timeout=2)
        code = proc.poll()
    if thread is not None and thread.is_alive():
        thread.join(timeout=1)
    if proc is not None and proc.stderr is not None:
        try:
            proc.stderr.close()
        except OSError:
            pass
    return code, '\n'.join(_stderr_tail)


def _start():
    global _server, _stderr_thread, _atexit_registered
    _stderr_tail.clear()
    _server = subprocess.Popen(
        java_command() + ['--serve'],
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        encoding='utf-8',
        errors='replace',
    )
    _stderr_thread = threading.Thread(target=_drain_stderr, args=(_server.stderr, _stderr_tail), daemon=True)
    _stderr_thread.start()
    if not _atexit_registered:
        atexit.register(_stop)
        _atexit_registered = True


def _raise_worker_failure(detail, code, tail):
    message = f'Pose server failed after restart ({detail}, exit={code})'
    if tail:
        message += f':\n{tail}'
    raise RuntimeError(message)


def request(value):
    payload = json.dumps(value, allow_nan=False) + '\n'
    restarted = False
    if _server is None:
        _start()
    elif _server.poll() is not None:
        _stop()
        _start()
        restarted = True
    while True:
        try:
            _server.stdin.write(payload)
            _server.stdin.flush()
            line = _server.stdout.readline()
            if not line:
                raise EOFError('empty response from pose server')
        except (OSError, ValueError, EOFError) as exc:
            code, tail = _stop()
            if not restarted:
                _start()
                restarted = True
                continue
            _raise_worker_failure(str(exc), code, tail)
        result = json.loads(line)
        if 'error' in result:
            raise ValueError(result['error'])
        return result


def compose(bones, tracks=(), defaults=(), time=0, values=None, **extra):
    """Return row-major affine matrices; named parents/tracks are accepted at this boundary."""
    names = {b['name']: i for i, b in enumerate(bones)}
    normalized = [{**b, 'parent': names[b['parent']] if isinstance(b['parent'], str)
                   else -1 if b['parent'] is None else b['parent']} for b in bones]
    def channels(rows):
        return [{**r, 'bone': names[r['bone']] if isinstance(r['bone'], str) else r['bone']} for r in rows]
    return request(dict(op='compose', bones=normalized, tracks=channels(tracks),
                        defaults=channels(defaults), time=time, values=values, **extra))['world']
