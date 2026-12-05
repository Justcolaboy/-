"""One-to-one maximum-cardinality matching at polygon IoU >= .5."""
import numpy as np
from scipy.optimize import linear_sum_assignment
from shapely.geometry import Polygon
from .common import distance, normalize

def iou(a, b):
    a, b = Polygon(a), Polygon(b)
    if not a.is_valid or not b.is_valid or a.area <= 0 or b.area <= 0:
        raise ValueError('Invalid annotation polygon')
    return a.intersection(b).area / a.union(b).area

def match(gt, pred, threshold=.5):
    if not gt or not pred:
        return []
    overlaps = np.array([[iou(g['polygon'], p['polygon']) for p in pred] for g in gt])
    # Cardinality dominates the sum of IoUs, preventing a high-IoU pair from
    # displacing two valid matches. Text is never used in assignment.
    weights = (overlaps >= threshold) * (min(len(gt), len(pred)) + 1 + overlaps)
    rows, cols = linear_sum_assignment(weights, maximize=True)
    return [(int(g), int(p), float(overlaps[g,p])) for g,p in zip(rows,cols) if overlaps[g,p] >= threshold]

def score(gt, pred):
    ignored = [g for g in gt if g.get('ignore', False)]
    gt = [g for g in gt if not g.get('ignore', False)]
    # Ignore a prediction only when >50% lies in an ignored area and it does
    # not match a valid GT. This avoids hiding predictions on readable text.
    kept = []
    for p in pred:
        poly = Polygon(p['polygon'])
        if poly.area <= 0 or not poly.is_valid:
            raise ValueError('Invalid prediction polygon')
        ignore = any(poly.intersection(Polygon(g['polygon'])).area/poly.area > .5 for g in ignored)
        if not ignore or any(iou(g['polygon'],p['polygon']) >= .5 for g in gt):
            kept.append(p)
    pred = kept
    pairs = match(gt, pred)
    gi, pi = {g for g,p,v in pairs}, {p for g,p,v in pairs}
    edits = sum(distance(gt[g]['text'], pred[p]['text']) for g,p,v in pairs)
    matched_chars = sum(len(normalize(gt[g]['text'])) for g,p,v in pairs)
    total_chars = sum(len(normalize(g['text'])) for g in gt)
    all_edits = edits + sum(len(normalize(g['text'])) for i,g in enumerate(gt) if i not in gi)
    all_edits += sum(len(normalize(p['text'])) for i,p in enumerate(pred) if i not in pi)
    return dict(tp=len(pairs), fp=len(pred)-len(pairs), fn=len(gt)-len(pairs),
                edits=all_edits, chars=total_chars, matched_edits=edits,
                matched_chars=matched_chars)

def aggregate(rows):
    keys = ('tp','fp','fn','edits','chars','matched_edits','matched_chars')
    s = {k:sum(r[k] for r in rows) for k in keys}
    s['precision'] = s['tp']/(s['tp']+s['fp']) if s['tp']+s['fp'] else None
    s['recall'] = s['tp']/(s['tp']+s['fn']) if s['tp']+s['fn'] else None
    s['f1'] = 2*s['tp']/(2*s['tp']+s['fp']+s['fn']) if 2*s['tp']+s['fp']+s['fn'] else None
    s['cer'] = s['edits']/s['chars'] if s['chars'] else None
    s['matched_cer'] = s['matched_edits']/s['matched_chars'] if s['matched_chars'] else None
    return s
