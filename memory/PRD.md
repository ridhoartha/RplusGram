# R+ Gram — PRD

## Original problem statement
"github ini ada forkan dari apk telegram resmi, aku ingin membuat fork an yang dimana apkliasi bernama R+ gram buatan aku dengan fitur gcast dan ucast dengan sidebar dapatkan kamu melihat pada code github ini?"

Approved plan: "R+ Gram — Rapikan Broadcast, Sidebar Hybrid, dan Tampilan Khas R+" (see /app/plan/plan.md).

## Architecture
- Native Android fork of Telegram (Java), repo `ridhoartha/RplusGram`, branch `rplusgram-dev`.
- APK built by GitHub Actions (`.github/workflows/build-debug.yml`, ~50 min) on push.
- R+ code: `org.telegram.messenger.rplus.*` (manager, service, store, schedule, media, uploader) and `org.telegram.ui.RPlus*` (panel activity, sidebar, menu header).

## Personas
- Account owners who broadcast promos to many groups/contacts.
- Users wanting a Telegram client with R+ branding.

## Implemented
- (earlier, Nov 2026) GCAST/UCAST engine, floodwait handling, schedules, blacklist, history, alerts, R+ panel, strings/icon rebrand, purple themes.
- 2026-12-14 (commit 581e2a365):
  - Media broadcast: 1 photo/video/file + caption, uploaded once and reused per target; also for schedules.
  - Target picker (checkbox = blacklist), last-result card, settings (panel theme, sidebar toggle, speed) on panel home.
  - Right-edge hybrid sidebar on main chat list (tap/swipe open, drag to move, status dot, toggleable); menu entry kept.
  - Purple R+ header in the main menu (avatar, name, phone, R+ Gram).
  - R+ intro (4 slides: R+ Gram, GCAST, UCAST, Jadwal & Media) replacing Telegram plane animation; TOS logo replaced; light outgoing bubble purple.

## Backlog
- P1: album (multiple photos), saved templates, target filters (folder/member count/recent), full per-target history.
- P2: multiple R+ themes, R+ alt app icons (icon_2..6 still Telegram, standalone only), own help/privacy pages and tips channel, report export.
- Device QA: screenshots of intro, chat list, sidebar, menu, panel, media composer.
