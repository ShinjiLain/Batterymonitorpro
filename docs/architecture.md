# Arsitektur pemantauan

## Alur data

`MainActivity` mengatur siklus hidup dashboard dan polling. Mode dasar memakai `BasicTelemetry` untuk membaca API publik Android. Pengguna dapat meminta akses root melalui tombol header untuk mengaktifkan `TelemetryCollector`. Polling dashboard berhenti ketika layar atau aktivitas tidak terlihat, kecuali alur perekaman yang sudah berjalan.

`TelemetryCollector` menggabungkan sampel cepat, menengah, dan lambat. `CpuResidency` menghitung delta counter frekuensi dari dua sampel menengah. Perubahan tabel frekuensi dan reset counter memulai baseline baru. Persentase menunjukkan bagian waktu pada frekuensi yang tercatat, bukan penggunaan CPU.

## Dashboard

`assets/www/index.html` memuat dashboard utama. Modul baru `dashboard-metrics.js` berisi pengolahan tren yang dapat diuji tanpa WebView. `dashboard-insights.js` mengatur tampilan mode dasar, grafik, status kesegaran sampel, dan kartu residensi. Gaya tambahannya berada di `dashboard-insights.css`.

Riwayat mode dasar disimpan di localStorage, dibatasi 24 jam dan satu sampel per menit. Perekaman tren ini berjalan saat dashboard terlihat.

## Pengujian

Workflow Android menjalankan pemeriksaan proyek, pemeriksaan sintaks JavaScript, pengujian metrik dengan Node.js, serta pengujian Java mandiri untuk kebijakan alarm dan residensi CPU. Build APK memerlukan Android SDK dan JDK. Data sensor dan perilaku ROM tetap perlu diuji pada perangkat fisik.
