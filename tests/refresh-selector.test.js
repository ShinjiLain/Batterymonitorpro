const assert = require("assert");
const fs = require("fs");
const vm = require("vm");
const html = fs.readFileSync("assets/www/index.html", "utf8");
const start = html.indexOf("  window.onRefreshRateState = function(state){");
const end = html.indexOf("  window.onHudState = function(running){", start);
assert(start >= 0 && end > start);

const buttons = [60, 90, 120, 0].map(rate => {
  const classes = new Set();
  return {
    getAttribute: () => String(rate),
    classList: {toggle: (name, enabled) => enabled ? classes.add(name) : classes.delete(name)},
    has: name => classes.has(name)
  };
});
const status = {textContent: ""};
const requests = [];
const window = {AndroidBridge: {setRefreshRate: rate => requests.push(rate)}};
const context = {
  window, hasBridge: true, toast: () => {},
  document: {querySelectorAll: () => buttons},
  $: () => status
};
vm.runInNewContext(html.slice(start, end), context);
window.onRefreshRateState({mode: 60, reported: 60, selected: 120, status: "different"});
assert(buttons[0].has("active"));
assert(buttons[2].has("requested"));
assert(!buttons[2].has("active"));
assert(status.textContent.includes("60 Hz"));
window.setHz(90);
assert.deepStrictEqual(requests, [90]);
assert(!buttons[1].has("active"));
window.onRefreshRateState({mode: 90, reported: 90, selected: 90, status: "active"});
assert(buttons[1].has("active"));
window.onRefreshRateState({mode: 60, selected: 0, status: "failed", windowOnly: 120});
assert(status.textContent.includes("Global gagal"));
window.setHz(0);
assert.deepStrictEqual(requests, [90, 0]);
console.log("Refresh selector tests passed.");
