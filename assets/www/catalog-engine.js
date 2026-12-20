(function (root, factory) {
  var api = factory();
  if (typeof module === "object" && module.exports) module.exports = api;
  else root.MonitorCatalog = api;
})(typeof window !== "undefined" ? window : this, function () {
  "use strict";
  var MIN = 60000, GAP = 360000, DAY = 86400000, STEP = 120000;
  function num(v) {
    if (v === null || v === undefined || v === "" || typeof v === "boolean") return null;
    var n = Number(v); return isFinite(n) ? n : null;
  }
  function bounded(v, lo, hi) { var n = num(v); return n !== null && n >= lo && n <= hi ? n : null; }
  function positive(v) { var n = num(v); return n !== null && n > 0 ? n : null; }
  function mapRows(rows, key, value) {
    var out = {};
    (rows || []).forEach(function (r) {
      var n = num(r[value]);
      if (r[key] && n !== null && n >= 0) out[String(r[key])] = n;
    });
    return out;
  }
  function normalize(d, previous) {
    if (!d || (d.mode !== "BASIC" && d.mode !== "LIVE")) return null;
    var root = d.mode === "LIVE", p = root ? (d.platform || {}) : d;
    var hw = d.hardware || {}, gpu = hw.gpu || {}, th = d.thermal || {};
    var cap = d.capacity || {}, el = d.electrical || {}, loss = d.loss || {};
    var status = String(d.status || "").toLowerCase();
    var kind = status === "charging" || status === "mengisi daya" ? 1
      : status === "discharging" || status === "menggunakan baterai" ? -1 : 0;
    var out = {ts:num(d.timestamp), root:root, kind:kind};
    if (out.ts === null || out.ts <= 0) return null;
    out.soc = root && cap.sysAvailable === false ? null : bounded(root ? cap.sys : p.soc, 0, 100);
    out.temp = root && loss.tempAvailable === false ? null : bounded(root ? loss.tempC : p.temperatureC, -40, 100);
    out.voltage = positive(root ? el.v : p.voltageV);
    out.current = root ? (num(el.iRaw) !== null ? num(el.iMaSigned) : null) : num(p.currentMa);
    out.power = root ? (num(el.iRaw) !== null && num(el.vRaw) !== null ? num(el.pW) : null) : num(p.powerW);
    if (out.power !== null) out.power = Math.abs(out.power);
    out.charge = root ? positive(cap.nowMah) : num(p.chargeMah);
    out.energy = num(p.energyWh);
    out.ram = num(p.memoryAvailableBytes);
    out.ramTotal = positive(p.memoryTotalBytes);
    out.storage = num(p.storageAvailableBytes);
    out.storageTotal = positive(p.storageTotalBytes);
    out.hz = positive((d.meta || {}).activeHz || p.refreshHz);
    out.saver = typeof p.powerSaver === "boolean" ? Number(p.powerSaver) : null;
    out.lowMemory = typeof p.lowMemory === "boolean" ? Number(p.lowMemory) : null;
    out.plugged = typeof p.plugged === "boolean" ? Number(p.plugged) : null;
    out.thermal = bounded(p.thermalStatus, 0, 6);
    out.uptime = num(p.uptimeMs);
    if (!root) return out;
    var cores = (hw.cpuCoreUsage || []).filter(function (c) { return num(c.usagePct) !== null && c.usagePct >= 0; });
    var cv = cores.map(function (c) { return c.usagePct; });
    out.cpu = hw.cpuUsageReady ? bounded(hw.cpuUsageAvg, 0, 100) : null;
    out.spread = cv.length > 1 ? Math.max.apply(null, cv)-Math.min.apply(null, cv) : null;
    out.cores = mapRows(cores, "name", "usagePct");
    out.busyCores = cv.length ? cv.filter(function (v) { return v >= 80; }).length : null;
    out.idleCores = cv.length ? cv.filter(function (v) { return v <= 10; }).length : null;
    var load = String(hw.loadAvg || "").trim().split(/\s+/);
    [0,1,2].forEach(function (i) { out["load"+i] = num(load[i]); });
    out.clusterMhz = mapRows(hw.cpuClusters, "name", "curMhz");
    out.clusterPct = mapRows(hw.cpuClusters, "name", "pct");
    out.residency = {};
    (hw.cpuResidency || []).forEach(function (v) {
      if (v.name && v.bins && v.bins.length) {
        var bin=v.bins[0], mhz=num(bin.mhz);
        out.residency[v.name+(mhz===null?"":" · "+Math.round(mhz)+" MHz")] = num(bin.percent);
      }
    });
    out.gpu = gpu.busyReady ? bounded(gpu.busyPct, 0, 100) : null;
    out.gpuMhz = positive(gpu.curMhz); out.gpuMax = positive(gpu.maxMhz);
    out.gpuRatio = out.gpuMhz && out.gpuMax ? out.gpuMhz / out.gpuMax * 100 : null;
    out.hot = th.sensorCount > 0 ? num(th.hotspotC) : null;
    out.tmin = th.sensorCount > 0 ? num(th.minC) : null;
    out.tavg = th.sensorCount > 0 ? num(th.avgC) : null;
    out.tspread = out.hot !== null && out.tmin !== null ? out.hot-out.tmin : null;
    out.tcode = th.statusRaw === "" ? null : bounded(th.statusCode, 0, 6);
    out.zones = mapRows(th.zones, "name", "tempC");
    var ramReady = positive(hw.ramTotalGb) !== null;
    out.cache = ramReady ? num(hw.ramCachedMb) : null; out.dirty = ramReady ? num(hw.ramDirtyMb) : null;
    out.writeback = ramReady ? num(hw.ramWritebackMb) : null; out.reclaim = ramReady ? num(hw.ramReclaimableMb) : null;
    out.shmem = ramReady ? num(hw.ramShmemMb) : null; out.ramPct = ramReady ? bounded(hw.ramPct, 0, 100) : null;
    out.swap = num(hw.swapUsedGb); out.swapPct = positive(hw.swapTotalGb) ? num(hw.swapPct) : null;
    out.zratio = positive(hw.zramRatio); out.zsaved = positive(hw.zramOrigMb) ? num(hw.zramSavedMb) : null;
    out.zused = positive(hw.zramDiskGb) ? num(hw.zramUsedMb) : null;
    out.disk = {};
    (hw.storageDevices || []).slice(0,8).forEach(function (v) {
      if (!v.name) return;
      var old = previous && previous.root && previous.diskCounters && previous.diskCounters[v.name];
      var dt = previous ? out.ts-previous.ts : 0;
      var counters = {r:num(v.readGb), w:num(v.writeGb), ro:num(v.readOps), wo:num(v.writeOps)};
      if (!out.diskCounters) out.diskCounters = {};
      out.diskCounters[v.name] = counters;
      if (!old || dt <= 0 || dt > GAP) return;
      [["r","read"],["w","write"],["ro","readOps"],["wo","writeOps"]].forEach(function (pair) {
        var a=counters[pair[0]], b=num(old[pair[0]]);
        if (a !== null && b !== null && a >= b) {
          var rate = (a-b)*1000/dt * (pair[0].length === 1 ? 1024 : 1);
          if (!out.disk[pair[1]]) out.disk[pair[1]] = {};
          out.disk[pair[1]][v.name] = rate;
        }
      });
    });
    out.diskRead = out.disk.read || {};
    out.diskWrite = out.disk.write || {};
    return out;
  }
  function append(history, d) {
    var last=history[history.length-1], ts=num(d && d.timestamp);
    if (ts === null) return history;
    var clean=history.filter(function (p) { return p && p.ts <= ts && p.ts >= ts-DAY; });
    last=clean[clean.length-1];
    if (last && ts-last.ts < STEP && last.root === (d.mode === "LIVE")) return history;
    var point=normalize(d,last);
    if (!point) return history;
    clean.push(point); return clean.slice(-740);
  }
  function vals(a, field) {
    return a.map(function (p) { return num(p[field]); }).filter(function (n) { return n !== null; });
  }
  function quant(a,q) {
    if (!a.length) return null;
    var v=a.slice().sort(function(x,y){return x-y;}), x=(v.length-1)*q;
    return v[Math.floor(x)]+(v[Math.ceil(x)]-v[Math.floor(x)])*(x%1);
  }
  function slope(a, field, kind) {
    var pts=a.filter(function(p){return num(p[field])!==null && (kind===undefined || p.kind===kind);});
    if (pts.length<3 || pts[pts.length-1].ts-pts[0].ts<300000) return null;
    var origin=pts[0].ts, xs=pts.map(function(p){return (p.ts-origin)/3600000;});
    var ys=pts.map(function(p){return p[field];}), n=pts.length;
    var mx=xs.reduce(function(s,v){return s+v;},0)/n, my=ys.reduce(function(s,v){return s+v;},0)/n;
    var top=0,bot=0;
    for(var i=0;i<n;i++){top+=(xs[i]-mx)*(ys[i]-my);bot+=(xs[i]-mx)*(xs[i]-mx);}
    return bot>0?top/bot:null;
  }
  function intervals(a, fn) {
    for(var i=1;i<a.length;i++){var dt=a[i].ts-a[i-1].ts;if(dt>0&&dt<=GAP)fn(a[i-1],a[i],dt);}
  }
  function sessionDurations(a,kind) {
    var out=[], start=null,last=null;
    a.forEach(function(p){
      if(start!==null&&(p.kind!==kind||p.ts-last>GAP)){out.push((last-start)/MIN);start=null;}
      if(p.kind===kind){if(start===null)start=p.ts;last=p.ts;}
    });
    if(start!==null)out.push((last-start)/MIN);
    return out;
  }
  function vector(a, field, peak) {
    var out=Object.create(null);
    (peak?a:a.slice(-1)).forEach(function(p){
      var obj=p[field]||{};
      Object.keys(obj).forEach(function(k){var v=num(obj[k]);if(v!==null)out[k]=out[k]===undefined?v:Math.max(out[k],v);});
    });
    return Object.keys(out).map(function(k){return {name:k,value:out[k]};}).sort(function(x,y){return y.value-x.value;});
  }
  function evaluate(def, samples, config) {
    var field=def.field, op=def.op, a=def.root?samples.filter(function(p){return p.root;}):samples;
    var v=vals(a,field), value=null, rows=[], count=v.length;
    var threshold=config && num(config.threshold)!==null?Number(config.threshold):def.threshold;
    if(op==="vector"||op==="vectorPeak"){
      rows=vector(a,field,op==="vectorPeak");value=rows.length?rows[0].value:null;
    } else if(op==="last") value=a.length?num(a[a.length-1][field]):null;
    else if(op==="min")value=quant(v,0);
    else if(op==="max")value=quant(v,1);
    else if(op==="mean")value=v.length?v.reduce(function(s,x){return s+x;},0)/v.length:null;
    else if(op==="p50")value=quant(v,.5);
    else if(op==="p95")value=quant(v,.95);
    else if(op==="absmax")value=v.length?Math.max.apply(null,v.map(Math.abs)):null;
    else if(op==="delta")value=v.length>=2?v[v.length-1]-v[0]:null;
    else if(op==="range")value=v.length>=2?quant(v,1)-quant(v,0):null;
    else if(op==="slope")value=slope(a,field);
    else if(op==="chargeSlope"||op==="drainSlope"){
      var kind=op==="chargeSlope"?1:-1;
      var lastKind=a.length?a[a.length-1].kind:0, tail=[];
      for(var i=a.length-1;i>=0;i--){if(a[i].kind!==kind||(tail.length&&tail[0].ts-a[i].ts>GAP))break;tail.unshift(a[i]);}
      value=lastKind===kind?slope(tail,field):null;
    } else if(op==="changes"){
      value=0;var pairs=0;intervals(a,function(p,q){if(num(p[field])!==null&&num(q[field])!==null){pairs++;if(p[field]!==q[field])value++;}});
      if(!pairs)value=null;
    } else if(op==="aboveTime"||op==="belowTime"||op==="fraction"){
      var total=0,matched=0;
      intervals(a,function(p,q,dt){if(num(p[field])===null||num(q[field])===null)return;
        total+=dt;var yes=op==="belowTime"?p[field]<threshold:op==="aboveTime"?p[field]>=threshold:!!p[field];
        if(yes)matched+=dt;
      });
      value=total?(op==="fraction"?100*matched/total:matched/MIN):null;
    } else if(op==="energyCharge"||op==="energyDrain"){
      var energy=0,used=0, k=op==="energyCharge"?1:-1;
      intervals(a,function(p,q,dt){if(p.kind===k&&q.kind===k&&num(p.power)!==null&&num(q.power)!==null){
        energy+=(p.power+q.power)/2*dt/3600000;used+=dt;}});
      value=used?energy:null;
    } else if(op==="chargeCount"||op==="drainCount"||op==="chargeDuration"||op==="drainDuration"){
      var ds=sessionDurations(a,op.indexOf("charge")===0?1:-1);
      value=ds.length?(op.indexOf("Count")>=0?ds.length:ds.reduce(function(s,x){return s+x;},0)/ds.length):null;
    } else if(op==="etaCharge"||op==="etaDrain"){
      var kind=op==="etaCharge"?1:-1, target=threshold, last=a[a.length-1];
      if(last&&num(last.soc)!==null){
        if((kind===1&&last.soc>=target)||(kind===-1&&last.soc<=target))value=0;
        else if(last.kind===kind){
          var tail=[];for(var i=a.length-1;i>=0;i--){if(a[i].kind!==kind||last.ts-a[i].ts>1800000||(tail.length&&tail[0].ts-a[i].ts>GAP))break;tail.unshift(a[i]);}
          var rate=slope(tail,"soc");
          if(rate!==null&&rate*kind>0)value=(target-last.soc)/rate*60;
        }
      }
    } else if(op==="coverage"||op==="gaps"){
      var observed=0,gaps=0;
      for(var j=1;j<a.length;j++){var dt=a[j].ts-a[j-1].ts;if(dt>0&&dt<=GAP)observed+=dt;else if(dt>GAP)gaps++;}
      value=op==="gaps"?gaps:(a.length>1&&a[a.length-1].ts>a[0].ts?100*observed/(a[a.length-1].ts-a[0].ts):null);
    }
    return {value:value,rows:rows,count:count};
  }
  return {MIN:MIN,DAY:DAY,STEP:STEP,num:num,normalize:normalize,append:append,evaluate:evaluate,quant:quant};
});
