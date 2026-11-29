# R+ Gram — rebrand UI/UX (fork Telegram Android)
Status: BERJALAN · Service: TMessagesProj (Android app) · Diperbarui: 2026-11-29 16:35

## Sedang dikerjakan
Fix #16 sudah di-commit (`2d9674f0e`) dan di-push. CI run **`46247811989`**
sedang berjalan untuk SHA itu; langkah 1–5 hijau, langkah 6 "Cache native
compiler" `in_progress` saat catatan ini ditulis. ETA ~40 menit karena NDK.

Run sebelumnya `46244157250` (SHA `b40e4d97d`) **selesai hijau** — step 11
"Build debug APK" dan step 13 "Upload debug APK" `success`. Kolom Deploy Fix
#13/#14/#15 di changelog sudah diperbarui dengan URL run itu.

Workflow memakai `concurrency: cancel-in-progress: true`; `paths-ignore`
mencakup `**/*.md`, `docs/**`, `handoffs/**`, jadi commit dokumentasi tidak
membunuh build. **Push berkas kode membunuhnya.**

## Status terakhir (yang sudah terbukti)
- Fix #13 `192e37425` · #14 `f8e3d9269` · #15 `b40e4d97d` — semua `verified-in-code`
  / `measured`, **nol `observed`** (tanpa emulator). Bukti rinci ada di
  `CHANGELOG_FIXES.md`, jangan disalin ke sini.
- Fix #16 `2d9674f0e`: ikon peluncur — `<foreground>` R+ di `mipmap-anydpi-v26`,
  `<monochrome>` dan 6 enum `LauncherIconController` tidak lagi glif "T".
  Geometri: mark 62dp / inset 21 %, radius vertex 32.18 < safe 33. Rincian di changelog.
- `measured` kontras mark putih: `#6b0fc9` 8.28:1 · `#2b0364` 16.16:1 · art lama
  di titik tengah `#E2B5FB` hanya 1.72:1 (alasan latar lama dibuang).
- `measured` inset harus di viewport, bukan `dp` tetap: `AdaptiveIconImageView`
  menggambar foreground ke bounds +5dp per sisi (68dp untuk view 58dp). Item
  `62dp` di layer-list tidak menyusut → mark 91 % kanvas, menembus klip lingkaran
  (radius 38.04 vs 21). Versi viewport aman (20.26 < 21).
- `not-run` SEMUA screenshot, Craft Score, TalkBack, font scale 200 %, RTL:
  tidak ada `/dev/kvm`, `adb`, `emulator`; 2 vCPU / ~677 MB bebas.

## Keputusan penting
- Latar ikon = `icon_background_sa` (gradien polos lulus kontras), **bukan**
  `icon_background_full` (ada titik terang `#E2B5FB`).
- Ikon kirim = panah (aksi, bukan merek).
- Craft Score tidak dikarang; butuh screenshot + `critique_score.py`.
- Angka kontras/geometri selalu disertai cara ukurnya, bukan klaim "terlihat bagus".

## Langkah berikutnya
1. [x] Run `46244157250` hijau; kolom Deploy #13/#14/#15 diperbarui + push.
2. [x] Fix #16 di-commit (`2d9674f0e`) dan di-push → run `46247811989`.
3. [x] Fix #17 (8 URL `TelegramFeaturesUrl` + `SentAppCodeTitle` nl), #18
   (`markAsButton` untuk TalkBack), #19 (5 tombol teks: tinggi exact `dp(48)` →
   `WRAP_CONTENT`) **sudah diedit lokal, BELUM di-commit**. Menunggu
   `46247811989` selesai supaya push kode tidak membunuhnya (`cancel-in-progress`).
4. [ ] Pantau `46247811989`. Hijau → kolom Deploy Fix #16 jadi `✅ CI GREEN <url>`
   (tetap `not-run` untuk tampilan ikon di launcher).
5. [ ] Sesudah run itu selesai: commit #17+#18+#19 (kode + changelog + review)
   → push → run baru. Verifikasi hijau, lalu kolom Deploy ketiganya diisi.
6. [ ] Merah → baca log step 11, satu fix minimal, satu push.
7. [x] Sudah dikonfirmasi: `assembleAfatDebug` memakai
   `TMessagesProj/config/debug/AndroidManifest_SDK23.xml`, yang menunjuk
   `@mipmap/ic_launcher` + `ic_launcher_round` → Fix #16 memang target CI.
8. [ ] Prioritas berikutnya (nilai rendah): varian `icon_2..6_launcher.xml` di
   `TMessagesProj/src/main/res` masih aset Telegram, dan `icon_2/4_launcher_sa`
   masih memakai `mipmap/icon_foreground_sa` ("T"). Hanya dipakai manifest
   release standalone.
9. [ ] Setelah user install APK: 7 screenshot (splash, login, chat list terang,
   chat list gelap, drawer, panel R+, komposer GCAST) → Craft Score.
10. [ ] Sisa audit aksesibilitas: TalkBack name/role/state (role sudah di kode,
    belum di perangkat), font scale 200 %, RTL.

## Jangan lakukan
- Jangan push kode selama `46244157250` berjalan (membatalkan build 40 menit).
- Jangan klaim skor/screenshot/ikon "sudah berubah di perangkat" tanpa emulator.
- Jangan regenerate `mipmap-*/ic_launcher*.png` (biner) — legacy PNG sudah R+,
  hanya resolusi rendah di mdpi.
- Jangan build Gradle lokal (RAM 3.9 GB, OOM).
- Jangan tulis changelog lewat shell redirection (merusak encoding).
