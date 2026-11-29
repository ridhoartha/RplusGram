# R+ Gram — rebrand UI/UX (fork Telegram Android)
Status: BERJALAN · Service: TMessagesProj (Android app) · Diperbarui: 2026-11-29 17:50

## Sedang dikerjakan
Fix #17/#18/#19 sudah di-push (`7363e7bb3`) dan CI run **`46251945329`**
sedang di step 11 ("Build debug APK") untuk SHA itu.

**Fix #20 (belum di-commit, sengaja menunggu):** locale `ar` + `ko` masih
memakai nama merek lama karena sapuan rebrand hanya mencari huruf Latin.
Sudah diganti lokal: Arab 89 → 0, Korea 94 → 0, XML valid, placeholder utuh.
Berkas: `values-ar/strings.xml`, `values-ko/strings.xml`, plus entri Fix #20 di
changelog dan butir 14 di `RPLUS_UI_REVIEW.md`.

**Jangan push apa pun selama `46251945329` berjalan** — `cancel-in-progress`
membunuh build. `paths-ignore` tidak menyelamatkan push ini karena Fix #20
menyentuh `res/`, bukan hanya `.md`.

Run `46247811989` (SHA `2d9674f0e`, Fix #16) **hijau** 10:20Z — step 11 dan 13
`success`, artefak 108.348.246 byte. Run `46244157250` (#13/#14/#15) juga hijau.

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
4. [x] `46247811989` **hijau** 10:20Z (step 11 build + 13 upload, artefak 108 MB);
   kolom Deploy Fix #16 sudah `✅ CI GREEN`.
5. [x] #17+#18+#19 di-commit `7363e7bb3` dan di-push → run **`46251945329`**
   berjalan. Hijau → isi kolom Deploy #17/#18/#19.
6. [ ] Merah → baca log step 11, satu fix minimal, satu push.
6b. [ ] **Commit Fix #20** (`values-ar`, `values-ko`, changelog, review) sesudah
   `46251945329` selesai — jangan sebelumnya. Lalu push → tunggu run baru hijau
   → isi kolom Deploy Fix #20.
7. [ ] **RTL — akar sudah ditemukan, belum diperbaiki.** `supportsRtl="false"`
   (`AndroidManifest.xml:105`, `config/debug/AndroidManifest_SDK23.xml:36`)
   membuat `Gravity.START/END` + `setMarginStart/End` jadi kiri/kanan, jadi
   panel tak pernah bercermin. Percobaan membalik margin saja **sudah dicabut**
   (bukan perbaikan: urutan anak horizontal tetap LTR → ikon menempel ke teks).
   Butuh pembalikan urutan pandangan atau `layoutDirection` di root, dan wajib
   diuji dengan bahasa Arab. Jangan commit tanpa uji itu.
8. [x] Sudah dikonfirmasi: `assembleAfatDebug` memakai
   `TMessagesProj/config/debug/AndroidManifest_SDK23.xml`, yang menunjuk
   `@mipmap/ic_launcher` + `ic_launcher_round` → Fix #16 memang target CI.
9. [ ] Prioritas berikutnya (nilai rendah): varian `icon_2..6_launcher.xml` di
   `TMessagesProj/src/main/res` masih aset Telegram, dan `icon_2/4_launcher_sa`
   masih memakai `mipmap/icon_foreground_sa` ("T"). Hanya dipakai manifest
   release standalone.
10. [ ] Setelah user install APK: 7 screenshot (splash, login, chat list terang,
   chat list gelap, drawer, panel R+, komposer GCAST) → Craft Score.
11. [ ] Sisa audit aksesibilitas: TalkBack name/role/state (role sudah di kode,
    belum di perangkat) dan font scale 200 %.

## Jangan lakukan
- Jangan push kode selama CI berjalan (membatalkan build 40 menit).
- Jangan menyapu nama merek hanya dengan pola Latin `Telegram` — locale Arab
  dan Korea lolos begitu saja (Fix #20). Pakai pola per-aksara.
- Jangan menyunting `values-*` untuk locale yang `isRemote()`/`isUnofficial()`:
  resource itu tidak pernah dipakai, yang tampil langpack server.
- Jangan klaim skor/screenshot/ikon "sudah berubah di perangkat" tanpa emulator.
- Jangan regenerate `mipmap-*/ic_launcher*.png` (biner) — legacy PNG sudah R+,
  hanya resolusi rendah di mdpi.
- Jangan build Gradle lokal (RAM 3.9 GB, OOM).
- Jangan tulis changelog lewat shell redirection (merusak encoding).
