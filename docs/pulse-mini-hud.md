# Pulse Mini HUD

Pulse adalah overlay tambahan yang berjalan terpisah dari Scene HUD. HUD lama dan pengaturannya tetap tersedia.

## Mengaktifkan dari Pusat Kontrol

1. Buka Pusat Kontrol Xiaomi dan pilih Edit tile.
2. Tambahkan **Pulse Mini HUD** dengan ikon gelombang.
3. Ketuk tile. Jika diminta, berikan izin tampil di atas aplikasi lain.
4. Ketuk tile lagi atau tombol × untuk menutup overlay.

Pusat Kontrol dan ketersediaan tile mengikuti versi HyperOS. Jika tile belum muncul setelah pembaruan APK, buka aplikasi sekali lalu periksa daftar tile yang tersedia.

## Tampilan

Angka utama menampilkan FPS layar dari penghitung measured_fps perangkat bila tersedia. Hz berasal dari mode layar Android. FPS layar dan Hz tidak menjamin FPS aplikasi atau game. Nilai yang tidak tersedia ditampilkan sebagai --.

Tombol +/− membuka atau meringkas CPU, GPU, daya baterai, suhu baterai, persentase, dan grafik. Grafik memakai FPS layar jika tersedia, lalu tren CPU bila tersedia. Geser judul PULSE untuk memindahkan overlay. Posisi dan pilihan detail disimpan.

Data CPU/GPU/FPS dapat terbatas oleh ROM. Jika mode root aplikasi telah diaktifkan, Pulse dapat memakai sesi root untuk pembacaan telemetri. Daya adalah estimasi dari arus dan tegangan baterai. Pembaruan dilakukan sekitar dua detik sekali.

Tampilan mengambil inspirasi dari overlay performa game seperti REDMAGIC Game Space dan Samsung Perf Z. Implementasi dan visual dibuat untuk Battery Monitor Pro.
