(function () {
  "use strict";
  var M = window.SpeedTestMetrics;
  var panel = document.getElementById("speedTestPanel");
  if (!M || !panel) return;

  var byId = function (id) { return document.getElementById(id); };
  var ARC_LEN = 251.33; // semicircular arc length for r=80
  var STORAGE_KEY = "bmp_speed_tests_v1";
  var opened = false, running = false, returnFocus = null;
  var selectedProfile = "standard";
  var history = [];
  var dlTrace = [], ulTrace = [];
  var powerSamples = [];
  var lastTelemetry = null;

  try {
    var saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || "[]");
    if (Array.isArray(saved)) {
      saved.forEach(function (item) { history = M.appendHistory(history, item); });
    }
  } catch (ignored) {}

  function persistHistory() {
    try {
      history = history.slice(-M.MAX_HISTORY);
      localStorage.setItem(STORAGE_KEY, JSON.stringify(history));
    } catch (ignored) {
      setFeedback("Penyimpanan lokal penuh. Salin CSV untuk menyimpan hasil.");
    }
  }

  function el(tag, text, cls) {
    var node = document.createElement(tag);
    if (text !== undefined && text !== null) node.textContent = String(text);
    if (cls) node.className = cls;
    return node;
  }

  function setText(id, val) {
    var node = byId(id);
    if (node) node.textContent = String(val);
  }

  function setFeedback(msg) {
    setText("stFeedback", msg || "");
  }

  function setGauge(mbps, phase) {
    var arc = byId("stGaugeArc");
    var ratio = M.gaugeRatio(mbps);
    if (arc) {
      arc.style.strokeDasharray = String(ARC_LEN);
      arc.style.strokeDashoffset = String(ARC_LEN * (1 - ratio));
      arc.setAttribute("class", "st-gauge-arc" + (phase === "upload" ? " upload" : (phase === "ping" ? " ping" : "")));
    }
    setText("stBigNum", phase === "ping" ? "···" : M.formatMbps(mbps));
    setText("stBigUnit", phase === "ping" ? "PING" : (phase === "upload" ? "Mbps ↑" : (phase === "download" ? "Mbps ↓" : "Mbps")));
  }

  function drawChart() {
    var canvas = byId("stChart");
    if (!canvas) return;
    var rect = canvas.getBoundingClientRect();
    var w = Math.max(240, rect.width || 320), h = 110, dpr = window.devicePixelRatio || 1;
    canvas.width = Math.round(w * dpr);
    canvas.height = Math.round(h * dpr);
    var ctx = canvas.getContext("2d");
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.fillStyle = "#070d16";
    ctx.fillRect(0, 0, w, h);

    ctx.strokeStyle = "rgba(148,163,184,0.14)";
    ctx.lineWidth = 1;
    for (var g = 1; g < 4; g++) {
      var gy = (h / 4) * g;
      ctx.beginPath(); ctx.moveTo(0, gy); ctx.lineTo(w, gy); ctx.stroke();
    }

    var all = dlTrace.concat(ulTrace);
    if (all.length < 2) {
      ctx.fillStyle = "#8fa3b8";
      ctx.font = "11px sans-serif";
      ctx.fillText("Grafik kecepatan download (biru) & upload (hijau)", 12, 58);
      return;
    }

    var maxVal = 10;
    for (var i = 0; i < all.length; i++) {
      if (all[i] > maxVal) maxVal = all[i] * 1.15;
    }
    function plot(series, color) {
      if (series.length < 2) return;
      ctx.strokeStyle = color;
      ctx.lineWidth = 2.2;
      ctx.beginPath();
      for (var k = 0; k < series.length; k++) {
        var x = 8 + (k / Math.max(1, series.length - 1)) * (w - 16);
        var y = h - 12 - (series[k] / maxVal) * (h - 26);
        if (k === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
      }
      ctx.stroke();
    }
    plot(dlTrace, "#55d7f2");
    plot(ulTrace, "#4ade80");
    ctx.font = "10px sans-serif";
    ctx.fillStyle = "#55d7f2";
    ctx.fillText("↓ DL", 8, 12);
    ctx.fillStyle = "#4ade80";
    ctx.fillText("↑ UL", 44, 12);
    ctx.fillStyle = "#8fa3b8";
    var peakTxt = "skala " + (maxVal / 1.15).toFixed(0) + " Mbps";
    ctx.fillText(peakTxt, w - ctx.measureText(peakTxt).width - 8, 12);
  }

  function renderCapabilities(dl, ul, ping, dlLoaded, ulLoaded, impact) {
    var box = byId("stCapBox");
    if (!box) return;
    box.textContent = "";
    var info = M.capabilities(dl, ul, ping);
    box.appendChild(el("div", info.verdict, "st-note"));

    var chips = el("div", null, "st-caps");
    info.items.forEach(function (item) {
      chips.appendChild(el("span", (item.ok ? "✓ " : "· ") + item.label, "st-cap" + (item.ok ? " ok" : "")));
    });
    box.appendChild(chips);

    var bloat = M.bufferbloat(ping, dlLoaded, ulLoaded);
    var detail = "Bufferbloat: Grade " + bloat.grade + (bloat.deltaMs !== null ? " (+" + bloat.deltaMs.toFixed(0) + " ms · " + bloat.label + ")" : " · " + bloat.label);
    if (impact && impact.avgW !== null) {
      detail += " · Daya uji: " + impact.avgW.toFixed(2) + " W avg";
    }
    if (impact && impact.deltaTempC !== null) {
      detail += " · ΔSuhu " + (impact.deltaTempC >= 0 ? "+" : "") + impact.deltaTempC.toFixed(1) + "°C";
    }
    box.appendChild(el("div", detail, "st-note"));
  }

  function renderHistory() {
    var box = byId("stHistory");
    if (!box) return;
    box.textContent = "";
    if (!history.length) {
      box.appendChild(el("p", "Belum ada riwayat speed test tersimpan.", "st-note"));
      return;
    }
    var head = el("div", "Riwayat Uji (" + history.length + "/" + M.MAX_HISTORY + ")", "st-kicker");
    head.style.marginBottom = "6px";
    box.appendChild(head);

    for (var i = history.length - 1; i >= 0; i--) {
      var r = history[i];
      var row = el("div", null, "st-hist-item");
      var left = el("div");
      left.style.minWidth = "0";
      var serverLabel = (r.serverPop ? r.serverPop + " · " : "") + (r.serverHost || "Cloudflare");
      left.appendChild(el("strong", (r.networkType || "Online") + " — " + serverLabel));
      left.appendChild(el("div", new Date(r.ts).toLocaleString() + " · Ping " + M.formatMs(r.pingMs) + " · Bloat " + (r.bloatGrade || "—") + " · " + M.formatBytesMb(r.totalBytes), "st-hist-meta"));

      var right = el("div", null, "st-hist-val");
      right.appendChild(el("span", "↓ " + M.formatMbps(r.dlMbps) + " Mbps")).style.color = "#55d7f2";
      right.appendChild(el("div", "↑ " + M.formatMbps(r.ulMbps) + " Mbps", "st-hist-meta")).style.color = "#4ade80";

      row.appendChild(left);
      row.appendChild(right);
      box.appendChild(row);
    }
  }

  function updateRunButton(isRunning) {
    running = !!isRunning;
    var btn = byId("stStartBtn");
    if (btn) {
      btn.textContent = running ? "Batalkan Uji" : "Mulai Speed Test";
      btn.className = running ? "st-btn danger" : "st-btn primary";
    }
    panel.querySelectorAll("[data-st-profile]").forEach(function (c) {
      c.disabled = running;
    });
  }

  function recordPowerSample(d) {
    if (!d) return;
    if (d.mode === "BASIC") {
      powerSamples.push({ w: M.num(d.powerW), tempC: M.num(d.temperatureC) });
    } else {
      var el = d.electrical || {}, ls = d.loss || {};
      powerSamples.push({ w: M.num(el.pW), tempC: M.num(ls.tempC) });
    }
  }

  function startTest() {
    if (running) {
      if (window.AndroidBridge && window.AndroidBridge.cancelSpeedTest) {
        window.AndroidBridge.cancelSpeedTest();
      }
      setText("stPhase", "Membatalkan...");
      return;
    }
    if (!window.AndroidBridge || !window.AndroidBridge.startSpeedTest) {
      setFeedback("Speed test native HTTPS hanya tersedia di APK Android agar WebView tetap terkunci aman.");
      return;
    }
    dlTrace = [];
    ulTrace = [];
    powerSamples = [];
    if (lastTelemetry) recordPowerSample(lastTelemetry);
    setText("stDlVal", "—");
    setText("stUlVal", "—");
    setText("stPingVal", "—");
    setText("stJitterVal", "—");
    setText("stDlLoaded", "Beban ↓ —");
    setText("stUlLoaded", "Beban ↑ —");
    setText("stDataUsed", "Data: 0.0 MB");
    setGauge(0, "ping");
    drawChart();
    setFeedback("");
    updateRunButton(true);
    setText("stPhase", "Menghubungkan ke server...");
    var bar = byId("stProgBar");
    if (bar) bar.style.width = "2%";
    var customNode = byId("stCustomUrl");
    var customUrl = customNode ? String(customNode.value || "").trim() : "";
    window.AndroidBridge.startSpeedTest(selectedProfile, customUrl);
  }

  window.onSpeedTestUpdate = function (raw) {
    var d = raw;
    if (typeof raw === "string") {
      try { d = JSON.parse(raw); } catch (ignored) { return; }
    }
    if (!d || !d.phase) return;

    if (d.phase === "error" || d.phase === "cancelled") {
      updateRunButton(false);
      setText("stPhase", d.message || (d.phase === "cancelled" ? "Dibatalkan." : "Gagal."));
      setFeedback(d.message || "");
      return;
    }

    var bar = byId("stProgBar");
    if (bar) bar.style.width = Math.round((M.num(d.progress) || 0) * 100) + "%";
    setText("stPhase", d.message || "");

    if (d.serverHost) {
      setText("stServerPill", (d.serverPop ? d.serverPop + " · " : "") + d.serverHost);
    }
    var netPill = byId("stNetPill");
    if (netPill && d.networkType) {
      netPill.textContent = d.networkType + (d.metered ? " (Kuota)" : "") + (M.num(d.linkDownMbps) ? " · Link " + M.formatMbps(d.linkDownMbps) : "");
      netPill.className = "st-pill" + (d.metered ? " warn" : " ok");
    }
    setText("stDataUsed", "Data: " + M.formatBytesMb(d.totalBytes));
    if (M.num(d.pingMs) !== null) setText("stPingVal", M.formatMs(d.pingMs));
    if (M.num(d.jitterMs) !== null) setText("stJitterVal", "Jitter " + M.formatMs(d.jitterMs));
    if (M.num(d.dlLoadedMs) !== null) setText("stDlLoaded", "Beban ↓ " + M.formatMs(d.dlLoadedMs));
    if (M.num(d.ulLoadedMs) !== null) setText("stUlLoaded", "Beban ↑ " + M.formatMs(d.ulLoadedMs));

    if (d.phase === "ping") {
      setGauge(0, "ping");
    } else if (d.phase === "download") {
      setGauge(d.currentMbps, "download");
      setText("stDlVal", M.formatMbps(d.dlMbps) + " Mbps");
      dlTrace.push(M.num(d.currentMbps) || 0);
      if (opened) drawChart();
    } else if (d.phase === "upload") {
      setGauge(d.currentMbps, "upload");
      setText("stDlVal", M.formatMbps(d.dlMbps) + " Mbps");
      setText("stUlVal", M.formatMbps(d.ulMbps) + " Mbps");
      ulTrace.push(M.num(d.currentMbps) || 0);
      if (opened) drawChart();
    } else if (d.phase === "done") {
      updateRunButton(false);
      setGauge(d.dlMbps, "done");
      setText("stDlVal", M.formatMbps(d.dlMbps) + " Mbps");
      setText("stUlVal", M.formatMbps(d.ulMbps) + " Mbps");
      setText("stPhase", "Pengujian selesai · " + M.formatBytesMb(d.totalBytes) + " digunakan");
      var bloat = M.bufferbloat(d.pingMs, d.dlLoadedMs, d.ulLoadedMs);
      var impact = M.powerImpact(powerSamples);
      renderCapabilities(d.dlMbps, d.ulMbps, d.pingMs, d.dlLoadedMs, d.ulLoadedMs, impact);
      var rec = {
        ts: d.ts || Date.now(),
        networkType: d.networkType || "",
        serverHost: d.serverHost || "",
        serverPop: d.serverPop || "",
        profile: d.profile || selectedProfile,
        dlMbps: d.dlMbps,
        ulMbps: d.ulMbps,
        pingMs: d.pingMs,
        dlLoadedMs: d.dlLoadedMs,
        ulLoadedMs: d.ulLoadedMs,
        jitterMs: d.jitterMs,
        bloatGrade: bloat.grade,
        totalBytes: d.totalBytes,
        avgW: impact.avgW,
        deltaTempC: impact.deltaTempC
      };
      history = M.appendHistory(history, rec);
      persistHistory();
      renderHistory();
      if (opened) drawChart();
      setFeedback("Hasil: ↓ " + M.formatMbps(d.dlMbps) + " Mbps · ↑ " + M.formatMbps(d.ulMbps) + " Mbps · Ping " + M.formatMs(d.pingMs));
    }
  };

  function openPanel(trigger) {
    returnFocus = trigger || document.activeElement;
    opened = true;
    panel.hidden = false;
    document.body.classList.add("speed-test-open");
    drawChart();
    renderHistory();
    var closeBtn = byId("stClose");
    if (closeBtn) closeBtn.focus();
  }

  function closePanel() {
    opened = false;
    panel.hidden = true;
    document.body.classList.remove("speed-test-open");
    if (returnFocus && typeof returnFocus.focus === "function") returnFocus.focus();
  }

  function copyCsv() {
    if (!history.length) { setFeedback("Belum ada riwayat speed test untuk disalin."); return; }
    var text = M.csv(history);
    if (window.AndroidBridge && window.AndroidBridge.copyText) {
      window.AndroidBridge.copyText(text);
      setFeedback("CSV riwayat speed test disalin ke clipboard.");
    } else if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(
        function () { setFeedback("CSV riwayat speed test disalin ke clipboard."); },
        function () { setFeedback("Clipboard tidak tersedia."); }
      );
    } else {
      setFeedback("Clipboard tidak tersedia.");
    }
  }

  document.querySelectorAll("[data-open-speed-test]").forEach(function (btn) {
    btn.addEventListener("click", function () { openPanel(btn); });
  });
  panel.querySelectorAll("[data-st-profile]").forEach(function (chip) {
    chip.addEventListener("click", function () {
      selectedProfile = chip.getAttribute("data-st-profile") || "standard";
      panel.querySelectorAll("[data-st-profile]").forEach(function (other) {
        other.setAttribute("aria-pressed", String(other === chip));
      });
    });
  });
  var closeBtn = byId("stClose");
  if (closeBtn) closeBtn.addEventListener("click", closePanel);
  var startBtn = byId("stStartBtn");
  if (startBtn) startBtn.addEventListener("click", startTest);
  var copyBtn = byId("stCopyCsv");
  if (copyBtn) copyBtn.addEventListener("click", copyCsv);
  var clearBtn = byId("stClearHist");
  if (clearBtn) clearBtn.addEventListener("click", function () {
    if (!history.length) { setFeedback("Riwayat sudah kosong."); return; }
    if (!window.confirm("Hapus seluruh riwayat speed test lokal?")) return;
    history = [];
    persistHistory();
    renderHistory();
    setFeedback("Riwayat speed test dihapus.");
  });

  document.addEventListener("keydown", function (ev) {
    if (opened && ev.key === "Escape") closePanel();
  });

  var previousTelemetry = window.onTelemetry;
  window.onTelemetry = function (data) {
    if (data) {
      lastTelemetry = data;
      if (running) recordPowerSample(data);
    }
    if (typeof previousTelemetry === "function") previousTelemetry(data);
  };

  var previousBack = window.handleBack;
  window.handleBack = function () {
    if (opened) { closePanel(); return true; }
    return previousBack ? previousBack() : false;
  };

  renderHistory();
})();
