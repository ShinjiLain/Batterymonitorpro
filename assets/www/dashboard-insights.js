(function () {
  "use strict";
  var metrics = window.BmpMetrics;
  var originalTelemetry = window.onTelemetry;
  var byId = function (id) { return document.getElementById(id); };
  var history = [], hours = 1, metric = "soc", lastSampleAt = 0, lastBasic = null;
  var storageKey = "bmp_basic_trend_v1", residencySignature = "", resizeTimer;
  try {
    var saved = JSON.parse(localStorage.getItem(storageKey) || "[]");
    history = metrics.recent(saved, Date.now(), metrics.DAY);
  } catch (ignored) {}

  function text(id, value) {
    var node = byId(id);
    if (node && node.textContent !== String(value)) node.textContent = value;
  }
  function formatted(value, digits, unit) {
    var n = metrics.number(value);
    return n === null ? "—" : n.toFixed(digits) + unit;
  }
  function gib(value) {
    var n = metrics.number(value);
    return n === null ? "—" : (n / 1073741824).toFixed(1) + " GiB";
  }
  function uptime(value) {
    var n = metrics.number(value);
    if (n === null) return "—";
    var minutes = Math.floor(n / 60000);
    return Math.floor(minutes / 1440) + " hari " + Math.floor(minutes % 1440 / 60) + " jam " + minutes % 60 + " mnt";
  }
  function thermal(value) {
    var labels = ["Normal", "Ringan", "Sedang", "Berat", "Kritis", "Darurat", "Shutdown"];
    var n = metrics.number(value);
    return n === null || !labels[n] ? "—" : labels[n];
  }
  function saveHistory() {
    try { localStorage.setItem(storageKey, JSON.stringify(history)); return true; }
    catch (ignored) { text("basicFeedback", "Penyimpanan lokal penuh. Salin CSV untuk menyimpan tren."); return false; }
  }
  function drawTrend() {
    var canvas = byId("basicChart");
    if (!canvas || !document.body.classList.contains("basic-mode")) return;
    var width = Math.max(240, canvas.getBoundingClientRect().width || 300), height = 170;
    var dpr = window.devicePixelRatio || 1;
    canvas.width = Math.round(width * dpr);
    canvas.height = Math.round(height * dpr);
    var ctx = canvas.getContext("2d");
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.fillStyle = "#0a121c"; ctx.fillRect(0, 0, width, height);
    var now = Date.now(), duration = hours * 3600000;
    var points = metrics.recent(history, now, duration), stats = metrics.stats(points, metric);
    text("basicCount", points.length + " sampel");
    var unit = metric === "soc" ? "%" : " °C";
    if (!stats) {
      ctx.fillStyle = "#9aacc0"; ctx.font = "12px sans-serif";
      ctx.fillText("Menunggu sampel tren", 14, 85);
      text("basicChartStats", "Belum ada data untuk rentang ini.");
      return;
    }
    var low = metric === "soc" ? 0 : Math.floor(stats.min - 2);
    var high = metric === "soc" ? 100 : Math.ceil(stats.max + 2);
    var left = 38, right = width - 10, top = 14, bottom = height - 24;
    ctx.font = "10px sans-serif";
    for (var i = 0; i <= 4; i++) {
      var y = top + (bottom - top) * i / 4;
      ctx.strokeStyle = "#26384c"; ctx.beginPath(); ctx.moveTo(left, y); ctx.lineTo(right, y); ctx.stroke();
      ctx.fillStyle = "#9aacc0"; ctx.fillText((high - (high - low) * i / 4).toFixed(0), 5, y + 3);
    }
    ctx.strokeStyle = metric === "soc" ? "#55d7f2" : "#fb923c";
    ctx.lineWidth = 2; ctx.beginPath();
    var previous = null;
    points.forEach(function (point) {
      var value = metrics.number(point[metric]);
      if (value === null) { previous = null; return; }
      var x = left + (point.ts - (now - duration)) / duration * (right - left);
      var y = bottom - (Math.max(low, Math.min(high, value)) - low) / (high - low) * (bottom - top);
      if (!previous || point.ts - previous > 180000) ctx.moveTo(x, y);
      else ctx.lineTo(x, y);
      previous = point.ts;
      ctx.fillStyle = ctx.strokeStyle; ctx.fillRect(x - 1.5, y - 1.5, 3, 3);
    });
    ctx.stroke();
    ctx.fillStyle = "#9aacc0";
    ctx.fillText(new Date(now - duration).toLocaleTimeString([], {hour:"2-digit", minute:"2-digit"}), left, height - 7);
    var end = new Date(now).toLocaleTimeString([], {hour:"2-digit", minute:"2-digit"});
    ctx.fillText(end, right - ctx.measureText(end).width, height - 7);
    text("basicChartStats", "Min " + stats.min.toFixed(1) + unit + " · Maks " + stats.max.toFixed(1) + unit);
  }

  function renderBasic(data) {
    if (!document.body.classList.contains("basic-mode")) {
      document.body.classList.remove("root-mode");
      document.body.classList.add("basic-mode");
      window.switchTab("home");
    }
    lastBasic = data;
    text("basicPause", document.querySelector('.pbtn[data-ms="0"].active') ? "Lanjutkan pembaruan" : "Jeda pembaruan");
    text("rootPill", "Aktifkan root");
    byId("rootPill").className = "pill warn btn";
    byId("liveDot").className = "dot warn";
    text("statusPill", data.status || "Tidak diketahui");
    text("sysfsPill", "API Android");
    text("devPill", data.model || "Android");
    text("gradeChip", "BASIC");
    text("basicSoc", formatted(data.soc, 0, "%"));
    text("basicStatus", data.status || "Tidak diketahui");
    byId("basicProgress").value = metrics.number(data.soc) === null ? 0 : data.soc;
    text("basicTemp", formatted(data.temperatureC, 1, " °C"));
    text("basicVoltage", formatted(data.voltageV, 3, " V"));
    text("basicCurrent", formatted(data.currentMa, 0, " mA"));
    text("basicPower", formatted(data.powerW, 2, " W"));
    text("basicCharge", formatted(data.chargeMah, 0, " mAh"));
    text("basicHealth", data.health || "—");
    text("basicRam", gib(data.memoryAvailableBytes) + " / " + gib(data.memoryTotalBytes));
    text("basicStorage", gib(data.storageAvailableBytes) + " / " + gib(data.storageTotalBytes));
    text("basicHz", formatted(data.refreshHz, 0, " Hz"));
    text("basicSaver", typeof data.powerSaver !== "boolean" ? "—" : data.powerSaver ? "Aktif" : "Nonaktif");
    text("basicThermal", thermal(data.thermalStatus));
    text("basicUptime", uptime(data.uptimeMs));
    var updated = metrics.append(history, {ts: data.timestamp || Date.now(), soc: data.soc,
      temperatureC: data.temperatureC, voltageV: data.voltageV, currentMa: data.currentMa, powerW: data.powerW});
    var changed = updated.length !== history.length || (updated.length && history.length &&
      updated[updated.length - 1].ts !== history[history.length - 1].ts);
    history = updated;
    if (changed) { saveHistory(); drawTrend(); }
    else if (!byId("basicChartStats").textContent) drawTrend();
  }

  function renderResidency(data) {
    var body = byId("cpuResidencyBody");
    if (!body) return;
    var policies = (((data.hardware || {}).cpuResidency) || []);
    var signature = JSON.stringify(policies);
    if (signature === residencySignature) return;
    residencySignature = signature;
    body.textContent = "";
    if (!policies.length) {
      body.textContent = "Counter time_in_state tidak tersedia atau sampel delta belum cukup.";
      return;
    }
    policies.forEach(function (policy) {
      var section = document.createElement("div"); section.className = "residency-policy";
      var heading = document.createElement("div"); heading.className = "residency-title";
      var title = document.createElement("span"); title.textContent = policy.name;
      var interval = document.createElement("small"); interval.textContent = (policy.intervalMs / 1000).toFixed(1) + " dtk";
      heading.append(title, interval); section.appendChild(heading);
      (policy.bins || []).slice(0, 4).forEach(function (bin) {
        var row = document.createElement("div"); row.className = "residency-row";
        var label = document.createElement("span"); label.textContent = bin.mhz.toFixed(0) + " MHz";
        var bar = document.createElement("progress"); bar.max = 100; bar.value = bin.percent;
        bar.setAttribute("aria-label", label.textContent);
        var pct = document.createElement("span"); pct.textContent = bin.percent.toFixed(1) + "%";
        row.append(label, bar, pct); section.appendChild(row);
      });
      body.appendChild(section);
    });
    var note = document.createElement("p"); note.className = "basic-hint";
    note.textContent = "Empat frekuensi dengan waktu terlama per policy. Persentase dihitung dari delta counter kernel pada interval sampel.";
    body.appendChild(note);
  }

  function freshness() {
    if (document.hidden) return;
    var paused = document.querySelector('.pbtn[data-ms="0"].active');
    var age = lastSampleAt ? Math.max(0, Math.floor((Date.now() - lastSampleAt) / 1000)) : null;
    text("sampleFreshness", paused ? "Polling dijeda" : age === null ? "Menunggu sampel"
      : age > 15 ? "Sampel terakhir " + age + " dtk lalu · data mungkin tertunda"
      : "Diperbarui " + age + " dtk lalu");
  }

  window.onTelemetry = function (data) {
    if (!data) return;
    lastSampleAt = Date.now();
    freshness();
    if (data.mode === "BASIC") { renderBasic(data); return; }
    document.body.classList.remove("basic-mode");
    document.body.classList.toggle("root-mode", data.mode === "LIVE");
    if (typeof originalTelemetry === "function") originalTelemetry(data);
    if (data.mode !== "DEMO" && !window.__catalogOpen) renderResidency(data);
    var actual = data.meta && metrics.number(data.meta.activeHz);
    document.querySelectorAll("#hzBar [data-hz]").forEach(function (button) {
      button.classList.toggle("active", actual !== null && Number(button.dataset.hz) === actual);
    });
  };

  document.querySelectorAll("#basicDashboard [data-metric], #basicDashboard [data-hours]").forEach(function (button) {
    button.addEventListener("click", function () {
      if (button.dataset.metric) {
        metric = button.dataset.metric;
        document.querySelectorAll("#basicDashboard [data-metric]").forEach(function (b) {
          b.setAttribute("aria-pressed", String(b === button));
        });
      } else {
        hours = Number(button.dataset.hours);
        document.querySelectorAll("#basicDashboard [data-hours]").forEach(function (b) {
          b.setAttribute("aria-pressed", String(b === button));
        });
      }
      drawTrend();
    });
  });
  byId("basicPause").addEventListener("click", function () {
    window.togglePause();
    text("basicPause", document.querySelector('.pbtn[data-ms="0"].active') ? "Lanjutkan pembaruan" : "Jeda pembaruan");
  });
  byId("basicCopy").addEventListener("click", function () {
    if (!history.length) { text("basicFeedback", "Belum ada tren untuk disalin."); return; }
    var csv = metrics.csv(history);
    if (window.AndroidBridge && AndroidBridge.copyText) {
      AndroidBridge.copyText(csv); text("basicFeedback", "CSV disalin ke clipboard.");
    } else if (navigator.clipboard) {
      navigator.clipboard.writeText(csv).then(function () { text("basicFeedback", "CSV disalin ke clipboard."); },
        function () { text("basicFeedback", "Clipboard tidak tersedia."); });
    } else text("basicFeedback", "Clipboard tidak tersedia.");
  });
  byId("basicClear").addEventListener("click", function () {
    if (!confirm("Hapus seluruh tren mode dasar yang tersimpan?")) return;
    history = []; saveHistory(); drawTrend(); text("basicFeedback", "Tren dihapus.");
  });
  window.addEventListener("resize", function () {
    clearTimeout(resizeTimer); resizeTimer = setTimeout(drawTrend, 150);
  });
  setInterval(freshness, 3000);
})();
