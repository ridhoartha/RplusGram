#!/usr/bin/env bash
# Jalankan bot RPlusGram DOKU QRIS di background (nohup) + log.
set -euo pipefail
cd "$(dirname "$0")"
LOG=./bot.log
# hentikan instance lama di port 8002
if ss -ltnp 2>/dev/null | grep -q ':8002 '; then
  pkill -f "doku_qris_bot/main.py" 2>/dev/null || true
  sleep 2
fi
# pakai setsid agar process tidak ikut mati saat shell parent selesai
setsid nohup python3 -u main.py > "$LOG" 2>&1 &
PID=$!
echo "started pid $PID -> log: $(pwd)/$LOG"
