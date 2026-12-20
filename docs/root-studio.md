# Root Studio

Root Studio menempatkan analisis dan kontrol di layar yang sesuai.

| Layar | Analisis root | Kontrol |
|---|---:|---|
| Home | 3 | CPU minimum, maksimum, governor, GPU minimum, maksimum, governor |
| Live | 37 | Kecerahan, mode kecerahan, penyesuaian otomatis, timeout, rotasi otomatis, orientasi, skala font, tiga skala animasi, haptik, suara sentuhan |
| Power | 10 | Layar saat tersambung, penghemat daya |

Live juga menyediakan pilihan refresh rate 60/90/120 Hz dan otomatis melalui pengontrol layar yang sudah tersedia. Kategori CPU, GPU, memori dan I/O berada di Live, kecuali ringkasan CPU, GPU dan RAM di Home. Semua analisis termal berada di Power.

## Penggunaan

Aktifkan mode root, lalu pilih **Hubungkan & baca root** pada salah satu layar. Daftar kontrol mengikuti dukungan perangkat. CPU ditampilkan per policy. GPU membutuhkan antarmuka KGSL dan daftar frekuensi atau governor yang dilaporkan perangkat. Nilai yang tidak tersedia tidak dapat ditulis. Pilih nilai, tekan Terapkan dan konfirmasi. Panel membaca ulang nilai setelah setiap operasi.

Cadangan disimpan sebelum penulisan. Gunakan Pulihkan pada kontrol atau Pulihkan semua kontrol untuk mengembalikan nilai sebelumnya. Pemulihan menolak menimpa nilai yang terdeteksi telah berubah di luar panel. Jika ada konflik, periksa pengaturan perangkat terlebih dahulu. Refresh rate memakai mekanisme pemulihan pengontrol layar sendiri melalui pilihan Otomatis.

Frekuensi dibatasi ke nilai yang dilaporkan kernel. Pengaturan frekuensi tinggi dapat meningkatkan daya dan suhu. Kebijakan sistem dan vendor dapat mengganti nilai setelah pembacaan. Untuk pengaturan Android, pembacaan ulang memverifikasi nilai pengaturan yang tersimpan dan efek aktual bergantung pada ROM. Fitur kontrol lama dapat mengubah parameter yang sama. Pulihkan panel sebelum memakai pengontrol lain agar cadangan tetap konsisten.

Desain panel mengambil inspirasi dari pengelompokan kontrol dan profil Scene. Lihat https://www.scene6.net/faq.html. Implementasi dibuat untuk Battery Monitor Pro.
