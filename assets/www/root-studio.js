(function(){
  "use strict";
  var panels=Array.prototype.slice.call(document.querySelectorAll("[data-studio-screen]"));
  var definitions=(window.MonitorCatalogDefinitions||[]).filter(function(d){return d.root;});
  var expanded={},drafts={},pending="",pendingId="",pendingKind="",lastMessage="";
  var state={items:[],ready:false,busy:false,onlySupported:false,message:"Hubungkan root untuk membaca kontrol perangkat.",backups:0};
  var titles={home:"Kontrol CPU, GPU & Memori",live:"Kontrol Layar & Penyimpanan",power:"Kontrol Daya"};
  var descriptions={home:"Ubah kebijakan frekuensi dan pengelolaan memori.",live:"Atur respons tampilan dan antrean I/O.",power:"Atur penghemat daya dan layar saat tersambung."};
  function el(tag,text,cls){var n=document.createElement(tag);if(text!==undefined)n.textContent=text;if(cls)n.className=cls;return n;}
  function button(text,fn,cls){var b=el("button",text,cls||"rs-button");b.type="button";b.disabled=state.busy;b.addEventListener("click",fn);return b;}
  function bridge(){return window.AndroidBridge;}
  function scan(){
    if(state.busy)return;
    if(!bridge()||!bridge().studioScan){state.message="Kontrol tersedia di aplikasi Android.";render();return;}
    pending="scan";state.busy=true;state.message="Membaca kontrol root…";render();bridge().studioScan();
  }
  function action(kind,id,value,label){
    if(state.busy||!bridge())return;
    var question=kind==="restore"?"Pulihkan "+(label||"semua kontrol")+" ke nilai awal?":
      "Terapkan "+(label||"refresh rate")+" = "+value+"? Perubahan dapat memengaruhi daya dan suhu.";
    if(!window.confirm(question))return;
    pending="action";pendingId=id;pendingKind=kind;state.busy=true;state.message="Memproses perubahan…";render();
    if(kind==="apply")bridge().studioApply(id,String(value));
    else if(kind==="restore")bridge().studioRestore(id||"");
    else bridge().studioRefresh(Number(value));
  }
  function detailBox(key,title,defaultOpen){
    var box=el("details",undefined,"rs-section");
    box.open=expanded[key]===undefined?defaultOpen:expanded[key];
    box.addEventListener("toggle",function(){expanded[key]=box.open;});
    box.appendChild(el("summary",title));return box;
  }
  function analysis(panel,screen){
    var defs=definitions.filter(function(d){return d.screen===screen;});
    var box=detailBox("analysis:"+screen,"Analisis root · "+defs.length,false),groups={};
    defs.forEach(function(d){(groups[d.category]||(groups[d.category]=[])).push(d);});
    Object.keys(groups).forEach(function(cat){
      var group=el("div",undefined,"rs-group");group.appendChild(el("h4",cat));
      groups[cat].forEach(function(d){
        group.appendChild(button(d.title+" ›",function(){if(window.openRootAnalysis)window.openRootAnalysis(d.id);},"rs-link"));
      });box.appendChild(group);
    });panel.appendChild(box);
  }
  function groupFor(item){
    if(item.group)return item.group;
    if(item.id.indexOf("cpu_")===0)return "CPU";
    if(item.id.indexOf("gpu_")===0)return "GPU";
    return item.screen==="power"?"Daya":"Layar & respons";
  }
  function same(a,b){return a===b || (a!==""&&b!==""&&isFinite(Number(a))&&isFinite(Number(b))&&Number(a)===Number(b));}
  function valid(item,value){
    if(!item.available||value===undefined||value===null||String(value).trim()==="")return false;
    if(item.options&&item.options.length)return item.options.some(function(v){return same(v,value);});
    var n=Number(value),steps=(n-Number(item.min))/Number(item.step||1);
    return isFinite(n)&&n>=Number(item.min)&&n<=Number(item.max)&&Math.abs(steps-Math.round(steps))<0.00001;
  }
  function control(panel,item){
    var row=el("div",undefined,"rs-row"),head=el("div",undefined,"rs-row-head");
    var label=item.label+(item.id.indexOf("@")>=0?" · "+item.id.split("@")[1]:"");
    head.appendChild(el("strong",label));
    head.appendChild(el("span",item.available?"Saat ini "+item.current:"Tidak tersedia","rs-chip"));row.appendChild(head);
    if(item.available){
      var input,value=Object.prototype.hasOwnProperty.call(drafts,item.id)?drafts[item.id]:item.current;
      if(item.options&&item.options.length){
        input=el("select");
        item.options.forEach(function(v){var opt=el("option",v);opt.value=v;input.appendChild(opt);});
        var selected=item.options.find(function(v){return same(v,value);});
        input.value=selected===undefined?"":selected;
      }else{
        input=el("input");input.type="number";input.min=item.min;input.max=item.max;input.step=item.step;input.value=value;
      }
      input.setAttribute("aria-label","Nilai "+label);input.disabled=state.busy;row.appendChild(input);
      var actions=el("div",undefined,"rs-actions");
      var apply=button("Terapkan",function(){
        if(valid(item,input.value)&&!same(item.current,input.value))action("apply",item.id,input.value,label);
      });
      function update(){
        drafts[item.id]=input.value;
        apply.disabled=state.busy||!valid(item,input.value)||same(item.current,input.value);
      }
      input.addEventListener("input",update);input.addEventListener("change",update);
      apply.disabled=state.busy||!valid(item,input.value)||same(item.current,input.value);
      actions.appendChild(apply);
      if(item.saved)actions.appendChild(button("Pulihkan",function(){action("restore",item.id,"",label);}));
      row.appendChild(actions);
    }else if(item.saved){
      row.appendChild(button("Pulihkan",function(){action("restore",item.id,"",label);}));
    }
    panel.appendChild(row);
  }
  function render(){
    panels.forEach(function(panel){
      var screen=panel.getAttribute("data-studio-screen");panel.textContent="";
      var header=el("div",undefined,"rs-header"),title=el("div");
      title.appendChild(el("div","ROOT STUDIO","rs-kicker"));
      title.appendChild(el("h2",titles[screen]));header.appendChild(title);panel.appendChild(header);
      panel.appendChild(el("p",descriptions[screen],"rs-muted"));
      var status=el("p",state.message,"rs-status");status.setAttribute("role","status");panel.appendChild(status);
      var actions=el("div",undefined,"rs-actions");
      actions.appendChild(button(state.ready?"Baca ulang":"Hubungkan & baca root",scan));
      if(state.backups)actions.appendChild(button("Pulihkan semua kontrol",function(){action("restore","","","semua kontrol");}));
      panel.appendChild(actions);
      if(screen==="live"){
        var hz=el("div",undefined,"rs-row");hz.appendChild(el("strong","Refresh rate layar"));
        hz.appendChild(el("p","Target mengikuti mode layar yang didukung ROM.","rs-muted"));
        var hzActions=el("div",undefined,"rs-actions");
        [60,90,120,0].forEach(function(v){hzActions.appendChild(button(v?v+" Hz":"Otomatis",function(){action("refresh","",v,"refresh rate");}));});
        hz.appendChild(hzActions);panel.appendChild(hz);
      }
      if(state.ready){
        var items=state.items.filter(function(x){return x.screen===screen;});
        var list=detailBox("controls:"+screen,"Kontrol baca/tulis · "+items.length+" target",true);
        list.appendChild(el("p","Ubah nilai, lalu tekan Terapkan. Pulihkan memakai cadangan sebelum perubahan.","rs-muted"));
        list.appendChild(button(state.onlySupported?"Tampilkan semua":"Hanya yang didukung",function(){
          state.onlySupported=!state.onlySupported;render();
        }));
        var groups={};
        items.forEach(function(item){
          if(state.onlySupported&&!item.available&&!item.saved)return;
          var group=groupFor(item);(groups[group]||(groups[group]=[])).push(item);
        });
        Object.keys(groups).forEach(function(group){
          var values=groups[group],count=values.filter(function(x){return x.available;}).length;
          var box=detailBox("group:"+screen+":"+group,group+" · "+count+"/"+values.length+" tersedia",true);
          values.forEach(function(item){control(box,item);});list.appendChild(box);
        });
        panel.appendChild(list);
      }else panel.appendChild(el("p","Izin root diminta saat Anda menghubungkan panel. Dukungan tiap kontrol bergantung pada perangkat.","rs-muted"));
      analysis(panel,screen);
    });
  }
  window.onStudioResult=function(result){
    if(!result){state.busy=false;pending="";state.message="Respons root tidak tersedia.";render();return;}
    if(pending==="action"){
      if(result.ok){
        if(pendingKind==="restore"&&!pendingId)drafts={};
        else if(pendingId)delete drafts[pendingId];
      }
      lastMessage=result.message||"Operasi selesai.";
      pending="scan";state.message=lastMessage+" · Membaca ulang…";render();bridge().studioScan();return;
    }
    state.busy=false;pending="";
    if(Array.isArray(result.items)){
      state.items=result.items;state.ready=true;state.backups=result.backupCount||0;
      state.message=lastMessage||result.message||"Data diperbarui.";
    }else{
      state.ready=false;state.message=(lastMessage?lastMessage+" · ":"")+(result.message||"Pembacaan gagal.");
    }
    lastMessage="";render();
  };
  render();
})();