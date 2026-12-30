from pathlib import Path

path = Path("merge_eval.py")
source = path.read_text("utf8")
source = source.replace("from math import ceil", """from math import ceil, floor
from dataclasses import replace
import sys

detail = "detail" in sys.argv[1:]
# Board corners in the inspection preview coordinate system.
selected_boards = {
    "classroom-19": ((1440, 586), [(0, 18), (1439, 18), (1439, 570), (0, 570)]),
    "classroom-15": ((1244, 1000), [(6, 138), (1243, 220), (1243, 797), (6, 810)]),
}

def detail_predictions(page, img, original_size):
    h, w = img.shape[:2]
    original_w, original_h = original_size
    (preview_w, preview_h), corners = selected_boards[page]
    board = e.np.array([(x * w / preview_w, y * h / preview_h) for x, y in corners], dtype=e.np.float32)
    left, top = e.np.floor(board.min(axis=0)).astype(int)
    right, bottom = e.np.ceil(board.max(axis=0)).astype(int)
    region = img[top:bottom, left:right]
    profile = replace(e.app.det_profile, side_limit=1280)
    boxes = profile.decode(e.app.det(profile.preprocess(region)), (right-left, bottom-top))
    predictions = []
    for box in boxes:
        quad = [[x + left, y + top] for x, y in box]
        center = e.np.mean(quad, axis=0)
        if e.cv2.pointPolygonTest(board, tuple(center), False) < 0:
            continue
        text = e.rec_on(e.app.rec, img, quad)
        polygon = [[x * original_w / w, y * original_h / h] for x, y in quad]
        predictions.append(dict(polygon=polygon, text=text))
    return predictions""")
source = source.replace("predictions=before['all_predictions']", """predictions=detail_predictions(id, img, (w,h)) if detail else before['all_predictions']
 scoring_before=[r for r in predictions if r['text'].strip()] if detail else predictions""")
source = source.replace("  after.append(dict(polygon=poly,text=text))", "  if not detail or text.strip():\n   after.append(dict(polygon=poly,text=text))")
source = source.replace("score(old,predictions)","score(old,scoring_before)").replace("score(new,predictions)","score(new,scoring_before)")
source = source.replace("before_count=len(predictions),after_count=len(after),joined=combined)", """before_count=len(scoring_before),after_count=len(after),joined=combined)
 if detail:
  (root/(id+'-detail-predictions.json')).write_text(json.dumps(predictions,ensure_ascii=False,indent=2),'utf8')""")
source = source.replace("id+'-merge.jpg'", "id+('-detail-merge.jpg' if detail else '-merge.jpg')")
source = source.replace("root/'merge-audit.json'", "root/('merge-detail-audit.json' if detail else 'merge-audit.json')")
path.write_text(source, "utf8")