const assert = require("assert");
const st = require("../assets/www/speed-test-metrics.js");

assert.strictEqual(st.formatMbps(null), "—");
assert.strictEqual(st.formatMbps(123.45), "123");
assert.strictEqual(st.formatMbps(42.34), "42.3");
assert.strictEqual(st.formatMbps(4.567), "4.57");

assert.strictEqual(st.formatMs(-1), "—");
assert.strictEqual(st.formatMs(18.24), "18.2 ms");
assert.strictEqual(st.formatMs(142.8), "143 ms");

assert.strictEqual(st.formatBytesMb(12500000), "12.5 MB");

assert.strictEqual(st.gaugeRatio(0), 0);
assert.ok(st.gaugeRatio(25) > 0.4 && st.gaugeRatio(25) < 0.5);
assert.strictEqual(st.gaugeRatio(2500), 1);

assert.strictEqual(st.bufferbloat(20, 22, 23).grade, "A+");
assert.strictEqual(st.bufferbloat(20, 42, 35).grade, "A");
assert.strictEqual(st.bufferbloat(20, 70, 30).grade, "B");
assert.strictEqual(st.bufferbloat(20, 120, 90).grade, "C");
assert.strictEqual(st.bufferbloat(20, 300, 100).grade, "D");
assert.strictEqual(st.bufferbloat(20, 500, 100).grade, "F");
assert.strictEqual(st.bufferbloat(null, 50, 50).grade, "—");

const fast = st.capabilities(220, 80, 18);
assert.ok(fast.items.every((i) => i.ok));
assert.ok(fast.verdict.includes("Sangat cepat"));

const slow = st.capabilities(1.5, 0.8, 210);
assert.strictEqual(slow.items.find((i) => i.label === "Streaming 4K HDR").ok, false);
assert.ok(slow.verdict.includes("Lambat"));

const impact = st.powerImpact([
  { w: -2.0, tempC: 32.0 },
  { w: 4.0, tempC: 32.5 }
]);
assert.ok(Math.abs(impact.avgW - 3.0) < 1e-9);
assert.ok(Math.abs(impact.deltaTempC - 0.5) < 1e-9);

let hist = [];
for (let i = 0; i < 12; i++) {
  hist = st.appendHistory(hist, {
    ts: 1700000000000 + i * 1000,
    networkType: "Wi-Fi",
    serverHost: "speed.cloudflare.com",
    serverPop: "CGK",
    profile: "standard",
    dlMbps: 85.5,
    ulMbps: 34.2,
    pingMs: 14.1,
    dlLoadedMs: 22.0,
    ulLoadedMs: 29.0,
    jitterMs: 2.3,
    bloatGrade: "A",
    totalBytes: 42000000,
    avgW: 2.1,
    deltaTempC: 0.3
  });
}
assert.strictEqual(hist.length, 10);
const outCsv = st.csv(hist);
assert.ok(outCsv.startsWith('"timestamp_iso","network"'));
assert.ok(outCsv.includes('"CGK"'));
assert.ok(outCsv.includes('"85.50"'));

console.log("Speed Test metrics tests passed");
