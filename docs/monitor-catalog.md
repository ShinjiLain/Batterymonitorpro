# Katalog Monitor

Katalog menyediakan 100 tampilan analisis lokal, masing-masing 50 untuk non-root dan root. Buka dari Home, cari berdasarkan nama atau kategori, simpan favorit, dan buka detail untuk grafik serta salinan CSV. Ambang yang tersedia dapat diubah per analisis.

## Sumber dan batas data

Sampel diambil saat dashboard terlihat, paling sering setiap dua menit untuk katalog, dan disimpan lokal hingga 24 jam. Rentang 1, 6, dan 24 jam tersedia. Sampel dengan jeda lebih dari enam menit tidak digunakan untuk integrasi waktu atau energi. Nilai yang tidak didukung ditampilkan sebagai belum tersedia. Sensor dan statistik root bergantung pada izin serta dukungan perangkat. Pengukuran sesi hanya mencakup periode yang teramati. ETA memakai tren SOC hingga 30 menit terakhir dan memerlukan sedikitnya lima menit data dalam satu sesi. Energi dihitung dari daya baterai dengan metode trapesium. Hasil merupakan estimasi.

Katalog menampilkan analisis atas telemetri yang tersedia. Katalog tidak mengubah pengaturan perangkat. Untuk metrik I/O, laju dihitung dari selisih penghitung antar-sampel dan diabaikan saat penghitung berulang dari nol. Persentase CPU dan residensi mengikuti interval pengukuran kolektor. Keduanya tidak mewakili rata-rata seluruh rentang yang dipilih. Tanda arus mengikuti pelaporan perangkat.

## Non-root

| ID | Kategori | Analisis | Metode | Satuan |
|---|---|---|---|---|
| N01 | SOC | SOC terakhir | Terakhir | % |
| N02 | SOC | SOC terendah | Minimum | % |
| N03 | SOC | SOC tertinggi | Maksimum | % |
| N04 | SOC | Perubahan SOC | Selisih akhir dan awal | poin |
| N05 | SOC | Rata-rata SOC | Rata-rata | % |
| N06 | SOC | Tren SOC per jam | Regresi per jam | poin/jam |
| N07 | SOC | Laju isi sesi berjalan | Regresi sesi isi berjalan | poin/jam |
| N08 | SOC | Laju pemakaian sesi berjalan | Regresi sesi pakai berjalan | poin/jam |
| N09 | SOC | Waktu SOC tinggi | Durasi di atas atau sama dengan ambang | menit |
| N10 | SOC | Waktu SOC rendah | Durasi di bawah ambang | menit |
| N11 | Suhu | Suhu terakhir | Terakhir | °C |
| N12 | Suhu | Suhu minimum | Minimum | °C |
| N13 | Suhu | Suhu maksimum | Maksimum | °C |
| N14 | Suhu | Median suhu | Median | °C |
| N15 | Suhu | P95 suhu | Persentil 95 | °C |
| N16 | Suhu | Rentang suhu | Selisih maksimum dan minimum | °C |
| N17 | Suhu | Tren suhu per jam | Regresi per jam | °C/jam |
| N18 | Suhu | Waktu suhu tinggi | Durasi di atas atau sama dengan ambang | menit |
| N19 | Listrik | Tegangan terakhir | Terakhir | V |
| N20 | Listrik | Tegangan minimum | Minimum | V |
| N21 | Listrik | Tegangan maksimum | Maksimum | V |
| N22 | Listrik | Median tegangan | Median | V |
| N23 | Listrik | Perubahan tegangan | Selisih akhir dan awal | V |
| N24 | Listrik | Arus terakhir | Terakhir | mA |
| N25 | Listrik | Median arus | Median | mA |
| N26 | Listrik | Puncak besar arus | Nilai absolut maksimum | mA |
| N27 | Listrik | Daya terakhir | Terakhir | W |
| N28 | Listrik | Rata-rata daya | Rata-rata | W |
| N29 | Listrik | P95 daya | Persentil 95 | W |
| N30 | Listrik | Muatan tersisa | Terakhir | mAh |
| N31 | Sesi | Energi tersisa dari API | Terakhir | Wh |
| N32 | Sesi | Energi saat mengisi | Integral daya saat isi | Wh |
| N33 | Sesi | Energi saat memakai | Integral daya saat pakai | Wh |
| N34 | Sesi | Jumlah sesi isi | Jumlah sesi isi teramati | sesi |
| N35 | Sesi | Jumlah sesi pakai | Jumlah sesi pakai teramati | sesi |
| N36 | Sesi | Durasi rata-rata isi | Durasi rata-rata sesi isi | menit |
| N37 | Sesi | Durasi rata-rata pakai | Durasi rata-rata sesi pakai | menit |
| N38 | Sesi | ETA target isi | Proyeksi menuju target isi | menit |
| N39 | Sesi | ETA batas cadangan | Proyeksi menuju cadangan | menit |
| N40 | Sesi | Median daya dalam rentang | Median | W |
| N41 | Perangkat | RAM tersedia | Terakhir | B |
| N42 | Perangkat | Waktu memori rendah | Persentase waktu aktif | % |
| N43 | Perangkat | Penyimpanan tersedia | Terakhir | B |
| N44 | Perangkat | Perubahan ruang bebas | Selisih akhir dan awal | B |
| N45 | Perangkat | Refresh layar terakhir | Terakhir | Hz |
| N46 | Perangkat | Perubahan refresh layar | Jumlah perubahan sampel | kali |
| N47 | Perangkat | Waktu penghemat daya aktif | Persentase waktu aktif | % |
| N48 | Perangkat | Status termal tertinggi | Maksimum | level |
| N49 | Perangkat | Waktu tersambung daya | Persentase waktu aktif | % |
| N50 | Perangkat | Cakupan waktu sampel | Cakupan waktu tanpa jeda panjang | % |

## Root

| ID | Kategori | Analisis | Metode | Satuan |
|---|---|---|---|---|
| R01 | CPU | Beban CPU terakhir | Terakhir | % |
| R02 | CPU | Median beban CPU | Median | % |
| R03 | CPU | P95 beban CPU | Persentil 95 | % |
| R04 | CPU | Puncak beban CPU | Maksimum | % |
| R05 | CPU | Waktu CPU sibuk | Durasi di atas atau sama dengan ambang | menit |
| R06 | CPU | Selisih core terakhir | Terakhir | poin |
| R07 | CPU | P95 selisih core | Persentil 95 | poin |
| R08 | CPU | Beban tiap core | Rincian komponen terakhir | % |
| R09 | CPU | Puncak tiap core | Puncak per komponen | % |
| R10 | CPU | Core sibuk ≥80% | Terakhir | core |
| R11 | CPU | Core ringan ≤10% | Terakhir | core |
| R12 | CPU | Load average 1 menit | Terakhir | — |
| R13 | CPU | Load average 5 menit | Terakhir | — |
| R14 | CPU | Load average 15 menit | Terakhir | — |
| R15 | CPU | Frekuensi per cluster | Rincian komponen terakhir | MHz |
| R16 | CPU | Rasio frekuensi cluster | Rincian komponen terakhir | % |
| R17 | CPU | Porsi frekuensi dominan per policy | Rincian komponen terakhir | % |
| R18 | GPU | GPU busy terakhir | Terakhir | % |
| R19 | GPU | Median GPU busy | Median | % |
| R20 | GPU | P95 GPU busy | Persentil 95 | % |
| R21 | GPU | Waktu GPU sibuk | Durasi di atas atau sama dengan ambang | menit |
| R22 | GPU | Clock GPU terakhir | Terakhir | MHz |
| R23 | GPU | P95 clock GPU | Persentil 95 | MHz |
| R24 | GPU | Clock maksimum GPU | Terakhir | MHz |
| R25 | GPU | Rasio clock GPU | Terakhir | % |
| R26 | GPU | Perubahan clock GPU | Jumlah perubahan sampel | kali |
| R27 | Termal | Hotspot terakhir | Terakhir | °C |
| R28 | Termal | Puncak hotspot | Maksimum | °C |
| R29 | Termal | Median hotspot | Median | °C |
| R30 | Termal | Waktu hotspot tinggi | Durasi di atas atau sama dengan ambang | menit |
| R31 | Termal | Selisih zona termal | Terakhir | °C |
| R32 | Termal | Suhu tiap zona | Rincian komponen terakhir | °C |
| R33 | Termal | Puncak tiap zona | Puncak per komponen | °C |
| R34 | Termal | Rata-rata zona terakhir | Terakhir | °C |
| R35 | Termal | Zona terendah terakhir | Terakhir | °C |
| R36 | Termal | Status termal tertinggi | Maksimum | level |
| R37 | Memori | RAM terpakai terakhir | Terakhir | % |
| R38 | Memori | P95 RAM terpakai | Persentil 95 | % |
| R39 | Memori | RAM tersedia minimum | Minimum | B |
| R40 | Memori | Page cache terakhir | Terakhir | MiB |
| R41 | Memori | Puncak dirty memory | Maksimum | MiB |
| R42 | Memori | Puncak writeback | Maksimum | MiB |
| R43 | Memori | Reclaimable terakhir | Terakhir | MiB |
| R44 | Memori | Shared memory terakhir | Terakhir | MiB |
| R45 | Memori | Swap terpakai terakhir | Terakhir | GiB |
| R46 | Memori | Puncak persentase swap | Maksimum | % |
| R47 | Memori | Median rasio ZRAM | Median | × |
| R48 | Memori | Memori dihemat ZRAM | Terakhir | MiB |
| R49 | I/O | Laju baca per disk | Rincian komponen terakhir | MiB/s |
| R50 | I/O | Laju tulis per disk | Rincian komponen terakhir | MiB/s |
