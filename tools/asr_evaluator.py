#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Reproducible ASR evaluator, Python standard library only.

Computes WER, CER and biblical-name error rates from reference/hypothesis text.
Deterministic: no audio engine, no network, no external dependencies, no random.
"""

import argparse
import json
import sys
import unicodedata


BIBLICAL_NAMES_DEFAULT = [
    "adán", "eva", "caín", "abel", "noé", "abraham", "sara", "isaac", "jacobo",
    "josé", "mara", "moisés", "aarón", "josué", "gideón", "samuel", "david",
    "saúl", "salomón", "elías", "eliseo", "jonás", "daniel", "esdras", "nehemías",
    "esther", "job", "isaías", "jeremías", "ezequiel", "maría", "jesús",
    "pedro", "pablo", "juan", "mateo", "marcos", "lucas",
    "génesis", "éxodo", "levítico", "numeros", "deuteronomio", "josue",
    "rut", "1 samuel", "2 samuel", "1 reyes", "2 reyes",
]


def strip_accents(text):
    return "".join(
        ch for ch in unicodedata.normalize("NFD", text)
        if unicodedata.category(ch) != "Mn"
    )


def normalize(text, lowercase=True, strip_accents_flag=False):
    if lowercase:
        text = text.lower()
    if strip_accents_flag:
        text = strip_accents(text)
    text = text.replace("\n", " ").replace("\r", " ")
    text = " ".join(text.split())
    return text


def tokenize(text):
    return text.split()


def edit_alignment(ref_tokens, hyp_tokens):
    n = len(ref_tokens)
    m = len(hyp_tokens)
    dp = [[0] * (m + 1) for _ in range(n + 1)]
    for i in range(n + 1):
        dp[i][0] = i
    for j in range(m + 1):
        dp[0][j] = j
    for i in range(1, n + 1):
        ri = ref_tokens[i - 1]
        row_i = dp[i]
        row_im1 = dp[i - 1]
        for j in range(1, m + 1):
            if ri == hyp_tokens[j - 1]:
                row_i[j] = row_im1[j - 1]
            else:
                deletion = row_im1[j] + 1
                insertion = row_i[j - 1] + 1
                substitution = row_im1[j - 1] + 1
                best = deletion
                if insertion < best:
                    best = insertion
                if substitution < best:
                    best = substitution
                row_i[j] = best
    pairs = []
    i = n
    j = m
    while i > 0 or j > 0:
        if i > 0 and j > 0 and ref_tokens[i - 1] == hyp_tokens[j - 1] and dp[i][j] == dp[i - 1][j - 1]:
            pairs.append((ref_tokens[i - 1], hyp_tokens[j - 1], "match"))
            i -= 1
            j -= 1
        elif i > 0 and dp[i][j] == dp[i - 1][j] + 1:
            pairs.append((ref_tokens[i - 1], None, "deletion"))
            i -= 1
        elif j > 0 and dp[i][j] == dp[i][j - 1] + 1:
            pairs.append((None, hyp_tokens[j - 1], "insertion"))
            j -= 1
        else:
            pairs.append((ref_tokens[i - 1], hyp_tokens[j - 1], "substitution"))
            i -= 1
            j -= 1
    pairs.reverse()
    subs = sum(1 for _, _, op in pairs if op == "substitution")
    dels = sum(1 for _, _, op in pairs if op == "deletion")
    ins = sum(1 for _, _, op in pairs if op == "insertion")
    return subs, dels, ins, pairs


def char_edit_distance(ref_chars, hyp_chars):
    n = len(ref_chars)
    m = len(hyp_chars)
    prev = list(range(m + 1))
    for i in range(1, n + 1):
        curr = [i] + [0] * m
        ri = ref_chars[i - 1]
        for j in range(1, m + 1):
            if ri == hyp_chars[j - 1]:
                curr[j] = prev[j - 1]
            else:
                best = prev[j] + 1
                if curr[j - 1] + 1 < best:
                    best = curr[j - 1] + 1
                if prev[j - 1] + 1 < best:
                    best = prev[j - 1] + 1
                curr[j] = best
        prev = curr
    return prev[m]


def evaluate(reference, hypothesis, names=None, lowercase=True, strip_accents_flag=False):
    ref_norm = normalize(reference, lowercase, strip_accents_flag)
    hyp_norm = normalize(hypothesis, lowercase, strip_accents_flag)
    ref_tokens = tokenize(ref_norm)
    hyp_tokens = tokenize(hyp_norm)
    subs, dels, ins, pairs = edit_alignment(ref_tokens, hyp_tokens)
    ref_word_count = len(ref_tokens)
    wer = (subs + dels + ins) / ref_word_count if ref_word_count else (1.0 if hyp_tokens else 0.0)
    cer_distance = char_edit_distance(list(ref_norm), list(hyp_norm))
    ref_char_count = len(ref_norm)
    cer = cer_distance / ref_char_count if ref_char_count else (1.0 if hyp_norm else 0.0)
    name_report = _name_report(pairs, names)
    result = {
        "reference_words": ref_word_count,
        "reference_chars": ref_char_count,
        "hypothesis_words": len(hyp_tokens),
        "hypothesis_chars": len(hyp_norm),
        "substitutions": subs,
        "deletions": dels,
        "insertions": ins,
        "wer": round(wer, 6),
        "cer": round(cer, 6),
        "cer_distance": cer_distance,
        "normalized_reference": ref_norm,
        "normalized_hypothesis": hyp_norm,
        "names": name_report,
    }
    return result


def _name_report(pairs, names):
    if names is None:
        names = BIBLICAL_NAMES_DEFAULT
    name_set = set(normalize(n, True, False) for n in names)
    name_total = 0
    name_correct = 0
    name_subs = 0
    name_dels = 0
    name_ins = 0
    missed = []
    for ref_tok, hyp_tok, op in pairs:
        if ref_tok is None:
            continue
        if ref_tok in name_set:
            name_total += 1
            if op == "match":
                name_correct += 1
            elif op == "substitution":
                name_subs += 1
                missed.append({"reference": ref_tok, "hypothesis": hyp_tok, "error": "substitution"})
            elif op == "deletion":
                name_dels += 1
                missed.append({"reference": ref_tok, "hypothesis": None, "error": "deletion"})
    for ref_tok, hyp_tok, op in pairs:
        if hyp_tok is None:
            continue
        if op == "insertion" and hyp_tok in name_set:
            name_ins += 1
            missed.append({"reference": None, "hypothesis": hyp_tok, "error": "insertion"})
    name_errors = name_subs + name_dels
    name_error_rate = (name_errors / name_total) if name_total else 0.0
    return {
        "names_configured": len(names),
        "names_in_reference": name_total,
        "names_correct": name_correct,
        "name_substitutions": name_subs,
        "name_deletions": name_dels,
        "name_insertions": name_ins,
        "name_errors": name_errors,
        "name_error_rate": round(name_error_rate, 6),
        "missed_names": missed,
    }


def load_names(path):
    with open(path, "r", encoding="utf-8") as fh:
        data = json.load(fh)
    if isinstance(data, list):
        return [str(x) for x in data]
    if isinstance(data, dict) and isinstance(data.get("names"), list):
        return [str(x) for x in data["names"]]
    return [str(x) for x in data]


def main(argv=None):
    parser = argparse.ArgumentParser(description="Reproducible ASR evaluator (stdlib only)")
    parser.add_argument("--ref", required=True, help="reference text file")
    parser.add_argument("--hyp", required=True, help="hypothesis text file")
    parser.add_argument("--names", default=None, help="biblical names JSON file")
    parser.add_argument("--format", choices=["text", "json"], default="text")
    parser.add_argument("--strip-accents", action="store_true")
    parser.add_argument("--no-lowercase", action="store_true")
    args = parser.parse_args(argv)
    with open(args.ref, "r", encoding="utf-8") as fh:
        reference = fh.read()
    with open(args.hyp, "r", encoding="utf-8") as fh:
        hypothesis = fh.read()
    names = load_names(args.names) if args.names else None
    result = evaluate(
        reference, hypothesis, names=names,
        lowercase=not args.no_lowercase,
        strip_accents_flag=args.strip_accents,
    )
    if args.format == "json":
        print(json.dumps(result, ensure_ascii=False, indent=2, sort_keys=True))
    else:
        print("WER : {:.6f}".format(result["wer"]))
        print("CER : {:.6f}".format(result["cer"]))
        print("SUB : {}".format(result["substitutions"]))
        print("DEL : {}".format(result["deletions"]))
        print("INS : {}".format(result["insertions"]))
        print("REF words : {}".format(result["reference_words"]))
        print("REF chars : {}".format(result["reference_chars"]))
        print("NAME errors : {} / {}  rate {:.6f}".format(
            result["names"]["name_errors"],
            result["names"]["names_in_reference"],
            result["names"]["name_error_rate"],
        ))
    return 0


if __name__ == "__main__":
    sys.exit(main())
