(function () {
  "use strict";
  var M = window.ChargerTesterMetrics;
  var panel = document.getElementById("chargerTestPanel");
  if (!M || !panel) return;

  var byId = function (id) { return document.getElementById(id); };
  var storageKey = "bmp_charger_tests_v1";
  var opened = false;
  var returnFocus = null;
  var latestTelemetry = null;
  var history = [];
  var test = { active: false, startedAt: 0, durSec: 30, label: "", samples: [], timer: null };

  try {
    var saved = JSON.parse(localStorage.getItem(storageKey) || "[]");
    history = M.appendHistory([], null);
    if (Array.isArray(saved)) {
      saved.forEach(function (item) { history = M.appendHistory(history, item); });
    }
  } catch (ignored) {}

  function persistHistory() {
    try {
      history = history.slice(-M.MAX_HISTORY);
      localStorage.setItem(storageKey, JSON.stringify(history));
    } catch (ignored) {
      setFeedback("Penyimpanan lokal penuh. Salin CSV untuk menyimpan hasil.");
    }
  }

  function setFeedback(msg) {
    var node = byId("chgTestFeedback");
    if (node) node.textContent = msg || "";
  }

  function el(tag, text, cls) {
    var node = document.createElement(tag);
    if (text !== undefined && text !== null) node.textContent = String(text);
    if (cls) node.className = cls;
    return node;
  }

  function kvRow(k, v) {
    var row = el("div", null, "chg-kv");
    row.appendChild(el("span", k));
    row.appendChild(el("b", v));
    return row;
  }

  function gradeTone(grade) {
    if (grade === "S" || grade === "A") return "ok";
    if (grade === "B") return "warn";
    return "err";
  }

  function updateLiveReadout(d) {
    var sample = M.extractSample(d);
    if (!sample) return;
    var wEl = byId("chgLiveW"), vEl = byId("chgLiveV"), iEl = byId("chgLiveMa");
    if (wEl) wEl.textContent = sample.w.toFixed(2) + " W";
    if (vEl) vEl.textContent = sample.v > 0 ? sample.v.toFixed(3) + " V" : "—";
    if (iEl) iEl.textContent = sample.ma.toFixed(0) + " mA";
    var srcEl = byId("chgSourceBadge");
    if (srcEl && !test.active) {
      srcEl.textContent = sample.source === "USB" ? "USB ROOT" : (sample.source === "BASIC" ? "NON-ROOT" : "BATTERY SIDE");
      srcEl.className = "chg-badge " + (sample.source === "USB" ? "ok" : "");
    }
  }

  function drawChart(samples) {
    var canvas = byId("chgTestChart");
    if (!canvas) return;
    var rect = canvas.getBoundingClientRect();
    var w = Math.max(240, rect.width || 320), h = 146, dpr = window.devicePixelRatio || 1;
    canvas.width = Math.round(w * dpr);
    canvas.height = Math.round(h * dpr);
    var ctx = canvas.getContext("2d");
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.fillStyle = "#070d16";
    ctx.fillRect(0, 0, w, h);

    ctx.strokeStyle = "rgba(148,163,184,0.16)";
    ctx.lineWidth = 1;
    for (var g = 1; g < 4; g++) {
      var gy = (h / 4) * g;
      ctx.beginPath();
      ctx.moveTo(0, gy);
      ctx.lineTo(w, gy);
      ctx.stroke();
    }

    if (!samples || samples.length < 2) {
      ctx.fillStyle = "#8fa3b8";
      ctx.font = "11px sans-serif";
      ctx.fillText("Grafik daya (W) & tegangan (V) saat pengujian berjalan", 12, 76);
      return;
    }

    var maxW = 5, minV = Infinity, maxV = 0;
    for (var i = 0; i < samples.length; i++) {
      if (samples[i].w > maxW) maxW = samples[i].w * 1.15;
      if (samples[i].v > 0) {
        if (samples[i].v < minV) minV = samples[i].v;
        if (samples[i].v > maxV) maxV = samples[i].v;
      }
    }
    if (minV > maxV) { minV = 3.5; maxV = 4.5; }
    var vSpan = Math.max(0.08, maxV - minV);

    ctx.strokeStyle = "#4ade80";
    ctx.lineWidth = 2;
    ctx.beginPath();
    for (var a = 0; a < samples.length; a++) {
      var x = 8 + (a / (samples.length - 1)) * (w - 16);
      var y = h - 14 - (samples[a].w / maxW) * (h - 32);
      if (a === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
    }
    ctx.stroke();

    ctx.strokeStyle = "#60a5fa";
    ctx.lineWidth = 1.6;
    ctx.beginPath();
    var startedV = false;
    for (var b = 0; b < samples.length; b++) {
      if (samples[b].v <= 0) continue;
      var bx = 8 + (b / (samples.length - 1)) * (w - 16);
      var by = h - 14 - ((samples[b].v - minV) / vSpan) * (h - 32);
      if (!startedV) { ctx.moveTo(bx, by); startedV = true; } else ctx.lineTo(bx, by);
    }
    if (startedV) ctx.stroke();

    ctx.font = "10px sans-serif";
    ctx.fillStyle = "#4ade80";
    ctx.fillText("W (peak " + (maxW / 1.15).toFixed(1) + "W)", 8, 13);
    ctx.fillStyle = "#60a5fa";
    var vTxt = "V (" + minV.toFixed(2) + "–" + maxV.toFixed(2) + "V)";
    ctx.fillText(vTxt, Math.max(120, w - ctx.measureText(vTxt).width - 8), 13);
  }

  function renderHistory() {
    var box = byId("chgTestHistory");
    if (!box) return;
    box.textContent = "";
    if (!history.length) {
      box.appendChild(el("p", "Belum ada riwayat uji tersimpan.", "chg-note"));
      return;
    }
    var head = el("div", "Riwayat Perbandingan (" + history.length + "/" + M.MAX_HISTORY + ")", "chg-kicker");
    head.style.marginBottom = "6px";
    box.appendChild(head);

    for (var i = history.length - 1; i >= 0; i--) {
      var r = history[i];
      var row = el("div", null, "chg-hist-item");
      var left = el("div");
      left.style.minWidth = "0";
      left.appendChild(el("strong", r.label || "Charger Test"));
      left.appendChild(el("div", new Date(r.ts).toLocaleString() + " · " + r.durSec + "s · " + r.source, "chg-hist-meta"));

      var right = el("div", null, "chg-hist-val");
      var gradeSpan = el("span", "[" + r.grade + "] " + Number(r.avgW).toFixed(1) + " W");
      gradeSpan.style.color = r.grade === "S" || r.grade === "A" ? "#4ade80" : (r.grade === "B" ? "#facc15" : "#f87171");
      right.appendChild(gradeSpan);
      right.appendChild(el("div", "Stab " + Number(r.stability).toFixed(0) + "% · ΔV " + Number(r.sagV || 0).toFixed(2) + "V", "chg-hist-meta"));

      row.appendChild(left);
      row.appendChild(right);
      box.appendChild(row);
    }
  }

  function renderResult(rec) {
    var box = byId("chgTestResult");
    var badge = byId("chgSourceBadge");
    if (!box) return;
    box.textContent = "";
    if (!rec.ok) {
      box.appendChild(el("div", "Sampel terlalu sedikit (" + rec.count + "). Pastikan charger terhubung dan polling aktif.", "chg-note"));
      if (badge) { badge.textContent = "KURANG"; badge.className = "chg-badge warn"; }
      return;
    }

    var head = el("div", null, "chg-res-head");
    head.appendChild(el("strong", rec.label));
    var gradePill = el("span", "GRADE " + rec.grade, "chg-badge " + gradeTone(rec.grade));
    head.appendChild(gradePill);
    box.appendChild(head);

    var prevBest = null;
    for (var i = 0; i < history.length - 1; i++) {
      if (!prevBest || history[i].avgW > prevBest.avgW) prevBest = history[i];
    }

    box.appendChild(kvRow("Daya Avg / Peak / Min", rec.avgW.toFixed(2) + " / " + rec.peakW.toFixed(2) + " / " + rec.minW.toFixed(2) + " W"));
    box.appendChild(kvRow("Stabilitas Daya", rec.stability.toFixed(1) + "% (σ " + rec.stdW.toFixed(2) + " W)"));
    box.appendChild(kvRow("Voltase Avg / Sag (ΔV)", rec.avgV.toFixed(3) + " V / " + rec.sagV.toFixed(3) + " V"));
    box.appendChild(kvRow("Arus Avg / Ripple", rec.avgMa.toFixed(0) + " mA / " + rec.ripplePct.toFixed(1) + "%"));
    box.appendChild(kvRow("Sumber / Sampel", (rec.source === "USB" ? "USB Input (root)" : (rec.source === "BASIC" ? "API Android (non-root)" : "Battery Side")) + " · " + rec.samples + " pts"));
    if (prevBest) {
      var deltaW = rec.avgW - prevBest.avgW;
      box.appendChild(kvRow("vs Rekor Sebelumnya", (deltaW >= 0 ? "+" : "") + deltaW.toFixed(2) + " W (" + prevBest.label + ")"));
    }

    if (badge) {
      badge.textContent = "GRADE " + rec.grade;
      badge.className = "chg-badge " + gradeTone(rec.grade);
    }
    setFeedback("Uji selesai: Grade " + rec.grade + " (" + rec.avgW.toFixed(1) + " W rata-rata).");
  }

  function stopTest(complete) {
    test.active = false;
    if (test.timer) { clearInterval(test.timer); test.timer = null; }
    var btn = byId("chgTestBtn");
    if (btn) { btn.textContent = "Mulai Uji Charger"; btn.className = "chg-button primary"; }
    var prog = byId("chgTestProgWrap");
    if (prog) prog.hidden = true;
    if (complete) {
      var rec = M.summarize(test.samples, { label: test.label, durSec: test.durSec });
      if (rec.ok) {
        history = M.appendHistory(history, rec);
        persistHistory();
        renderHistory();
      }
      renderResult(rec);
    }
  }

  function startTest() {
    var durNode = byId("chgTestDur");
    var lblNode = byId("chgTestLabel");
    var dur = Math.max(10, Math.min(120, Number(durNode && durNode.value) || 30));
    test.active = true;
    test.startedAt = Date.now();
    test.durSec = dur;
    test.label = String((lblNode && lblNode.value) || "").trim();
    test.samples = [];

    var btn = byId("chgTestBtn");
    if (btn) { btn.textContent = "Stop Uji"; btn.className = "chg-button danger"; }
    var prog = byId("chgTestProgWrap");
    if (prog) prog.hidden = false;
    var badge = byId("chgSourceBadge");
    if (badge) { badge.textContent = "TESTING"; badge.className = "chg-badge warn"; }
    var res = byId("chgTestResult");
    if (res) res.textContent = "Mengukur stabilitas pengisian selama " + dur + " detik...";
    setFeedback("");
    drawChart([]);

    test.timer = setInterval(function () {
      if (!test.active) return;
      var elapsed = (Date.now() - test.startedAt) / 1000;
      var pct = Math.min(100, (elapsed / test.durSec) * 100);
      var pctEl = byId("chgTestProgPct"), barEl = byId("chgTestProgBar"), lblEl = byId("chgTestProgLbl");
      if (pctEl) pctEl.textContent = pct.toFixed(0) + "%";
      if (barEl) barEl.style.width = pct.toFixed(1) + "%";
      if (lblEl) lblEl.textContent = Math.ceil(Math.max(0, test.durSec - elapsed)) + " dtk tersisa · " + test.samples.length + " sampel";
      var sample = M.extractSample(latestTelemetry);
      if (sample) {
        test.samples.push(sample);
        if (opened) drawChart(test.samples);
      }
      if (elapsed >= test.durSec) stopTest(true);
    }, 500);
  }

  function openPanel(trigger) {
    returnFocus = trigger || document.activeElement;
    opened = true;
    panel.hidden = false;
    document.body.classList.add("charger-tester-open");
    if (latestTelemetry) updateLiveReadout(latestTelemetry);
    drawChart(test.samples);
    renderHistory();
    var closeBtn = byId("chgClose");
    if (closeBtn) closeBtn.focus();
  }

  function closePanel() {
    opened = false;
    panel.hidden = true;
    document.body.classList.remove("charger-tester-open");
    if (returnFocus && typeof returnFocus.focus === "function") returnFocus.focus();
  }

  function copyCsv() {
    if (!history.length) { setFeedback("Belum ada riwayat uji untuk disalin."); return; }
    var text = M.csv(history);
    if (window.AndroidBridge && window.AndroidBridge.copyText) {
      window.AndroidBridge.copyText(text);
      setFeedback("CSV riwayat uji charger disalin ke clipboard.");
    } else if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(
        function () { setFeedback("CSV riwayat uji charger disalin ke clipboard."); },
        function () { setFeedback("Clipboard tidak tersedia."); }
      );
    } else {
      setFeedback("Clipboard tidak tersedia.");
    }
  }

  document.querySelectorAll("[data-open-charger-tester]").forEach(function (btn) {
    btn.addEventListener("click", function () { openPanel(btn); });
  });
  var closeBtn = byId("chgClose");
  if (closeBtn) closeBtn.addEventListener("click", closePanel);
  var startBtn = byId("chgTestBtn");
  if (startBtn) startBtn.addEventListener("click", function () {
    if (test.active) stopTest(true); else startTest();
  });
  var copyBtn = byId("chgCopyCsv");
  if (copyBtn) copyBtn.addEventListener("click", copyCsv);
  var clearBtn = byId("chgClearHist");
  if (clearBtn) clearBtn.addEventListener("click", function () {
    if (!history.length) { setFeedback("Riwayat sudah kosong."); return; }
    if (!window.confirm("Hapus seluruh riwayat pengujian charger & kabel lokal?")) return;
    history = [];
    persistHistory();
    renderHistory();
    drawChart([]);
    setFeedback("Riwayat uji charger dihapus.");
  });

  document.addEventListener("keydown", function (ev) {
    if (opened && ev.key === "Escape") closePanel();
  });

  var previousTelemetry = window.onTelemetry;
  window.onTelemetry = function (data) {
    if (data) {
      latestTelemetry = data;
      if (opened) updateLiveReadout(data);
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
