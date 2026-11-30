# R+ Gram — rebrand UI/UX (fork Telegram Android)
Status: BERJALAN · Service: TMessagesProj (Android app) · Diperbarui: 2026-11-29 19:12

## Sedang dikerjakan
Run **`46251945329`** (`7363e7bb3`, Fix #17/#18/#19) **HIJAU** 11:11Z: step 11
build + 13 upload `success`, artefak 108.349.827 byte, durasi 49,1 menit.
Kolom Deploy #17/#18/#19 sudah diisi URL run itu.

Fix #20 di-commit `0ef25c57e`, di-push 11:13Z, run **`46256190329`**
**HIJAU** 12:10Z — step 11 + 13 `success`, artefak 108.349.809 byte, durasi
55,6 menit. Kolom Deploy Fix #20 sudah `✅ CI GREEN`.

Catatan `paths-ignore`: run dibatalkan hanya bila **semua** berkas cocok
pola `**/*.md`/`handoffs/**`; bila satu saja (`res/*.xml`) tidak cocok,
build tetap jalan. Dua `strings.xml` di Fix #20 memicu run.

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
   `WRAP_CONTENT`) di-commit `7363e7bb3`, run `46251945329` **hijau** 11:11Z.
4. [x] `46247811989` **hijau** 10:20Z (step 11 build + 13 upload, artefak 108 MB);
   kolom Deploy Fix #16 sudah `✅ CI GREEN`.
5. [x] #17+#18+#19 hijau; kolom Deploy ketiganya sudah `✅ CI GREEN`.
6. [ ] Merah → baca log step 11, satu fix minimal, satu push.
6b. [ ] Fix #20 di-commit `0ef25c57e`, di-push, run `46256190329` berjalan.
   Pendek: pantau → hijau = isi kolom Deploy Fix #20 (`✅ CI GREEN <url>`,
   tampilan perangkat tetap `not-run`); merah = baca log step 11.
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

## Temuan yang SENGAJA tidak diubah (jangan "perbaiki" tanpa konfirmasi)
- `TelegramFeaturesUrl` (8 nilai) → `t.me/TelegramTips*`. Handle `@RPlusGramTips`
  ada tapi kosong; menunggu pemilik memutuskan apakah punya kanal sendiri.
- `LoginActivity.java:1291/1294` — email bantuan berbunyi "But Telegram says
  it's banned" dan dikirim ke `recover@telegram.org` / `login@stel.com`.
  Pembatasan memang datang dari server Telegram; mengganti jadi "R+ Gram"
  akan menyesatkan staf support.
- `values/strings.xml`: `SponsoredMessageInfo2Description1`,
  `AskAQuestionInfo`, `AuthAnotherClientInfo1` sudah berbunyi "R+ Gram" tetapi
  tautannya ke `telegram.org/privacy`, `telegram.org/faq`,
  `getdesktop.telegram.org` (ketiganya `measured` 200). Belum ada halaman
  pengganti milik R+; butuh keputusan pemilik.
- 63 string Java lain ("Telegram"/"텔레그램") hampir semua token teknis —
  `TelegramWebviewProxy`, user-agent, folder `Telegram/` di storage,
  `TelegramConnectionService`. Mengubahnya memutus integrasi mini-app dan
  membuat media lama tidak ditemukan.
- Jangan klaim skor/screenshot/ikon "sudah berubah di perangkat" tanpa emulator.
- Jangan regenerate `mipmap-*/ic_launcher*.png` (biner) — legacy PNG sudah R+,
  hanya resolusi rendah di mdpi.
- Jangan build Gradle lokal (RAM 3.9 GB, OOM).
- Jangan tulis changelog lewat shell redirection (merusak encoding).
