# RPlusGram DOKU QRIS Bot

Bot Telegram kecil yang membuat QRIS dinamis via **DOKU SNAP** (mode `doku_qris_direct`),
meniru logika QRIS di `/opt/DESIGNBOT1` tapi standalone (tidak import folder itu).

## File
- `main.py` — bot Telegram + webhook aiohttp (port 8002)
- `doku/gateway.py` — logika DOKU SNAP QRIS (signing, token, generate, query, webhook)
- `db.py` — SQLite order & webhook log
- `.env` — konfigurasi (bot token + DOKU SNAP credentials)
- `run.sh` / `stop.sh` — jalankan / hentikan

## Menjalankan
```bash
./run.sh          # background + log ke bot.log
tail -f bot.log   # pantau
./stop.sh         # hentikan
```

## Perintah bot
- `/start`, `/help` — info
- `/pay 10000` atau `/qris 10000` — buat QRIS DOKU Rp10.000
- `/check` — cek status order terakhirmu
- `/status` — status bot & config DOKU

## Catatan
- Webhook Telegram: `https://api.rensidesign.my.id/rplus/webhook`
- Webhook DOKU SNAP: `https://api.rensidesign.my.id/rplus/doku/snap/notify`
- Kunci SNAP private/public masih menunjuk ke `/opt/DESIGNBOT1/runtime/` (copy ke folder ini bila mau independen).
- Port 8001 dipakai UnuRobot, jadi bot ini pakai **8002**.
