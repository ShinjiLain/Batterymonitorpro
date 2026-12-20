(function (root, factory) {
  var api = factory();
  if (typeof module === "object" && module.exports) module.exports = api;
  else root.BmpMetrics = api;
})(typeof window !== "undefined" ? window : this, function () {
  "use strict";
  var DAY = 24 * 60 * 60 * 1000;
  var INTERVAL = 60 * 1000;

  function number(value) {
    if (value === null || value === undefined || value === "" || typeof value === "boolean") return null;
    var n = Number(value);
    return isFinite(n) ? n : null;
  }

  function recent(samples, now, duration) {
    return (Array.isArray(samples) ? samples : []).filter(function (p) {
      return p && number(p.ts) !== null && p.ts <= now && p.ts >= now - duration;
    }).sort(function (a, b) { return a.ts - b.ts; });
  }

  function append(samples, point) {
    var now = number(point.ts);
    if (now === null) return recent(samples, Date.now(), DAY);
    var list = recent(samples, now, DAY);
    var soc = number(point.soc), temp = number(point.temperatureC);
    if (soc === null && temp === null) return list;
    var last = list[list.length - 1];
    if (last && now - last.ts < INTERVAL) return list;
    list.push({ts: now, soc: soc, temperatureC: temp,
      voltageV: number(point.voltageV), currentMa: number(point.currentMa), powerW: number(point.powerW)});
    return list.slice(-1441);
  }

  function stats(samples, key) {
    var values = samples.map(function (p) { return number(p[key]); }).filter(function (n) { return n !== null; });
    if (!values.length) return null;
    return {min: Math.min.apply(null, values), max: Math.max.apply(null, values), count: values.length};
  }

  function csv(samples) {
    var rows = ["timestamp_iso,soc_pct,temperature_c,voltage_v,current_ma,power_w"];
    samples.forEach(function (p) {
      rows.push([new Date(p.ts).toISOString(), p.soc, p.temperatureC, p.voltageV, p.currentMa, p.powerW]
        .map(function (v) { return v === null || v === undefined ? "" : String(v); }).join(","));
    });
    return rows.join("\n");
  }

  return {DAY: DAY, INTERVAL: INTERVAL, number: number, recent: recent, append: append, stats: stats, csv: csv};
});
