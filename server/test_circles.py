import io
import json
import os
import tempfile
import unittest
from unittest.mock import patch
from server.note_ai_gateway import application


class CirclesTest(unittest.TestCase):
    def test_invalid_requests_return_client_errors(self):
        with tempfile.TemporaryDirectory() as tmp, patch.dict(os.environ, {"BOARDNOTE_CIRCLES_DB": os.path.join(tmp, "circles.db")}):
            def call(path, data, token=""):
                raw = json.dumps(data).encode()
                status = []
                env = {"PATH_INFO": "/api/circles" + path, "REQUEST_METHOD": "POST",
                       "CONTENT_LENGTH": str(len(raw)), "wsgi.input": io.BytesIO(raw),
                       "HTTP_AUTHORIZATION": "Bearer " + token}
                result = b"".join(application(env, lambda s, h: status.append(s)))
                return int(status[0].split()[0]), json.loads(result)
            self.assertEqual(400, call("/session", {"nickname": ""})[0])
            token = call("/session", {"nickname": "A"})[1]["token"]
            cid = call("", {"name": "课"}, token)[1]["id"]
            self.assertEqual(400, call("/" + cid + "/posts", {"body": "正文",
                "points": [{"text": "知识点", "polygon": []}]}, token)[0])

    def test_lifecycle(self):
        with tempfile.TemporaryDirectory() as tmp, patch.dict(os.environ, {"BOARDNOTE_CIRCLES_DB": os.path.join(tmp, "circles.db")}):
            def call(path, method="GET", data=None, token=None):
                raw = json.dumps(data or {}).encode()
                env = {"PATH_INFO": "/api/circles" + path, "REQUEST_METHOD": method,
                       "CONTENT_LENGTH": str(len(raw)), "wsgi.input": io.BytesIO(raw)}
                if token:
                    env["HTTP_AUTHORIZATION"] = "Bearer " + token
                status = []
                body = b"".join(application(env, lambda s, h: status.append(s)))
                try:
                    body = json.loads(body)
                except ValueError:
                    pass
                return int(status[0].split()[0]), body
            a = call("/session", "POST", {"nickname": "A"})[1]["token"]
            b = call("/session", "POST", {"nickname": "B"})[1]["token"]
            c = call("/session", "POST", {"nickname": "C"})[1]["token"]
            circle = call("", "POST", {"name": "课"}, a)[1]
            call("/join", "POST", {"invite": circle["invite"]}, b)
            route = "/" + circle["id"] + "/posts"
            pid = call(route, "POST", {"body": "正文", "image": "/9j/AA=="}, a)[1]["id"]
            post = route + "/" + pid
            self.assertEqual(403, call(route, token=c)[0])
            self.assertEqual(200, call(post + "/image", token=b)[0])
            self.assertEqual(403, call(post, "DELETE", token=b)[0])
            call(post + "/comments", "POST", {"text": "评论"}, b)
            self.assertEqual("评论", call(post + "/comments", token=a)[1]["comments"][0]["text"])
            other = call("", "POST", {"name": "另课"}, c)[1]["id"]
            self.assertEqual(404, call("/" + other + "/posts/" + pid, "DELETE", token=c)[0])
            self.assertEqual(200, call(post, "DELETE", token=a)[0])
            self.assertEqual(404, call(post + "/image", token=b)[0])
            self.assertEqual([], call(route, token=b)[1]["posts"])

    def test_disabled(self):
        with patch.dict(os.environ, {"BOARDNOTE_CIRCLES_DB": ""}):
            status = []
            list(application({"PATH_INFO": "/api/circles", "REQUEST_METHOD": "GET"}, lambda s, h: status.append(s)))
            self.assertTrue(status[0].startswith("503"))


if __name__ == "__main__":
    unittest.main()
