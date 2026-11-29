# R+ Gram — rebrand UI/UX (fork Telegram Android)
Status: BERJALAN · Service: TMessagesProj (Android app) · Diperbarui: 2026-11-29 14:59

## Sedang dikerjakan
Commit `192e37425` sudah di-push ke `origin/rplusgram-dev`; CI run
`46240446812` sedang berjalan. APK belum pernah di-install di perangkat, jadi
semua bukti di bawah masih berlabel `verified-in-code` / `measured`, bukan
`observed`.

Perbaikan lanjutan (Fix #14) sudah ada di working tree dan **belum di-commit**:
akar "panel terlihat seperti geseran fullscreen" ternyata `windowIsFloating=true`
pada style `Theme.TMessages.Transparent`, sehingga scrim tidak menutupi layar.

## Status terakhir (apa yang sudah terbukti)
- `measured` (temuan baru, Fix #14): tepi kartu putih di atas scrim lama 40 %
  hanya **2.85:1**; kartu gelap `#201832` di atas latar tergelapkan cuma
  **1.15:1** — jadi kartu memang tidak terbaca "melayang". Sesudah scrim 45 %
  jadi 3.36:1, dan garis 1dp `#8256E6` memberi 3.57:1 (vs kartu) / 4.42:1
  (vs latar).
- `verified-in-code` akar masalah: `RPlusBroadcastActivity` memakai style
  `Theme.TMessages.Transparent` yang `windowIsFloating=true` → decor diukur
  wrap-content, scrim `MATCH_PARENT` hanya menutupi kotak dialog. Preseden di
  repo: `TransparentDialogNoAnimation` = `windowIsFloating=false` +
  `windowIsTranslucent=true`; Telegram sendiri memanggil
  `setLayout(MATCH_PARENT, MATCH_PARENT)` untuk kasus serupa.
- `verified-in-code` fix: style baru `Theme.TMessages.Transparent.Fullscreen`
  di `values/styles.xml` **dan** `values-v21/styles.xml`, dipakai manifest
  activity R+. Scrim jadi `SCRIM_COLOR = 0x73000000`; `applyPanelTheme()`
  menggambar stroke 1dp lewat `sheetBorderColor()` (hanya saat kartu gelap).
- `automated-pass` — commit `192e37425` terkirim: `e31d28565..192e37425`,
  working tree bersih. CI: https://github.com/ridhoartha/RplusGram/actions/runs/46240446812
  (SHA sama; status `in_progress` saat catatan ini ditulis).
- `not-run` SEMUA screenshot & Craft Score: tidak ada `/dev/kvm`, `adb`,
  `emulator`; 2 vCPU / ~677 MB bebas.
- `measured` tanda R+ dari `rplusapp.jpg`: 6 subpath, pathData 3254 char,
  bbox x 87–233 y 98.1–221.9, radius vertex maks 95.22 vs mask r=100 → margin 4.78 dp.
- `verified-in-code` splash `tg_splash_320.xml`: `<path name="mark">` di dalam
  `clip-path name="mask"`, `fillAlpha 0→1` @260 ms/180 ms; lingkaran memakai
  `@color/rplus_splash_badge`.
- `measured` splash badge: `#6A3ED6` vs halaman night `#1f2732` = 2.35:1 (gagal);
  override night `#8256E6` = 3.17:1 (lulus ambang grafis 3:1), mark putih 4.75:1.
- `verified-in-code` `notification.webp` 24/36/48/72 digambar ulang dari tanda R+
  (80 % kotak, putih, lossless WebP); konsumen `NotificationsController`,
  `RPlusBroadcastService`.
- `verified-in-code` drawer `DialogsActivity`: item R+ Broadcast memakai
  `ic_rplus_mark`, tidak lagi `outline_groups_24` yang kembar dengan "New Group".
- `measured` panel R+ mode Terang/Gelap, sebelum → sesudah: GrayText3 3.09 → 5.27 ·
  accent 4.30 (teks chip) → 5.18 · dark addButton 4.26 → 4.75 · danger 3.87
  (teks chip) → 5.07. Pasangan lain di panel sudah ≥4.5.
- `verified-in-code` mode "Sistem" (warisan tema app) sebelumnya TIDAK dijaga sama
  sekali. Temuan terbesar: `.attheme` hanya menyimpan key yang di-override, jadi
  `day`/`arctic` tanpa `HintText` = `#a8a8a8` (**2.38:1**) dan tanpa `GrayText3`
  = `#999999` (2.85:1); `night`/`darkblue` BlueText 4.37/3.99:1; dan
  `featuredStickers_addButton` di 4 dari 5 palet jatuh ke biru Telegram `#229af0`.
  Sekarang `ensureContrast()` mengangkat seperlunya dan fallback `addButton`
  dipaksa ke brand ungu. Kelima palet lulus; yang sudah lulus tidak berubah warna.
- `verified-in-code` radius sheet 18 → 28 dp (12 kartu dalam + 16 inset = 28).
- `verified-in-code` target sentuh: "Muat ulang target" 40 → 48 dp, `textButton()`
  dapat lantai `minHeight` 48 dp.
- `verified-in-code` `RPlusPanelLauncher.java` (230 baris) DIHAPUS — nol call site.

## Keputusan penting
- Ikon kirim = panah (aksi, bukan merek); sudah live di `e31d28565`.
- Notifikasi, splash, dan ikon drawer wajib menampilkan tanda **R+**.
- Warna aksen mode "Sistem" tidak boleh di-hardcode; diangkat lewat pengukuran
  kontras supaya tema pihak ketiga tidak menghasilkan teks tak terbaca.
- Craft Score tidak dikarang: skor butuh `critique_score.py` + JSON + screenshot.

## Langkah berikutnya
1. [x] Turunkan path vektor R+ dari `rplusapp.jpg`, bukti render di `/tmp`.
2. [x] Sisipkan tanda R+ ke grup `fg` `tg_splash_320.xml`.
3. [x] Gambar ulang `notification.webp` 24/36/48/72 dari tanda yang sama.
4. [x] Hapus `RPlusPanelLauncher` (dead code; entri hanya lewat drawer).
5. [x] Ukur kontras `#6A3ED6` vs teks/ikon pakai `ui_audit.py contrast`.
6. [x] Audit radius concentric + target 48 dp pada panel R+.
7. [x] Paritas terang/gelap panel R+ — semua pasangan ≥4.5.
8. [x] Tulis kritik berlabel bukti + bagian "Not verified" (`RPLUS_UI_REVIEW.md`).
9. [ ] Entri `CHANGELOG_FIXES.md` (status `PENDING verifikasi`).
10. [x] Commit `192e37425` + push. Sisa: pantau CI run `46240446812`; begitu
    hijau, ubah kolom Deploy di Fix #13 jadi `✅ CI GREEN <url>` (tetap bukan
    verifikasi perangkat) lalu perbarui file ini.
11. [ ] Belum dikerjakan: TalkBack name/role/state per kontrol, font scale 200 %,
    RTL, dan scrim panel (`0x66000000` masih hardcoded, belum diukur).
    → scrim SUDAH diukur & diganti di Fix #14; sisa: TalkBack, font scale, RTL.
12. [ ] Commit + push Fix #14 (style Fullscreen, scrim 45 %, garis tepi kartu
    gelap), lalu pastikan CI hijau dan kolom Deploy Fix #14 diperbarui.

## Jangan lakukan
- Jangan klaim skor atau screenshot tanpa emulator.
- Jangan `rm -rf`, reset DB, atau build lokal (RAM 3.9 GB, pasti OOM).
- Jangan tulis changelog lewat shell redirection (merusak encoding).
