(function () {
  "use strict";
  var panel = document.getElementById("actionStudio"), prefs = window.BmpActionPrefs;
  var state = {root: false, busy: false, items: [], message: "", pending: "", opened: false};
  var focusBefore, lastActionMessage = "", modeNames = ["Nano", "Strip", "Card", "Graph", "Studio", "Focus", "Dial", "Timeline", "Power", "Grid"];
  var byId = function (id) { return document.getElementById(id); };
  function element(tag, text, className) {
    var node = document.createElement(tag);
    if (text !== undefined) node.textContent = String(text);
    if (className) node.className = className;
    return node;
  }
  function button(text, handler) {
    var node = element("button", text, "action-button");
    node.type = "button";
    node.disabled = state.busy;
    node.addEventListener("click", handler);
    return node;
  }
  function bridge() { return window.AndroidBridge; }
  function request(action, id, value) {
    if (state.busy || !bridge() || !bridge().controlStudio) return;
    state.busy = true;
    state.pending = action;
    state.message = action === "scan" ? "Membaca kontrol…" : "Memproses perubahan…";
    render();
    bridge().controlStudio(state.root, action, id || "", value || "");
  }
  function scan() {
    if (!bridge() || !bridge().controlStudio) {
      state.items = [];
      state.message = "Kontrol perangkat memerlukan APK Android. Preferensi aplikasi tetap tersedia.";
      render();
      return;
    }
    request("scan");
  }
  function group(item) {
    if (item.group) return item.group;
    if (item.id.indexOf("cpu_") === 0) return "CPU";
    if (item.id.indexOf("gpu_") === 0) return "GPU";
    if (item.id.indexOf("perf_") === 0) return "Memori & I/O";
    return item.screen === "power" ? "Daya" : "Layar & sistem";
  }
  function optionLabel(item, value) {
    if (item.id === "hud_mode") return modeNames[Number(value)] || value;
    if (item.id === "time") return ({auto: "Sistem", "12": "12 jam", "24": "24 jam"})[value] || value;
    if (item.id === "rotation") return ["0°", "90°", "180°", "270°"][Number(value)] || value;
    if (item.id === "timeout") return (Number(value) / 1000) + " detik";
    if (["rotate", "brightness_mode", "haptic", "sound"].indexOf(item.id) >= 0) {
      return value === "1" ? "Aktif" : "Nonaktif";
    }
    if (value === "on") return "Aktif";
    if (value === "off") return "Nonaktif";
    return value;
  }
  function valid(item, value) {
    if (!item.available || value === "") return false;
    if (item.local && !prefs.valid(item.id, value)) return false;
    if (item.options && item.options.length) return item.options.indexOf(String(value)) >= 0;
    var n = Number(value), step = Number(item.step) || 1;
    return isFinite(n) && n >= Number(item.min) && n <= Number(item.max)
      && Math.abs((n - Number(item.min)) / step - Math.round((n - Number(item.min)) / step)) < 0.00001;
  }
  function apply(item, value) {
    if (!valid(item, value)) return;
    if (item.local) {
      prefs.set(item.id, value);
      state.message = "Preferensi aplikasi disimpan.";
      render();
      return;
    }
    if (state.root || item.id.indexOf("hud_") !== 0) {
      if (!window.confirm("Terapkan " + item.label + " = " + optionLabel(item, value) + "?")) return;
    }
    request("apply", item.id, value);
  }
  function restore(item) {
    if (item && item.local) {
      var def = prefs.definitions.filter(function (d) { return d[0] === item.id; })[0];
      if (def && window.confirm("Pulihkan " + item.label + " ke nilai awal?")) {
        prefs.set(item.id, def[2]); state.message = "Preferensi dipulihkan."; render();
      }
      return;
    }
    if (!window.confirm("Pulihkan " + (item ? item.label : "semua kontrol") + " ke nilai awal?")) return;
    if (!item && !state.root) {
      prefs.definitions.forEach(function (d) { prefs.set(d[0], d[2]); });
    }
    request("restore", item ? item.id : "", "");
  }
  function control(item) {
    var row = element("article", undefined, "action-row");
    var heading = element("div", undefined, "action-row-heading");
    heading.appendChild(element("strong", item.label));
    heading.appendChild(element("span", item.available
      ? "Saat ini " + optionLabel(item, String(item.current)) : "Tidak tersedia", "action-badge"));
    row.appendChild(heading);
    if (item.needsPermission) {
      row.appendChild(button("Izinkan pengaturan sistem", function () {
        if (bridge() && bridge().openControlWriteSettings) bridge().openControlWriteSettings();
      }));
    } else if (item.available) {
      var input;
      if (item.options && item.options.length) {
        input = element("select");
        item.options.forEach(function (v) {
          var option = element("option", optionLabel(item, String(v)));
          option.value = String(v); input.appendChild(option);
        });
      } else {
        input = element("input");
        input.type = "number"; input.min = item.min; input.max = item.max; input.step = item.step || 1;
      }
      input.value = String(item.current);
      input.setAttribute("aria-label", "Nilai " + item.label);
      input.disabled = state.busy;
      row.appendChild(input);
      var save = button("Terapkan", function () { apply(item, input.value); });
      function update() { save.disabled = state.busy || !valid(item, input.value) || input.value === String(item.current); }
      input.addEventListener("input", update);
      input.addEventListener("change", update);
      update(); row.appendChild(save);
    }
    if (item.saved || item.local) row.appendChild(button("Pulihkan", function () { restore(item); }));
    return row;
  }
  function render() {
    if (!state.opened) return;
    byId("actionMessage").textContent = state.message;
    byId("actionNonRoot").setAttribute("aria-pressed", String(!state.root));
    byId("actionRoot").setAttribute("aria-pressed", String(state.root));
    byId("actionNonRoot").disabled = byId("actionRoot").disabled = state.busy;
    byId("actionRefresh").disabled = byId("actionRestore").disabled = state.busy;
    var items = state.items.concat(state.root ? [] : prefs.items());
    var query = byId("actionSearch").value.toLowerCase().trim();
    var supported = byId("actionSupported").checked;
    var groups = {}, list = byId("actionList");
    list.textContent = "";
    items.forEach(function (item) {
      var title = group(item);
      if (query && (item.label + " " + title).toLowerCase().indexOf(query) < 0) return;
      if (supported && !item.available && !item.saved) return;
      (groups[title] || (groups[title] = [])).push(item);
    });
    var shown = 0;
    Object.keys(groups).forEach(function (name) {
      var box = element("details", undefined, "action-group");
      box.open = !!query;
      box.appendChild(element("summary", name + " · " + groups[name].length));
      groups[name].forEach(function (item) { box.appendChild(control(item)); shown++; });
      list.appendChild(box);
    });
    byId("actionCount").textContent = shown + " kontrol ditampilkan";
  }
  function mode(root) {
    if (state.busy) return;
    state.root = root; state.items = []; state.message = "";
    byId("actionSearch").value = ""; render(); scan();
  }
  function open() {
    if (state.opened) return;
    focusBefore = document.activeElement;
    state.opened = true; panel.hidden = false;
    document.body.classList.add("actions-open");
    render(); scan(); byId("actionClose").focus();
  }
  function close() {
    state.opened = false; panel.hidden = true;
    document.body.classList.remove("actions-open");
    if (focusBefore && focusBefore.focus) focusBefore.focus();
  }
  window.onControlStudioResult = function (result) {
    var pending = state.pending;
    state.busy = false; state.pending = "";
    state.message = result && result.message || "Respons tidak tersedia.";
    if (pending !== "scan") {
      if (bridge() && bridge().controlStudio) {
        lastActionMessage = state.message;
        request("scan");
        state.message = lastActionMessage + " · Membaca ulang…"; render();
      }
      return;
    }
    state.items = result && Array.isArray(result.items) ? result.items : [];
    if (lastActionMessage) { state.message = lastActionMessage; lastActionMessage = ""; }
    if (state.root && (!result || !result.ok)) {
      state.message += " Aktifkan root melalui dashboard, lalu muat ulang.";
    }
    render();
  };
  window.onControlStudioResume = function () { if (state.opened && !state.busy) scan(); };
  document.querySelectorAll("[data-open-actions]").forEach(function (node) { node.addEventListener("click", open); });
  byId("actionClose").addEventListener("click", close);
  byId("actionCatalog").addEventListener("click", function () {
    var root = state.root, launcher = document.querySelector("[data-open-catalog]");
    close();
    if (launcher) {
      launcher.click();
      if (root && byId("catalogRoot")) byId("catalogRoot").click();
    }
  });
  byId("actionNonRoot").addEventListener("click", function () { mode(false); });
  byId("actionRoot").addEventListener("click", function () { mode(true); });
  byId("actionRefresh").addEventListener("click", scan);
  byId("actionRestore").addEventListener("click", function () { restore(null); });
  byId("actionSearch").addEventListener("input", render);
  byId("actionSupported").addEventListener("change", render);
  var previousBack = window.handleBack;
  window.handleBack = function () {
    if (state.opened) { close(); return true; }
    return previousBack ? previousBack() : false;
  };
  document.addEventListener("keydown", function (event) {
    if (state.opened && event.key === "Escape") { event.preventDefault(); close(); }
  });
  function visual() {
    document.body.classList.toggle("bmp-compact", prefs.get("density") === "compact");
    document.body.classList.toggle("bmp-reduced", prefs.get("motion") === "reduced");
    document.body.style.zoom = prefs.get("zoom") + "%";
    var colors = {cyan: "#22d3ee", blue: "#60a5fa", green: "#4ade80", violet: "#c084fc"};
    document.documentElement.style.setProperty("--cyan", colors[prefs.get("theme")] || colors.cyan);
  }
  document.addEventListener("bmp-action-change", function (event) {
    var id = event.detail.id, value = event.detail.value;
    if (id === "ui_sample" && window.setSpeed) window.setSpeed(Number(value));
    if (id === "history_range" && window.setHistoryRange) window.setHistoryRange(Number(value));
    if (["density", "motion", "zoom", "theme"].indexOf(id) >= 0) visual();
    if (state.opened) render();
  });
  visual();
  if (window.setSpeed) window.setSpeed(Number(prefs.get("ui_sample")));
  if (window.switchTab) window.switchTab(prefs.get("start_tab"));
})();
