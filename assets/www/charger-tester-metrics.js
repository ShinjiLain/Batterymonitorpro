(function (root, factory) {
  var api = factory();
  if (typeof module === "object" && module.exports) module.exports = api;
  else root.ChargerTesterMetrics = api;
})(typeof window !== "undefined" ? window : this, function () {
  "use strict";

  var MAX_HISTORY = 10;

  function num(v) {
    if (v === null || v === undefined || v === "" || typeof v === "boolean") return null;
    var n = Number(v);
    return isFinite(n) ? n : null;
  }

  function extractSample(d, nowMs) {
    if (!d) return null;
    var ts = num(nowMs);
    if (ts === null) ts = num(d.timestamp);
    if (ts === null) ts = Date.now();

    if (d.mode === "BASIC") {
      var bv = num(d.voltageV);
      var bi = num(d.currentMa);
      var bp = num(d.powerW);
      if (bv === null && bi === null && bp === null) return null;
      var powerBasic = bp !== null ? Math.abs(bp) : (bv !== null && bi !== null ? Math.abs(bv * bi / 1000) : 0);
      return {
        ts: ts,
        w: powerBasic,
        v: bv !== null && bv > 0 ? bv : 0,
        ma: bi !== null ? Math.abs(bi) : 0,
        isUsb: false,
        source: "BASIC",
        mode: "BASIC",
        status: String(d.status || "")
      };
    }

    var ls = d.loss || {};
    var el = d.electrical || {};
    var usbW = num(ls.usbW);
    var usbV = num(ls.usbV);
    var usbA = num(ls.usbA);
    var useUsb = usbW !== null && usbW > 0.5 && usbV !== null && usbV > 0;
    if (useUsb) {
      return {
        ts: ts,
        w: usbW,
        v: usbV,
        ma: usbA !== null ? Math.abs(usbA * 1000) : Math.abs(usbW / usbV * 1000),
        isUsb: true,
        source: "USB",
        mode: String(d.mode || "LIVE"),
        status: String(d.status || "")
      };
    }

    var ev = num(el.v);
    var ei = num(el.iMa);
    var ep = num(el.pW);
    if (ev === null && ei === null && ep === null) return null;
    var powerBat = ep !== null ? Math.abs(ep) : (ev !== null && ei !== null ? Math.abs(ev * ei / 1000) : 0);
    return {
      ts: ts,
      w: powerBat,
      v: ev !== null && ev > 0 ? ev : 0,
      ma: ei !== null ? Math.abs(ei) : 0,
      isUsb: false,
      source: "BAT",
      mode: String(d.mode || "LIVE"),
      status: String(d.status || "")
    };
  }

  function summarize(samples, options) {
    options = options || {};
    var pts = Array.isArray(samples) ? samples.filter(function (s) {
      return s && num(s.w) !== null && num(s.v) !== null && num(s.ma) !== null;
    }) : [];
    if (pts.length < 3) {
      return { ok: false, count: pts.length, reason: "insufficient_samples" };
    }

    var sumW = 0, maxW = 0, minW = Infinity;
    var sumV = 0, minV = Infinity, maxV = 0, vCount = 0;
    var sumI = 0, maxI = 0, minI = Infinity;
    var usbCount = 0;

    for (var i = 0; i < pts.length; i++) {
      var p = pts[i];
      var w = Math.max(0, Number(p.w));
      var v = Math.max(0, Number(p.v));
      var ma = Math.max(0, Number(p.ma));
      sumW += w;
      if (w > maxW) maxW = w;
      if (w < minW) minW = w;
      if (v > 0) {
        sumV += v;
        if (v < minV) minV = v;
        if (v > maxV) maxV = v;
        vCount++;
      }
      sumI += ma;
      if (ma > maxI) maxI = ma;
      if (ma < minI) minI = ma;
      if (p.isUsb || p.source === "USB") usbCount++;
    }

    var avgW = sumW / pts.length;
    var avgMa = sumI / pts.length;
    var avgV = vCount ? sumV / vCount : 0;
    var varW = 0;
    for (var j = 0; j < pts.length; j++) {
      var diff = Math.max(0, Number(pts[j].w)) - avgW;
      varW += diff * diff;
    }
    var stdW = Math.sqrt(varW / pts.length);
    var cvPct = avgW > 0.2 ? (stdW / avgW) * 100 : 100;
    var stability = Math.max(0, Math.min(100, 100 - cvPct * 2.2));
    var sagV = vCount ? Math.max(0, maxV - minV) : 0;
    var ripplePct = avgMa > 50 ? ((maxI - minI) / avgMa) * 100 : 0;
    var score = stability * 0.6 + Math.min(100, (avgW / 18) * 100) * 0.4;
    if (avgW < 3) score = Math.min(score, 45);
    var grade = score >= 88 ? "S" : (score >= 76 ? "A" : (score >= 62 ? "B" : (score >= 48 ? "C" : "D")));
    var source = usbCount >= Math.ceil(pts.length / 2) ? "USB" : (pts[0].source === "BASIC" ? "BASIC" : "BAT");
    var label = String(options.label || "").trim() || ("Charger " + avgW.toFixed(0) + "W");
    var durSec = num(options.durSec);
    if (durSec === null || durSec <= 0) {
      durSec = Math.max(1, Math.round((num(pts[pts.length - 1].ts) - num(pts[0].ts)) / 1000) || 1);
    }

    return {
      ok: true,
      ts: num(options.ts) !== null ? Number(options.ts) : Date.now(),
      label: label.slice(0, 48),
      durSec: Math.round(durSec),
      samples: pts.length,
      source: source,
      avgW: avgW,
      peakW: maxW,
      minW: minW === Infinity ? 0 : minW,
      stdW: stdW,
      cvPct: cvPct,
      avgV: avgV,
      sagV: sagV,
      avgMa: avgMa,
      ripplePct: ripplePct,
      stability: stability,
      score: score,
      grade: grade
    };
  }

  function appendHistory(history, record) {
    var list = Array.isArray(history) ? history.filter(function (r) {
      return r && r.grade && num(r.ts) !== null && num(r.avgW) !== null;
    }) : [];
    if (record && record.ok !== false && record.grade && num(record.ts) !== null) {
      list.push(record);
    }
    return list.slice(-MAX_HISTORY);
  }

  function csv(history) {
    var rows = [["timestamp_iso", "label", "duration_s", "samples", "source", "avg_w", "peak_w", "min_w", "std_w", "avg_v", "sag_v", "avg_ma", "ripple_pct", "stability_pct", "grade"]];
    (Array.isArray(history) ? history : []).forEach(function (r) {
      rows.push([
        new Date(r.ts).toISOString(),
        r.label || "",
        r.durSec,
        r.samples || "",
        r.source || "",
        num(r.avgW) !== null ? Number(r.avgW).toFixed(2) : "",
        num(r.peakW) !== null ? Number(r.peakW).toFixed(2) : "",
        num(r.minW) !== null ? Number(r.minW).toFixed(2) : "",
        num(r.stdW) !== null ? Number(r.stdW).toFixed(2) : "",
        num(r.avgV) !== null ? Number(r.avgV).toFixed(3) : "",
        num(r.sagV) !== null ? Number(r.sagV).toFixed(3) : "",
        num(r.avgMa) !== null ? Number(r.avgMa).toFixed(0) : "",
        num(r.ripplePct) !== null ? Number(r.ripplePct).toFixed(1) : "",
        num(r.stability) !== null ? Number(r.stability).toFixed(1) : "",
        r.grade || ""
      ]);
    });
    return rows.map(function (row) {
      return row.map(function (v) {
        return '"' + String(v === null || v === undefined ? "" : v).replace(/"/g, '""') + '"';
      }).join(",");
    }).join("\n");
  }

  return {
    MAX_HISTORY: MAX_HISTORY,
    num: num,
    extractSample: extractSample,
    summarize: summarize,
    appendHistory: appendHistory,
    csv: csv
  };
});
