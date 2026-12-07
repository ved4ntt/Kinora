/* Kinora streaming pack (kbadges.js). The pack link you gave (https://xperience-app.com/badges/<id>.json) lists the streaming services it knows
   (Netflix, Prime Video, Apple TV+, Disney+, Max, Hulu, Peacock, Paramount+, Crave, Crunchyroll ...). Kinora installs it as a default add-on and uses it
   for the Streaming row on Home and the poster rows under it (kx.js and home.js ask for KBadges.streamNames()).
   It is NOT used on sources: the source lists stay clean.
   - it is saved on the device for a week, so the row works offline
   - if the pack's own server blocks the page (CORS) the request goes through the app's native HTTP (Android) or the website's /api/badges proxy (worker.js)
   - Settings > Add-ons shows it like any other add-on (Remove, Add another pack, Refresh, Restore default) */
(()=>{
'use strict';
const D=document;
const DEF='https://xperience-app.com/badges/3b66da28-4518-43fc-b474-4edaaf1cbc76.json';
const TTL=7*864e5;
const get=(k,d)=>{try{const v=JSON.parse(localStorage.getItem(k));return v==null?d:v}catch{return d}};
const put=(k,v)=>{try{localStorage.setItem(k,JSON.stringify(v))}catch{}};
const esc=s=>String(s==null?'':s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const packs=()=>{const p=get('kbadge:packs',null);return Array.isArray(p)?p:[DEF]};

let loaded=[];                  /* [{url, json}] */
async function fetchJson(u){
 const ctl=new AbortController(),to=setTimeout(()=>ctl.abort(),9000);
 try{const r=await fetch(u,{signal:ctl.signal});if(!r.ok)throw 0;const j=await r.json();if(!j||!Array.isArray(j.filters))throw 0;return j}finally{clearTimeout(to)}
}
async function load(url,force){
 const key='kbadge:data:'+url,c=get(key,null);
 if(c&&!force&&Date.now()-c.t<TTL)return c.j;
 const tries=[
  ()=>fetchJson(url),
  async()=>{ /* Android: the app's native HTTP is not bound by CORS */
   const H=window.Capacitor&&Capacitor.Plugins&&Capacitor.Plugins.CapacitorHttp;if(!H)throw 0;
   const r=await H.get({url,readTimeout:9000,connectTimeout:9000});const j=typeof r.data==='string'?JSON.parse(r.data):r.data;
   if(!j||!Array.isArray(j.filters))throw 0;return j;
  },
  ()=>fetchJson('/api/badges?u='+encodeURIComponent(url)) /* the website's own proxy (worker.js) */
 ];
 for(const t of tries){try{const j=await t();put(key,{t:Date.now(),j});return j}catch{}}
 return c?c.j:null;
}
async function refresh(force){
 const out=[];
 for(const u of packs()){const j=await load(u,force);if(j)out.push({url:u,json:j})}
 loaded=out;
 try{dispatchEvent(new CustomEvent('kstreampack'))}catch{}
 return streamNames().length;
}
/* start early: the Home page asks for the services right away */
const ready=refresh(false).catch(()=>0);

/* names of the streaming services the loaded packs contain (the group called Streaming) */
function streamNames(){
 const out=[];
 for(const {json:j} of loaded){
  const ids=new Set((j.groups||[]).filter(g=>/stream/i.test((g.name||'')+' '+(g.id||''))).map(g=>g.id));
  (j.filters||[]).forEach(f=>{if(f&&f.isEnabled!==false&&ids.has(f.groupId)&&f.name&&!out.includes(f.name))out.push(f.name)});
 }
 return out;
}

/* ---------------------------------------------------------------- Settings > Add-ons */
function section(){
 const list=packs(),names=streamNames();
 const rows=list.map((u,i)=>{
  const j=(loaded.find(x=>x.url===u)||{}).json,n=j?(j.filters||[]).filter(f=>f&&f.groupId&&((j.groups||[]).find(g=>g.id===f.groupId&&/stream/i.test((g.name||'')+' '+g.id)))).length:0;
  return'<div class="k6o"><span><b>'+esc(u===DEF?'Xperience streaming services':'Streaming pack')+'</b><small>'+(n?n+' services \u00b7 ':'')+'Netflix, Prime Video, Disney+ and more as rows on Home<br><span style="word-break:break-all;opacity:.7">'+esc(u)+'</span></small></span><button class="btn" data-kbg="rm" data-i="'+i+'">Remove</button></div>';
 }).join('');
 return'<h4 class="k6h">Streaming rows</h4><div class="k6c" id="kbg-set">'+
  (rows||'<div class="k6o"><span><b>No streaming pack installed</b><small>Home has no Streaming row until you add one</small></span></div>')+
  (list.includes(DEF)?'':'<div class="k6o"><span><b>Default pack removed</b><small>Bring back the Xperience streaming services</small></span><button class="btn p" data-kbg="restore">Restore</button></div>')+
  '<div class="k6in"><input id="kbg-u" type="url" placeholder="Paste a streaming pack link (.json)" autocapitalize="off" autocomplete="off" spellcheck="false"><button class="btn p" data-kbg="add">Add</button></div>'+
  '<div class="k6o"><span><b>'+names.length+' services loaded</b><small>'+(names.length?esc(names.slice(0,8).join(', ')):'Saved on this device and refreshed weekly')+'</small></span><button class="btn" data-kbg="refresh">Refresh</button></div></div>';
}
D.addEventListener('click',async e=>{
 const b=e.target.closest&&e.target.closest('[data-kbg]');if(!b)return;
 const a=b.dataset.kbg,say=m=>{try{toast(m)}catch{}};
 if(a==='add'){
  const inp=D.getElementById('kbg-u'),u=(inp&&inp.value||'').trim();
  if(!/^https:\/\//i.test(u)){say('Paste a link that starts with https://');return}
  b.textContent='Adding\u2026';
  const j=await load(u,true);
  if(!j){say('Could not read that pack');b.textContent='Add';return}
  const p=packs();if(!p.includes(u))p.push(u);put('kbadge:packs',p);
  await refresh(false);say('Pack added');redraw();
 }else if(a==='rm'){
  const p=packs();p.splice(+b.dataset.i,1);put('kbadge:packs',p);await refresh(false);redraw();
 }else if(a==='restore'){
  const p=packs();if(!p.includes(DEF))p.unshift(DEF);put('kbadge:packs',p);await refresh(true);redraw();
 }else if(a==='refresh'){
  b.textContent='Refreshing\u2026';const n=await refresh(true);say(n+' services loaded');redraw();
 }
});
function redraw(){const c=D.getElementById('kbg-set');if(c){const t=D.createElement('div');t.innerHTML=section();const n=t.querySelector('#kbg-set');if(n){c.previousElementSibling&&c.previousElementSibling.classList.contains('k6h')&&c.previousElementSibling.remove();c.replaceWith(n)}}}
function wrap(){
 const K=window.K6;if(!K||!K.PAGES||!K.PAGES.addons||K.PAGES.addons.__kb)return;
 const o=K.PAGES.addons;
 K.PAGES.addons=function(){
  const r=o.apply(this,arguments);
  try{const root=D.querySelector('.k6'),h1=root&&root.querySelector('h1');if(h1&&!D.getElementById('kbg-set'))h1.insertAdjacentHTML('afterend',section())}catch{}
  return r;
 };
 K.PAGES.addons.__kb=1;
 addEventListener('kstreampack',()=>{if(D.getElementById('kbg-set'))redraw()});
}
/* kpro.js wraps the same page for the restore row: wrap on the next tick so both stay in place */
setTimeout(wrap,0);
window.KBadges={streamNames,refresh,packs,ready:()=>ready};
})();
