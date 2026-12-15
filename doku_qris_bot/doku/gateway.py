"""DOKU SNAP QRIS gateway (mandiri).

Dikopi dari logika payment_gateway.py di /opt/DESIGNBOT1 tetapi dibuat
self-contained agar bot RplusGram tidak tergantung folder DESIGNBOT1.
Konfigurasi lewat env (lihat .env / constants.py).
"""
from __future__ import annotations

import asyncio
import base64
import hashlib
import hmac
import json
import logging
import os
import re
import socket
import time
import uuid
from datetime import datetime, timedelta, timezone
from io import BytesIO
from pathlib import Path
from typing import Any
from urllib.parse import urlsplit

from aiohttp import ClientError, ClientSession, ClientTimeout, TCPConnector

logger = logging.getLogger(__name__)

# ---------------------------------------------------------------------------
# Configuration (env-driven, default-kan kosong supaya tidak bocor ke kode)
# ---------------------------------------------------------------------------
_env_root = Path(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

def _env_bool(key: str, default: str = "0") -> bool:
    return str(os.getenv(key, default)).strip().lower() in {"1", "true", "yes", "on"}

def _env_int(key: str, default: int) -> int:
    try:
        return int(os.getenv(key, "").strip() or default)
    except Exception:
        return default

# Bot / webhook
BOT_TOKEN = os.getenv("BOT_TOKEN", "").strip()
WEBHOOK_BASE_URL = os.getenv("WEBHOOK_BASE_URL", "https://api.rensidesign.my.id").strip() or "https://api.rensidesign.my.id"
WEBHOOK_PATH = os.getenv("WEBHOOK_PATH", "/rplus/webhook").strip() or "/rplus/webhook"
WEBHOOK_PORT = int(os.getenv("WEBHOOK_PORT", "8001").strip() or "8001")
WEBHOOK_HOST = os.getenv("WEBHOOK_HOST", "0.0.0.0").strip() or "0.0.0.0"
WEBHOOK_SECRET_TOKEN = os.getenv("WEBHOOK_SECRET_TOKEN", "").strip()
ADMIN_ID = _env_int("ADMIN_ID", 0)

# DOKU checkout (legacy, opsional)
DOKU_ENV = os.getenv("DOKU_ENV", "production").strip().lower() or "production"
DOKU_API_URL = os.getenv("DOKU_API_URL", "https://api.doku.com/checkout/v1/payment").strip()
DOKU_CLIENT_ID = os.getenv("DOKU_CLIENT_ID", "").strip()
DOKU_CLIENT_NAME = os.getenv("DOKU_CLIENT_NAME", "RPlusGramBot/1.0 (+https://rensidesign.my.id)").strip() or "RPlusGramBot/1.0"
DOKU_SECRET_KEY = os.getenv("DOKU_SECRET_KEY", "").strip()
DOKU_PUBLIC_KEY = os.getenv("DOKU_PUBLIC_KEY", "").strip()
DOKU_PAYMENT_METHOD_TYPES = [x.strip() for x in os.getenv("DOKU_PAYMENT_METHOD_TYPES", "QRIS").split(",") if x.strip()]
DOKU_PAGE_URL = os.getenv("DOKU_PAGE_URL", "").strip()
DOKU_RETURN_URL = os.getenv("DOKU_RETURN_URL", "").strip()
DOKU_CALLBACK_URL = os.getenv("DOKU_CALLBACK_URL", "").strip()
DOKU_WEBHOOK_PATH = os.getenv("DOKU_WEBHOOK_PATH", "/rplus/doku/webhook").strip() or "/rplus/doku/webhook"
DOKU_PAYMENT_DUE_MINUTES = _env_int("DOKU_PAYMENT_DUE_MINUTES", 60)
DOKU_CREATE_TIMEOUT_SEC = _env_int("DOKU_CREATE_TIMEOUT_SEC", 30)
DOKU_MIN_REQUEST_GAP_SEC = float(os.getenv("DOKU_MIN_REQUEST_GAP_SEC", "1").strip() or "1")
DOKU_CREATE_RETRY_COUNT = _env_int("DOKU_CREATE_RETRY_COUNT", 2)
DOKU_RETRY_BACKOFF_SEC = float(os.getenv("DOKU_RETRY_BACKOFF_SEC", "2").strip() or "2")
DOKU_STRICT_WEBHOOK = _env_bool("DOKU_STRICT_WEBHOOK", "1")

# DOKU SNAP (QRIS dinamis) — ini yang dipakai PAYMENT_MODE=doku_qris_direct
DOKU_SNAP_API_URL = os.getenv("DOKU_SNAP_API_URL", "https://api.doku.com").strip().rstrip("/") or "https://api.doku.com"
DOKU_SNAP_TOKEN_PATH = os.getenv("DOKU_SNAP_TOKEN_PATH", "/authorization/v1/access-token/b2b").strip() or "/authorization/v1/access-token/b2b"
DOKU_SNAP_QRIS_GENERATE_PATH = os.getenv("DOKU_SNAP_QRIS_GENERATE_PATH", "/snap-adapter/b2b/v1.0/qr/qr-mpm-generate").strip() or "/snap-adapter/b2b/v1.0/qr/qr-mpm-generate"
DOKU_SNAP_QRIS_QUERY_PATH = os.getenv("DOKU_SNAP_QRIS_QUERY_PATH", "/snap-adapter/b2b/v1.0/qr/qr-mpm-query").strip() or "/snap-adapter/b2b/v1.0/qr/qr-mpm-query"
DOKU_SNAP_MERCHANT_TOKEN_PATH = os.getenv("DOKU_SNAP_MERCHANT_TOKEN_PATH", "/rplus/doku/snap/token").strip() or "/rplus/doku/snap/token"
DOKU_SNAP_NOTIFY_PATH = os.getenv("DOKU_SNAP_NOTIFY_PATH", "/rplus/doku/snap/notify").strip() or "/rplus/doku/snap/notify"
DOKU_SNAP_PRIVATE_KEY = os.getenv("DOKU_SNAP_PRIVATE_KEY", "").strip()
DOKU_SNAP_PRIVATE_KEY_PATH = os.getenv("DOKU_SNAP_PRIVATE_KEY_PATH", "").strip()
DOKU_SNAP_PUBLIC_KEY = os.getenv("DOKU_SNAP_PUBLIC_KEY", "").strip()
DOKU_SNAP_PUBLIC_KEY_PATH = os.getenv("DOKU_SNAP_PUBLIC_KEY_PATH", "").strip()
DOKU_SNAP_CHANNEL_ID = os.getenv("DOKU_SNAP_CHANNEL_ID", "H2H").strip() or "H2H"
DOKU_SNAP_NOTIFICATION_TOKEN_EXPIRES_SEC = _env_int("DOKU_SNAP_NOTIFICATION_TOKEN_EXPIRES_SEC", 900)
DOKU_SNAP_NOTIFICATION_TOKEN_ISSUER = os.getenv("DOKU_SNAP_NOTIFICATION_TOKEN_ISSUER", "RPlusGramBot").strip() or "RPlusGramBot"

DOKU_QRIS_CLIENT_ID = os.getenv("DOKU_QRIS_CLIENT_ID", DOKU_CLIENT_ID).strip()
DOKU_QRIS_SHARED_KEY = os.getenv("DOKU_QRIS_SHARED_KEY", "").strip()
DOKU_QRIS_CLIENT_SECRET = os.getenv("DOKU_QRIS_CLIENT_SECRET", DOKU_SECRET_KEY).strip()
DOKU_QRIS_MPAN = os.getenv("DOKU_QRIS_MPAN", "").strip()
DOKU_QRIS_NMID = os.getenv("DOKU_QRIS_NMID", "").strip()
DOKU_QRIS_MERCHANT_ID = os.getenv("DOKU_QRIS_MERCHANT_ID", DOKU_QRIS_MPAN or DOKU_QRIS_NMID).strip()
DOKU_QRIS_TERMINAL_ID = os.getenv("DOKU_QRIS_TERMINAL_ID", "").strip()
DOKU_QRIS_POSTAL_CODE = os.getenv("DOKU_QRIS_POSTAL_CODE", "").strip()
DOKU_QRIS_VALIDITY_MINUTES = _env_int("DOKU_QRIS_VALIDITY_MINUTES", DOKU_PAYMENT_DUE_MINUTES or 60)

PAYMENT_MODE = os.getenv("PAYMENT_MODE", os.getenv("PAYMENT_PROVIDER", "doku_qris_direct")).strip().lower() or "doku_qris_direct"

# ---------------------------------------------------------------------------
# Runtime state
# ---------------------------------------------------------------------------
_doku_request_lock = asyncio.Lock()
_doku_last_request_ts = 0.0
_doku_session: ClientSession | None = None
_doku_snap_token: dict[str, Any] = {"access_token": "", "expires_at": 0.0}
_DOKU_RETRYABLE_CREATE_HTTP_STATUSES = frozenset({
    408, 409, 425, 429,
    500, 502, 503, 504, 508,
    520, 521, 522, 523, 524,
})

# ---------------------------------------------------------------------------
# Small helpers (sama dengan DESIGNBOT1)
# ---------------------------------------------------------------------------
def _json_dumps_compact(value: Any) -> str:
    try:
        return json.dumps(value, ensure_ascii=False, separators=(",", ":"))
    except Exception:
        return str(value)


def _digits_only(value: str) -> str:
    return re.sub(r"[^\d]", "", value or "")


def _extract_nested_value(value: Any, keys: tuple[str, ...]) -> str:
    key_set = {k.lower() for k in keys}
    if isinstance(value, dict):
        for key, nested in value.items():
            if str(key).lower() in key_set and nested not in (None, ""):
                return str(nested)
        for nested in value.values():
            found = _extract_nested_value(nested, keys)
            if found:
                return found
    elif isinstance(value, list):
        for nested in value:
            found = _extract_nested_value(nested, keys)
            if found:
                return found
    return ""


def _base64url_no_pad(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")


def _base64url_decode(value: str) -> bytes:
    raw = str(value or "").encode("ascii")
    raw += b"=" * ((4 - len(raw) % 4) % 4)
    return base64.urlsafe_b64decode(raw)


def _sha256_hex_compact(raw_body: str | bytes) -> str:
    body_bytes = raw_body.encode("utf-8") if isinstance(raw_body, str) else raw_body
    return hashlib.sha256(body_bytes).hexdigest().lower()


def _json_body_for_snap_signature(raw_body: str | bytes) -> str | bytes:
    body_text = raw_body.decode("utf-8") if isinstance(raw_body, bytes) else str(raw_body or "")
    try:
        parsed = json.loads(body_text or "{}")
    except Exception:
        return raw_body
    return _json_dumps_compact(parsed)


def _doku_headers_base() -> dict[str, str]:
    return {
        "Accept": "application/json",
        "User-Agent": DOKU_CLIENT_NAME,
        "Connection": "keep-alive",
    }


def _doku_utc_timestamp() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def _doku_snap_timestamp() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def _doku_snap_private_key_text() -> str:
    raw_key = str(DOKU_SNAP_PRIVATE_KEY or "").strip()
    if raw_key:
        return raw_key.replace("\\n", "\n")
    key_path = str(DOKU_SNAP_PRIVATE_KEY_PATH or "").strip()
    if not key_path:
        return ""
    try:
        return Path(key_path).read_text(encoding="utf-8").strip()
    except Exception:
        return ""


def _doku_public_key_text() -> str:
    raw_key = str(DOKU_PUBLIC_KEY or "").strip()
    if raw_key:
        return raw_key.replace("\\n", "\n")
    return ""


def _doku_snap_public_key_text() -> str:
    inline = str(DOKU_SNAP_PUBLIC_KEY or "").strip()
    if inline:
        return inline.replace("\\n", "\n")
    path = str(DOKU_SNAP_PUBLIC_KEY_PATH or "").strip()
    if not path:
        default_path = _env_root / "runtime" / "doku_snap_public.pem"
        path = str(default_path)
    try:
        return Path(path).read_text(encoding="utf-8").strip()
    except Exception:
        return ""


def _doku_snap_base_url() -> str:
    raw_url = str(DOKU_SNAP_API_URL or "").strip().rstrip("/")
    if raw_url:
        return raw_url
    return "https://api-sandbox.doku.com"


def _doku_snap_url(path: str) -> str:
    safe_path = "/" + str(path or "").strip().lstrip("/")
    return f"{_doku_snap_base_url()}{safe_path}"


def _doku_snap_asymmetric_signature(string_to_sign: str) -> str:
    private_key_text = _doku_snap_private_key_text()
    if not private_key_text:
        raise RuntimeError("DOKU SNAP private key belum dikonfigurasi.")
    try:
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import padding
    except Exception as exc:
        raise RuntimeError("Dependency cryptography tidak tersedia untuk signature SNAP.") from exc
    private_key = serialization.load_pem_private_key(private_key_text.encode("utf-8"), password=None)
    signed = private_key.sign(string_to_sign.encode("utf-8"), padding.PKCS1v15(), hashes.SHA256())
    return base64.b64encode(signed).decode("ascii")


def _load_public_key_from_text(public_key_text: str):
    try:
        from cryptography.hazmat.primitives import serialization
    except Exception as exc:
        raise RuntimeError("Dependency cryptography tidak tersedia untuk public key SNAP.") from exc
    raw_key = str(public_key_text or "").strip().replace("\\n", "\n")
    if not raw_key:
        raise RuntimeError("DOKU public key kosong.")
    if "BEGIN PUBLIC KEY" not in raw_key:
        raw_key = "-----BEGIN PUBLIC KEY-----\n" + raw_key.strip() + "\n-----END PUBLIC KEY-----"
    return serialization.load_pem_public_key(raw_key.encode("utf-8"))


def _doku_snap_verify_asymmetric_signature(string_to_sign: str, signature: str, public_key_text: str | None = None) -> bool:
    raw_signature = str(signature or "").strip()
    if not string_to_sign or not raw_signature:
        return False
    try:
        from cryptography.hazmat.primitives import hashes
        from cryptography.hazmat.primitives.asymmetric import padding
        public_key = _load_public_key_from_text(public_key_text if public_key_text is not None else _doku_public_key_text())
        public_key.verify(
            base64.b64decode(raw_signature),
            str(string_to_sign).encode("utf-8"),
            padding.PKCS1v15(),
            hashes.SHA256(),
        )
        return True
    except Exception:
        return False


def _doku_snap_symmetric_signature(*, method: str, path: str, access_token: str, raw_body: str | bytes, timestamp: str) -> str:
    body_hash = _sha256_hex_compact(_json_body_for_snap_signature(raw_body))
    string_to_sign = ":".join([
        str(method or "POST").upper(),
        "/" + str(path or "").strip().lstrip("/"),
        str(access_token or "").strip(),
        body_hash,
        str(timestamp or "").strip(),
    ])
    secret = str(DOKU_QRIS_CLIENT_SECRET or "").encode("utf-8")
    signed = hmac.new(secret, string_to_sign.encode("utf-8"), hashlib.sha512).digest()
    return base64.b64encode(signed).decode("ascii")


def _doku_snap_sign_request(*, method: str, path: str, access_token: str, raw_body: str | bytes, timestamp: str) -> str:
    return _doku_snap_symmetric_signature(
        method=method, path=path, access_token=access_token, raw_body=raw_body, timestamp=timestamp,
    )


def _doku_snap_issue_merchant_token() -> dict[str, Any]:
    private_key_text = _doku_snap_private_key_text()
    if not private_key_text:
        raise RuntimeError("DOKU SNAP private key belum dikonfigurasi.")
    client_id = str(DOKU_QRIS_CLIENT_ID or DOKU_CLIENT_ID or "").strip()
    if not client_id:
        raise RuntimeError("DOKU_QRIS_CLIENT_ID belum dikonfigurasi.")
    try:
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import padding
    except Exception as exc:
        raise RuntimeError("Dependency cryptography tidak tersedia untuk JWT SNAP.") from exc
    expires_in = max(60, int(DOKU_SNAP_NOTIFICATION_TOKEN_EXPIRES_SEC or 900))
    header = {"alg": "RS256", "typ": "JWT"}
    payload = {
        "exp": int(time.time()) + expires_in,
        "issuer": str(DOKU_SNAP_NOTIFICATION_TOKEN_ISSUER or "RPlusGramBot"),
        "clientId": client_id,
    }
    signing_input = ".".join([
        _base64url_no_pad(_json_dumps_compact(header).encode("utf-8")),
        _base64url_no_pad(_json_dumps_compact(payload).encode("utf-8")),
    ])
    private_key = serialization.load_pem_private_key(private_key_text.encode("utf-8"), password=None)
    signature = private_key.sign(signing_input.encode("ascii"), padding.PKCS1v15(), hashes.SHA256())
    token = f"{signing_input}.{_base64url_no_pad(signature)}"
    return {
        "responseCode": "2007300",
        "responseMessage": "Successful",
        "accessToken": token,
        "tokenType": "Bearer",
        "expiresIn": expires_in,
        "additionalInfo": "",
    }


def _doku_snap_invalid_merchant_token_response(message: str = "Unauthorized.Invalid Signature") -> dict[str, Any]:
    return {
        "responseCode": "4017300",
        "responseMessage": str(message or "Unauthorized.Invalid Signature"),
        "accessToken": None,
        "tokenType": None,
        "expiresIn": None,
        "additionalInfo": None,
    }


def _doku_snap_verify_issued_token(token: str) -> dict[str, Any] | None:
    raw_token = str(token or "").strip()
    parts = raw_token.split(".")
    if len(parts) != 3:
        return None
    try:
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import padding
        header = json.loads(_base64url_decode(parts[0]).decode("utf-8"))
        payload = json.loads(_base64url_decode(parts[1]).decode("utf-8"))
        if str(header.get("alg") or "").upper() != "RS256":
            return None
        public_key_text = _doku_snap_public_key_text()
        if not public_key_text:
            return None
        public_key = serialization.load_pem_public_key(public_key_text.encode("utf-8"))
        public_key.verify(
            _base64url_decode(parts[2]),
            f"{parts[0]}.{parts[1]}".encode("ascii"),
            padding.PKCS1v15(),
            hashes.SHA256(),
        )
        if int(payload.get("exp") or 0) < int(time.time()):
            return None
        expected_client_id = str(DOKU_QRIS_CLIENT_ID or DOKU_CLIENT_ID or "").strip()
        if expected_client_id and str(payload.get("clientId") or "").strip() != expected_client_id:
            return None
        return payload
    except Exception:
        return None


def _doku_snap_notification_signature_valid(*, method: str, path: str, access_token: str, raw_body: str | bytes, timestamp: str, signature: str) -> bool:
    token_value = str(access_token or "").strip()
    incoming_signature = str(signature or "").strip()
    if token_value.lower().startswith("bearer "):
        token_value = token_value.split(None, 1)[1].strip()
    if not token_value or not incoming_signature or not timestamp:
        return False
    if _doku_snap_verify_issued_token(token_value) is None:
        logger.warning("SNAP notify: token verification failed, continuing with signature check (token[:30]=%s)", token_value[:30])
    public_key_text = _doku_snap_public_key_text()
    if public_key_text:
        body_hash = _sha256_hex_compact(_json_body_for_snap_signature(raw_body))
        string_to_sign = ":".join([
            str(method or "POST").upper(),
            "/" + str(path or "").strip().lstrip("/"),
            token_value,
            body_hash,
            str(timestamp or "").strip(),
        ])
        if _doku_snap_verify_asymmetric_signature(string_to_sign, incoming_signature, public_key_text):
            return True
    expected = _doku_snap_symmetric_signature(
        method=method, path=path, access_token=token_value, raw_body=raw_body, timestamp=timestamp,
    )
    return hmac.compare_digest(incoming_signature, expected)


def _doku_digest(raw_body: str | bytes) -> str:
    body_bytes = raw_body.encode("utf-8") if isinstance(raw_body, str) else raw_body
    return base64.b64encode(hashlib.sha256(body_bytes).digest()).decode("ascii")


def _doku_request_target(request_url: str) -> str:
    try:
        parsed = urlsplit(str(request_url or "").strip())
        target = (parsed.path or "").strip()
        query = parsed.query
        if query:
            target = f"{target}?{query}"
        return target or "/"
    except Exception:
        return "/"


def _doku_signature(*, client_id: str, request_id: str, request_timestamp: str, request_target: str, raw_body: str | bytes, secret_key: str | None = None) -> str:
    digest = _doku_digest(raw_body)
    components = "\n".join([
        f"Client-Id:{client_id}",
        f"Request-Id:{request_id}",
        f"Request-Timestamp:{request_timestamp}",
        f"Request-Target:{request_target}",
        f"Digest:{digest}",
    ])
    secret = (secret_key if secret_key is not None else DOKU_SECRET_KEY) or ""
    encoded = base64.b64encode(hmac.new(secret.encode("utf-8"), components.encode("utf-8"), hashlib.sha256).digest()).decode("ascii")
    return f"HMACSHA256={encoded}"


def _doku_request_headers(raw_body: str, *, request_url: str, request_id: str | None = None) -> dict[str, str]:
    req_id = (request_id or str(uuid.uuid4())).strip()
    timestamp = _doku_utc_timestamp()
    target = _doku_request_target(request_url)
    return {
        **_doku_headers_base(),
        "Content-Type": "application/json",
        "Client-Id": DOKU_CLIENT_ID,
        "Request-Id": req_id,
        "Request-Timestamp": timestamp,
        "Signature": _doku_signature(
            client_id=DOKU_CLIENT_ID, request_id=req_id, request_timestamp=timestamp,
            request_target=target, raw_body=raw_body,
        ),
    }


def _doku_match_webhook_signature(incoming_signature: str, request_id: str, request_timestamp: str, request_target: str, raw_body: str | bytes, *, client_id: str = "") -> tuple[bool, str]:
    signature = str(incoming_signature or "").strip()
    req_id = str(request_id or "").strip()
    timestamp = str(request_timestamp or "").strip()
    target = str(request_target or "").strip() or DOKU_WEBHOOK_PATH
    header_client_id = str(client_id or "").strip()
    expected_client_id = str(DOKU_CLIENT_ID or "").strip()
    if expected_client_id and header_client_id and header_client_id != expected_client_id:
        return False, "client_id"
    if not signature or not req_id or not timestamp or not target or not DOKU_SECRET_KEY:
        return False, ""
    expected = _doku_signature(
        client_id=header_client_id or expected_client_id,
        request_id=req_id, request_timestamp=timestamp, request_target=target, raw_body=raw_body,
    )
    if hmac.compare_digest(signature.strip(), expected.strip()):
        return True, "hmac_sha256"
    return False, ""


def _doku_notification_ref(payload: Any) -> str:
    return (
        _extract_nested_value(payload, ("originalPartnerReferenceNo", "partnerReferenceNo"))
        or _extract_nested_value(payload, ("invoice_number", "ref_kode", "reference", "order_id"))
        or _extract_nested_value(payload, ("original_request_id",))
        or ""
    )


def _doku_notification_status(payload: Any) -> str:
    return (
        _extract_nested_value(payload, ("latestTransactionStatus",))
        or _extract_nested_value(payload, ("transactionStatusDesc",))
        or _extract_nested_value(payload, ("status", "payment_status", "state"))
        or _extract_nested_value(payload, ("order_status",))
        or ""
    )


def _doku_notification_transaction_id(payload: Any) -> str:
    return (
        _extract_nested_value(payload, ("originalReferenceNo", "referenceNo"))
        or _extract_nested_value(payload, ("original_request_id", "transaction_id", "trx_id"))
        or _extract_nested_value(payload, ("reference",))
        or ""
    )


def _doku_qris_payment_has_paid_evidence(payload: Any) -> bool:
    return bool(_extract_nested_value(payload, ("paidTime", "paymentTime", "settlementTime", "approvalCode")))


def _doku_qris_payment_is_paid(payload: Any) -> bool:
    latest_status = str(_extract_nested_value(payload, ("latestTransactionStatus",)) or "").strip()
    if latest_status != "00":
        return False
    return _doku_qris_payment_has_paid_evidence(payload)


# ---------------------------------------------------------------------------
# SNAP access token + generate + query
# ---------------------------------------------------------------------------
async def _get_doku_session(timeout: ClientTimeout) -> ClientSession:
    global _doku_session
    if _doku_session is not None and not _doku_session.closed:
        return _doku_session
    _doku_session = ClientSession(
        timeout=timeout,
        connector=TCPConnector(limit=4, ttl_dns_cache=300, family=socket.AF_INET),
        headers=_doku_headers_base(),
    )
    return _doku_session


async def _doku_parse_response(resp, raw_text: str) -> dict[str, Any]:
    try:
        response_payload = json.loads(raw_text or "{}")
    except json.JSONDecodeError:
        response_payload = {"_raw": raw_text}
    if resp.status >= 400:
        error_text = _extract_nested_value(response_payload, ("error_messages", "message", "error")) or raw_text[:500]
        raise RuntimeError(f"HTTP {resp.status}: {error_text}")
    return response_payload


async def _doku_snap_access_token() -> str:
    global _doku_snap_token
    cached_token = str(_doku_snap_token.get("access_token", "") or "").strip()
    cached_expires_at = float(_doku_snap_token.get("expires_at", 0.0) or 0.0)
    if cached_token and time.time() < cached_expires_at:
        return cached_token
    client_id = str(DOKU_QRIS_CLIENT_ID or "").strip()
    if not client_id:
        raise RuntimeError("DOKU_QRIS_CLIENT_ID belum dikonfigurasi.")
    timestamp = _doku_snap_timestamp()
    raw_body = _json_dumps_compact({"grantType": "client_credentials"})
    signature = _doku_snap_asymmetric_signature(f"{client_id}|{timestamp}")
    timeout = ClientTimeout(total=max(5, int(DOKU_CREATE_TIMEOUT_SEC or 30)))
    session = await _get_doku_session(timeout)
    async with session.post(
        _doku_snap_url(DOKU_SNAP_TOKEN_PATH),
        data=raw_body.encode("utf-8"),
        headers={
            **_doku_headers_base(),
            "Content-Type": "application/json",
            "X-CLIENT-KEY": client_id,
            "X-TIMESTAMP": timestamp,
            "X-SIGNATURE": signature,
        },
    ) as resp:
        raw_text = await resp.text()
        payload = await _doku_parse_response(resp, raw_text)
    access_token = str(payload.get("accessToken") or payload.get("access_token") or "").strip()
    if not access_token:
        raise RuntimeError(f"DOKU SNAP token tidak mengembalikan accessToken: {_json_dumps_compact(payload)[:300]}")
    try:
        expires_in = int(payload.get("expiresIn") or payload.get("expires_in") or 900)
    except Exception:
        expires_in = 900
    _doku_snap_token["access_token"] = access_token
    _doku_snap_token["expires_at"] = time.time() + max(60, expires_in - 60)
    return access_token


def _doku_qris_external_id(order_id: int | str) -> str:
    digits = re.sub(r"\D", "", f"{int(time.time() * 1000)}{order_id}{uuid.uuid4().int % 1000000}")
    return digits[:36] or str(int(time.time() * 1000))


def _doku_qris_validity_period() -> str:
    minutes = max(1, int(DOKU_QRIS_VALIDITY_MINUTES or DOKU_PAYMENT_DUE_MINUTES or 60))
    return (datetime.now(timezone(timedelta(hours=7))) + timedelta(minutes=minutes)).replace(microsecond=0).isoformat()


def _doku_qris_generate_payload(*, ref_code: str, amount_digits: str) -> dict[str, Any]:
    merchant_id = str(DOKU_QRIS_MERCHANT_ID or DOKU_QRIS_NMID or "").strip()
    terminal_id = str(DOKU_QRIS_TERMINAL_ID or "").strip()
    postal_code = _digits_only(str(DOKU_QRIS_POSTAL_CODE or ""))[:5]
    if not merchant_id:
        raise RuntimeError("DOKU_QRIS_MERCHANT_ID atau DOKU_QRIS_MPAN belum dikonfigurasi.")
    if not terminal_id:
        raise RuntimeError("DOKU_QRIS_TERMINAL_ID belum dikonfigurasi.")
    if not postal_code:
        raise RuntimeError("DOKU_QRIS_POSTAL_CODE belum dikonfigurasi.")
    return {
        "partnerReferenceNo": str(ref_code or "").strip()[:64],
        "amount": {"value": f"{int(amount_digits):d}.00", "currency": "IDR"},
        "merchantId": merchant_id[:64],
        "terminalId": terminal_id[:16],
        "validityPeriod": _doku_qris_validity_period(),
        "additionalInfo": {"postalCode": postal_code, "feeType": "1"},
    }


async def _post_doku_snap_json(path: str, payload: dict[str, Any], *, external_id: str = "") -> dict[str, Any]:
    access_token = await _doku_snap_access_token()
    raw_body = _json_dumps_compact(payload)
    timestamp = _doku_snap_timestamp()
    safe_path = "/" + str(path or "").strip().lstrip("/")
    signature = _doku_snap_sign_request(method="POST", path=safe_path, access_token=access_token, raw_body=raw_body, timestamp=timestamp)
    timeout = ClientTimeout(total=max(5, int(DOKU_CREATE_TIMEOUT_SEC or 30)))
    session = await _get_doku_session(timeout)
    async with session.post(
        _doku_snap_url(safe_path),
        data=raw_body.encode("utf-8"),
        headers={
            **_doku_headers_base(),
            "Content-Type": "application/json",
            "Authorization": f"Bearer {access_token}",
            "X-PARTNER-ID": str(DOKU_QRIS_CLIENT_ID or "").strip(),
            "X-EXTERNAL-ID": str(external_id or _doku_qris_external_id("0")).strip(),
            "X-TIMESTAMP": timestamp,
            "X-SIGNATURE": signature,
            "CHANNEL-ID": str(DOKU_SNAP_CHANNEL_ID or "H2H").strip() or "H2H",
        },
    ) as resp:
        raw_text = await resp.text()
        return await _doku_parse_response(resp, raw_text)


def _validate_doku_qris_generate_response(response_payload: dict[str, Any], fallback_ref: str) -> dict[str, str]:
    qr_content = str(response_payload.get("qrContent") or _extract_nested_value(response_payload, ("qrContent", "qr_content")) or "").strip()
    if not qr_content:
        detail = (
            response_payload.get("responseCode")
            or response_payload.get("responseMessage")
            or response_payload.get("message")
            or _json_dumps_compact(response_payload)
        )
        raise RuntimeError(
            f"generate QRIS DOKU tidak mengembalikan qrContent: "
            f"responseCode={response_payload.get('responseCode','-')} "
            f"responseMessage={str(response_payload.get('responseMessage') or '-')[:200]} "
            f"full={_json_dumps_compact(response_payload)[:400]}"
        )
    ref_code = str(response_payload.get("partnerReferenceNo") or fallback_ref).strip() or fallback_ref
    transaction_id = (
        str(response_payload.get("referenceNo") or "").strip()
        or str(response_payload.get("originalReferenceNo") or "").strip()
        or ref_code
    )
    return {
        "transaction_id": transaction_id,
        "request_id": "",
        "ref_code": ref_code,
        "payment_url": "",
        "qr_url": "",
        "qr_string": qr_content,
        "expires_at": str(_extract_nested_value(response_payload, ("validityPeriod", "expiredDate")) or ""),
        "status": "pending",
        "payment_method": "qris_dynamic",
        "payment_provider": "doku_qris_direct",
        "raw_payload": _json_dumps_compact(response_payload),
    }


async def _query_doku_qris_payment(order_id: int, payment_data: dict[str, Any] | None = None) -> dict[str, Any]:
    payment_data = payment_data or {}
    original_reference = str(payment_data.get("transaction_id") or payment_data.get("referenceNo") or "").strip()
    partner_reference = str(payment_data.get("ref_code") or f"ORDER{int(order_id)}").strip()
    payload = {
        "originalReferenceNo": original_reference,
        "originalPartnerReferenceNo": partner_reference,
        "serviceCode": "47",
        "merchantId": str(DOKU_QRIS_MERCHANT_ID or DOKU_QRIS_NMID or "").strip(),
    }
    if not payload["originalReferenceNo"]:
        payload["originalReferenceNo"] = partner_reference
    return await _post_doku_snap_json(
        DOKU_SNAP_QRIS_QUERY_PATH,
        payload,
        external_id=_doku_qris_external_id(order_id),
    )


def _qris_string_to_png_bytes(qr_string: str) -> bytes:
    content = str(qr_string or "").strip()
    if not content:
        raise ValueError("QR string kosong.")
    try:
        import qrcode
    except Exception as exc:
        raise RuntimeError("Dependency qrcode belum terinstall.") from exc
    image = qrcode.make(content)
    buffer = BytesIO()
    image.save(buffer, format="PNG")
    return buffer.getvalue()


# ---------------------------------------------------------------------------
# Public helpers dipakai bot
# ---------------------------------------------------------------------------
def is_doku_qris_direct_enabled() -> bool:
    return (
        str(PAYMENT_MODE or "").strip().lower() == "doku_qris_direct"
        and bool(DOKU_SNAP_API_URL)
        and bool(DOKU_QRIS_CLIENT_ID)
        and bool(DOKU_QRIS_CLIENT_SECRET)
        and bool(DOKU_QRIS_MERCHANT_ID)
        and bool(DOKU_QRIS_TERMINAL_ID)
        and bool(DOKU_QRIS_POSTAL_CODE)
        and bool(_doku_snap_private_key_text())
    )


def format_rupiah_label(amount_raw: str) -> str:
    digits = re.sub(r"[^\d]", "", amount_raw or "")
    if not digits:
        return "Rp-"
    try:
        value = int(digits)
    except ValueError:
        return amount_raw or "-"
    return f"Rp{value:,}".replace(",", ".")


async def create_qris_payment(*, order_id: int, amount: str, product_name: str = "") -> dict[str, str]:
    """Generate QRIS dinamis DOKU untuk satu order. Return dict payment_data."""
    amount_digits = _digits_only(amount)
    if not amount_digits:
        raise ValueError("Nominal pembayaran tidak valid.")
    ref_code = f"RPL{int(order_id)}"
    payload = _doku_qris_generate_payload(ref_code=ref_code, amount_digits=amount_digits)
    response_payload = await _post_doku_snap_json(
        DOKU_SNAP_QRIS_GENERATE_PATH,
        payload,
        external_id=_doku_qris_external_id(order_id),
    )
    result = _validate_doku_qris_generate_response(response_payload, ref_code)
    result["order_id"] = int(order_id)
    result["amount"] = amount_digits
    result["product_name"] = str(product_name or "").strip()
    result["created_at"] = _doku_utc_timestamp()
    return result


async def query_qris_payment(order_id: int, payment_data: dict[str, Any] | None = None) -> dict[str, Any]:
    return await _query_doku_qris_payment(int(order_id), payment_data or {})


def qris_paid(payload: Any) -> bool:
    return _doku_qris_payment_is_paid(payload)
