"use strict";
const assert = require("node:assert/strict");
const E = require("../assets/www/catalog-engine.js");
const defs = require("../assets/www/catalog-definitions.js");

assert.equal(defs.filter(d => d.root).length, 50);
assert.equal(defs.filter(d => !d.root).length, 50);
assert.equal(new Set(defs.map(d => d.id)).size, 100);
assert.equal(new Set(defs.map(d => [d.root,d.field,d.op,d.threshold].join("|"))).size, 100);

const base = 1700000000000;
function basic(i, extra = {}) {
  return {mode:"BASIC",timestamp:base+i*120000,status:"Mengisi daya",
    soc:40+i,temperatureC:32+i,voltageV:4,currentMa:1000,powerW:4,
    chargeMah:2000,energyWh:8,memoryAvailableBytes:1000,memoryTotalBytes:4000,
    storageAvailableBytes:8000,storageTotalBytes:10000,refreshHz:120,
    powerSaver:false,lowMemory:false,plugged:true,thermalStatus:1,...extra};
}
function live(i, extra = {}) {
  return {mode:"LIVE",timestamp:base+i*120000,status:"Charging",
    capacity:{sys:40+i,nowMah:2000},electrical:{v:4,iRaw:"1000",vRaw:"4000",iMaSigned:1000,pW:4},
    loss:{tempC:32+i},platform:basic(i),meta:{activeHz:120},
    thermal:{sensorCount:2,hotspotC:45,minC:32,avgC:38,statusCode:2,
      zones:[{name:"cpu",tempC:45},{name:"battery",tempC:32}]},
    hardware:{cpuUsageReady:true,cpuUsageAvg:60,cpuCoreUsage:[{name:"cpu0",usagePct:30},{name:"cpu1",usagePct:90}],
      cpuClusters:[{name:"policy0",curMhz:1200,pct:60}],
      cpuResidency:[{name:"policy0",bins:[{percent:75},{percent:25}]}],
      loadAvg:"1.00 2.00 3.00",gpu:{busyReady:true,busyPct:75,curMhz:500,maxMhz:1000},
      ramTotalGb:8,ramPct:75,ramCachedMb:200,ramDirtyMb:10,ramWritebackMb:2,ramReclaimableMb:100,
      ramShmemMb:12,swapTotalGb:2,swapUsedGb:1,swapPct:50,zramRatio:2,zramOrigMb:300,
      zramSavedMb:150,zramDiskGb:2,zramUsedMb:150,
      storageDevices:[{name:"disk0",readGb:10+i/2,writeGb:20+i/4,readOps:100+i*120,writeOps:200+i*60}]},
    ...extra};
}
function near(actual, expected) { assert.ok(Math.abs(actual-expected)<1e-6, actual+" != "+expected); }
let a = [];
for(let i=0;i<4;i++) a=E.append(a,basic(i));
assert.equal(a.length,4);
assert.equal(E.append(a,basic(3)),a);
assert.equal(E.normalize({mode:"DEMO",timestamp:base}),null);
function calc(id, samples, threshold) {
  const def=defs.find(d=>d.id===id);
  assert.ok(def,id);
  return E.evaluate(def,samples,{threshold});
}
near(calc("n06",a).value,30);
near(calc("n09",a,42).value,2);
near(calc("n24",a).value,1000);
near(calc("n27",a).value,4);
near(calc("n32",a).value,0.4);
near(calc("n38",a,80).value,74);
assert.equal(calc("n50",a).value,100);
assert.equal(calc("r01",a).value,null);
let root=[];
for(let i=0;i<4;i++) root=E.append(root,live(i));
assert.equal(root.length,4);
assert.equal(root[0].load1,2);
assert.equal(root[0].spread,60);
assert.equal(root[0].residency.policy0,75);
assert.equal(calc("r08",root).rows[0].name,"cpu1");
assert.equal(calc("r32",root).rows.length,2);
near(calc("r49",root).rows[0].value,512/120);
near(calc("r50",root).rows[0].value,256/120);
const reset=E.normalize(live(4,{hardware:{storageDevices:[{name:"disk0",readGb:1,writeGb:1}]}}),root[3]);
assert.equal(Object.keys(reset.diskRead).length,0);
const missing=E.normalize(live(5,{hardware:{gpu:{busyReady:false},cpuUsageReady:false}}));
assert.equal(missing.gpu,null);
assert.equal(missing.cpu,null);
const unavailable=E.normalize(live(6,{capacity:{sys:0,sysAvailable:false},loss:{tempC:0,tempAvailable:false},electrical:{iRaw:"N/A",vRaw:"4000",pW:0},hardware:{ramPct:0}}));
assert.equal(unavailable.soc,null);assert.equal(unavailable.temp,null);assert.equal(unavailable.power,null);assert.equal(unavailable.ramPct,null);
const gap=[a[0],{...a[1],ts:base+900000}, {...a[2],ts:base+1020000}];
near(calc("n50",gap).value,100*120000/1020000);
const drain=[];
for(let i=0;i<4;i++) drain.push(E.normalize(basic(i,{status:"Menggunakan baterai",soc:80-i})));
near(calc("n08",drain).value,-30);
near(calc("n39",drain,70).value,14);
assert.equal(calc("n33",a).value,null);
assert.equal(calc("n34",a).value,1);
assert.equal(calc("n32",[a[0],{...a[1],ts:base+900000}]).value,null);
for(const def of defs) {
  const result=E.evaluate(def,def.root?root:a);
  assert.ok(result.value===null||Number.isFinite(result.value),def.id);
  assert.ok(Array.isArray(result.rows),def.id);
}
console.log("Monitor catalog tests passed (100 analyses).");
