import importlib.util
import io
import json
import os
import unittest
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from tempfile import TemporaryDirectory
from threading import Thread
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from unittest.mock import patch

from server.note_ai_gateway import STREAM_TYPE, application, benchmark_output_limits, performance_sample
from server.note_web_search import parse_web_results
from server.public_trial import PublicTrial, TrialDenied, digest


class ProviderStub(BaseHTTPRequestHandler):
    received = []
    finish_reason = "stop"
    malformed_stream = False

    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        self.received.append((self.path, self.headers.get("Authorization"), body))
        result = {
            "summary": {"text": "力能改变物体的速度。", "evidence": [{"ref": 1, "quote": "力改变物体的运动状态"}]},
            "points": [{"text": "受力会使物体的运动状态发生变化。", "evidence": [
                {"ref": 1, "quote": "力改变物体的运动状态"}
            ]}],
        }
        if body.get("stream"):
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream")
            self.end_headers()
            if self.malformed_stream:
                self.wfile.write(b"data: []\n\n")
                return
            def send(event):
                self.wfile.write(b"data: " + json.dumps(event).encode() + b"\n\n")
            first = '{"summary":' + json.dumps(result["summary"], ensure_ascii=False)
            send({"choices": [{"delta": {"content": first}}]})
            send({"choices": [{"delta": {"content": ',"points":' + json.dumps(result["points"]) + '}'},
                               "finish_reason": self.finish_reason}]})
            self.wfile.write(b"data: [DONE]\n\n")
            return
        response = json.dumps({"choices": [{"finish_reason": self.finish_reason, "message": {
            "content": json.dumps(result, ensure_ascii=False)
        }}]}).encode()
        self.send_response(200)
        self.send_header("Content-Length", str(len(response)))
        self.end_headers()
        self.wfile.write(response)

    def log_message(self, format, *args):
        pass


class NoteGatewayTest(unittest.TestCase):
    def setUp(self):
        ProviderStub.received.clear()
        ProviderStub.finish_reason = "stop"
        ProviderStub.malformed_stream = False
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), ProviderStub)
        self.thread = Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.env = patch.dict(os.environ, {
            "NOTE_AI_CLIENT_TOKEN": "synthetic-fixture-client",
            "NOTE_AI_MODEL_KEY": "synthetic-provider-key",
            "NOTE_AI_MODEL": "fixture-model",
            "NOTE_AI_MODEL_URL": f"http://127.0.0.1:{self.server.server_port}/v1",
            "NOTE_AI_TEST_LOOPBACK": "1",
        })
        self.env.start()
        self.blocks = [{"ref": 1, "text": "力改变物体的运动状态。"}]

    def tearDown(self):
        self.env.stop()
        self.server.shutdown()
        self.server.server_close()
        self.thread.join()

    def request(self, token="synthetic-fixture-client", payload=None, length=None,
                path="/api/notes/organize", trial_token=""):
        data = json.dumps({"kind": "outline", "blocks": self.blocks} if payload is None else payload).encode()
        status = []
        result = application({
            "PATH_INFO": path,
            "REQUEST_METHOD": "POST",
            "HTTP_AUTHORIZATION": "Bearer " + token,
            "HTTP_X_BOARDNOTE_TRIAL_TOKEN": trial_token,
            "CONTENT_LENGTH": str(length if length is not None else len(data)),
            "wsgi.input": io.BytesIO(data),
        }, lambda code, _headers: status.append(code))
        return status[0], json.loads(b"".join(result))

    def test_forwards_current_blocks_with_server_side_key(self):
        status, data = self.request()
        self.assertEqual("200 OK", status)
        self.assertIn("summary", data)
        path, credential, body = ProviderStub.received[0]
        self.assertEqual("/v1/chat/completions", path)
        self.assertEqual("Bearer synthetic-provider-key", credential)
        self.assertEqual({"blocks": self.blocks}, json.loads(body["messages"][1]["content"]))
        self.assertEqual({"type": "json_object"}, body["response_format"])

    def test_passes_adjacent_page_text_with_temporary_references_only(self):
        context = [{"ref": 301, "note": 1, "text": "合力为零时物体保持运动状态。"}]
        payload = {"kind": "course", "blocks": self.blocks, "context": context}
        self.assertEqual("200 OK", self.request(payload=payload)[0])
        self.assertEqual({"blocks": self.blocks, "context": context}, json.loads(ProviderStub.received[0][2]["messages"][1]["content"]))
        self.assertTrue(self.request(payload={**payload, "context": [{**context[0], "note_id": "private"}]})[0].startswith("400"))

    def test_requires_actual_search_metadata_for_each_published_source(self):
        docs = {"search_info": {"search_results": [
            {"index": 1, "title": "大学讲义", "url": "https://www.example.edu/math"},
            {"index": 2, "title": "不支持的来源", "url": "javascript:alert(1)"},
        ]}}
        answer = {"choices": [{"message": {"content": [{"text":
            "第一条有可核查的讲义来源。[ref_1]\n第二条引用了不存在的来源。[ref_8]\n第三条出处网址无效。[ref_2]\n第四条没有给出出处。"}]}, "finish_reason": "stop"}]}
        stream = io.BytesIO(b"".join(b"data: " + json.dumps({"output": output}).encode() + b"\n\n" for output in (docs, answer)))
        self.assertEqual({"supplements": [{"text": "第一条有可核查的讲义来源。", "sources": [
            {"title": "大学讲义", "url": "https://www.example.edu/math"}]}]}, parse_web_results(stream))

    def test_checks_authentication_and_request_before_calling_model(self):
        self.assertTrue(self.request(token="wrong")[0].startswith("401"))
        self.assertTrue(self.request(length=200_000)[0].startswith("413"))
        self.assertTrue(self.request(payload={"kind": "outline", "blocks": self.blocks, "photo": "unused"})[0].startswith("400"))
        self.assertEqual([], ProviderStub.received)

    def test_rejects_truncated_model_output_even_when_json_is_valid(self):
        ProviderStub.finish_reason = "length"
        self.assertEqual(("422 Unprocessable Content", {"error": "invalid_result"}), self.request())

    def test_opt_in_timings_include_truncation_and_stay_out_of_response(self):
        ProviderStub.finish_reason = "length"
        sample = {}
        with patch.dict(os.environ, {"NOTE_AI_PROVIDER": "structured"}):
            limit_marker = benchmark_output_limits.set(True)
            try:
                marker = performance_sample.set(sample)
                try:
                    self.assertEqual(("422 Unprocessable Content", {"error": "invalid_result"}), self.request())
                finally:
                    performance_sample.reset(marker)
                self.request()
                self.assertEqual(ProviderStub.received[0][2], ProviderStub.received[1][2])
            finally:
                benchmark_output_limits.reset(limit_marker)
        self.assertEqual(200, sample["provider_status"])
        self.assertEqual("length", sample["finish_reason"])
        for field in ("wait_headers_ms", "body_read_ms", "parse_ms"):
            self.assertGreaterEqual(sample[field], 0)
        self.assertEqual(1400, ProviderStub.received[0][2]["max_tokens"])
        self.assertNotIn("messages", sample)

    def test_maps_provider_timeout_without_a_result(self):
        with patch("server.note_ai_gateway.upstream", side_effect=TimeoutError):
            self.assertEqual(("504 Gateway Timeout", {"error": "timeout"}), self.request())

    def test_stream_sends_summary_before_final_and_rejects_truncation(self):
        data = json.dumps({"kind": "outline", "blocks": self.blocks}).encode()
        for finish, expected, malformed in (("stop", "result", False), ("length", "error", False),
                                             ("stop", "error", True)):
            ProviderStub.finish_reason = finish
            ProviderStub.malformed_stream = malformed
            with patch.dict(os.environ, {"NOTE_AI_PROVIDER": "structured"}):
                status = []
                events = application({"PATH_INFO": "/api/notes/organize", "REQUEST_METHOD": "POST",
                    "HTTP_AUTHORIZATION": "Bearer synthetic-fixture-client", "HTTP_ACCEPT": STREAM_TYPE,
                    "CONTENT_LENGTH": str(len(data)), "wsgi.input": io.BytesIO(data)},
                    lambda code, headers: status.append((code, dict(headers))))
                if not malformed:
                    self.assertEqual("summary", json.loads(next(events))["event"])
                self.assertEqual([expected], [json.loads(event)["event"] for event in events])
                self.assertTrue(status[0][1]["Content-Type"].startswith(STREAM_TYPE))
        self.assertTrue(ProviderStub.received[-1][2]["stream"])


    def test_structured_visual_model_uses_text_parts_and_disables_thinking(self):
        with patch.dict(os.environ, {"NOTE_AI_PROVIDER": "structured", "NOTE_AI_MODEL": "example-model"}):
            self.assertEqual("200 OK", self.request()[0])
        _, _, data = ProviderStub.received[0]
        self.assertIs(data["enable_thinking"], False)
        self.assertEqual("example-model", data["model"])
        for message in data["messages"]:
            self.assertEqual(["text"], [part["type"] for part in message["content"]])
        self.assertEqual({"blocks": self.blocks}, json.loads(data["messages"][1]["content"][0]["text"]))

    def test_health_reports_configuration_without_revealing_secrets(self):
        status = []
        with patch.dict(os.environ, {"NOTE_AI_MODEL_KEY": ""}):
            result = application({"PATH_INFO": "/healthz", "REQUEST_METHOD": "GET"},
                                 lambda code, _headers: status.append(code))
        self.assertEqual(["200 OK"], status)
        self.assertEqual({"service": "boardnote-gateway", "configured": False}, json.loads(b"".join(result)))

    def test_public_trial_enrolls_without_shared_key_then_enforces_total_calls(self):
        with TemporaryDirectory() as tmp, patch.dict(os.environ, {
            "NOTE_AI_PROVIDER": "structured",
            "NOTE_AI_MODEL": "example-model",
            "NOTE_AI_TRIAL_UNTIL": str(int(time.time()) + 300),
            "NOTE_AI_TRIAL_MAX_CALLS": "2",
            "NOTE_AI_TRIAL_DB": str(Path(tmp) / "trial.sqlite3"),
            "NOTE_AI_CLIENT_TOKEN": "",
        }):
            session_status, session = self.request(payload={"installId": str(uuid.uuid4())}, path="/api/session", token="")
            self.assertEqual("200 OK", session_status)
            self.assertTrue(self.request()[0].startswith("401"))
            access = session["token"]
            self.assertEqual("200 OK", self.request(trial_token=access)[0])
            self.assertEqual("200 OK", self.request(trial_token=access)[0])
            self.assertEqual(("429 Too Many Requests", {"error": "trial_quota"}), self.request(trial_token=access))
            self.assertEqual(2, len(ProviderStub.received))
            self.assertEqual(1400, ProviderStub.received[0][2]["max_tokens"])

    def test_trial_state_keeps_install_limit_after_token_refresh(self):
        install = str(uuid.uuid4())
        with TemporaryDirectory() as tmp:
            path = str(Path(tmp) / "trial.sqlite3")
            until = int(time.time()) + 300
            trial = PublicTrial(until, 5, path, per_install=1)
            first = trial.issue({"installId": install})["token"]
            trial.reserve_call("Bearer " + first)
            reopened = PublicTrial(until, 5, path, per_install=1)
            renewed = reopened.issue({"installId": install})["token"]
            with self.assertRaisesRegex(TrialDenied, "trial_quota"):
                reopened.reserve_call("Bearer " + renewed)
            with self.assertRaisesRegex(TrialDenied, "token"):
                reopened.reserve_call("Bearer " + first)

    def test_closed_trial_cannot_issue_sessions_or_call_the_model(self):
        with patch.dict(os.environ, {
            "NOTE_AI_TRIAL_UNTIL": str(int(time.time()) - 1),
            "NOTE_AI_TRIAL_MAX_CALLS": "2",
        }):
            request = {"installId": str(uuid.uuid4())}
            self.assertEqual(("410 Gone", {"error": "trial_closed"}), self.request(payload=request, path="/api/session"))
            self.assertEqual(("410 Gone", {"error": "trial_closed"}), self.request())
        self.assertEqual([], ProviderStub.received)

    def test_team_invite_is_required_and_rotating_it_revokes_existing_sessions(self):
        install = {"installId": str(uuid.uuid4())}
        with TemporaryDirectory() as tmp, patch.dict(os.environ, {
            "NOTE_AI_MODE": "competition",
            "NOTE_AI_PROVIDER": "structured",
            "NOTE_AI_TRIAL_UNTIL": str(int(time.time()) + 300),
            "NOTE_AI_TRIAL_MAX_CALLS": "5",
            "NOTE_AI_TRIAL_MAX_PER_INSTALL": "1",
            "NOTE_AI_TRIAL_DB": str(Path(tmp) / "team.sqlite3"),
            "NOTE_AI_TRIAL_INVITE_SHA256": digest("BOARDNOTE2345678"),
        }):
            for payload in (install, {**install, "inviteCode": "WRNG234567898765"}):
                self.assertEqual(("428 Precondition Required", {"error": "invite"}),
                                 self.request(payload=payload, path="/api/session", token=""))
            self.assertEqual([], ProviderStub.received)
            status, session = self.request(payload={**install, "inviteCode": "boar-dnot-e234-5678"},
                                           path="/api/session", token="")
            self.assertEqual("200 OK", status)
            self.assertLessEqual(session["expiresIn"], 300)
            self.assertEqual("200 OK", self.request(trial_token=session["token"])[0])
            with patch("server.public_trial.time.time", return_value=int(time.time()) + 301):
                self.assertEqual(("410 Gone", {"error": "trial_closed"}),
                                 self.request(trial_token=session["token"]))
                self.assertEqual(("410 Gone", {"error": "trial_closed"}),
                                 self.request(payload={**install, "inviteCode": "BOARDNOTE2345678"},
                                              path="/api/session", token=""))
            with patch.dict(os.environ, {"NOTE_AI_TRIAL_INVITE_SHA256": digest("NOTETEAM23456789")}):
                self.assertTrue(self.request(trial_token=session["token"])[0].startswith("401"))
                _, renewed = self.request(payload={**install, "inviteCode": "NOTETEAM23456789"},
                                          path="/api/session", token="")
                self.assertEqual(("429 Too Many Requests", {"error": "trial_quota"}),
                                 self.request(trial_token=renewed["token"]))
        self.assertEqual(1, len(ProviderStub.received))

    def test_competition_fails_closed_if_invite_configuration_is_missing(self):
        with patch.dict(os.environ, {"NOTE_AI_MODE": "competition", "NOTE_AI_TRIAL_INVITE_SHA256": ""}):
            self.assertEqual(("503 Service Unavailable", {"error": "configuration"}), self.request())
        self.assertEqual([], ProviderStub.received)

    @unittest.skipUnless(importlib.util.find_spec("fakeredis"), "requires fakeredis[lua]")
    def test_production_shared_limits_survive_new_instances_and_concurrent_calls(self):
        from fakeredis import FakeRedis, FakeServer
        from server.public_access import PublicAccess

        shared = FakeServer()
        first = PublicAccess(FakeRedis(server=shared, decode_responses=True), 3, 2, 60)
        second = PublicAccess(FakeRedis(server=shared, decode_responses=True), 3, 2, 60)
        install = {"installId": str(uuid.uuid4())}
        with patch.dict(os.environ, {"NOTE_AI_MODE": "production", "NOTE_AI_PROVIDER": "structured"}):
            with patch.object(PublicAccess, "from_environment", side_effect=(first, second, first, second)):
                status, session = self.request(payload=install, path="/api/session", token="")
                self.assertEqual("200 OK", status)
                self.assertEqual("200 OK", self.request(trial_token=session["token"])[0])
                _, refreshed = self.request(payload=install, path="/api/session", token="")
                self.assertTrue(self.request(trial_token=session["token"])[0].startswith("401"))
            with patch.object(PublicAccess, "from_environment", return_value=second):
                self.assertEqual("200 OK", self.request(trial_token=refreshed["token"])[0])
                self.assertTrue(self.request(trial_token=refreshed["token"])[0].startswith("429"))
                _, other = self.request(payload={"installId": str(uuid.uuid4())}, path="/api/session", token="")
                calls = [refreshed["token"]] * 4 + [other["token"]] * 4
                with ThreadPoolExecutor(max_workers=4) as executor:
                    responses = list(executor.map(lambda token: self.request(trial_token=token)[0], calls))
        self.assertEqual(1, responses.count("200 OK"))
        self.assertEqual(7, responses.count("429 Too Many Requests"))
        self.assertEqual(3, len(ProviderStub.received))

    @unittest.skipUnless(importlib.util.find_spec("fakeredis"), "requires fakeredis[lua]")
    def test_production_resets_at_beijing_midnight_and_fails_closed_when_store_is_down(self):
        from fakeredis import FakeRedis, FakeServer
        from server.public_access import PublicAccess

        server = FakeServer()
        live = PublicAccess(FakeRedis(server=server, decode_responses=True), 1, 1, 60)
        environment = {"NOTE_AI_MODE": "production", "NOTE_AI_PROVIDER": "structured"}
        with patch.dict(os.environ, environment), patch.object(PublicAccess, "from_environment", return_value=live):
            install = {"installId": str(uuid.uuid4())}
            with patch("server.public_access.time.time", return_value=57600 - 1):
                _, session = self.request(payload=install, path="/api/session", token="")
                self.assertEqual("200 OK", self.request(trial_token=session["token"])[0])
                self.assertTrue(self.request(trial_token=session["token"])[0].startswith("429"))
            with patch("server.public_access.time.time", return_value=57600):
                self.assertEqual("200 OK", self.request(trial_token=session["token"])[0])
            server.connected = False
            self.assertEqual(("503 Service Unavailable", {"error": "service_state"}),
                             self.request(trial_token=session["token"]))
        self.assertEqual(2, len(ProviderStub.received))

    def test_production_requires_shared_store_configuration(self):
        with patch.dict(os.environ, {"NOTE_AI_MODE": "production", "NOTE_AI_REDIS_URL": ""}):
            self.assertEqual(("503 Service Unavailable", {"error": "configuration"}), self.request())
        self.assertEqual([], ProviderStub.received)


if __name__ == "__main__":
    unittest.main()
