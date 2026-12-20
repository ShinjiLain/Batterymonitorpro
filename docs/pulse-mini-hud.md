# Pulse Mini HUD

Pulse adalah overlay tambahan yang berjalan terpisah dari Scene HUD. HUD lama dan pengaturannya tetap tersedia.

## Mengaktifkan dari Pusat Kontrol

1. Buka Pusat Kontrol Xiaomi dan pilih Edit tile.
2. Tambahkan **Pulse Mini HUD** dengan ikon gelombang.
3. Ketuk tile. Peluncur singkat menunggu sampai overlay terpasang dan kembali ke aplikasi sebelumnya.
4. Jika diminta, berikan izin tampil di atas aplikasi lain. Setelah kembali, Pulse akan dicoba secara otomatis.
5. Ketuk tile lagi atau tombol × untuk menutup overlay.

Pusat Kontrol dan ketersediaan tile mengikuti versi HyperOS. Jika tile belum muncul setelah pembaruan APK, buka aplikasi sekali lalu periksa daftar tile yang tersedia. Jika peluncuran gagal, peluncur menampilkan tombol **Coba lagi**. Periksa izin tampil di atas aplikasi lain untuk Battery Monitor Pro. Membuka aplikasi saja belum memberikan izin tersebut.

## Memilih tampilan

Ketuk tombol **1/5 ▾** pada HUD untuk membuka pemilih mode. Ketuk salah satu dari lima mode untuk menerapkannya langsung. Angka tombol mengikuti mode aktif. Tekan lama tombol untuk beralih ke mode berikutnya. Geser judul PULSE atau titik pada mode Nano untuk memindahkan HUD.

| Mode | Tampilan |
| --- | --- |
| Nano | FPS layar dengan ukuran paling kecil |
| Strip | FPS layar, Hz, CPU, dan GPU dalam satu baris |
| Card | FPS layar, Hz, CPU, GPU, daya, suhu, dan baterai |
| Graph | FPS layar, Hz, CPU, GPU, dan grafik tren |
| Studio | Detail Card beserta grafik tren |

Ukuran berubah mengikuti mode. Pilihan mode dan posisi disimpan. Pengaturan Pulse lama dengan detail terbuka dipetakan ke Studio, sedangkan tampilan ringkas dipetakan ke Nano. Instalasi baru dimulai dengan Graph.

## Arti data

FPS layar berasal dari penghitung `measured_fps` perangkat bila tersedia. Hz berasal dari mode layar Android. FPS layar dan Hz tidak menjamin FPS aplikasi atau game. Nilai yang tidak tersedia ditampilkan sebagai --.

Grafik memakai FPS layar bila tersedia, lalu tren CPU bila tersedia. Data CPU, GPU, dan FPS dapat terbatas oleh ROM. Jika mode root aplikasi telah diaktifkan, Pulse dapat memakai sesi root untuk pembacaan telemetri. Daya adalah estimasi dari arus dan tegangan baterai. Pembaruan dilakukan sekitar dua detik sekali.

Tampilan mengambil inspirasi dari overlay performa game seperti REDMAGIC Game Space dan Samsung Perf Z. Implementasi dan visual dibuat untuk Battery Monitor Pro.
