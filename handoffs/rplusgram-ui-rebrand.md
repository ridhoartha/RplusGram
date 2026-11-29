# R+ Gram — rebrand UI/UX (fork Telegram Android)
Status: BERJALAN · Service: TMessagesProj (Android app) · Diperbarui: 2026-11-29 16:30

## Sedang dikerjakan
CI run `46244157250` (SHA `b40e4d97d`) masih `in_progress` di step 11/20
("Build debug APK"), sudah >40 menit. Workflow memakai
`concurrency: cancel-in-progress: true`, jadi **push berkas kode apa pun akan
membunuh run itu**. Push markdown aman (`paths-ignore: **/*.md`).

## Status terakhir (yang sudah terbukti)
- Fix #13 `192e37425` · #14 `f8e3d9269` · #15 `b40e4d97d` — semua `verified-in-code`
  / `measured`, **nol `observed`** (tanpa emulator). Bukti rinci ada di
  `CHANGELOG_FIXES.md`, jangan disalin ke sini.
- Fix #16 (belum di-commit): ikon peluncur. Akar ganda — `ic_launcher{,_round}.xml`
  tak punya `<foreground>`, dan `<monochrome>` menunjuk `mipmap/icon_foreground`
  (glif "T" Telegram); `LauncherIconController` 6 enum juga menunjuk
  `R.mipmap.icon_foreground_sa` ("T"). Sekarang: vector baru
  `drawable/ic_launcher_foreground.xml` (viewport 108dp, mark 62dp/inset 21 %,
  radius vertex 32.18 < safe 33), latar `icon_background_sa`, monochrome = foreground,
  enum → `R.drawable.ic_launcher_foreground`, `ic_launcher_sa.xml` standalone
  dibersihkan dari `icon_plane`.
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
1. [ ] Pantau run `46244157250`. Hijau → ubah kolom Deploy Fix #13/#14/#15 jadi
   `✅ CI GREEN <url>` (tetap `not-run` untuk perangkat), commit markdown, push.
2. [ ] Merah → baca log step 11, satu fix minimal, satu push.
3. [ ] Commit Fix #16 (kode + changelog) dalam satu commit setelah run selesai.
4. [ ] Verifikasi lanjutan sebelum deploy: pastikan `assembleAfatDebug` memang
   memakai `TMessagesProj/src/main/res` (bukan res `TMessagesProj_App`).
5. [ ] Prioritas berikutnya: varian ikon `icon_2..6_launcher.xml` (masih aset
   Telegram, hanya dipakai manifest release standalone) — nilai rendah.
6. [ ] Setelah user install APK: 7 screenshot (splash, login, chat list terang,
   chat list gelap, drawer, panel R+, komposer GCAST) → Craft Score.
7. [ ] Sisa audit aksesibilitas: TalkBack name/role/state, font scale 200 %, RTL.

## Jangan lakukan
- Jangan push kode selama `46244157250` berjalan (membatalkan build 40 menit).
- Jangan klaim skor/screenshot/ikon "sudah berubah di perangkat" tanpa emulator.
- Jangan regenerate `mipmap-*/ic_launcher*.png` (biner) — legacy PNG sudah R+,
  hanya resolusi rendah di mdpi.
- Jangan build Gradle lokal (RAM 3.9 GB, OOM).
- Jangan tulis changelog lewat shell redirection (merusak encoding).
