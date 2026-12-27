"""Unit tests for scripts/busy.py playing detection, compile slots, affinity mask, and Colab routing guard."""
import os
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import busy

TMP = Path(__file__).resolve().parents[1] / '.local/tmp'


class BusyTests(unittest.TestCase):
    def test_matches_labplayer_and_league_only(self):
        rows = [
            {'Name': 'java.exe', 'ProcessId': 1, 'CommandLine': 'java --username LabPlayer --quickPlaySingleplayer x'},
            {'Name': 'java.exe', 'ProcessId': 2, 'CommandLine': 'java -jar smoke-server.jar nogui'},
            {'Name': 'League of Legends.exe', 'ProcessId': 3, 'CommandLine': 'lol'},
            {'Name': 'LeagueClient.exe', 'ProcessId': 4, 'CommandLine': 'client'},
            {'Name': 'python.exe', 'ProcessId': 5, 'CommandLine': 'python LabPlayer.py'},
        ]
        reasons = busy.match_playing_processes(rows)
        self.assertEqual(reasons, ['LabPlayer PID=1', 'League of Legends.exe PID=3', 'LeagueClient.exe PID=4'])

    def test_game_flag_short_circuits_process_query(self):
        TMP.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=TMP) as td:
            flag = Path(td) / 'game.flag'
            flag.write_text('playing\n', encoding='utf-8')
            with patch.dict(os.environ, {'MCY_BUSY': ''}), \
                    patch.object(busy, 'query_relevant_processes', side_effect=AssertionError('must not scan')):
                self.assertTrue(busy.is_playing(flag_path=flag))
            flag.unlink()
            with patch.dict(os.environ, {'MCY_BUSY': ''}):
                self.assertFalse(busy.is_playing(flag_path=flag, processes=[]))

    def test_compile_slots_by_playing_and_memory(self):
        self.assertEqual(busy.compile_slots(playing=True, free_gb=64.0), 1)
        self.assertEqual(busy.compile_slots(playing=False, free_gb=16.0), 3)
        self.assertEqual(busy.compile_slots(playing=False, free_gb=6.0), 2)
        self.assertEqual(busy.compile_slots(playing=False, free_gb=2.0), 1)
        self.assertEqual(busy.compile_slots(playing=False, free_gb=None), 3)

    def test_affinity_mask_uses_top_four_threads(self):
        self.assertEqual(busy.affinity_mask_for_4_threads(16), 0xF000)
        self.assertEqual(busy.affinity_mask_for_4_threads(8), 0xF0)
        self.assertEqual(busy.affinity_mask_for_4_threads(4), 0xF)
        self.assertEqual(busy.affinity_mask_for_4_threads(2), 0x3)

    def test_should_route_colab_respects_env_and_platform(self):
        with patch.object(busy.os, 'name', 'posix'):
            self.assertFalse(busy.should_route_colab(playing=True))
        with patch.object(busy.os, 'name', 'nt'), patch.dict(os.environ, {'MCY_NO_COLAB': '1', 'MCY_FORCE_COLAB': ''}):
            self.assertFalse(busy.should_route_colab(playing=True))
        with patch.object(busy.os, 'name', 'nt'), patch.dict(os.environ, {'MCY_NO_COLAB': '', 'MCY_FORCE_COLAB': '1'}):
            self.assertTrue(busy.should_route_colab(playing=False))
        with patch.object(busy.os, 'name', 'nt'), patch.dict(os.environ, {'MCY_NO_COLAB': '', 'MCY_FORCE_COLAB': ''}):
            self.assertTrue(busy.should_route_colab(playing=True))
            self.assertFalse(busy.should_route_colab(playing=False))


if __name__ == '__main__':
    unittest.main(verbosity=2)
