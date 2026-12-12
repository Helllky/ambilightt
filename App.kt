package com.example.ambilight

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.AlertDialog
import android.provider.MediaStore
import android.os.Environment
import android.content.ContentValues
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import java.util.Calendar
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/* JS-прослойка: делает navigator.bluetooth рабочим внутри WebView через нативный Bluetooth */
private const val SHIM = """
(function(){
window.onerror=function(m){window.__errShown=true;setTimeout(function(){var e=document.getElementById("msg");if(e)e.textContent="Ошибка страницы: "+m},0)};
var pend={},nid=1,devs={};
function hex(v){return Array.prototype.map.call(v,function(b){return ("0"+b.toString(16)).slice(-2)}).join("")}
window.__bleResult=function(id,ok,data){var p=pend[id];if(!p)return;delete pend[id];
 if(ok)p.res(data);else{var e=new Error(String(data));if(String(data).indexOf("NotFoundError")===0)e.name="NotFoundError";p.rej(e)}};
function call(m,a){return new Promise(function(res,rej){var id=nid++;pend[id]={res:res,rej:rej};
 try{AndroidBle.invoke(id,m,JSON.stringify(a||{}))}catch(e){delete pend[id];rej(e)}})}
function Char(addr,c){this._a=addr;this.uuid=c.uuid;this.properties={write:!!c.write,writeWithoutResponse:!!c.wnr}}
Char.prototype.writeValueWithoutResponse=function(v){return call("write",{a:this._a,c:this.uuid,h:hex(v),nr:true})};
Char.prototype.writeValue=function(v){return call("write",{a:this._a,c:this.uuid,h:hex(v),nr:false})};
function mk(info){
 var d={id:info.id,name:info.name||null,_l:[]};
 d.gatt={device:d,connected:false,_svc:[],
  connect:function(){return call("connect",{a:d.id}).then(function(svc){d.gatt.connected=true;d.gatt._svc=svc;return d.gatt})},
  disconnect:function(){d.gatt.connected=false;call("disconnect",{a:d.id}).catch(function(){})},
  getPrimaryServices:function(){return Promise.resolve(d.gatt._svc.map(function(s){
   return {uuid:s.uuid,getCharacteristics:function(){return Promise.resolve(s.chars.map(function(c){return new Char(d.id,c)}))}}}))}};
 d.addEventListener=function(t,f){if(t==="gattserverdisconnected")d._l.push(f)};
 devs[d.id]=d;return d}
window.__bleDevice=function(id,name){return mk({id:id,name:name})};
window.__bleEvent=function(a){var d=devs[a];if(!d)return;d.gatt.connected=false;d._l.forEach(function(f){try{f({target:d})}catch(e){}})};
Object.defineProperty(navigator,"bluetooth",{value:{requestDevice:function(){return call("scan").then(mk)}},configurable:true});
})();
"""

private val PAGE_PARTS = listOf(
"""<!DOCTYPE html>
<html lang="ru">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>Lumo</title>
<style>
:root{--bg:#f4f3f0;--card:#fff;--tx:#1d1d1f;--mut:#6b6b70;--bd:#e3e1dc;--ac:#e8890c;box-sizing:border-box;padding-top:env(safe-area-inset-top,0px);padding-bottom:env(safe-area-inset-bottom,0px)}
@media (prefers-color-scheme:dark){:root:not([data-theme="light"]){--bg:#121214;--card:#1c1c20;--tx:#f2f2f4;--mut:#9a9aa2;--bd:#2e2e34;--ac:#ffa11f}}
:root[data-theme="dark"]{--bg:#121214;--card:#1c1c20;--tx:#f2f2f4;--mut:#9a9aa2;--bd:#2e2e34;--ac:#ffa11f}
*{box-sizing:border-box}
html{scroll-padding-top:env(safe-area-inset-top,0px)}
body{margin:0;background:var(--bg);color:var(--tx);font:16px/1.4 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}
main{max-width:520px;margin:0 auto;padding:16px}
h1{font-size:22px;margin:4px 0 14px}
.card{background:var(--card);border:1px solid var(--bd);border-radius:16px;padding:14px;margin-bottom:12px}
.card h2{font-size:13px;text-transform:uppercase;letter-spacing:.06em;color:var(--mut);margin:0 0 10px;font-weight:600}
.row{display:flex;gap:8px;flex-wrap:wrap}
button,select{font:inherit;color:var(--tx);background:var(--bg);border:1px solid var(--bd);border-radius:12px;padding:10px 14px;cursor:pointer}
select{padding:6px 8px;font-size:13px;max-width:130px}
button:active{transform:scale(.97)}
button.pri{background:var(--ac);border-color:var(--ac);color:#111;font-weight:600}
.big{flex:1;padding:16px;font-size:17px}
.dev{display:flex;align-items:center;gap:8px;padding:8px 0;border-top:1px solid var(--bd)}
.dev:first-child{border-top:0}
.dot{width:22px;height:22px;border-radius:50%;border:1px solid var(--bd);flex:none}
.dev label{flex:1;display:flex;align-items:center;gap:8px;min-width:0}
.dev small{color:var(--mut)}
input[type=checkbox]{width:20px;height:20px;accent-color:var(--ac);flex:none}
input[type=range]{width:100%;accent-color:var(--ac);height:32px}
#hue{-webkit-appearance:none;appearance:none;height:18px;border-radius:9px;background:linear-gradient(90deg,#f00,#ff0,#0f0,#0ff,#00f,#f0f,#f00)}
#hue::-webkit-slider-thumb{-webkit-appearance:none;width:28px;height:28px;border-radius:50%;background:#fff;border:3px solid #333}
#hue::-moz-range-thumb{width:24px;height:24px;border-radius:50%;background:#fff;border:3px solid #333}
.lbl{display:flex;justify-content:space-between;color:var(--mut);font-size:14px;margin-top:8px}
.hint{color:var(--mut);font-size:13px;margin:8px 0 0}
#msg{min-height:20px;font-size:13px;color:var(--mut);margin:0 2px 8px}
#preview{height:70px;border-radius:12px;border:1px solid var(--bd);margin-bottom:12px;transition:background .15s}
pre{margin:0;font:12px/1.5 ui-monospace,Menlo,monospace;color:var(--mut);white-space:pre-wrap;word-break:break-all}
:root{--bg:#f7efe6;--g1:#ffe4cc;--g2:#e8dcf8;--card:rgba(255,255,255,.7);--card-solid:#fffaf4;--tx:#33261f;--mut:#8a7a6f;--bd:rgba(120,90,60,.14);--ac:#f19a6b;--field:rgba(255,255,255,.75);--track:rgba(120,90,60,.15);--sh:0 10px 30px -12px rgba(120,80,40,.28)}
@media (prefers-color-scheme:dark){:root:not([data-theme="light"]){--bg:#17141d;--g1:#3a2433;--g2:#1f2a44;--card:rgba(255,255,255,.06);--card-solid:#221d2b;--tx:#f4eef8;--mut:#a79eb3;--bd:rgba(255,255,255,.09);--ac:#ffb37a;--field:rgba(255,255,255,.08);--track:rgba(255,255,255,.14);--sh:0 10px 30px -12px rgba(0,0,0,.6)}}
:root[data-theme="dark"]{--bg:#17141d;--g1:#3a2433;--g2:#1f2a44;--card:rgba(255,255,255,.06);--card-solid:#221d2b;--tx:#f4eef8;--mut:#a79eb3;--bd:rgba(255,255,255,.09);--ac:#ffb37a;--field:rgba(255,255,255,.08);--track:rgba(255,255,255,.14);--sh:0 10px 30px -12px rgba(0,0,0,.6)}
body{background:radial-gradient(120% 55% at 0% 0%,var(--g1),transparent 65%),radial-gradient(100% 50% at 100% 25%,var(--g2),transparent 65%),var(--bg);background-attachment:fixed}
h1{font-size:26px;font-weight:700;letter-spacing:-.01em}
.card{background:var(--card);border:1px solid var(--bd);border-radius:28px;padding:18px;box-shadow:var(--sh);-webkit-backdrop-filter:blur(14px);backdrop-filter:blur(14px)}
.card h2{text-transform:none;letter-spacing:.02em;font-size:14px}
button,select{background:var(--field);border:1px solid var(--bd);border-radius:999px;padding:11px 18px;transition:transform .12s,background .2s}
select{padding:7px 12px;font-size:13px;max-width:110px}
button.pri{background:linear-gradient(135deg,#ffc58a,#f48f7c);border:0;color:#3a1c10;box-shadow:0 8px 20px -8px rgba(240,120,90,.6)}
.big{padding:18px;font-size:17px}
.row{gap:10px}
.dev{padding:10px 0}
.dot{width:28px;height:28px;box-shadow:0 0 0 3px var(--card-solid),0 3px 10px rgba(0,0,0,.2)}
.ic{padding:8px 11px;font-size:15px}
.nm{flex:1;min-width:0;font:inherit;color:var(--tx);background:var(--field);border:1px solid var(--ac);border-radius:999px;padding:6px 12px;outline:0}
#preview{height:96px;border-radius:30px;border:0;box-shadow:inset 0 0 0 1px rgba(255,255,255,.35),var(--sh)}
input[type=range]:not(#hue){-webkit-appearance:none;appearance:none;height:14px;border-radius:999px;background:var(--track);margin:6px 0}
input[type=range]::-webkit-slider-thumb{-webkit-appearance:none;width:28px;height:28px;border-radius:50%;background:#fff;border:0;box-shadow:0 2px 10px rgba(0,0,0,.28)}
input[type=range]::-moz-range-thumb{width:28px;height:28px;border-radius:50%;background:#fff;border:0;box-shadow:0 2px 10px rgba(0,0,0,.28)}
#hue{height:18px;border-radius:999px;margin:6px 0}
pre{background:var(--field);border-radius:18px;padding:12px}
.sheet{position:fixed;inset:0;z-index:50;display:flex;align-items:flex-end;justify-content:center;background:rgba(30,20,14,.4);-webkit-backdrop-filter:blur(6px);backdrop-filter:blur(6px)}
.sheet[hidden]{display:none}
.panel{width:100%;max-width:520px;max-height:82vh;overflow:auto;background:var(--card-solid);color:var(--tx);border-radius:32px 32px 0 0;padding:20px 16px calc(20px + env(safe-area-inset-bottom,0px));animation:up .25s ease}
@keyframes up{from{transform:translateY(4""",
"""0px);opacity:0}to{transform:none;opacity:1}}
.ph{display:flex;justify-content:space-between;align-items:center;margin-bottom:14px;font-size:20px}
#scenes{display:grid;grid-template-columns:1fr 1fr;gap:12px}
#scenes button{height:92px;border:0;border-radius:26px;font-size:16px;font-weight:600;color:#fff;text-shadow:0 1px 6px rgba(0,0,0,.25);box-shadow:0 8px 18px -10px rgba(0,0,0,.5)}
#scenes button:nth-child(1){background:linear-gradient(135deg,#ffe2b0,#ffb36b);color:#4a2a10;text-shadow:none}
#scenes button:nth-child(2){background:linear-gradient(135deg,#ffffff,#e6e9f2);color:#333;text-shadow:none}
#scenes button:nth-child(3){background:linear-gradient(135deg,#ffcf8a,#e69a4d)}
#scenes button:nth-child(4){background:linear-gradient(135deg,#6a4fb8,#2a1a5e)}
#scenes button:nth-child(5){background:linear-gradient(135deg,#ff9a5a,#e0407a)}
#scenes button:nth-child(6){background:linear-gradient(135deg,#5b3a52,#241526)}
#scenes button:nth-child(7){background:linear-gradient(135deg,#46b8ff,#1f5fd6)}
#scenes button:nth-child(8){background:linear-gradient(135deg,#6fd68a,#228a58)}

.top{display:flex;justify-content:space-between;align-items:center}
.top h1{margin:4px 0 14px}
.seg{display:flex;gap:8px;margin-bottom:18px}
.seg button{flex:1;padding:11px 8px}
.sh{font-size:14px;color:var(--mut);margin:6px 0 10px;font-weight:600}
details.devmenu{margin-top:6px}
details.devmenu summary{cursor:pointer;color:var(--mut);padding:10px 0;font-size:14px}

.tm{font:inherit;font-size:36px;text-align:center;width:100%;padding:12px;border-radius:24px;border:1px solid var(--bd);background:var(--field);color:var(--tx);margin-bottom:16px}
.days{display:flex;gap:6px}
.days button{flex:1;min-width:0;padding:10px 0}
.devrow{display:flex;justify-content:space-between;align-items:center;gap:12px}
.cnt{font-size:20px;font-weight:600}

.dialwrap{position:relative;width:220px;height:220px;margin:6px auto 4px}
.ptr{position:absolute;top:-4px;left:50%;margin-left:-9px;width:0;height:0;border-left:9px solid transparent;border-right:9px solid transparent;border-bottom:14px solid var(--ac);z-index:3}
.dial{position:absolute;inset:0;border-radius:50%;background:radial-gradient(circle,var(--card-solid) 0%,var(--card) 70%);border:1px solid var(--bd);box-shadow:var(--sh);touch-action:none;transition:transform .3s}
.dial .it{position:absolute;left:50%;top:50%;width:54px;height:54px;margin:-27px 0 0 -27px;border-radius:50%;border:2px solid var(--card-solid);box-shadow:0 4px 12px rgba(0,0,0,.25);transform-origin:center}
.palette{display:flex;justify-content:space-between;gap:8px;margin-top:4px}
.sw{flex:1;height:44px;border-radius:16px;border:2px solid var(--card-solid);box-shadow:0 4px 12px rgba(0,0,0,.2);cursor:pointer;padding:0}

:root[data-theme="dark"]{--bg:#07070a;--g1:#1a1024;--g2:#0b1722;--card:#111115;--card-solid:#16161b;--bd:rgba(255,255,255,.10);--field:rgba(255,255,255,.07);--track:rgba(255,255,255,.14)}
main{padding-bottom:130px}
.round{width:48px;height:48px;border-radius:50%;padding:0;display:flex;align-items:center;justify-content:center;flex:none}
.dialrow{display:flex;align-items:center;justify-content:center;gap:16px;margin:4px 0 0}
.dialwrap{position:relative;width:104px;height:104px;margin:0;overflow:hidden;border-radius:50%;border:2px solid var(--bd);background:var(--card-solid);box-shadow:inset 0 6px 18px rgba(0,0,0,.35),var(--sh);flex:none}
.dial{position:absolute;inset:auto;left:-78px;top:18px;width:260px;height:260px;border-radius:50%;background:transparent;border:0;box-shadow:none;touch-action:none;transition:transform .3s}
.dial .it{width:66px;height:66px;margin:-33px 0 0 -33px;border-width:4px}
.dial .it::after{content:"";position:absolute;inset:30%;border-radius:50%;background:rgba(0,0,0,.2);box-shadow:inset 0 2px 4px rgba(255,255,255,.25)}
.dname{text-align:center;font-weight:700;font-size:17px;margin:8px 0 12px}
.dock{position:fixed;left:14px;right:14px;bottom:calc(14px + env(safe-area-inset-bottom,0px));display:flex;gap:12px;align-items:center;z-index:20;max-width:520px;margin:0 auto}
.dockbar{flex:1;display:flex;justify-content:space-around;background:var(--card);border:1px solid var(--bd);border-radius:999px;padding:8px;-webkit-backdrop-filter:blur(16px);backdrop-filter:blur(16px);box-shadow:var(--sh)}
.dockbar button{width:56px;height:56px;border-radius:50%;border:0;background:transparent;display:flex;align-items:center;justify-content:center;padding:0}
.fab{width:70px;height:70px;border-radius:50%;border:3px solid var(--card-solid);background:linear-gradient(135deg,#ff9ed0,#a58bff,#6bb7ff);color:#fff;display:flex;align-items:center;justify-content:center;padding:0;box-shadow:0 10px 26px -6px rgba(120,100,255,.55);flex:none}
.fab.dim{filter:grayscale(.85) brightness(.85)}

#preview{height:8px;border-radius:999px;margin:0 12px 12px;box-shadow:none;border:0}
#msg{min-height:0;margin:0 4px 10px}
#msg:empty{display:none}
.stgrid{display:grid;grid-template-columns:1fr 1fr;gap:10px}
.stc{background:var(--field);border:1px solid var(--bd);border-radius:22px;padding:14px}
.stv{font-size:20px;font-weight:700}
.stl{font-size:13px;color:var(--mut);margin-top:2px}
.bars{display:flex;align-items:flex-end;justify-content:space-between;gap:8px;height:130px;margin-top:20px}
.bar{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:flex-end;height:100%;font-size:12px;color:var(--mut);gap:6px}
.bar i{display:block;width:100%;border-radius:10px;background:linear-gradient(180deg,#ff9ed0,#a58bff);min-height:4px}

:root,:root[data-theme="dark"],:root[data-theme="light"]{--ac:hsl(30,78%,60%);--ac2:hsl(30,85%,72%);--ac3:hsl(30,70%,46%)}
button.pri{background:linear-gradient(135deg,var(--ac2),var(--ac));border:0;color:#1b1b20;box-shadow:0 8px 20px -8px var(--ac)}
.fab{background:linear-gradient(135deg,var(--ac2),var(--ac3));box-shadow:0 10px 26px -6px var(--ac)}
.bar i{background:linear-gradient(180deg,var(--ac2),var(--ac3))}
main{padding-top:22px;position:relative;z-index:2}
.qh{display:flex;justify-co""",
"""ntent:space-between;align-items:center;margin-bottom:10px}
.qh h2{margin:0}
.lnk{border:0;background:transparent;color:var(--ac);font-weight:600;padding:6px 8px}
.tx{position:absolute;top:6px;right:6px;width:26px;height:26px;border-radius:50%;background:rgba(0,0,0,.38);display:flex;align-items:center;justify-content:center;color:#fff}
.dial{transition:none;will-change:transform}
#orbs{position:fixed;inset:0;overflow:hidden;z-index:0;pointer-events:none}
.orb{position:absolute;display:block;border-radius:50%;background:var(--ac);filter:blur(70px);opacity:.30;will-change:transform}
.orb:nth-child(1){width:340px;height:340px;left:-120px;top:6%;animation:o1 26s ease-in-out infinite alternate}
.orb:nth-child(2){width:300px;height:300px;right:-110px;top:34%;background:var(--ac2);opacity:.22;animation:o2 31s ease-in-out infinite alternate}
.orb:nth-child(3){width:360px;height:360px;left:12%;bottom:-140px;background:var(--ac3);opacity:.26;animation:o3 37s ease-in-out infinite alternate}
.orb:nth-child(4){width:220px;height:220px;right:8%;top:-60px;opacity:.20;animation:o4 23s ease-in-out infinite alternate}
@keyframes o1{from{transform:translate(0,0) scale(1)}to{transform:translate(120px,160px) scale(1.25)}}
@keyframes o2{from{transform:translate(0,0) scale(1.1)}to{transform:translate(-140px,-120px) scale(.85)}}
@keyframes o3{from{transform:translate(0,0) scale(.9)}to{transform:translate(160px,-110px) scale(1.2)}}
@keyframes o4{from{transform:translate(0,0)}to{transform:translate(-90px,200px) scale(1.3)}}
#grain{position:fixed;left:-50%;top:-50%;width:200%;height:200%;z-index:1;pointer-events:none;opacity:.07;background-image:url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='160' height='160'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='.85' numOctaves='2' stitchTiles='stitch'/%3E%3CfeColorMatrix values='0 0 0 0 1 0 0 0 0 1 0 0 0 0 1 0 0 0 .7 0'/%3E%3C/filter%3E%3Crect width='100%25' height='100%25' filter='url(%23n)'/%3E%3C/svg%3E");animation:gr 1.4s steps(5) infinite}
@keyframes gr{0%{transform:translate(0,0)}20%{transform:translate(-3%,2%)}40%{transform:translate(2%,-3%)}60%{transform:translate(-2%,-1%)}80%{transform:translate(3%,3%)}100%{transform:translate(0,0)}}
:root[data-theme="light"] #grain{filter:invert(1);opacity:.06}
body.noorbs #orbs,body.noorbs #grain{display:none}
@media (prefers-reduced-motion:reduce){.orb,#grain{animation:none}}
</style>
</head>
<body>
<div id="orbs"><i class="orb"></i><i class="orb"></i><i class="orb"></i><i class="orb"></i></div>
<div id="grain"></div>
<main>

<div id="preview"></div>
<p id="msg"></p>

<div class="card">
<div class="devrow"><div><h2 style="margin:0 0 4px">Устройства</h2><div id="devCount" class="cnt">Нет устройств</div></div><button class="pri" id="add">+ Добавить</button></div>
</div>

<div style="display:none"><button id="on">Включить</button><button id="off">Выключить</button></div>

<div class="card">
<div class="qh"><h2>Быстрые</h2><button class="lnk" id="allScn">Все сцены</button></div>
<div class="row" id="quick" style="gap:8px"></div>
</div>
<div class="card">
<h2>Тема</h2>
<div class="dialrow"><button class="ic round" id="dPrev" aria-label="Предыдущая тема"><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M15 5l-7 7 7 7"/></svg></button><div class="dialwrap"><div id="dial" class="dial"></div></div><button class="ic round" id="dNext" aria-label="Следующая тема"><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M9 5l7 7-7 7"/></svg></button></div>
<div id="dialName" class="dname">Тёплая</div>
<div id="palette" class="palette"></div>
<h2 style="margin-top:18px">Цвет</h2>
<input type="range" id="hue" min="0" max="360" value="30">
<div class="lbl"><span>Насыщенность</span><span id="sv">100%</span></div>
<input type="range" id="sat" min="0" max="100" value="100">
<div class="lbl"><span>Яркость</span><span id="bv">100%</span></div>
<input type="range" id="bri" min="1" max="100" value="100">
</div>

<div class="card" style="display:none">
<h2>Сцены</h2>
<div class="row"><button class="big" id="openScenes">Выбрать сцену</button></div>
</div>

<div class="card" id="schedCard" hidden>
<h2>Расписание</h2>
<div id="schedList"></div>
<div class="row" style="margin-top:10px"><button class="pri" id="addSched">+ Правило</button></div>
<p class="hint">Лента включается и выключается сама, даже когда приложение закрыто. Телефон должен быть рядом с лентой. На Xiaomi и Redmi включите для Lumo «Автозапуск» и «Без ограничений» в разделе батареи.</p>
</div>




</main>

<div class="dock"><div class="dockbar"><button id="dkScenes" aria-label="Сцены"><svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="4" y="4" width="6.5" height="6.5" rx="1.8"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.8"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.8"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.8"/></svg></button><button id="dkSched" aria-label="Расписание"><svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/></svg></button><button id="dkStats" aria-label="Статистика"><svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M5 20V10M12 20V4M19 20v-7"/></svg></button><button id="openSet" aria-label="Настройки"><svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="3"/><path d="M12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9l2.1 2.1M17 16.9""",
"""l2.1 2.1M4.9 19.1L7 17M17 7l2.1-2.1"/></svg></button></div><button id="fab" class="fab" aria-label="Включить или выключить"><svg viewBox="0 0 24 24" width="30" height="30" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3v9"/><path d="M6.3 6.8a8 8 0 1 0 11.4 0"/></svg></button></div>

<div id="statsheet" class="sheet" hidden>
<div class="panel">
<div class="ph"><b>Статистика</b><button class="ic" id="closeStats"><svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M6 6l12 12M18 6L6 18"/></svg></button></div>
<div class="stgrid">
<div class="stc"><div class="stv" id="stToday">0 мин</div><div class="stl">Сегодня</div></div>
<div class="stc"><div class="stv" id="stWeek">0 мин</div><div class="stl">За 7 дней</div></div>
<div class="stc"><div class="stv" id="stOns">0</div><div class="stl">Включений</div></div>
<div class="stc"><div class="stv" id="stFav">нет данных</div><div class="stl">Любимая сцена</div></div>
</div>
<div class="bars" id="stBars"></div>
<button class="big" id="stReset" style="width:100%;margin-top:18px">Сбросить статистику</button>
</div>
</div>

<div id="sheet" class="sheet" hidden>
<div class="panel">
<div class="ph"><b>Сцены</b><button class="ic" id="closeScenes"><svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M6 6l12 12M18 6L6 18"/></svg></button></div>
<div id="scenes"></div>
<div class="row" style="margin-top:14px"><button id="pinMode" class="big" style="flex:1">Закрепить</button></div>
<h2 class="sh" style="margin:18px 0 8px">Своя сцена</h2>
<div class="row"><input type="text" id="scnName" maxlength="20" placeholder="Название" style="flex:1;min-width:0;font:inherit;color:var(--tx);background:var(--field);border:1px solid var(--bd);border-radius:999px;padding:11px 16px"><button class="pri" id="saveScn">Сохранить</button></div>
<p class="hint">Сохраняется текущий цвет ленты. Закрепить можно до трёх сцен.</p>
</div>
</div>

<div id="setsheet" class="sheet" hidden>
<div class="panel">
<div class="ph"><b>Настройки</b><button class="ic" id="closeSet"><svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M6 6l12 12M18 6L6 18"/></svg></button></div>
<h2 class="sh">Устройства</h2>
<div id="devs"></div>
<label class="hint" style="display:flex;gap:8px;align-items:center;margin:10px 0 20px"><input type="checkbox" id="rgbw"> Есть отдельный белый канал (RGBW)</label>
<div id="bgSec"><h2 class="sh">Работа в фоне</h2><div class="row" style="margin:0 0 20px"><button class="big" id="battBtn">Настроить работу в фоне</button></div></div>
<h2 class="sh">Мои темы</h2>
<div id="myThemes"></div>
<p class="hint">Выбери цвет ползунками или палитрой, нажми на ячейку, чтобы записать его в тему. Потом введи название и сохрани.</p>
<div id="thSlots" class="palette" style="margin:8px 0"></div>
<div class="row" style="margin-bottom:22px"><input type="text" id="thName" maxlength="16" placeholder="Название темы" style="flex:1;min-width:0;font:inherit;color:var(--tx);background:var(--field);border:1px solid var(--bd);border-radius:999px;padding:11px 16px"><button class="pri" id="thSave">Сохранить</button></div>
<h2 class="sh">Фон</h2>
<label style="display:flex;gap:10px;align-items:center;margin:0 0 22px"><input type="checkbox" id="orbsOn"> Анимированный фон: орбы и лёгкий шум</label>
<h2 class="sh">Тема оформления</h2>
<div class="seg" id="themeSeg"><button data-t="auto">Авто</button><button data-t="light">Светлая</button><button data-t="dark">Тёмная</button></div>
<details class="devmenu"><summary>Меню разработчика</summary>
<p class="hint">Что отправлено на ленту:</p>
<pre id="log">пусто</pre>
</details>
</div>
</div>

<div id="schedsheet" class="sheet" hidden>
<div class="panel">
<div class="ph"><b>Правило</b><button class="ic" id="closeSched"><svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M6 6l12 12M18 6L6 18"/></svg></button></div>
<input type="time" id="stime" class="tm" value="22:00">
<h2 class="sh">Действие</h2>
<div class="seg" id="actSeg"><button data-a="on">Включить</button><button data-a="off">Выключить</button></div>
<h2 class="sh">Дни</h2>
<div class="days" id="daysBox"></div>
<p class="hint" id="schedErr" style="color:#d9534f"></p>
<div class="row" style="margin-top:14px"><button class="big pri" id="saveSched">Сохранить</button><button class="big" id="delSched">Удалить</button></div>
</div>
</div>

<script>
var devices=[], nid=1, state={on:true,r:255,g:140,b:0,mode:null}, logs=[];
var KNOWN=[0xFFE5,0xFFD5,0xFFFF,0xFFE0,0xFFD0,0xFFF0,0xFF00,0xFFB0,0xFEE0,"6e400001-b5a3-f393-e0a9-e50e24dcca9e"];
var ${'$'}=function(i){return document.getElementById(i)};
var FIRST=true;try{FIRST=!localStorage.getItem("lumo-seen");localStorage.setItem("lumo-seen","1")}catch(e){}
var _mt=null;
function msg(t){var m=${'$'}("msg");m.textContent=t;if(_mt)clearTimeout(_mt);_mt=setTimeout(function(){m.textContent=""},9000)}
function hex(a){return a.map(function(x){return ("0"+x.toString(16)).slice(-2)}).join(" ")}
function log(t){logs.unshift(t);logs=logs.slice(0,10);${'$'}("log").textContent=logs.join("\n")}
function sleep(ms){return new Promise(function(r){setTimeout(r,ms)})}

var P={
 magic:{on:function(){return [0xCC,0x23,0x33]},off:function(){return [0xCC,0x24,0x33]},col:function(r,g,b){return [0x56,r,g,b,0x00,0xF0,0xAA]},ww:function(v){return [0x56,0,0,0,v,0x0F,0xAA]}},
 elk:{on:function(){return [0x7E,0,4,0xF0,0,1,0xFF,0,0xEF]},off:function(){return [0x7E,0,4,0,0,0,0xFF,0,0xEF]},col:function(r,g,b){return [0x7E,0,5,3,r,g,b,0,0xEF]}}
};
function rgb2hsv(r,g,b){r/=255;g/=255;b/=255;var mx=Math.max(r,g,b),mn=Math.min(r,g,b),dl=mx-mn,h=0;
 if(dl){if(mx===r)h=((g-b)/dl+6)%6;else if(mx===g)h=(b-r)/dl+2;else h=(r-g)""",
"""/dl+4}
 return [Math.round(h*60),mx?Math.round(dl/mx*100):0,Math.round(mx*100)]}
P.ledwf={on:function(){return [0x3B,0x23,0,0,0,0,0,0,0,0x32,0,0]},off:function(){return [0x3B,0x24,0,0,0,0,0,0,0,0x32,0,0]},col:function(r,g,b){var m=rgb2hsv(r,g,b);return [0x3B,0xA1,Math.round(m[0]/2),m[1],m[2],0,0,0,0,0x32,0,0]}};
P.ledwf2={on:P.ledwf.on,off:P.ledwf.off,col:function(r,g,b){return [0x31,r,g,b,0,0,0xF0,0x0F]}};
P.wrap=function(d,p){if(d.proto.indexOf("ledwf")!==0)return p;var s=0;p.forEach(function(x){s=(s+x)&255});var n=p.length+1;d.seq=((d.seq||0)+1)&255;return [0,d.seq,0x80,0,0,n,n+1,0x0B].concat(p,[s])};

function hsv(h,s,v){s/=100;v/=100;var f=function(n){var k=(n+h/60)%6;return v-v*s*Math.max(0,Math.min(k,4-k,1))};
 return [Math.round(f(5)*255),Math.round(f(3)*255),Math.round(f(1)*255)]}

function saveName(d){if(d.demo||!d.dev)return;try{var m=JSON.parse(localStorage.getItem("lights-names")||"{}");m[d.dev.id]=d.name;localStorage.setItem("lights-names",JSON.stringify(m))}catch(e){}}
function savedName(dev){try{return JSON.parse(localStorage.getItem("lights-names")||"{}")[dev.id]}catch(e){}}
var _ka=null;
function saveDevs(){
 try{localStorage.setItem("lumo-devs",JSON.stringify(devices.filter(function(d){return !d.demo&&d.dev}).map(function(d){return {id:d.dev.id,name:d.dev.name||null,proto:d.proto,sel:d.sel}})))}catch(e){}
}
function watch(d){d.dev.addEventListener("gattserverdisconnected",function(){d.ok=false;render();reconnect(d,0)})}
function reconnect(d,n){
 if(n>12||devices.indexOf(d)<0||d.rc)return;
 d.rc=true;
 setTimeout(async function(){
  d.rc=false;
  if(devices.indexOf(d)<0||d.ok)return;
  try{var r=await connectGatt(d.dev);d.char=r.ch;d.ok=true;render();log(d.name+": связь восстановлена")}
  catch(e){reconnect(d,n+1)}
 },2500*(n+1));
}
var _sig="";
function render(){
 applyAccent();
 var fb=${'$'}("fab");if(fb)fb.classList.toggle("dim",!state.on);
 var sig=JSON.stringify(devices.map(function(d){return [d.id,d.name,d.ok,d.sel,d.proto,d.editing?1:0,d.on?1:0]}));
 if(sig!==_sig){_sig=sig;_renderAll();return}
 ${'$'}("preview").style.background=state.on?"rgb("+state.r+","+state.g+","+state.b+")":"#000";
 devices.forEach(function(d){if(d._dot)d._dot.style.background=d.on?d.css:"#000"});
}
function _renderAll(){
 var nOk=devices.filter(function(d){return d.ok}).length;
 var want=devices.length>0;if(want!==_ka){_ka=want;try{AndroidBle.invoke(0,"keepalive",JSON.stringify({on:want}))}catch(e){}}
 ${'$'}("devCount").textContent=devices.length?("Подключено: "+nOk+(nOk<devices.length?" из "+devices.length:"")):"Нет устройств";
 var el=${'$'}("devs");el.innerHTML="";
 if(!devices.length){el.innerHTML='<p class="hint" style="margin:0">Устройств нет. Нажмите «+ Добавить» на главном экране.</p>'}
 devices.forEach(function(d){
  var row=document.createElement("div");row.className="dev";
  var dot=document.createElement("span");dot.className="dot";d._dot=dot;dot.style.background=d.on?d.css:"#000";
  var lb=document.createElement("label");
  var cb=document.createElement("input");cb.type="checkbox";cb.checked=d.sel;cb.onchange=function(){d.sel=cb.checked;saveDevs()};
  var nm;
  if(d.editing){
   nm=document.createElement("input");nm.type="text";nm.className="nm";nm.maxLength=24;nm.value=(d.draft!=null?d.draft:d.name);
   nm.oninput=function(){d.draft=nm.value};
   nm.onblur=function(){d.name=nm.value.trim()||d.name;d.draft=null;d.editing=false;saveName(d);render()};
   nm.onkeydown=function(e){if(e.key==="Enter")nm.blur()};
   setTimeout(function(){nm.focus();nm.select()},0);
  }else{nm=document.createElement("span");nm.textContent=d.name;nm.style.overflow="hidden";nm.style.textOverflow="ellipsis";}
  var st=document.createElement("small");st.textContent=d.demo?"демо":(d.ok?"ок":"нет связи");
  lb.append(cb,nm,st);
  row.append(dot,lb);
  var ed=document.createElement("button");ed.className="ic";ed.innerHTML='<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"><path d="M4 20h4L19 9l-4-4L4 16z"/></svg>';ed.title="Переименовать";ed.onclick=function(){d.editing=true;render()};row.append(ed);
  if(!d.demo){
   var sel=document.createElement("select");
   [["ledwf","LEDnetWF"],["ledwf2","LEDnetWF (RGB)"],["magic","Magic Home"],["elk","ELK-BLEDOM"]].forEach(function(o){var op=document.createElement("option");op.value=o[0];op.textContent=o[1];if(d.proto===o[0])op.selected=true;sel.append(op)});
   sel.onchange=function(){d.proto=sel.value;log(d.name+": протокол "+d.proto);saveDevs()};
   row.append(sel);
  }
  var rm=document.createElement("button");rm.innerHTML='<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M6 6l12 12M18 6L6 18"/></svg>';rm.onclick=function(){
   if(d.dev&&d.dev.gatt&&d.dev.gatt.connected)d.dev.gatt.disconnect();
   devices=devices.filter(function(x){return x!==d});render();syncSched();saveDevs()};
  row.append(rm);el.append(row)});
 ${'$'}("preview").style.background=state.on?"rgb("+state.r+","+state.g+","+state.b+")":"#000";
}

/* ---- отправка: очередь на каждое устройство, побеждает последняя команда ---- */
function send(build,on,rgb){
 statTrack(on);
 if(on!==undefined)state.on=on;
 if(rgb){state.r=rgb[0];state.g=rgb[1];state.b=rgb[2]}
 devices.forEach(function(d){
  if(!d.sel)return;
  var pk=build(d);
  if(on!==undefined)d.on=on;
  if(rgb)d.css="rgb("+rgb[0]+","+rgb[1]+","+rgb[2]+")";
  if(!d.demo){d.q=pk;pump(d)}
 });
 render();
}
async function pump(d){
 if(d.busy)return;d.busy=true;
 try{
  while(d.q){
   var pk=d.q;d.q=null;
   if(!d.dev.gatt.connected){var r=await connectGatt(d.dev);d.char=r.ch;log(d.name+": переподключено")}
   for(var i=0;i<pk.length;i++){
    var u=new Uint8Array(P.wrap(d,pk[i]));
    try{
     if(d.char.properties.writeWithoutResponse)await d.char.writeValueWithoutResponse(u);else await d.char.writeValue(u);
    }catch(e){await d.char.writeValue(u)}
    log(d.name+" ["+d.proto+"] "+hex(Array.from(u)));
    await sle""",
"""ep(40);
   }
   d.ok=true;
  }
 }catch(e){d.ok=false;log("ОШИБКА "+d.name+": "+e.message);msg("Ошибка связи с "+d.name+": "+e.message)}
 d.busy=false;render();
}

async function connectGatt(dev){
 var s=await dev.gatt.connect();
 var svs=await s.getPrimaryServices();
 var best=null,names=[];
 for(var i=0;i<svs.length;i++){
  var sid=svs[i].uuid.slice(4,8);names.push(sid);
  if(["1800","1801","180a"].indexOf(sid)>=0)continue;
  var cs=await svs[i].getCharacteristics();
  for(var j=0;j<cs.length;j++){
   var p=cs[j].properties;
   if(!(p.write||p.writeWithoutResponse))continue;
   var u=cs[j].uuid.slice(4,8);
   if(["ffe9","ffd9","fff3","ff01"].indexOf(u)>=0)return {ch:cs[j],proto:u==="fff3"?"elk":(u==="ff01"?"ledwf":"magic"),info:"службы "+names.join(",")+", канал "+u};
   if(!best)best={ch:cs[j],proto:"magic",info:"службы "+names.join(",")+", канал "+u+" (неизвестный!)"};
  }
 }
 if(!best)throw new Error("не найден канал записи, службы: "+names.join(","));
 return best;
}

async function addBle(){
 if(!navigator.bluetooth){msg("Web Bluetooth недоступен. Откройте страницу в Chrome на Android или компьютере.");return}
 try{
  var dev=await navigator.bluetooth.requestDevice({acceptAllDevices:true,optionalServices:KNOWN});
  msg("Подключаюсь к "+(dev.name||"устройству")+"…");
  var r=await connectGatt(dev);
  var d={id:nid++,name:savedName(dev)||dev.name||"Лента",dev:dev,char:r.ch,proto:/^LEDnetWF/i.test(dev.name||"")?"ledwf":r.proto,sel:true,ok:true,on:true,css:"rgb(255,140,0)"};
  watch(d);
  devices.push(d);syncSched();saveDevs();
  log(d.name+": "+r.info+", протокол "+d.proto);
  msg("Подключено: "+d.name);render();
 }catch(e){
  if(e.name==="NotFoundError")msg("Устройство не выбрано. Включите ленту, закройте приложение Zengge и попробуйте снова.");
  else if(e.name==="SecurityError"||/policy/i.test(e.message))msg("Браузер блокирует Bluetooth во встроенной странице. Откройте ссылку прямо в Chrome.");
  else msg("Не удалось подключиться: "+e.message);
 }
}

/* ---- команды ---- */
function pre(d,a){if(!d.on)a.unshift(P[d.proto].on());return a}
function setColor(r,g,b){send(function(d){return pre(d,[P[d.proto].col(r,g,b)])},true,[r,g,b])}
function white(br){
 var v=Math.round(255*br/100),w=!${'$'}("rgbw").checked;
 send(function(d){
  if(!w&&d.proto==="magic")return pre(d,[P.magic.ww(v)]);
  return pre(d,[P[d.proto].col(v,Math.round(v*.72),Math.round(v*.38))]);
 },true,[v,Math.round(v*.72),Math.round(v*.38)]);
 state.mode=null;
}
function fromSliders(){
 var c=hsv(+${'$'}("hue").value,+${'$'}("sat").value,+${'$'}("bri").value);
 ${'$'}("sv").textContent=${'$'}("sat").value+"%";${'$'}("bv").textContent=${'$'}("bri").value+"%";
 state.mode=null;setColor(c[0],c[1],c[2]);
}

${'$'}("add").onclick=addBle;
${'$'}("openScenes").onclick=function(){${'$'}("sheet").hidden=false};
${'$'}("closeScenes").onclick=function(){${'$'}("sheet").hidden=true};
${'$'}("sheet").onclick=function(e){if(e.target===${'$'}("sheet"))${'$'}("sheet").hidden=true};
${'$'}("scenes").addEventListener("click",function(e){if(!pinMode&&e.target.closest("button"))${'$'}("sheet").hidden=true});

${'$'}("on").onclick=function(){send(function(d){return [P[d.proto].on()]},true)};
${'$'}("off").onclick=function(){send(function(d){return [P[d.proto].off()]},false)};
["hue","sat","bri"].forEach(function(i){${'$'}(i).oninput=fromSliders});

var XSVG='<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M6 6l12 12M18 6L6 18"/></svg>';
var SCN=[
 {n:"Тёплый",w:"w",c:[255,185,100]},{n:"Белый",w:"w100",c:[255,255,255]},{n:"Дневной",c:[205,228,255]},{n:"Холодный",c:[160,200,255]},
 {n:"Чтение",c:[255,170,80]},{n:"Кино",c:[40,20,90]},{n:"Закат",c:[255,70,10]},{n:"Ночник",c:[40,8,0]},
 {n:"Камин",c:[255,90,10]},{n:"Янтарь",c:[255,150,0]},{n:"Персик",c:[255,140,110]},{n:"Коралл",c:[255,80,90]},
 {n:"Сакура",c:[255,120,170]},{n:"Романтика",c:[200,20,80]},{n:"Лаванда",c:[160,110,255]},{n:"Виноград",c:[110,30,170]},
 {n:"Космос",c:[30,20,140]},{n:"Океан",c:[0,120,255]},{n:"Лёд",c:[140,220,255]},{n:"Мята",c:[90,255,170]},
 {n:"Лес",c:[20,200,60]},{n:"Тропики",c:[0,220,140]},{n:"Лимон",c:[255,220,20]},{n:"Неон",c:[255,0,200]}
];
var DEF_PINS=["Тёплый","Кино","Закат"];
var pins=DEF_PINS,custom=[];
try{var pp=JSON.parse(localStorage.getItem("lumo-pins")||"null");if(Array.isArray(pp))pins=pp.map(function(n){return String(n).replace(/[\u2300-\u27BF\u2B00-\u2BFF\uFE0F\u200D\uD800-\uDFFF]/g,"").trim()})}catch(e){}
try{custom=JSON.parse(localStorage.getItem("lumo-scenes")||"[]")||[]}catch(e){custom=[]}
var pinMode=false;
function allScn(){return SCN.concat(custom)}
function findScn(n){return allScn().filter(function(x){return x.n===n})[0]}
function applyScn(s){statScene(s.n);state.mode=null;if(s.w==="w")white(+${'$'}("bri").value);else if(s.w==="w100")white(100);else setColor(s.c[0],s.c[1],s.c[2])}
function tileBg(b,c){
 if(!c)c=[255,255,255];
 var mx=Math.max(c[0],c[1],c[2],1),n=c.map(function(x){return Math.round(x*255/mx)});
 var lum=(n[0]*299+n[1]*587+n[2]*114)/1000,dk=function(x){return Math.round(x*.6)};
 b.style.background="linear-gradient(135deg,rgb("+n.join(",")+"),rgb("+n.map(dk).join(",")+"))";
 b.style.color=lum>170?"#33261f":"#fff";b.style.textShadow=lum>170?"none":"0 1px 6px rgba(0,0,0,.25)";
}
function saveQ(k,v){try{localStorage.setItem(k,JSON.stringify(v))}catch(e){}}
function togglePin(n){
 var i=pins.indexOf(n);
 if(i>=0)pins.splice(i,1);else{if(pins.length>=3)pins.shift();pins.push(n)}
 saveQ("lumo-pins",pins);renderScn();
}
function renderQuick(){
 var q=${'$'}("quick");if(!q)return;q.innerHTML="";
 var list=pins.map(findScn).filter(Boolean);
 if(!list.length){q.innerHTML='<p class="hint" style="margin:0">Закрепите сцены в окне «Сцены» ().</p>';return}
 list.forEach(function(s){var b=document.createElement("button");b.textContent=s.n;tileBg(b,s.c);b.style.flex="1";b.style.padding="16px 6px";b.onclick=function(){applyScn(s)};q.append(b)});
}
function renderScn(){
 var box=${'$'}("scenes");box.innerHTML="";
 allScn().forEach(function(s){
  var b=docum""",
"""ent.createElement("button");
  b.textContent=s.n+(pinMode&&pins.indexOf(s.n)>=0?" · закреплено":"");
  tileBg(b,s.c);
  b.onclick=function(){if(pinMode){togglePin(s.n);return}applyScn(s)};
  if(custom.indexOf(s)>=0){
   b.style.position="relative";
   var x=document.createElement("span");x.className="tx";x.innerHTML=XSVG;
   x.onclick=function(ev){ev.stopPropagation();custom=custom.filter(function(c){return c!==s});pins=pins.filter(function(q){return q!==s.n});saveQ("lumo-scenes",custom);saveQ("lumo-pins",pins);renderScn();msg("Сцена удалена")};
   b.append(x);
  }
  box.append(b)});
 renderQuick();
}
${'$'}("pinMode").onclick=function(){pinMode=!pinMode;this.textContent=pinMode?"Готово":"Закрепить";this.className=pinMode?"pri big":"big";renderScn()};
${'$'}("saveScn").onclick=function(){
 var n=(${'$'}("scnName").value||"").trim();
 if(!n){msg("Введите название сцены");return}
 custom=custom.filter(function(x){return x.n!==n});
 custom.push({n:n,c:[state.r,state.g,state.b]});
 saveQ("lumo-scenes",custom);
 ${'$'}("scnName").value="";renderScn();msg("Сцена «"+n+"» сохранена");
};
try{renderScn()}catch(e){msg("Ошибка сцен: "+e.message)}
  




render();
if(FIRST)msg("Нажмите «+ Добавить», чтобы подключить ленту. Приложение Zengge должно быть закрыто.");

var themePref="auto";
try{themePref=localStorage.getItem("lumo-theme")||"auto"}catch(e){}
function applyTheme(){
 var sys=(typeof window.__sysDark==="boolean")?window.__sysDark:matchMedia("(prefers-color-scheme: dark)").matches;
 var dark=themePref==="dark"||(themePref==="auto"&&sys);
 document.documentElement.setAttribute("data-theme",dark?"dark":"light");
 try{AndroidBle.invoke(0,"theme",JSON.stringify({dark:dark,bg:dark?"#07070a":"#f7efe6"}))}catch(e){}
 Array.prototype.forEach.call(document.querySelectorAll("#themeSeg button"),function(b){b.className=b.getAttribute("data-t")===themePref?"pri":""});
}
Array.prototype.forEach.call(document.querySelectorAll("#themeSeg button"),function(b){
 b.onclick=function(){themePref=b.getAttribute("data-t");try{localStorage.setItem("lumo-theme",themePref)}catch(e){}applyTheme()}});
${'$'}("openSet").onclick=function(){${'$'}("setsheet").hidden=false};
${'$'}("closeSet").onclick=function(){${'$'}("setsheet").hidden=true};
${'$'}("setsheet").onclick=function(e){if(e.target===${'$'}("setsheet"))${'$'}("setsheet").hidden=true};
applyTheme();

/* ---- расписание ---- */
var sched=[];
try{sched=JSON.parse(localStorage.getItem("lumo-sched")||"[]")}catch(e){}
var DORD=[1,2,3,4,5,6,0],DNAME={0:"Вс",1:"Пн",2:"Вт",3:"Ср",4:"Чт",5:"Пт",6:"Сб"},cur=null;
function hasNative(){return typeof AndroidBle!=="undefined"}
function syncSched(){
 if(!hasNative())return;
 var dv=devices.filter(function(d){return !d.demo&&d.dev}).map(function(d){var pr=P[d.proto];
  return {a:d.dev.id,p:d.proto,c:d.char?d.char.uuid:"",on:pr.on(),off:pr.off()}});
 var data={items:sched.map(function(x){return {id:String(x.id),t:x.t,d:x.d,a:x.a,e:x.e}}),devs:dv};
 try{AndroidBle.invoke(0,"schedule",JSON.stringify(data))}catch(e){}
}
function schedSave(){
 sched.sort(function(a,b){return a.t<b.t?-1:a.t>b.t?1:0});
 try{localStorage.setItem("lumo-sched",JSON.stringify(sched))}catch(e){}
 syncSched();renderSched();
}
function daysText(d){
 var k=d.slice().sort().join();
 if(d.length===7)return "Каждый день";
 if(k==="1,2,3,4,5")return "Будни";
 if(k==="0,6")return "Выходные";
 return DORD.filter(function(n){return d.indexOf(n)>=0}).map(function(n){return DNAME[n]}).join(" ");
}
function renderSched(){
 ${'$'}("schedCard").hidden=!hasNative();
 var el=${'$'}("schedList");el.innerHTML="";
 if(!sched.length){el.innerHTML='<p class="hint" style="margin:0">Правил пока нет.</p>';return}
 sched.forEach(function(x){
  var row=document.createElement("div");row.className="dev";
  var cb=document.createElement("input");cb.type="checkbox";cb.checked=x.e;cb.onchange=function(){x.e=cb.checked;schedSave()};
  var tx=document.createElement("div");tx.style.flex="1";tx.style.cursor="pointer";
  var t=document.createElement("b");t.style.fontSize="22px";t.textContent=x.t;
  var ac=document.createElement("span");ac.textContent="  "+(x.a==="on"?"Включить":"Выключить");
  var sm=document.createElement("small");sm.style.display="block";sm.textContent=daysText(x.d);
  tx.append(t,ac,sm);tx.onclick=function(){openSched(x)};
  row.append(cb,tx);el.append(row)});
}
function paintSched(){
 Array.prototype.forEach.call(${'$'}("daysBox").children,function(b){b.className=cur.d.indexOf(+b.getAttribute("data-d"))>=0?"pri":""});
 Array.prototype.forEach.call(${'$'}("actSeg").children,function(b){b.className=b.getAttribute("data-a")===cur.a?"pri":""});
}
function openSched(x){
 cur=x?{id:x.id,t:x.t,d:x.d.slice(),a:x.a,e:x.e}:{id:Date.now(),t:"22:00",d:[0,1,2,3,4,5,6],a:"off",e:true,isNew:true};
 ${'$'}("stime").value=cur.t;${'$'}("schedErr").textContent="";
 ${'$'}("delSched").style.display=x?"":"none";
 paintSched();${'$'}("schedsheet").hidden=false;
}
DORD.forEach(function(n){var b=document.createElement("button");b.textContent=DNAME[n];b.setAttribute("data-d",n);
 b.onclick=function(){var i=cur.d.indexOf(n);if(i>=0)cur.d.splice(i,1);else cur.d.push(n);paintSched()};${'$'}("daysBox").append(b)});
Array.prototype.forEach.call(${'$'}("actSeg").children,function(b){b.onclick=function(){cur.a=b.getAttribute("data-a");paintSched()}});
${'$'}("addSched").onclick=function(){openSched(null)};
${'$'}("closeSched").onclick=function(){${'$'}("schedsheet").hidden=true};
${'$'}("schedsheet").onclick=function(e){if(e.target===${'$'}("schedsheet"))${'$'}("schedsheet").hidden=true};
${'$'}("saveSched").onclick=function(){
 cur.t=${'$'}("stime").value||"22:00";
 if(!cur.d.length){${'$'}("schedErr").textContent="Выберите хотя бы один день";return}
 var i=-1;sched.forEach(function(x,k){if(x.id===cur.id)i=k});
 var item={id:cur.id,t:cur.t,d:cur.d,a:cur.a,e:true};
 if(i>=0){item.e=sched[i].e;sched[i]=item}else sched.push(item);
 ${'$'}("schedsheet").hidden=true;schedSave();
};
${'$'}("delSched").onclick=function(){sched=sched.filter(function(x){return x.id!==cur.id});${'$'}("schedsheet").hidden=true;schedSave()};
${'$'}("battBtn").onclick=function(){try{AndroidBle.inv""",
"""oke(0,"battery","{}")}catch(e){}};
renderSched();

/* ---- память устройств ---- */
async function restoreDevs(){
 if(typeof AndroidBle==="undefined"||!window.__bleDevice)return;
 var saved=[];try{saved=JSON.parse(localStorage.getItem("lumo-devs")||"[]")}catch(e){}
 if(!saved.length)return;
 saved.forEach(function(sv){
  var dev=window.__bleDevice(sv.id,sv.name||null);
  var d={id:nid++,name:savedName(dev)||sv.name||"Лента",dev:dev,char:null,proto:sv.proto||"ledwf",sel:sv.sel!==false,ok:false,on:true,css:"rgb(255,140,0)"};
  watch(d);devices.push(d)});
 render();syncSched();msg("Подключаюсь к сохранённым устройствам…");
 for(var i=0;i<devices.length;i++){
  var dd=devices[i];
  try{var r=await connectGatt(dd.dev);dd.char=r.ch;dd.ok=true;log(dd.name+": подключено автоматически")}
  catch(e){log(dd.name+": не удалось подключиться ("+e.message+")");reconnect(dd,0)}
  render();
 }
 msg(devices.some(function(x){return x.ok})?"Устройства подключены":"Не удалось подключиться. Проверьте, что лента включена, а Zengge закрыт.");
}
document.addEventListener("visibilitychange",function(){
 if(document.hidden)return;
 devices.forEach(function(d){if(!d.demo&&d.dev&&!d.dev.gatt.connected){d.ok=false;reconnect(d,0)}});
 render();
});
restoreDevs();

/* ---- темы: барабан, палитра и ползунки ---- */
var BASE_THEMES=[
 {n:"Тёплая",hsv:[30,60,100],c:[[255,185,100],[255,140,60],[255,200,150],[255,230,190],[255,120,80],[255,170,40]]},
 {n:"Закат",hsv:[15,90,100],c:[[255,70,10],[255,110,60],[230,40,90],[255,160,90],[200,30,120],[255,90,40]]},
 {n:"Океан",hsv:[210,100,100],c:[[0,120,255],[40,180,255],[0,80,200],[120,220,255],[0,200,220],[30,140,255]]},
 {n:"Лес",hsv:[120,85,80],c:[[20,200,60],[90,255,170],[0,160,90],[160,230,120],[40,220,140],[10,120,50]]},
 {n:"Неон",hsv:[315,100,100],c:[[255,0,200],[0,255,220],[160,0,255],[255,60,160],[0,200,255],[255,255,0]]},
 {n:"Космос",hsv:[250,85,70],c:[[30,20,140],[110,30,170],[80,60,220],[160,110,255],[20,40,90],[200,120,255]]}
];
var customThemes=[];
try{customThemes=JSON.parse(localStorage.getItem("lumo-themes")||"[]")||[]}catch(e){customThemes=[]}
var THEMES=BASE_THEMES.concat(customThemes);
var ti=0;try{ti=+(localStorage.getItem("lumo-theme-idx")||0)||0}catch(e){}
if(ti>=THEMES.length)ti=0;
var dialRot=0,dragLast=null,dragT=0,vel=0,anim=null,STEP=60,RAD=96,slots=[];
var dial=${'$'}("dial");
function themeGrad(t){var a=t.c[0],b=t.c[1];return "linear-gradient(135deg,rgb("+a.join(",")+"),rgb("+b.join(",")+"))"}
function geom(){
 var n=THEMES.length;STEP=360/n;RAD=Math.max(96,Math.ceil(44/Math.sin(Math.PI/n)));
 var size=2*(RAD+40);
 dial.style.width=size+"px";dial.style.height=size+"px";
 dial.style.left=(52-size/2)+"px";dial.style.top=(52+RAD-size/2)+"px";
}
function idxFor(r){var n=THEMES.length;return ((Math.round(-r/STEP)%n)+n)%n}
function setName(){${'$'}("dialName").textContent=THEMES[idxFor(dialRot)].n}
function setRot(r){dialRot=r;dial.style.transform="rotate("+r+"deg)";setName()}
function renderDial(){
 dial.innerHTML="";
 THEMES.forEach(function(t,i){
  var it=document.createElement("div");it.className="it";
  it.style.background=themeGrad(t);
  it.style.transform="rotate("+(i*STEP)+"deg) translate(0,-"+RAD+"px) rotate("+(-i*STEP)+"deg)";
  it.title=t.n;dial.append(it);
 });
 dial.style.transform="rotate("+dialRot+"deg)";
}
function renderPalette(){
 var box=${'$'}("palette");box.innerHTML="";
 THEMES[ti].c.forEach(function(c){
  var b=document.createElement("button");b.className="sw";
  b.style.background="rgb("+c.join(",")+")";
  b.onclick=function(){setColor(c[0],c[1],c[2]);syncSliders(c)};
  box.append(b);
 });
}
function syncSliders(rgb){
 var m=rgb2hsv(rgb[0],rgb[1],rgb[2]);
 ${'$'}("hue").value=m[0];${'$'}("sat").value=m[1];${'$'}("bri").value=Math.max(1,m[2]);
 ${'$'}("sv").textContent=${'$'}("sat").value+"%";${'$'}("bv").textContent=${'$'}("bri").value+"%";
}
function selectTheme(idx){
 statScene("Тема: "+THEMES[idx].n);
 ti=idx;try{localStorage.setItem("lumo-theme-idx",String(idx))}catch(e){}
 var t=THEMES[idx],c=hsv(t.hsv[0],t.hsv[1],t.hsv[2]);
 syncSliders(c);renderPalette();setColor(c[0],c[1],c[2]);
}
/* плавное вращение: следование за пальцем, инерция, мягкое притормаживание к патрону */
function animTo(target,ms,done){
 if(anim)cancelAnimationFrame(anim);
 var from=dialRot,t0=performance.now();
 (function f(now){
  var k=Math.min(1,(now-t0)/ms),e=1-Math.pow(1-k,3);
  setRot(from+(target-from)*e);
  if(k<1)anim=requestAnimationFrame(f);else{anim=null;if(done)done()}
 })(t0);
}
function dialAng(e){var r=dial.getBoundingClientRect();return Math.atan2(e.clientX-(r.left+r.width/2),-(e.clientY-(r.top+r.height/2)))*180/Math.PI}
dial.onpointerdown=function(e){
 if(anim){cancelAnimationFrame(anim);anim=null}
 dragLast=dialAng(e);dragT=performance.now();vel=0;dial.setPointerCapture(e.pointerId);
};
dial.onpointermove=function(e){
 if(dragLast===null)return;
 var a=dialAng(e),d=a-dragLast;if(d>180)d-=360;if(d<-180)d+=360;
 var now=performance.now(),dt=Math.max(1,now-dragT);
 vel=0.75*vel+0.25*(d/dt);dragLast=a;dragT=now;
 setRot(dialRot+d);
};
function dialEnd(){
 if(dragLast===null)return;dragLast=null;
 var lim=3*STEP,delta=Math.max(-lim,Math.min(lim,vel*260));
 var target=Math.round((dialRot+delta)/STEP)*STEP,dist=Math.abs(target-dialRot);
 animTo(target,Math.min(700,260+dist*3),function(){selectTheme(idxFor(dialRot))});
}
dial.onpointerup=dialEnd;dial.onpointercancel=dialEnd;
function stepDial(n){animTo(dialRot-STEP*n,320,function(){selectTheme(idxFor(dialRot))})}
${'$'}("dPrev").onclick=function(){stepDial(-1)};
${'$'}("dNext").onclick=function(){stepDial(1)};
${'$'}("dkScenes").onclick=function(){${'$'}("sheet").hidden=false};
${'$'}("allScn").onclick=function(){${'$'}("sheet").hidden=false};
${'$'}("dkSched").onclick=function(){var c=${'$'}("schedCard");if(c.hidden){msg("Расписание работает только в приложении Lumo")}else c.scrollIntoView({behavior:"smooth",block:"center"})};
${'$'}("dkStats").onclick=function(){openStats()};
${'$'}("fab").onclick=function(){${'$'}(state.on?"off":"on").click()};

/* ---- свои темы ---- */
function saveCT(){try{loca""",
"""lStorage.setItem("lumo-themes",JSON.stringify(customThemes))}catch(e){}}
function resetSlots(){slots=THEMES[ti].c.map(function(c){return c.slice()})}
function renderSlots(){
 var box=${'$'}("thSlots");box.innerHTML="";
 slots.forEach(function(c,i){
  var b=document.createElement("button");b.className="sw";b.style.background="rgb("+c.join(",")+")";
  b.title="Записать текущий цвет ленты";
  b.onclick=function(){slots[i]=[state.r,state.g,state.b];renderSlots()};
  box.append(b);
 });
}
function renderMyThemes(){
 var box=${'$'}("myThemes");box.innerHTML="";
 if(!customThemes.length)box.innerHTML='<p class="hint" style="margin:0 0 8px">Своих тем пока нет.</p>';
 customThemes.forEach(function(t,i){
  var row=document.createElement("div");row.className="dev";
  var nm=document.createElement("span");nm.style.flex="1";nm.textContent=t.n;
  var dots=document.createElement("span");dots.style.cssText="display:flex;gap:4px";
  t.c.slice(0,4).forEach(function(c){var d=document.createElement("i");d.style.cssText="width:16px;height:16px;border-radius:50%;display:block;background:rgb("+c.join(",")+")";dots.append(d)});
  var del=document.createElement("button");del.className="ic";del.innerHTML=XSVG;
  del.onclick=function(){customThemes.splice(i,1);saveCT();rebuildThemes();msg("Тема удалена")};
  row.append(nm,dots,del);box.append(row);
 });
}
function rebuildThemes(){
 THEMES=BASE_THEMES.concat(customThemes);if(ti>=THEMES.length)ti=0;
 geom();dialRot=-ti*STEP;renderDial();renderPalette();setName();renderMyThemes();resetSlots();renderSlots();
}
${'$'}("thSave").onclick=function(){
 var n=(${'$'}("thName").value||"").trim();
 if(!n){msg("Введите название темы");return}
 if(customThemes.length>=6){msg("Можно хранить до 6 своих тем");return}
 var f=slots[0],m=rgb2hsv(f[0],f[1],f[2]);
 customThemes.push({n:n,hsv:[m[0],m[1],Math.max(1,m[2])],c:slots.map(function(c){return c.slice()}),custom:true});
 saveCT();${'$'}("thName").value="";rebuildThemes();
 ti=THEMES.length-1;try{localStorage.setItem("lumo-theme-idx",String(ti))}catch(e){}
 dialRot=-ti*STEP;renderDial();renderPalette();setName();msg("Тема «"+n+"» сохранена");
};
geom();dialRot=-ti*STEP;renderDial();renderPalette();setName();renderMyThemes();resetSlots();renderSlots();

/* ---- единый цвет интерфейса: оттенок берётся из текущего цвета ленты ---- */
var _ac=null;
function applyAccent(){
 var m=rgb2hsv(state.r,state.g,state.b),h=m[1]<12?35:m[0];
 if(_ac===h)return;_ac=h;
 var st=document.documentElement.style;
 st.setProperty("--ac","hsl("+h+",78%,60%)");st.setProperty("--ac2","hsl("+h+",85%,72%)");st.setProperty("--ac3","hsl("+h+",70%,46%)");
 st.setProperty("--g1","hsla("+h+",70%,50%,.22)");st.setProperty("--g2","hsla("+h+",60%,45%,.14)");
}
applyAccent();
/* ---- орбы и шум: включение и выключение ---- */
var orbsOn=true;try{orbsOn=localStorage.getItem("lumo-orbs")!=="0"}catch(e){}
function applyOrbs(){document.body.classList.toggle("noorbs",!orbsOn);${'$'}("orbsOn").checked=orbsOn}
${'$'}("orbsOn").onchange=function(){orbsOn=this.checked;try{localStorage.setItem("lumo-orbs",orbsOn?"1":"0")}catch(e){}applyOrbs()};
applyOrbs();
if(typeof AndroidBle==="undefined")${'$'}("bgSec").style.display="none";

/* ---- статистика использования ---- */
var SKEY="lumo-stats";
function sNew(){return {days:{},ons:0,open:0,last:0,scenes:{}}}
function sLoad(){var o=null;try{o=JSON.parse(localStorage.getItem(SKEY)||"null")}catch(e){}return o&&o.days?o:sNew()}
function sSave(o){try{localStorage.setItem(SKEY,JSON.stringify(o))}catch(e){}}
function dayKey(ts){var d=new Date(ts);return d.getFullYear()+"-"+("0"+(d.getMonth()+1)).slice(-2)+"-"+("0"+d.getDate()).slice(-2)}
function addDur(o,a,b){while(a<b){var end=new Date(a).setHours(24,0,0,0),seg=Math.min(b,end)-a,k=dayKey(a);o.days[k]=(o.days[k]||0)+seg;a+=seg}}
function statTrack(on){
 var o=sLoad(),now=Date.now(),ch=false;
 if(on===true&&!o.open){o.open=now;o.last=now;o.ons++;ch=true}
 else if(on===false&&o.open){addDur(o,o.open,now);o.open=0;ch=true}
 else if(o.open&&now-o.last>15000){o.last=now;ch=true}
 if(ch)sSave(o);
}
function statScene(n){var o=sLoad();o.scenes[n]=(o.scenes[n]||0)+1;sSave(o)}
function fmtDur(ms){var m=Math.round(ms/60000),h=Math.floor(m/60);return h?h+" ч "+(m%60)+" мин":m+" мин"}
function openStats(){
 var o=sLoad(),now=Date.now();
 if(o.open){addDur(o,o.open,(now-o.last<600000)?now:Math.max(o.open,o.last))}
 var names=["Вс","Пн","Вт","Ср","Чт","Пт","Сб"],box=${'$'}("stBars"),week=0,max=1,vals=[];
 box.innerHTML="";
 for(var i=6;i>=0;i--){var t=now-i*86400000,v=o.days[dayKey(t)]||0;vals.push([names[new Date(t).getDay()],v]);week+=v;if(v>max)max=v}
 vals.forEach(function(x){
  var b=document.createElement("div");b.className="bar";
  var bar=document.createElement("i");bar.style.height=Math.max(4,Math.round(x[1]/max*90))+"px";
  var lb=document.createElement("span");lb.textContent=x[0];
  b.append(bar,lb);box.append(b);
 });
 ${'$'}("stToday").textContent=fmtDur(o.days[dayKey(now)]||0);
 ${'$'}("stWeek").textContent=fmtDur(week);
 ${'$'}("stOns").textContent=String(o.ons);
 var fav="нет данных",fc=0;for(var k in o.scenes){if(o.scenes[k]>fc){fc=o.scenes[k];fav=k}}
 ${'$'}("stFav").textContent=fav;
 ${'$'}("statsheet").hidden=false;
}
${'$'}("closeStats").onclick=function(){${'$'}("statsheet").hidden=true};
${'$'}("statsheet").onclick=function(e){if(e.target===${'$'}("statsheet"))${'$'}("statsheet").hidden=true};
${'$'}("stReset").onclick=function(){sSave(sNew());openStats()};
(function(){var o=sLoad();if(o.open){addDur(o,o.open,Math.max(o.open,o.last));o.open=0;sSave(o)}})();
if(!FIRST)Array.prototype.forEach.call(document.querySelectorAll("p.hint"),function(h){if(h.id!=="schedErr")h.style.display="none"});
</script>
</body>
</html>
"""
)

@SuppressLint("MissingPermission", "SetJavaScriptEnabled")
@Suppress("DEPRECATION")
/* Пишет текст ошибки в «Загрузки/lumo-crash.txt», чтобы её можно было прислать */
fun saveCrash(ctx: Context, e: Throwable) {
    try {
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "lumo-crash.txt")
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
        if (uri != null) ctx.contentResolver.openOutputStream(uri)?.use { it.write(e.stackTraceToString().toByteArray()) }
    } catch (x: Exception) { }
}

class MainActivity : Activity() {
    private lateinit var web: WebView
    private val ui = Handler(Looper.getMainLooper())
    private val gatts = AppState.gatts
    private val chars = AppState.chars
    private val connectIds = ConcurrentHashMap<String, Int>()
    private var pendingScan: (() -> Unit)? = null
    private var pendingFail: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            saveCrash(applicationContext, e)
            prev?.uncaughtException(t, e)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
        try { Scheduler.arm(applicationContext) } catch (e: Exception) { saveCrash(applicationContext, e) }
        window.statusBarColor = Color.parseColor("#F7EFE6")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#F7EFE6"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(), "AndroidBle")
        setContentView(web)
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val html = PAGE_PARTS.joinToString("").replaceFirst("<head>", "<head><script>window.__sysDark=" + dark + ";" + SHIM + "</script>")
        web.loadDataWithBaseURL("https://lights.local/", html, "text/html", "utf-8", null)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        web.evaluateJavascript(
            "(function(){var s=document.querySelector('.sheet:not([hidden])');if(s){s.hidden=true;return 1}return 0})()"
        ) { r -> if (r != "1") moveTaskToBack(true) }
    }

    override fun onDestroy() {
        try { stopService(Intent(this, KeepService::class.java)) } catch (e: Exception) { }
        for (g in gatts.values) { try { g.disconnect(); g.close() } catch (e: Exception) { } }
        gatts.clear()
        super.onDestroy()
    }

    /* ---------- мост JS -> Android ---------- */

    inner class Bridge {
        @JavascriptInterface
        fun invoke(id: Int, method: String, args: String) {
            try {
                val a = JSONObject(args)
                when (method) {
                    "scan" -> runOnUiThread { startScan(id) }
                    "theme" -> {
                        val dark = a.optBoolean("dark")
                        val bg = Color.parseColor(a.optString("bg", "#F7EFE6"))
                        runOnUiThread {
                            window.statusBarColor = bg
                            window.navigationBarColor = bg
                            web.setBackgroundColor(bg)
                            window.decorView.systemUiVisibility =
                                if (dark) 0 else (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
                        }
                        resolve(id, "\"ok\"")
                    }
                    "connect" -> connect(id, a.getString("a"))
                    "keepalive" -> {
                        val keep = a.optBoolean("on")
                        runOnUiThread {
                            try {
                                if (keep) {
                                    val okPerm = Build.VERSION.SDK_INT < 31 ||
                                        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                                    if (okPerm) startForegroundService(Intent(this@MainActivity, KeepService::class.java))
                                }
                                else stopService(Intent(this@MainActivity, KeepService::class.java))
                            } catch (e: Exception) { }
                        }
                        resolve(id, "\"ok\"")
                    }
                    "schedule" -> {
                        Scheduler.save(applicationContext, args)
                        resolve(id, "\"ok\"")
                    }
                    "battery" -> {
                        runOnUiThread {
                            try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (e: Exception) { }
                        }
                        resolve(id, "\"ok\"")
                    }
                    "disconnect" -> {
                        gatts.remove(a.getString("a"))?.let { try { it.disconnect(); it.close() } catch (e: Exception) { } }
                        resolve(id, "\"ok\"")
                    }
                    "write" -> write(id, a.getString("a"), a.getString("c"), a.getString("h"), a.optBoolean("nr"))
                    else -> reject(id, "unknown method")
                }
            } catch (e: Exception) {
                reject(id, e.message ?: "error")
            }
        }
    }

    private fun js(code: String) { runOnUiThread { web.evaluateJavascript(code, null) } }
    private fun resolve(id: Int, json: String) = js("window.__bleResult($id,true,$json)")
    private fun reject(id: Int, msg: String) = js("window.__bleResult($id,false,${JSONObject.quote(msg)})")

    /* ---------- разрешения ---------- */

    private fun missing(): List<String> {
        val l = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            l.add(Manifest.permission.BLUETOOTH_SCAN)
            l.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        l.add(Manifest.permission.ACCESS_FINE_LOCATION)
        return l.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
    }

    private fun mustMissing(): List<String> =
        missing().filter { Build.VERSION.SDK_INT < 31 || it != Manifest.permission.ACCESS_FINE_LOCATION }

    private fun startScan(id: Int) {
        if (mustMissing().isEmpty()) { doScan(id); return }
        pendingScan = { doScan(id) }
        pendingFail = { reject(id, "Нужно разрешение Bluetooth: Настройки, Приложения, Освещение, Разрешения") }
        requestPermissions(missing().toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 1) return
        val run = pendingScan
        val fail = pendingFail
        pendingScan = null
        pendingFail = null
        if (mustMissing().isEmpty()) run?.invoke() else fail?.invoke()
    }

    /* ---------- поиск устройств ---------- */

    private fun rank(n: String): Int = if (n.startsWith("LEDnet", true)) 0 else if (n.isNotEmpty()) 1 else 2

    private fun doScan(id: Int) {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) { reject(id, "Включите Bluetooth"); return }
        if (Build.VERSION.SDK_INT < 31 && getSystemService(LocationManager::class.java)?.isLocationEnabled == false) {
            reject(id, "Включите геолокацию в шторке: без неё Android не ищет Bluetooth-устройства")
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) { reject(id, "Bluetooth недоступен"); return }

        val found = LinkedHashMap<String, Pair<String, Int>>()
        var cancelled = false
        val cbk = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val n = result.scanRecord?.deviceName ?: result.device.name ?: ""
                val old = found[result.device.address]
                found[result.device.address] = Pair(if (n.isNotEmpty()) n else (old?.first ?: ""), result.rssi)
            }
        }
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cbk)

        val wait = AlertDialog.Builder(this)
            .setTitle("Поиск Bluetooth…")
            .setMessage("Подождите несколько секунд. Лента должна быть включена, а приложение Zengge закрыто.")
            .setCancelable(false)
            .setNegativeButton("Отмена") { _, _ ->
                cancelled = true
                try { scanner.stopScan(cbk) } catch (e: Exception) { }
                reject(id, "NotFoundError: cancelled")
            }
            .show()

        ui.postDelayed({
            if (cancelled) return@postDelayed
            try { scanner.stopScan(cbk) } catch (e: Exception) { }
            wait.dismiss()
            val items = found.entries
                .sortedWith(compareBy<Map.Entry<String, Pair<String, Int>>>({ rank(it.value.first) }, { -it.value.second }))
                .take(30)
            if (items.isEmpty()) {
                reject(id, "Устройства не найдены. Проверьте, что лента включена и Zengge закрыт.")
                return@postDelayed
            }
            val labels = items.map {
                (if (it.value.first.isEmpty()) "Без имени" else it.value.first) +
                    "  (" + it.key.takeLast(5) + ", " + it.value.second + " dBm)"
            }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Выберите ленту")
                .setItems(labels) { _, i ->
                    val e = items[i]
                    resolve(id, JSONObject().put("id", e.key).put("name", e.value.first).toString())
                }
                .setNegativeButton("Отмена") { _, _ -> reject(id, "NotFoundError: cancelled") }
                .setOnCancelListener { reject(id, "NotFoundError: cancelled") }
                .show()
        }, 6000)
    }

    /* ---------- соединение ---------- */

    private val cb = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            val addr = g.device.address
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (!g.requestMtu(185)) g.discoverServices()
            } else {
                chars.keys.removeAll { it.startsWith("$addr|") }
                gatts.remove(addr)
                try { g.close() } catch (e: Exception) { }
                val id = connectIds.remove(addr)
                if (id != null) reject(id, "Не удалось подключиться (код $status)")
                else js("window.__bleEvent(${JSONObject.quote(addr)})")
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val addr = g.device.address
            val arr = JSONArray()
            for (s in g.services) {
                val ca = JSONArray()
                for (c in s.characteristics) {
                    chars["$addr|${c.uuid}"] = c
                    ca.put(
                        JSONObject()
                            .put("uuid", c.uuid.toString())
                            .put("write", (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0)
                            .put("wnr", (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
                    )
                }
                arr.put(JSONObject().put("uuid", s.uuid.toString()).put("chars", ca))
            }
            val id = connectIds.remove(addr)
            if (id != null) resolve(id, arr.toString())
        }
    }

    private fun connect(id: Int, addr: String) {
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null) { reject(id, "Bluetooth недоступен"); return }
        gatts.remove(addr)?.let { try { it.disconnect(); it.close() } catch (e: Exception) { } }
        connectIds[addr] = id
        runOnUiThread {
            val g = try { adapter.getRemoteDevice(addr).connectGatt(this, false, cb, BluetoothDevice.TRANSPORT_LE) } catch (e: Exception) { null }
            if (g == null) {
                connectIds.remove(addr)
                reject(id, "Bluetooth выключен или нет разрешения. Включите Bluetooth и попробуйте снова.")
                return@runOnUiThread
            }
            gatts[addr] = g
            ui.postDelayed({
                if (connectIds[addr] == id) {
                    connectIds.remove(addr)
                    gatts.remove(addr)?.let { try { it.disconnect(); it.close() } catch (e: Exception) { } }
                    reject(id, "Лента не отвечает. Закройте Zengge и попробуйте снова.")
                }
            }, 15000)
        }
    }

    private fun write(id: Int, addr: String, uuid: String, hex: String, nr: Boolean) {
        val g = gatts[addr]
        val c = chars["$addr|$uuid"]
        if (g == null || c == null) { reject(id, "Нет соединения с лентой"); return }
        val bytes = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val canNoResp = (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        c.writeType = if (nr && canNoResp) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                      else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        c.value = bytes
        var ok = false
        var tries = 0
        while (!ok && tries < 6) {
            ok = g.writeCharacteristic(c)
            if (!ok) { Thread.sleep(25); tries++ }
        }
        if (ok) resolve(id, "\"ok\"") else reject(id, "Запись не удалась")
    }
}


/* ---------------- Расписание (работает при закрытом приложении) ---------------- */

object AppState {
    val gatts = ConcurrentHashMap<String, BluetoothGatt>()
    val chars = ConcurrentHashMap<String, BluetoothGattCharacteristic>()
}

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
fun writePkt(g: BluetoothGatt, c: BluetoothGattCharacteristic, pkt: ByteArray) {
    val nr = (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
    c.writeType = if (nr) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
    c.value = pkt
    g.writeCharacteristic(c)
}

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
class OneShot(
    private val ctx: Context,
    private val addr: String,
    private val uuid: String,
    private val pkt: ByteArray,
    private val onDone: () -> Unit
) : BluetoothGattCallback() {
    private var finished = false
    private val h = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null

    private fun finish() {
        if (finished) return
        finished = true
        try { gatt?.close() } catch (e: Exception) { }
        onDone()
    }

    fun start() {
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) { finish(); return }
        try {
            gatt = adapter.getRemoteDevice(addr).connectGatt(ctx, false, this, BluetoothDevice.TRANSPORT_LE)
        } catch (e: Exception) { finish(); return }
        h.postDelayed({ finish() }, 15000)
    }

    override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
        if (newState == BluetoothProfile.STATE_CONNECTED) {
            if (!g.requestMtu(185)) g.discoverServices()
        } else {
            finish()
        }
    }

    override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { g.discoverServices() }

    override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
        val target = if (uuid.isEmpty()) "0000ff01-0000-1000-8000-00805f9b34fb" else uuid
        var found: BluetoothGattCharacteristic? = null
        for (s in g.services) for (ch in s.characteristics) if (ch.uuid.toString() == target) found = ch
        val c = found
        if (c == null) { g.disconnect(); return }
        writePkt(g, c, pkt)
        h.postDelayed({ g.disconnect() }, 500)
    }
}

@SuppressLint("MissingPermission")
object Scheduler {
    private const val ACTION = "com.example.ambilight.ALARM"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("lumo", Context.MODE_PRIVATE)

    private fun root(ctx: Context): JSONObject =
        try { JSONObject(prefs(ctx).getString("sched", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

    fun save(ctx: Context, json: String) {
        val inc = JSONObject(json)
        val old = root(ctx)
        if ((inc.optJSONArray("devs")?.length() ?: 0) == 0 && old.has("devs")) inc.put("devs", old.getJSONArray("devs"))
        prefs(ctx).edit().putString("sched", inc.toString()).apply()
        arm(ctx)
    }

    private fun hasDay(x: JSONObject, dow0: Int): Boolean {
        val d = x.optJSONArray("d") ?: return false
        for (i in 0 until d.length()) if (d.getInt(i) == dow0) return true
        return false
    }

    private fun pending(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, 7, Intent(ctx, AlarmReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    fun arm(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = pending(ctx)
        am.cancel(pi)
        val arr = root(ctx).optJSONArray("items") ?: return
        val now = System.currentTimeMillis()
        var best = Long.MAX_VALUE
        for (i in 0 until arr.length()) {
            val x = arr.getJSONObject(i)
            if (!x.optBoolean("e", true)) continue
            val parts = x.optString("t", "00:00").split(":")
            for (off in 0..7) {
                val c = Calendar.getInstance()
                c.add(Calendar.DAY_OF_YEAR, off)
                c.set(Calendar.HOUR_OF_DAY, parts[0].toInt())
                c.set(Calendar.MINUTE, parts[1].toInt())
                c.set(Calendar.SECOND, 0)
                c.set(Calendar.MILLISECOND, 0)
                if (c.timeInMillis > now + 1000 && hasDay(x, c.get(Calendar.DAY_OF_WEEK) - 1)) {
                    if (c.timeInMillis < best) best = c.timeInMillis
                    break
                }
            }
        }
        if (best == Long.MAX_VALUE) return
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, best, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, best, pi)
            }
        } catch (e: Exception) { }
    }

    private fun wrapLed(p: IntArray): ByteArray {
        var sum = 0
        for (b in p) sum = (sum + b) and 255
        val n = p.size + 1
        val seq = ((System.currentTimeMillis() / 1000) % 250).toInt() + 1
        val full = IntArray(8 + p.size + 1)
        val head = intArrayOf(0, seq, 0x80, 0, 0, n, n + 1, 0x0B)
        System.arraycopy(head, 0, full, 0, 8)
        System.arraycopy(p, 0, full, 8, p.size)
        full[full.size - 1] = sum
        return ByteArray(full.size) { full[it].toByte() }
    }

    fun runDue(ctx: Context, done: () -> Unit) {
        val p = prefs(ctx)
        val r = root(ctx)
        val arr = r.optJSONArray("items") ?: JSONArray()
        val devs = r.optJSONArray("devs") ?: JSONArray()
        val now = System.currentTimeMillis()
        var action: String? = null
        for (i in 0 until arr.length()) {
            val x = arr.getJSONObject(i)
            if (!x.optBoolean("e", true)) continue
            val parts = x.optString("t", "00:00").split(":")
            val c = Calendar.getInstance()
            c.set(Calendar.HOUR_OF_DAY, parts[0].toInt())
            c.set(Calendar.MINUTE, parts[1].toInt())
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            val diff = now - c.timeInMillis
            if (diff < -5000 || diff > 120000) continue
            if (!hasDay(x, c.get(Calendar.DAY_OF_WEEK) - 1)) continue
            val key = "last_" + x.optString("id")
            if (p.getLong(key, 0L) == c.timeInMillis) continue
            p.edit().putLong(key, c.timeInMillis).apply()
            action = x.optString("a")
        }
        arm(ctx)
        val act = action
        if (act == null || devs.length() == 0) { done(); return }

        var left = devs.length()
        val lock = Any()
        val finish: () -> Unit = {
            var last = false
            synchronized(lock) { left--; last = left == 0 }
            if (last) done()
        }
        for (i in 0 until devs.length()) {
            val d = devs.getJSONObject(i)
            val addr = d.getString("a")
            val uuid = d.optString("c")
            val ja = d.getJSONArray(if (act == "on") "on" else "off")
            val payload = IntArray(ja.length()) { ja.getInt(it) }
            val pkt = if (d.optString("p").startsWith("ledwf")) wrapLed(payload)
                      else ByteArray(payload.size) { payload[it].toByte() }
            val g = AppState.gatts[addr]
            val c = AppState.chars["$addr|$uuid"]
            if (g != null && c != null) {
                try { writePkt(g, c, pkt) } catch (e: Exception) { }
                finish()
            } else {
                OneShot(ctx, addr, uuid, pkt, finish).start()
            }
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val pr = goAsync()
        val wl = ctx.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumo:alarm")
        wl.acquire(30000)
        var fin = false
        val end: () -> Unit = {
            if (!fin) {
                fin = true
                try { if (wl.isHeld) wl.release() } catch (e: Exception) { }
                pr.finish()
            }
        }
        try {
            Scheduler.runDue(ctx.applicationContext) { end() }
        } catch (e: Exception) { end() }
        Handler(Looper.getMainLooper()).postDelayed({ end() }, 25000)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Scheduler.arm(ctx.applicationContext)
    }
}

/* Держит приложение живым и связь с лентой активной, пока устройства подключены */
class KeepService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("keep", "Связь с лентой", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "keep")
            .setContentTitle("Lumo")
            .setContentText("Связь с лентой активна")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        try {
            startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            stopSelf()
        }
        return START_NOT_STICKY
    }
}
