(function () {
  "use strict";
  var byId = function (id) { return document.getElementById(id); };
  var card = byId("appPowerCard");
  if (!card) return;

  var BUCKETS = ["active", "working_set", "frequent", "rare", "restricted"];
  var busy = false;

  function bridge() { return window.AndroidBridge; }
  function el(tag, text, cls) {
    var node = document.createElement(tag);
    if (text !== undefined && text !== null) node.textContent = String(text);
    if (cls) node.className = cls;
    return node;
  }
  function parsePayload(raw) {
    if (!raw) return {};
    if (typeof raw === "object") return raw;
    try { return JSON.parse(raw); } catch (ignored) { return {}; }
  }
  function setStatus(text, warn) {
    var box = byId("appPowerList");
    if (!box) return;
    box.textContent = "";
    box.appendChild(el("div", text, "ap-status" + (warn ? " warn" : "")));
  }
  function notify(msg) {
    if (window.AndroidBridge && window.AndroidBridge.toast) window.AndroidBridge.toast(msg);
  }

  function scan() {
    if (busy) return;
    if (!bridge() || !bridge().scanAppPower) {
      setStatus("Fitur ini tersedia di APK Android dengan akses Root.", true);
      return;
    }
    busy = true;
    var q = (byId("appPowerFilter") && byId("appPowerFilter").value) || "";
    setStatus("Memindai aplikasi pihak ketiga & bucket standby...", false);
    bridge().scanAppPower(q);
  }

  function setBucket(pkg, bucket) {
    if (busy || !bridge() || !bridge().setAppStandbyBucket) return;
    if (!window.confirm("Atur " + pkg + " ke standby bucket '" + bucket + "'?")) return;
    busy = true;
    bridge().setAppStandbyBucket(pkg, bucket);
  }

  function setRunBg(pkg, allow) {
    if (busy || !bridge() || !bridge().setAppRunInBackground) return;
    var q = (allow ? "Izinkan " : "Batasi ") + pkg + " berjalan di latar belakang?";
    if (!window.confirm(q)) return;
    busy = true;
    bridge().setAppRunInBackground(pkg, !!allow);
  }

  function forceStop(pkg) {
    if (busy || !bridge() || !bridge().forceStopApp) return;
    if (!window.confirm("Hentikan paksa aplikasi " + pkg + "?")) return;
    busy = true;
    bridge().forceStopApp(pkg);
  }

  function restoreSession() {
    if (busy) return;
    if (!bridge() || !bridge().restoreAppPower) {
      setStatus("Fitur ini tersedia di APK Android dengan akses Root.", true);
      return;
    }
    if (!window.confirm("Pulihkan seluruh perubahan standby bucket & RUN_IN_BACKGROUND sesi ini?")) return;
    busy = true;
    bridge().restoreAppPower();
  }

  window.onAppPowerScan = function (raw) {
    busy = false;
    var d = parsePayload(raw);
    var badge = byId("appPowerBadge");
    var info = byId("appPowerBackupInfo");
    var list = byId("appPowerList");
    if (!list) return;

    if (!d.ok) {
      if (badge) { badge.textContent = "NO ROOT"; badge.className = "pill warn"; }
      setStatus(d.error || "Root diperlukan untuk membaca aplikasi pihak ketiga.", true);
      return;
    }

    if (badge) { badge.textContent = (d.shown || 0) + " APPS"; badge.className = "pill ok"; }
    if (info) info.textContent = (d.backupCount || 0) + " backup";
    list.textContent = "";

    var apps = Array.isArray(d.apps) ? d.apps : [];
    if (!apps.length) {
      list.appendChild(el("div", "Tidak ada aplikasi pihak ketiga yang cocok.", "log-empty"));
      return;
    }

    if (d.capped) {
      list.appendChild(el("div", "Menampilkan " + d.shown + " dari " + d.totalMatched + " aplikasi. Gunakan filter untuk mempersempit.", "ap-status"));
    }

    apps.forEach(function (app) {
      var item = el("div", null, "ap-item");
      var head = el("div", null, "ap-item-head");
      head.appendChild(el("div", app.pkg, "ap-pkg"));
      var tone = (app.bucket === "restricted" || app.bucket === "rare") ? "ok" : (app.bucket === "active" ? "warn" : "");
      head.appendChild(el("span", app.bucket || "unknown", "pill " + tone));
      item.appendChild(head);

      var chips = el("div", null, "ap-chips");
      BUCKETS.forEach(function (b) {
        var chip = el("button", b.replace("_", " "), "ap-chip" + (app.bucket === b ? " active" : ""));
        chip.type = "button";
        chip.addEventListener("click", function () { setBucket(app.pkg, b); });
        chips.appendChild(chip);
      });
      item.appendChild(chips);

      var restrictedBg = app.runBg === "ignore" || app.runBg === "deny";
      item.appendChild(el("div", "RUN_IN_BACKGROUND: " + (app.runBg || "unknown"), "ap-bg-note"));

      var acts = el("div", null, "ap-acts");
      var bgBtn = el("button", restrictedBg ? "Izinkan BG" : "Batasi BG", "sbtn " + (restrictedBg ? "sel" : "cyan"));
      bgBtn.type = "button";
      bgBtn.addEventListener("click", function () { setRunBg(app.pkg, restrictedBg); });
      var stopBtn = el("button", "Force Stop", "sbtn red");
      stopBtn.type = "button";
      stopBtn.addEventListener("click", function () { forceStop(app.pkg); });
      acts.appendChild(bgBtn);
      acts.appendChild(stopBtn);
      item.appendChild(acts);

      list.appendChild(item);
    });
  };

  window.onAppPowerAction = function (raw) {
    busy = false;
    var d = parsePayload(raw);
    notify(d.message || d.error || "Operasi selesai.");
    if (d.ok) setTimeout(scan, 250);
  };

  var scanBtn = byId("appPowerScanBtn");
  if (scanBtn) scanBtn.addEventListener("click", scan);
  var restoreBtn = byId("appPowerRestoreBtn");
  if (restoreBtn) restoreBtn.addEventListener("click", restoreSession);
  var filterInput = byId("appPowerFilter");
  if (filterInput) filterInput.addEventListener("keydown", function (ev) {
    if (ev.key === "Enter") scan();
  });
})();
