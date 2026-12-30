"""Shared sessions and model-call quotas for the production organizer."""
import os
import secrets
import time
from dataclasses import dataclass
from functools import lru_cache
from urllib.parse import urlsplit

from redis import Redis
from redis.backoff import NoBackoff
from redis.exceptions import RedisError
from redis.retry import Retry

if __package__:
    from .public_trial import INSTALL_ID, SESSION_TTL, TOKEN, TrialDenied, digest
else:
    from public_trial import INSTALL_ID, SESSION_TTL, TOKEN, TrialDenied, digest

DAY = 24 * 60 * 60
PREFIX = "boardnote:v1:"

# Check both counters before incrementing either, so rejection never spends the other quota.
_SPEND = """
local function spend(first_limit, second_limit, ttl)
    if tonumber(redis.call('GET', KEYS[1]) or 0) >= first_limit or
       tonumber(redis.call('GET', KEYS[2]) or 0) >= second_limit then
        return false
    end
    for i = 1, 2 do
        if redis.call('INCR', KEYS[i]) == 1 then
            redis.call('EXPIRE', KEYS[i], ttl)
        end
    end
    return true
end
"""

_ISSUE = _SPEND + """
if not spend(tonumber(ARGV[1]), tonumber(ARGV[2]), 7200) then
    return 0
end
redis.call('SET', KEYS[3], ARGV[3], 'EX', ARGV[5])
redis.call('SET', KEYS[4], ARGV[4], 'EX', ARGV[5])
return 1
"""

_RESERVE = _SPEND + """
if redis.call('GET', KEYS[3]) ~= ARGV[3] then
    return -1
end
if not spend(tonumber(ARGV[1]), tonumber(ARGV[2]), 172800) then
    return 0
end
return 1
"""


class AccessUnavailable(Exception):
    """The shared quota store cannot be used."""


@lru_cache(maxsize=1)
def connect(url, ca_file):
    return Redis.from_url(
        url, ssl_ca_certs=ca_file, ssl_cert_reqs="required", ssl_check_hostname=True,
        protocol=2, decode_responses=True, socket_connect_timeout=2, socket_timeout=2,
        retry=Retry(NoBackoff(), 0),
    )


@dataclass(frozen=True)
class PublicAccess:
    redis: Redis
    daily_calls: int
    daily_calls_per_install: int
    sessions_per_minute: int

    @classmethod
    def from_environment(cls):
        url = os.environ["NOTE_AI_REDIS_URL"]
        parsed = urlsplit(url)
        if (parsed.scheme != "rediss" or not parsed.hostname or not parsed.password or
                parsed.query or parsed.fragment or parsed.path not in ("", "/", "/0")):
            raise ValueError("expected authenticated Redis TLS URL")
        total = int(os.environ["NOTE_AI_DAILY_CALLS"])
        per_install = int(os.environ.get("NOTE_AI_DAILY_CALLS_PER_INSTALL", "6"))
        sessions = int(os.environ.get("NOTE_AI_SESSIONS_PER_MINUTE", "60"))
        if not 1 <= per_install <= total <= 100_000 or not 1 <= sessions <= 10_000:
            raise ValueError("invalid public limits")
        return cls(connect(url, os.environ.get("NOTE_AI_REDIS_CA_FILE")), total, per_install, sessions)

    def active(self):
        return True

    def ready(self):
        try:
            return bool(self.redis.ping())
        except RedisError:
            return False

    def issue(self, payload):
        if not isinstance(payload, dict) or set(payload) != {"installId"}:
            raise ValueError("invalid enrollment")
        install = payload["installId"]
        if not isinstance(install, str) or not INSTALL_ID.fullmatch(install):
            raise ValueError("invalid installation identifier")
        now = int(time.time())
        token = secrets.token_urlsafe(32)
        fingerprint = digest(token)
        keys = (
            f"{PREFIX}enroll:hour:{now // 3600}:{install}",
            f"{PREFIX}enroll:minute:{now // 60}",
            f"{PREFIX}current:{install}",
            f"{PREFIX}session:{fingerprint}",
        )
        try:
            accepted = self.redis.eval(_ISSUE, len(keys), *keys, 6, self.sessions_per_minute,
                                       fingerprint, install, SESSION_TTL)
        except RedisError:
            raise AccessUnavailable from None
        if not accepted:
            raise TrialDenied("quota")
        return {"token": token, "expiresIn": SESSION_TTL}

    def reserve_call(self, authorization):
        token = authorization.removeprefix("Bearer ") if authorization.startswith("Bearer ") else ""
        if not TOKEN.fullmatch(token):
            raise TrialDenied("token")
        fingerprint = digest(token)
        day = (int(time.time()) + 8 * 3600) // DAY
        try:
            install = self.redis.get(f"{PREFIX}session:{fingerprint}")
            if not install:
                raise TrialDenied("token")
            keys = (f"{PREFIX}calls:{day}:{install}", f"{PREFIX}calls:{day}", f"{PREFIX}current:{install}")
            accepted = self.redis.eval(_RESERVE, len(keys), *keys, self.daily_calls_per_install,
                                       self.daily_calls, fingerprint)
        except RedisError:
            raise AccessUnavailable from None
        if accepted == -1:
            raise TrialDenied("token")
        if not accepted:
            raise TrialDenied("quota")
