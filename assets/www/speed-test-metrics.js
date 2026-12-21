(function (root, factory) {
  var api = factory();
  if (typeof module === "object" && module.exports) module.exports = api;
  else root.SpeedTestMetrics = api;
})(typeof window !== "undefined" ? window : this, function () {
  "use strict";

  var MAX_HISTORY = 10;

  function num(v) {
    if (v === null || v === undefined || v === "" || typeof v === "boolean") return null;
    var n = Number(v);
    return isFinite(n) ? n : null;
  }

  function formatMbps(v) {
    var n = num(v);
    if (n === null || n < 0) return "—";
    if (n >= 100) return n.toFixed(0);
    if (n >= 10) return n.toFixed(1);
    return n.toFixed(2);
  }

  function formatMs(v) {
    var n = num(v);
    if (n === null || n < 0) return "—";
    return (n >= 100 ? n.toFixed(0) : n.toFixed(1)) + " ms";
  }

  function formatBytesMb(bytes) {
    var n = num(bytes);
    if (n === null || n < 0) return "—";
    return (n / 1000000).toFixed(1) + " MB";
  }

  /** Piecewise angle ratio (0..1) inspired by Google Speed Test non-linear scale. */
  function gaugeRatio(mbps) {
    var n = num(mbps);
    if (n === null || n <= 0) return 0;
    var stops = [0, 1, 5, 10, 25, 50, 100, 250, 500, 1000];
    if (n >= stops[stops.length - 1]) return 1;
    for (var i = 0; i < stops.length - 1; i++) {
      if (n <= stops[i + 1]) {
        var local = (n - stops[i]) / (stops[i + 1] - stops[i]);
        return (i + local) / (stops.length - 1);
      }
    }
    return 1;
  }

  /** Bufferbloat grade using delta between loaded and unloaded RTT (ms). */
  function bufferbloat(unloadedMs, dlLoadedMs, ulLoadedMs) {
    var base = num(unloadedMs);
    if (base === null || base < 0) return { grade: "—", deltaMs: null, label: "Belum tersedia" };
    var peak = base;
    var dl = num(dlLoadedMs);
    var ul = num(ulLoadedMs);
    if (dl !== null && dl > peak) peak = dl;
    if (ul !== null && ul > peak) peak = ul;
    if (dl === null && ul === null) return { grade: "—", deltaMs: null, label: "Tanpa probe beban" };
    var delta = Math.max(0, peak - base);
    if (delta < 5) return { grade: "A+", deltaMs: delta, label: "Sangat rendah" };
    if (delta < 30) return { grade: "A", deltaMs: delta, label: "Rendah" };
    if (delta < 60) return { grade: "B", deltaMs: delta, label: "Cukup baik" };
    if (delta < 200) return { grade: "C", deltaMs: delta, label: "Sedang" };
    if (delta < 400) return { grade: "D", deltaMs: delta, label: "Tinggi" };
    return { grade: "F", deltaMs: delta, label: "Parah" };
  }

  /** Practical capability summary matching Google Speed Test & Fast.com guidance. */
  function capabilities(dlMbps, ulMbps, pingMs) {
    var dl = num(dlMbps) || 0;
    var ul = num(ulMbps) || 0;
    var ping = num(pingMs);
    var items = [];
    items.push({
      label: "Streaming 4K HDR",
      ok: dl >= 25
    });
    items.push({
      label: "Video call HD",
      ok: dl >= 3 && ul >= 3 && (ping === null || ping <= 150)
    });
    items.push({
      label: "Gaming online",
      ok: dl >= 5 && ul >= 2 && ping !== null && ping <= 60
    });
    items.push({
      label: "Browsing & sosmed",
      ok: dl >= 2
    });
    var verdict;
    if (dl >= 100 && ul >= 20 && (ping === null || ping <= 45)) {
      verdict = "Sangat cepat — siap untuk 4K multi-perangkat, unduhan besar, & gaming responsif.";
    } else if (dl >= 25 && ul >= 5) {
      verdict = "Cepat — nyaman untuk streaming 4K, video call HD, dan penggunaan harian.";
    } else if (dl >= 5) {
      verdict = "Cukup — lancar untuk HD streaming dan web, tapi unduhan besar terasa lambat.";
    } else {
      verdict = "Lambat — cocok untuk teks dan browsing ringan; pertimbangkan pindah jaringan.";
    }
    return { verdict: verdict, items: items };
  }

  function powerImpact(samples) {
    var list = Array.isArray(samples) ? samples.filter(function (s) {
      return s && (num(s.w) !== null || num(s.tempC) !== null);
    }) : [];
    if (!list.length) return { avgW: null, deltaTempC: null };
    var wSum = 0, wCount = 0;
    var firstTemp = null, lastTemp = null;
    for (var i = 0; i < list.length; i++) {
      var w = num(list[i].w);
      var t = num(list[i].tempC);
      if (w !== null) { wSum += Math.abs(w); wCount++; }
      if (t !== null) {
        if (firstTemp === null) firstTemp = t;
        lastTemp = t;
      }
    }
    return {
      avgW: wCount ? wSum / wCount : null,
      deltaTempC: (firstTemp !== null && lastTemp !== null) ? (lastTemp - firstTemp) : null
    };
  }

  function appendHistory(history, record) {
    var list = Array.isArray(history) ? history.filter(function (r) {
      return r && num(r.ts) !== null && num(r.dlMbps) !== null;
    }) : [];
    if (record && num(record.ts) !== null && num(record.dlMbps) !== null) {
      list.push(record);
    }
    return list.slice(-MAX_HISTORY);
  }

  function csv(history) {
    var rows = [["timestamp_iso", "network", "server_host", "server_pop", "profile", "download_mbps", "upload_mbps", "ping_ms", "dl_loaded_ms", "ul_loaded_ms", "jitter_ms", "bufferbloat_grade", "data_mb", "avg_w", "delta_temp_c"]];
    (Array.isArray(history) ? history : []).forEach(function (r) {
      rows.push([
        new Date(r.ts).toISOString(),
        r.networkType || "",
        r.serverHost || "",
        r.serverPop || "",
        r.profile || "",
        num(r.dlMbps) !== null ? Number(r.dlMbps).toFixed(2) : "",
        num(r.ulMbps) !== null ? Number(r.ulMbps).toFixed(2) : "",
        num(r.pingMs) !== null ? Number(r.pingMs).toFixed(2) : "",
        num(r.dlLoadedMs) !== null ? Number(r.dlLoadedMs).toFixed(2) : "",
        num(r.ulLoadedMs) !== null ? Number(r.ulLoadedMs).toFixed(2) : "",
        num(r.jitterMs) !== null ? Number(r.jitterMs).toFixed(2) : "",
        r.bloatGrade || "",
        num(r.totalBytes) !== null ? (Number(r.totalBytes) / 1000000).toFixed(2) : "",
        num(r.avgW) !== null ? Number(r.avgW).toFixed(2) : "",
        num(r.deltaTempC) !== null ? Number(r.deltaTempC).toFixed(2) : ""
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
    formatMbps: formatMbps,
    formatMs: formatMs,
    formatBytesMb: formatBytesMb,
    gaugeRatio: gaugeRatio,
    bufferbloat: bufferbloat,
    capabilities: capabilities,
    powerImpact: powerImpact,
    appendHistory: appendHistory,
    csv: csv
  };
});
