"""Search public study material and retain only provider's source metadata."""
import json
import re
import time
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener

MAX_OUTPUT = 256 * 1024
WEB_CITATION = re.compile(r"\[ref_(\d{1,4})\]")


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def web_supplement(base, topic, env, *, exam=False):
    raise ValueError("Web search adapter not configured")


def filter_exam_sources(topic, result):
    """Require independent title support for requested year and national paper."""
    years = set(re.findall(r"(?<![0-9])(?:19|20)[0-9]{2}(?![0-9])", topic))
    national = re.compile(r"全国(?:新课标|新高考|统一|高考|甲|乙|丙|[ⅠⅡⅢ一二三123I]{1,3}){0,3}卷")
    requested = national.search(re.sub(r"\s+", "", topic))
    def relevant(source):
        title = re.sub(r"\s+", "", source["title"])
        if years and not years.intersection(re.findall(r"(?<![0-9])(?:19|20)[0-9]{2}(?![0-9])", title)):
            return False
        if requested:
            match = national.search(title)
            if not match or requested[0] != "全国卷" and requested[0] != match[0]:
                return False
        return True
    return {"supplements": [line for line in result["supplements"]
                            if line["sources"] and all(relevant(source) for source in line["sources"])]}


def parse_web_results(response):
    size, deadline = 0, time.monotonic() + 38
    sources, text, stopped = {}, [], False
    while (line := response.readline(MAX_OUTPUT + 1)):
        size += len(line)
        if size > MAX_OUTPUT or time.monotonic() > deadline:
            raise ValueError("search output limit")
        if not line.startswith(b"data:") or not line[5:].strip().startswith(b"{"):
            continue
        output = json.loads(line[5:]).get("output") or {}
        for item in (output.get("search_info") or {}).get("search_results", []):
            index, url, title = item.get("index"), item.get("url"), item.get("title")
            if type(index) is not int or not isinstance(url, str) or not isinstance(title, str):
                continue
            try:
                parsed = urlsplit(url)
                if (len(url) <= 2048 and not any(ch.isspace() or ord(ch) < 32 for ch in url)
                        and parsed.scheme == "https" and parsed.hostname and not parsed.username and not parsed.password):
                    sources[index] = {"title": title.strip()[:160] or parsed.hostname, "url": url}
            except ValueError:
                continue
        for choice in output.get("choices", []):
            stopped |= choice.get("finish_reason") == "stop"
            for item in choice.get("message", {}).get("content", []):
                if isinstance(item, dict) and isinstance(item.get("text"), str):
                    text.append(item["text"])
    if not stopped:
        raise ValueError("unfinished search result")
    supplements = []
    for line in "".join(text).splitlines():
        refs = list(dict.fromkeys(int(index) for index in WEB_CITATION.findall(line)))
        content = re.sub(r"^\s*(?:[-*•]|\d+[.、])\s*", "", WEB_CITATION.sub("", line)).replace("**", "").strip()
        if not refs or not all(ref in sources for ref in refs) or not 8 <= len(content) <= 300:
            continue
        if re.search(r"https?://|\]\(", content, re.I):
            continue
        supplements.append({"text": content, "sources": [sources[ref] for ref in refs[:3]]})
    return {"supplements": supplements[:3]}
