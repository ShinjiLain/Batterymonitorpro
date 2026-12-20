(function (root, factory) {
  var data = factory();
  if (typeof module === "object" && module.exports) module.exports = data;
  else root.MonitorCatalogDefinitions = data;
})(typeof window !== "undefined" ? window : this, function () {
  "use strict";
  var all = [];
  function group(root, category, rows) {
    rows.forEach(function (r) {
      var index = all.filter(function (d) { return d.root === root; }).length + 1;
      all.push({id:(root?"r":"n")+String(index).padStart(2,"0"),root:root,category:category,
        title:r[0],field:r[1],op:r[2],unit:r[3],threshold:r[4]});
    });
  }
  group(false,"SOC",[
    ["SOC terakhir","soc","last","%"],
    ["SOC terendah","soc","min","%"],
    ["SOC tertinggi","soc","max","%"],
    ["Perubahan SOC","soc","delta","poin"],
    ["Rata-rata SOC","soc","mean","%"],
    ["Tren SOC per jam","soc","slope","poin/jam"],
    ["Laju isi sesi berjalan","soc","chargeSlope","poin/jam"],
    ["Laju pemakaian sesi berjalan","soc","drainSlope","poin/jam"],
    ["Waktu SOC tinggi","soc","aboveTime","menit",80],
    ["Waktu SOC rendah","soc","belowTime","menit",20]
  ]);
  group(false,"Suhu",[
    ["Suhu terakhir","temp","last","°C"],
    ["Suhu minimum","temp","min","°C"],
    ["Suhu maksimum","temp","max","°C"],
    ["Median suhu","temp","p50","°C"],
    ["P95 suhu","temp","p95","°C"],
    ["Rentang suhu","temp","range","°C"],
    ["Tren suhu per jam","temp","slope","°C/jam"],
    ["Waktu suhu tinggi","temp","aboveTime","menit",40]
  ]);
  group(false,"Listrik",[
    ["Tegangan terakhir","voltage","last","V"],
    ["Tegangan minimum","voltage","min","V"],
    ["Tegangan maksimum","voltage","max","V"],
    ["Median tegangan","voltage","p50","V"],
    ["Perubahan tegangan","voltage","delta","V"],
    ["Arus terakhir","current","last","mA"],
    ["Median arus","current","p50","mA"],
    ["Puncak besar arus","current","absmax","mA"],
    ["Daya terakhir","power","last","W"],
    ["Rata-rata daya","power","mean","W"],
    ["P95 daya","power","p95","W"],
    ["Muatan tersisa","charge","last","mAh"]
  ]);
  group(false,"Sesi",[
    ["Energi tersisa dari API","energy","last","Wh"],
    ["Energi saat mengisi","power","energyCharge","Wh"],
    ["Energi saat memakai","power","energyDrain","Wh"],
    ["Jumlah sesi isi","soc","chargeCount","sesi"],
    ["Jumlah sesi pakai","soc","drainCount","sesi"],
    ["Durasi rata-rata isi","soc","chargeDuration","menit"],
    ["Durasi rata-rata pakai","soc","drainDuration","menit"],
    ["ETA target isi","soc","etaCharge","menit",80],
    ["ETA batas cadangan","soc","etaDrain","menit",20],
    ["Median daya dalam rentang","power","p50","W"]
  ]);
  group(false,"Perangkat",[
    ["RAM tersedia","ram","last","B"],
    ["Waktu memori rendah","lowMemory","fraction","%"],
    ["Penyimpanan tersedia","storage","last","B"],
    ["Perubahan ruang bebas","storage","delta","B"],
    ["Refresh layar terakhir","hz","last","Hz"],
    ["Perubahan refresh layar","hz","changes","kali"],
    ["Waktu penghemat daya aktif","saver","fraction","%"],
    ["Status termal tertinggi","thermal","max","level"],
    ["Waktu tersambung daya","plugged","fraction","%"],
    ["Cakupan waktu sampel","soc","coverage","%"]
  ]);
  group(true,"CPU",[
    ["Beban CPU terakhir","cpu","last","%"],
    ["Median beban CPU","cpu","p50","%"],
    ["P95 beban CPU","cpu","p95","%"],
    ["Puncak beban CPU","cpu","max","%"],
    ["Waktu CPU sibuk","cpu","aboveTime","menit",80],
    ["Selisih core terakhir","spread","last","poin"],
    ["P95 selisih core","spread","p95","poin"],
    ["Beban tiap core","cores","vector","%"],
    ["Puncak tiap core","cores","vectorPeak","%"],
    ["Core sibuk ≥80%","busyCores","last","core"],
    ["Core ringan ≤10%","idleCores","last","core"],
    ["Load average 1 menit","load0","last",""],
    ["Load average 5 menit","load1","last",""],
    ["Load average 15 menit","load2","last",""],
    ["Frekuensi per cluster","clusterMhz","vector","MHz"],
    ["Rasio frekuensi cluster","clusterPct","vector","%"],
    ["Porsi frekuensi dominan per policy","residency","vector","%"]
  ]);
  group(true,"GPU",[
    ["GPU busy terakhir","gpu","last","%"],
    ["Median GPU busy","gpu","p50","%"],
    ["P95 GPU busy","gpu","p95","%"],
    ["Waktu GPU sibuk","gpu","aboveTime","menit",80],
    ["Clock GPU terakhir","gpuMhz","last","MHz"],
    ["P95 clock GPU","gpuMhz","p95","MHz"],
    ["Clock maksimum GPU","gpuMax","last","MHz"],
    ["Rasio clock GPU","gpuRatio","last","%"],
    ["Perubahan clock GPU","gpuMhz","changes","kali"]
  ]);
  group(true,"Termal",[
    ["Hotspot terakhir","hot","last","°C"],
    ["Puncak hotspot","hot","max","°C"],
    ["Median hotspot","hot","p50","°C"],
    ["Waktu hotspot tinggi","hot","aboveTime","menit",45],
    ["Selisih zona termal","tspread","last","°C"],
    ["Suhu tiap zona","zones","vector","°C"],
    ["Puncak tiap zona","zones","vectorPeak","°C"],
    ["Rata-rata zona terakhir","tavg","last","°C"],
    ["Zona terendah terakhir","tmin","last","°C"],
    ["Status termal tertinggi","tcode","max","level"]
  ]);
  group(true,"Memori",[
    ["RAM terpakai terakhir","ramPct","last","%"],
    ["P95 RAM terpakai","ramPct","p95","%"],
    ["RAM tersedia minimum","ram","min","B"],
    ["Page cache terakhir","cache","last","MiB"],
    ["Puncak dirty memory","dirty","max","MiB"],
    ["Puncak writeback","writeback","max","MiB"],
    ["Reclaimable terakhir","reclaim","last","MiB"],
    ["Shared memory terakhir","shmem","last","MiB"],
    ["Swap terpakai terakhir","swap","last","GiB"],
    ["Puncak persentase swap","swapPct","max","%"],
    ["Median rasio ZRAM","zratio","p50","×"],
    ["Memori dihemat ZRAM","zsaved","last","MiB"]
  ]);
  group(true,"I/O",[
    ["Laju baca per disk","diskRead","vector","MiB/s"],
    ["Laju tulis per disk","diskWrite","vector","MiB/s"]
  ]);
  all.forEach(function (d) {
    if (d.root) {
      var n=Number(d.id.slice(1));
      d.screen=(n===1||n===18||n===37)?"home":(n>=27&&n<=36)?"power":"live";
    }
  });
  return all;
});
