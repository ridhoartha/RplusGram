# R+ Gram — Rapikan Broadcast, Sidebar Hybrid, dan Tampilan Khas R+

R+ Gram adalah aplikasi Android buatan sendiri yang berjalan di atas jaringan Telegram, dengan alat broadcast GCAST (ke semua grup) dan UCAST (ke semua chat pribadi).
Tahap ini membuat aplikasi terasa milik R+ Gram, bukan salinan Telegram: logo, warna, dan layar utama diganti, ditambah broadcast foto/media dan sidebar yang bisa diaktifkan.

## Untuk siapa
- Pemilik akun Telegram yang rutin menyebarkan pesan/promo ke banyak grup dan kontak sekaligus.
- Pengguna yang ingin aplikasi chat dengan gaya berbeda dari Telegram asli, tetap memakai akun Telegram yang sama.

## Fitur inti dan pengalaman

### 1. Tampilan khas R+ Gram (rebrand visual)
- Semua logo pesawat kertas Telegram yang masih terlihat diganti tanda R+: layar pembuka (intro sebelum login), layar login, kepala menu samping, halaman kosong (belum ada chat), halaman "Tentang", ikon di pengaturan, dan ikon aplikasi alternatif.
- Animasi intro Telegram (pesawat kertas berputar) diganti intro R+ sendiri: tanda R+ dan 3 slide singkat tentang GCAST, UCAST, dan jadwal.
- Tema bawaan R+ Gram (terang dan gelap) dengan warna ungu khas R+ dipasang sebagai tema default, sehingga daftar chat, tombol, bar atas, gelembung pesan, dan tombol tulis pesan langsung beda dari biru Telegram.
- Kepala menu samping didesain ulang: latar gradien ungu R+, nama dan nomor akun, label "R+ Gram".
- Teks "Telegram" yang masih tampil ke pengguna di layar-layar utama diganti "R+ Gram" (kecuali yang memang merujuk ke layanan/server Telegram, mis. pesan pemblokiran dari Telegram).

### 2. Sidebar hybrid untuk membuka panel R+
- Menu samping (drawer) selalu punya entri "R+ Broadcast".
- Tombol geser di tepi kanan daftar chat bisa dinyalakan/dimatikan oleh pengguna lewat pengaturan di panel R+ ("Tampilkan sidebar tepi kanan"). Default: menyala.
- Sidebar bisa diketuk atau digeser untuk membuka panel R+, bisa dipindah naik-turun, dan menampilkan titik status saat broadcast sedang berjalan.
- Sidebar hanya muncul di daftar chat utama, tidak menutupi isi chat.

### 3. Alur GCAST & UCAST yang lebih rapi
- Panel R+ dibuka dengan dua pilihan jelas: **GCAST** (grup & channel yang bisa diposting) dan **UCAST** (chat pribadi).
- Langkah berurutan: pilih jenis → lihat jumlah target (bisa buka daftar dan centang/hapus target tertentu) → tulis pesan → kirim sekarang atau jadwalkan.
- Saat berjalan: progres "X dari Y terkirim", target terakhir dan berikutnya, hitung mundur saat dibatasi Telegram, tombol Jeda / Lanjut / Batalkan.
- Setelah selesai: ringkasan terkirim, gagal (dengan alasan), dan dilewati.
- Blacklist, pilihan kecepatan (Cepat / Normal / Aman), dan jadwal tetap ada, dirapikan ke satu halaman pengaturan.

### 4. Broadcast foto/media
- Di penulis pesan GCAST/UCAST ada tombol lampiran: pilih foto, video, atau file dari galeri.
- Satu lampiran per broadcast, dengan teks sebagai keterangan (caption); teks saja tetap bisa.
- Media diunggah sekali, lalu dikirim ulang ke semua target tanpa mengunggah berulang.
- Pratinjau lampiran sebelum kirim, bisa dihapus/diganti.
- Broadcast terjadwal juga bisa membawa media.
- Izin galeri diminta hanya saat tombol lampiran diketuk, dengan penjelasan singkat; bila ditolak ada tombol "Buka Pengaturan".

## Alur pengguna
1. Buka aplikasi → intro R+ → login dengan akun Telegram.
2. Daftar chat bertema R+ tampil, dengan sidebar ungu di tepi kanan.
3. Geser sidebar (atau buka menu samping → "R+ Broadcast") → panel R+ muncul.
4. Pilih GCAST atau UCAST → cek target → tulis pesan, lampirkan foto bila perlu → Kirim atau Jadwalkan.
5. Pantau progres dari panel atau notifikasi; jeda/lanjut kapan saja.
6. Di pengaturan panel R+, sidebar tepi kanan bisa dimatikan; panel tetap bisa dibuka dari menu samping.

## Nuansa UI/UX
- Ungu R+ sebagai warna utama, gradien halus di kepala menu dan sidebar, sudut membulat lebih besar dari Telegram.
- Panel R+ berbentuk kartu melayang di atas daftar chat, tombol besar mudah dijangkau jempol.
- Mode terang dan gelap sama-sama dirancang, kontras teks tetap terbaca.

## Tahapan

### Fase 1 — MVP (dikerjakan sekarang)
- Rebrand visual: ganti semua logo Telegram yang terlihat, intro R+ baru, tema bawaan ungu R+ terang/gelap sebagai default, kepala menu samping baru.
- Sidebar hybrid tepi kanan yang bisa dinyalakan/dimatikan + entri drawer.
- Alur GCAST/UCAST dirapikan (pilih jenis → target → tulis → kirim/jadwal → ringkasan).
- Broadcast dengan satu foto/video/file + caption, termasuk untuk jadwal.

### Fase 2
- Beberapa foto sekaligus (album) dan pesan tersimpan sebagai template.
- Filter target per folder chat, per jumlah anggota, atau hanya grup yang aktif baru-baru ini.
- Riwayat broadcast lengkap dengan hasil per target.

### Fase 3
- Pilihan beberapa tema R+ (warna aksen berbeda) dan ikon aplikasi alternatif bergaya R+.
- Kanal resmi R+ Gram untuk tips, halaman bantuan/privasi milik R+ menggantikan tautan Telegram.
- Ekspor laporan broadcast.

## Asumsi
- Proyek tetap aplikasi Android native hasil fork Telegram (bukan dibuat ulang); APK dibangun lewat GitHub Actions yang sudah ada (±50 menit per build) setelah perubahan dikirim ke branch `rplusgram-dev`.
- Di lingkungan ini tidak ada emulator Android, jadi tampilan baru tidak bisa difoto di sini; hasil dicek oleh kamu dari APK hasil build.
- Login sudah berfungsi dan tidak diubah.
- Sidebar tepi kanan default menyala; menu samping selalu tersedia.
- Satu lampiran media per broadcast di Fase 1.
- Warna utama tetap ungu yang sudah dipakai di ikon R+ (`#6A3ED6` / gradien `#6b0fc9 → #2b0364`).
- Tautan bantuan/privasi yang masih ke telegram.org dan teks yang memang menyebut server Telegram (mis. alasan akun dibatasi) dibiarkan, karena belum ada halaman milik R+.
- Nama teknis internal (folder penyimpanan "Telegram", nama paket, dll.) tidak diubah agar media lama dan mini-app tetap jalan.
- Animasi stiker, emoji, dan fitur bawaan Telegram lainnya tidak diubah.
