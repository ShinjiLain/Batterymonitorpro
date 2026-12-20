(function () {
  "use strict";
  var M = window.BatteryLabMetrics;
  var id = function (s) { return document.getElementById(s); };
  var key = "bmp_lab_samples_v1", settingsKey = "bmp_lab_settings_v1";
  var points = [], options = {target: 80, floor: 20, temp: 40}, hours = 24;
  var opened = false, returnFocus = null, lastSignature = "", storageWarning = false;
  try {
    var saved = JSON.parse(localStorage.getItem(key) || "[]");
    if (Array.isArray(saved)) points = saved.filter(function (p) {
      return p && M.num(p.ts) !== null && p.ts <= Date.now() && p.ts >= Date.now() - M.DAY;
    }).sort(function (a, b) { return a.ts - b.ts; }).slice(-1500);
    var config = JSON.parse(localStorage.getItem(settingsKey) || "{}");
    if (config.target >= 50 && config.target <= 100) options.target = Number(config.target);
    if (config.floor >= 1 && config.floor <= 49) options.floor = Number(config.floor);
    if (config.temp >= 30 && config.temp <= 60) options.temp = Number(config.temp);
  } catch (ignored) {}

  function syncActionOptions() {
    options.target = Number(BmpActionPrefs.get("lab_target"));
    options.floor = Number(BmpActionPrefs.get("lab_floor"));
    options.temp = Number(BmpActionPrefs.get("lab_temp"));
    hours = Number(BmpActionPrefs.get("lab_range"));
    id("labRange").value = String(hours);
    id("labMetric").value = BmpActionPrefs.get("lab_metric");
    try { localStorage.setItem(settingsKey, JSON.stringify(options)); } catch (ignored) {}
    if (opened) {
      id("labTarget").value = options.target; id("labFloor").value = options.floor;
      id("labTemp").value = options.temp; render();
    }
  }
  syncActionOptions();
  document.addEventListener("bmp-action-change", function (event) {
    if (event.detail.id.indexOf("lab_") === 0) syncActionOptions();
  });

  function save() {
    try {
      localStorage.setItem(key, JSON.stringify(points));
      storageWarning = false;
    } catch (ignored) {
      // Keep a shorter history if the shared WebView storage is nearly full.
      points = points.slice(-360);
      try { localStorage.setItem(key, JSON.stringify(points)); }
      catch (again) { storageWarning = true; }
    }
  }
  function el(tag, content, cls) {
    var node = document.createElement(tag);
    if (content !== undefined && content !== null) node.textContent = String(content);
    if (cls) node.className = cls;
    return node;
  }
  function fmt(n, digits, unit) {
    return M.num(n) === null ? "Belum tersedia" : Number(n).toFixed(digits) + (unit || "");
  }
  function duration(n) {
    if (M.num(n) === null) return "Perlu ≥5 menit data dengan perubahan SOC";
    if (n === 0) return "Target tercapai";
    if (n < 60) return Math.round(n) + " menit";
    return Math.floor(n / 60) + " jam " + Math.round(n % 60) + " menit";
  }
  function sessionText(s) {
    if (!s) return "Belum ada sesi";
    return (s.kind === "charge" ? "Isi daya" : "Pemakaian") + " · "
      + new Date(s.start).toLocaleString() + " · " + Math.round(s.minutes) + " menit"
      + " · ΔSOC " + fmt(s.delta, 1, "%") + " · " + fmt(s.wh, 2, " Wh");
  }
  function card(number, title, root, lines, note) {
    var box = el("article", null, "lab-card");
    var head = el("div", null, "lab-card-head");
    head.appendChild(el("span", String(number).padStart(2, "0"), "lab-number"));
    head.appendChild(el("h3", title));
    if (root) head.appendChild(el("span", "ROOT", "lab-root"));
    box.appendChild(head);
    lines.forEach(function (line) { box.appendChild(el("div", line, "lab-line")); });
    if (note) box.appendChild(el("p", note, "lab-note"));
    return box;
  }
  function drawChart(a) {
    var canvas = id("labChart"), metric = id("labMetric").value;
    var labels = {soc:"%", temp:"°C", power:"W", cpuSpread:"poin", gpu:"%", zram:"×"};
    var unit = labels[metric], values = a.map(function (p) { return M.num(p[metric]); })
      .filter(function (v) { return v !== null; });
    var w = Math.max(250, canvas.getBoundingClientRect().width || 300), h = 170, dpr = window.devicePixelRatio || 1;
    canvas.width = Math.round(w * dpr); canvas.height = Math.round(h * dpr);
    var ctx = canvas.getContext("2d"); ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.fillStyle = "#0a121c"; ctx.fillRect(0, 0, w, h);
    if (!values.length) {
      ctx.fillStyle = "#a4b5c9"; ctx.font = "12px sans-serif"; ctx.fillText("Belum ada data metrik", 12, 85);
      id("labChartSummary").textContent = "Belum tersedia"; return;
    }
    var lo = Math.min.apply(null, values), hi = Math.max.apply(null, values);
    var pad = Math.max((hi - lo) * .12, .5), min = lo - pad, max = hi + pad;
    var left = 42, right = w - 10, top = 12, bottom = h - 22;
    ctx.font = "10px sans-serif";
    for (var i = 0; i <= 4; i++) {
      var y = top + (bottom - top) * i / 4;
      ctx.strokeStyle = "#26384c"; ctx.beginPath(); ctx.moveTo(left,y); ctx.lineTo(right,y); ctx.stroke();
      ctx.fillStyle = "#a4b5c9"; ctx.fillText((max - (max-min)*i/4).toFixed(1), 2, y+3);
    }
    ctx.strokeStyle = "#55d7f2"; ctx.lineWidth = 2; ctx.beginPath();
    var previous = null, end = Date.now(), span = hours * 3600000;
    a.forEach(function (p) {
      var v = M.num(p[metric]);
      if (v === null) { previous = null; return; }
      var x = left + (p.ts - (end - span)) / span * (right - left);
      var y = bottom - (v - min) / (max - min) * (bottom - top);
      if (previous === null || p.ts - previous > 180000) ctx.moveTo(x,y); else ctx.lineTo(x,y);
      previous = p.ts; ctx.fillStyle = "#55d7f2"; ctx.fillRect(x-1.5,y-1.5,3,3);
    });
    ctx.stroke();
    id("labChartSummary").textContent = "Min " + lo.toFixed(1) + " " + unit + " · Maks " + hi.toFixed(1) + " " + unit;
  }
  function render() {
    if (!opened) return;
    var now = Date.now();
    var a = points.filter(function (p) { return p.ts >= now - hours * 3600000 && p.ts <= now; });
    drawChart(a);
    var m = M.analyze(a, options), stale = !a.length || now - a[a.length - 1].ts > 180000;
    var grid = id("labGrid"); grid.textContent = "";
    function add(n, title, root, lines, note) { grid.appendChild(card(n, title, root, lines, note)); }
    add(1, "Estimasi target isi", false, [stale ? "Data terbaru belum tersedia" : duration(m.chargeEta)],
      "Proyeksi dari perubahan SOC hingga 30 menit terakhir. Kecepatan pengisian dapat berubah.");
    add(2, "Estimasi batas cadangan", false, [stale ? "Data terbaru belum tersedia" : duration(m.drainEta)],
      "Perkiraan saat pemakaian mencapai batas cadangan.");
    add(3, "Jurnal sesi otomatis", false, m.sessions.slice(-5).reverse().map(sessionText).length
      ? m.sessions.slice(-5).reverse().map(sessionText) : ["Belum ada sesi"],
      "Sesi dipisahkan saat status berubah atau data terputus lebih dari 3 menit.");
    var compare = m.lastSession && m.previous ? [
      "Durasi " + fmt(m.lastSession.minutes - m.previous.minutes, 1, " menit"),
      "Energi " + (m.lastSession.wh === null || m.previous.wh === null ? "Belum tersedia" : fmt(m.lastSession.wh - m.previous.wh, 2, " Wh"))
    ] : ["Perlu dua sesi sejenis"];
    add(4, "Bandingkan dua sesi", false, compare, "Selisih sesi terakhir terhadap sesi sebelumnya dengan jenis yang sama.");
    add(5, "Paparan suhu", false, [fmt(m.exposureMinutes, 1, " menit ≥ ambang"),
      fmt(m.tempMinutes, 1, " menit terukur")], "Estimasi memakai suhu rata-rata dua sampel berurutan.");
    add(6, "Rentang SOC", false, ["Terendah " + fmt(m.socMin, 1, "%"), "Tertinggi " + fmt(m.socMax, 1, "%")]);
    add(7, "Distribusi daya sesi", false, ["Median " + fmt(m.powerMedian, 2, " W"),
      "P95 " + fmt(m.powerP95, 2, " W")], "Daya baterai pada sesi terakhir, berdasarkan sampel yang tersedia.");
    add(8, "Perubahan daya pengisian", false, [fmt(m.taper, 1, "% dari puncak")],
      "Median tiga sampel daya terakhir dibanding puncak sesi isi terakhir. Penurunan daya memiliki banyak penyebab.");
    add(9, "Profil pemakaian per jam", false, m.hourly.length ? m.hourly.slice(0, 4).map(function (h) {
      return String(h.hour).padStart(2, "0") + ":00 · " + fmt(h.rate, 1, "%/jam");
    }) : ["Perlu ≥5 menit pemakaian per jam"], "Jam dengan laju penurunan SOC tertinggi dalam rentang terpilih.");
    add(10, "Cakupan data", false, [fmt(m.observedMinutes, 1, " menit tercatat"),
      fmt(m.gapMinutes, 1, " menit jeda"), a.length + " sampel"], "Jeda di atas 3 menit dikeluarkan dari perhitungan.");
    add(11, "Ketimpangan beban CPU", true, ["P95 selisih core " + fmt(m.cpuP95, 1, " poin")],
      "Selisih penggunaan core tersibuk dan paling ringan per sampel root.");
    add(12, "Distribusi GPU busy", true, ["Median " + fmt(m.gpuMedian, 1, "%"),
      "P95 " + fmt(m.gpuP95, 1, "%")], "Memerlukan counter busy GPU yang valid.");
    add(13, "Peringkat zona termal", true, m.zones.length ? m.zones.slice(0, 5).map(function (z) {
      return z.name + " · puncak " + fmt(z.peak, 1, " °C") + " · terakhir " + fmt(z.latest, 1, " °C");
    }) : ["Zona termal belum tersedia"], "Zona diurutkan berdasarkan suhu puncak dalam rentang.");
    add(14, "Laju I/O per perangkat", true, m.disks.length ? m.disks.map(function (d) {
      return d.name + " · baca " + fmt(d.read, 2, " MiB/s") + " · tulis " + fmt(d.write, 2, " MiB/s");
    }) : ["Perlu dua counter disk berurutan"], "Laju dari delta counter kernel. Perangkat dapat saling tumpang tindih.");
    add(15, "Tren rasio ZRAM", true, ["Terakhir " + fmt(m.zramLatest, 2, "×"),
      "Median " + fmt(m.zramMedian, 2, "×")], "Data asli dibagi memori yang digunakan ZRAM.");
    id("labSummary").textContent = a.length + " sampel · " + hours + " jam"
      + (storageWarning ? " · Penyimpanan penuh, tren hanya di memori" : "");
  }
  function open() {
    if (opened) return;
    opened = true; returnFocus = document.activeElement;
    id("batteryLab").hidden = false;
    document.body.classList.add("lab-open");
    id("labTarget").value = options.target; id("labFloor").value = options.floor; id("labTemp").value = options.temp;
    render(); id("labClose").focus();
  }
  function close() {
    if (!opened) return;
    opened = false; id("batteryLab").hidden = true;
    document.body.classList.remove("lab-open");
    if (returnFocus && returnFocus.focus) returnFocus.focus();
  }
  document.querySelectorAll("[data-open-battery-lab]").forEach(function (b) { b.addEventListener("click", open); });
  id("labClose").addEventListener("click", close);
  var oldBack = window.handleBack;
  window.handleBack = function () { if (opened) { close(); return true; } return oldBack ? oldBack() : false; };
  document.addEventListener("keydown", function (e) {
    if (!opened) return;
    if (e.key === "Escape") { e.preventDefault(); close(); }
    if (e.key === "Tab") {
      var list = Array.prototype.slice.call(id("batteryLab").querySelectorAll("button,input,select"));
      if (!list.length) return;
      if (e.shiftKey && document.activeElement === list[0]) { e.preventDefault(); list[list.length - 1].focus(); }
      else if (!e.shiftKey && document.activeElement === list[list.length - 1]) { e.preventDefault(); list[0].focus(); }
    }
  });
  [["labTarget", "target", 50, 100], ["labFloor", "floor", 1, 49], ["labTemp", "temp", 30, 60]]
    .forEach(function (setting) {
      id(setting[0]).addEventListener("change", function () {
        var n = Number(this.value);
        options[setting[1]] = isFinite(n) ? Math.max(setting[2], Math.min(setting[3], n)) : options[setting[1]];
        this.value = options[setting[1]];
        BmpActionPrefs.set("lab_" + setting[1], this.value);
        try { localStorage.setItem(settingsKey, JSON.stringify(options)); } catch (ignored) {}
        render();
      });
    });
  id("labRange").addEventListener("change", function () { hours = Number(this.value) || 24; BmpActionPrefs.set("lab_range", hours); render(); });
  id("labMetric").addEventListener("change", function () { BmpActionPrefs.set("lab_metric", this.value); render(); });
  window.addEventListener("resize", function () { if (opened) render(); });
  id("labClear").addEventListener("click", function () {
    if (!confirm("Hapus riwayat Battery Lab lokal?")) return;
    points = []; save(); render();
  });
  id("labCopy").addEventListener("click", function () {
    if (!points.length) { id("labSummary").textContent = "Belum ada sampel."; return; }
    if (window.AndroidBridge && AndroidBridge.copyText) AndroidBridge.copyText(M.csv(points));
    else id("labSummary").textContent = "Salin CSV tersedia di aplikasi Android.";
  });
  var previousTelemetry = window.onTelemetry;
  window.onTelemetry = function (data) {
    if (data && (data.mode === "BASIC" || data.mode === "LIVE")) {
      var sig = data.mode + ":" + String(data.status || "");
      var last = points[points.length - 1], now = M.num(data.timestamp);
      if (!last || now === null || now < last.ts || now - last.ts >= M.MINUTE || sig !== lastSignature) {
        var next = M.append(points, M.normalize(data));
        if (next.length && (!last || next[next.length - 1] !== last)) {
          points = next; save(); if (opened) render();
        }
      }
      lastSignature = sig;
    }
    if (previousTelemetry) previousTelemetry(data);
  };
})();
