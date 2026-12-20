const assert = require("assert");
const lab = require("../assets/www/battery-lab-metrics.js");
const start = 1700000000000;
function point(min, kind, soc, temp, power, extra) {
  return Object.assign({ts:start+min*60000, kind, soc, temp, power, root:false,
    cpuSpread:null, gpu:null, zram:null, zones:[], disks:[]}, extra || {});
}
assert.strictEqual(lab.normalize({mode:"DEMO"}), null);
assert.strictEqual(lab.normalize({mode:"BASIC", timestamp:start, status:"Mengisi daya",
  soc:50, temperatureC:35, powerW:-4}).power, 4);
assert.strictEqual(lab.normalize({mode:"LIVE", timestamp:start, hardware:{gpu:{busyPct:0}}}).gpu, null);
let samples = [point(0,"charge",50,40,10), point(3,"charge",52,42,10), point(6,"charge",54,40,8)];
let m = lab.analyze(samples, {target:80,floor:20,temp:40});
assert.strictEqual(m.chargeEta, 39);
assert.strictEqual(m.exposureMinutes, 6);
assert.strictEqual(m.sessions.length, 1);
assert.ok(Math.abs(m.lastSession.wh - .95) < 1e-9);
assert.strictEqual(m.taper, 100);
assert.strictEqual(lab.estimate(samples, "drain", 20), null);
let drain = [point(0,"drain",80,30,4),point(3,"drain",78,31,4),point(6,"drain",76,32,4)];
assert.strictEqual(lab.estimate(drain,"drain",20), 84);
assert.strictEqual(lab.sessions(drain.concat([point(15,"drain",70,31,4)])).length, 2);
m=lab.analyze([point(0,"drain",80,30,4,{root:true,cpuSpread:20,gpu:30,zram:2,
  zones:[{name:"cpu",temp:50}],disks:[{name:"sda",readGiB:1,writeGiB:2}]}),
  point(1,"drain",79,31,4,{root:true,cpuSpread:40,gpu:60,zram:3,
    zones:[{name:"cpu",temp:55}],disks:[{name:"sda",readGiB:2,writeGiB:2}]})],
  {target:80,floor:20,temp:40});
assert.strictEqual(m.zones[0].peak,55);
assert.strictEqual(m.disks[0].read,1024/60);
assert.strictEqual(m.zramMedian,2.5);
assert.strictEqual(m.gpuMedian,45);
assert.strictEqual(lab.append(samples,point(6.1,"charge",55,40,8)).length,3);
assert.ok(lab.csv(samples).includes("timestamp_iso"));
console.log("Battery Lab tests passed");
