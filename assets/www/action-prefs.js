(function (root, factory) {
  var api = factory(root);
  if (typeof module === "object" && module.exports) module.exports = api;
  else root.BmpActionPrefs = api;
})(typeof window !== "undefined" ? window : null, function (root) {
  "use strict";
  var definitions = [
    ["ui_sample", "Interval dashboard", "250", "100 250 500 1000 2000"],
    ["lab_target", "Target pengisian Battery Lab", "80", "", 50, 100, 1],
    ["lab_floor", "Cadangan Battery Lab", "20", "", 1, 49, 1],
    ["lab_temp", "Ambang suhu Battery Lab", "40", "", 30, 60, 1],
    ["lab_range", "Rentang Battery Lab", "24", "1 6 24"],
    ["lab_metric", "Grafik Battery Lab", "soc", "soc temp power cpuSpread gpu zram"],
    ["catalog_range", "Rentang katalog", "6", "1 6 24"],
    ["catalog_page", "Jumlah analisis per halaman", "12", "12 24 48"],
    ["catalog_mode", "Mode awal katalog", "basic", "basic root"],
    ["catalog_delay", "Jeda pencarian katalog (ms)", "180", "100 180 300 500"],
    ["history_range", "Rentang riwayat baterai", "24", "24 168 720"],
    ["history_height", "Tinggi grafik baterai", "176", "140 176 220 280"],
    ["start_tab", "Tab awal dashboard", "home", "home live power system logs"],
    ["density", "Kepadatan kartu", "normal", "normal compact"],
    ["zoom", "Skala antarmuka (%)", "100", "90 100 110 120"],
    ["theme", "Warna aksen dashboard", "cyan", "cyan blue green violet"],
    ["motion", "Animasi dashboard", "normal", "normal reduced"],
    ["history_grid", "Kisi grafik baterai", "on", "on off"],
    ["history_line", "Ketebalan grafik baterai", "2", "1 2 3 4"]
  ];
  var storageKey = "bmp_action_prefs_v1", values = {};
  function definition(id) {
    for (var i = 0; i < definitions.length; i++) if (definitions[i][0] === id) return definitions[i];
    return null;
  }
  function valid(id, value) {
    var d = definition(id), s = String(value);
    if (!d) return false;
    if (d[3]) return d[3].split(" ").indexOf(s) >= 0;
    if (!/^[0-9]{1,5}$/.test(s)) return false;
    var n = Number(s);
    return n >= d[4] && n <= d[5] && (n - d[4]) % d[6] === 0;
  }
  if (root) {
    try {
      values = JSON.parse(root.localStorage.getItem(storageKey) || "{}") || {};
      var old = JSON.parse(root.localStorage.getItem("bmp_lab_settings_v1") || "{}") || {};
      ["target", "floor", "temp"].forEach(function (key) {
        if (values["lab_" + key] === undefined && valid("lab_" + key, old[key])) {
          values["lab_" + key] = String(old[key]);
        }
      });
    } catch (ignored) { values = {}; }
  }
  function get(id) {
    var d = definition(id);
    return d ? (valid(id, values[id]) ? String(values[id]) : d[2]) : "";
  }
  function set(id, value) {
    if (!valid(id, value) || get(id) === String(value)) return false;
    var next = {};
    Object.keys(values).forEach(function (key) { next[key] = values[key]; });
    next[id] = String(value);
    if (root) {
      try { root.localStorage.setItem(storageKey, JSON.stringify(next)); }
      catch (ignored) { return false; }
    }
    values = next;
    if (root) {
      root.document.dispatchEvent(new CustomEvent("bmp-action-change", {detail: {id: id, value: String(value)}}));
    }
    return true;
  }
  function items() {
    return definitions.map(function (d) {
      return {id: d[0], label: d[1], group: "Aplikasi", current: get(d[0]),
        options: d[3] ? d[3].split(" ") : [], min: d[4] || 0, max: d[5] || 0,
        step: d[6] || 1, available: true, local: true};
    });
  }
  return {definitions: definitions, valid: valid, get: get, set: set, items: items};
});
