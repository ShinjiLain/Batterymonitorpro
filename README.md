## Fitur 3.7.7 — Speed Test (Referensi Fast & Google)

* **Speed Test native HTTPS (`SpeedTestEngine` + `SpeedTestPolicy`):** berjalan langsung di luar WebView sehingga isolasi dan keamanan WebView tetap utuh. Membutuhkan izin `INTERNET` dan `ACCESS_NETWORK_STATE` (dengan deteksi Wi-Fi/Seluler serta penanda kuota/metered).
* **Metodologi Fast.com & Google Speed Test:** mengukur median **Ping (unloaded)** & **Jitter**, **Download** & **Upload** multi-stream paralel (dengan warm-up exclusion), **Loaded Latency / Bufferbloat (Grade A+–F)**, kode POP server (`cf-ray`), serta estimasi kesiapan 4K HDR, video call HD, gaming, dan dampak daya/suhu baterai selama pengujian.
* **UI & kontrol data:** gauge semi-lingkaran non-linear (0–1 Gbps), grafik throughput real-time, 3 profil (`Ringan ~15 MB`, `Standar ~45 MB`, `Akurat ~120 MB`), opsi endpoint HTTPS kustom tervalidasi, riwayat 10 pengujian lokal, salin CSV, dan tombol peluncur di Mode Dasar maupun Home Root.
* **Pengujian unit baru:** `tests/SpeedTestPolicyTest.java` dan `tests/speed-test.test.js` dijalankan di CI.

## Fitur 3.7.6 — Charger & Cable Quality Tester dan App Power Optimizer

* **Charger & Cable Quality Tester (Non-Root & Root):** modal diagnostik di mode dasar maupun Power Lab untuk uji stabilitas pengisian 15/30/60 detik (W, V, mA), grafik real-time, rata-rata/puncak/min daya, stabilitas & σ, voltage sag (ΔV), ripple arus, grade S–D, riwayat perbandingan 10 uji lokal, dan salin CSV. Otomatis memakai node USB input saat root aktif dan API Android saat non-root.
* **App Standby & Background Optimizer (Root):** kartu baru di tab System untuk memindai aplikasi pihak ketiga (dengan filter dan batas 40 hasil per scan), mengubah standby bucket (`active` hingga `restricted`), mengatur `RUN_IN_BACKGROUND`, force-stop, serta memulihkan perubahan sesi dengan validasi `AppPowerPolicy` dan verifikasi read-back.
* **Pengujian & modularisasi:** logika murni dipisah ke `charger-tester-metrics.js` dan `AppPowerPolicy.java` dengan pengujian unit baru (`tests/charger-tester.test.js` dan `tests/AppPowerPolicyTest.java`) di CI.

## Fitur 3.7.5 — Perbaikan pemilih refresh rate

* Dashboard, Control Studio, tile Xiaomi dan Scene HUD memakai jalur permintaan yang sama. Pulse HUD kini memiliki pilihan Hz dan Auto.
* Pada Xiaomi, pengaturan vendor yang tersedia ikut diselaraskan dengan batas Android. Format nilai pengguna mengikuti nilai yang ditemukan pada perangkat.
* Status menampilkan mode yang dilaporkan Android setelah permintaan. Pilihan tersimpan dan mode aktif ditampilkan terpisah.
* Auto memulihkan nilai awal yang masih dimiliki aplikasi. Perubahan dari luar aplikasi dipertahankan.
* Perubahan global memerlukan root. Kebijakan Android dan HyperOS dapat membatasi mode yang tersedia. Lihat [panduan refresh rate](docs/display-refresh.md).

## Fitur 3.7.4 — Activity refresh vote dan status yang tepat

* **Dashboard vote:** jendela Activity sekarang juga mengirim `preferredRefreshRate` ke WindowManager. Sebelumnya permintaan ini hanya dikirim ketika Mini HUD terpasang.
* **Control Studio:** perubahan refresh rate mengirim vote melalui jendela Activity dan service yang sama.
* **Re-sync saat kembali:** setelah kembali dari Quick Settings, Activity menyelaraskan ulang preferensi jendela berdasarkan pilihan tersimpan.
* **Status toast:** mengonfirmasi pembaruan pengaturan yang sudah diverifikasi, tanpa membandingkannya dengan timing fisik `Display.Mode` atau menampilkan peringatan “target tersimpan, tetapi mode fisik masih 60 Hz”.
* **Auto:** melepaskan preferensi jendela dengan nilai 0.

## Fitur 3.7.3 — Restore refresh-rate path from 3.6.4

* **Kembali ke jalur yang terbukti di 3.6.4:** pilihan 60/90/120 menulis `peak_refresh_rate` dan `min_refresh_rate`, dengan permintaan `WindowManager.LayoutParams.preferredRefreshRate` saat HUD aktif.
* **Hentikan konflik vendor:** pilihan normal tidak lagi menulis `miui_refresh_rate` atau memaksa `user_refresh_rate=1`. Jika ada backup 3.7.2, nilai Secure sebelumnya dipulihkan satu kali.
* **Satu jalur untuk semua UI:** Dashboard, Scene/Mini HUD, Control Studio dan Quick Settings mengirim perintah ke `SceneOverlayService.ACTION_SET_FPS`.
* **Auto restore:** pilihan Hz Bawaan mengembalikan snapshot awal; preferensi refresh WindowManager juga dilepas.
* **Verifikasi:** status membedakan target tersimpan dari mode fisik Android yang benar-benar terbaca.

## Fitur 3.7.2 — Pemulihan perpindahan refresh rate HyperOS

* Rangkaian penulisan Secure dan AOSP dikembalikan, tetapi belum menyelesaikan perpindahan pada semua konfigurasi HyperOS.
* Versi 3.7.3 menggantinya dengan jalur 3.6.4 dan menyeragamkan semua entry point.

## Fitur 3.7.1 — Refresh Rate Control Sync

* **Satu sumber state:** pilihan 60/90/120 Hz disimpan sebagai preferensi bersama yang dipakai dashboard, Scene/Mini HUD, dan Quick Settings tiles.
* **HyperOS native policy:** pilihan disinkronkan lintas antarmuka.
* **Pemisahan nilai:** tombol mengikuti target kebijakan pilihan, bukan Display.Mode yang dapat terus menampilkan timing fisik 120 Hz saat batas render VRR lebih rendah.
* **Auto restore:** memilih Hz Bawaan memulihkan snapshot pengaturan awal dan menghapus pilihan manual.

## Fitur 3.7.0 — Pulse 10 Mode dan Control Studio

Pulse menyediakan sepuluh tampilan dengan navigasi ketuk atau tekan lama. Control Studio menggabungkan 50 kontrol non-root dan 50 kontrol root dengan katalog 50 analisis untuk masing-masing kelompok. Ketersediaan kontrol mengikuti perangkat. Lihat [panduan Control Studio](docs/control-studio.md).

## Fitur 3.6.6 — Perbaikan peluncuran Pulse Mini HUD

Tile Pulse membuka peluncur singkat yang menunggu overlay terpasang. Jika izin belum tersedia atau peluncuran gagal, layar menampilkan tindakan untuk melanjutkan. Lihat [panduan Pulse](docs/pulse-mini-hud.md).

## Pulse Mini HUD

Tambahkan tile **Pulse Mini HUD** di Pusat Kontrol untuk mengaktifkan overlay baru. HUD lama tetap tersedia. Lihat [panduan Pulse Mini HUD](docs/pulse-mini-hud.md).

## Root Studio

Analisis root kini dikelompokkan pada Home, Live, dan Power. Panel menyediakan 20 jenis kontrol baca/tulis dengan pembacaan ulang dan pemulihan. Lihat [panduan Root Studio](docs/root-studio.md).

## Katalog Monitor

Dari Home, buka **Katalog Monitor** untuk 50 analisis non-root dan 50 analisis root. Katalog mendukung pencarian, favorit, grafik, ambang, dan salinan CSV. Lihat [daftar dan metode analisis](docs/monitor-catalog.md).

## Battery Lab — 15 analisis baru

Buka **Battery Lab** dari Home. Sampel dikumpulkan secara lokal saat dashboard terlihat, maksimal 24 jam. Pilih rentang, target SOC, cadangan, dan ambang suhu. Grafik serta CSV mendukung analisis lanjutan.

Tanpa root

1. Estimasi waktu menuju target pengisian.
2. Estimasi waktu menuju batas cadangan.
3. Jurnal otomatis sesi isi dan pemakaian.
4. Perbandingan dua sesi terakhir sejenis.
5. Durasi paparan suhu di atas ambang.
6. Rentang SOC terendah dan tertinggi.
7. Median dan P95 daya pada sesi terakhir.
8. Perubahan daya isi terhadap puncak sesi.
9. Profil penurunan SOC menurut jam.
10. Cakupan sampel dan jeda pengamatan.

Mode root

11. P95 selisih penggunaan antar-core CPU.
12. Median dan P95 GPU busy jika counter tersedia.
13. Peringkat suhu puncak per zona termal.
14. Laju baca dan tulis per perangkat dari delta counter disk.
15. Rasio kompresi ZRAM terakhir dan median.

Estimasi ETA memerlukan sedikitnya lima menit dan perubahan SOC satu poin. Jeda lebih dari tiga menit tidak diintegrasikan. Data yang tidak tersedia ditandai sebagai belum tersedia. Rasio daya dan suhu merupakan pengamatan sensor, bukan diagnosis kerusakan. Mode root memerlukan akses root yang disetujui pengguna dan dukungan kernel. Perhitungan CPU juga memperbaiki penghitungan guest ticks dan baseline saat core kembali online.

## Mode dasar dan analisis frekuensi CPU

- Mode dasar berjalan tanpa root melalui API Android. Dashboard menampilkan SOC, suhu, tegangan, arus, daya perkiraan, RAM, penyimpanan, refresh layar, dan status termal jika tersedia.
- Tren SOC dan suhu disimpan lokal tiap menit ketika dashboard terlihat. Pilih rentang 1 atau 24 jam, salin CSV, atau hapus tren. Data yang tidak tersedia ditampilkan sebagai tanda pisah.
- Root diaktifkan melalui tombol pada header. Setelah akses berhasil, pilihan diingat. Gunakan tombol **Mode dasar** untuk kembali ke pemantauan tanpa root. Hentikan perekaman CSV terlebih dahulu.
- Di tab System, kartu Residensi Frekuensi CPU menampilkan persentase delta `time_in_state` per policy bila kernel menyediakan counter. Hasil menunggu dua sampel dan direset saat counter atau daftar frekuensi berubah.
- Modul dashboard baru dipisahkan ke `dashboard-metrics.js`, `dashboard-insights.js`, dan `dashboard-insights.css`. Pengujian metrik dan residensi dijalankan di CI. Detail alur tersedia di [docs/architecture.md](docs/architecture.md).

## Kontrol refresh rate dari Quick Settings

- Tambahkan tile **60 Hz**, **90 Hz**, dan **120 Hz** melalui menu Edit pada panel Quick Settings / Control Center Android. Tile dapat ditekan dari aplikasi lain tanpa membuka dashboard atau Mini HUD.
- Tile **Hz Bawaan** mengembalikan setelan refresh rate sebelum pilihan pertama. Pilihan dari tile tetap tersimpan sampai dipulihkan.
- Perubahan memerlukan akses root yang sudah disetujui melalui pengelola root. Mode yang tersedia mengikuti kemampuan layar dan ROM. Penghemat baterai, aplikasi foreground, dan kebijakan termal dapat membatasi mode aktual.
- Pada Android 10+ subtitle tile menunjukkan mode layar aktual saat tersedia. Jika mode target tidak tercapai, notifikasi singkat menjelaskan hasilnya. Tile perlu ditambahkan satu kali melalui editor panel.

## Pembaruan Battery Guard dan diagnostik

- Jeda alarm SOC selama satu jam dari kartu Background Battery Guard. Alarm suhu tetap aktif. Alarm SOC dapat diaktifkan kembali lebih awal.
- Alarm kembali siap setelah level atau suhu pulih melewati rentang pemulihan 2 poin persentase atau 2 °C.
- Benchmark penyimpanan membandingkan SHA-256 data yang dibaca dengan data yang ditulis dan memeriksa jumlah byte.
- Laporan kesehatan memakai pemisah baris yang benar dan menyertakan kedua baris PSI memori jika tersedia.
- Pengujian kebijakan alarm tersedia di `tests/BatteryGuardPolicyTest.java` dan dijalankan oleh workflow Android.

## Fitur 3.6.5 — HyperOS Refresh Policy Control

* **Native HyperOS policy:** writes Xiaomi Secure settings (user_refresh_rate=1, miui_refresh_rate=60/90/120) alongside Android peak/min bounds.
* **Vendor-mode support:** Xiaomi devices may expose selectable refresh rates that are not listed as standalone Android display modes; the HUD can now request those modes and verifies the active mode afterward.
* **Safe rollback:** snapshots and restores both Secure keys and original AOSP peak/min values. Existing 3.6.4 pending backups are migrated without overwriting the saved AOSP values.
* **Honest status:** UI still reports the active Android display mode, not merely a successful settings write.

## Fitur 3.6.4 — Refresh Rate Active-Mode Verification

* **Window-level refresh request:** HUD now requests the selected supported refresh rate through Android's `WindowManager.LayoutParams.preferredRefreshRate`, in addition to the existing peak/min Settings values.
* **Actual panel verification:** the app waits for Android to apply the request, then reads the active `Display.Mode`. A successful Settings database write is no longer reported as proof that the panel switched.
* **No false 60 Hz fallback from stale sysfs:** the control highlight prioritizes Android's active display mode over the vendor-specific `dynamic_fps` sysfs node.
* **Battery Saver awareness:** if Low Power Mode is enabled and Android holds the panel at 60 Hz, the HUD explains the restriction instead of silently claiming 90/120 Hz.
* **Honest failure reporting:** if the ROM or thermal policy overrides the request, the HUD shows the actual active rate and reports that the target was only stored, not achieved.

## Fitur 3.6.3 — Mini HUD Default Size & Emergency Reset

* **Auto-reset saat Mini HUD dibuka:** jika mode tersimpan adalah MINI, overlay selalu dimulai dengan ukuran XML default (`WRAP_CONTENT`) dan posisi aman. Ukuran/posisi custom lama tidak akan membuat tombol MINI/RESIZE hilang pada sesi baru.
* **Reset manual satu ketukan:** tombol `RESET` tersedia langsung di baris action, terpisah dari panel handle RESIZE. Reset mengembalikan lebar/tinggi, posisi, dan status height-custom ke default tanpa menghapus tema, transparansi, grafik, atau rekaman.
* **Shortcut darurat:** tekan dan tahan tombol mode MINI untuk mengembalikan ukuran standar, jadi pemulihan tidak bergantung pada tombol RESIZE atau handle yang mungkin tertutup.
* **Panel RESIZE dibersihkan:** reset otomatis menutup panel handle, menghapus tinggi ekstra sementara, dan mengembalikan label tombol ke `RESIZE`.
* **Persistensi aman:** nilai ukuran custom dibersihkan dari preferensi sebelum relayout; jika WindowManager vendor menolak relayout saat itu, ukuran default tetap dipakai ketika HUD dibuka ulang.

## Fitur 3.6.2 — Android Navigation Bar / Edge-to-Edge Fix

* **Inset ditangani native:** WebView sekarang berada di dalam container FrameLayout yang menerima inset status bar, navigation bar, dan display cutout sebelum mengukur viewport dashboard.
* **Tombol bawah tidak bertumpuk:** bottom navigation, action bar (Snapshot / Rec CSV / HUD / Slow), dan panel Display tidak lagi diposisikan terhadap area di balik navigation bar Android.
* **Dua mode navigasi:** tata letak mengikuti area aman pada navigasi 3 tombol maupun gesture, termasuk perilaku edge-to-edge Android 15+.
* **Recovery WebView konsisten:** ketika renderer WebView dibuat ulang, WebView pengganti kembali dipasang ke container inset yang sama.
* **CSS tidak menghitung inset dua kali:** jarak bottom dashboard dihitung dari viewport aman yang disediakan Android, bukan menambahkan env(safe-area-inset-bottom) lagi.

## Fitur 3.6.1 — Shizuku Optional / Opt-in

* **Shizuku tidak wajib:** integrasi Shizuku/Sui sekarang OFF secara default pada instalasi baru. Aplikasi tidak meminta izin Shizuku dan tidak melakukan pemeriksaan Binder ketika integrasi dinonaktifkan.
* **Kontrol manual:** pengguna dapat mengaktifkan atau menonaktifkan integrasi melalui System → Shizuku / Sui Integration. Preferensi disimpan lokal dan status Shizuku hanya diperiksa setelah pengguna mengaktifkannya.
* **Dua perangkat, satu APK:** perangkat tanpa Shizuku tetap memakai jalur root Magisk/KernelSU seperti sebelumnya. Perangkat yang menjalankan Shizuku/Sui dapat mengaktifkannya dari panel tersebut untuk pemeriksaan status, permintaan izin, dan diagnostik.
* **Tidak ada root palsu:** UID 2000 tetap ditampilkan sebagai ADB shell, bukan root. Fitur yang membutuhkan hak root tetap membutuhkan Magisk/KernelSU; panel Shizuku saat ini tidak mengklaim sebagai pengganti penuh backend root atau seluruh kontrol sysfs.
* Menonaktifkan Shizuku tidak menghapus data aplikasi, tidak mengubah konfigurasi root, dan tidak memengaruhi Battery Guard, widget, HUD, atau telemetry melalui jalur root.

## Catatan kompatibilitas Shizuku

Shizuku dapat berjalan dengan hak ADB shell (UID 2000) atau root (UID 0) bergantung pada cara server dijalankan. Hak shell tidak identik dengan root; akses ke file /sys, /proc, layanan sistem, dan kontrol perangkat dapat berbeda antar-ROM/kernel. Karena itu aplikasi tetap mempertahankan RootShell Magisk/KernelSU sebagai jalur kontrol utama. Panel Shizuku opsional digunakan hanya saat diaktifkan pengguna dan untuk status/diagnostik, bukan untuk menjanjikan akses sysfs yang belum divalidasi.

## Fitur 3.6.0 — Complete Battery Features

* **Shizuku / Sui Access Center:** integrasi API Shizuku 13.1.5 untuk status Binder, permintaan izin, identifikasi UID, dan diagnostik read-only. Sejak 3.6.1, panel ini bersifat opt-in dan OFF secara default.
* **Dual-cell voltage calibration:** memindai node tegangan cell yang benar-benar diekspos kernel, menampilkan tegangan mentah/terkoreksi, lalu menyimpan offset tampilan lokal berdasarkan dua referensi multimeter. Jika dua sensor independen tidak tersedia, fitur menyatakan tidak didukung; tidak membuat data cell sintetis dan tidak menulis BMS/fuel gauge.
* **Background Battery Guard:** alarm SOC rendah, target pengisian, dan suhu baterai berjalan dengan alarm inexact sekitar 15 menit, power-connect/disconnect trigger, dan pemulihan jadwal setelah reboot/update. Memerlukan izin notifikasi. Waktu eksekusi dapat ditunda Doze atau kebijakan OEM; alarm hanya memberi peringatan dan tidak memutus charger.
* **Deep Sleep / Wakeup Analyzer:** menyimpan baseline dan menghitung delta wakeup source, menampilkan ringkasan partial wakelock dan status Device Idle bila tersedia. Counter wakeup menunjukkan aktivitas suspend blocker, bukan konsumsi mAh atau atribusi energi per aplikasi yang presisi. Analisis perlu root dan sebaiknya dilakukan dalam boot yang sama.
* **Home-screen battery widget:** widget ringkas untuk SOC, status pengisian, suhu, dan tegangan dari BatteryManager; diperbarui oleh launcher, alarm pembaruan periodik, serta event charger. Ketuk widget untuk membuka aplikasi.

Shizuku memerlukan aplikasi Shizuku atau modul Sui aktif dan izin pengguna. API yang digunakan dipin ke 13.1.5 dan diunduh saat build; pemberitahuan lisensi MIT upstream disertakan di assets/licenses/SHIZUKU-API-MIT.txt. Alarm background menggunakan penjadwalan inexact agar tidak meminta akses exact-alarm yang tidak dibutuhkan. Semua fitur tetap capability-aware: sensor, izin, dan data yang tidak tersedia ditampilkan sebagai tidak tersedia.

Validasi CI mencakup metadata, XML/resource, JavaScript dashboard, kompilasi Java/Dex, dan APK signing. Pengujian perangkat fisik tetap diperlukan untuk variasi kernel/OEM, izin Shizuku, keterlambatan alarm, dan tampilan widget.

## Fitur 3.5.5 — Android 16 Target, WebView Isolation & HUD Safety

* **Android 16 target:** manifest and CI SDK are aligned to API 36 while keeping minSdk 26.
* **WebView isolation:** dashboard assets load through a bundled, same-origin HTTPS asset handler; file/content access, external network loads, mixed content, and release debugging are disabled. Renderer termination is handled with a bounded WebView recreation path.
* **Lower observer overhead:** the dashboard polling loop pauses when the Activity is not visible, except while a user-requested CSV recording is active.
* **HUD touch/accessibility:** primary HUD controls use at least 48dp height, resize controls retain their larger handles, and actionable controls receive TalkBack descriptions. Opacity is constrained to 30–100%.
* **Capability-aware controls:** unsupported display refresh modes are hidden; the Touch Write control is hidden when no compatible sysfs node is found, and unverified touch rates are labelled as a boost rather than a fabricated 480/500 Hz value.
* **Refresh-rate rollback:** changes made from an active HUD session first persist the original peak/min settings and restore them when the service stops. A pending restore is retried after a subsequent service start.
* **Power action safety:** reboot and power-off retain the two-tap confirmation and now execute the root command on the HUD worker instead of blocking the UI thread.
* **Current-unit normalization:** battery/USB sysfs current attributes use the Linux power-supply ABI microamp unit and are converted to mA independently of voltage units. Magnitude-based 1000x guessing has been removed; non-standard vendor kernels still require a future explicit device calibration option.

Device-specific sysfs access, refresh-mode switching, service lifecycle restrictions, and renderer recovery still require on-device testing. One-shot refresh changes issued outside an active HUD session remain persistent by design.

## Fitur 3.5.4 — Mini HUD Resize Panel Window Fit

* **Resize panel window sizing:** opening RESIZE reserves enough WindowManager height for the top/bottom handles, including when the HUD uses a persisted fixed height.
* **Separate persisted geometry:** the temporary resize panel height is excluded from the saved HUD height, preventing panel space from being mistaken for the user's HUD size.
* **Panel-aware vertical and pinch resizing:** vertical and pinch gestures change the HUD body height while preserving the panel's reserved space; top-edge resizing keeps the lower edge anchored.
* **Mode/lock cleanup:** switching to STRIP or locking the HUD collapses the panel and restores the HUD's base window height.

## Fitur 3.5.3 — Mini HUD Vertical Resize Fix

* **MINI resize panel:** RESIZE remains available in MINI mode instead of being hidden immediately by the mode-visibility refresh.
* **Larger vertical handles:** top/bottom drag targets are increased to 60dp for easier touch interaction.
* **Stable vertical resizing:** the opposite edge remains anchored while resizing, with height constrained to the visible screen area.
* **Diagnostics:** WindowManager layout update failures are written to Logcat.

## Fitur 3.5.2 — Restore Original Mini HUD Styles (#27)

* **Original style family restored:** SCENE, BAR, CARD and DOCK; STRIPBAR and MODERN are removed from the selector.
* **Original overlay visuals restored:** `SceneStyleOverlay.java` is returned to the implementation introduced in commit `3c86aab` (BAR/CARD/DOCK).
* **Original interactions restored:** tap BAR/CARD to cycle styles, tap DOCK to expand/collapse, drag to reposition and long-press to return to the classic HUD.
* **Selector placement:** STYLE is beside MINI in the HUD header, matching the original #27 integration.
* **Preference compatibility:** settings created by the temporary five-style family are mapped back to BAR/CARD/DOCK, including saved overlay positions.
* **Other app functions retained:** Touch Write, root tuning and the other dashboard features are not reverted.


* **HUD awal after restart:** setiap service HUD baru selalu dimulai dari tampilan SCENE klasik; gaya alternatif hanya berlaku untuk sesi yang sedang berjalan.
* **Five visual styles retained:** SCENE, STRIPBAR, MODERN, BAR, CARD and DOCK remain available; FULL, MINI, STRIP and BUBBLE remain separate view modes.
* **Dock navigation:** compact Dock expands on tap; tapping its expanded body advances the style. The `‹ HUD` hit area and long-press return to the original HUD.
* **Stable STYLE control:** the XML toolbar button remains in place and its label is synchronized without rebuilding it on every telemetry poll.
* **Notification recovery:** the foreground notification retains the `HUD awal` action.

## Fitur 3.5.0 — Restore Scene HUD Styles & Touch Write

* **Scene styles restored:** SCENE (original HUD), STRIPBAR and MODERN are selectable again. Existing BAR, CARD and DOCK styles remain available.
* **Legacy view modes retained:** FULL, MINI, STRIP and BUBBLE are still separate from visual styles and remain selectable.
* **Touch Write verification:** prioritizes the Poco/Goodix touchscreen sysfs node, checks common platform/input paths, writes the requested value and verifies the driver's normalized read-back (including numeric 480/500 Hz values).
* **Truthful UI state:** the main screen now waits for the service's verified Touch Write result instead of displaying REQUESTED as though the kernel write had succeeded.
* **Safety:** Touch Write only targets a discovered switch_report_rate input attribute. CPU/GPU thermal controls are not modified by this feature.

Touchscreen attribute names, accepted values and SELinux/sysfs permissions vary by vendor kernel. Build and CI checks cannot prove that a particular ROM exposes a writable node; verify the reported read-back on the device.

## Fitur 3.4.0 — Responsive Scene HUD & Interaction Overhaul

* **Stable toolbar:** REC, STYLE, mode, theme, graph, resize, opacity, lock, close, display and touch controls have fixed XML positions; the polling loop no longer injects toolbar widgets dynamically.
* **Real HUD lock:** LOCK now disables drag, pinch and edge resizing. It does not send a device power key or lock the phone screen.
* **10-step opacity:** background surfaces and buttons use a 10–100% opacity slider while text remains fully legible. Opacity and lock state persist across service restarts.
* **Responsive modes:** FULL, MINI, STRIP and BUBBLE adjust their control groups and telemetry layout. The selected mode, graph visibility and bubble location are saved.
* **Free resize:** edge handles and pinch resize clamp to screen bounds. Default height stays WRAP_CONTENT; a fixed height is persisted only after the user explicitly resizes vertically or pinches.
* **Session REC:** REC has a stable toolbar button and updates its state clearly. An active session is finalized when the HUD service is stopped; the service waits for the export task before closing the root shell.
* **Lifecycle cleanup:** the bubble overlay is removed on shutdown, HUD state is reported by the service broadcast, and the dashboard no longer optimistically marks the HUD active before the service confirms it.
* **Theme separation:** Clean/Classic changes styling without silently removing the display, touch or quick controls.

HUD rendering and service compilation are checked by CI. Real-world overlay behavior, gesture feel and OEM window-manager behavior still require validation on the target device and ROM.

## Fitur 3.3.0 — Scene Smart & Game Boost Functional Tuning

* **CPU profiles:** Eco, Balanced, Scene, and Game evaluate every discovered cpufreq policy. Governor and frequency targets are constrained to kernel-reported capabilities; Qualcomm kernels without an OPP list accept only exact hardware min/max boundaries.
* **Qualcomm KGSL GPU:** Scene/Game can raise the GPU minimum operating point only when the KGSL devfreq interface and its supported OPP list are exposed and writable. No generic devfreq devices are modified.
* **Read-back verification:** profile output reports the values read back from sysfs. Unsupported nodes and rejected writes are reported instead of silently showing success.
* **Restore:** original CPU/GPU values are kept for the current app session and restored with minimum-frequency nodes first to avoid an invalid min/max ordering.
* **Refresh rate:** Android peak/min refresh settings are read back before the HUD reports the setting as stored. The actual panel mode remains controlled by Android/ROM policy.
* **Touch sampling:** the app searches for an exposed `switch_report_rate` node, verifies writes, retains the original value, and can keep the touch override active without requiring the HUD overlay.
* **Thermal safety:** thermal framework, thermal limits, and throttling controls are never modified.

CPU/GPU/touch nodes vary by device and kernel. A successful APK build does not prove that a particular Poco F6 kernel exposes writable KGSL or touch nodes; check the per-policy and KGSL read-back report on the target device. Restore is session-scoped and is not a boot-persistent profile.

## Fitur 3.2.0 — Root HUD Charging Limit & Battery Stats Reset

* **LIMIT HUD (opsional, root):** tombol berputar OFF → 90% → 80% → OFF. Saat SOC mencapai batas ketika status baterai terbaca *charging*, aplikasi mencoba menjeda charging melalui satu node sysfs yang terdeteksi dan dapat ditulis, lalu melanjutkannya kembali pada batas −3%.
* **RESET STATS:** reset `dumpsys batterystats` dengan konfirmasi ketuk dua kali dalam 5 detik.
* LIMIT selalu mulai OFF, hanya aktif selama HUD berjalan, dan mencoba mengembalikan charging normal ketika HUD dimatikan. Jika proses dihentikan paksa saat charging dijeda, pemulihan otomatis tidak dijamin.
* Dukungan node charging bergantung pada kernel/vendor. Deteksi dan read-back tidak menjamin node aman atau efektif pada setiap perangkat; verifikasi langsung pada perangkat target diperlukan. Fitur ini tidak mengubah firmware atau konfigurasi permanen.


## HUD Frame-Time Accuracy

* AVG FPS, 1% LOW, rata-rata frame time, dan STUTTER dihitung dari delta histogram `presentToPresent` SurfaceFlinger, bukan rata-rata pembacaan FPS periodik.
* Statistik menggunakan rolling window 60 detik berbasis batch histogram; memori lebih terkontrol daripada menyimpan satu objek untuk setiap frame.
* Headline FPS kembali memakai node kernel `measured_fps` ketika TimeStats tidak tersedia atau tidak menghasilkan data frame yang segar.
* Histogram TimeStats beresolusi bucket milidetik dan bergantung pada dukungan vendor/ROM serta akses root. STUTTER adalah indikator interval frame yang melewati 1,5× budget refresh, bukan pengukuran definitif deadline miss atau jank dari Perfetto FrameTimeline.
 
## Fitur 1.7.0 — UFS Health & Storage I/O Laboratory

* Daftar block device non-virtual, kapasitas, ukuran blok, serta indikator rotational.
* Counter baca/tulis kumulatif dan operasi I/O dari `/sys/block/*/stat`.
* Kapasitas partisi `/data` melalui `df`.
* Probe descriptor UFS lifetime / pre-EOL standar jika diekspos driver kernel.

Semua pengukuran read-only. Counter I/O bersifat kumulatif sejak boot; hasil descriptor bergantung pada dukungan kernel/vendor. Aplikasi tidak menjalankan benchmark tulis atau mengubah partisi.
## Fitur 3.5.6 — Quick Settings HUD Tile

* Adds a native Quick Settings tile to start or stop the floating HUD from an explicit user tap.
* The tile checks overlay permission first and opens the app when permission is missing; it does not silently request or bypass special access.
* Foreground-service launch failures fall back to the main Activity so the user can review required access.
* Tile state is synchronized when Android begins listening. OEM-specific tile refresh timing may still vary.
* Shizuku, dual-cell calibration, background battery alarms, and deep-sleep attribution are not claimed as implemented by this patch.

# Battery Monitor Pro (Root APK Project)

Proyek Android **tanpa Gradle & tanpa dependensi eksternal** (murni Java 8 + Android SDK API 26–36 + WebView Dark AMOLED) yang mem-porting seluruh klasifikasi `[1]`–`[16]` + `[RAW]` dari skrip Termux `bh` menjadi aplikasi pemantau *real-time* (3-tier polling) lengkap dengan:

* **Grafik dual-channel ala osiloskop** (`V`, `mA`, `W`, `°C`, `MIN / MAX / AVG`).
* **Kecepatan polling** `100 ms` · `250 ms` · `500 ms` · `1 s` · `2 s` · `Pause` (menggunakan **1 sesi persistent `su`**, bukan spawn `su -c` berulang).
* **Floating Mini-HUD Overlay** (`V | mA | W | °C | R_int`) yang bisa digeser di atas game/emulator.
* **Auto-log `.txt` + `.html` + `.csv`** ke `/storage/emulated/0/pengetesan baterai/` dengan pola `bh_YYYY-MM-DD_HH-MM-SS_tesN.*` dan reset nomor tes harian otomatis tiap `00:00`.
* **Live CSV Session Recorder**, **Raw Node Inspector** (bisa dicari/filter), serta **Compare 2 Log** (mendukung log `.txt` lama dari skrip Termux `bh`).
* **Mode Preview Browser**: buka `assets/www/index.html` di Chrome untuk melihat UI/UX lengkap dengan data demo sebelum di-compile.

## Fitur 1.5.0 — Battery Intelligence

* **Battery Health Timeline**: menyimpan sampel SOC, estimasi SOH, suhu, voltase, arus, daya, cycle count, dan kapasitas full setiap 5 menit saat aplikasi aktif. Riwayat lokal retensi maksimal 30 hari dan dapat diekspor sebagai CSV.
* **Smart Battery Guard**: peringatan informatif untuk suhu baterai, hotspot termal, SOC rendah, SOH rendah, dan suhu konektor USB jika sensor tersedia. Guard tetap bersifat informatif; fitur LIMIT HUD opsional dijelaskan pada bagian 3.2.0.
* **HUD stabil**: lebar panel dan tinggi area telemetri tetap, dengan baris baterai yang lebih ringkas untuk mencegah layout meloncat.

Riwayat tren memerlukan aplikasi aktif dan izin penyimpanan WebView lokal; sampel tidak dikumpulkan saat mode demo atau root tidak tersedia. Estimasi SOH mengikuti data node yang tersedia dan bukan pengukuran laboratorium.

## Fitur 1.6.0 — RAM, ZRAM & Swap Laboratory

* **RAM fisik**: total, terpakai, available, free, cached, buffers, reclaimable, shared, dirty, dan writeback.
* **ZRAM**: algoritma kompresi, ukuran disk, data asli, compressed size, RAM yang dialokasikan, rasio kompresi, same pages, dan estimasi selisih alokasi.
* **Swap**: total/terpakai, cached, serta daftar perangkat swap dan prioritas dari `/proc/swaps`.
* **Memory PSI**: indikator pressure `some` dan `full` dari `/proc/pressure/memory` jika kernel menyediakannya.

Semua data dibaca secara **read-only** melalui root shell. Tidak ada pengubahan ukuran ZRAM, swapfile, swappiness, atau parameter kernel.

## Build APK melalui GitHub Actions

Repository ini sudah memiliki dua workflow:

* .github/workflows/android-build.yml: validasi metadata, resource XML, JavaScript dashboard, dan build APK untuk Pull Request serta branch kerja.
* .github/workflows/build.yml: build APK installable setelah push ke main atau melalui Actions → Build Battery Monitor Pro APK → Run workflow.

Setelah workflow selesai, buka bagian Artifacts dan unduh BatteryMonitorPro-APK yang berisi BatteryMonitorPro.apk.

### Signing key agar update dapat dipasang tanpa uninstall

GitHub-hosted runner bersifat sementara. Tanpa konfigurasi signing key persisten, workflow memakai debug keystore sementara sehingga signature dapat berubah pada build berikutnya. APK seperti ini mungkin mengharuskan uninstall versi lama sebelum update.

Untuk signing yang stabil:

1. Buat satu keystore dan simpan cadangan aman:
   keytool -genkeypair -v -keystore battery-monitor-release.jks -alias bmp-release -keyalg RSA -keysize 2048 -validity 10000
2. Encode keystore menjadi satu baris Base64 (Linux/WSL/Termux):
   base64 battery-monitor-release.jks | tr -d '\n'
3. Pada Settings → Secrets and variables → Actions di repository, buat empat repository secrets berikut: BMP_KEYSTORE_BASE64, BMP_KEYSTORE_PASSWORD, BMP_KEY_ALIAS, dan BMP_KEY_PASSWORD.
4. Jangan commit keystore, file Base64, atau password ke repository. Workflow memvalidasi keystore lalu menyimpannya sementara di runner untuk proses signing.

Jika empat secrets tersebut belum tersedia, build tetap berjalan menggunakan debug keystore sementara dengan peringatan. Jangan kehilangan keystore persisten: APK yang ditandatangani dengan kunci berbeda tidak dapat dipasang sebagai pembaruan biasa di atas instalasi yang sudah ada.

## Cara Build Lokal (Laptop / Linux / WSL dengan Android SDK)

```bash
chmod +x build_local.sh
export ANDROID_HOME=/path/ke/android/sdk
./build_local.sh
```
Hasilnya ada di `build/BatteryMonitorPro.apk`.


## Fitur 1.8.0 — Gaming Performance Center

* Foreground activity/package untuk konteks aplikasi atau game aktif.
* GPU clock, batas clock, busy percentage, dan governor jika diekspos driver.
* Refresh-rate target dan ringkasan suhu thermal zone.
* Read-only; tidak memaksa governor, frekuensi, refresh rate, atau batas thermal.
* FPS/frame-time tidak ditampilkan sebagai angka palsu; dukungan frame metrics bergantung pada API dan izin perangkat.


## Fitur 1.9.0 — CPU Performance & Thermal Analytics

* Utilisasi CPU per-core dihitung dari delta counter `/proc/stat` antar-poll; sampel pertama ditandai menunggu sampel.
* Rata-rata utilisasi, CPU policy/cluster, frekuensi saat ini/maksimum, governor, core online, dan load average.
* Rincian sensor thermal mengikuti nama dan suhu yang diekspos kernel; sensor yang tidak tersedia tidak dibuat-buat.
* Read-only; tidak mengubah governor, frekuensi, thermal limit, atau mekanisme throttling.

## Fitur 2.0.0 — Performance Session Recorder

* Perekaman sesi performa manual dengan interval 5 detik saat telemetry root aktif.
* Mencatat foreground activity, utilisasi CPU rata-rata dan per-core, frekuensi cluster CPU, GPU clock/busy, thermal hotspot/status, penggunaan RAM, refresh rate, SOC, suhu baterai, dan daya baterai.
* Ringkasan peak CPU/GPU/thermal, hingga 12 sesi tersimpan lokal, dan ekspor CSV untuk analisis lanjutan.
* Data disimpan lokal di WebView; tidak dikirim ke server. Perekaman tidak berjalan dalam mode demo/tanpa root dan tidak mengubah governor, frekuensi, thermal policy, atau batas charging.


## Fitur 2.1.0 — Performance Session Analyzer

* Grafik timeline sesi untuk CPU average, GPU busy, dan thermal hotspot; pilihan sesi tersimpan untuk meninjau rekaman sebelumnya.
* Ringkasan CPU/GPU average dan peak serta thermal peak per sesi.
* Nilai sensor yang tidak tersedia disimpan sebagai kosong/null, bukan dipalsukan menjadi nol pada analisis.
* Retensi lokal dibatasi hingga 12 sesi dan 600 sampel terbaru per sesi (sekitar 50 menit pada interval 5 detik); saat kuota WebView penuh, sesi lama yang sudah selesai dipangkas sebelum sesi aktif.
* Ekspor CSV tetap mencakup data mentah yang tersimpan. Seluruh fungsi bersifat read-only.


## Fitur 2.2.0 — Charge / Discharge Session Logger

* Perekaman otomatis sesi Charging dan Discharging saat dashboard aktif dan telemetry root berjalan.
* Sampel tiap 30 detik mencakup SOC, SOH, cycle count, tegangan/arus/daya baterai, USB input voltage/current/power, suhu baterai, dan tipe charger/PD/QC yang diekspos perangkat.
* Riwayat sesi terpisah ketika status berubah atau telemetry terputus lebih dari 2 menit; grafik SOC dan suhu serta ringkasan durasi, perubahan SOC, daya input, dan rentang suhu.
* Maksimal 24 sesi dan 300 sampel per sesi, tersimpan lokal; ekspor CSV untuk analisis.
* Tidak berjalan di background dan tidak mengarang data sensor yang tidak tersedia. Logger ini sendiri tidak mengubah batas atau perilaku charging.


## Fitur 2.3.0 — Data Vault (Backup / Restore)

* Backup JSON tunggal untuk battery history, performance sessions, dan charge/discharge sessions.
* Restore memvalidasi format, versi skema, jumlah sesi/sampel, dan ukuran file (maksimal 10 MB) sebelum mengganti riwayat lokal.
* Restore mencoba mengembalikan nilai lama jika penulisan salah satu dataset gagal karena kuota penyimpanan.
* Ringkasan jumlah sampel dan estimasi ukuran backup ditampilkan di tab Logs.
* Seluruh backup dibuat lokal di perangkat; tidak ada upload atau sinkronisasi server.


## Fitur 2.4.0 — Mini HUD Material You Layout & Controls

* HUD Clean mendapat surface bergaya Material You dengan sudut membulat, kontras pastel, dan kartu metrik yang lebih rapi.
* Mode MINI menyajikan metrik dalam dua kolom dan dua baris; mode FULL memakai pasangan kolom CPU/GPU, RAM/Power, dan Temperature/Battery; mode STRIP menjadi satu baris ringkas.
* Area judul diperlebar menjadi drag handle yang lebih mudah disentuh. Area data tetap mendukung drag satu jari dan pinch dua jari untuk resize.
* Posisi dan ukuran HUD disimpan lokal dan dipulihkan saat service dimulai lagi.
* Drag/resize selalu dibatasi ke area layar yang tersedia sehingga HUD tidak mudah terseret keluar layar; perubahan ukuran juga mengoreksi posisi.
* Perubahan hanya memengaruhi tampilan overlay, tidak mengubah kebijakan CPU/GPU/thermal atau charging.


## Patch 2.4.1 — Dynamic Material You Colors

* Clean HUD resolves Android system dynamic accent and neutral colors on Android 12+ (API 31+) using system palette resources.
* Older Android versions use a consistent fallback palette.
* Clean theme selection is remembered across HUD service restarts.
* No changes to telemetry collection or system tuning behavior.


## Fitur 2.5.0 — Charge Power Flow Analytics

* Charge/discharge session summary now compares USB input power with battery-side power, including average/peak values.
* Shows estimated battery-to-USB power ratio for charging sessions only when both sysfs measurements are plausible and available.
* Adds SOC percentage change per elapsed hour and exports the estimated ratio to CSV.
* Ratio is explicitly an estimate from device sysfs readings, not laboratory charger efficiency; system power consumption and sensor quality can affect it.
* Read-only; no charging policy or hardware setting is changed.


## Fitur 2.6.0 — Telemetry Quality & Sensor Coverage

* Rolling 30-minute sample window (up to 180 samples, one per 10 seconds) for source availability.
* Coverage for battery, USB input, CPU delta counters, GPU clock, RAM, storage, and thermal zones.
* Average sysfs node count and sample interval average/maximum.
* Coverage is explicitly source availability, not sensor accuracy. GPU availability requires a readable clock node; USB requires voltage and current; CPU requires a ready delta sample.
* Quality window is in-memory only and is not added to backup exports. Read-only diagnostics.


## Fitur 2.7.0 — Root Diagnostics & Safe Write Controls

* Root Diagnostics memeriksa UID root, status SELinux, akses baca/tulis node CPU cpufreq, serta ketersediaan beberapa sumber sistem.
* Storage I/O Test menulis dan membaca file sementara 4 MiB hanya di direktori cache privat aplikasi, menghitung SHA-256, lalu menghapus file tersebut.
* Pengubahan CPU governor dan batas frekuensi meminta konfirmasi eksplisit sebelum penulisan; node harus terdeteksi dan nilai harus didukung kernel.
* Nilai CPU yang diubah dicadangkan di memori sesi aplikasi dan dapat dikembalikan melalui Restore CPU. Cadangan ini belum persisten setelah proses aplikasi dihentikan.
* GPU clock, thermal sensor, thermal limit, charging policy, dan partisi storage tetap tidak ditulis.
* Akses root tidak dapat diberikan diam-diam oleh aplikasi: KernelSU/Magisk harus menampilkan prompt dan pengguna menyetujui Battery Monitor Pro.
* Tes I/O adalah benchmark ringan pada cache privat, bukan benchmark UFS mentah; hasil dipengaruhi cache, enkripsi, beban sistem, dan kondisi storage.


## Fitur 2.8.0 — Memory & Swap Telemetry Repair

* Memperbaiki parser `/proc/meminfo`: record Linux berbentuk `Key: value` sebelumnya tidak memiliki tanda `=`, sehingga dibuang parser dan seluruh RAM tampil 0.
* Memperbaiki pemetaan kolom `/proc/swaps`: sekarang mengambil filename, size, used, dan priority; UI menampilkan used/total dalam urutan yang benar.
* Statistik ZRAM tetap memakai field `mm_stat` dalam byte, dengan perhitungan rasio berdasarkan mem_used_total. Nilai tidak disamakan dengan ukuran disk virtual.
* Tidak melakukan perubahan konfigurasi swap/ZRAM secara otomatis. Penulisan ke parameter kernel perlu validasi khusus per perangkat dan pemulihan.
* Pengujian perlu dilakukan di perangkat fisik; nilai RAM, swap, ZRAM dan storage harus dibandingkan dengan `/proc/meminfo`, `/proc/swaps`, `/sys/block/zram0/mm_stat`, dan `/proc/partitions`.


## Fitur 2.9.0 — Memory Test Lab

* Benchmark alokasi heap aplikasi dengan pola data deterministik, checksum, durasi, dan throughput.
* Batas alokasi maksimum 48 MiB atau 1/12 heap maksimum aplikasi; menyesuaikan batas heap runtime.
* Semua blok memori dilepas setelah pengujian dan hasil heap sesudah test dilaporkan.
* Tidak memerlukan root dan tidak menulis ke RAM kernel, ZRAM, SWAP, PSI, atau parameter sistem.
* Hasil adalah benchmark heap proses aplikasi, bukan bandwidth RAM fisik dan bukan stress test seluruh perangkat.


## BatteryMonitorPro 3.0.0 — Consolidated System Lab

### Memory Test Lab
* Bounded app heap allocation/integrity benchmark, deterministic data pattern, checksum, elapsed time, throughput, and heap before/after.
* Allocation is capped at 48 MiB or 1/12 of the runtime maximum heap. This measures app-process heap behavior, not physical RAM bandwidth or whole-device stress.

### Storage Read / Write Benchmark
* Sequential write, fsync, read-back, SHA-256, and cleanup verification.
* 16 MiB standard and 64 MiB extended test, stored only in app-private cache.
* Results include an explicit warning that Android filesystem/cache layers affect the measured throughput; this is not raw UFS silicon throughput.

### Root and CPU controls
* Root grant remains explicitly approved by the user's root manager (KernelSU/Magisk).
* CPU governor and frequency changes remain limited to discovered cpufreq policies, kernel-advertised values, confirmation, and session restore.
* GPU and thermal protection are never modified.

### ZRAM diagnostics and guarded write
* Read algorithm list/current selection, disksize, active swap status, and mm_stat.
* Algorithm changes are allowed only if zRAM is inactive and disksize is zero, with kernel-supported algorithm validation and read-back verification.
* The app never automatically runs swapoff, resets zRAM, changes disksize, or writes to thermal/charging controls.

### Safety / testing
* Storage writes are limited to temporary app-private cache files and deleted after test.
* Root writes are explicit, constrained to documented sysfs nodes, and require user confirmation.
* CI build does not replace real-device validation. Validate on the target device before relying on results or tuning.


## BatteryMonitorPro 3.2.0 — Device Health & Reliability Center
* Read-only device snapshot: Android/build/kernel/ABI, uptime, MemTotal/MemAvailable, memory PSI, app data storage capacity, battery sysfs indicators, thermal zones, and root connection state.
* Conservative findings explain low available memory/storage and elevated reported battery temperature; unavailable nodes remain unavailable.
* Shareable plain-text report via Android Sharesheet; no automatic upload.
* Memory Test Lab is redesigned as an 8 MiB maximum integrity scan using a reusable 64 KiB buffer, with no forced GC and a dedicated benchmark executor.
* No thermal, charging, CPU/GPU, ZRAM, swap, or partition configuration is modified.
