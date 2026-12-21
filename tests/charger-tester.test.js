const assert = require("assert");
const ct = require("../assets/www/charger-tester-metrics.js");

const t0 = 1700000000000;

assert.strictEqual(ct.extractSample(null), null);
assert.strictEqual(ct.extractSample({ mode: "BASIC" }), null);

const basicSample = ct.extractSample({
  mode: "BASIC",
  voltageV: 4.15,
  currentMa: -2000,
  powerW: -8.3,
  status: "Mengisi daya"
}, t0);
assert.strictEqual(basicSample.source, "BASIC");
assert.strictEqual(basicSample.isUsb, false);
assert.ok(Math.abs(basicSample.w - 8.3) < 1e-9);
assert.strictEqual(basicSample.ma, 2000);
assert.strictEqual(basicSample.v, 4.15);

const usbSample = ct.extractSample({
  mode: "LIVE",
  loss: { usbW: 27.0, usbV: 9.0, usbA: 3.0 },
  electrical: { v: 4.2, iMa: 5000, pW: 21.0 }
}, t0);
assert.strictEqual(usbSample.source, "USB");
assert.strictEqual(usbSample.isUsb, true);
assert.strictEqual(usbSample.w, 27.0);
assert.strictEqual(usbSample.v, 9.0);
assert.strictEqual(usbSample.ma, 3000);

const batSample = ct.extractSample({
  mode: "LIVE",
  loss: { usbW: 0, usbV: 0, usbA: 0 },
  electrical: { v: 4.1, iMa: 2500, pW: 10.25 }
}, t0);
assert.strictEqual(batSample.source, "BAT");
assert.strictEqual(batSample.isUsb, false);
assert.strictEqual(batSample.w, 10.25);

assert.strictEqual(ct.summarize([batSample, batSample]).ok, false);

const stableHigh = [
  { ts: t0, w: 26.8, v: 9.0, ma: 2978, isUsb: true, source: "USB" },
  { ts: t0 + 500, w: 27.0, v: 9.01, ma: 2997, isUsb: true, source: "USB" },
  { ts: t0 + 1000, w: 26.9, v: 8.99, ma: 2992, isUsb: true, source: "USB" },
  { ts: t0 + 1500, w: 27.1, v: 9.02, ma: 3004, isUsb: true, source: "USB" }
];
const highSummary = ct.summarize(stableHigh, { label: 'Anker "Pro"', durSec: 15, ts: t0 + 2000 });
assert.strictEqual(highSummary.ok, true);
assert.strictEqual(highSummary.source, "USB");
assert.strictEqual(highSummary.grade, "S");
assert.ok(highSummary.stability > 98);
assert.ok(Math.abs(highSummary.sagV - 0.03) < 1e-9);
assert.ok(highSummary.avgW > 26.9 && highSummary.avgW < 27.0);

const weakUnstable = [
  { ts: t0, w: 2.0, v: 4.8, ma: 420, isUsb: false, source: "BASIC" },
  { ts: t0 + 500, w: 1.0, v: 4.4, ma: 220, isUsb: false, source: "BASIC" },
  { ts: t0 + 1000, w: 2.8, v: 4.9, ma: 570, isUsb: false, source: "BASIC" }
];
const weakSummary = ct.summarize(weakUnstable, { durSec: 15, ts: t0 + 1500 });
assert.strictEqual(weakSummary.ok, true);
assert.strictEqual(weakSummary.source, "BASIC");
assert.ok(weakSummary.score <= 45);
assert.strictEqual(weakSummary.grade, "D");

let history = [];
for (let i = 0; i < 12; i++) {
  history = ct.appendHistory(history, Object.assign({}, highSummary, { ts: t0 + i * 1000 }));
}
assert.strictEqual(history.length, 10);

const csvOut = ct.csv([highSummary]);
assert.ok(csvOut.startsWith('"timestamp_iso","label"'));
assert.ok(csvOut.includes('"Anker ""Pro"""'));
assert.ok(csvOut.includes('"USB"'));
assert.ok(csvOut.includes('"S"'));

console.log("Charger Tester tests passed");
