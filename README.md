# Ril: aplikasi kiosk tablet toko

Satu aplikasi untuk semua tablet toko. Tiap tablet diatur (menu pemilik › *Mode tablet*) jadi
**Kasir & Gudang**, **Kasir saja**, atau **Gudang saja**. Kalau keduanya, bilah atas berisi tab
*Kasir | Gudang* dan karyawan bisa pindah sendiri tanpa PIN pemilik.
Ril jadi layar utama dan satu-satunya aplikasi yang bisa dibuka (selain Tailscale).

**Gudang selalu minta PIN.** Setiap kali pindah ke Gudang (dan saat aplikasi dibuka), sesi gudang
sebelumnya ditutup, jadi orang yang meminjam tablet tidak bisa memakai akun karyawan lain.
Tombol kembali tidak mundur ke halaman masuk atau ke mode lain.

Tablet dua mode butuh akses Tailscale ke kasir (port 443) **dan** gudang (port 8443), dan
tabletnya didaftarkan di master sebagai tablet kasir dan perangkat gudang.

Sebagai *device owner*, Ril mematikan: transfer file USB, opsi pengembang/USB debugging,
pasang APK dari luar, reset pabrik, safe mode, kartu SD, tambah pengguna. Tailscale dipaksa
selalu menyala. Aplikasi lain bisa disembunyikan (tidak jalan sama sekali) dari menu pemilik.

**Menu pemilik:** ketuk pojok kanan atas layar 5 kali dalam 3 detik, lalu masukkan PIN pemilik.
Isinya: muat ulang, Wi-Fi, buka Tailscale, mode tablet, **printer** (cari otomatis / isi manual /
halaman uji), **warna tablet** (8 pilihan), **layar mati** (1/2/5/10 menit atau selalu nyala,
tetap nyala saat dicas), ubah alamat, sembunyikan aplikasi, ganti PIN, status, **tes sambungan**,
mode perawatan (buka kunci sementara), dan lepas Ril.

**Tes sambungan (11 Des 2026):** menu pemilik › *Tes sambungan*, atau tombol **Cek sambungan** di
layar "Tidak tersambung ke server toko" (tanpa PIN). Ril memeriksa dari dirinya sendiri: jaringan
tablet dan jaringan yang dipakai Ril, cari nama server, sambung ke server, jawaban server
(`/api/health/` untuk kasir), dan printer. Hasilnya satu kesimpulan biasa, misalnya "Tailscale
tersambung, tetapi Ril TIDAK lewat Tailscale" (Ril dikecualikan di split tunneling) atau "jaringan
untuk Ril diblokir" (izin data Samsung). Foto layarnya kalau perlu dikirim ke pemilik.
Tahap terakhir membuka server lewat **mesin halaman (WebView)** Ril sendiri, karena bisa saja jalur
Android baik tetapi mesin halaman masih menyimpan keadaan jaringan lama (12 Des 2026: Ril menyala
sebelum Tailscale). Layar "Tidak tersambung" sekarang juga menampilkan kode error mesin halaman.

**Jalur ke printer (12 Des 2026):** Ril mencoba soket yang diikat ke Wi-Fi dulu, lalu jalur biasa
kalau gagal; yang berhasil dipakai duluan berikutnya. Di satu tablet Android 14 jalur Wi-Fi tidak pernah
sampai padahal layanan cetak bawaan Android bisa. Tes sambungan menampilkan hasil kedua jalur.

**Mulai ulang Ril:** menu pemilik › *Mulai ulang Ril* (atau tombol di hasil tes kalau mesin halaman
yang putus). Pengganti "Paksa berhenti", yang dimatikan Android untuk device owner. Data aman.

**Foto bukti:** kalau kamera ditutup tanpa foto atau fotonya kosong, Ril sekarang memberi tahu
("Ambil foto lagi") — dulu diam saja.

**Tab Pengaturan (tanpa PIN, untuk karyawan):** warna tablet, layar mati, dan **kecerahan** (penggeser
5–100% atau otomatis). Kecerahan manual mencegah layar meredup sendiri di tempat agak gelap. Sebagai
device owner berlaku untuk seluruh tablet; tanpa device owner hanya untuk layar Ril.

**Cetak langsung (12 Nov 2026):** halaman kasir di dalam Ril mengirim struk lewat Ril langsung ke
printer LAN (port 9100), tanpa penghubung cetak di laptop. Kalau printer tidak menjawab (pindah IP),
Ril memindai Wi-Fi toko dan memakai printer Epson yang ditemukan. Paling aman: kunci IP printer di
router (reservasi DHCP). Di luar Ril (browser biasa) kasir tetap memakai penghubung cetak.

## Build

APK dibangun GitHub Actions (`.github/workflows/ril-android.yml`) setiap push.
Unduh dari tab **Actions › Ril Android › run terakhir › Artifacts**.
Butuh secret `RIL_KEYSTORE_B64` dan `RIL_KEYSTORE_PASSWORD` (lihat komentar di workflow).
Selalu kunci yang sama: tablet hanya menerima update dengan tanda tangan yang sama.

## Memasang di tablet (sekali per tablet)

Butuh PC Windows dengan **Android platform-tools** (`adb`) dan kabel USB data.

1. **Pastikan tidak ada data yang perlu.** Tablet kasir: semua nota sudah terkirim ke server.
2. **Reset pabrik.** Saat penyiapan awal: sambungkan Wi-Fi, **lewati semua akun**
   (Google dan Samsung). Device owner hanya bisa dipasang kalau belum ada akun sama sekali.
3. **Nyalakan USB debugging:** Pengaturan › Tentang tablet › Informasi perangkat lunak ›
   ketuk *Nomor versi* 7 kali › Opsi pengembang › *USB debugging*. Colok ke PC, izinkan.
4. **Pasang Tailscale** (APK, karena tanpa akun Google tidak ada Play Store):
   `adb install tailscale.apk`. Buka Tailscale, login (browser bawaan bisa dipakai tanpa
   akun Google), izinkan VPN. Di admin console Tailscale beri tag perangkat ini.
5. **Pasang Ril:** `adb install ril.apk`.
6. **Jadikan device owner (terakhir, karena setelah ini USB debugging mati):**
   ```
   adb shell dpm set-device-owner id.dbrl.ril/.AdminReceiver
   ```
   Harus keluar `Success`. Kalau gagal "already some accounts", ada akun yang belum
   dihapus: hapus di Pengaturan › Akun, atau ulangi reset.
7. Buka Ril, **buat PIN pemilik**, lalu lewat menu pemilik pilih mode tablet.
8. Halaman gudang/kasir menampilkan kode perangkat: setujui di master
   (Kasir › Perangkat operasional) seperti biasa.
9. Lewat menu pemilik › *Sembunyikan aplikasi*: sembunyikan yang tidak perlu (satu per satu,
   tes setelahnya). Jangan sembunyikan keyboard.

## Update Ril

Menu pemilik › *Mode perawatan* (USB debugging bisa dinyalakan lagi) ›
`adb install -r ril-baru.apk` › menu pemilik › *Kunci lagi*. Data dan PIN tetap.

## Kalau PIN pemilik lupa

Reset pabrik juga diblokir, jadi jalan keluarnya flash ulang firmware Samsung (Odin) di
mode download. Simpan PIN pemilik di tempat aman.
