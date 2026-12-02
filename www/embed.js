/* Kinora embed player (vidly).
   Browser: always on. Windows / Android apps: Settings > Playback > "Embed player" (off by default, the apps use their own player).
   Anime always uses the embed player. The links are built in; nothing to fill in. */
(()=>{
const D=document,Q=s=>D.querySelector(s);
const APP=!!(window.kinoraWin||(window.Capacitor&&Capacitor.isNativePlatform&&Capacitor.isNativePlatform())||window.KinoraNative);
const LINK={
 movie:'https://vidly.pro/movie/{tmdb}?autoplay=1&audioPicker=1',
 tv:'https://vidly.pro/tv/{tmdb}/{season}/{episode}?autoplay=1&audioPicker=1',
 anime:'https://vidly.pro/anime/mal/{mal_id}/{episode}/sub?autoplay=1&audioPicker=1'
};
const fill=(t,o)=>t.replace(/\{(\w+)\}/g,(_,k)=>encodeURIComponent(o[k]));
const esc=s=>String(s==null?'':s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const on=()=>!APP||(typeof CFG==='function'&&CFG().embed===true);
const should=(type)=>type==='anime'||on();
const sayE=m=>{try{toast(m)}catch{}};

async function metaOf(type,id){
 try{const a=addons.find(x=>has(x,'meta',type,id));if(a)return((await call(a,'meta',type,id)).meta)||{}}catch{}
 return{};
}
async function tmdbOf(type,id,m){
 if(m&&m.moviedb_id)return m.moviedb_id;
 if(/^tmdb:/.test(id))return id.split(':')[1];
 const imdb=(m&&m.imdb_id)||(/^tt\d+/.test(id)?id.split(':')[0]:'');
 if(imdb&&window.KTmdb){
  try{const f=await KTmdb.api('find/'+imdb,{external_source:'imdb_id'}),h=((type==='movie'?f.movie_results:f.tv_results)||[])[0];if(h)return h.id}catch{}
 }
 return '';
}
async function open(type,id,vid,m){
 id=decodeURIComponent(id);vid=vid?decodeURIComponent(vid):'';
 m=m&&m.name?m:await metaOf(type,id);
 const ep=/:(\d+):(\d+)$/.exec(vid||''),season=ep?ep[1]:1,episode=ep?ep[2]:1;
 let u='';
 if(type==='anime'){
  u=fill(LINK.anime,{mal_id:id.split(':')[1],episode});
 }else{
  const tmdb=await tmdbOf(type,id,m);
  if(!tmdb){sayE('Could not find this title for the embed player');return false}
  u=type==='movie'?fill(LINK.movie,{tmdb}):fill(LINK.tv,{tmdb,season,episode});
 }
 const sub=type==='anime'?('Episode '+episode):type==='series'?('Season '+season+' \u00b7 Episode '+episode):((m&&m.year)||'');
 show({u,name:(m&&m.name)||'',sub,bg:(m&&(m.background||m.poster))||'',type,id,vid});
 return true;
}

let hideT=0,keyFn=null;
function close(){
 const e=Q('#kemb');if(!e)return;
 clearTimeout(hideT);
 if(keyFn){D.removeEventListener('keydown',keyFn,true);keyFn=null}
 try{if(D.fullscreenElement===e)D.exitFullscreen()}catch{}
 e.classList.remove('on');
 e.classList.add('out');
 setTimeout(()=>{
  const f=e.querySelector('iframe');
  if(f)try{f.src='about:blank'}catch{}
  e.remove();
 },220);
 if(/^#\/watch\/anime/.test(location.hash))history.back();
}

function show(info){
 if(typeof info==='string')info={u:info,name:arguments[1]||'',type:arguments[2]||'',id:arguments[3]||''};
 const old=Q('#kemb');if(old)old.remove();
 clearTimeout(hideT);
 if(keyFn){D.removeEventListener('keydown',keyFn,true);keyFn=null}
 const e=D.createElement('div');e.id='kemb';e.className='act';
 const canNative=info.type&&info.type!=='anime'&&info.id;
 e.innerHTML=
  '<div class="kemb-ld" id="kemb-ld">'+(info.bg?'<div class="kemb-bg" style="background-image:url(\''+esc(info.bg)+'\')"></div>':'')+
   '<div class="kemb-lc"><i class="kemb-sp"></i><b>'+esc(info.name||'Loading stream')+'</b><small>Connecting to player\u2026</small></div>'+
  '</div>'+
  '<iframe id="kemb-fr" src="'+esc(info.u)+'" allow="autoplay; fullscreen; picture-in-picture; encrypted-media" allowfullscreen referrerpolicy="origin"></iframe>'+
  '<div class="kemb-zone" id="kemb-zone" aria-hidden="true"></div>'+
  '<header class="kemb-top" id="kemb-top">'+
   '<button class="rb kemb-b" id="kemb-x" type="button" aria-label="Back" title="Back (Esc)"><svg viewBox="0 0 24 24"><path d="M15 5l-7 7 7 7"/></svg></button>'+
   '<div class="kemb-ti"><b>'+esc(info.name||'Kinora')+'</b>'+(info.sub?'<small>'+esc(info.sub)+'</small>':'')+'</div>'+
   '<div class="kemb-r">'+
    (canNative?'<button class="kemb-pill" id="kemb-alt" type="button" title="Switch to Kinora add-on player"><svg viewBox="0 0 24 24"><path d="M4 6h16M4 12h10M4 18h16M18 10l4 2-4 2z"/></svg><span>Sources</span></button>':'')+
    '<button class="rb kemb-b" id="kemb-rel" type="button" aria-label="Reload stream" title="Reload (R)"><svg viewBox="0 0 24 24"><path d="M21 12a9 9 0 1 1-2.64-6.36"/><path d="M21 3v6h-6"/></svg></button>'+
    '<button class="rb kemb-b" id="kemb-fs" type="button" aria-label="Full screen" title="Full screen (F)"><svg viewBox="0 0 24 24"><path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/></svg></button>'+
   '</div>'+
  '</header>';
 D.body.append(e);
 requestAnimationFrame(()=>e.classList.add('on'));

 const fr=Q('#kemb-fr'),ld=Q('#kemb-ld');
 const doneLoad=()=>{if(ld&&!ld.classList.contains('done'))ld.classList.add('done')};
 const lTimer=setTimeout(doneLoad,4200);
 fr.onload=()=>{clearTimeout(lTimer);setTimeout(doneLoad,240)};

 const wake=()=>{
  if(!e.isConnected)return;
  e.classList.add('act');
  clearTimeout(hideT);
  hideT=setTimeout(()=>{if(e.isConnected&&!Q('#kdv.on'))e.classList.remove('act')},3200);
 };
 wake();
 e.addEventListener('pointermove',ev=>{if(ev.clientY<92||ev.pointerType!=='mouse')wake()});
 Q('#kemb-zone').addEventListener('pointerenter',wake);
 Q('#kemb-zone').addEventListener('click',wake);
 Q('#kemb-top').addEventListener('pointerenter',()=>clearTimeout(hideT));
 Q('#kemb-top').addEventListener('pointerleave',wake);

 Q('#kemb-x').onclick=()=>{close();if(!/^#\/watch\//.test(location.hash)&&history.state&&history.state.kemb)history.back()};
 Q('#kemb-rel').onclick=()=>{
  wake();
  if(ld)ld.classList.remove('done');
  clearTimeout(hideT);
  const src=fr.src;
  fr.src='about:blank';
  setTimeout(()=>{if(fr.isConnected)fr.src=src},60);
  setTimeout(doneLoad,4200);
 };
 Q('#kemb-fs').onclick=()=>{
  wake();
  if(window.kinoraWin&&kinoraWin.act){try{kinoraWin.act('full')}catch{}return}
  try{
   if(D.fullscreenElement)(D.exitFullscreen||D.webkitExitFullscreen).call(D);
   else(e.requestFullscreen||e.webkitRequestFullscreen||(()=>{})).call(e);
  }catch{}
 };
 const alt=Q('#kemb-alt');
 if(alt)alt.onclick=()=>{
  window.__kSkipEmbed=1;
  close();
  const dst=typeof watchUrl==='function'?watchUrl(info.type,info.id,info.vid):('#/watch/'+info.type+'/'+encodeURIComponent(info.id)+(info.vid?'/'+encodeURIComponent(info.vid):''));
  location.hash=dst;
 };

 keyFn=ev=>{
  if(!Q('#kemb'))return;
  if(ev.key==='Escape'){ev.preventDefault();close()}
  else if(ev.key==='f'||ev.key==='F'){ev.preventDefault();Q('#kemb-fs')?.click()}
  else if(ev.key==='r'||ev.key==='R'){if(!ev.ctrlKey&&!ev.metaKey){ev.preventDefault();Q('#kemb-rel')?.click()}}
 };
 D.addEventListener('keydown',keyFn,true);
 try{history.pushState({kemb:1},'')}catch{}
}
addEventListener('popstate',()=>{const e=Q('#kemb');if(e&&!(history.state&&history.state.kemb))close()});
{const b0=window.__kBack;window.__kBack=function(){if(Q('#kemb')){close();return 1}return b0?b0():0}}

const st=D.createElement('style');
st.textContent=`
#kemb{position:fixed;inset:0;z-index:70;background:#050609;opacity:0;transform:scale(.985);transition:opacity .26s cubic-bezier(.22,1,.36,1),transform .32s cubic-bezier(.22,1,.36,1);overflow:hidden;font-family:Manrope,system-ui,sans-serif}
#kemb.on{opacity:1;transform:none}
#kemb.out{opacity:0;transform:scale(.98);pointer-events:none}
#kemb iframe{position:absolute;inset:0;width:100%;height:100%;border:0;background:#000}
#kemb .kemb-ld{position:absolute;inset:0;z-index:4;display:grid;place-items:center;background:#07080b;transition:opacity .45s ease,visibility .45s;pointer-events:auto}
#kemb .kemb-ld.done{opacity:0;visibility:hidden;pointer-events:none}
#kemb .kemb-bg{position:absolute;inset:-24px;background-size:cover;background-position:center;filter:blur(28px) saturate(1.4) brightness(.45);opacity:.75}
#kemb .kemb-lc{position:relative;display:grid;justify-items:center;gap:10px;padding:24px;text-align:center;color:#f1efea;max-width:min(420px,84vw)}
#kemb .kemb-sp{width:34px;height:34px;border-radius:50%;border:2.5px solid rgba(255,255,255,.16);border-top-color:#f1efea;animation:kembspin .8s linear infinite;margin-bottom:4px}
@keyframes kembspin{to{transform:rotate(360deg)}}
#kemb .kemb-lc b{font:800 clamp(20px,3vw,28px)/1.15 Manrope,system-ui,sans-serif;letter-spacing:-.02em}
#kemb .kemb-lc small{font:600 12.5px/1 Manrope,system-ui,sans-serif;color:#9ea5b3;letter-spacing:.04em}
#kemb .kemb-zone{position:absolute;left:0;right:0;top:0;height:26px;z-index:5}
#kemb .kemb-top{position:absolute;left:0;right:0;top:0;z-index:6;display:flex;align-items:center;gap:12px;padding:calc(12px + env(safe-area-inset-top,0px)) calc(14px + env(safe-area-inset-right,0px)) 36px calc(14px + env(safe-area-inset-left,0px));background:linear-gradient(to bottom,rgba(5,6,10,.82),rgba(5,6,10,.36) 58%,transparent);opacity:0;transform:translateY(-10px);pointer-events:none;transition:opacity .28s ease,transform .32s cubic-bezier(.22,1,.36,1)}
#kemb.act .kemb-top{opacity:1;transform:none;pointer-events:auto}
html.win #kemb .kemb-top{padding-top:42px}
html.kdroid #kemb .kemb-ti{padding-left:52px}
#kemb .kemb-ti{flex:1;min-width:0;display:grid;gap:2px}
#kemb .kemb-ti b{font:700 15.5px/1.2 Manrope,system-ui,sans-serif;color:#fff;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;text-shadow:0 2px 10px rgba(0,0,0,.6)}
#kemb .kemb-ti small{font:600 12px/1.2 Manrope,system-ui,sans-serif;color:#b8c0cd;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
#kemb .kemb-r{display:flex;align-items:center;gap:8px;flex:none}
#kemb .rb,#kemb .kemb-pill{height:40px;display:inline-flex;align-items:center;justify-content:center;gap:7px;border:1px solid rgba(255,255,255,.16);border-radius:99px;background:rgba(14,16,23,.68);color:#fff;cursor:pointer;-webkit-backdrop-filter:blur(16px) saturate(160%);backdrop-filter:blur(16px) saturate(160%);box-shadow:0 8px 24px rgba(0,0,0,.4),inset 0 1px 0 rgba(255,255,255,.16);transition:background .2s,transform .24s cubic-bezier(.34,1.45,.64,1),border-color .2s}
#kemb .rb{width:40px;padding:0}
#kemb .kemb-pill{padding:0 14px;font:650 12.5px/1 Manrope,system-ui,sans-serif}
#kemb .rb:hover,#kemb .kemb-pill:hover{background:rgba(255,255,255,.22);border-color:rgba(255,255,255,.28);transform:scale(1.05)}
#kemb .rb:active,#kemb .kemb-pill:active{transform:scale(.92)}
#kemb .rb svg,#kemb .kemb-pill svg{width:18px;height:18px;fill:none;stroke:currentColor;stroke-width:2;stroke-linecap:round;stroke-linejoin:round;flex:none}
@media(max-width:600px){#kemb .kemb-pill span{display:none}#kemb .kemb-pill{width:40px;padding:0}}
`;
D.head.append(st);

/* the setting only exists in the apps */
if(APP&&window.K6&&K6.PAGES&&K6.PAGES.play){
 const pp=K6.PAGES.play;
 K6.PAGES.play=()=>{
  pp();const p=Q('.k6');if(!p)return;
  const c=CFG().embed===true;
  p.insertAdjacentHTML('beforeend','<h4 class="k6h">Embed player</h4><div class="k6c"><div class="k6o"><span><b>Use the embed player</b><small>Plays from the embed provider instead of your add-ons. Off uses the Kinora player with your add-ons.</small></span><button class="k6t'+(c?' on':'')+'" data-tg="embed" role="switch" aria-checked="'+c+'" aria-label="Embed player"></button></div></div>');
 };
}
window.KEmbed={open,should,on,close,links:LINK};
})();