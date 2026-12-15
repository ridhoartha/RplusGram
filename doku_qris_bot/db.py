"""SQLite storage untuk bot RplusGram DOKU QRIS (mandiri)."""
from __future__ import annotations

import json
import sqlite3
import threading
import time
from pathlib import Path
from typing import Any

_DB_PATH = Path(__file__).resolve().parent / "doku_qris_bot.db"
_lock = threading.Lock()


def _connect() -> sqlite3.Connection:
    conn = sqlite3.connect(str(_DB_PATH), check_same_thread=False, timeout=30)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode=WAL;")
    conn.execute("PRAGMA busy_timeout=30000;")
    return conn


def init_db() -> None:
    with _lock:
        conn = _connect()
        try:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS orders (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id INTEGER NOT NULL,
                    username TEXT,
                    amount TEXT NOT NULL,
                    product_name TEXT,
                    ref_code TEXT,
                    transaction_id TEXT,
                    qr_string TEXT,
                    status TEXT NOT NULL DEFAULT 'pending',
                    payment_provider TEXT DEFAULT 'doku_qris_direct',
                    payment_method TEXT DEFAULT 'qris_dynamic',
                    expires_at TEXT,
                    created_at TEXT,
                    updated_at TEXT,
                    notes TEXT
                )
                """
            )
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS payment_webhooks (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    ref_code TEXT,
                    order_id INTEGER,
                    status TEXT,
                    event_type TEXT,
                    transaction_id TEXT,
                    payload_json TEXT,
                    created_at TEXT
                )
                """
            )
            conn.commit()
        finally:
            conn.close()


def _now() -> str:
    from datetime import datetime, timezone
    return datetime.now(timezone.utc).isoformat()


def create_order(*, user_id: int, username: str, amount: str, product_name: str, payment_data: dict[str, Any]) -> int:
    notes = json.dumps({
        "amount": amount,
        "product_name": product_name,
        "qr_string": payment_data.get("qr_string", ""),
        "transaction_id": payment_data.get("transaction_id", ""),
        "ref_code": payment_data.get("ref_code", ""),
        "expires_at": payment_data.get("expires_at", ""),
    })
    with _lock:
        conn = _connect()
        try:
            cur = conn.execute(
                """
                INSERT INTO orders (
                    user_id, username, amount, product_name, ref_code, transaction_id,
                    qr_string, status, payment_provider, payment_method, expires_at,
                    created_at, updated_at, notes
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    int(user_id),
                    str(username or ""),
                    str(amount or ""),
                    str(product_name or ""),
                    str(payment_data.get("ref_code", "")),
                    str(payment_data.get("transaction_id", "")),
                    str(payment_data.get("qr_string", "")),
                    "pending",
                    str(payment_data.get("payment_provider", "doku_qris_direct")),
                    str(payment_data.get("payment_method", "qris_dynamic")),
                    str(payment_data.get("expires_at", "")),
                    _now(),
                    _now(),
                    notes,
                ),
            )
            conn.commit()
            return int(cur.lastrowid or 0)
        finally:
            conn.close()


def get_order(order_id: int) -> dict[str, Any] | None:
    with _lock:
        conn = _connect()
        try:
            row = conn.execute("SELECT * FROM orders WHERE id = ? LIMIT 1", (int(order_id),)).fetchone()
            return dict(row) if row else None
        finally:
            conn.close()


def set_order_paid(order_id: int, *, status: str = "paid", transaction_id: str = "") -> None:
    with _lock:
        conn = _connect()
        try:
            conn.execute(
                "UPDATE orders SET status = ?, updated_at = ? WHERE id = ?",
                (status, _now(), int(order_id)),
            )
            conn.commit()
        finally:
            conn.close()
    if transaction_id:
        get_order(int(order_id))


def add_webhook(*, ref_code: str, order_id: int, status: str, event_type: str, transaction_id: str, payload: Any) -> int:
    with _lock:
        conn = _connect()
        try:
            cur = conn.execute(
                """
                INSERT INTO payment_webhooks (ref_code, order_id, status, event_type, transaction_id, payload_json, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    str(ref_code or ""),
                    int(order_id),
                    str(status or ""),
                    str(event_type or ""),
                    str(transaction_id or ""),
                    json.dumps(payload or {}),
                    _now(),
                ),
            )
            conn.commit()
            return int(cur.lastrowid or 0)
        finally:
            conn.close()
