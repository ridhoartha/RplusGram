#!/usr/bin/env bash
# Hentikan bot RPlusGram DOKU QRIS
pkill -f "doku_qris_bot/main.py" 2>/dev/null && echo "stopped" || echo "not running"
