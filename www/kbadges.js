/* Kinora badge packs (kbadges.js). Supports the badge presets used by the Xperience app (the .json links like
   https://xperience-app.com/badges/<id>.json): a pack is a list of rules, each with a pattern, a group and an icon. A source whose name matches a rule
   gets that badge (Remux, 4K, HDR10+, DV, Atmos, DTS-HD MA, HEVC, 7.1, English, Netflix ...), shown in the quality menu.
   - the default pack is the one you chose; more packs can be added in Settings > Stream options > Badges
   - packs are saved on the device for a week, so badges work offline; if the pack's own server blocks the page (CORS) the request goes through the
     app's native HTTP (Android) or the website's /api/badges proxy (worker.js)
   - the (?i) in a pattern becomes the regex's i flag; a rule that does not compile is skipped, never an error
   - a badge image that does not load falls back to the badge's name */
(()=>{
'use strict';
const D=document;
const DEF='https://xperience-app.com/badges/3b66da28-4518-43fc-b474-4edaaf1cbc76.json';
const TTL=7*864e5;
const get=(k,d)=>{try{const v=JSON.parse(localStorage.getItem(k));return v==null?d:v}catch{return d}};
const put=(k,v)=>{try{localStorage.setItem(k,JSON.stringify(v))}catch{}};
const cfg=()=>{try{return CFG()}catch{return{}}};
const esc=s=>String(s==null?'':s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const on=()=>cfg().badges!==false;
const packs=()=>{const p=get('kbadge:packs',null);return Array.isArray(p)&&p.length?p:[DEF]};

/* #AARRGGBB (as the packs write colours) or #RRGGBB */
const col=c=>{
 if(!c)return'transparent';c=String(c);
 if(/^#[0-9a-f]{8}$/i.test(c)){const a=parseInt(c.slice(1,3),16)/255;return'rgba('+parseInt(c.slice(3,5),16)+','+parseInt(c.slice(5,7),16)+','+parseInt(c.slice(7,9),16)+','+a.toFixed(2)+')'}
 return c;
};

let rules=[],ready=null;
function compile(list){
 const out=[];let go=0;
 for(const j of list){
  if(!j||!Array.isArray(j.filters))continue;
  const order={};(j.groups||[]).forEach((g,i)=>{order[g.id]=go+i});go+=(j.groups||[]).length;
  j.filters.forEach((f,i)=>{
   if(!f||f.isEnabled===false||!f.pattern)return;
   let p=String(f.pattern),fl='';
   if(p.startsWith('(?i)')){fl='i';p=p.slice(4)}
   try{out.push({id:f.id,name:f.name||f.id,re:new RegExp(p,fl),g:order[f.groupId]==null?999:order[f.groupId],n:i,img:/^https:\/\//i.test(f.imageURL||'')?f.imageURL:'',bg:col(f.tagColor),bd:col(f.borderColor),tx:col(f.textColor)||'#fff'})}catch{}
  });
 }
 out.sort((a,b)=>a.g-b.g||a.n-b.n);
 return out;
}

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
 const list=[];
 for(const u of packs()){const j=await load(u,force);if(j)list.push(j)}
 rules=compile(list);
 try{dispatchEvent(new CustomEvent('kbadges'))}catch{}
 return rules.length;
}
ready=new Promise(r=>setTimeout(()=>refresh(false).then(r,r),2500));

/* the text a source is judged on: its name, title, description and file name */
const textOf=raw=>{
 if(!raw)return'';if(typeof raw==='string')return raw;
 const b=raw.behaviorHints||{};
 return[raw.name,raw.title,raw.description,b.filename].filter(Boolean).join(' \n ');
};
function match(text){
 if(!on()||!rules.length)return[];
 const t=textOf(text),out=[];
 for(const r of rules){try{if(r.re.test(t))out.push(r)}catch{}}
 return out;
}
function html(list){
 if(!list||!list.length)return'';
 return'<span class="kbg-row">'+list.map(r=>'<span class="kbg" title="'+esc(r.name)+'" style="background:'+esc(r.bg)+';border-color:'+esc(r.bd)+';color:'+esc(r.tx)+'">'+
  (r.img?'<img class="kbg-i" src="'+esc(r.img)+'" alt="'+esc(r.name)+'" loading="lazy" decoding="async" referrerpolicy="no-referrer">':esc(r.name))+'</span>').join('')+'</span>';
}
const htmlFor=raw=>html(match(raw));

/* an icon that does not load shows the badge's name instead */
D.addEventListener('error',e=>{
 const i=e.target;if(!i||i.tagName!=='IMG'||!i.classList.contains('kbg-i'))return;
 const s=i.closest('.kbg');if(s)s.textContent=i.alt;
},true);

/* ---------------------------------------------------------------- Settings > Stream options > Badges */
function section(){
 const c=cfg(),list=packs();
 return'<h4 class="k6h">Badges</h4><div class="k6c" id="kbg-set">'+
  '<div class="k6o"><span><b>Show badges</b><small>Tags like Remux, 4K, HDR10+, Atmos or HEVC on each source in the quality menu</small></span><button class="k6t'+(c.badges!==false?' on':'')+'" data-tg="badges" role="switch" aria-checked="'+(c.badges!==false)+'" aria-label="Show badges"></button></div>'+
  list.map((u,i)=>'<div class="k6o"><span><b>'+esc(u===DEF?'Default pack':'Badge pack')+'</b><small style="word-break:break-all">'+esc(u)+'</small></span><button class="btn" data-kbg="rm" data-i="'+i+'">Remove</button></div>').join('')+
  '<div class="k6in"><input id="kbg-u" type="url" placeholder="Paste a badge pack link (.json)" autocapitalize="off" autocomplete="off" spellcheck="false"><button class="btn p" data-kbg="add">Add</button></div>'+
  '<div class="k6o"><span><b>'+rules.length+' badge rules loaded</b><small>Packs are saved on this device and refreshed weekly</small></span><button class="btn" data-kbg="refresh">Refresh</button></div></div>';
}
D.addEventListener('click',async e=>{
 const b=e.target.closest&&e.target.closest('[data-kbg]');if(!b)return;
 const a=b.dataset.kbg,say=m=>{try{toast(m)}catch{}};
 if(a==='add'){
  const inp=D.getElementById('kbg-u'),u=(inp&&inp.value||'').trim();
  if(!/^https:\/\//i.test(u)){say('Paste a link that starts with https://');return}
  b.textContent='Adding\u2026';
  const j=await load(u,true);
  if(!j){say('Could not read that badge pack');b.textContent='Add';return}
  const p=packs();if(!p.includes(u))p.push(u);put('kbadge:packs',p);
  await refresh(false);say('Badge pack added');redraw();
 }else if(a==='rm'){
  const p=packs();p.splice(+b.dataset.i,1);put('kbadge:packs',p.length?p:[DEF]);await refresh(false);redraw();
 }else if(a==='refresh'){
  b.textContent='Refreshing\u2026';const n=await refresh(true);say(n+' badge rules loaded');redraw();
 }
});
function redraw(){const c=D.getElementById('kbg-set');if(c){const t=D.createElement('div');t.innerHTML=section();const n=t.querySelector('#kbg-set');if(n)c.replaceWith(n)}}
function wrap(){
 const K=window.K6;if(!K||!K.PAGES||!K.PAGES.streams||K.PAGES.streams.__kb)return;
 const o=K.PAGES.streams;
 K.PAGES.streams=function(){
  const r=o.apply(this,arguments);
  try{const root=D.querySelector('.k6'),h1=root&&root.querySelector('h1');if(h1&&!D.getElementById('kbg-set'))h1.insertAdjacentHTML('afterend',section())}catch{}
  return r;
 };
 K.PAGES.streams.__kb=1;
}
wrap();
window.KBadges={match,html,htmlFor,refresh,packs,rules:()=>rules,ready:()=>ready};
})();
