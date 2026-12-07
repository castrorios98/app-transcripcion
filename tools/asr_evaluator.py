#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Reproducible ASR evaluator, Python standard library only.

Computes WER, CER and biblical-name error rates from reference/hypothesis text.
Extended for ASR-002: segment-level evaluation, timestamp drift, progress simulation,
cancellation/recovery metrics, and long-form transcription analysis.

Deterministic: no audio engine, no network, no external dependencies, no random.
"""

import argparse
import json
import sys
import unicodedata
from dataclasses import dataclass, asdict
from typing import Optional, List, Dict, Any


BIBLICAL_NAMES_DEFAULT = [
    "adán", "eva", "caín", "abel", "noé", "abraham", "sara", "isaac", "jacobo",
    "josé", "mara", "moisés", "aarón", "josué", "gideón", "samuel", "david",
    "saúl", "salomón", "elías", "eliseo", "jonás", "daniel", "esdras", "nehemías",
    "esther", "job", "isaías", "jeremías", "ezequiel", "maría", "jesús",
    "pedro", "pablo", "juan", "mateo", "marcos", "lucas",
    "génesis", "éxodo", "levítico", "numeros", "deuteronomio", "josue",
    "rut", "1 samuel", "2 samuel", "1 reyes", "2 reyes",
]


@dataclass
class Segment:
    """Represents a transcription segment with timestamps."""
    t0: float
    t1: float
    text: str
    words: Optional[List[Dict[str, Any]]] = None


@dataclass
class SegmentMetrics:
    """Metrics for a single segment."""
    index: int
    t0_ref: float
    t1_ref: float
    t0_hyp: float
    t1_hyp: float
    wer: float
    cer: float
    substitutions: int
    deletions: int
    insertions: int
    ref_words: int
    hyp_words: int
    timestamp_drift_start: float  # |t0_hyp - t0_ref|
    timestamp_drift_end: float    # |t1_hyp - t1_ref|
    name_error_rate: float


def strip_accents(text: str) -> str:
    return "".join(
        ch for ch in unicodedata.normalize("NFD", text)
        if unicodedata.category(ch) != "Mn"
    )


def normalize(text: str, lowercase: bool = True, strip_accents_flag: bool = False) -> str:
    if lowercase:
        text = text.lower()
    if strip_accents_flag:
        text = strip_accents(text)
    text = text.replace("\n", " ").replace("\r", " ")
    text = " ".join(text.split())
    return text


def tokenize(text: str) -> List[str]:
    return text.split()


def edit_alignment(ref_tokens: List[str], hyp_tokens: List[str]):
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


def char_edit_distance(ref_chars: List[str], hyp_chars: List[str]) -> int:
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


def evaluate(reference: str, hypothesis: str, names: Optional[List[str]] = None,
             lowercase: bool = True, strip_accents_flag: bool = False) -> Dict[str, Any]:
    """Original evaluate function - maintained for backward compatibility."""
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


# =============================================================================
# ASR-002 Extended functionality
# =============================================================================

def parse_segments_from_json(json_path: str) -> List[Segment]:
    """Parse segments from JSON file (reference or hypothesis)."""
    with open(json_path, "r", encoding="utf-8") as fh:
        data = json.load(fh)
    
    segments = []
    if isinstance(data, list):
        for item in data:
            seg = Segment(
                t0=float(item.get("t0", 0.0)),
                t1=float(item.get("t1", 0.0)),
                text=str(item.get("text", "")),
                words=item.get("words")
            )
            segments.append(seg)
    elif isinstance(data, dict) and "segments" in data:
        for item in data["segments"]:
            seg = Segment(
                t0=float(item.get("t0", 0.0)),
                t1=float(item.get("t1", 0.0)),
                text=str(item.get("text", "")),
                words=item.get("words")
            )
            segments.append(seg)
    return segments


def align_segments_by_time(ref_segments: List[Segment], hyp_segments: List[Segment],
                            max_gap: float = 2.0) -> List[tuple]:
    """
    Align reference and hypothesis segments by timestamp overlap.
    Returns list of (ref_seg, hyp_seg) pairs, with None for unmatched.
    """
    aligned = []
    i = j = 0
    
    while i < len(ref_segments) or j < len(hyp_segments):
        ref_seg = ref_segments[i] if i < len(ref_segments) else None
        hyp_seg = hyp_segments[j] if j < len(hyp_segments) else None
        
        if ref_seg is None:
            aligned.append((None, hyp_seg))
            j += 1
        elif hyp_seg is None:
            aligned.append((ref_seg, None))
            i += 1
        else:
            # Check overlap
            overlap_start = max(ref_seg.t0, hyp_seg.t0)
            overlap_end = min(ref_seg.t1, hyp_seg.t1)
            overlap = max(0.0, overlap_end - overlap_start)
            
            ref_duration = ref_seg.t1 - ref_seg.t0
            hyp_duration = hyp_seg.t1 - hyp_seg.t0
            
            # Match if significant overlap
            if overlap >= min(ref_duration, hyp_duration) * 0.3 or overlap >= max_gap:
                aligned.append((ref_seg, hyp_seg))
                i += 1
                j += 1
            elif ref_seg.t1 < hyp_seg.t0:
                # Ref segment ends before hyp starts
                aligned.append((ref_seg, None))
                i += 1
            elif hyp_seg.t1 < ref_seg.t0:
                # Hyp segment ends before ref starts
                aligned.append((None, hyp_seg))
                j += 1
            else:
                # Partial overlap - match anyway
                aligned.append((ref_seg, hyp_seg))
                i += 1
                j += 1
    
    return aligned


def evaluate_segmented(ref_segments: List[Segment], hyp_segments: List[Segment],
                       names: Optional[List[str]] = None,
                       lowercase: bool = True, strip_accents_flag: bool = False,
                       max_align_gap: float = 2.0) -> Dict[str, Any]:
    """
    Evaluate transcription quality at segment level with timestamp alignment.
    
    Returns comprehensive metrics including per-segment WER/CER, timestamp drift,
    temporal coverage, and aggregate scores.
    """
    # Align segments by timestamp
    aligned = align_segments_by_time(ref_segments, hyp_segments, max_align_gap)
    
    segment_metrics = []
    total_ref_words = 0
    total_hyp_words = 0
    total_subs = 0
    total_dels = 0
    total_ins = 0
    total_ref_chars = 0
    total_hyp_chars = 0
    total_cer_dist = 0
    total_name_errors = 0
    total_names_in_ref = 0
    timestamp_drifts_start = []
    timestamp_drifts_end = []
    
    for idx, (ref_seg, hyp_seg) in enumerate(aligned):
        if ref_seg is None and hyp_seg is None:
            continue
            
        # Get text content
        ref_text = ref_seg.text if ref_seg else ""
        hyp_text = hyp_seg.text if hyp_seg else ""
        
        # Timestamps
        t0_ref = ref_seg.t0 if ref_seg else (hyp_seg.t0 if hyp_seg else 0.0)
        t1_ref = ref_seg.t1 if ref_seg else (hyp_seg.t1 if hyp_seg else 0.0)
        t0_hyp = hyp_seg.t0 if hyp_seg else (ref_seg.t0 if ref_seg else 0.0)
        t1_hyp = hyp_seg.t1 if hyp_seg else (ref_seg.t1 if ref_seg else 0.0)
        
        # Compute drift
        drift_start = abs(t0_hyp - t0_ref)
        drift_end = abs(t1_hyp - t1_ref)
        timestamp_drifts_start.append(drift_start)
        timestamp_drifts_end.append(drift_end)
        
        # Evaluate text
        ref_norm = normalize(ref_text, lowercase, strip_accents_flag)
        hyp_norm = normalize(hyp_text, lowercase, strip_accents_flag)
        ref_tokens = tokenize(ref_norm)
        hyp_tokens = tokenize(hyp_norm)
        
        subs, dels, ins, pairs = edit_alignment(ref_tokens, hyp_tokens)
        ref_wc = len(ref_tokens)
        hyp_wc = len(hyp_tokens)
        wer = (subs + dels + ins) / ref_wc if ref_wc else (1.0 if hyp_tokens else 0.0)
        
        cer_dist = char_edit_distance(list(ref_norm), list(hyp_norm))
        ref_cc = len(ref_norm)
        cer = cer_dist / ref_cc if ref_cc else (1.0 if hyp_norm else 0.0)
        
        name_report = _name_report(pairs, names)
        
        seg_metric = SegmentMetrics(
            index=idx,
            t0_ref=t0_ref,
            t1_ref=t1_ref,
            t0_hyp=t0_hyp,
            t1_hyp=t1_hyp,
            wer=round(wer, 6),
            cer=round(cer, 6),
            substitutions=subs,
            deletions=dels,
            insertions=ins,
            ref_words=ref_wc,
            hyp_words=hyp_wc,
            timestamp_drift_start=round(drift_start, 3),
            timestamp_drift_end=round(drift_end, 3),
            name_error_rate=name_report["name_error_rate"]
        )
        segment_metrics.append(asdict(seg_metric))
        
        # Accumulate
        total_ref_words += ref_wc
        total_hyp_words += hyp_wc
        total_subs += subs
        total_dels += dels
        total_ins += ins
        total_ref_chars += ref_cc
        total_hyp_chars += len(hyp_norm)
        total_cer_dist += cer_dist
        total_name_errors += name_report["name_errors"]
        total_names_in_ref += name_report["names_in_reference"]
    
    # Aggregate metrics
    overall_wer = (total_subs + total_dels + total_ins) / total_ref_words if total_ref_words else (1.0 if total_hyp_words else 0.0)
    overall_cer = total_cer_dist / total_ref_chars if total_ref_chars else (1.0 if total_hyp_chars else 0.0)
    overall_name_error_rate = total_name_errors / total_names_in_ref if total_names_in_ref else 0.0
    
    # Temporal coverage
    ref_duration = sum(s.t1 - s.t0 for s in ref_segments)
    hyp_duration = sum(s.t1 - s.t0 for s in hyp_segments)
    matched_duration = sum(
        min(r.t1, h.t1) - max(r.t0, h.t0)
        for r, h in aligned if r and h and min(r.t1, h.t1) > max(r.t0, h.t0)
    )
    temporal_coverage = matched_duration / ref_duration if ref_duration else 0.0
    
    # Timestamp drift statistics
    avg_drift_start = sum(timestamp_drifts_start) / len(timestamp_drifts_start) if timestamp_drifts_start else 0.0
    avg_drift_end = sum(timestamp_drifts_end) / len(timestamp_drifts_end) if timestamp_drifts_end else 0.0
    max_drift_start = max(timestamp_drifts_start) if timestamp_drifts_start else 0.0
    max_drift_end = max(timestamp_drifts_end) if timestamp_drifts_end else 0.0
    
    return {
        "global": {
            "reference_words": total_ref_words,
            "reference_chars": total_ref_chars,
            "hypothesis_words": total_hyp_words,
            "hypothesis_chars": total_hyp_chars,
            "substitutions": total_subs,
            "deletions": total_dels,
            "insertions": total_ins,
            "wer": round(overall_wer, 6),
            "cer": round(overall_cer, 6),
            "cer_distance": total_cer_dist,
            "name_errors": total_name_errors,
            "names_in_reference": total_names_in_ref,
            "name_error_rate": round(overall_name_error_rate, 6),
            "reference_duration_sec": round(ref_duration, 3),
            "hypothesis_duration_sec": round(hyp_duration, 3),
            "temporal_coverage": round(temporal_coverage, 6),
            "avg_timestamp_drift_start_sec": round(avg_drift_start, 3),
            "avg_timestamp_drift_end_sec": round(avg_drift_end, 3),
            "max_timestamp_drift_start_sec": round(max_drift_start, 3),
            "max_timestamp_drift_end_sec": round(max_drift_end, 3),
            "segments_total": len(aligned),
            "segments_matched": sum(1 for r, h in aligned if r and h),
            "segments_ref_only": sum(1 for r, h in aligned if r and not h),
            "segments_hyp_only": sum(1 for r, h in aligned if not r and h),
        },
        "segments": segment_metrics,
    }


def simulate_progress(segments: List[Segment], chunk_size_sec: float = 0.5,
                       rtf: float = 0.4) -> List[Dict[str, Any]]:
    """
    Simulate progress reporting for long-form transcription.
    
    Args:
        segments: List of reference segments (with timestamps)
        chunk_size_sec: Processing chunk size in seconds (streaming) or window (offline)
        rtf: Real-time factor (processing_time / audio_duration). < 1.0 = faster than real-time.
    
    Returns:
        List of progress snapshots with percent, elapsed_time, eta, current_segment.
    """
    total_duration = sum(s.t1 - s.t0 for s in segments)
    snapshots = []
    
    processed = 0.0
    segment_idx = 0
    
    while processed < total_duration and segment_idx < len(segments):
        seg = segments[segment_idx]
        seg_duration = seg.t1 - seg.t0
        
        # Process in chunks
        chunk_start = 0.0
        while chunk_start < seg_duration:
            chunk_end = min(chunk_start + chunk_size_sec, seg_duration)
            processed += (chunk_end - chunk_start)
            
            percent = (processed / total_duration) * 100
            elapsed = processed * rtf  # Simulated processing time
            remaining = total_duration - processed
            eta = remaining * rtf
            
            snapshots.append({
                "segment_index": segment_idx,
                "segment_t0": round(seg.t0 + chunk_start, 3),
                "segment_t1": round(seg.t0 + chunk_end, 3),
                "percent": round(percent, 2),
                "elapsed_sec": round(elapsed, 3),
                "eta_sec": round(eta, 3),
                "rtf": rtf,
            })
            
            chunk_start = chunk_end
        
        segment_idx += 1
    
    # Final snapshot
    snapshots.append({
        "segment_index": len(segments) - 1,
        "segment_t0": round(segments[-1].t1, 3) if segments else 0.0,
        "segment_t1": round(segments[-1].t1, 3) if segments else 0.0,
        "percent": 100.0,
        "elapsed_sec": round(total_duration * rtf, 3),
        "eta_sec": 0.0,
        "rtf": rtf,
    })
    
    return snapshots


def simulate_cancellation_recovery(segments: List[Segment], cancel_at_percent: float,
                                    checkpoint_every: int = 10,
                                    rtf: float = 0.4) -> Dict[str, Any]:
    """
    Simulate cancellation and recovery from checkpoint.
    
    Args:
        segments: Reference segments
        cancel_at_percent: Progress percentage at which cancellation occurs (0-100)
        checkpoint_every: Save checkpoint every N segments
        rtf: Real-time factor
    
    Returns:
        Dict with cancellation point, checkpoint data, and recovery simulation.
    """
    total_duration = sum(s.t1 - s.t0 for s in segments)
    cancel_duration = total_duration * (cancel_at_percent / 100.0)
    
    # Find cancellation segment
    processed = 0.0
    cancel_segment_idx = 0
    for i, seg in enumerate(segments):
        if processed + (seg.t1 - seg.t0) >= cancel_duration:
            cancel_segment_idx = i
            break
        processed += seg.t1 - seg.t0
    
    # Last checkpoint before cancellation
    last_checkpoint_idx = (cancel_segment_idx // checkpoint_every) * checkpoint_every
    if last_checkpoint_idx >= cancel_segment_idx:
        last_checkpoint_idx = max(0, cancel_segment_idx - checkpoint_every)
    
    checkpoint_segments = segments[:last_checkpoint_idx]
    lost_segments = segments[last_checkpoint_idx:cancel_segment_idx + 1]
    remaining_segments = segments[cancel_segment_idx + 1:]
    
    # Time calculations
    processed_before_cancel = sum(s.t1 - s.t0 for s in segments[:cancel_segment_idx])
    processed_at_checkpoint = sum(s.t1 - s.t0 for s in checkpoint_segments)
    lost_duration = sum(s.t1 - s.t0 for s in lost_segments)
    remaining_duration = sum(s.t1 - s.t0 for s in remaining_segments)
    
    time_before_cancel = processed_before_cancel * rtf
    time_at_checkpoint = processed_at_checkpoint * rtf
    time_lost = lost_duration * rtf  # Re-processing time
    time_to_complete = remaining_duration * rtf
    
    return {
        "cancellation": {
            "at_percent": cancel_at_percent,
            "at_segment_index": cancel_segment_idx,
            "processed_duration_sec": round(processed_before_cancel, 3),
            "elapsed_time_sec": round(time_before_cancel, 3),
        },
        "checkpoint": {
            "last_segment_index": last_checkpoint_idx,
            "saved_duration_sec": round(processed_at_checkpoint, 3),
            "saved_time_sec": round(time_at_checkpoint, 3),
            "segments_saved": len(checkpoint_segments),
        },
        "recovery": {
            "lost_segments": len(lost_segments),
            "lost_duration_sec": round(lost_duration, 3),
            "reprocessing_time_sec": round(time_lost, 3),
            "remaining_segments": len(remaining_segments),
            "remaining_duration_sec": round(remaining_duration, 3),
            "estimated_completion_time_sec": round(time_lost + time_to_complete, 3),
            "total_time_with_recovery_sec": round(time_at_checkpoint + time_lost + time_to_complete, 3),
            "overhead_factor": round((time_at_checkpoint + time_lost + time_to_complete) / (total_duration * rtf), 3),
        },
    }


def load_names(path: str) -> List[str]:
    with open(path, "r", encoding="utf-8") as fh:
        data = json.load(fh)
    if isinstance(data, list):
        return [str(x) for x in data]
    if isinstance(data, dict) and isinstance(data.get("names"), list):
        return [str(x) for x in data["names"]]
    return [str(x) for x in data]


def main(argv=None):
    parser = argparse.ArgumentParser(description="Reproducible ASR evaluator (stdlib only)")
    subparsers = parser.add_subparsers(dest="command", help="Commands")
    
    # Original evaluate command
    eval_parser = subparsers.add_parser("evaluate", help="Evaluate single reference/hypothesis pair")
    eval_parser.add_argument("--ref", required=True, help="reference text file")
    eval_parser.add_argument("--hyp", required=True, help="hypothesis text file")
    eval_parser.add_argument("--names", default=None, help="biblical names JSON file")
    eval_parser.add_argument("--format", choices=["text", "json"], default="text")
    eval_parser.add_argument("--strip-accents", action="store_true")
    eval_parser.add_argument("--no-lowercase", action="store_true")
    
    # New segmented evaluation
    seg_parser = subparsers.add_parser("evaluate-segmented", help="Evaluate segmented transcription with timestamps")
    seg_parser.add_argument("--ref", required=True, help="reference segments JSON file")
    seg_parser.add_argument("--hyp", required=True, help="hypothesis segments JSON file")
    seg_parser.add_argument("--names", default=None, help="biblical names JSON file")
    seg_parser.add_argument("--format", choices=["text", "json"], default="text")
    seg_parser.add_argument("--strip-accents", action="store_true")
    seg_parser.add_argument("--no-lowercase", action="store_true")
    seg_parser.add_argument("--max-align-gap", type=float, default=2.0, help="max gap for segment alignment (sec)")
    
    # Progress simulation
    prog_parser = subparsers.add_parser("simulate-progress", help="Simulate progress reporting for long-form transcription")
    prog_parser.add_argument("--segments", required=True, help="reference segments JSON file")
    prog_parser.add_argument("--chunk-size", type=float, default=0.5, help="processing chunk size (sec)")
    prog_parser.add_argument("--rtf", type=float, default=0.4, help="real-time factor")
    prog_parser.add_argument("--format", choices=["text", "json"], default="json")
    
    # Cancellation/recovery simulation
    cancel_parser = subparsers.add_parser("simulate-cancellation", help="Simulate cancellation and recovery")
    cancel_parser.add_argument("--segments", required=True, help="reference segments JSON file")
    cancel_parser.add_argument("--cancel-at", type=float, required=True, help="cancellation point (0-100%)")
    cancel_parser.add_argument("--checkpoint-every", type=int, default=10, help="checkpoint interval (segments)")
    cancel_parser.add_argument("--rtf", type=float, default=0.4, help="real-time factor")
    cancel_parser.add_argument("--format", choices=["text", "json"], default="json")
    
    args = parser.parse_args(argv)
    
    if args.command is None:
        parser.print_help()
        return 1
    
    if args.command == "evaluate":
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
    
    elif args.command == "evaluate-segmented":
        ref_segments = parse_segments_from_json(args.ref)
        hyp_segments = parse_segments_from_json(args.hyp)
        names = load_names(args.names) if args.names else None
        result = evaluate_segmented(
            ref_segments, hyp_segments, names=names,
            lowercase=not args.no_lowercase,
            strip_accents_flag=args.strip_accents,
            max_align_gap=args.max_align_gap,
        )
        if args.format == "json":
            print(json.dumps(result, ensure_ascii=False, indent=2, sort_keys=True))
        else:
            g = result["global"]
            print("Global WER : {:.6f}".format(g["wer"]))
            print("Global CER : {:.6f}".format(g["cer"]))
            print("Temporal coverage : {:.2f}%".format(g["temporal_coverage"] * 100))
            print("Avg timestamp drift start : {:.3f}s".format(g["avg_timestamp_drift_start_sec"]))
            print("Avg timestamp drift end : {:.3f}s".format(g["avg_timestamp_drift_end_sec"]))
            print("Segments matched : {} / {}".format(g["segments_matched"], g["segments_total"]))
        return 0
    
    elif args.command == "simulate-progress":
        segments = parse_segments_from_json(args.segments)
        snapshots = simulate_progress(segments, args.chunk_size, args.rtf)
        if args.format == "json":
            print(json.dumps(snapshots, ensure_ascii=False, indent=2))
        else:
            for s in snapshots:
                print("{:.1f}% | seg {} | {:.1f}s elapsed | ETA {:.1f}s".format(
                    s["percent"], s["segment_index"], s["elapsed_sec"], s["eta_sec"]))
        return 0
    
    elif args.command == "simulate-cancellation":
        segments = parse_segments_from_json(args.segments)
        result = simulate_cancellation_recovery(segments, args.cancel_at, args.checkpoint_every, args.rtf)
        if args.format == "json":
            print(json.dumps(result, ensure_ascii=False, indent=2))
        else:
            print("Cancellation at {:.1f}% (segment {})".format(
                result["cancellation"]["at_percent"], result["cancellation"]["at_segment_index"]))
            print("Checkpoint at segment {} ({:.1f}s saved)".format(
                result["checkpoint"]["last_segment_index"], result["checkpoint"]["saved_duration_sec"]))
            print("Recovery overhead factor: {:.2f}x".format(result["recovery"]["overhead_factor"]))
        return 0
    
    return 1


if __name__ == "__main__":
    sys.exit(main())