/* Kinora updates: version check, optional auto-download (Windows), one-tap download (Android). Settings > App updates. */
(()=>{
const D=document,Q=s=>D.querySelector(s),REPO='ved4ntt/Kinora';
const W=window.kinoraWin&&window.kinoraWin.upd,CAP=window.Capacitor,AND=!!((CAP&&CAP.isNativePlatform&&CAP.isNativePlatform())||window.KinoraNative);
const KIND=W?'win':AND?'and':'web';
const S={s:KIND==='web'?'web':'idle',cur:'',v:'',notes:'',p:0,url:'',m:'',at:0};
let later=0,last='';
const cfg=()=>{try{return CFG()}catch{return{}}};
/* Windows downloads updates in the background by default (it installs when Kinora is closed); the switch in Settings still turns it off */
try{if(KIND==='win'&&cfg().updAuto===undefined&&typeof setCfg==='function')setCfg({updAuto:true})}catch{}
const num=v=>String(v).replace(/^v/,'').split('.').map(n=>parseInt(n)||0);
const newer=(a,b)=>{const x=num(a),y=num(b);for(let i=0;i<3;i++){if((x[i]||0)!==(y[i]||0))return(x[i]||0)>(y[i]||0)}return false};
const ago=t=>{const m=Math.round((Date.now()-t)/6e4);return m<1?'just now':m<60?m+' min ago':Math.round(m/60)+' h ago'};
/* Android: the release notes are not in GitHub's redirect, so they are fetched separately (best effort) */
function notesFor(tag){
 fetch('https://api.github.com/repos/'+REPO+'/releases/tags/'+encodeURIComponent(tag)).then(r=>r.ok?r.json():null).then(j=>{if(j&&j.body&&S.v===String(tag).replace(/^v/,'')){S.notes=j.body;render()}}).catch(()=>{});
}
const CV='<svg class="cv" viewBox="0 0 24 24"><path d="M9 5l7 7-7 7"/></svg>';
const opt=(t,s,c)=>'<div class="k6o"><span><b>'+t+'</b><small>'+s+'</small></span>'+c+'</div>';
const tg=(k,on)=>'<button class="k6t'+(on?' on':'')+'" data-tg="'+k+'" role="switch" aria-checked="'+on+'" aria-label="toggle"></button>';

(async()=>{try{
 S.cur=W?await W.version():AND?await (async()=>{
  /* the installed version comes straight from the Android package (the same number as the GitHub release), the Capacitor plugin is only a fallback */
  try{const v=window.KinoraNative&&KinoraNative.version&&KinoraNative.version();if(v)return String(v)}catch{}
  try{if(CAP&&CAP.Plugins&&CAP.Plugins.App)return(await CAP.Plugins.App.getInfo()).version||''}catch{}
  return'';
 })():'';
}catch{}render()})();

/* ---- checking, downloading, installing ---- */
function latestNative(){
 return new Promise(res=>{
  const N=window.KinoraNative;if(!(N&&N.latest&&N.result))return res(null);
  const id='u'+Date.now();let n=0;
  try{N.latest(id,REPO)}catch{return res(null)}
  const iv=setInterval(()=>{let r='';try{r=N.result(id)}catch{}
   if(r){clearInterval(iv);try{res(JSON.parse(r))}catch{res(null)}}else if(++n>110){clearInterval(iv);res(null)}},100);
 });
}
async function check(){
 if(KIND==='web'||S.s==='checking'||S.s==='downloading')return;
 S.s='checking';S.m='';later=0;render();
 try{
  if(W){await W.check();S.at=Date.now();return} /* Windows answers through events */
  /* Android first asks GitHub's own redirect (native, no API limit, no browser rules); the API is only the fallback */
  if(AND){
   const t=await latestNative();
   if(t&&t.tag){
    const tag=String(t.tag);
    if(S.cur&&newer(tag,S.cur)){
     Object.assign(S,{s:'available',v:tag.replace(/^v/,''),notes:'',url:'https://github.com/'+REPO+'/releases/download/'+tag+'/Kinora.apk'});
     notesFor(tag);
     if(cfg().updAuto===true)act();
    }else S.s='uptodate';
    S.at=Date.now();render();return;
   }
  }
  const r=await fetch('https://api.github.com/repos/'+REPO+'/releases?per_page=8');
  if(!r.ok)throw 0;
  const L=await r.json(),j=(Array.isArray(L)?L:[]).find(x=>!x.draft&&(x.assets||[]).some(y=>/\.apk$/i.test(y.name)))||{},a=(j.assets||[]).find(x=>/\.apk$/i.test(x.name));
  if(a&&S.cur&&newer(j.tag_name,S.cur)){
   Object.assign(S,{s:'available',v:String(j.tag_name).replace(/^v/,''),notes:j.body||'',url:a.browser_download_url});
   if(cfg().updAuto===true)act();
  }else S.s='uptodate';
 }catch{S.s='error';S.m='Could not reach the update server. Trying again in a minute.';if((S.retry=(S.retry||0)+1)<4)setTimeout(()=>{if(S.s==='error')check()},60000*S.retry)}
 S.at=Date.now();render();
}
/* Android: the app downloads the file itself (into its own storage, no system notification) and follows it; the same progress bar and popup as on Windows. The file is deleted by the app once the new version runs. */
let tk=0;
function track(){
 clearInterval(tk);
 tk=setInterval(()=>{
  let r=null;try{const N=window.KinoraNative;let s=N.dlStatusApp?N.dlStatusApp():'';if(!s||/"state":"none"/.test(s))s=N.dlStatus();r=JSON.parse(s)}catch{}
  if(!r)return;
  if(r.state==='running'){if(r.p!==S.p){S.p=r.p;render()}}
  else if(r.state==='ok'){clearInterval(tk);S.s='ready';S.p=100;render()}
  else if(r.state==='failed'){clearInterval(tk);S.s='error';S.m='The download failed. Try again.';render()}
 },700);
}
function act(){
 if(S.s==='available'){
  if(W){S.s='downloading';S.p=0;render();W.download()}
  else{
   /* Android: the file downloads in the background with a notification; when it is done the installer opens by itself */
   let ok=false;try{const N=window.KinoraNative;ok=!!(N&&((N.downloadApp&&N.downloadApp(S.url,'Kinora-'+S.v+'.apk'))||(N.download&&N.download(S.url,'Kinora-'+S.v+'.apk'))))}catch{}
   if(ok){S.s='downloading';S.p=0;S.m='';render();track()}
   else{try{if(CAP&&CAP.Plugins&&CAP.Plugins.Browser)CAP.Plugins.Browser.open({url:S.url});else window.open(S.url,'_blank')}catch{window.open(S.url,'_blank')}}
  }
 }else if(S.s==='ready'&&W)W.install();
 else if(S.s==='ready'&&AND){
  /* Android asks once for "install unknown apps": say so before the installer fails silently */
  let can=true;try{can=KinoraNative.canInstall?!!KinoraNative.canInstall():true}catch{}
  if(!can){S.m='Allow Kinora to install updates in the settings screen that just opened, then come back and tap Install.';render();try{KinoraNative.allowInstall()}catch{}return}
  let ok=false;try{ok=!!((KinoraNative.installApp&&KinoraNative.installApp())||KinoraNative.installUpdate())}catch{}if(!ok)check();
 }
 else check();
}
if(W)W.on(e=>{
 S.s=e.s;S.m=e.m||'';S.at=Date.now();
 if(e.v)S.v=e.v;if(e.notes)S.notes=e.notes;if(e.p!=null)S.p=e.p;
 if(e.s==='available'&&cfg().updAuto===true)act();
 render();
});

/* ---- settings page ---- */
const title=()=>({web:'You are on the newest version',idle:'Not checked yet',checking:'Checking for updates…',uptodate:'Kinora is up to date',available:'Version '+S.v+' is available',downloading:'Downloading version '+S.v+'… '+S.p+'%',ready:'Version '+S.v+' is ready to install',bg:'Downloading version '+S.v+' in the background',error:S.m||'Could not check for updates'})[S.s];
function card(){
 const b=S.s==='available'?(W?'Download update':'Get update'):S.s==='ready'?(W?'Restart to update':'Install now'):'Check for updates',dis=S.s==='checking'||S.s==='downloading'||S.s==='bg';
 return opt(h(title()),KIND==='web'?'Kinora on the web':((S.s==='downloading'||S.s==='ready')&&S.m)?h(S.m):'Kinora '+h(S.cur||'')+' · '+(S.at?'checked '+ago(S.at):'not checked yet'),KIND==='web'?'':'<button class="btn p" data-upd="act"'+(dis?' disabled':'')+'>'+b+'</button>')+
  (S.s==='downloading'?'<div style="height:4px;border-radius:9px;background:rgba(255,255,255,.12);overflow:hidden;margin:6px 4px"><i style="display:block;height:100%;width:'+S.p+'%;background:#f1efea;transition:width .3s"></i></div>':'');
}
function page(){
 const c=cfg(),n=S.notes.replace(/<[^>]+>/g,'').replace(/[#*`]/g,'').trim().slice(0,700);
 D.getElementById('app').innerHTML='<div class="page k6"><button class="k6bk" data-go="hub"><svg viewBox="0 0 24 24" style="width:18px;height:18px"><path d="M15 5l-7 7 7 7"/></svg>Settings</button><h1>App updates</h1>'+
  '<h4 class="k6h">Version</h4><div class="k6c" id="kupd-card">'+card()+'</div>'+
  (KIND==='web'?'':'<h4 class="k6h">Automatic</h4><div class="k6c">'+
   opt('Check for updates automatically','Looks for a new version when Kinora opens and every few hours',tg('updCheck',c.updCheck!==false))+
   opt('Download updates automatically',KIND==='win'?'Downloads in the background and installs when you close Kinora':'Starts the download as soon as a new version is found',tg('updAuto',c.updAuto===true))+'</div>')+
  (n&&/available|ready|downloading/.test(S.s)?'<h4 class="k6h">What\u2019s new</h4><div class="k6c"><div class="k8n" style="white-space:pre-wrap">'+h(n)+'</div></div>':'')+'</div>';
 scrollTo(0,0);
}
if(window.K6){
 K6.PAGES.updates=page;
 const hub=K6.PAGES.hub;
 K6.PAGES.hub=()=>{hub();const g=D.querySelectorAll('.k6c'),l=g[g.length-1];
  if(l)l.insertAdjacentHTML('afterbegin','<button class="k6r" data-go="updates"><i><svg viewBox="0 0 24 24"><path d="M12 4v11M7 11l5 5 5-5M5 20h14"/></svg></i><span><b>App updates</b><small>'+(S.s==='available'?'Version '+h(S.v)+' is available':KIND==='web'?'Always the newest version':'Version '+h(S.cur||'')+' \u00b7 check for updates')+'</small></span>'+CV+'</button>')};
}

/* ---- small "update available" pill ---- */
const st=D.createElement('style');
st.textContent='#kupdp{position:fixed;left:0;right:0;margin:auto;width:max-content;max-width:92vw;bottom:calc(92px + env(safe-area-inset-bottom,0px));z-index:350;display:flex;align-items:center;gap:10px;padding:8px 8px 8px 18px;border-radius:99px;background:rgba(14,16,22,.82);-webkit-backdrop-filter:blur(26px) saturate(160%);backdrop-filter:blur(26px) saturate(160%);border:1px solid rgba(255,255,255,.12);box-shadow:0 18px 50px rgba(0,0,0,.5);font:600 13.5px Manrope,sans-serif;color:#f1efea;white-space:nowrap}#kupdp button{height:34px;padding:0 16px;border:0;border-radius:99px;background:#f1efea;color:#0a0b0e;font:inherit;cursor:pointer}#kupdp button[data-upd=later]{width:34px;padding:0;background:rgba(255,255,255,.1);color:inherit}';
D.head.append(st);
function pill(){
 let p=Q('#kupdp');
 const on=/available|ready|downloading/.test(S.s)&&!later&&!Q('#pl')&&(location.hash===''||location.hash==='#'||location.hash==='#/');
 if(!on){if(p)p.remove();return}
 if(!p){p=D.createElement('div');p.id='kupdp';D.body.append(p)}
 p.innerHTML=S.s==='downloading'?'<span>Downloading update\u2026 '+S.p+'%</span><span style="display:block;width:90px;height:4px;border-radius:9px;background:rgba(255,255,255,.14);overflow:hidden"><i style="display:block;height:100%;width:'+S.p+'%;background:#f1efea;transition:width .3s"></i></span><span style="width:8px"></span>':'<span>'+(S.s==='ready'?'Update ready':'Kinora '+h(S.v)+' is available')+'</span><button data-upd="act">'+(S.s==='ready'?(W?'Restart':'Install'):'Update')+'</button><button data-upd="later" aria-label="Later">\u00d7</button>';
}
/* ---- update popup: what is new, and download / install, all inside the app ---- */
let mo=false,seen='';try{seen=LS.get('updSeen','')}catch{}
const inl=s=>h(s).replace(/\*\*([^*]+)\*\*/g,'<b>$1</b>').replace(/`([^`]+)`/g,'<code>$1</code>');
/* release notes arrive as markdown (Android, GitHub) or as HTML (Windows): both become a short, safe list */
const md=t=>{
 t=String(t||'').replace(/<li[^>]*>/gi,'\n- ').replace(/<\/(p|div|h\d|ul|ol)>/gi,'\n').replace(/<br\s*\/?>/gi,'\n').replace(/<[^>]+>/g,'').replace(/&amp;/g,'&').replace(/&lt;/g,'<').replace(/&gt;/g,'>').replace(/&quot;/g,'"').replace(/&#39;/g,"'");
 let out='',open=false;
 for(const raw of t.split(/\r?\n/)){
  const l=raw.trim();if(!l||/^this is a beta release/i.test(l))continue;
  if(/^[-*\u2022]\s+/.test(l)){if(!open){out+='<ul>';open=true}out+='<li>'+inl(l.replace(/^[-*\u2022]\s+/,''))+'</li>';continue}
  if(open){out+='</ul>';open=false}
  out+=/^#{1,4}\s+/.test(l)?'<h5>'+inl(l.replace(/^#{1,4}\s+/,''))+'</h5>':'<p>'+inl(l)+'</p>';
 }
 return out+(open?'</ul>':'');
};
function modal(){
 let m=Q('#kupdm');
 const live=/available|downloading|ready/.test(S.s);
 const want=live&&!later&&!Q('#pl')&&(mo||((S.s==='available'||S.s==='ready')&&seen!==S.v+':'+S.s));
 if(!want){if(m){m.classList.remove('on');setTimeout(()=>{if(m&&!m.classList.contains('on'))m.remove()},320)}return}
 const key=S.s+'|'+S.v+'|'+S.notes.length;
 if(!m){m=D.createElement('div');m.id='kupdm';m.setAttribute('role','dialog');m.setAttribute('aria-modal','true');m.setAttribute('aria-labelledby','kupdm-t');D.body.append(m);requestAnimationFrame(()=>m.classList.add('on'))}
 if(m.dataset.k!==key){
  m.dataset.k=key;
  const btn=S.s==='available'?(W?'Download update':'Get update'):S.s==='ready'?(W?'Restart to update':'Install now'):'Downloading\u2026';
  m.innerHTML='<div class="kupdm-bd" data-upd="later"></div><div class="kupdm-c"><div class="kupdm-h"><span class="kupdm-i"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 4v11M7 11l5 5 5-5M5 20h14"/></svg></span><div><h3 id="kupdm-t">'+(S.s==='ready'?'Version '+h(S.v)+' is ready':'Kinora '+h(S.v)+' is available')+'</h3><small>You have '+h(S.cur||'this build')+'</small></div></div>'+
   '<div class="kupdm-n">'+(md(S.notes)||'<p>Fixes and improvements.</p>')+'</div>'+
   (S.s==='downloading'?'<div class="kupdm-p"><i style="width:'+S.p+'%"></i></div><small class="kupdm-m">'+h(S.m||('Downloading\u2026 '+S.p+'%'))+'</small>':(S.m?'<small class="kupdm-m">'+h(S.m)+'</small>':''))+
   '<div class="kupdm-a"><button type="button" class="btn" data-upd="later">'+(S.s==='downloading'?'Hide':'Later')+'</button><button type="button" class="btn p" data-upd="act"'+(S.s==='downloading'?' disabled':'')+'>'+btn+'</button></div></div>';
 }else{
  const i=Q('.kupdm-p i',m),t=Q('.kupdm-m',m);if(i)i.style.width=S.p+'%';if(t)t.textContent=S.m||('Downloading\u2026 '+S.p+'%');
 }
}
function render(){
 const c=Q('#kupd-card');
 if(c){if(last!==S.s){const y=scrollY;page();scrollTo(0,y)}else c.innerHTML=card()}
 last=S.s;pill();modal();
}
D.addEventListener('click',e=>{const b=e.target.closest('[data-upd]');if(!b)return;if(b.dataset.upd==='later'){if(S.s!=='downloading'){later=1;seen=S.v+':'+S.s;try{LS.set('updSeen',seen)}catch{}}mo=false;pill();modal()}else{if(S.s==='available')mo=true;act();modal()}});
addEventListener('hashchange',pill);

/* ---- automatic checks ---- */
const auto=()=>{if(KIND!=='web'&&cfg().updCheck!==false)check()};
setTimeout(auto,7000);setInterval(auto,6*36e5);
/* coming back to the app after a while (phones keep it asleep for hours): look again, at most once an hour */
D.addEventListener('visibilitychange',()=>{if(D.visibilityState==='visible'&&Date.now()-(S.at||0)>36e5)auto()});
})();
