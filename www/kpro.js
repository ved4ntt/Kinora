/* Kinora style layer, behaviour (kpro.js). Works with kpro.css.
   - Theme (Default / AMOLED) and Performance mode: stored in the normal settings (CFG: theme, perf) and applied here, also at start
   - Settings > Look & feel gets the two controls; Settings home gets the profile card and quick actions (the avatar in the dock opens it)
   - Smooth page changes: a short fade out, the page is built while hidden, then a fade in (no flash of the loader, no jump)
   - Each new page plays its entrance animation once (class .kin), so tapping options in settings never replays it */
(()=>{
'use strict';
const D=document,R=D.documentElement,Q=(s,r=D)=>r.querySelector(s);
const cfg=()=>{try{return CFG()}catch{return{}}};
const COL={default:'#151a24',amoled:'#000000'};

/* ---------------------------------------------------------------- theme + performance mode */
function apply(){
 const c=cfg(),t=c.theme==='amoled'?'amoled':'default';
 R.dataset.theme=t;
 if(D.body)D.body.classList.toggle('perf',!!c.perf);
 let m=Q('meta[name="theme-color"]');if(!m){m=D.createElement('meta');m.name='theme-color';D.head.append(m)}
 m.content=COL[t];
}
window.KPro={apply};
apply();

/* ---------------------------------------------------------------- settings */
const IC={
 people:'<circle cx="9" cy="8" r="3.2"/><path d="M3 19c0-3.2 2.7-5.2 6-5.2s6 2 6 5.2"/><circle cx="17" cy="9" r="2.4"/><path d="M16.5 14c2.6 0 4.5 1.6 4.5 4.2"/>',
 swap:'<path d="M7 7h12l-3-3M17 17H5l3 3"/>',
 edit:'<path d="M4 20h4L19 9l-4-4L4 16z"/><path d="M13.5 6.5l4 4"/>',
 out:'<path d="M9 4H5a1 1 0 0 0-1 1v14a1 1 0 0 0 1 1h4M16 8l4 4-4 4M20 12H9"/>',
 in:'<path d="M15 4h4a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1h-4M10 8l-4 4 4 4M6 12h11" transform="scale(-1 1) translate(-24 0)"/>'
};
const svg=k=>'<svg viewBox="0 0 24 24" aria-hidden="true">'+IC[k]+'</svg>';
const esc=s=>{try{return h(s)}catch{return String(s).replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]))}};

function lookExtra(){
 const root=Q('.k6');if(!root||Q('#kp-look',root))return;
 const c=cfg(),t=c.theme==='amoled'?'amoled':'default',h1=Q('h1',root);if(!h1)return;
 h1.insertAdjacentHTML('afterend',
  '<h4 class="k6h">Appearance</h4><div class="k6c" id="kp-look">'+
  '<div class="k6o"><span><b>Theme</b><small>Default is a soft dark. AMOLED is pure black and saves battery on OLED screens.</small></span><div class="k6ch"><button class="ch'+(t==='default'?' on':'')+'" data-set="theme" data-v="default">Default</button><button class="ch'+(t==='amoled'?' on':'')+'" data-set="theme" data-v="amoled">AMOLED</button></div></div>'+
  '<div class="k6o"><span><b>Performance mode</b><small>Off keeps every blur. On draws everything more cheaply: no blur and a flat background behind pages. Turn it on if the app feels slow.</small></span><button class="k6t'+(c.perf?' on':'')+'" data-tg="perf" role="switch" aria-checked="'+!!c.perf+'" aria-label="Performance mode"></button></div></div>');
}
function hubExtra(){
 const root=Q('.k6');if(!root||Q('.kp-me',root))return;
 const h1=Q('h1',root);if(!h1)return;
 const u=(()=>{try{return typeof USER!=='undefined'?USER:null}catch{return null}})();
 const me=String((()=>{try{return LS.get('me','')}catch{return''}})()||'').trim();
 const nm=me||(u&&((u.user_metadata&&(u.user_metadata.full_name||u.user_metadata.name))||String(u.email||'').split('@')[0]))||'Guest';
 let av='';try{av=avatarSvg(+LS.get('av',0))}catch{}
 const q=(k,t,s,a)=>'<button type="button" data-kp="'+a+'">'+svg(k)+'<span>'+t+'<small>'+s+'</small></span></button>';
 h1.textContent='Profile & settings';
 h1.insertAdjacentHTML('afterend','<div class="kp-me"><span class="kp-av">'+av+'</span><div><b>'+esc(nm)+'</b><small>'+(u?esc(u.email||''):'Saved on this device')+'</small></div></div>'+
  '<div class="kp-qa">'+q('swap','Switch profile','Who is watching','switch')+q('edit','Edit profile','Name and avatar','edit')+q('people','Watch together','Start or join a room','party')+(u?q('out','Sign out','Stop syncing','out'):q('in','Sign in','Sync your library','in'))+'</div>');
}
D.addEventListener('click',e=>{
 const b=e.target.closest&&e.target.closest('[data-kp]');if(!b)return;
 const a=b.dataset.kp;
 if(a==='switch')location.hash='#/profiles';
 else if(a==='edit'||a==='in')location.hash='#/profile';
 else if(a==='party'){try{KParty.open()}catch{try{toast('Watch together is not available right now')}catch{}}}
 else if(a==='out'){try{signOut()}catch{}}
 else if(a==='restoreAddons'){try{LS.set('krm',[])}catch{}try{toast('Restoring built-in add-ons\u2026')}catch{}setTimeout(()=>location.reload(),700)}
});
/* add-ons you removed on purpose (built-in ones included) stay removed; this brings them back */
function addonsExtra(){
 const root=Q('.k6');if(!root||Q('#kp-rest',root))return;
 let n=0;try{n=LS.get('krm',[]).length}catch{}
 if(!n)return;
 const h1=Q('h1',root);if(!h1)return;
 h1.insertAdjacentHTML('afterend','<div class="k6c" id="kp-rest"><div class="k6o"><span><b>'+n+' built-in add-on'+(n>1?'s':'')+' removed</b><small>They stay hidden until you restore them. Kinora restarts to bring them back.</small></span><button class="btn" data-kp="restoreAddons">Restore</button></div></div>');
}
function wrapSettings(){
 const K=window.K6;if(!K||!K.PAGES||!K.PAGES.look||K.PAGES.look.__kp)return;
 const look=K.PAGES.look,hub=K.PAGES.hub;
 K.PAGES.look=function(){const r=look.apply(this,arguments);try{lookExtra()}catch{}return r};K.PAGES.look.__kp=1;
 K.PAGES.hub=function(){const r=hub.apply(this,arguments);try{hubExtra()}catch{}return r};
 const ad=K.PAGES.addons;
 if(typeof ad==='function'&&!ad.__kp){K.PAGES.addons=function(){const r=ad.apply(this,arguments);try{addonsExtra()}catch{}return r};K.PAGES.addons.__kp=1}
}
wrapSettings();

/* ---------------------------------------------------------------- smooth page changes */
function softRoute(){
 const app=D.getElementById('app'),orig=window.route;
 if(!app||typeof orig!=='function'||orig.__kp)return;
 removeEventListener('hashchange',orig);
 let n=0;
 const wait=ms=>new Promise(r=>setTimeout(r,ms));
 const soft=async function(){
  const my=++n;
  app.classList.add('kp-out');
  await wait(80);
  if(my!==n)return; /* a newer navigation took over */
  /* a page that takes long to arrive shows its own loader after a moment instead of staying blank */
  const failsafe=setTimeout(()=>{if(my===n)app.classList.remove('kp-out')},420);
  try{await orig.apply(this,arguments)}
  finally{clearTimeout(failsafe);if(my===n)requestAnimationFrame(()=>app.classList.remove('kp-out'))}
 };
 soft.__kp=1;
 window.route=soft;
 addEventListener('hashchange',soft);
}
softRoute();

/* ---------------------------------------------------------------- desktop rail: Home, Search, Library, Settings (Windows and any wide screen; phones keep the pill dock) */
function buildRail(){
 if(D.getElementById('krail')||!D.body)return;
 const n=D.createElement('nav');n.id='krail';n.setAttribute('aria-label','Main');
 const home='<svg class="f" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3.1 3 10.6V20a1 1 0 0 0 1 1h5.2v-6.2h5.6V21H20a1 1 0 0 0 1-1v-9.4z"/></svg>';
 const lib='<svg class="f" viewBox="0 0 24 24" aria-hidden="true"><rect x="4.5" y="3.5" width="15" height="4.4" rx="2"/><rect x="3.5" y="9.8" width="17" height="4.6" rx="2.2"/><rect x="2.8" y="16.2" width="18.4" height="4.6" rx="2.3"/></svg>';
 const search='<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="11" cy="11" r="6.8"/><path d="M20 20l-4-4"/></svg>';
 let gear='';try{gear=ic('gear')}catch{gear=''}
 const items=[['home','#/','Home',home],['explore','#/explore','Search',search],['lib','#/library','Library',lib],['set','#/settings','Settings',gear]];
 n.innerHTML=items.map(([k,h,t,s])=>'<a href="'+h+'" data-k="'+k+'" data-t="'+t+'" aria-label="'+t+'">'+s+'</a>').join('');
 D.body.append(n);
 const sync=()=>{
  const h=location.hash||'#/';
  const k=/^#\/?$|^#\/streaming|^#\/title/.test(h)?'home':/^#\/(explore|discover|anime|live|search)/.test(h)?'explore':/^#\/library/.test(h)?'lib':/^#\/(settings|profile)/.test(h)?'set':'';
  n.querySelectorAll('a').forEach(a=>a.classList.toggle('on',a.dataset.k===k));
 };
 addEventListener('hashchange',sync);sync();
}
buildRail();

/* every new page plays its entrance once */
{
 const app=D.getElementById('app');
 if(app)new MutationObserver(list=>{
  for(const m of list)for(const nd of m.addedNodes){
   if(nd.nodeType===1&&nd.classList&&nd.classList.contains('page')){nd.classList.add('kin');setTimeout(()=>nd.classList.remove('kin'),340)}
  }
 }).observe(app,{childList:true});
}
})();
