/* Kinora Final Polish Script
   - Staggers grid cards and home rows for smooth 60fps entrance motion
   - Smoothly reveals poster/episode images as they load
   - Tapping the active dock tab smoothly scrolls to the top like a native app
   - Prevents accidental multi-touch pinch zoom on the web app shell
   - Surfaces detected internet speed & quick re-test in Settings > Playback */
(()=>{
'use strict';
const D=document,Q=(s,r=D)=>r.querySelector(s),QA=(s,r=D)=>[...r.querySelectorAll(s)];

/* 1. Stagger indices + smooth image fade-in */
function polishDOM(){
 QA('.kh-row').forEach((el,i)=>{if(!el.style.getPropertyValue('--ri'))el.style.setProperty('--ri',i)});
 QA('.kg-grid .kh-c').forEach((el,i)=>{if(!el.style.getPropertyValue('--ci'))el.style.setProperty('--ci',i)});
 QA('.kh-i img').forEach(img=>{
  if(img.dataset.kp)return;img.dataset.kp='1';
  if(img.complete&&img.naturalWidth>0)img.classList.add('kl');
  else img.addEventListener('load',()=>img.classList.add('kl'),{once:true});
 });
}
const app=D.getElementById('app');
if(app){
 new MutationObserver(()=>requestAnimationFrame(polishDOM)).observe(app,{childList:true,subtree:true});
 polishDOM();
}

/* 2. Native app feel: tapping the active dock tab scrolls smoothly to the top */
D.addEventListener('click',e=>{
 const tab=e.target&&e.target.closest&&e.target.closest('#kdl2 .kdi.on, #kxm .kxm-i.on');
 if(!tab||window.scrollY<40)return;
 e.preventDefault();
 try{window.scrollTo({top:0,behavior:'smooth'})}catch{window.scrollTo(0,0)}
});

/* 3. Prevent accidental iOS/Safari pinch-zoom outside video */
D.addEventListener('gesturestart',e=>e.preventDefault(),{passive:false});

/* 4. Settings > Playback: show measured internet speed + Re-test button */
try{
 const P=window.K6&&K6.PAGES;
 if(P&&typeof P.play==='function'){
  const pp=P.play;
  P.play=function(){
   const r=pp.apply(this,arguments);
   try{
    const root=Q('.k7m')||Q('.k6');
    if(!root||Q('#kspd-card',root)||!window.KFit)return r;
    const m=KFit.mbps();
    const label=m>0?(Math.round(m*10)/10)+' Mbps':'Not measured yet';
    root.insertAdjacentHTML('beforeend',
     '<h4 class="k6h">Connection &amp; quality</h4>'+
     '<div class="k6c" id="kspd-card"><div class="k6o">'+
     '<span><b>Measured internet speed</b><small id="kspd-val">'+label+' \u00b7 Kinora picks the highest bitrate that keeps up with your line</small></span>'+
     '<button class="btn" id="kspd-btn" type="button">Test speed</button>'+
     '</div></div>');
    const btn=Q('#kspd-btn',root),val=Q('#kspd-val',root);
    if(btn)btn.onclick=async()=>{
     btn.disabled=true;btn.textContent='Testing\u2026';
     try{await KFit.retest()}catch{}
     const nm=KFit.mbps();
     if(val)val.textContent=(nm>0?(Math.round(nm*10)/10)+' Mbps':'Unavailable')+' \u00b7 Kinora picks the highest bitrate that keeps up with your line';
     btn.disabled=false;btn.textContent='Test speed';
    };
   }catch{}
   return r;
  };
 }
}catch{}
})();