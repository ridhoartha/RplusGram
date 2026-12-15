"""Bot Telegram RplusGram + DOKU QRIS (dinamis).

Meniru alur QRIS DOKU di /opt/DESIGNBOT1 tetapi standalone:
  /start, /help  -> info
  /pay 10000     -> buat QRIS DOKU senilai Rp10.000 (atau angka bebas)
  /qris 10000    -> alias /pay
  /check         -> cek status order terakhir user
  /status        -> status bot & DOKU config
Jalankan:  python3 main.py  (setelah set env di .env)
"""
from __future__ import annotations

import asyncio
import html
import logging
import os
import re
import signal
from io import BytesIO
from pathlib import Path

# Load .env sederhana tanpa dependensi python-dotenv
def _load_env_file(path: Path) -> None:
    if not path.exists():
        return
    for line in path.read_text(encoding="utf-8").splitlines():
        s = line.strip()
        if not s or s.startswith("#"):
            continue
        if "=" not in s:
            continue
        k, v = s.split("=", 1)
        k = k.strip()
        v = v.strip().strip('"').strip("'")
        if k and os.environ.get(k, "") == "":
            os.environ[k] = v

_load_env_file(Path(__file__).resolve().parent / ".env")

from aiohttp import web
from telegram import (
    InlineKeyboardButton,
    InlineKeyboardMarkup,
    Update,
)
from telegram.ext import (
    Application,
    CallbackQueryHandler,
    CommandHandler,
    ContextTypes,
    MessageHandler,
    filters,
)

from db import add_webhook, create_order, get_order, init_db, set_order_paid
from doku import gateway as g

logging.basicConfig(level=logging.INFO, format="%(asctime)s | %(levelname)s | %(name)s | %(message)s")
logger = logging.getLogger("rplusbot")


# ---------------------------------------------------------------------------
# helpers
# ---------------------------------------------------------------------------
def _digits_only(value: str) -> str:
    return re.sub(r"[^\d]", "", value or "")


def _format_amount(amount: str) -> str:
    return g.format_rupiah_label(amount)


async def _send_qris_photo(ctx: ContextTypes.DEFAULT_TYPE, chat_id: int, qr_string: str, caption: str, keyboard=None):
    """Kirim QRIS sebagai foto PNG (generate lokal dari QR string)."""
    try:
        png_bytes = g._qris_string_to_png_bytes(qr_string)
        await ctx.bot.send_photo(
            chat_id=chat_id,
            photo=BytesIO(png_bytes),
            caption=caption,
            parse_mode="HTML",
            reply_markup=keyboard,
        )
    except Exception as exc:
        logger.warning("QRIS photo failed, sending text fallback: %s", exc)
        await ctx.bot.send_message(
            chat_id=chat_id,
            text=f"⚠️ Gagal render QRIS. String:\n<code>{html.escape(qr_string[:2000])}</code>",
            parse_mode="HTML",
            reply_markup=keyboard,
        )


# ---------------------------------------------------------------------------
# commands
# ---------------------------------------------------------------------------

# --- keyboard builders -----------------------------------------------------
MENU_BUTTONS_PRIMARY = [
    ("💳 Bayar QRIS", "menu:pay"),
    ("🔎 Cek Status", "menu:check"),
]
MENU_BUTTONS_SECONDARY = [
    ("🩺 Info Bot", "menu:status"),
    ("📖 Bantuan", "menu:help"),
]

def _menu_keyboard() -> InlineKeyboardMarkup:
    return InlineKeyboardMarkup([
        [InlineKeyboardButton(lbl, callback_data=cb) for (lbl, cb) in MENU_BUTTONS_PRIMARY],
        [InlineKeyboardButton(lbl, callback_data=cb) for (lbl, cb) in MENU_BUTTONS_SECONDARY],
    ])

_AMOUNT_PRESETS = ["10000", "25000", "50000", "100000", "250000"]

def _preset_button(labels_amounts=None) -> InlineKeyboardMarkup:
    amounts = labels_amounts or _AMOUNT_PRESETS
    rows = []
    # Dua tombol per baris, sisa di akhir baris (lebih rapi & modern).
    for i in range(0, len(amounts), 2):
        chunk = amounts[i:i + 2]
        rows.append([InlineKeyboardButton(f"Rp{x:,}".replace(",", "."), callback_data=f"pay_amt:{x}") for x in chunk])
    rows.extend([
        [InlineKeyboardButton("✏️ Nominal Lain", callback_data="pay_custom")],
        [InlineKeyboardButton("⬅️ Kembali", callback_data="menu:home")],
    ])
    return InlineKeyboardMarkup(rows)

def _status_keyboard(order_id: int) -> InlineKeyboardMarkup:
    return InlineKeyboardMarkup([
        [InlineKeyboardButton("🔄 Cek Ulang", callback_data=f"check:{int(order_id)}")],
        [InlineKeyboardButton("💳 Bayar Lagi", callback_data="menu:pay"),
         InlineKeyboardButton("⬅️ Kembali", callback_data="menu:home")],
    ])

# --- text cards -------------------------------------------------------------
def _card_menu() -> str:
    return (
        "👋 <b>RPlusGram DOKU QRIS</b>\n\n"
        "Pilih menu di bawah untuk melanjutkan."
    )

def _card_presets() -> str:
    return (
        "💳 <b>Bayar QRIS DOKU</b>\n\n"
        "Pilih nominal di bawah, atau ketik nominal bebas di chat (mis. <code>75000</code>)."
    )

def _card_qris(amount_digits: str, ref_code: str, expires: str) -> str:
    return (
        "🧾 <b>QRIS DOKU siap</b>\n\n"
        f"Nominal : <b>{_format_amount(amount_digits)}</b>\n"
        f"Ref     : <code>{html.escape(ref_code)}</code>\n"
        f"Berlaku s.d. {html.escape(expires or '-')}\n\n"
        "Scan QRIS di atas. Setelah terbayar, status otomatis jadi <b>PAID</b>."
    )

def _card_status(order_id: int, order: dict | None) -> str:
    if not order:
        return (
            "📄 <b>Status order</b>\n\n"
            "Belum ada order. Tekan <b>💳 Bayar QRIS</b> untuk memulai."
        )
    status = str(order.get("status") or "pending")
    emoji = "✅" if status == "paid" else "⏳"
    cap = (
        "📄 <b>Status order</b>\n\n"
        f"Order   : <code>#{order_id}</code>\n"
        f"Nominal : <b>{_format_amount(str(order.get('amount') or ''))}</b>\n"
        f"Status  : {emoji} <b>{html.escape(status.upper())}</b>\n"
        f"Ref     : <code>{html.escape(str(order.get('ref_code') or ''))}</code>"
    )
    if status != "paid":
        cap += "\n\nTekan <b>🔄 Cek Ulang</b> untuk refresh."
    return cap

def _card_status_info() -> str:
    enabled = g.is_doku_qris_direct_enabled()
    cap = (
        "🩺 <b>Status bot & DOKU</b>\n\n"
        f"QRIS aktif : <b>{'YA' if enabled else 'TIDAK'}</b>\n"
        f"Merchant   : <code>{html.escape(g.DOKU_QRIS_MERCHANT_ID or '-')}</code>\n"
        f"Terminal   : <code>{html.escape(g.DOKU_QRIS_TERMINAL_ID or '-')}</code>\n"
        f"SNAP API   : <code>{html.escape(g.DOKU_SNAP_API_URL)}</code>\n"
        f"Mode       : <code>{html.escape(g.PAYMENT_MODE)}</code>"
    )
    if not enabled:
        cap += "\n\nCek .env: DOKU_QRIS_* + private key + WEBHOOK_BASE_URL."
    return cap

def _card_help() -> str:
    return (
        "📖 <b>Cara pakai</b>\n\n"
        "1. Tekan <b>💳 Bayar QRIS</b> → pilih nominal preset,\n"
        "   atau ketik nominal bebas di chat (mis. <code>75000</code>).\n"
        "2. Bot kirim foto QRIS. Scan pakai e-wallet / m-banking.\n"
        "3. Setelah terbayar, status otomatis jadi <b>PAID</b>.\n"
        "4. <b>🔎 Cek Status</b> kapan saja untuk refresh.\n\n"
        "Nominal dalam Rupiah."
    )

# --- handlers ---------------------------------------------------------------
async def _refresh_card(q, chat_id: int, order_id: int, card: str, keyboard, ctx):
    """Edit pesan callback query kalau memungkinkan, selain itu kirim baru."""
    try:
        if q.message:
            await q.message.edit_text(card, parse_mode="HTML", reply_markup=keyboard)
            return
    except Exception:
        pass
    await ctx.bot.send_message(chat_id, card, parse_mode="HTML", reply_markup=keyboard)

async def cmd_start(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    logger.info("/start from %s", update.effective_user.id if update.effective_user else "?")
    await ctx.bot.send_message(update.effective_chat.id, _card_menu(), parse_mode="HTML", reply_markup=_menu_keyboard())

async def cmd_help(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    await ctx.bot.send_message(update.effective_chat.id, _card_help(), parse_mode="HTML", reply_markup=_menu_keyboard())

async def cmd_check(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    chat_id = update.effective_chat.id
    order_id = int(chat_id)
    order = get_order(order_id)
    await ctx.bot.send_message(chat_id, _card_status(order_id, order), parse_mode="HTML", reply_markup=_status_keyboard(order_id))

async def cmd_status(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    await ctx.bot.send_message(update.effective_chat.id, _card_status_info(), parse_mode="HTML", reply_markup=_menu_keyboard())

async def _do_create_qris(chat_id: int, amount_digits: str, ctx, user_id: int, username: str):
    amount = int(amount_digits or "10000")
    if amount <= 0:
        await ctx.bot.send_message(chat_id, "Nominal tidak valid.", parse_mode="HTML")
        return
    logger.info("/pay %s from user %s chat %s", amount, user_id or "?", chat_id)
    order_id = int(chat_id)
    msg = await ctx.bot.send_message(chat_id, f"⏳ Membuat QRIS DOKU Rp{amount:,}...")
    try:
        payment_data = await g.create_qris_payment(order_id=order_id, amount=amount_digits, product_name=f"RPlusGram QRIS {amount}")
    except Exception as exc:
        logger.exception("create qris failed")
        await msg.edit_text(f"❌ Gagal membuat QRIS DOKU:\n<code>{html.escape(str(exc)[:500])}</code>", parse_mode="HTML")
        return
    try:
        oid = create_order(user_id=int(user_id or 0), username=str(username or ""),
                           amount=amount_digits, product_name=f"RPlusGram QRIS {amount}",
                           payment_data=payment_data)
    except Exception:
        oid = order_id
    ref_code = str(payment_data.get("ref_code", ""))
    expires = str(payment_data.get("expires_at", ""))
    try:
        await msg.delete()
    except Exception:
        pass
    await _send_qris_photo(ctx, chat_id, str(payment_data.get("qr_string", "")),
                           _card_qris(amount_digits, ref_code, expires), keyboard=_status_keyboard(oid))
    logger.info("created qris order %s for user %s", oid, user_id or "?")

async def cmd_pay(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    chat_id = update.effective_chat.id
    user = update.effective_user
    digits = _digits_only(" ".join(ctx.args or []))
    if digits:
        await _do_create_qris(chat_id, digits, ctx, user.id if user else 0, user.username if user else "")
        return
    await ctx.bot.send_message(chat_id, _card_presets(), parse_mode="HTML", reply_markup=_preset_button())

async def _on_message(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    """Tangani pesan teks biasa: coba ekstrak nominal dan buat QRIS."""
    text = (update.message.text or "").strip()
    if not text:
        return
    m = re.search(r"\b(\d{4,16})\b", text)
    if not m:
        await ctx.bot.send_message(
            update.effective_chat.id,
            "Nominal tidak dikenali. Gunakan tombol di bawah atau kirim angka, mis. <code>75000</code>.",
            parse_mode="HTML",
            reply_markup=_menu_keyboard(),
        )
        return
    digits = m.group(1)
    user = update.effective_user
    await _do_create_qris(
        update.effective_chat.id,
        digits,
        ctx,
        user.id if user else 0,
        user.username if user else "",
    )

async def on_callback(update: Update, ctx: ContextTypes.DEFAULT_TYPE):
    q = update.callback_query
    data = q.data or ""
    chat_id = update.effective_chat.id
    user = update.effective_user

    # ---- status refresh ----
    if data.startswith("check:"):
        order_id = int(data.split(":", 1)[1])
        order = get_order(order_id)
        card = _card_status(order_id, order)
        await _refresh_card(q, chat_id, order_id, card, _status_keyboard(order_id), ctx)
        await q.answer("Diperbarui", show_alert=False)
        return

    # ---- menu actions ----
    if data.startswith("menu:"):
        kind = data.split(":", 1)[1]
        if kind == "home":
            card = _card_menu()
            await _refresh_card(q, chat_id, 0, card, _menu_keyboard(), ctx)
            await q.answer("Kembali ke menu", show_alert=False)
        elif kind == "pay":
            await q.answer("Pilih nominal", show_alert=False)
            await ctx.bot.send_message(chat_id, _card_presets(), parse_mode="HTML", reply_markup=_preset_button())
        elif kind == "check":
            order_id = int(chat_id)
            order = get_order(order_id)
            card = _card_status(order_id, order)
            await _refresh_card(q, chat_id, order_id, card, _status_keyboard(order_id), ctx)
            await q.answer("Diperbarui", show_alert=False)
        elif kind == "status":
            card = _card_status_info()
            await _refresh_card(q, chat_id, 0, card, _menu_keyboard(), ctx)
            await q.answer("Info bot tampil", show_alert=False)
        elif kind == "help":
            card = _card_help()
            await _refresh_card(q, chat_id, 0, card, _menu_keyboard(), ctx)
            await q.answer("Bantuan", show_alert=False)
        return

    # ---- preset amount ----
    if data.startswith("pay_amt:"):
        amount = data.split(":", 1)[1]
        await q.answer(f"Membuat QRIS Rp{int(amount):,}...", show_alert=False)
        await _do_create_qris(chat_id, amount, ctx, user.id if user else 0, user.username if user else "")
        return

    # ---- custom amount prompt ----
    if data.startswith("pay_custom"):
        await q.answer("Ketik nominal bebas di chat", show_alert=False)
        await ctx.bot.send_message(
            chat_id,
            "👉 Ketik nominal Rupiah di chat ini (mis. <code>75000</code>), lalu kirim.",
            parse_mode="HTML",
        )
        return


# ---------------------------------------------------------------------------
# webhook handlers (aiohttp)
# ---------------------------------------------------------------------------
async def _telegram_webhook(request: web.Request):
    from telegram import Update as TgUpdate
    app: Application = request.app["ptb_app"]
    payload = await request.json()
    update = TgUpdate.de_json(payload, app.bot)
    if update is None:
        return web.Response(text="ignored", status=200)
    await app.update_queue.put(update)
    return web.Response(text="ok", status=200)


async def _doku_webhook(request: web.Request):
    """Webhook callback DOKU checkout (legacy)."""
    raw_body = await request.text()
    try:
        payload = await request.json()
    except Exception:
        payload = {}
    ref = g._doku_notification_ref(payload)
    status = g._doku_notification_status(payload) or "doku"
    transaction_id = g._doku_notification_transaction_id(payload)
    add_webhook(ref_code=ref, order_id=0, status=status, event_type="doku", transaction_id=transaction_id, payload=payload)
    logger.info("DOKU webhook ref=%s status=%s", ref or "-", status or "-")
    return web.Response(text="ok", status=200)


async def _doku_snap_notify(request: web.Request):
    """Webhook notifikasi DOKU SNAP QRIS (dinamis)."""
    raw_body = await request.text()
    try:
        payload = await request.json()
    except Exception:
        payload = {}

    access_token = request.headers.get("Authorization", "")
    if access_token.lower().startswith("bearer "):
        access_token = access_token.split(None, 1)[1].strip()
    timestamp = request.headers.get("X-TIMESTAMP", "")
    signature = request.headers.get("X-SIGNATURE", "")

    sig_ok = g._doku_snap_notification_signature_valid(
        method="POST",
        path=g.DOKU_SNAP_NOTIFY_PATH,
        access_token=access_token,
        raw_body=raw_body,
        timestamp=timestamp,
        signature=signature,
    )
    if not sig_ok and g.DOKU_STRICT_WEBHOOK:
        logger.warning("SNAP notify rejected: signature mismatch")
        return web.json_response(g._doku_snap_invalid_merchant_token_response("Unauthorized.Invalid Signature"), status=401)

    ref = g._doku_notification_ref(payload)
    status = g._doku_notification_status(payload) or "doku_qris_direct"
    transaction_id = g._doku_notification_transaction_id(payload)
    paid_event = g._doku_qris_payment_is_paid(payload)

    logger.info("SNAP notify ref=%s status=%s paid=%s sig=%s", ref or "-", status or "-", paid_event, "ok" if sig_ok else "MISSING")
    add_webhook(ref_code=ref, order_id=0, status=status, event_type="doku_qris_direct", transaction_id=transaction_id, payload=payload)

    if paid_event:
        # cari order berdasarkan ref_code
        from db import get_order
        # ref_code format RPL<order_id>
        m = re.match(r"RPL(\d+)", str(ref or ""))
        if m:
            oid = int(m.group(1))
            order = get_order(oid)
            if order and str(order.get("status") or "pending") != "paid":
                set_order_paid(oid, status="paid", transaction_id=transaction_id)
                logger.info("order %s marked paid via SNAP notify", oid)
                # kirim notifikasi ke user
                asyncio.create_task(_notify_user_paid(oid, order))
    return web.Response(text="ok", status=200)


async def _notify_user_paid(order_id: int, order: dict):
    try:
        app = _get_ptb_app()
        if not app or app.bot is None:
            return
        user_id = int(order.get("user_id") or 0)
        if not user_id:
            return
        cap = (
            "✅ <b>Pembayaran diterima</b>\n\n"
            f"Order   : <code>#{order_id}</code>\n"
            f"Nominal : <b>{g.format_rupiah_label(str(order.get('amount') or ''))}</b>\n"
            "Status    : <b>PAID</b>"
        )
        await app.bot.send_message(chat_id=user_id, text=cap, parse_mode="HTML",
                                   reply_markup=_status_keyboard(order_id))
    except Exception:
        logger.exception("notify paid failed")


_app_ref = {"ptb": None}


def _get_ptb_app() -> Application | None:
    return _app_ref.get("ptb")


def _healthcheck(request: web.Request):
    return web.json_response({"ok": True, "service": "rplusgram-doku-qr"})


# ---------------------------------------------------------------------------
# service
# ---------------------------------------------------------------------------
def build_telegram_app() -> Application:
    application = Application.builder().token(g.BOT_TOKEN).build()
    application.add_handler(CommandHandler("start", cmd_start))
    application.add_handler(CommandHandler(["pay"], cmd_pay))
    application.add_handler(CommandHandler(["qris"], cmd_pay))
    application.add_handler(CommandHandler("check", cmd_check))
    application.add_handler(CommandHandler("status", cmd_status))
    application.add_handler(CommandHandler("help", cmd_help))
    application.add_handler(CallbackQueryHandler(on_callback))
    application.add_handler(MessageHandler(filters.TEXT & ~filters.COMMAND, _on_message))
    return application


async def run_service():
    logger.info("Initializing DB...")
    init_db()
    logger.info(
        "Starting RPlusGram DOKU QRIS bot in WEBHOOK mode on %s:%s%s",
        g.WEBHOOK_HOST, g.WEBHOOK_PORT, g.WEBHOOK_PATH,
    )
    ptb_app = build_telegram_app()
    _app_ref["ptb"] = ptb_app
    http_app = web.Application(client_max_size=4 * 1024 * 1024)
    http_app["ptb_app"] = ptb_app
    http_app.add_routes([
        web.post(g.WEBHOOK_PATH, _telegram_webhook),
        web.post(g.DOKU_WEBHOOK_PATH, _doku_webhook),
        web.post(g.DOKU_SNAP_MERCHANT_TOKEN_PATH, _doku_snap_token_route),
        web.post(g.DOKU_SNAP_NOTIFY_PATH, _doku_snap_notify),
        web.get("/healthz", _healthcheck),
    ])

    runner = web.AppRunner(http_app)
    stop_event = asyncio.Event()
    loop = asyncio.get_running_loop()
    for sig in (signal.SIGINT, signal.SIGTERM):
        try:
            loop.add_signal_handler(sig, stop_event.set)
        except NotImplementedError:
            pass

    webhook_url = f"{g.WEBHOOK_BASE_URL.rstrip('/')}{g.WEBHOOK_PATH}"
    try:
        # Retry init: Telegram API kadang ConnectTimeout/TimedOut transien.
        last_err = None
        for attempt in range(1, 6):
            try:
                await ptb_app.initialize()
                last_err = None
                break
            except Exception as exc:
                last_err = exc
                logger.warning("bot init attempt %s failed: %s", attempt, exc)
                await ptb_app.shutdown()
                await asyncio.sleep(min(5, attempt * 2))
        if last_err is not None:
            logger.error("bot init gagal setelah 5 percobaan: %s", last_err)
            raise last_err
        await ptb_app.start()
        await ptb_app.bot.set_webhook(
            url=webhook_url,
            allowed_updates=["message", "callback_query"],
            drop_pending_updates=False,
            secret_token=g.WEBHOOK_SECRET_TOKEN or None,
        )
        logger.info("Webhook set to %s", webhook_url)
        await runner.setup()
        site = web.TCPSite(runner, g.WEBHOOK_HOST, g.WEBHOOK_PORT)
        await site.start()
        logger.info(
            "HTTP server ready: Telegram=%s DOKU=%s DOKU-SNAP=%s",
            g.WEBHOOK_PATH, g.DOKU_WEBHOOK_PATH, g.DOKU_SNAP_NOTIFY_PATH,
        )
        await stop_event.wait()
    finally:
        try:
            await runner.cleanup()
        except Exception:
            pass
        try:
            await ptb_app.stop()
        except Exception:
            pass
        try:
            await ptb_app.shutdown()
        except Exception:
            pass


async def _doku_snap_token_route(request: web.Request):
    """Endpoint untuk DOKU SNAP mendapatkan merchant token (H2H)."""
    incoming_signature = request.headers.get("X-SIGNATURE", "")
    timestamp = request.headers.get("X-TIMESTAMP", "")
    public_key_text = g._doku_snap_public_key_text()
    token_payload = g._doku_snap_issue_merchant_token()
    # Validasi signature asimetris dari DOKU (public key DOKU)
    if incoming_signature and timestamp and public_key_text:
        string_to_sign = f"{g.DOKU_QRIS_CLIENT_ID}|{timestamp}"
        if not g._doku_snap_verify_asymmetric_signature(string_to_sign, incoming_signature, public_key_text):
            logger.warning("SNAP token request signature mismatch")
            return web.json_response(g._doku_snap_invalid_merchant_token_response(), status=401)
    elif g.DOKU_STRICT_WEBHOOK and public_key_text:
        return web.json_response(g._doku_snap_invalid_merchant_token_response(), status=401)
    else:
        logger.warning("SNAP token request missing signature/public key")
    return web.json_response(token_payload)


def main():
    asyncio.run(run_service())


if __name__ == "__main__":
    main()
