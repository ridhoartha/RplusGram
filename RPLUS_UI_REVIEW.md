# R+ Gram — Kritik Visual & Rebrand

Tanggal: 2026-11-29 · Branch: `rplusgram-dev` · Basis: `e31d28565`

## Ringkasan

Rebranding **R+ Gram** saat ini berada di tahap **"belum bisa dinilai secara
visual"**. Tidak ada satu pun screenshot layar aplikasi yang berjalan, karena
machine ini tidak punya `/dev/kvm`, `adb`, maupun `emulator` (2 vCPU, ~677 MB
bebas). Karena itu **Craft Score tidak diterbitkan** — memberi skor tanpa melihat
piksel akan melanggar aturan skill `android-premium-craft`.

Yang bisa dibuktikan dan sudah dikerjakan: identitas merek (splash, ikon
notifikasi, ikon drawer) sekarang benar-benar memakai tanda **R+**, bukan pesawat
kertas Telegram; dan angka kontras panel R+ sudah diukur, bukan dikira-kira.

## Kosakata bukti

| Label | Arti di dokumen ini |
|---|---|
| `measured` | Angka keluar dari alat hitung (kontras, bbox, radius) |
| `verified-in-code` | Terbukti di sumber: parser XML/Java membaca bentuk yang diklaim |
| `observed` | Dilihat langsung pada screenshot perangkat |
| `automated-pass` | Lolos pemeriksaan otomatis (mis. CI) |
| `not-run` | Tidak dijalankan — tidak diklaim apa pun |

## Yang terverifikasi

### 1. Splash sekarang menggambar tanda R+ (`verified-in-code`, `measured`)

Sebelumnya grup `fg` di `tg_splash_320.xml` hanya berisi `<clip-path name="mask">`
tanpa satu pun `<path>` — hasilnya lingkaran ungu kosong. Sekarang ada
`<path name="mark">` **di dalam** mask tersebut.

- Bentuk: 6 subpath, 3254 karakter pathData, diturunkan dari `rplusapp.jpg`.
- `measured` bbox x 87.00–233.00, y 98.10–221.90; radius vertex maksimum
  **95.22** terhadap mask r=100 → **margin 4.78 dp**, tidak terpotong.
- Animasi: `fillAlpha 0→1`, `startOffset 260 ms`, `duration 180 ms`,
  `decelerate_quad`. Badge penuh pada 300 ms, jadi huruf tidak pernah muncul
  di atas lingkaran yang masih transparan.
- Bukti render (bukan screenshot perangkat): `/tmp/verify_splash_light.png`,
  `/tmp/verify_splash_dark.png` — bentuk R benar dan utuh di kedua mode.

### 2. Kontras splash di mode gelap (`measured`)

| Pasangan | Rasio | Ambang | Hasil |
|---|---|---|---|
| `#6A3ED6` badge vs halaman night `#1f2732` | 2.35:1 | 3:1 (grafis) | **gagal** |
| `#8256E6` badge vs `#1f2732` (override night) | 3.17:1 | 3:1 | lulus |
| Mark putih vs `#8256E6` | 4.75:1 | 4.5:1 (teks) | lulus |
| Mark putih vs `#6A3ED6` (mode terang) | 6.42:1 | 4.5:1 | lulus |

Warna badge dipindah dari hardcode ke `@color/rplus_splash_badge` dengan
override `values-night`. Halaman night-nya sendiri sudah dipastikan `#1f2732`
dari `values-night/styles.xml`.

### 3. Ikon notifikasi (`verified-in-code`, `measured`)

`notification.webp` lama masih **pesawat kertas** (dilihat 8× di
`/tmp/cur_notif_8x.png`). Digambar ulang dari geometri tanda R+ yang sama pada
24/36/48/72 px (mdpi→xxhdpi), isi 80 % kotak, putih di atas transparan,
lossless WebP. Alpha bbox mdpi `(0,1,24,23)`. Perbandingan 1:1 pada 24 px:
`/tmp/notif/compare_24px.png` (kiri pesawat lama, kanan tanda R+).

### 4. Ikon drawer tidak lagi kembar (`verified-in-code`)

Item "R+ Broadcast" di `DialogsActivity` meminjam `outline_groups_24` —
byte-identik dengan item "New Group" tepat di atasnya. Sekarang memakai
`ic_rplus_mark` (vektor 24 dp, geometri sama, `fillType="nonZero"`, hanya
perintah `M`/`L`/`Z` — tidak ada minus yang bisa dibaca sebagai tanda hubung).

### 5. Kontras panel R+ (`measured`)

Mode **Terang** dan **Gelap** punya palet sendiri di `RPlusBroadcastActivity`.
Yang gagal dan sudah diperbaiki:

| Token | Sebelum | Sesudah |
|---|---|---|
| `GrayText3` / `HintText` terang (placeholder komposer, handle geser) | `#9a8cb5` = 3.09:1 | `#756491` = 5.27:1 |
| `accent` terang sebagai teks chip di tint 14 % | `#7a4fe0` = 4.30:1 | `#6a3ed6` = 5.18:1 |
| `addButton` gelap untuk label putih tombol utama | `#8a5cf5` = 4.26:1 | `#8256e6` = 4.75:1 |
| `text_RedRegular` terang sebagai teks chip | `#d92d43` = 3.87:1 | `#b81f33` = 5.07:1 |

Pasangan lain yang diukur dan sudah lulus: accent gelap `#b195ff` 6.96:1 di
kartu, GrayText3 gelap `#8d7da6` 4.54:1, accent terang `#6a3ed6` 6.42:1 di
kartu putih, danger gelap `#ff7b8a` 6.83:1.

### 6. Celah di mode "Sistem" — yang terbesar (`verified-in-code`, `measured`)

Mode panel default adalah **Sistem**, yang mewarisi warna tema aplikasi
(`.attheme`) apa adanya. Akarnya: sebuah `.attheme` hanya menyimpan key yang
di-override, sehingga key yang tidak ada **kembali ke default `ThemeColors`** —
dan beberapa default itu gagal di palet yang dikirim repo ini:

| Palet | Key | Nilai efektif | Rasio | Sumber nilai |
|---|---|---|---|---|
| `day` | `windowBackgroundWhiteHintText` | `#a8a8a8` | **2.38:1** | tidak ada di `.attheme` |
| `day` | `windowBackgroundWhiteGrayText3` | `#999999` | **2.85:1** | tidak ada di `.attheme` |
| `arctic` | sama seperti `day` | `#a8a8a8` / `#999999` | 2.38 / 2.85 | tidak ada |
| `bluebubbles` | `windowBackgroundWhiteGrayText3` | `#8c8f91` | 3.25:1 | ada, tetap gagal |
| `night` | `windowBackgroundWhiteBlueText` | `#8b64ef` | 4.37:1 | ada, gagal |
| `darkblue` | `windowBackgroundWhiteBlueText` | `#8b64ef` | 3.99:1 | ada, gagal |
| `night` | `windowBackgroundWhiteHintText` | `#7d7d7d` | 4.31:1 | ada, gagal |

Selain itu `featuredStickers_addButton` **tidak di-override** oleh `night`,
`darkblue`, `arctic`, maupun `bluebubbles` — nilainya jatuh ke Telegram blue
`#229af0`. Kalau dibiarkan, tombol utama R+ berwarna biru Telegram di empat dari
lima palet, dan teks putih di atasnya hanya 3.02:1.

Perbaikannya bukan hardcode pengganti: `ensureContrast()` mengukur warna yang
benar-benar dikembalikan tema, lalu mengangkatnya searah putih/hitam **hanya
sejauh perlu**. Untuk aksen, empat permukaan diperiksa (kartu, tint chip 14 %
milik aksen itu sendiri, tray 16 % avatar huruf, tray 12 % ikon tonal); untuk
teks sekunder cukup kartu; untuk `GrayIcon` ambangnya 3:1 karena grafis.
Hasil terukur pada kelima palet:

| Palet | GrayText3 | Hint | BlueText | addButton |
|---|---|---|---|---|
| `day` | 2.85 → 4.54 | 2.38 → 4.54 | 7.57 tetap | sudah ungu |
| `arctic` | 2.85 → 4.54 | 2.38 → 4.54 | 7.22 tetap | fallback → ungu |
| `bluebubbles` | 3.25 → 4.51 | 2.38 → 4.54 | 10.15 tetap | fallback → ungu |
| `night` | 4.87 tetap | 4.31 → 4.55 | 4.37 → 5.68 | fallback → ungu |
| `darkblue` | 4.65 tetap | 4.65 tetap | 3.99 → 5.68 | fallback → ungu |

Palet yang sudah lulus mempertahankan hue mereknya persis; tidak ada perubahan
warna yang tidak perlu.

### 7. Label tombol utama dipilih dengan pengukuran (`verified-in-code`)

Kode lama memakai `!AndroidUtilities.isDarkColor(buttonColor)`. Ambang
"perceived brightness" itu memilih teks gelap jauh sebelum teks gelap benar-benar
lolos: `#111827` di atas `#8a5cf5` hanya **4.16:1**. Sekarang dibandingkan
langsung `contrastRatio` putih vs `#111827` dan dipilih yang lebih tinggi.

### 8. Radius koncentris (`verified-in-code`)

Sheet R+ memakai `dp(18)` dengan isi ber-inset `dp(16)`, sedangkan kartu di dalam
`newCard()` memakai `dp(12)`. Selisihnya 18 − 16 = 2 dp, bukan 12 — sudut dalam
terlihat "nyempil". Sheet dinaikkan ke **28 dp** sehingga 28 − 16 = 12 tepat
sama dengan kartu dalam. Nilainya jadi konstan `SHEET_CORNER_RADIUS` dan dipakai
juga oleh `applyPanelTheme()`.

### 9. Target sentuh (`verified-in-code`)

- Tombol "Muat ulang target": tinggi `dp(40)` → `dp(48)`.
- `textButton()` sebelumnya tanpa tinggi minimum sama sekali; beberapa pemanggil
  memakai `WRAP_CONTENT`. Ditambah lantai `minHeight`/`minimumHeight` 48 dp
  sehingga semua tombol teks (Jeda, Batalkan, Hapus, "Muat ulang target") sah.

### 10. Dead code (`verified-in-code`)

`RPlusPanelLauncher.java` (230 baris, FAB mengambang) **tidak punya call site**:
`rg -l --hidden -g '!.git'` mengembalikan hanya file itu sendiri plus dua
dokumen. Entry point R+ hanya dari drawer. File dihapus; `RPLUS_UI_QA.md` yang
masih menyebut "tab sidebar tepi kanan" dan "badge di FAB" diperbarui.

### 11. Tautan "Fitur" berfungsi lagi (`measured`, `verified-in-code`)

Penggantian massal "Telegram" → "R+ Gram" merusak delapan nilai
`TelegramFeaturesUrl` menjadi `t.me/R+ GramTips*`. Username Telegram tidak boleh
mengandung spasi atau `+`.

- `measured`: `https://t.me/R+%20GramTips` → **302 ke `//telegram.org/`**, jadi
  menu "Fitur" mendarat di halaman depan Telegram, bukan kanal tips.
- Kedelapan handle upstream (`TelegramTips`, `…TipsDE`, `…TipsES`, `…TipsIT`,
  `…TipsKo`, `…TipsBR`, `…TipsAR/128`) → **200** dengan `og:title` nyata.
- `@RPlusGramTips` sengaja **tidak** dipakai: 200 tetapi `og:description` kosong,
  pola yang sama dengan handle tak terpakai — kanal milik pemilik aplikasi belum
  dikonfirmasi, jadi tidak ditebak.

### 12. Peran TalkBack untuk baris panel (`verified-in-code`)

Baris "Tema", "Jeda antar-chat", "Bersihkan semua", dan baris blacklist adalah
`LinearLayout` dengan `setOnClickListener`, jadi pembaca layar menyebutnya teks
statis. Helper `markAsButton()` menaikkan node ke `android.widget.Button`, mengisi
`contentDescription` gabungan, dan menyembunyikan keturunan agar tidak dibaca dua
kali. Lima titik panggilan. Pengumuman sebenarnya di TalkBack **`not-run`**.

### 13. Label tombol tidak terpotong pada font 200 % (`verified-in-code`)

Lima tombol teks ("Lanjutkan", "Batalkan", "Hapus", "Muat ulang target", dan
"Batalkan" jadwal) dipasang dengan tinggi exact `dp(48)`. Tinggi exact
**membatalkan** `setMinHeight(48dp)`, jadi saat font diperbesar ke 28sp teksnya
melebihi kotak dan terpotong. Kelimanya diubah ke `WRAP_CONTENT`; target sentuh
tetap 48dp karena lantai di `textButton()`/`primaryButton()` masih berlaku.
**Tampilan pada font scale 200 % di perangkat tetap `not-run`.**

### 14. Locale Arab & Korea: nama merek lama tersapu bersih (`verified-in-code`)

Fix #20. Sapuan rebrand sebelumnya hanya mencari huruf Latin `Telegram`, jadi
dua bahasa **bawaan** (`builtIn = true`, `pathToFile = null` di
`LocaleController.loadLanguages()`) masih menampilkan nama lama:

| Locale | Sebelum | Sesudah | Bukti |
|---|---|---|---|
| `ar` | 89 kemunculan `تيليجرام` / `تليجرام` di 77 string | **0** | parse XML, placeholder 396→396 |
| `ko` | 94 kemunculan `텔레그램` di 83 string | **0** | parse XML, placeholder 375→375 |

Tiga string Arab berimbuhan `لتيليجرام` ditulis ulang per-kunci (`إلى R+ Gram`),
sisa yang sama memakai `لـ R+ Gram` supaya tidak lahir "لR+ Gram". Partikel
Korea tetap sah karena "Gram" berakhiran konsonan ㅁ.

Pembanding silang: 76/77 kunci Arab dan 77/83 kunci Korea punya padanan Inggris
yang **sudah** berbunyi "R+ Gram", dan tidak ada kunci yang versi Inggrisnya
masih "Telegram" — jadi tidak ada rujukan ke layanan Telegram asli yang ikut
tertimpa. Yang sengaja dibiarkan: nama atribut `TelegramFeaturesUrl` dan URL
`t.me/TelegramTips*`.

**Render di perangkat dan bidi (Latin di tengah kalimat Arab) tetap `not-run`.**

## Belum terverifikasi (`not-run`) — ini yang belum boleh diklaim

1. **Semua screenshot layar aplikasi** untuk tujuh layar yang diminta
   (splash, login, chat list terang, chat list gelap, drawer, panel R+, komposer
   GCAST). Tidak ada perangkat.
2. **Craft Score 0–100.** Tidak diterbitkan. Skor butuh `critique_score.py`
   dengan screenshot sebagai masukan; tanpa itu angkanya karangan.
3. **Kompilasi.** Tidak dijalankan lokal (RAM ~677 MB bebas). Build CI untuk
   `b40e4d97d` **hijau** ([run 46244157250](https://github.com/ridhoartha/RplusGram/actions/runs/46244157250),
   step "Build debug APK" + upload APK `success`), jadi kode ini terbukti
   **compile**, bukan terbukti tampil. Menjalankan APK-nya di perangkat `not-run`.
4. **Scrim panel.** Sudah diukur dan diganti di Fix #14: `0x66000000` (40 %,
   2.85:1 — gagal) → `0x73000000` (45 %, 3.36:1), plus garis kartu `#8256E6`.
   Angka itu dari perhitungan kontras, bukan dari piksel layar.
5. **Ikon peluncur.** Fix #16 memasang `<foreground>` R+ 62dp di dalam safe
   circle r 33dp dan mengganti glif "T" pada `<monochrome>` serta keenam varian
   picker. Diverifikasi lewat parse XML + geometri + render vektor. Ikon
   sebenarnya di launcher, themed icon Android 13+, dan label TalkBack-nya
   `not-run`.
6. **TalkBack** name/role/state per kontrol: role tombol untuk baris panel sudah
   ada di kode (butir 12), `contentDescription` ada untuk tombol ikon, tetapi
   belum pernah dijalankan dengan TalkBack di perangkat.
7. **Font scale 200 %**: akar masalah pemotongan label sudah diperbaiki di kode
   (butir 13) dan bisa diperiksa dengan `rg "dp\(48\)"`, tetapi hasil render-nya
   belum dilihat.
8. **RTL**: belum dijalankan, dan audit kode menemukan sebabnya —
   `AndroidManifest.xml` mengunci `supportsRtl="false"`, sehingga
   `Gravity.START/END` serta `setMarginStart/End` di panel R+ diresolusi sebagai
   kiri/kanan dan tata letak tidak pernah bercermin. Pembalikan margin saja
   **bukan** perbaikan: urutan anak di `LinearLayout` horizontal tetap
   kiri-ke-kanan, jadi ikon akan menempel ke teks tanpa jarak. Perbaikan yang
   benar butuh membalik urutan pandangan atau memakai `layoutDirection` di root —
   keduanya harus diuji dengan bahasa Arab lebih dulu.
9. **Perilaku drag, animasi, dan responsivitas** panel: belum diamati.
10. **Login flow**: bergantung pada `RPLUS_API_ID`/`RPLUS_API_HASH` (lihat
   `RPLUS_LOGIN_SETUP.md`); belum diuji di perangkat.
11. **Tampilan locale Arab & Korea.** Teksnya sudah benar di sumber (butir 14),
   tetapi bagaimana Latin "R+ Gram" mengalir di tengah kalimat Arab (bidi) dan
   bagaimana partikel Korea terbaca belum dilihat.

## Langkah yang belum dikerjakan

- TalkBack pass (verifikasi butir 12 di perangkat) dan font scale 200 % / RTL
  untuk panel R+.
- Render locale Arab & Korea di perangkat (butir 14): bidi Latin di dalam
  kalimat Arab dan partikel Korea.
- Konfirmasi ke pemilik aplikasi: apakah ada kanal tips/merek R+ sendiri untuk
  menggantikan tautan `TelegramTips*` (butir 11).
- Konfirmasi ke pemilik aplikasi: tiga teks yang sudah berbunyi "R+ Gram" masih
  menautkan dokumentasi milik Telegram — `telegram.org/privacy` (butir
  `SponsoredMessageInfo2Description1`), `telegram.org/faq` (`AskAQuestionInfo`)
  dan `getdesktop.telegram.org` (`AuthAnotherClientInfo1`). Ketiganya masih
  `measured` HTTP 200, jadi tautannya hidup; hanya belum ada halaman pengganti
  milik R+ Gram. Mengganti ke halaman kosong akan lebih buruk daripada
  membiarkannya.
- Periksa ikon R+ di launcher sungguhan: bentuk adaptif (lingkaran, squircle,
  kotak), themed icon Android 13+, dan label TalkBack ikon.
- Varian `icon_2..6_launcher.xml` masih memakai aset Telegram; hanya dipakai
  manifest release standalone, jadi belum jadi prioritas.
- Jalankan APK hasil CI di perangkat, ambil tujuh screenshot, lalu baru terbitkan
  Craft Score dengan bukti.
