import io
import json
import os
import unittest
from unittest.mock import patch

from server import note_ai_gateway as gateway

BLOCKS = [{"ref": 2, "text": "匀速直线运动时，速度保持不变。"}]
CITE = [{"ref": 2, "quote": "速度保持不变"}]


class StudyTest(unittest.TestCase):
    def call(self, kind, options, result, status=200, token="synthetic-fixture-client"):
        body = json.dumps(dict(kind=kind, blocks=BLOCKS, options=options)).encode()
        model = {"choices": [{"finish_reason": "stop", "message": {"content": json.dumps(result)}}]}
        config = dict(NOTE_AI_CLIENT_TOKEN="synthetic-fixture-client", NOTE_AI_MODEL_KEY="synthetic-provider-key",
                      NOTE_AI_MODEL="fixture-model", NOTE_AI_MODEL_URL="https://example.invalid/v1",
                      NOTE_AI_PROVIDER="structured")
        codes = []
        with patch.dict(os.environ, config, clear=True), patch.object(gateway, "build_opener") as opener:
            send = opener.return_value.open
            send.return_value = io.BytesIO(json.dumps(model).encode())
            response = b"".join(gateway.application({"wsgi.input": io.BytesIO(body), "PATH_INFO": "/api/notes/organize",
                "REQUEST_METHOD": "POST", "HTTP_AUTHORIZATION": "Bearer " + token, "CONTENT_LENGTH": str(len(body))},
                lambda code, headers: codes.append(int(code.split()[0]))))
            self.assertEqual(codes, [status], response)
            if status in (400, 401):
                send.assert_not_called()
            if status == 200:
                request = json.loads(send.call_args.args[0].data)
                prompt = json.loads(request["messages"][-1]["content"][0]["text"])
                self.assertEqual(prompt["blocks"], BLOCKS)
                self.assertEqual(prompt.get("options", {}), options)
                self.assertEqual(json.loads(response), result)

    def test_explanation(self):
        for mode in ("plain", "example", "derive", "worked", "ask"):
            self.call("explain", dict(mode=mode, question="速度如何变化？"), dict(text="速度不变", evidence=CITE))

    def test_reject(self):
        self.call("explain", dict(mode="plain"), {}, 401, token="")
        self.call("explain", dict(mode="ask"), {}, 400)
        self.call("quiz", dict(type="single", count="6", difficulty="hard"), {}, 400)
        for quote in (dict(ref=1, quote="速度保持不变"), dict(ref=2, quote="速度增大")):
            self.call("explain", dict(mode="derive"), dict(text="test", evidence=[quote]), 422)

    def test_quiz(self):
        for mode in ("single", "multiple", "boolean", "blank", "short", "calculation"):
            options = dict(type=mode, count="1", difficulty="normal")
            choices = ["正确", "错误"] if mode == "boolean" else (
                ["恒定", "增加", "不变", "减小"] if mode in ("single", "multiple") else [])
            q = dict(type=mode, stem="速度如何变化？", choices=choices,
                     answer=("AC" if mode == "multiple" else "A") if choices else "不变",
                     topic="运动", explanation="依据定义，速度保持不变。", evidence=CITE)
            self.call("quiz", options, dict(questions=[q]))
            self.call("quiz", dict(options, count="2"), dict(questions=[q, q]), 422)
            if choices:
                self.call("quiz", options, dict(questions=[dict(q, answer="AA")]), 422)


    def test_framework(self):
        root = dict(id=1, parent=0, title="运动", text="匀速直线运动", evidence=CITE)
        child = dict(root, id=2, parent=1, title="速度")
        self.call("framework", dict(scope="course"), dict(nodes=[root, child]))
        for nodes in ([], [child], [root, root], [root, dict(child, parent=2)], [dict(root, id=True)],
                      [dict(root, evidence=[])], [dict(root, parent=-1)], [dict(root, title=" ")]):
            self.call("framework", dict(scope="chapter"), dict(nodes=nodes), 422)
        self.call("framework", dict(scope="all"), {}, 400)

    def test_exam_filter(self):
        from server.note_web_search import filter_exam_sources
        def result(title):
            return {"supplements":[dict(text="公开题目", sources=[dict(title=title)])]}
        for wrong in ("2024辽宁卷","2023全国甲卷","全国卷","2024高考模拟"):
            self.assertFalse(filter_exam_sources("全国卷 2024",result(wrong))["supplements"])
        self.assertEqual(filter_exam_sources("全国卷 2024", result("2024年全国甲卷")),result("2024年全国甲卷"))
        self.assertFalse(filter_exam_sources("全国乙卷", result("全国甲卷"))["supplements"])
