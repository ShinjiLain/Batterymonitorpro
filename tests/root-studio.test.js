"use strict";
const assert=require("node:assert/strict");
const fs=require("node:fs");
const defs=require("../assets/www/catalog-definitions.js");
const root=defs.filter(d=>d.root);
assert.equal(root.length,50);
assert.equal(root.filter(d=>d.screen==="home").length,3);
assert.equal(root.filter(d=>d.screen==="live").length,37);
assert.equal(root.filter(d=>d.screen==="power").length,10);
const java=fs.readFileSync("src/com/bh/monitor/RootControlCenter.java","utf8");
const specs=Array.from(java.matchAll(/\b(?:hw|choice|range)\("([a-z_]+)"/g),m=>m[1]);
assert.equal(specs.length,20);
assert.equal(new Set(specs).size,20);
const html=fs.readFileSync("assets/www/index.html","utf8");
for(const screen of ["home","live","power"])assert.ok(html.includes('data-studio-screen="'+screen+'"'));
assert.ok(html.includes('src="root-studio.js"'));
assert.ok(html.includes('href="root-studio.css"'));
const perf=fs.readFileSync("src/com/bh/monitor/PerformanceControls.java","utf8");
const controls=Array.from(perf.matchAll(/\b(?:vm|disk)\("([a-z_]+)"/g),m=>m[1]);
assert.equal(controls.length,10);
assert.equal(new Set(controls).size,10);
console.log("Root Studio layout and control inventory tests passed.");

const vm=require("node:vm");
class Element {
  constructor(tag,attrs={}) {this.tag=tag;this.attrs=attrs;this.children=[];this.events={};this.value="";this.open=false;}
  set textContent(v){this.text=String(v);this.children=[];}
  get textContent(){return this.text||"";}
  appendChild(n){this.children.push(n);return n;}
  setAttribute(k,v){this.attrs[k]=v;}
  getAttribute(k){return this.attrs[k];}
  addEventListener(k,fn){this.events[k]=fn;}
  click(){if(this.events.click)this.events.click();}
}
const panels=["home","live","power"].map(s=>new Element("section",{"data-studio-screen":s}));
const document={querySelectorAll(){return panels;},createElement(tag){return new Element(tag);}};
const calls=[];
const window={MonitorCatalogDefinitions:defs,confirm(){return true;},openRootAnalysis(id){calls.push(["analysis",id]);},
  AndroidBridge:{studioScan(){calls.push(["scan"]);},studioApply(id,v){calls.push(["apply",id,v]);},
    studioRestore(id){calls.push(["restore",id]);},studioRefresh(hz){calls.push(["hz",hz]);}}};
vm.runInNewContext(fs.readFileSync("assets/www/root-studio.js","utf8"),{window,document,Number,Array,Object,String});
function find(n,text){if(n.textContent===text)return n;for(const c of n.children){const v=find(c,text);if(v)return v;}return null;}
find(panels[0],"Hubungkan & baca root").click();
assert.deepEqual(calls.pop(),["scan"]);
window.onStudioResult({ok:true,items:[
  {id:"cpu_min@policy0",label:"Frekuensi minimum CPU",screen:"home",current:"300",available:true,options:["300","600"]},
  {id:"brightness",label:"Kecerahan layar",screen:"live",current:"100",available:true,options:[],min:1,max:255,step:1},
  {id:"saver",label:"Penghemat daya",screen:"power",current:"0",available:true,options:["0","1"]},
  {id:"perf_swappiness",label:"Kecenderungan swap",screen:"home",group:"Memori",current:"60",available:true,options:[],min:0,max:100,step:1},
  {id:"perf_requests@sda",label:"Kedalaman antrean",screen:"live",group:"Penyimpanan",current:"128",available:false,saved:true,options:[]}
],backupCount:0});
assert.ok(find(panels[0],"Kontrol baca/tulis · 2 target"));
function findNode(n,predicate){if(predicate(n))return n;for(const c of n.children){const v=findNode(c,predicate);if(v)return v;}return null;}
const cpuInput=findNode(panels[0],n=>n.attrs["aria-label"]==="Nilai Frekuensi minimum CPU · policy0");
cpuInput.value="600";cpuInput.events.change();
find(panels[0],"Terapkan").click();
assert.deepEqual(calls.pop(),["apply","cpu_min@policy0","600"]);
window.onStudioResult({ok:true,message:"Tersimpan"});
assert.deepEqual(calls.pop(),["scan"]);
window.onStudioResult({ok:true,items:[],backupCount:1});
find(panels[1],"120 Hz").click();
assert.deepEqual(calls.pop(),["hz",120]);
window.onStudioResult({ok:true,message:"Hz tersimpan"});
assert.deepEqual(calls.pop(),["scan"]);
window.onStudioResult({ok:true,items:[],backupCount:1});
find(panels[2],"Pulihkan semua kontrol").click();
assert.deepEqual(calls.pop(),["restore",""]);
find(panels[2],"Hotspot terakhir ›").click();
assert.deepEqual(calls.pop(),["analysis","r27"]);
console.log("Root Studio interaction tests passed.");
