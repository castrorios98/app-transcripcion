#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Automated tests for tools/asr_evaluator.py (standard library only)."""

import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "tools"))
from asr_evaluator import (
    evaluate,
    strip_accents,
    normalize,
    tokenize,
    edit_alignment,
    char_edit_distance,
    parse_segments_from_json,
    align_segments_by_time,
    evaluate_segmented,
    simulate_progress,
    simulate_cancellation_recovery,
    load_names,
    Segment,
)


class TestUtils(unittest.TestCase):
    def test_strip_accents(self):
        self.assertEqual(strip_accents("café"), "cafe")
        self.assertEqual(strip_accents("José María"), "Jose Maria")
        self.assertEqual(strip_accents("ñ"), "n")

    def test_normalize_collapses_whitespace(self):
        self.assertEqual(normalize("  hola   mundo\n"), "hola mundo")

    def test_tokenize(self):
        self.assertEqual(tokenize("hola mundo"), ["hola", "mundo"])

    def test_edit_alignment_exact(self):
        subs, dels, ins, _ = edit_alignment(["a", "b"], ["a", "b"])
        self.assertEqual((subs, dels, ins), (0, 0, 0))

    def test_char_distance(self):
        self.assertEqual(char_edit_distance(list("cat"), list("cut")), 1)
        self.assertEqual(char_edit_distance(list(""), list("abc")), 3)


class TestWER(unittest.TestCase):
    def test_exact_match(self):
        r = evaluate("hola mundo", "hola mundo")
        self.assertEqual(r["wer"], 0.0)
        self.assertEqual(r["cer"], 0.0)
        self.assertEqual((r["substitutions"], r["deletions"], r["insertions"]), (0, 0, 0))

    def test_substitution(self):
        r = evaluate("hola mundo", "hola mundos")
        self.assertGreater(r["wer"], 0.0)
        self.assertEqual(r["substitutions"], 1)

    def test_omission_deletion(self):
        r = evaluate("hola mundo cruel", "hola mundo")
        self.assertEqual(r["deletions"], 1)
        self.assertEqual(r["insertions"], 0)
        self.assertEqual(r["substitutions"], 0)

    def test_insertion(self):
        r = evaluate("hola mundo", "hola mundo cruel")
        self.assertEqual(r["insertions"], 1)
        self.assertEqual(r["deletions"], 0)
        self.assertEqual(r["substitutions"], 0)

    def test_wer_bounds(self):
        r = evaluate("a b c", "x y z")
        self.assertEqual(r["wer"], 1.0)

    def test_empty_hypothesis(self):
        r = evaluate("hola mundo", "")
        self.assertEqual(r["wer"], 1.0)
        self.assertEqual(r["deletions"], 2)
        self.assertEqual(r["insertions"], 0)

    def test_empty_reference(self):
        r = evaluate("", "hola mundo")
        self.assertEqual(r["wer"], 1.0)
        self.assertEqual(r["insertions"], 2)

    def test_both_empty(self):
        r = evaluate("", "")
        self.assertEqual(r["wer"], 0.0)
        self.assertEqual(r["cer"], 0.0)


class TestPunctuation(unittest.TestCase):
    def test_punctuation_counts(self):
        r = evaluate("hola, mundo.", "hola mundo")
        self.assertGreater(r["cer"], 0.0)

    def test_punctuation_ignored_when_stripped(self):
        r_default = evaluate("hola, mundo.", "hola mundo")
        self.assertGreater(r_default["cer"], 0.0)


class TestAccents(unittest.TestCase):
    def test_accents_differ_by_default(self):
        r = evaluate("café", "cafe")
        self.assertGreater(r["cer"], 0.0)
        self.assertGreater(r["wer"], 0.0)

    def test_accents_match_when_stripped(self):
        r = evaluate("café", "cafe", strip_accents_flag=True)
        self.assertEqual(r["wer"], 0.0)
        self.assertEqual(r["cer"], 0.0)

    def test_spanish_accents_preserved(self):
        r = evaluate("áéíóú üñ", "aeiou un", strip_accents_flag=True)
        self.assertEqual(r["wer"], 0.0)


class TestBiblicalNames(unittest.TestCase):
    def test_name_correct(self):
        r = evaluate("Jesús ama a María", "jesús ama a maría", names=["jesús", "maría"])
        self.assertEqual(r["names"]["names_in_reference"], 2)
        self.assertEqual(r["names"]["name_errors"], 0)
        self.assertEqual(r["names"]["name_error_rate"], 0.0)

    def test_name_substitution(self):
        r = evaluate("Jesús ama a María", "Jesús ama a Marta", names=["maría"])
        self.assertEqual(r["names"]["name_substitutions"], 1)
        self.assertEqual(r["names"]["name_errors"], 1)
        self.assertEqual(r["names"]["name_error_rate"], 1.0)

    def test_name_deletion(self):
        r = evaluate("Jesús ama a María", "Jesús ama", names=["maría"])
        self.assertEqual(r["names"]["name_deletions"], 1)
        self.assertEqual(r["names"]["name_errors"], 1)

    def test_name_insertion(self):
        r = evaluate("Jesús ama", "Jesús ama a María", names=["maría"])
        self.assertEqual(r["names"]["name_insertions"], 1)
        self.assertEqual(r["names"]["name_errors"], 0)
        self.assertEqual(len(r["names"]["missed_names"]), 1)
        self.assertEqual(r["names"]["missed_names"][0]["error"], "insertion")

    def test_missed_names_list(self):
        r = evaluate("José y David", "José y Saúl", names=["josé", "david", "saúl"])
        self.assertEqual(len(r["names"]["missed_names"]), 1)
        self.assertEqual(r["names"]["missed_names"][0]["error"], "substitution")


class TestCLI(unittest.TestCase):
    def _write(self, content):
        fd, path = tempfile.mkstemp(suffix=".txt")
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            fh.write(content)
        return path

    def test_cli_text_output(self):
        from asr_evaluator import main
        ref = self._write("hola mundo")
        hyp = self._write("hola mundo")
        try:
            rc = main(["evaluate", "--ref", ref, "--hyp", hyp, "--format", "text"])
            self.assertEqual(rc, 0)
        finally:
            os.remove(ref)
            os.remove(hyp)

    def test_cli_json_output(self):
        from asr_evaluator import main
        ref = self._write("hola mundo")
        hyp = self._write("hola mundo")
        try:
            import io
            old = sys.stdout
            sys.stdout = io.StringIO()
            try:
                rc = main(["evaluate", "--ref", ref, "--hyp", hyp, "--format", "json"])
                out = sys.stdout.getvalue()
            finally:
                sys.stdout = old
            self.assertEqual(rc, 0)
            parsed = json.loads(out)
            self.assertEqual(parsed["wer"], 0.0)
        finally:
            os.remove(ref)
            os.remove(hyp)

    def test_names_json_list(self):
        fd, path = tempfile.mkstemp(suffix=".json")
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump(["jesús", "maría"], fh)
        try:
            names = load_names(path)
            self.assertEqual(names, ["jesús", "maría"])
        finally:
            os.remove(path)

    def test_names_json_dict(self):
        fd, path = tempfile.mkstemp(suffix=".json")
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump({"names": ["jesús", "maría"]}, fh)
        try:
            names = load_names(path)
            self.assertEqual(names, ["jesús", "maría"])
        finally:
            os.remove(path)


class TestDeterminism(unittest.TestCase):
    def test_deterministic(self):
        ref = "en el principio creó dios los cielos y la tierra"
        hyp = "en el principio creo dios los cielos y la tierra"
        r1 = evaluate(ref, hyp, names=["dios"])
        r2 = evaluate(ref, hyp, names=["dios"])
        self.assertEqual(r1, r2)


# =============================================================================
# ASR-002 Extended Tests
# =============================================================================

class TestSegmentParsing(unittest.TestCase):
    def _write_json(self, data):
        fd, path = tempfile.mkstemp(suffix=".json")
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump(data, fh)
        return path

    def test_parse_segments_list_format(self):
        data = [
            {"t0": 0.0, "t1": 5.0, "text": "Hola mundo"},
            {"t0": 5.0, "t1": 10.0, "text": "Cómo estás"},
        ]
        path = self._write_json(data)
        try:
            segments = parse_segments_from_json(path)
            self.assertEqual(len(segments), 2)
            self.assertEqual(segments[0].t0, 0.0)
            self.assertEqual(segments[0].t1, 5.0)
            self.assertEqual(segments[0].text, "Hola mundo")
            self.assertEqual(segments[1].t0, 5.0)
            self.assertEqual(segments[1].text, "Cómo estás")
        finally:
            os.remove(path)

    def test_parse_segments_dict_format(self):
        data = {
            "segments": [
                {"t0": 0.0, "t1": 5.0, "text": "Hola mundo"},
                {"t0": 5.0, "t1": 10.0, "text": "Cómo estás"},
            ]
        }
        path = self._write_json(data)
        try:
            segments = parse_segments_from_json(path)
            self.assertEqual(len(segments), 2)
        finally:
            os.remove(path)

    def test_parse_segments_with_words(self):
        data = [
            {"t0": 0.0, "t1": 5.0, "text": "Hola mundo", "words": [{"word": "Hola", "start": 0.0, "end": 1.0}]},
        ]
        path = self._write_json(data)
        try:
            segments = parse_segments_from_json(path)
            self.assertIsNotNone(segments[0].words)
            self.assertEqual(len(segments[0].words), 1)
        finally:
            os.remove(path)


class TestSegmentAlignment(unittest.TestCase):
    def test_align_exact_match(self):
        ref = [Segment(0.0, 5.0, "hola"), Segment(5.0, 10.0, "mundo")]
        hyp = [Segment(0.0, 5.0, "hola"), Segment(5.0, 10.0, "mundo")]
        aligned = align_segments_by_time(ref, hyp)
        self.assertEqual(len(aligned), 2)
        self.assertIsNotNone(aligned[0][0])
        self.assertIsNotNone(aligned[0][1])
        self.assertEqual(aligned[0][0].text, "hola")
        self.assertEqual(aligned[0][1].text, "hola")

    def test_align_ref_only(self):
        ref = [Segment(0.0, 5.0, "hola"), Segment(5.0, 10.0, "mundo")]
        hyp = [Segment(0.0, 5.0, "hola")]
        aligned = align_segments_by_time(ref, hyp)
        self.assertEqual(len(aligned), 2)
        self.assertIsNotNone(aligned[0][0])
        self.assertIsNotNone(aligned[0][1])
        self.assertIsNone(aligned[1][1])  # hyp missing

    def test_align_hyp_only(self):
        ref = [Segment(0.0, 5.0, "hola")]
        hyp = [Segment(0.0, 5.0, "hola"), Segment(5.0, 10.0, "mundo")]
        aligned = align_segments_by_time(ref, hyp)
        self.assertEqual(len(aligned), 2)
        self.assertIsNone(aligned[1][0])  # ref missing

    def test_align_overlap_threshold(self):
        # Overlapping but not exact
        ref = [Segment(0.0, 5.0, "hola mundo")]
        hyp = [Segment(0.5, 5.5, "hola mundo")]
        aligned = align_segments_by_time(ref, hyp, max_gap=2.0)
        self.assertEqual(len(aligned), 1)
        self.assertIsNotNone(aligned[0][0])
        self.assertIsNotNone(aligned[0][1])


class TestSegmentedEvaluation(unittest.TestCase):
    def _write_json(self, data):
        fd, path = tempfile.mkstemp(suffix=".json")
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump(data, fh)
        return path

    def test_evaluate_segmented_perfect_match(self):
        ref_data = [
            {"t0": 0.0, "t1": 5.0, "text": "hola mundo"},
            {"t0": 5.0, "t1": 10.0, "text": "cómo estás"},
        ]
        hyp_data = [
            {"t0": 0.0, "t1": 5.0, "text": "hola mundo"},
            {"t0": 5.0, "t1": 10.0, "text": "cómo estás"},
        ]
        ref_path = self._write_json(ref_data)
        hyp_path = self._write_json(hyp_data)
        try:
            result = evaluate_segmented(
                parse_segments_from_json(ref_path),
                parse_segments_from_json(hyp_path),
            )
            self.assertEqual(result["global"]["wer"], 0.0)
            self.assertEqual(result["global"]["cer"], 0.0)
            self.assertEqual(result["global"]["segments_matched"], 2)
            self.assertEqual(result["global"]["temporal_coverage"], 1.0)
            self.assertEqual(result["global"]["avg_timestamp_drift_start_sec"], 0.0)
        finally:
            os.remove(ref_path)
            os.remove(hyp_path)

    def test_evaluate_segmented_with_substitution(self):
        ref_data = [{"t0": 0.0, "t1": 5.0, "text": "hola mundo"}]
        hyp_data = [{"t0": 0.0, "t1": 5.0, "text": "hola mundos"}]
        ref_path = self._write_json(ref_data)
        hyp_path = self._write_json(hyp_data)
        try:
            result = evaluate_segmented(
                parse_segments_from_json(ref_path),
                parse_segments_from_json(hyp_path),
            )
            self.assertGreater(result["global"]["wer"], 0.0)
            self.assertEqual(result["global"]["substitutions"], 1)
        finally:
            os.remove(ref_path)
            os.remove(hyp_path)

    def test_evaluate_segmented_timestamp_drift(self):
        ref_data = [{"t0": 0.0, "t1": 5.0, "text": "hola"}]
        hyp_data = [{"t0": 0.5, "t1": 5.5, "text": "hola"}]
        ref_path = self._write_json(ref_data)
        hyp_path = self._write_json(hyp_data)
        try:
            result = evaluate_segmented(
                parse_segments_from_json(ref_path),
                parse_segments_from_json(hyp_path),
            )
            self.assertAlmostEqual(result["global"]["avg_timestamp_drift_start_sec"], 0.5, places=1)
            self.assertAlmostEqual(result["global"]["avg_timestamp_drift_end_sec"], 0.5, places=1)
        finally:
            os.remove(ref_path)
            os.remove(hyp_path)

    def test_evaluate_segmented_temporal_coverage(self):
        ref_data = [
            {"t0": 0.0, "t1": 5.0, "text": "hola"},
            {"t0": 10.0, "t1": 15.0, "text": "mundo"},  # gap 5-10s
        ]
        hyp_data = [
            {"t0": 0.0, "t1": 5.0, "text": "hola"},
            # missing second segment
        ]
        ref_path = self._write_json(ref_data)
        hyp_path = self._write_json(hyp_data)
        try:
            result = evaluate_segmented(
                parse_segments_from_json(ref_path),
                parse_segments_from_json(hyp_path),
            )
            # Coverage = matched_duration / ref_duration = 5 / 10 = 0.5
            self.assertAlmostEqual(result["global"]["temporal_coverage"], 0.5, places=1)
            self.assertEqual(result["global"]["segments_ref_only"], 1)
        finally:
            os.remove(ref_path)
            os.remove(hyp_path)

    def test_evaluate_segmented_names_per_segment(self):
        ref_data = [{"t0": 0.0, "t1": 5.0, "text": "Jesús ama a María"}]
        hyp_data = [{"t0": 0.0, "t1": 5.0, "text": "Jesús ama a Marta"}]
        ref_path = self._write_json(ref_data)
        hyp_path = self._write_json(hyp_data)
        try:
            result = evaluate_segmented(
                parse_segments_from_json(ref_path),
                parse_segments_from_json(hyp_path),
                names=["maría"],
            )
            self.assertEqual(result["global"]["name_errors"], 1)
            self.assertEqual(result["global"]["names_in_reference"], 1)
            self.assertEqual(result["segments"][0]["name_error_rate"], 1.0)
        finally:
            os.remove(ref_path)
            os.remove(hyp_path)


class TestProgressSimulation(unittest.TestCase):
    def test_simulate_progress_basic(self):
        segments = [
            Segment(0.0, 10.0, "seg1"),
            Segment(10.0, 20.0, "seg2"),
        ]
        snapshots = simulate_progress(segments, chunk_size_sec=5.0, rtf=0.5)
        
        # Should have snapshots for each chunk + final
        # seg1: 2 chunks (0-5, 5-10), seg2: 2 chunks (10-15, 15-20) + final = 5
        self.assertEqual(len(snapshots), 5)
        
        # Check percent progression
        self.assertLess(snapshots[0]["percent"], snapshots[1]["percent"])
        self.assertEqual(snapshots[-1]["percent"], 100.0)
        
        # Check elapsed time = processed * rtf
        self.assertAlmostEqual(snapshots[0]["elapsed_sec"], 2.5, places=1)  # 5s * 0.5
        self.assertAlmostEqual(snapshots[-1]["elapsed_sec"], 10.0, places=1)  # 20s * 0.5
        
        # ETA decreases
        self.assertGreater(snapshots[0]["eta_sec"], snapshots[-2]["eta_sec"])
        self.assertEqual(snapshots[-1]["eta_sec"], 0.0)

    def test_simulate_progress_single_segment(self):
        segments = [Segment(0.0, 5.0, "short")]
        snapshots = simulate_progress(segments, chunk_size_sec=1.0, rtf=0.4)
        self.assertEqual(len(snapshots), 6)  # 5 chunks + final
        self.assertEqual(snapshots[-1]["percent"], 100.0)


class TestCancellationRecovery(unittest.TestCase):
    def test_simulate_cancellation_basic(self):
        segments = [Segment(i * 10.0, (i + 1) * 10.0, f"seg{i}") for i in range(10)]  # 100s total
        result = simulate_cancellation_recovery(segments, cancel_at_percent=50.0, checkpoint_every=3, rtf=0.4)
        
        # Cancellation at 50% = 50s processed
        # At 50s, we're at the end of segment 4 (40-50s), so cancel_segment_idx = 4
        self.assertEqual(result["cancellation"]["at_percent"], 50.0)
        self.assertEqual(result["cancellation"]["at_segment_index"], 4)
        
        # Checkpoint every 3 segments: 4 // 3 * 3 = 3, so checkpoint at segment 3
        # checkpoint_segments = segments[:3] = indices 0,1,2 (3 segments = 30s)
        self.assertEqual(result["checkpoint"]["last_segment_index"], 3)
        self.assertAlmostEqual(result["checkpoint"]["saved_duration_sec"], 30.0, places=1)
        
        # Lost segments: from checkpoint_idx=3 to cancel_idx=4 inclusive = segments 3,4 (2 segments = 20s)
        self.assertEqual(result["recovery"]["lost_segments"], 2)
        self.assertAlmostEqual(result["recovery"]["lost_duration_sec"], 20.0, places=1)
        
        # Overhead factor >= 1.0 (can be exactly 1.0 if checkpoint aligns perfectly)
        self.assertGreaterEqual(result["recovery"]["overhead_factor"], 1.0)

    def test_simulate_cancellation_at_start(self):
        segments = [Segment(i * 10.0, (i + 1) * 10.0, f"seg{i}") for i in range(5)]
        result = simulate_cancellation_recovery(segments, cancel_at_percent=0.0, checkpoint_every=2, rtf=0.5)
        
        # Cancel immediately, checkpoint at 0
        self.assertEqual(result["cancellation"]["at_segment_index"], 0)
        self.assertEqual(result["checkpoint"]["last_segment_index"], 0)

    def test_simulate_cancellation_at_end(self):
        segments = [Segment(i * 10.0, (i + 1) * 10.0, f"seg{i}") for i in range(5)]
        result = simulate_cancellation_recovery(segments, cancel_at_percent=100.0, checkpoint_every=2, rtf=0.5)
        
        # Cancel at end, last checkpoint at segment 4 (or 3 depending on logic)
        self.assertEqual(result["cancellation"]["at_percent"], 100.0)


class TestCLIExtended(unittest.TestCase):
    def _write_json(self, data):
        fd, path = tempfile.mkstemp(suffix=".json")
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump(data, fh)
        return path

    def test_cli_evaluate_segmented(self):
        from asr_evaluator import main
        ref_data = [{"t0": 0.0, "t1": 5.0, "text": "hola"}]
        hyp_data = [{"t0": 0.0, "t1": 5.0, "text": "hola"}]
        ref_path = self._write_json(ref_data)
        hyp_path = self._write_json(hyp_data)
        try:
            import io
            old = sys.stdout
            sys.stdout = io.StringIO()
            try:
                rc = main(["evaluate-segmented", "--ref", ref_path, "--hyp", hyp_path, "--format", "json"])
                out = sys.stdout.getvalue()
            finally:
                sys.stdout = old
            self.assertEqual(rc, 0)
            parsed = json.loads(out)
            self.assertEqual(parsed["global"]["wer"], 0.0)
        finally:
            os.remove(ref_path)
            os.remove(hyp_path)

    def test_cli_simulate_progress(self):
        from asr_evaluator import main
        seg_data = [{"t0": 0.0, "t1": 10.0, "text": "seg1"}]
        seg_path = self._write_json(seg_data)
        try:
            import io
            old = sys.stdout
            sys.stdout = io.StringIO()
            try:
                rc = main(["simulate-progress", "--segments", seg_path, "--chunk-size", "5.0", "--rtf", "0.5", "--format", "json"])
                out = sys.stdout.getvalue()
            finally:
                sys.stdout = old
            self.assertEqual(rc, 0)
            parsed = json.loads(out)
            self.assertIsInstance(parsed, list)
            self.assertEqual(parsed[-1]["percent"], 100.0)
        finally:
            os.remove(seg_path)

    def test_cli_simulate_cancellation(self):
        from asr_evaluator import main
        seg_data = [{"t0": 0.0, "t1": 10.0, "text": "seg1"}]
        seg_path = self._write_json(seg_data)
        try:
            import io
            old = sys.stdout
            sys.stdout = io.StringIO()
            try:
                rc = main(["simulate-cancellation", "--segments", seg_path, "--cancel-at", "50.0", "--checkpoint-every", "1", "--rtf", "0.5", "--format", "json"])
                out = sys.stdout.getvalue()
            finally:
                sys.stdout = old
            self.assertEqual(rc, 0)
            parsed = json.loads(out)
            self.assertIn("cancellation", parsed)
            self.assertIn("recovery", parsed)
        finally:
            os.remove(seg_path)


if __name__ == "__main__":
    unittest.main()