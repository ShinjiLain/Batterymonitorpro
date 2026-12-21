# Refresh rate

Pilih 60, 90, 120 Hz atau Auto melalui Dashboard, Control Studio, Scene HUD, Pulse HUD, atau tile Quick Settings. Pada Pulse HUD, ketuk tombol Hz untuk membuka pilihan.

## Cara kerja

* Semua pilihan dikirim ke layanan yang sama.
* Perubahan global menggunakan root untuk mengatur rentang refresh Android. Pada Xiaomi, nilai vendor yang tersedia ikut diselaraskan sesuai format yang ditemukan.
* Jendela aplikasi dan HUD mengirim preferensi refresh ke Android. Android dapat mengabaikan preferensi jendela.
* Setelah pengaturan diterima, aplikasi membaca mode layar yang dilaporkan Android. Mode aktif dapat berbeda dari pilihan tersimpan, terutama ketika sistem menerapkan kebijakan adaptif.
* Auto melepaskan preferensi aplikasi dan mengembalikan nilai awal yang masih sesuai dengan nilai terakhir yang ditulis aplikasi. Nilai yang telah diubah pihak lain tidak ditimpa.

## Memeriksa hasil

1. Pastikan root tersedia dan berikan izin root untuk BatteryMonitorPro.
2. Pilih 60 Hz, lalu 90 Hz atau 120 Hz. Tunggu beberapa detik sambil menggerakkan layar.
3. Bandingkan status Mode Android di dashboard dengan indikator refresh rate Xiaomi.
4. Jika mode berbeda, periksa pengaturan refresh rate per aplikasi dan mode hemat daya di pengaturan perangkat. Catat versi HyperOS, pilihan yang diminta, dan mode yang terlihat untuk laporan bug.

Dukungan 90 Hz bergantung pada mode yang disediakan perangkat. Beberapa perangkat Xiaomi menawarkan mode melalui kebijakan vendor sehingga pilihan dapat muncul walau mode tidak tercantum oleh Android. Hasil pada perangkat fisik tetap perlu diperiksa. Tanpa root, dashboard dapat meminta preferensi jendela saja selama aplikasi terlihat. Tile dan HUD memerlukan root untuk mengubah kebijakan global.
