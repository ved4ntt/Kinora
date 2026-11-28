/* Kinora app feel: no flash, no jump, real motion.
   What used to happen on every tab change or settings page:
     1. the page was swapped for a loading skeleton at once (a flash), 2. the scroll position was thrown to the top while the OLD page was still showing,
     3. the new page faded in from nothing, even when it was only the same page being redrawn after you changed something.
   Now:
     - the page you are on stays until the next one is ready (dimmed, with a thin progress line); the skeleton only appears if it takes longer than about half a second;
     - the jump to the top happens in the same frame as the swap, so it is never seen;
     - a page you are already on that is redrawn keeps its place and does not fade again;
     - a new page slides in from the side you navigated to (settings sub pages), or rises in (tabs).
   Nothing in the existing code is edited: this listens for the swap on #app. If anything here fails, the app behaves exactly as before. */
(()=>{
'use strict';
const D=document,app=D.getElementById('app');
if(!app)return;
const desc=Object.getOwnPropertyDescriptor(Element.prototype,'innerHTML');
if(!desc||!desc.set||!desc.get)return;
const root=D.documentElement;
const calm=()=>{try{return matchMedia('(prefers-reduced-motion: reduce)').matches||D.body.classList.contains('reduce')}catch{return false}};
const isLoader=v=>{try{return typeof LD!=='undefined'&&v===LD}catch{return false}};

let navAt=0,dir='',loaded=false,wait=0,enterT=0,topWanted=false,commitAt=0,sameUntil=0,lastHash=location.hash;

/* ---- what counts as "going to another page" (the same signals kui.js uses) ---- */
const nav=(d)=>{navAt=Date.now();if(d)dir=d};
addEventListener('hashchange',()=>nav(),true);
addEventListener('popstate',()=>nav('back'),true);
D.addEventListener('click',e=>{
 const t=e.target&&e.target.closest&&e.target.closest('[data-go],[data-back],[data-nav],a[href^="#"]');
 if(!t)return;
 nav(t.dataset&&(t.dataset.go==='hub'||t.hasAttribute('data-back'))?'back':'fwd');
},true);

/* ---- scrolling: going to the top is done at the moment of the swap ---- */
const scrollNow=window.scrollTo;
const instant=y=>{try{scrollNow.call(window,{top:y,left:0,behavior:'instant'})}catch{scrollNow.call(window,0,y)}};
window.scrollTo=function(a,b){
 if(a===0&&b===0&&Date.now()<sameUntil)return;      /* the page you are on was just redrawn and already put back where you were */
 if(a===0&&b===0&&scrollY>0&&Date.now()-navAt<1600){
  if(Date.now()-commitAt<80){instant(0);return}   /* called right after the page was put in: do it now */
  topWanted=true;                                  /* called before it: wait for the new page */
  clearTimeout(wait);wait=setTimeout(()=>{if(topWanted){topWanted=false;instant(0)}},1500);
  return;
 }
 return scrollNow.apply(window,arguments);
};

/* ---- the page's identity: tells "another page" from "the same page, drawn again" ---- */
const sig=()=>{
 const c=app.firstElementChild;if(!c)return'';
 const h=c.querySelector('h1,h2');
 return String(c.className||'').split(/\s+/).filter(x=>x&&x!=='kin'&&x!=='k7').slice(0,2).join('.')+'|'+(h?h.textContent.trim().slice(0,50):'');
};

const busy=on=>{root.classList.toggle('kbusy',on);app.classList.toggle('kbusy',on)};
let pending=0;
function commit(v,loader){
 const before=sig(),y=scrollY;
 desc.set.call(app,v);
 commitAt=Date.now();
 if(loader){app.classList.remove('kenter','ksame');if(topWanted){topWanted=false;clearTimeout(wait);instant(0)}return}   /* the old page is gone, so start the skeleton at the top */
 const same=!!before&&before===sig()&&lastHash===location.hash;
 lastHash=location.hash;loaded=true;
 app.classList.toggle('ksame',same);
 if(topWanted||(!same&&Date.now()-navAt<1600)){topWanted=false;clearTimeout(wait);instant(0)}
 else if(same){sameUntil=Date.now()+120;if(y>0)instant(y)}   /* a redraw of the page you are on keeps your place */
 if(!same&&!calm()){
  app.dataset.dir=dir||'';
  app.classList.remove('kenter');void app.offsetWidth;app.classList.add('kenter');
  clearTimeout(enterT);enterT=setTimeout(()=>{app.classList.remove('kenter');delete app.dataset.dir},800);
 }
 dir='';
}
try{
 Object.defineProperty(app,'innerHTML',{configurable:true,enumerable:true,
  get(){return desc.get.call(app)},
  set(v){
   clearTimeout(pending);
   if(isLoader(v)&&loaded&&app.firstElementChild&&!app.querySelector(':scope > .ldw')){
    /* a slow page: keep the one on screen, show that something is happening, and show the skeleton only if it really takes a while */
    busy(true);
    pending=setTimeout(()=>{busy(false);commit(v,true)},650);
    return;
   }
   busy(false);
   commit(v,isLoader(v));
  }});
}catch{}

/* ---- the soft colour behind the glass: it gives the blur something to blur (the poster glow takes over on title pages) ---- */
if(!D.getElementById('kaur')){
 const a=D.createElement('div');a.id='kaur';a.setAttribute('aria-hidden','true');
 const amb=D.getElementById('amb');
 if(amb&&amb.parentNode)amb.parentNode.insertBefore(a,amb.nextSibling);else D.body.prepend(a);
}
if(!D.getElementById('kbar')){const b=D.createElement('div');b.id='kbar';b.setAttribute('aria-hidden','true');b.innerHTML='<i></i>';D.body.append(b)}
})();
