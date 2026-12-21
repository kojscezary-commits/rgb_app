// strona.h – prosta strona sterowania serwowana przez W0 pod http://<adres W0>/
// Do testów bez aplikacji Android. Korzysta z tego samego WebSocketu co aplikacja.
#pragma once

static const char STRONA_HTML[] PROGMEM = R"HTML(<!DOCTYPE html>
<html lang="pl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Światło</title>
<style>
body{font-family:sans-serif;background:#111;color:#eee;margin:0;padding:12px;max-width:520px}
h1{font-size:20px;margin:4px 0 12px}
.z{background:#1d1d1d;border-radius:10px;padding:10px 12px;margin-bottom:12px}
.z h2{font-size:17px;margin:0 0 6px;display:flex;justify-content:space-between;align-items:center}
.off{color:#888;font-size:13px}
label{display:block;font-size:13px;margin-top:6px}
input[type=range]{width:100%}
button{background:#333;color:#eee;border:0;border-radius:8px;padding:9px 12px;margin:3px;font-size:15px}
button.on{background:#c80}
#st{font-size:12px;color:#888;margin-top:12px;white-space:pre-wrap}
</style></head><body>
<h1>Światło</h1>
<div><button onclick="all1(true)">Wszystko wł.</button><button onclick="all1(false)">Wszystko wył.</button></div>
<div id="sc"></div>
<div id="zs"></div>
<div id="st">łączenie…</div>
<script>
const Z={biurko:"Biurko",szafa:"Szafa",lozko:"Łóżko"};let st=null,ws=null,busy={};
function send(o){if(ws&&ws.readyState==1)ws.send(JSON.stringify(o));}
function all1(on){send({cmd:"set",zone:"all",on:on,fade:800});}
function hex(c){return"#"+c.map(x=>x.toString(16).padStart(2,"0")).join("");}
function sendZone(k){const e=id=>document.getElementById(k+"_"+id);const c=e("rgb").value;
 send({cmd:"set",zone:k,on:e("on").classList.contains("on"),bri:+e("bri").value,
 rgb:[1,3,5].map(i=>parseInt(c.substr(i,2),16)),white:+e("white").value,cct:+e("cct").value,fade:150});}
function build(){let h="";for(const k in Z){h+=`<div class="z"><h2>${Z[k]} <span id="${k}_onl" class="off"></span>
<button id="${k}_on" onclick="this.classList.toggle('on');sendZone('${k}')">wł./wył.</button></h2>
<label>Jasność<input type="range" id="${k}_bri" min="0" max="1000"></label>
<label>Kolor <input type="color" id="${k}_rgb"></label>
<label>Biel<input type="range" id="${k}_white" min="0" max="1000"></label>
<label>Temperatura bieli<input type="range" id="${k}_cct" min="3000" max="6500" step="50"></label></div>`;}
 document.getElementById("zs").innerHTML=h;
 for(const k in Z)for(const f of["bri","rgb","white","cct"]){const el=document.getElementById(k+"_"+f);
  el.oninput=()=>{busy[k]=Date.now();sendZone(k);};}}
function show(s){st=s;for(const k in Z){const z=s.zones[k];if(!z)continue;if(Date.now()-(busy[k]||0)<1500)continue;
 const e=id=>document.getElementById(k+"_"+id);e("on").classList.toggle("on",z.on);e("bri").value=z.bri;
 e("rgb").value=hex(z.rgb);e("white").value=z.white;e("cct").value=z.cct;e("onl").textContent=z.online?"":"offline";}
 let t="";for(const n in(s.nodes||{})){const x=s.nodes[n];t+=`${n}: ${x.rssi} dBm, fw ${x.fw||"?"}`+(x.last_seen_s!=null?`, ${x.last_seen_s} s temu`:"")+"\n";}
 if(s.remote)t+=`Pilot: ${s.remote.battery_mv} mV, ${s.remote.last_seen_s} s temu`;document.getElementById("st").textContent=t;}
function scenes(list){document.getElementById("sc").innerHTML=list.map(s=>`<button onclick='send({cmd:"scene",id:"${s.id}"})'>${s.name}</button>`).join("");}
function conn(){ws=new WebSocket("ws://"+location.host+"/ws");
 ws.onopen=()=>{send({cmd:"get"});send({cmd:"scenes"});};
 ws.onmessage=e=>{const m=JSON.parse(e.data);if(m.evt=="state")show(m);else if(m.evt=="scenes")scenes(m.scenes);
  else if(m.evt=="error")document.getElementById("st").textContent="Błąd: "+m.msg;};
 ws.onclose=()=>{document.getElementById("st").textContent="rozłączono, ponawiam…";setTimeout(conn,2000);};}
build();conn();
</script></body></html>)HTML";
