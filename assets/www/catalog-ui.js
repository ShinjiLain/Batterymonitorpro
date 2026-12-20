(function () {
  "use strict";
  var E=window.MonitorCatalog, defs=window.MonitorCatalogDefinitions;
  var $=function(id){return document.getElementById(id);};
  var storeKey="bmp_catalog_v1", prefKey="bmp_catalog_preferences_v1";
  function pageSize(){return Number(BmpActionPrefs.get("catalog_page"))||12;}
  var samples=[], prefs={favorites:[],thresholds:{}}, root=false, selected=null, limit=pageSize(), hours=Number(BmpActionPrefs.get("catalog_range"))||6;
  var opened=false, focusBefore=null, vectorName="", cache={}, lastMode="", saveWarning=false;
  try {
    var saved=JSON.parse(localStorage.getItem(storeKey)||"[]");
    if(Array.isArray(saved))samples=saved.filter(function(p){return p&&E.num(p.ts)!==null&&p.ts<=Date.now()&&p.ts>=Date.now()-E.DAY;}).sort(function(a,b){return a.ts-b.ts;}).slice(-740);
    var conf=JSON.parse(localStorage.getItem(prefKey)||"{}");
    if(Array.isArray(conf.favorites))prefs.favorites=conf.favorites;
    if(conf.thresholds&&typeof conf.thresholds==="object")prefs.thresholds=conf.thresholds;
  } catch(ignored) {}
  function node(tag,txt,cls) {
    var el=document.createElement(tag);
    if(txt!==undefined&&txt!==null)el.textContent=String(txt);
    if(cls)el.className=cls;
    return el;
  }
  function savePrefs(){try{localStorage.setItem(prefKey,JSON.stringify(prefs));}catch(ignored){}}
  function saveSamples(){
    try{localStorage.setItem(storeKey,JSON.stringify(samples));saveWarning=false;}
    catch(ignored){
      samples=samples.slice(-180);
      try{localStorage.setItem(storeKey,JSON.stringify(samples));}
      catch(again){saveWarning=true;}
    }
  }
  function selectedSamples(){
    var now=Date.now();
    return samples.filter(function(p){return p.ts<=now&&p.ts>=now-hours*3600000;});
  }
  function evaluate(d, data) {
    var key=d.id+":"+hours+":"+samples.length+":"+(samples.length?samples[samples.length-1].ts:0)+":"+String(prefs.thresholds[d.id]);
    if(!cache[key]){
      var result=E.evaluate(d,data,{threshold:prefs.thresholds[d.id]});
      if((d.op==="etaCharge"||d.op==="etaDrain")&&(!data.length||Date.now()-data[data.length-1].ts>360000))result.value=null;
      cache[key]=result;
    }
    return cache[key];
  }
  function format(value,unit){
    var n=E.num(value);
    if(n===null)return "Belum tersedia";
    if(unit==="B")return (n/1073741824).toFixed(2)+" GiB";
    var digits=Math.abs(n)>=100?1:2;
    return Number(n.toFixed(digits)).toLocaleString()+" "+(unit||"");
  }
  var methods={
    last:"Nilai pada sampel terakhir",min:"Nilai terkecil",max:"Nilai terbesar",
    mean:"Rata-rata sampel",p50:"Median sampel",p95:"Persentil ke-95 sampel",
    delta:"Selisih sampel terakhir dan pertama",range:"Selisih maksimum dan minimum",
    slope:"Regresi linear terhadap waktu",chargeSlope:"Regresi SOC pada sesi isi yang sedang berjalan",
    drainSlope:"Regresi SOC pada sesi pemakaian yang sedang berjalan",absmax:"Nilai absolut terbesar",
    aboveTime:"Durasi sampel pada atau di atas ambang",belowTime:"Durasi sampel di bawah ambang",
    fraction:"Bagian waktu saat kondisi aktif",changes:"Jumlah perubahan antar-sampel",
    energyCharge:"Integral daya baterai selama pengisian",energyDrain:"Integral daya baterai selama pemakaian",
    chargeCount:"Jumlah sesi isi yang teramati",drainCount:"Jumlah sesi pakai yang teramati",
    chargeDuration:"Durasi rata-rata sesi isi",drainDuration:"Durasi rata-rata sesi pakai",
    etaCharge:"Proyeksi waktu dari tren SOC sesi isi",etaDrain:"Proyeksi waktu dari tren SOC sesi pakai",
    coverage:"Persentase rentang antara sampel pertama dan terakhir tanpa jeda panjang",
    vector:"Rincian per komponen pada sampel terakhir",vectorPeak:"Puncak per komponen dalam rentang"
  };
  function bounds(d){return d.field==="temp"||d.field==="hot"?[-40,150]:[0,100];}
  function favorite(id){return prefs.favorites.indexOf(id)>=0;}
  function toggleFavorite(id){var i=prefs.favorites.indexOf(id);if(i>=0)prefs.favorites.splice(i,1);else prefs.favorites.push(id);savePrefs();}
  function categories(){
    var el=$("catalogCategory");el.textContent="";
    var all=node("option","Semua kategori");all.value="";el.appendChild(all);
    var seen={};
    defs.filter(function(d){return d.root===root;}).forEach(function(d){
      if(seen[d.category])return;seen[d.category]=true;
      var opt=node("option",d.category);opt.value=d.category;el.appendChild(opt);
    });
  }
  function list(){
    if(!opened||selected)return;
    var data=selectedSamples(), query=$("catalogSearch").value.trim().toLowerCase();
    var category=$("catalogCategory").value, only=$("catalogFavorites").checked;
    var filtered=defs.filter(function(d){return d.root===root&&(!category||d.category===category)
      &&(!only||favorite(d.id))&&(!query||(d.title+" "+d.category+" "+d.id).toLowerCase().indexOf(query)>=0);});
    var fragment=document.createDocumentFragment();
    filtered.slice(0,limit).forEach(function(d){
      var result=evaluate(d,data), box=node("article",null,"catalog-card");
      var top=node("div",null,"catalog-card-top");
      top.appendChild(node("span",d.id.toUpperCase(),"catalog-id"));
      top.appendChild(node("span",d.category,"catalog-category"));
      var star=node("button",favorite(d.id)?"★":"☆","catalog-star");
      star.type="button";star.setAttribute("aria-label",(favorite(d.id)?"Hapus favorit ":"Favorit ")+d.title);
      star.setAttribute("aria-pressed",String(favorite(d.id)));
      star.addEventListener("click",function(){toggleFavorite(d.id);list();});top.appendChild(star);box.appendChild(top);
      var button=node("button",null,"catalog-card-link");button.type="button";
      button.appendChild(node("strong",d.title));
      button.appendChild(node("span",format(result.value,d.unit),"catalog-value"));
      if(result.rows.length)button.appendChild(node("small",result.rows[0].name,"catalog-category"));
      button.addEventListener("click",function(){detail(d);});
      box.appendChild(button);fragment.appendChild(box);
    });
    var grid=$("catalogGrid");grid.textContent="";grid.appendChild(fragment);
    $("catalogCount").textContent=filtered.length+" analisis · "+(root?data.filter(function(p){return p.root;}).length:data.length)+" sampel"
      +(saveWarning?" · penyimpanan penuh":"");
    $("catalogMore").hidden=filtered.length<=limit;
    $("catalogEmpty").hidden=filtered.length>0;
    $("catalogRootHint").hidden=!root||(lastMode==="LIVE"&&data.some(function(p){return p.root&&Date.now()-p.ts<=360000;}));
  }
  function changeMode(mode){
    root=mode;selected=null;limit=pageSize();cache={};
    $("catalogDetail").hidden=true;$("catalogList").hidden=false;
    $("catalogSearch").value="";$("catalogFavorites").checked=false;
    $("catalogBasic").setAttribute("aria-pressed",String(!root));
    $("catalogRoot").setAttribute("aria-pressed",String(root));
    categories();list();
  }
  function draw(d,data){
    var canvas=$("catalogChart"),w=Math.max(250,canvas.getBoundingClientRect().width||300),h=180,scale=window.devicePixelRatio||1;
    canvas.width=Math.round(w*scale);canvas.height=Math.round(h*scale);
    var c=canvas.getContext("2d");c.setTransform(scale,0,0,scale,0,0);
    c.fillStyle="#0a121c";c.fillRect(0,0,w,h);
    var vector=d.op==="vector"||d.op==="vectorPeak";
    var vals=data.map(function(p){return E.num(vector?(p[d.field]||{})[vectorName]:p[d.field]);});
    var valid=vals.filter(function(v){return v!==null;});
    if(!valid.length){c.fillStyle="#9aacc0";c.font="12px sans-serif";c.fillText("Belum ada sampel grafik",12,90);return;}
    var min=Math.min.apply(null,valid),max=Math.max.apply(null,valid),pad=Math.max((max-min)*.1,.1);
    min-=pad;max+=pad;
    var left=43,right=w-9,top=12,bottom=h-24,start=Date.now()-hours*3600000,end=Date.now();
    c.font="10px sans-serif";
    for(var i=0;i<=4;i++){var y=top+(bottom-top)*i/4;c.strokeStyle="#26384c";c.beginPath();c.moveTo(left,y);c.lineTo(right,y);c.stroke();c.fillStyle="#9aacc0";c.fillText((max-(max-min)*i/4).toFixed(1),2,y+3);}
    c.strokeStyle="#55d7f2";c.lineWidth=2;c.beginPath();var prev=null;
    vals.forEach(function(v,i){
      if(v===null){prev=null;return;}
      var p=data[i],x=left+(p.ts-start)/(end-start)*(right-left),y=bottom-(v-min)/(max-min)*(bottom-top);
      if(prev===null||p.ts-prev>360000)c.moveTo(x,y);else c.lineTo(x,y);
      prev=p.ts;c.fillStyle="#55d7f2";c.fillRect(x-1.5,y-1.5,3,3);
    });c.stroke();
    c.fillStyle="#9aacc0";c.fillText(new Date(start).toLocaleTimeString([],{hour:"2-digit",minute:"2-digit"}),left,h-6);
    var t=new Date(end).toLocaleTimeString([],{hour:"2-digit",minute:"2-digit"});c.fillText(t,right-c.measureText(t).width,h-6);
  }
  function detail(d,keepFocus){
    selected=d;$("catalogList").hidden=true;$("catalogDetail").hidden=false;
    $("catalogDetailTitle").textContent=d.title;
    $("catalogMethod").textContent=(d.root?"Mode root · ":"Non-root · ")+d.category+" · "+(methods[d.op]||d.op);
    var data=selectedSamples(),result=evaluate(d,data);
    $("catalogDetailValue").textContent=format(result.value,d.unit);
    var threshold=$("catalogThresholdWrap");threshold.hidden=d.threshold===undefined;
    if(!threshold.hidden){
      var range=bounds(d),input=$("catalogThreshold");
      input.min=range[0];input.max=range[1];
      input.value=prefs.thresholds[d.id]===undefined?d.threshold:prefs.thresholds[d.id];
    }
    var vector=d.op==="vector"||d.op==="vectorPeak",select=$("catalogVector");
    $("catalogVectorWrap").hidden=!vector;select.textContent="";vectorName="";
    if(vector){
      result.rows.forEach(function(r){var o=node("option",r.name);o.value=r.name;select.appendChild(o);});
      if(result.rows.length)vectorName=result.rows[0].name;
    }
    var rows=$("catalogDetailRows");rows.textContent="";
    result.rows.slice(0,20).forEach(function(r){var line=node("div",null,"catalog-row");line.appendChild(node("span",r.name));line.appendChild(node("b",format(r.value,d.unit)));rows.appendChild(line);});
    if(!keepFocus)$("catalogDetailBack").focus();draw(d,data);
  }
  window.openRootAnalysis=function(id){
    var d=defs.find(function(x){return x.root&&x.id===id;});
    if(!d)return;
    open();changeMode(true);detail(d);
  };
  function backDetail(){selected=null;$("catalogDetail").hidden=true;$("catalogList").hidden=false;list();$("catalogSearch").focus();}
  function open(){
    if(opened)return;opened=true;focusBefore=document.activeElement;
    window.__catalogOpen=true;
    if(window.AndroidBridge&&AndroidBridge.setCatalogVisible)AndroidBridge.setCatalogVisible(true);
    $("catalogPanel").hidden=false;document.body.classList.add("catalog-open");
    hours=Number(BmpActionPrefs.get("catalog_range"))||6;$("catalogRange").value=String(hours);
    changeMode(BmpActionPrefs.get("catalog_mode")==="root");$("catalogClose").focus();
  }
  function close(){
    if(!opened)return;opened=false;selected=null;window.__catalogOpen=false;
    if(window.AndroidBridge&&AndroidBridge.setCatalogVisible)AndroidBridge.setCatalogVisible(false);
    $("catalogPanel").hidden=true;document.body.classList.remove("catalog-open");
    if(focusBefore&&focusBefore.focus)focusBefore.focus();
  }
  document.querySelectorAll("[data-open-catalog]").forEach(function(b){b.addEventListener("click",open);});
  $("catalogClose").addEventListener("click",close);
  $("catalogBasic").addEventListener("click",function(){changeMode(false);});
  $("catalogRoot").addEventListener("click",function(){changeMode(true);});
  $("catalogDetailBack").addEventListener("click",backDetail);
  document.addEventListener("bmp-action-change",function(event){
    if(event.detail.id==="catalog_range"){hours=Number(event.detail.value);$("catalogRange").value=String(hours);cache={};}
    if(event.detail.id==="catalog_page")limit=pageSize();
    if(opened){if(selected)detail(selected);else list();}
  });
  var debounce;
  $("catalogSearch").addEventListener("input",function(){clearTimeout(debounce);debounce=setTimeout(function(){limit=pageSize();list();},Number(BmpActionPrefs.get("catalog_delay"))||180);});
  ["catalogCategory","catalogFavorites"].forEach(function(k){$(k).addEventListener("change",function(){limit=pageSize();list();});});
  $("catalogRange").addEventListener("change",function(){hours=Number(this.value)||6;BmpActionPrefs.set("catalog_range",hours);cache={};if(selected)detail(selected);else list();});
  $("catalogMore").addEventListener("click",function(){limit+=pageSize();list();});
  $("catalogVector").addEventListener("change",function(){vectorName=this.value;if(selected)draw(selected,selectedSamples());});
  $("catalogThreshold").addEventListener("change",function(){
    if(!selected)return;var v=E.num(this.value);
    if(v!==null){var range=bounds(selected);prefs.thresholds[selected.id]=Math.max(range[0],Math.min(range[1],v));}
    else delete prefs.thresholds[selected.id];
    savePrefs();cache={};detail(selected);
  });
  $("catalogCopy").addEventListener("click",function(){
    if(!selected)return;
    var data=selectedSamples().filter(function(p){return !selected.root||p.root;});
    var rows=[["timestamp_iso",selected.field]];
    data.forEach(function(p){var v=p[selected.field];if(selected.op==="vector"||selected.op==="vectorPeak")v=(v||{})[vectorName];
      rows.push([new Date(p.ts).toISOString(),E.num(v)]);});
    var csv=rows.map(function(r){return r.map(function(v){return v==null?"":String(v);}).join(",");}).join("\n");
    if(window.AndroidBridge&&AndroidBridge.copyText)AndroidBridge.copyText(csv);
  });
  $("catalogRequestRoot").addEventListener("click",function(){close();if(window.AndroidBridge)AndroidBridge.requestRoot();});
  var oldBack=window.handleBack;
  window.handleBack=function(){if(opened){if(selected)backDetail();else close();return true;}return oldBack?oldBack():false;};
  document.addEventListener("keydown",function(e){
    if(!opened)return;
    if(e.key==="Escape"){e.preventDefault();if(selected)backDetail();else close();}
    if(e.key==="Tab"){
      var items=Array.prototype.slice.call($("catalogPanel").querySelectorAll("button,input,select"))
        .filter(function(x){return !x.hidden&&x.getClientRects().length;});
      if(!items.length)return;
      if(e.shiftKey&&document.activeElement===items[0]){e.preventDefault();items[items.length-1].focus();}
      else if(!e.shiftKey&&document.activeElement===items[items.length-1]){e.preventDefault();items[0].focus();}
    }
  });
  var prior=window.onTelemetry;
  window.onTelemetry=function(d){
    if(d&&(d.mode==="BASIC"||d.mode==="LIVE")){
      lastMode=d.mode;
      var last=samples[samples.length-1],ts=E.num(d.timestamp);
      if(ts!==null&&(!last||ts<last.ts||ts-last.ts>=E.STEP||last.root!==(d.mode==="LIVE"))){
        var next=E.append(samples,d);
        if(next!==samples){samples=next;cache={};saveSamples();
          if(opened){if(selected)detail(selected,true);else list();}}
      }
    }
    if(prior)prior(d);
  };
  var resize;
  window.addEventListener("resize",function(){clearTimeout(resize);resize=setTimeout(function(){if(opened&&selected)draw(selected,selectedSamples());},150);});
})();
