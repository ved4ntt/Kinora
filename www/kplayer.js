/* Kinora player behaviour layer (kplayer.js). Works with kplayer.css.
   It never touches playback: no source, codec, engine or stream code. It only
   - moves the subtitles / audio / quality / watch-together buttons into the bottom bar on desktop (phones keep them at the top),
   - measures the bottom bar so popups open right above it, aligned to the button that opened them,
   - adds the playback info card (key I, or the info button),
   - shows a small flash in the centre when you play or pause,
   - adds a few keys: I info, < and > speed, , and . frame step, 0-9 jump to 0-90 %, Up and Down volume,
   - switches the subtitle popup between Tracks and Style.
   The player's own keys (Space, K, J, L, arrows, F, M, S, N) are left alone. */
(()=>{
'use strict';
const D=document,R=D.documentElement,Q=(s,r=D)=>r.querySelector(s),QA=(s,r=D)=>[...r.querySelectorAll(s)];
const DESK=matchMedia('(min-width:821px) and (pointer:fine)');
const say=m=>{try{toast(m)}catch{}};
const svg=p=>'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'+p+'</svg>';
const ICON={
 info:svg('<circle cx="12" cy="12" r="9"/><path d="M12 11v5.5M12 7.6v.2"/>'),
 play:'<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M8 5.2v13.6a.6.6 0 0 0 .9.5l11-6.8a.6.6 0 0 0 0-1l-11-6.8a.6.6 0 0 0-.9.5z"/></svg>',
 pause:'<svg viewBox="0 0 24 24" aria-hidden="true"><rect x="6.5" y="5" width="4" height="14" rx="1.2"/><rect x="13.5" y="5" width="4" height="14" rx="1.2"/></svg>'
};
const pl=()=>Q('#pl.kp');
/* real offline / online events only: navigator.onLine is unreliable in the Android WebView, so kplay.js never trusts it for switching sources */
addEventListener('offline',()=>{window.__koff=true});
addEventListener('online',()=>{window.__koff=false});
const vid=()=>Q('#vw video',pl()||D);
const mmss=s=>{s=Math.max(0,Math.floor(s||0));const h=Math.floor(s/3600),m=Math.floor(s%3600/60),x=s%60;return(h?h+':'+String(m).padStart(2,'0'):m)+':'+String(x).padStart(2,'0')};

/* ---------------------------------------------------------------- bar height: popups, chips and cards sit above it */
let ro=null;
function measure(){
 const p=pl(),c=p&&Q('#ctl',p);if(!c)return;
 const b=parseFloat(getComputedStyle(c).bottom)||0;
 const h=Math.round(c.offsetHeight+b);
 if(h>40)R.style.setProperty('--kpl-ctl',h+'px');
}

/* ---------------------------------------------------------------- desktop: subtitles / audio / quality / watch together live in the bottom bar */
const IDS=['kpk-s','kpk-a','kpk','kpb'];
function place(p){
 const top=Q('#top',p),ktr=Q('.ktr',p),krr=Q('.krr',p);if(!top||!krr)return;
 const btns=IDS.map(i=>Q('#'+i,p)).filter(Boolean);
 if(DESK.matches){
  const first=Q('.kbar-sep',krr)?Q('.kbar-sep',krr).nextElementSibling:krr.firstElementChild;
  const todo=btns.filter(b=>b.parentElement!==krr);
  if(!todo.length&&Q('.kbar-sep',krr))return;
  const before=Q('.kbar-sep',krr)||first;
  todo.forEach(b=>krr.insertBefore(b,before));
  if(!Q('.kbar-sep',krr)){const s=D.createElement('i');s.className='kbar-sep';s.setAttribute('aria-hidden','true');krr.insertBefore(s,first)}
  p.dataset.kplMoved='1';
 }else{
  if(p.dataset.kplMoved!=='1')return;
  btns.forEach(b=>{if(b.parentElement!==krr)return;if(b.id==='kpb')top.insertBefore(b,ktr||null);else (ktr||top).append(b)});
  const s=Q('.kbar-sep',krr);if(s)s.remove();
  delete p.dataset.kplMoved;
 }
 requestAnimationFrame(()=>{measure();anchor()});
}

/* ---------------------------------------------------------------- popups: aligned to the button that opened them */
function anchor(){
 const p=pl();if(!p)return;
 const pop=Q('#kpop.on',p),party=Q('#kp.on');
 const w0=pop||party;
 const clear=()=>{R.style.removeProperty('--kpl-pr');R.style.removeProperty('--kpl-ao')};
 if(!w0||!DESK.matches){clear();return}
 const id=pop?(pop.dataset.k==='subs'?'kpk-s':pop.dataset.k==='lang'?'kpk-a':'kpk'):'kpb';
 const b=Q('#'+id,p);
 if(!b||!b.closest('.krr')){clear();return}
 const pr=p.getBoundingClientRect(),br=b.getBoundingClientRect();
 const w=w0.offsetWidth||380;
 /* the popup's right edge lines up with the button's right edge, but never closer than 12px to the screen edge and never off the left side */
 let right=pr.right-br.right;
 right=Math.max(12,Math.min(right,pr.width-w-12));
 const ao=Math.max(22,Math.min(w-22,(pr.right-right)-(br.left+br.width/2)));
 R.style.setProperty('--kpl-pr',Math.round(right)+'px');
 R.style.setProperty('--kpl-ao',Math.round(ao)+'px');
}

/* ---------------------------------------------------------------- info card */
function ensureInfo(p){
 if(!Q('#kinfo',p)){
  const krr=Q('.krr',p);
  if(krr){
   const b=D.createElement('button');b.type='button';b.className='kb';b.id='kinfo';b.setAttribute('aria-label','Playback info');b.title='Playback info (I)';b.innerHTML=ICON.info;
   const sd=Q('#sd',krr);krr.insertBefore(b,sd||Q('#k9z',krr)||Q('#klock',krr)||null);
  }
 }
 if(!Q('#kinfocard',p)){
  const c=D.createElement('div');c.id='kinfocard';c.setAttribute('role','status');p.append(c);
 }
}
let infoT=0;
function rows(){
 const v=vid(),p=pl(),out=[];
 if(!v||!p)return[['Engine','Not available here']];
 const kpk=Q('#kpk',p),src=kpk&&/source: (.+)$/.exec(kpk.title||'');
 if(src)out.push(['Source',src[1]]);
 try{const t=window.KTech&&KTech(v);if(t)out.push(['Format',String(t).split(' \u00b7 ').slice(0,3).join(' \u00b7 ')])}catch{}
 if(v.videoWidth)out.push(['Picture',v.videoWidth+'\u00d7'+v.videoHeight]);
 out.push(['Window',p.clientWidth+'\u00d7'+p.clientHeight]);
 out.push(['Speed',(v.playbackRate||1)+'\u00d7']);
 let buf=0;for(let i=0;i<v.buffered.length;i++)if(v.buffered.start(i)<=v.currentTime+.5&&v.buffered.end(i)>=v.currentTime)buf=Math.max(0,v.buffered.end(i)-v.currentTime);
 out.push(['Buffer',buf.toFixed(1)+' s']);
 try{const q=v.getVideoPlaybackQuality&&v.getVideoPlaybackQuality();if(q)out.push(['Dropped',q.droppedVideoFrames+' / '+q.totalVideoFrames])}catch{}
 out.push(['Volume',Math.round((v.muted?0:v.volume)*100)+'%']);
 if(isFinite(v.duration))out.push(['Time',mmss(v.currentTime)+' / '+mmss(v.duration)]);
 return out;
}
function fillInfo(){
 const p=pl(),c=p&&Q('#kinfocard',p);if(!c||!c.classList.contains('on'))return;
 const esc=s=>String(s).replace(/[&<>"]/g,m=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[m]));
 c.innerHTML='<h6>Playback info</h6><dl>'+rows().map(([k,v])=>'<dt>'+esc(k)+'</dt><dd title="'+esc(v)+'">'+esc(v)+'</dd>').join('')+'</dl>';
}
function toggleInfo(force){
 const p=pl();if(!p)return;ensureInfo(p);
 const c=Q('#kinfocard',p),b=Q('#kinfo',p);if(!c)return;
 const on=force==null?!c.classList.contains('on'):!!force;
 c.classList.toggle('on',on);if(b)b.classList.toggle('on',on);
 clearInterval(infoT);
 if(on){fillInfo();infoT=setInterval(()=>{if(!pl()||!c.isConnected){clearInterval(infoT);return}fillInfo()},500)}
}
D.addEventListener('click',e=>{const b=e.target.closest&&e.target.closest('#kinfo');if(!b)return;e.preventDefault();e.stopPropagation();toggleInfo()},true);

/* ---------------------------------------------------------------- centre flash on play / pause */
function flash(v,playing){
 const p=pl();if(!p||!v||!p.contains(v))return;
 if(Q('#ld.on',p)||v.ended||v.seeking||(v.currentTime||0)<1)return;
 if(!playing&&v.readyState<3)return;
 const old=Q('.kpl-flash',p);if(old)old.remove();
 const el=D.createElement('div');el.className='kpl-flash';el.innerHTML='<i>'+(playing?ICON.play:ICON.pause)+'</i>';
 p.append(el);setTimeout(()=>el.remove(),680);
}
D.addEventListener('play',e=>{if(e.target&&e.target.tagName==='VIDEO')flash(e.target,true)},true);
D.addEventListener('pause',e=>{if(e.target&&e.target.tagName==='VIDEO')flash(e.target,false)},true);

/* ---------------------------------------------------------------- extra keys (the player's own keys are untouched) */
const RATES=[.5,.75,1,1.25,1.5,1.75,2];
D.addEventListener('keydown',e=>{
 const p=pl();if(!p||e.ctrlKey||e.metaKey||e.altKey)return;
 const t=e.target;if(t&&t.matches&&t.matches('input:not(#vs),textarea,select,[contenteditable="true"]'))return;
 const v=vid();if(!v)return;
 const k=e.key;
 const done=()=>{e.preventDefault();e.stopImmediatePropagation();try{p.wake&&p.wake()}catch{}};
 if(k==='i'||k==='I'){done();toggleInfo()}
 else if(k==='>'||k==='<'){
  done();const r=v.playbackRate||1;
  const n=k==='>'?(RATES.find(x=>x>r+.001)||RATES[RATES.length-1]):([...RATES].reverse().find(x=>x<r-.001)||RATES[0]);
  v.playbackRate=n;say('Speed \u00b7 '+n+'\u00d7');
 }
 else if((k===','||k==='.')&&v.paused){done();try{v.currentTime=Math.max(0,v.currentTime+(k==='.'?1:-1)/30)}catch{}}
 else if(/^[0-9]$/.test(k)&&isFinite(v.duration)&&v.duration>0&&!(t&&t.id==='vs')){done();try{v.currentTime=(+k/10)*v.duration}catch{}}
 else if((k==='ArrowUp'||k==='ArrowDown')&&!(t&&t.id==='vs')){
  done();v.muted=false;v.volume=Math.max(0,Math.min(1,Math.round((v.volume+(k==='ArrowUp'?.05:-.05))*100)/100));say('Volume \u00b7 '+Math.round(v.volume*100)+'%');
 }
 else if(k==='Escape'){const c=Q('#kinfocard.on',p);if(c){done();toggleInfo(false)}}
},true);

/* ---------------------------------------------------------------- subtitles popup: Tracks | Style */
D.addEventListener('click',e=>{
 const b=e.target.closest&&e.target.closest('[data-stab]');if(!b)return;
 e.preventDefault();e.stopPropagation();
 const k=b.dataset.stab==='style'?'style':'tracks';
 if(window.KPop)KPop.stab=k;
 const body=b.closest('.kq-body');
 if(body){body.dataset.st=k;body.scrollTop=0;QA('[data-stab]',body).forEach(x=>{const on=x===b;x.classList.toggle('on',on);x.setAttribute('aria-selected',String(on))})}
},true);

/* ---------------------------------------------------------------- subtitle list: language chips and search (rows are hidden, nothing is redrawn) */
const SF={lang:'',q:''};
function applyFilter(root){
 const body=root||Q('#kpop .kq-body');if(!body||!Q('.kq-sub-tracks',body))return;
 const rows=QA('.kq-row[data-lang]',body),q=SF.q.trim().toLowerCase();let shown=0;
 rows.forEach(r=>{const ok=(!SF.lang||r.dataset.lang===SF.lang)&&(!q||(r.dataset.find||'').includes(q));r.hidden=!ok;if(ok)shown++});
 QA('[data-sfl]',body).forEach(b=>b.classList.toggle('on',b.dataset.sfl===SF.lang));
 const inp=Q('[data-sfq]',body);if(inp&&inp.value!==SF.q)inp.value=SF.q;
 const none=Q('.kq-none',body);if(none)none.hidden=shown>0||!rows.length;
}
D.addEventListener('click',e=>{const b=e.target.closest&&e.target.closest('[data-sfl]');if(!b)return;e.preventDefault();e.stopPropagation();SF.lang=b.dataset.sfl;applyFilter(b.closest('.kq-body'))},true);
D.addEventListener('input',e=>{const i=e.target.closest&&e.target.closest('[data-sfq]');if(!i)return;SF.q=i.value;applyFilter(i.closest('.kq-body'))},true);

/* ---------------------------------------------------------------- wire a freshly built player */
function init(p){
 if(p.dataset.kpl==='1')return;p.dataset.kpl='1';
 ensureInfo(p);place(p);measure();
 if(ro){try{ro.disconnect()}catch{}}
 const c=Q('#ctl',p);
 if('ResizeObserver' in window&&c){ro=new ResizeObserver(()=>{measure();anchor()});ro.observe(c)}
 const pop=Q('#kpop',p);
 if(pop)new MutationObserver(()=>requestAnimationFrame(anchor)).observe(pop,{attributes:true,attributeFilter:['class','data-k']});
 if(pop)new MutationObserver(()=>applyFilter()).observe(pop,{childList:true,subtree:true});
 SF.lang='';SF.q='';
 /* buttons the player or the watch party add later (next episode, party) */
 const krr=Q('.krr',p),top=Q('#top',p);
 if(krr)new MutationObserver(()=>{ensureInfo(p);measure()}).observe(krr,{childList:true});
 if(top)new MutationObserver(()=>place(p)).observe(top,{childList:true,subtree:true});
}
/* the watch together panel lives outside the player: keep it lined up with its button */
let kpObs=null;
function watchParty(){
 const k=Q('#kp');if(!k||kpObs)return;
 kpObs=new MutationObserver(()=>requestAnimationFrame(anchor));kpObs.observe(k,{attributes:true,attributeFilter:['class']});
}
function scan(){
 const p=pl();
 if(p){init(p);watchParty()}
 else{clearInterval(infoT);if(ro){try{ro.disconnect()}catch{}ro=null}R.style.removeProperty('--kpl-pr');R.style.removeProperty('--kpl-ao')}
}
const app=D.getElementById('app');
if(app)new MutationObserver(()=>requestAnimationFrame(scan)).observe(app,{childList:true});
if(D.body)new MutationObserver(()=>{if(!kpObs)watchParty()}).observe(D.body,{childList:true});
scan();
const re=()=>{const p=pl();if(!p)return;place(p);measure();anchor()};
addEventListener('resize',re);
D.addEventListener('fullscreenchange',()=>setTimeout(re,120));
try{DESK.addEventListener('change',re)}catch{try{DESK.addListener(re)}catch{}}
})();
