(function(){
  "use strict";
  var panels=Array.prototype.slice.call(document.querySelectorAll("[data-studio-screen]"));
  var definitions=(window.MonitorCatalogDefinitions||[]).filter(function(d){return d.root;});
  var expanded={},pending="",lastMessage="";
  var state={items:[],ready:false,busy:false,message:"Hubungkan root untuk membaca kontrol perangkat.",backups:0};
  var titles={home:"Pusat Kontrol Root",live:"Layar & Tampilan",power:"Kontrol Daya"};
  var descriptions={home:"CPU dan GPU",live:"Pengaturan layar dan respons",power:"Penghemat daya dan layar saat mengisi"};
  function el(tag,text,cls){var n=document.createElement(tag);if(text!==undefined)n.textContent=text;if(cls)n.className=cls;return n;}
  function button(text,fn,cls){var b=el("button",text,cls||"rs-button");b.type="button";b.disabled=state.busy;b.addEventListener("click",fn);return b;}
  function bridge(){return window.AndroidBridge;}
  function scan(){
    if(state.busy)return;
    if(!bridge()||!bridge().studioScan){state.message="Kontrol tersedia di aplikasi Android.";render();return;}
    pending="scan";state.busy=true;state.message="Membaca kontrol root…";render();bridge().studioScan();
  }
  function action(kind,id,value){
    if(state.busy||!bridge())return;
    var label=kind==="refresh"?"refresh rate":kind==="restore"?"nilai awal":id;
    var question=kind==="restore"?"Pulihkan "+(id?"kontrol ini":"semua kontrol panel")+" ke nilai awal?":
      "Terapkan "+label+" = "+value+"? Perubahan dapat memengaruhi daya dan suhu.";
    if(!window.confirm(question))return;
    pending="action";state.busy=true;state.message="Memproses perubahan…";render();
    if(kind==="apply")bridge().studioApply(id,String(value));
    else if(kind==="restore")bridge().studioRestore(id||"");
    else bridge().studioRefresh(Number(value));
  }
  function analysis(panel,screen){
    var defs=definitions.filter(function(d){return d.screen===screen;});
    var box=el("details",undefined,"rs-analysis"),sum=el("summary","Analisis root · "+defs.length);
    box.appendChild(sum);
    var groups={};
    defs.forEach(function(d){(groups[d.category]||(groups[d.category]=[])).push(d);});
    Object.keys(groups).forEach(function(cat){
      var group=el("div",undefined,"rs-group");group.appendChild(el("h4",cat));
      groups[cat].forEach(function(d){
        group.appendChild(button(d.title+" ›",function(){if(window.openRootAnalysis)window.openRootAnalysis(d.id);},"rs-link"));
      });box.appendChild(group);
    });panel.appendChild(box);
  }
  function control(panel,item){
    var row=el("div",undefined,"rs-row"),head=el("div",undefined,"rs-row-head");
    head.appendChild(el("strong",item.label+(item.id.indexOf("@")>=0?" · "+item.id.split("@")[1]:"")));
    head.appendChild(el("span",item.available?"Saat ini "+item.current:"Tidak tersedia","rs-chip"));row.appendChild(head);
    if(item.available){
      var input;
      if(item.options.length){
        input=el("select");
        item.options.forEach(function(v){var opt=el("option",v);opt.value=v;input.appendChild(opt);});
        var selected=item.options.find(function(v){return v===item.current ||
          (Number.isFinite(Number(v))&&Number(v)===Number(item.current));});
        input.value=selected===undefined?item.options[0]:selected;
      }else{
        input=el("input");input.type="number";input.min=item.min;input.max=item.max;input.step=item.step;input.value=item.current;
      }
      input.setAttribute("aria-label","Nilai "+item.label);input.disabled=state.busy;row.appendChild(input);
      var actions=el("div",undefined,"rs-actions");
      actions.appendChild(button("Terapkan",function(){action("apply",item.id,input.value);}));
      if(item.saved)actions.appendChild(button("Pulihkan",function(){action("restore",item.id);}));
      row.appendChild(actions);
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
      if(state.backups)actions.appendChild(button("Pulihkan semua kontrol",function(){action("restore","","");}));
      panel.appendChild(actions);
      if(screen==="live"){
        var hz=el("div",undefined,"rs-row");hz.appendChild(el("strong","Refresh rate layar"));
        hz.appendChild(el("p","Target mengikuti mode layar yang didukung ROM.","rs-muted"));
        var hzActions=el("div",undefined,"rs-actions");
        [60,90,120,0].forEach(function(v){hzActions.appendChild(button(v?v+" Hz":"Otomatis",function(){action("refresh","",v);}));});
        hz.appendChild(hzActions);panel.appendChild(hz);
      }
      if(state.ready){
        var items=state.items.filter(function(x){return x.screen===screen;});
        var list=el("details",undefined,"rs-controls");list.open=!!expanded[screen];
        list.addEventListener("toggle",function(){expanded[screen]=list.open;});
        list.appendChild(el("summary","Kontrol baca/tulis · "+items.length+" target"));
        items.forEach(function(item){control(list,item);});panel.appendChild(list);
      }else panel.appendChild(el("p","Izin root diminta saat Anda menghubungkan panel. Dukungan tiap kontrol bergantung pada perangkat.","rs-muted"));
      analysis(panel,screen);
    });
  }
  window.onStudioResult=function(result){
    if(!result){state.busy=false;pending="";state.message="Respons root tidak tersedia.";render();return;}
    if(pending==="action"){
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