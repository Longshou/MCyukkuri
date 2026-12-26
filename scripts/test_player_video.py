"""Offline checks of the 放映室 video renderer's frame schedule, ffmpeg arguments and audio mix plan, and the inbox card."""
import json
from pathlib import Path
import shutil
import subprocess
import sys
import unittest

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import preview

NODE = shutil.which('node')


def evaluate(expression):
    script = (f"import {{frameTimes, ffmpegArgs, audioFilter, parseChromeArgs, DEFAULT_CHROME_ARGS}} from {json.dumps((HERE/'player_video.mjs').as_uri())};"
              f"console.log(JSON.stringify({expression}));")
    result = subprocess.run([NODE, '--input-type=module', '-e', script], capture_output=True, text=True, check=True)
    return json.loads(result.stdout)


@unittest.skipUnless(NODE, 'node not installed')
class RenderPlanTests(unittest.TestCase):
    def test_frames_sit_on_a_fixed_grid_and_end_at_the_duration(self):
        times = evaluate('frameTimes(2, 30)')
        self.assertEqual(len(times), 60)
        self.assertEqual((times[0], times[1], times[-1]), (0, 1 / 30, 59 / 30))
        self.assertEqual(len(evaluate('frameTimes(161, 30)')), 4830)
        odd = evaluate('frameTimes(1.01, 30)')
        self.assertEqual(len(odd), 31)
        self.assertLessEqual(odd[-1], 1.01)
        self.assertEqual(evaluate('frameTimes(0, 30)'), [0])

    def test_ffmpeg_encodes_constant_rate_h264_yuv420p_faststart(self):
        args = evaluate("ffmpegArgs({fps: 30, out: 'o.mp4'})")
        self.assertEqual(args[args.index('-framerate') + 1], '30')
        self.assertEqual(args[args.index('-r') + 1], '30')
        self.assertEqual(args[args.index('-fps_mode') + 1], 'cfr')
        self.assertEqual(args[args.index('-pix_fmt') + 1], 'yuv420p')
        self.assertIn('scale=in_range=full:out_range=limited,format=yuv420p', args)
        self.assertEqual(args[args.index('-movflags') + 1], '+faststart')
        self.assertIn('libx264', args)
        self.assertIn('-an', args)
        self.assertEqual(args[-1], 'o.mp4')

    def test_chrome_args_default_unchanged_and_custom_parsed(self):
        self.assertEqual(evaluate("parseChromeArgs('')"),
                         ['--use-angle=d3d11', '--enable-gpu', '--ignore-gpu-blocklist'])
        self.assertEqual(evaluate("parseChromeArgs('--no-sandbox  --use-angle=swiftshader-webgl')"),
                         ['--no-sandbox', '--use-angle=swiftshader-webgl'])

    def test_voice_line_is_mixed_at_its_playback_rate(self):
        plan = {'pitch': 1.2, 'end': 1.5}
        self.assertEqual(evaluate(f'audioFilter({json.dumps(plan)}, 44100, 4)'),
                         'atrim=0:1.5,asetrate=52920,aresample=48000,apad=whole_dur=4')
        args = evaluate("ffmpegArgs({fps: 30, out: 'o.mp4', audio: {file: 'v.ogg', plan: "
                        f"{json.dumps(plan)}, sampleRate: 44100}}, duration: 4}})")
        self.assertEqual(args[args.index('v.ogg') - 1], '-i')
        self.assertEqual(args[args.index('-af') + 1].count('whole_dur=4'), 1)
        self.assertNotIn('-an', args)


class CardTests(unittest.TestCase):
    def test_a_rendered_card_shows_its_video_first_and_links_the_interactive_player(self):
        item = dict(id='card', title='T', decision='D', url='../player.html?entry=e', entry='e', kind='motion',
                    video='../player-video/e.mp4')
        card = preview.inbox_card(item, '../thumb.png')
        self.assertLess(card.index('<video'), card.index('<h3>'))
        self.assertIn('src="../player-video/e.mp4"', card)
        self.assertIn('在 3D 放映室打开', card)
        self.assertNotIn('thumb.png', card)
        plain = preview.inbox_card({k: v for k, v in item.items() if k != 'video'}, None)
        self.assertNotIn('<video', plain)
        self.assertIn('打开预览', plain)


if __name__ == '__main__':
    unittest.main(verbosity=2)
