"use strict";
const assert = require("node:assert/strict");
const fs = require("node:fs");
const vm = require("node:vm");
const E = require("../assets/www/catalog-engine.js");
const defs = require("../assets/www/catalog-definitions.js");
const BmpActionPrefs = require("../assets/www/action-prefs.js");
const html = fs.readFileSync("assets/www/index.html","utf8");
const ids = new Set(Array.from(html.matchAll(/\bid="([^"]+)"/g), m=>m[1]));
class Element {
  constructor(tag="div") {
    this.tag=tag;this.children=[];this.listeners={};this.attrs={};
    this.value="";this.checked=false;this.hidden=false;this.textContent="";
    this.classList={add(){},remove(){},toggle(){},contains(){return true;}};
  }
  set textContent(v){this._text=String(v);this.children=[];}
  get textContent(){return this._text;}
  appendChild(x){if(x.tag==="fragment")this.children.push(...x.children);else this.children.push(x);return x;}
  setAttribute(k,v){this.attrs[k]=v;}
  addEventListener(k,fn){this.listeners[k]=fn;}
  fire(k){if(this.listeners[k])this.listeners[k].call(this,{preventDefault(){}});}
  focus(){document.activeElement=this;}
  querySelectorAll(){return [];}
  getClientRects(){return [1];}
  getBoundingClientRect(){return {width:320};}
  getContext(){return {setTransform(){},fillRect(){},fillText(){},beginPath(){},moveTo(){},lineTo(){},stroke(){},
    measureText(s){return {width:s.length*5};}};}
}
const elements={};
const launch=new Element("button");
const document={
  body:new Element("body"),activeElement:launch,
  getElementById(id){assert.ok(ids.has(id),"Missing HTML id "+id);return elements[id]||(elements[id]=new Element());},
  createElement(tag){return new Element(tag);},
  createDocumentFragment(){return new Element("fragment");},
  querySelectorAll(){return [launch];},addEventListener(){}
};
const storage={};
const localStorage={getItem(k){return storage[k]||null;},setItem(k,v){storage[k]=v;}};
let forwarded=0, rootRequests=0, visible=[], copied="";
const bridge={setCatalogVisible(v){visible.push(v);},requestRoot(){rootRequests++;},copyText(s){copied=s;}};
const window={MonitorCatalog:E,MonitorCatalogDefinitions:defs,AndroidBridge:bridge,
  onTelemetry(){forwarded++;},handleBack(){return false;},devicePixelRatio:1,addEventListener(){}};
const context={window,document,localStorage,BmpActionPrefs,AndroidBridge:bridge,Date,Math,Number,String,Array,Object,
  setTimeout(fn){fn();return 1;},clearTimeout(){}};
vm.runInNewContext(fs.readFileSync("assets/www/catalog-ui.js","utf8"),context);
const el=id=>document.getElementById(id);
const now=Date.now();
for(let i=0;i<4;i++)window.onTelemetry({mode:"BASIC",timestamp:now-(3-i)*120000,
  status:"Mengisi daya",soc:78+i*2,temperatureC:36,voltageV:4,currentMa:1000,powerW:4});
assert.equal(forwarded,4);
launch.fire("click");
assert.equal(visible[0],true);
assert.match(el("catalogCount").textContent,/50 analisis/);
assert.equal(el("catalogGrid").children.length,12);
const first=el("catalogGrid").children[0];
first.children[0].children[2].fire("click");
assert.ok(JSON.parse(storage.bmp_catalog_preferences_v1).favorites.includes("n01"));
el("catalogSearch").value="Waktu SOC tinggi";el("catalogSearch").fire("input");
assert.equal(el("catalogGrid").children.length,1);
el("catalogGrid").children[0].children[1].fire("click");
assert.equal(el("catalogDetailTitle").textContent,"Waktu SOC tinggi");
el("catalogThreshold").value="90";el("catalogThreshold").fire("change");
assert.equal(JSON.parse(storage.bmp_catalog_preferences_v1).thresholds.n09,90);
el("catalogCopy").fire("click");assert.match(copied,/timestamp_iso,soc/);
assert.equal(window.handleBack(),true);
el("catalogRoot").fire("click");
assert.match(el("catalogCount").textContent,/50 analisis/);
assert.equal(el("catalogRootHint").hidden,false);
el("catalogRequestRoot").fire("click");
assert.equal(rootRequests,1);
assert.deepEqual(visible,[true,false]);
console.log("Monitor catalog UI interaction tests passed.");
