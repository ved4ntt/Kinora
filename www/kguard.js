/* Kinora Web Guard: blocks right-click context menus and exits the site if Developer Tools is opened. */
(()=>{
'use strict';
const UA=navigator.userAgent||'';
const APP=/Electron/.test(UA)||!!window.KinoraNative||!!window.KinoraDevice||!!(window.Capacitor&&Capacitor.isNativePlatform&&Capacitor.isNativePlatform());
if(APP)return;

let exited=false;
function exitSite(){
 if(exited)return;
 exited=true;
 try{document.querySelectorAll('video,audio').forEach(m=>{try{m.pause();m.removeAttribute('src');m.load()}catch{}})}catch{}
 try{document.querySelectorAll('iframe').forEach(f=>{try{f.src='about:blank';f.remove()}catch{}})}catch{}
 try{document.documentElement.innerHTML=''}catch{}
 try{window.open('','_self');window.close()}catch{}
 try{location.replace('about:blank')}catch{try{location.href='about:blank'}catch{}}
}

/* 1. Block right-click / context menu globally */
const stopCtx=e=>{e.preventDefault();e.stopImmediatePropagation();return false};
window.addEventListener('contextmenu',stopCtx,true);
document.addEventListener('contextmenu',stopCtx,true);
document.oncontextmenu=()=>false;
window.addEventListener('auxclick',e=>{if(e.button===2){e.preventDefault();e.stopImmediatePropagation()}},true);

/* 2. Block DevTools & view-source keyboard shortcuts */
window.addEventListener('keydown',e=>{
 const k=String(e.key||'').toLowerCase(),c=e.ctrlKey,s=e.shiftKey,m=e.metaKey,a=e.altKey;
 const isDev=e.keyCode===123||k==='f12'||(c&&s&&(k==='i'||k==='j'||k==='c'||k==='k'||k==='e'))||(m&&a&&(k==='i'||k==='j'||k==='c'||k==='u'))||((c||m)&&(k==='u'||k==='s'));
 if(isDev){e.preventDefault();e.stopImmediatePropagation();return false}
},true);

/* 3. Continuous Developer Tools detection */
const coarse=(()=>{try{return matchMedia('(pointer:coarse)').matches}catch{return false}})();
let lastOW=window.outerWidth||0,lastOH=window.outerHeight||0,lastIW=window.innerWidth||0,lastIH=window.innerHeight||0,lastDPR=window.devicePixelRatio||1;

function checkDockedDelta(){
 if(coarse)return;
 const ow=window.outerWidth||0,oh=window.outerHeight||0,iw=window.innerWidth||0,ih=window.innerHeight||0,dpr=window.devicePixelRatio||1;
 if(ow>0&&iw>0){
  const sameWin=Math.abs(ow-lastOW)<=4&&Math.abs(oh-lastOH)<=4&&Math.abs(dpr-lastDPR)<0.01;
  if(sameWin&&((lastIW-iw)>=180||(lastIH-ih)>=180)){exitSite();return}
 }
 lastOW=ow;lastOH=oh;lastIW=iw;lastIH=ih;lastDPR=dpr;
}

function checkConsoleProbe(){
 let hits=0;
 try{
  const err=new Error('');
  Object.defineProperty(err,'stack',{configurable:true,get(){hits++;return''}});
  const rx=/./;
  rx.toString=()=>{hits++;return''};
  console.debug(err,rx);
 }catch{}
 if(hits>0)exitSite();
}

function checkDebuggerTiming(){
 try{
  const t0=performance.now();
  Function('debugger')();
  if(performance.now()-t0>120)exitSite();
 }catch{}
}

function runChecks(){
 if(exited)return;
 checkDockedDelta();
 if(exited)return;
 checkConsoleProbe();
 if(exited)return;
 checkDebuggerTiming();
}

window.addEventListener('resize',checkDockedDelta,true);
setTimeout(runChecks,350);
setInterval(runChecks,1200);
})();