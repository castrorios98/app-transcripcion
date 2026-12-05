#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Automated tests for tools/asr_evaluator.py (standard library only)."""

import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "tools"))
from asr_evaluator import evaluate, strip_accents, normalize, tokenize, edit_alignment, char_edit_distance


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
            rc = main(["--ref", ref, "--hyp", hyp, "--format", "text"])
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
                rc = main(["--ref", ref, "--hyp", hyp, "--format", "json"])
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
        from asr_evaluator import load_names
        fd, path = tempfile.mkstemp(suffix=".json")
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump(["jesús", "maría"], fh)
        try:
            names = load_names(path)
            self.assertEqual(names, ["jesús", "maría"])
        finally:
            os.remove(path)

    def test_names_json_dict(self):
        from asr_evaluator import load_names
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


if __name__ == "__main__":
    unittest.main()
