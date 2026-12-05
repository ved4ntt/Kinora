/* Kinora internet speed test (kspeedtest.js). Replaces the old 3-second, 2 MB guess.
   A real test in three parts, measured on Cloudflare's public speed servers (the same ones speed.cloudflare.com uses):
     1. ping and jitter   (8 tiny requests, the first one is thrown away because it carries the TLS handshake)
     2. download          (6 parallel streams for 8 seconds; the first 1.2 s of ramp-up is left out of the result)
     3. upload            (3 parallel uploads for 5 seconds)
   The download result feeds the source picker (KFit.setMbps), so sources that fit your line are chosen first.
   Settings > Data & device has the button; the Re-test button in the quality menu opens the same test.
   "Speedtest by Ookla" is offered as a link: Ookla's own app and CLI licence does not allow shipping their test inside another app. */
(()=>{
'use strict';
const D=document,Q=(s,r=D)=>r.querySelector(s);
const BASE='https://speed.cloudflare.com';
const DL_MS=8000,UL_MS=5000,RAMP=1200;
const med=a=>{const s=[...a].sort((x,y)=>x-y);return s.length?s[s.length>>1]:0};
const fmt=n=>n>=100?String(Math.round(n)):n>=10?n.toFixed(1):n.toFixed(2);
let running=false,ac=null,last=null;
try{last=JSON.parse(localStorage.getItem('kspdlast')||'null')}catch{}

/* ---------------------------------------------------------------- the three measurements */
async function ping(sig,on){
 const t=[];
 for(let i=0;i<8&&!sig.aborted;i++){
  const s=performance.now();
  try{await fetch(BASE+'/__down?bytes=0&r='+Math.random(),{cache:'no-store',signal:sig.signal})}catch{if(sig.aborted)break;continue}
  const d=performance.now()-s;if(i>0)t.push(d);on&&on(med(t));
 }
 if(!t.length)return{ping:0,jitter:0};
 let j=0;for(let i=1;i<t.length;i++)j+=Math.abs(t[i]-t[i-1]);
 return{ping:med(t),jitter:t.length>1?j/(t.length-1):0};
}
async function download(sig,on){
 const ac2=new AbortController(),end=performance.now()+DL_MS;
 let start=0,bytes=0;const samples=[];
 sig.signal.addEventListener('abort',()=>ac2.abort());
 const tick=setInterval(()=>{
  if(!start)return;const now=performance.now();samples.push([now,bytes]);
  const from=samples.find(x=>now-x[0]<1500)||samples[0];
  if(now-from[0]>200)on&&on((bytes-from[1])*8/(now-from[0])/1000);
 },200);
 const worker=async()=>{
  while(performance.now()<end&&!sig.aborted){
   try{
    const r=await fetch(BASE+'/__down?bytes=50000000&r='+Math.random(),{cache:'no-store',signal:ac2.signal});
    const rd=r.body.getReader();
    for(;;){
     const x=await rd.read();if(x.done)break;
     if(!start)start=performance.now();bytes+=x.value.length;
     if(performance.now()>=end){ac2.abort();break}
    }
   }catch{break}
  }
 };
 await Promise.all([0,1,2,3,4,5].map(worker));
 clearInterval(tick);
 const cut=samples.find(x=>x[0]>=start+RAMP),lastS=samples[samples.length-1];
 if(cut&&lastS&&lastS[0]-cut[0]>1500)return(lastS[1]-cut[1])*8/(lastS[0]-cut[0])/1000;
 return start?bytes*8/(performance.now()-start)/1000:0;
}
function upload(sig,on){
 return new Promise(resolve=>{
  const blob=new Blob([new Uint8Array(4*1024*1024)]),end=performance.now()+UL_MS,per=new Map();
  let start=0,done=0,total=0,samples=[];
  const sum=()=>{let b=0;per.forEach(v=>b+=v);return total+b};
  const tick=setInterval(()=>{
   if(!start)return;const now=performance.now(),b=sum();samples.push([now,b]);
   const from=samples.find(x=>now-x[0]<1500)||samples[0];
   if(now-from[0]>200)on&&on((b-from[1])*8/(now-from[0])/1000);
  },200);
  const finish=()=>{
   clearInterval(tick);
   const cut=samples.find(x=>x[0]>=start+RAMP),l=samples[samples.length-1];
   resolve(cut&&l&&l[0]-cut[0]>1200?(l[1]-cut[1])*8/(l[0]-cut[0])/1000:(start?sum()*8/(performance.now()-start)/1000:0));
  };
  const send=id=>{
   if(sig.aborted||performance.now()>=end){if(++done===3)finish();return}
   const x=new XMLHttpRequest();x.open('POST',BASE+'/__up?r='+Math.random());
   x.upload.onprogress=e=>{if(!start)start=performance.now();per.set(id,e.loaded)};
   x.onloadend=()=>{total+=per.get(id)||0;per.delete(id);send(id)};
   sig.signal.addEventListener('abort',()=>{try{x.abort()}catch{}});
   x.send(blob);
  };
  [0,1,2].forEach(send);
 });
}

/* ---------------------------------------------------------------- the window */
const ARC=2*Math.PI*54;
function html(){
 return '<div class="kspd-bd" data-kspd="close"></div><div class="kspd-c" role="dialog" aria-modal="true" aria-labelledby="kspd-t">'+
  '<div class="kspd-h"><h3 id="kspd-t">Internet speed</h3><button type="button" class="kspd-x" data-kspd="close" aria-label="Close"><svg viewBox="0 0 24 24"><path d="M6 6l12 12M18 6L6 18"/></svg></button></div>'+
  '<div class="kspd-g"><svg viewBox="0 0 120 120" aria-hidden="true"><circle class="t" cx="60" cy="60" r="54"/><circle class="a" cx="60" cy="60" r="54" stroke-dasharray="'+ARC+'" stroke-dashoffset="'+ARC+'"/></svg><div class="kspd-v"><b id="kspd-n">0</b><small id="kspd-u">Mbps</small></div></div>'+
  '<p class="kspd-p" id="kspd-ph">Ready</p>'+
  '<div class="kspd-r"><div><small>Download</small><b id="kspd-d">–</b></div><div><small>Upload</small><b id="kspd-ul">–</b></div><div><small>Ping</small><b id="kspd-pg">–</b></div><div><small>Jitter</small><b id="kspd-j">–</b></div></div>'+
  '<div class="kspd-a"><button type="button" class="btn" data-kspd="ookla">Speedtest by Ookla</button><button type="button" class="btn p" id="kspd-go" data-kspd="go">Start</button></div>'+
  '<small class="kspd-f">Measured against Cloudflare\u2019s speed servers. Ookla\u2019s test opens in your browser.</small></div>';
}
function gauge(v,max){
 const n=Q('#kspd-n');if(!n)return;
 n.textContent=fmt(v);
 const a=Q('#kspd .a');if(a)a.style.strokeDashoffset=String(ARC*(1-Math.min(1,Math.log10(1+v)/Math.log10(1+(max||1000)))));
}
function set(id,t){const e=Q('#'+id);if(e)e.textContent=t}
async function run(){
 if(running)return;running=true;
 const go=Q('#kspd-go');if(go){go.textContent='Stop';go.dataset.kspd='stop'}
 ['kspd-d','kspd-ul','kspd-pg','kspd-j'].forEach(i=>set(i,'–'));
 ac=new AbortController();const sig={signal:ac.signal,get aborted(){return ac.signal.aborted}};
 const res={};
 try{
  set('kspd-ph','Checking ping\u2026');set('kspd-u','ms');gauge(0);
  const p=await ping(sig,m=>{set('kspd-n',String(Math.round(m)))});
  res.ping=p.ping;res.jitter=p.jitter;set('kspd-pg',Math.round(p.ping)+' ms');set('kspd-j',Math.round(p.jitter)+' ms');
  if(sig.aborted)throw 0;
  set('kspd-ph','Testing download\u2026');set('kspd-u','Mbps');gauge(0);
  res.down=await download(sig,v=>gauge(v));gauge(res.down);set('kspd-d',fmt(res.down)+' Mbps');
  if(sig.aborted)throw 0;
  set('kspd-ph','Testing upload\u2026');gauge(0);
  res.up=await upload(sig,v=>gauge(v));gauge(res.up);set('kspd-ul',fmt(res.up)+' Mbps');
  set('kspd-ph','Done');gauge(res.down);
  if(res.down>0){
   try{window.KFit&&KFit.setMbps&&KFit.setMbps(res.down)}catch{}
   last={...res,t:Date.now()};try{localStorage.setItem('kspdlast',JSON.stringify(last))}catch{}
   paintCard();
  }
 }catch{set('kspd-ph',ac.signal.aborted?'Stopped':'The test could not finish. Check your connection and try again.')}
 running=false;
 const g=Q('#kspd-go');if(g){g.textContent='Test again';g.dataset.kspd='go'}
}
function open(){
 if(Q('#kspd'))return;
 const m=D.createElement('div');m.id='kspd';m.innerHTML=html();D.body.append(m);requestAnimationFrame(()=>m.classList.add('on'));
 if(last){set('kspd-d',fmt(last.down)+' Mbps');set('kspd-ul',fmt(last.up)+' Mbps');set('kspd-pg',Math.round(last.ping)+' ms');set('kspd-j',Math.round(last.jitter)+' ms');set('kspd-ph','Last test '+ago(last.t));gauge(last.down)}
}
function close(){
 if(ac)ac.abort();running=false;
 const m=Q('#kspd');if(m){m.classList.remove('on');setTimeout(()=>m.remove(),260)}
}
const ago=t=>{const m=Math.round((Date.now()-t)/6e4);return m<1?'just now':m<60?m+' min ago':m<1440?Math.round(m/60)+' h ago':Math.round(m/1440)+' d ago'};
D.addEventListener('click',e=>{
 const b=e.target.closest&&e.target.closest('[data-kspd]');
 if(b){
  const a=b.dataset.kspd;
  if(a==='open')open();else if(a==='close')close();else if(a==='go')run();else if(a==='stop'){if(ac)ac.abort()}
  else if(a==='ookla'){try{open_('https://www.speedtest.net/')}catch{window.open('https://www.speedtest.net/','_blank')}}
  return;
 }
 /* the Re-test button in the quality menu runs the same test */
 const r=e.target.closest&&e.target.closest('[data-retest]');
 if(r){e.preventDefault();e.stopPropagation();open();setTimeout(run,300)}
},true);
D.addEventListener('keydown',e=>{if(e.key==='Escape'&&Q('#kspd')){e.stopPropagation();close()}},true);

/* ---------------------------------------------------------------- Settings > Data & device */
function paintCard(){
 const c=Q('#kspd-card');if(!c)return;
 c.innerHTML=cardInner();
}
function cardInner(){
 const l=last;
 return '<div class="k6o"><span><b>'+(l?fmt(l.down)+' Mbps down \u00b7 '+fmt(l.up)+' Mbps up':'Not tested yet')+'</b><small>'+(l?Math.round(l.ping)+' ms ping \u00b7 tested '+ago(l.t):'A real test: ping, download and upload. The source picker uses the result.')+'</small></span><button type="button" class="btn p" data-kspd="open">'+(l?'Test again':'Run speed test')+'</button></div>';
}
function wrap(){
 const K=window.K6;if(!K||!K.PAGES||!K.PAGES.data||K.PAGES.data.__ks)return;
 const o=K.PAGES.data;
 K.PAGES.data=function(){
  const r=o.apply(this,arguments);
  try{const root=Q('.k6'),h1=root&&Q('h1',root);if(h1&&!Q('#kspd-card',root))h1.insertAdjacentHTML('afterend','<h4 class="k6h">Internet speed</h4><div class="k6c" id="kspd-card">'+cardInner()+'</div>')}catch{}
  return r;
 };
 K.PAGES.data.__ks=1;
}
wrap();
window.KSpeedTest={open,run,last:()=>last};
})();
