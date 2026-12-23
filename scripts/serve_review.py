"""Serve review media, live poses and verdicts locally (or LAN/Tailscale via --host).

Usage:
    <py> scripts/serve_review.py [--port 8767] [--host 127.0.0.1]

Endpoints: `/review-health`, `/pose` (shared Java pose core via `pose_client`), `/verdicts` (read/write
`.local/reports/verdicts.jsonl`, polled every 5s by inbox tabs), and `GET /playtest` (`playtest_list.menu_payload`,
auto-reloading `museum_*.py`, `museum_scene_numbers.json` and `museum_scenarios_parts/*.py` when mtimes change).
Started/stopped on Windows via `scripts/start_review.ps1` / `stop_review.ps1` (and root `打开待你查看.cmd`).
"""
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qsl, quote, unquote, urlencode, urlsplit
import argparse
import gzip
from base64 import b64decode
import importlib
import json
import math
import re
import sys
from threading import Lock, Thread
from io import BytesIO
from pose_client import request
from review_models import register_runtime
import review_verdicts

RANGE = re.compile(r'bytes=(\d*)-(\d*)')
GZIP_SUFFIXES = ('.json', '.js', '.mjs', '.html', '.css')
_GZIPPED = {}


def accepts_gzip(header):
    for part in (header or '').split(','):
        name, _, params = part.partition(';')
        if name.strip() == 'gzip':
            return params.replace(' ', '') != 'q=0'
    return False


def gzipped_file(target):
    """The gzip bytes of a text asset, recomputed only when its mtime or size changes (entries.json is 21 MB raw)."""
    st = target.stat()
    stamp = (st.st_mtime_ns, st.st_size)
    cached = _GZIPPED.get(target)
    if not cached or cached[0] != stamp:
        cached = _GZIPPED[target] = (stamp, gzip.compress(target.read_bytes(), 6))
    return cached[1]

POSE_LOCK=Lock()
CATALOG_LOCK=Lock()
CATALOG_MODULES=('museum_dsl', 'museum_fields', 'museum_scenarios')
_CATALOG_STAMP=None

ROOT=Path(__file__).resolve().parents[1]
# The one base URL of the live review server: preview.py, demo_record.py and colab_capture.py print links to it and
# start_review.ps1 starts it on the same port.
REVIEW_PORT=8767
REVIEW_BASE=f'http://127.0.0.1:{REVIEW_PORT}'


def catalog_sources(scripts_dir=None):
    base = Path(scripts_dir) if scripts_dir is not None else ROOT / 'scripts'
    paths = [base / name for name in ('museum_dsl.py', 'museum_fields.py', 'museum_scenarios.py', 'museum_scene_numbers.json', 'museum_steps.json')]
    parts_dir = base / 'museum_scenarios_parts'
    if parts_dir.is_dir():
        paths.extend(sorted(parts_dir.glob('*.py')))
    return paths


def catalog_stamp(scripts_dir=None):
    stamp = []
    for path in catalog_sources(scripts_dir):
        try:
            st = path.stat()
            stamp.append((str(path), st.st_mtime_ns, st.st_size))
        except FileNotFoundError:
            stamp.append((str(path), None, None))
    return tuple(stamp)


def refresh_scene_catalog(scripts_dir=None):
    """Reload museum catalog modules when any scene source file changes (caller holds CATALOG_LOCK)."""
    global _CATALOG_STAMP
    stamp = catalog_stamp(scripts_dir)
    if _CATALOG_STAMP == stamp:
        return False
    if any(name in sys.modules for name in CATALOG_MODULES):
        importlib.invalidate_caches()
        for name in CATALOG_MODULES:
            mod = sys.modules.get(name)
            if mod is not None:
                importlib.reload(mod)
    _CATALOG_STAMP = stamp
    return True
# The player page is copied into .local/previews by build_preview_hub.py; serve the tracked source so a stale copy never pairs old
# markup with current scripts. The generated Wiki home at .local/previews/index.html is preferred when built, falling back to the tracked shell.
LIVE_PAGES={'/.local/previews/player.html':ROOT/'preview/review/player.html'}
class Handler(SimpleHTTPRequestHandler):
    def translate_path(self, path):
        clean = unquote(urlsplit(path).path)
        if clean == '/.local/previews/index.html':
            built = ROOT/'.local/previews/index.html'
            return str(built if built.is_file() else ROOT/'preview/hub/index.html')
        live = LIVE_PAGES.get(clean)
        return str(live) if live else super().translate_path(path)

    def respond(self, body, status=200, content_type='application/json', headers=()):
        self.send_response(status)
        self.send_header('Content-Type', content_type)
        if content_type == 'application/json' and len(body) > 1024 and accepts_gzip(self.headers.get('Accept-Encoding')):
            body = gzip.compress(body, 6)
            headers = (*headers, ('Content-Encoding', 'gzip'), ('Vary', 'Accept-Encoding'))
        self.send_header('Content-Length', str(len(body)))
        for name, value in headers:
            self.send_header(name, value)
        self.end_headers()
        self.wfile.write(body)

    def respond_json(self, value, status=200):
        self.respond(json.dumps(value).encode(), status)

    def do_POST(self):
        if self.path == '/verdict':
            self.post_verdict()
            return
        if self.path != '/pose':
            self.send_error(404);return
        try:
            value = json.loads(self.rfile.read(int(self.headers.get('Content-Length', 0))))
            if not isinstance(value, dict) or value.get('op') not in ('register', 'render', 'release', 'leak', 'floorEffect', 'prop'):
                raise ValueError('Expected preview pose request')
            packed = value['op'] == 'render' and self.headers.get('Accept') == 'application/octet-stream'
            if packed:
                value['vertexFormat'] = 'float32le'
            with POSE_LOCK:
                if value['op'] == 'register' and 'modelId' in value:
                    ident = value['modelId']
                    if not isinstance(ident, str) or not re.fullmatch(r'[a-z0-9_]+', ident):
                        raise ValueError('Invalid runtime model id')
                    scale = value.get('scale', 1)
                    if type(scale) not in (int, float) or not math.isfinite(scale) or scale <= 0:
                        raise ValueError('Invalid review body scale')
                    registered = register_runtime(ident, scale)
                    model = registered['model']
                    clips = {**model['clips'], **model.get('behavior_clips', {})}
                    result = dict(id=registered['id'], actor=registered['actor'], clips={name: {
                        'duration': clip['duration'], 'loop': clip.get('loop', False),
                        'faces': clip.get('expression_spans', [])} for name, clip in clips.items()})
                else:
                    result = request(value)
        except (ValueError, RuntimeError, FileNotFoundError) as error:
            self.respond_json({'error': str(error)}, 400)
            return
        if packed:
            vertices = b64decode(result['vertices'])
            headers = []
            if 'emote' in result:
                headers.append(('X-Pose-Emote', quote(result['emote'], safe='')))
            if 'partnerVertices' in result:
                headers.append(('X-Pose-Partner-Offset', str(len(vertices))))
                headers.append(('X-Pose-Partner-Spacing', str(result['partnerSpacing'])))
                vertices += b64decode(result['partnerVertices'])
            if 'surfaceMark' in result:
                mark = result['surfaceMark']
                headers.append(('X-Pose-Surface-Mark', json.dumps({
                    'offset': len(vertices), 'texture': mark['texture'], 'opacity': mark['opacity']
                }, separators=(',', ':'))))
                vertices += b64decode(mark['vertices'])
            attachments = {key: result[key] for key in ('held', 'hat') if key in result}
            if attachments:
                headers.append(('X-Pose-Attachments', json.dumps(attachments, separators=(',', ':'))))
            self.respond(vertices, content_type='application/octet-stream', headers=headers)
        else:
            self.respond_json(result)

    def post_verdict(self):
        if self.headers.get_content_type() != 'application/json':
            self.respond_json({'error': '审阅请求须使用 JSON。'}, 415)
            return
        try:
            length = int(self.headers.get('Content-Length', 0))
            if not 0 < length <= 16 * 1024:
                raise ValueError('无效的审阅请求长度。')
            record = review_verdicts.append(json.loads(self.rfile.read(length)), review_verdicts.LOG)
        except ValueError as error:
            self.respond_json({'error': str(error)}, 400)
        except OSError:
            self.respond_json({'error': '无法写入审阅记录。'}, 500)
        else:
            self.respond_json(record)

    def get_playtest(self):
        # The in-game 待看 rows read from the current TODO and reload the scene catalog when its sources change.
        import playtest_list

        try:
            with CATALOG_LOCK:
                refresh_scene_catalog()
                # fields: the field headings in the scenes-catalog order, as the in-game tab sorts them.
                payload = dict(playtest_list.menu_payload(), fields=[title for title, _ in playtest_list.load_museum()[2]])
            self.respond_json(payload)
        except (OSError, SystemExit, ValueError, KeyError, SyntaxError) as error:
            self.respond_json({'error': f'无法读取试玩清单：{error}'}, 500)

    def do_GET(self):
        parsed = urlsplit(self.path)
        if parsed.path == '/review-health':
            self.respond_json({'project':'MCyukkuri','root':str(ROOT),'review':1})
            return
        if parsed.path == '/playtest':
            self.get_playtest()
            return
        if parsed.path == '/verdicts':
            self.respond_json(review_verdicts.latest(review_verdicts.LOG))
            return
        requested=unquote(parsed.path)
        aliases={'/':'/.local/previews/index.html','/preview':'/.local/previews/index.html',
                 '/preview/':'/.local/previews/index.html','/player.html':'/.local/previews/player.html',
                 '/preview/review/index.html':'/.local/previews/models/index.html'}
        if requested in ('/player.html', aliases['/player.html']):
            query = dict(parse_qsl(parsed.query))
            if moment := query.pop('moment', None):
                from build_player_entries import moment_entry_id

                query['entry'] = moment_entry_id(moment)
                self.send_response(302)
                self.send_header('Location', aliases['/player.html'] + '?' + urlencode(query))
                self.end_headers()
                return
        if requested in aliases:
            target=aliases[requested]+('?' + parsed.query if parsed.query else '')
            self.send_response(302);self.send_header('Location',target);self.end_headers();return
        super().do_GET()

    def send_head(self):
        # GET and HEAD must check the same file that the static handler opens.
        target = Path(self.translate_path(self.path)).resolve()
        allowed = [(ROOT / p).resolve() for p in ('.local/previews', 'preview', 'src/main/resources/assets', 'art', 'standards', 'docs')]
        private = (ROOT / '.local/previews').resolve()
        if (not any(target.is_relative_to(base) for base in allowed) or not target.is_file()
                or target.is_relative_to(private) and target.relative_to(private).parts[0].startswith('_')):
            self.send_error(404);return
        if (span := RANGE.fullmatch(self.headers.get('Range', '').strip())) and (part := self.send_range(target, span)):
            return part
        if target.suffix in GZIP_SUFFIXES and accepts_gzip(self.headers.get('Accept-Encoding')):
            body = gzipped_file(target)
            self.send_response(200)
            self.send_header('Content-Type', self.guess_type(str(target)))
            self.send_header('Content-Encoding', 'gzip')
            self.send_header('Vary', 'Accept-Encoding')
            self.send_header('Content-Length', str(len(body)))
            self.end_headers()
            return BytesIO(body)
        return super().send_head()
    def send_range(self, target, span):
        # Browsers seek a <video> only when the server answers byte ranges (206); the plain static handler always sends 200.
        size = target.stat().st_size
        first, last = span.groups()
        if first:
            start, end = int(first), min(int(last), size-1) if last else size-1
        elif last:
            start, end = max(size-int(last), 0), size-1
        else:
            return None
        if start > end or start >= size:
            self.send_response(416);self.send_header('Content-Range', f'bytes */{size}');self.end_headers();return BytesIO()
        with open(target, 'rb') as f:
            f.seek(start);body = f.read(end-start+1)
        self.send_response(206)
        self.send_header('Content-Type', self.guess_type(str(target)))
        self.send_header('Content-Range', f'bytes {start}-{end}/{size}')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        return BytesIO(body)
    def end_headers(self):
        self.send_header('Cache-Control','no-cache')
        self.send_header('Accept-Ranges','bytes')
        super().end_headers()
    def log_message(self,format,*args):
        # pythonw (the usual way it runs) has no stderr: writing there raised mid-request and dropped the connection.
        if sys.stderr is not None and len(args)>1 and str(args[1]) not in ('200','206','304'):
            super().log_message(format,*args)

def warm_playtest():
    # The first /playtest reads the TODO and scene files of two commits through git; doing it at startup keeps the
    # inbox page from reflowing seconds after it opens (later loads reuse the commit-keyed cache).
    try:
        import playtest_list
        with CATALOG_LOCK:
            refresh_scene_catalog()
            playtest_list.menu_payload();playtest_list.load_museum()
    except (OSError,SystemExit,ValueError,KeyError,SyntaxError):
        pass

def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--port',type=int,default=REVIEW_PORT)
    parser.add_argument('--host',default='127.0.0.1',help='bind address; 0.0.0.0 lets phones on LAN/Tailscale connect')
    args=parser.parse_args()
    server=ThreadingHTTPServer((args.host,args.port),partial(Handler,directory=str(ROOT)))
    print(f'http://{args.host}:{server.server_port}/.local/previews/index.html', flush=True)
    Thread(target=warm_playtest,daemon=True).start()
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        server.server_close()


if __name__ == '__main__':
    main()
