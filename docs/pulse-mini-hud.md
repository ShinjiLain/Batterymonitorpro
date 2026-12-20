# Pulse Mini HUD

Pulse adalah overlay tambahan yang berjalan terpisah dari Scene HUD. HUD lama dan pengaturannya tetap tersedia.

## Mengaktifkan dari Pusat Kontrol

1. Buka Pusat Kontrol Xiaomi dan pilih Edit tile.
2. Tambahkan **Pulse Mini HUD** dengan ikon gelombang.
3. Ketuk tile. Jika diminta, berikan izin tampil di atas aplikasi lain.
4. Ketuk tile lagi atau tombol × untuk menutup overlay.

Pusat Kontrol dan ketersediaan tile mengikuti versi HyperOS. Jika tile belum muncul setelah pembaruan APK, buka aplikasi sekali lalu periksa daftar tile yang tersedia.

## Memilih tampilan

Ketuk indikator **1/10 ▾** untuk membuka pemilih mode. Pilih mode yang diinginkan. Tekan baris navigasi pada pemilih untuk mengubah perilaku ketukan menjadi perpindahan berurutan dan tekan lama menjadi pemilih. Geser judul PULSE atau titik pada mode Nano untuk memindahkan HUD.

| Mode | Tampilan |
| --- | --- |
| Nano | FPS layar dengan ukuran paling kecil |
| Strip | FPS layar, Hz, CPU, dan GPU dalam satu baris |
| Card | FPS layar, Hz, CPU, GPU, daya, suhu, dan baterai |
| Graph | FPS layar, Hz, CPU, GPU, dan grafik tren |
| Studio | Detail Card beserta grafik tren |
| Focus | FPS besar dan Hz |
| Dial | Dial FPS layar dan CPU/GPU |
| Timeline | Grafik tren tinggi dan metrik performa |
| Power | Daya baterai, suhu, SOC, dan layar |
| Grid | Metrik dalam baris dua kolom |

Ukuran berubah mengikuti mode. Pilihan mode dan posisi disimpan. Pengaturan Pulse lama dengan detail terbuka dipetakan ke Studio, sedangkan tampilan ringkas dipetakan ke Nano. Instalasi baru dimulai dengan Graph.

## Arti data

FPS layar berasal dari penghitung `measured_fps` perangkat bila tersedia. Hz berasal dari mode layar Android. FPS layar dan Hz tidak menjamin FPS aplikasi atau game. Nilai yang tidak tersedia ditampilkan sebagai --.

Grafik memakai FPS layar bila tersedia, lalu tren CPU bila tersedia. Data CPU, GPU, dan FPS dapat terbatas oleh ROM. Jika mode root aplikasi telah diaktifkan, Pulse dapat memakai sesi root untuk pembacaan telemetri. Daya adalah estimasi dari arus dan tegangan baterai. Pembaruan dilakukan sekitar dua detik sekali.

Tampilan mengambil inspirasi dari overlay performa game seperti REDMAGIC Game Space dan Samsung Perf Z. Implementasi dan visual dibuat untuk Battery Monitor Pro.

Tampilan dan metrik opsional dapat disesuaikan dari [Control Studio](control-studio.md).
