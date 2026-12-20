(function (root, factory) {
  var api = factory();
  if (typeof module === "object" && module.exports) module.exports = api;
  else root.BatteryLabMetrics = api;
})(typeof window !== "undefined" ? window : this, function () {
  "use strict";
  var MINUTE = 60000, GAP = 180000, DAY = 86400000;
  function num(v) {
    if (v === null || v === undefined || v === "" || typeof v === "boolean") return null;
    var n = Number(v);
    return isFinite(n) ? n : null;
  }
  function bounded(v, lo, hi) {
    var n = num(v);
    return n !== null && n >= lo && n <= hi ? n : null;
  }
  function percentile(values, q) {
    if (!values.length) return null;
    var a = values.slice().sort(function (x, y) { return x - y; });
    var p = (a.length - 1) * Math.max(0, Math.min(1, q));
    return a[Math.floor(p)] + (a[Math.ceil(p)] - a[Math.floor(p)]) * (p % 1);
  }
  function normalize(d) {
    if (!d || (d.mode !== "BASIC" && d.mode !== "LIVE")) return null;
    var basic = d.mode === "BASIC", cap = d.capacity || {}, el = d.electrical || {};
    var hw = d.hardware || {}, thermal = d.thermal || {}, gpu = hw.gpu || {};
    var status = String(d.status || "").toLowerCase();
    var kind = status === "charging" || status === "mengisi daya" ? "charge"
      : status === "discharging" || status === "menggunakan baterai" ? "drain" : "idle";
    var cores = (hw.cpuCoreUsage || []).map(function (c) { return bounded(c.usagePct, 0, 100); })
      .filter(function (v) { return v !== null; });
    var zones = (thermal.zones || []).slice(0, 8).map(function (z) {
      return {name: String(z.name || ""), temp: bounded(z.tempC, -30, 150)};
    }).filter(function (z) { return z.name && z.temp !== null; });
    var disks = (hw.storageDevices || []).slice(0, 8).map(function (v) {
      return {name: String(v.name || ""), readGiB: num(v.readGb), writeGiB: num(v.writeGb)};
    }).filter(function (v) { return v.name && v.readGiB !== null && v.writeGiB !== null; });
    var power = basic ? num(d.powerW) : (el.vRaw && el.iRaw ? num(el.pW) : null);
    var sample = {
      ts: num(d.timestamp), kind: kind, root: !basic,
      soc: bounded(basic ? d.soc : cap.sys, 0, 100),
      temp: bounded(basic ? d.temperatureC : (d.loss || {}).tempC, -40, 100),
      voltage: bounded(basic ? d.voltageV : el.v, 0.1, 30),
      current: num(basic ? d.currentMa : el.iMaSigned),
      power: power === null ? null : Math.abs(power),
      cpuSpread: !basic && hw.cpuUsageReady && cores.length >= 2 ? Math.max.apply(null, cores) - Math.min.apply(null, cores) : null,
      gpu: !basic && gpu.busyReady ? bounded(gpu.busyPct, 0, 100) : null,
      zones: basic ? [] : zones, disks: basic ? [] : disks,
      zram: !basic && num(hw.zramUsedMb) > 0 && num(hw.zramOrigMb) > 0
        ? num(hw.zramOrigMb) / num(hw.zramUsedMb) : null
    };
    return sample.ts !== null && sample.ts > 0 ? sample : null;
  }
  function append(history, point) {
    if (!point) return history.slice();
    var a = history.filter(function (p) { return p && num(p.ts) !== null && p.ts <= point.ts && p.ts >= point.ts - DAY; });
    var last = a[a.length - 1];
    if (!last || point.ts - last.ts >= MINUTE || last.kind !== point.kind) a.push(point);
    return a.slice(-1500);
  }
  function intervals(a, fn) {
    for (var i = 1; i < a.length; i++) {
      var dt = a[i].ts - a[i - 1].ts;
      if (dt > 0 && dt <= GAP) fn(a[i - 1], a[i], dt, i);
    }
  }
  function values(a, key) {
    return a.map(function (p) { return num(p[key]); }).filter(function (v) { return v !== null; });
  }
  function sessions(a) {
    var out = [], current = null;
    a.forEach(function (p) {
      if (p.kind === "idle") { current = null; return; }
      if (!current || current.kind !== p.kind || p.ts - current.points[current.points.length - 1].ts > GAP) {
        current = {kind: p.kind, points: []}; out.push(current);
      }
      current.points.push(p);
    });
    return out.map(function (s) {
      var p = s.points, energy = 0, powerMs = 0, maxPower = null;
      var powers = values(p, "power");
      if (powers.length) maxPower = Math.max.apply(null, powers);
      intervals(p, function (a, b, dt) {
        if (num(a.power) !== null && num(b.power) !== null) {
          energy += (a.power + b.power) / 2 * dt / 3600000; powerMs += dt;
        }
      });
      var first = p[0], last = p[p.length - 1];
      return {kind: s.kind, start: first.ts, end: last.ts, minutes: (last.ts - first.ts) / MINUTE,
        delta: num(first.soc) === null || num(last.soc) === null ? null : last.soc - first.soc,
        wh: powerMs ? energy : null, avgW: powerMs ? energy * 3600000 / powerMs : null,
        peakW: maxPower, p95W: percentile(powers, .95), points: p};
    });
  }
  function estimate(a, kind, target) {
    if (!a.length) return null;
    var last = a[a.length - 1], soc = num(last.soc);
    if (soc === null) return null;
    if ((kind === "charge" && soc >= target) || (kind === "drain" && soc <= target)) return 0;
    var all = sessions(a), s = all[all.length - 1];
    if (!s || s.kind !== kind || s.end !== last.ts) return null;
    var pts = s.points.filter(function (p) { return p.ts >= last.ts - 30 * MINUTE && num(p.soc) !== null; });
    if (pts.length < 3 || pts[pts.length - 1].ts - pts[0].ts < 5 * MINUTE) return null;
    var first = pts[0], elapsed = last.ts - first.ts, delta = soc - first.soc;
    if ((kind === "charge" && delta < 1) || (kind === "drain" && delta > -1)) return null;
    return Math.max(0, (target - soc) / delta * elapsed / MINUTE);
  }
  function analyze(a, options) {
    options = options || {};
    var ss = sessions(a), temps = values(a, "temp"), socs = values(a, "soc");
    var exposure = 0, tempTime = 0, observed = 0, gaps = 0, hours = {};
    intervals(a, function (p, q, dt) {
      observed += dt;
      if (num(p.temp) !== null && num(q.temp) !== null) {
        tempTime += dt;
        if ((p.temp + q.temp) / 2 >= options.temp) exposure += dt;
      }
      if (p.kind === "drain" && q.kind === "drain" && num(p.soc) !== null && num(q.soc) !== null && q.soc <= p.soc) {
        var hour = new Date((p.ts + q.ts) / 2).getHours();
        if (!hours[hour]) hours[hour] = {hour: hour, drop: 0, ms: 0};
        hours[hour].drop += p.soc - q.soc; hours[hour].ms += dt;
      }
    });
    if (a.length > 1) gaps = a[a.length - 1].ts - a[0].ts - observed;
    var hourly = Object.keys(hours).map(function (k) {
      var h = hours[k]; return {hour: h.hour, rate: h.ms >= 5 * MINUTE ? h.drop * 3600000 / h.ms : null};
    }).filter(function (h) { return h.rate !== null; }).sort(function (x, y) { return y.rate - x.rate; });
    var root = a.filter(function (p) { return p.root; });
    var zones = Object.create(null);
    root.forEach(function (p) { (p.zones || []).forEach(function (z) {
      if (!zones[z.name]) zones[z.name] = {name: z.name, peak: z.temp, latest: z.temp};
      zones[z.name].peak = Math.max(zones[z.name].peak, z.temp); zones[z.name].latest = z.temp;
    }); });
    var rates = [];
    if (a.length >= 2) {
      var p = a[a.length - 2], q = a[a.length - 1], dt = q.ts - p.ts;
      if (p.root && q.root && dt > 0 && dt <= GAP) (q.disks || []).forEach(function (d) {
        var old = (p.disks || []).filter(function (x) { return x.name === d.name; })[0];
        if (old && d.readGiB >= old.readGiB && d.writeGiB >= old.writeGiB) {
          rates.push({name: d.name, read: (d.readGiB - old.readGiB) * 1024 * 1000 / dt,
            write: (d.writeGiB - old.writeGiB) * 1024 * 1000 / dt});
        }
      });
    }
    var lastSession = ss[ss.length - 1], previous = null;
    if (lastSession) for (var i = ss.length - 2; i >= 0; i--) {
      if (ss[i].kind === lastSession.kind) { previous = ss[i]; break; }
    }
    var charging = ss.filter(function (s) { return s.kind === "charge"; });
    var charge = charging[charging.length - 1], taper = null;
    if (charge && charge.points.length >= 3 && charge.peakW > 0) {
      var recentPower = values(charge.points.slice(-3), "power");
      if (recentPower.length === 3) taper = percentile(recentPower, .5) / charge.peakW * 100;
    }
    return {
      chargeEta: estimate(a, "charge", options.target), drainEta: estimate(a, "drain", options.floor),
      sessions: ss, lastSession: lastSession || null, previous: previous, taper: taper,
      socMin: percentile(socs, 0), socMax: percentile(socs, 1),
      exposureMinutes: tempTime ? exposure / MINUTE : null, tempMinutes: tempTime / MINUTE,
      observedMinutes: observed / MINUTE, gapMinutes: Math.max(0, gaps) / MINUTE, hourly: hourly,
      cpuP95: percentile(values(root, "cpuSpread"), .95),
      gpuMedian: percentile(values(root, "gpu"), .5), gpuP95: percentile(values(root, "gpu"), .95),
      zones: Object.keys(zones).map(function (k) { return zones[k]; }).sort(function (x,y) { return y.peak-x.peak; }),
      disks: rates, zramMedian: percentile(values(root, "zram"), .5),
      zramLatest: root.length ? num(root[root.length - 1].zram) : null,
      powerMedian: lastSession ? percentile(values(lastSession.points, "power"), .5) : null,
      powerP95: lastSession ? lastSession.p95W : null
    };
  }
  function csv(a) {
    var rows = [["timestamp_iso","mode","status","soc_pct","temp_c","voltage_v","current_ma",
      "power_w","cpu_spread_pct","gpu_busy_pct","zram_ratio","zones_json","disks_json"]];
    a.forEach(function (p) {
      rows.push([new Date(p.ts).toISOString(), p.root ? "root" : "basic", p.kind, p.soc, p.temp,
        p.voltage, p.current, p.power, p.cpuSpread, p.gpu, p.zram,
        p.zones && p.zones.length ? JSON.stringify(p.zones) : "",
        p.disks && p.disks.length ? JSON.stringify(p.disks) : ""]);
    });
    return rows.map(function (row) {
      return row.map(function (v) {
        var text = v == null ? "" : String(v);
        return '"' + text.replace(/"/g, '""') + '"';
      }).join(",");
    }).join("\n");
  }
  return {MINUTE: MINUTE, DAY: DAY, normalize: normalize, append: append, analyze: analyze,
    sessions: sessions, estimate: estimate, percentile: percentile, csv: csv, num: num};
});
