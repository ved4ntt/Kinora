/* Kinora liquid-glass dock.
   - A glass "lens" slides under the open tab like liquid: it overshoots a little, stretches while it moves fast, and bends the picture behind it at its two ends
     (a real refraction, drawn by an SVG displacement filter; where the browser cannot do that it is a clean frosted lens).
   - Hover (mouse): a soft highlight follows the pointer from tab to tab.
   - Hold and slide: press the dock and the lens lifts up under your finger or mouse; drag it along the tabs and let go to open the one it is over.
   - A plain tap or click works as before (it is the normal link/button underneath).
   Works for the desktop dock (#kdl2) and the phone dock (#kxm). The dock's own code is not touched: this only adds the lens and listens for the open tab changing. */
(()=>{
'use strict';
const D=document,NS='http://www.w3.org/2000/svg';
const calm=()=>{try{return matchMedia('(prefers-reduced-motion: reduce)').matches||D.body.classList.contains('reduce')}catch{return false}};
const REFRACT=(()=>{try{return /Chrome\/|Electron\//.test(navigator.userAgent)&&CSS.supports('backdrop-filter','url(#a)')}catch{return false}})();
const clamp=(v,a,b)=>Math.min(b,Math.max(a,v));
const wantRefract=()=>{try{return CFG().dockRefract!==false}catch{return true}};

/* ---------- the refraction filter: a displacement map of a rounded lens, strongest at the rim ---------- */
let defs=null,fid=0;
function ensureDefs(){
 if(defs&&defs.isConnected)return defs;
 defs=D.createElementNS(NS,'svg');defs.setAttribute('width','0');defs.setAttribute('height','0');defs.setAttribute('aria-hidden','true');
 defs.style.cssText='position:absolute;width:0;height:0;overflow:hidden;pointer-events:none';D.body.append(defs);return defs;
}
function mapURL(w,h,rad){
 const k=.5,sw=Math.max(16,Math.round(w*k)),sh=Math.max(12,Math.round(h*k));
 const c=D.createElement('canvas');c.width=sw;c.height=sh;
 const ctx=c.getContext('2d'),img=ctx.createImageData(sw,sh);
 const r=Math.min(rad*k,sw/2,sh/2),hx=sw/2-r,hy=sh/2-r,rim=Math.max(4,.4*sh);
 for(let j=0;j<sh;j++)for(let i=0;i<sw;i++){
  const px=i+.5-sw/2,py=j+.5-sh/2,dx=Math.abs(px)-hx,dy=Math.abs(py)-hy;
  const ox=Math.max(dx,0),oy=Math.max(dy,0),len=Math.hypot(ox,oy);
  const sdf=len+Math.min(Math.max(dx,dy),0)-r,d=-sdf;                  /* how far inside the edge */
  let nx,ny;
  if(len>0){nx=Math.sign(px)*ox/len;ny=Math.sign(py)*oy/len}
  else if(dx>dy){nx=Math.sign(px)||1;ny=0}else{nx=0;ny=Math.sign(py)||1}
  const m=Math.pow(Math.max(0,1-d/rim),2);                              /* nothing in the middle, bending towards the rim */
  const o=(i+j*sw)*4;
  img.data[o]=Math.round(128-nx*m*127);img.data[o+1]=Math.round(128-ny*m*127*.55);img.data[o+2]=128;img.data[o+3]=255;
 }
 ctx.putImageData(img,0,0);return c.toDataURL('image/png');
}
function makeFilter(url,scale){
 const f=D.createElementNS(NS,'filter'),id='klq-f'+(++fid);
 f.id=id;f.setAttribute('x','0');f.setAttribute('y','0');f.setAttribute('width','100%');f.setAttribute('height','100%');f.setAttribute('color-interpolation-filters','sRGB');
 f.innerHTML='<feImage href="'+url+'" preserveAspectRatio="none" result="m"/><feDisplacementMap in="SourceGraphic" in2="m" scale="'+scale+'" xChannelSelector="R" yChannelSelector="G"/>';
 ensureDefs().append(f);return f;
}

/* ---------- the lens ---------- */
class Lens{
 constructor(nav,sel,opt){
  this.nav=nav;this.sel=sel;this.opt=opt||{};
  this.el=null;
  this.hov=D.createElement('i');this.hov.className='klq-hov';this.hov.setAttribute('aria-hidden','true');
  nav.classList.add('klq');
  nav.prepend(this.hov);
  if(!this.opt.hoverOnly){
   this.el=D.createElement('i');this.el.className='klq-lens';this.el.setAttribute('aria-hidden','true');
   nav.prepend(this.el);
  }
  this.x=this.w=this.y=this.h=0;this.vx=this.vw=0;this.sc=1;this.vs=0;
  this.visible=false;this.held=false;this.drag=false;this.pressed=null;this.down=null;this.until=0;this.raf=0;this.last=0;
  this.mw=0;this.mh=0;this.mt=0;this.flt=null;
  this.bind();this.watch();this.kick(1200);
 }
 rect(it){
  const r=it.getBoundingClientRect(),n=this.nav.getBoundingClientRect();
  return{x:r.left-n.left-this.nav.clientLeft,y:r.top-n.top-this.nav.clientTop,w:r.width,h:r.height};
 }
 active(){return this.nav.querySelector(this.sel+'.on')}
 items(){return[...this.nav.querySelectorAll(this.sel)]}
 itemAt(cx){
  const L=this.items();let best=null,bd=1e9;
  for(const it of L){const r=it.getBoundingClientRect(),c=(r.left+r.right)/2,d=cx>=r.left&&cx<=r.right?0:Math.min(Math.abs(cx-r.left),Math.abs(cx-r.right));if(d<bd||(d===bd&&Math.abs(cx-c)<Math.abs(cx-(best.getBoundingClientRect().left+best.getBoundingClientRect().right)/2))){bd=d;best=it}}
  return best;
 }
 target(){
  if(this.drag&&this.dragT)return this.dragT;
  const it=this.pressed||this.active();
  return it?this.rect(it):null;
 }
 kick(ms){
  this.until=Math.max(this.until,performance.now()+(ms||900));
  if(!this.raf&&this.el)this.raf=requestAnimationFrame(t=>{this.last=t;this.tick(t)});
 }
 /* one frame of the spring: x and width chase the target, scale chases 1 (or 1.14 while held) */
 tick(t){
  this.raf=0;
  const dt=clamp((t-this.last)/1000,.001,.032);this.last=t;
  const tg=this.target(),shown=this.nav.getClientRects().length>0;
  if(!tg||!shown){
   if(this.visible){this.visible=false;this.el.classList.remove('on')}
   if(performance.now()<this.until)this.raf=requestAnimationFrame(t2=>this.tick(t2));
   return;
  }
  if(!this.visible){this.x=tg.x;this.w=tg.w;this.y=tg.y;this.h=tg.h;this.vx=this.vw=this.vs=0;this.sc=1;this.visible=true;this.el.classList.add('on')}
  const still=calm();
  const step=(p,v,to,k,c)=>{if(still)return[to,0];const a=-k*(p-to)-c*v;v+=a*dt;p+=v*dt;return[p,v]};
  [this.x,this.vx]=step(this.x,this.vx,tg.x,this.drag?900:430,this.drag?60:27);
  [this.w,this.vw]=step(this.w,this.vw,tg.w,380,29);
  this.y=tg.y;this.h=tg.h;
  [this.sc,this.vs]=step(this.sc,this.vs,this.held?1.13:1,320,21);
  this.paint();
  const moving=Math.abs(this.x-tg.x)>.25||Math.abs(this.w-tg.w)>.25||Math.abs(this.vx)>2||Math.abs(this.vw)>2||Math.abs(this.sc-(this.held?1.13:1))>.002||Math.abs(this.vs)>.02;
  if(moving||performance.now()<this.until||this.down||this.drag)this.raf=requestAnimationFrame(t2=>this.tick(t2));
  else{this.x=tg.x;this.w=tg.w;this.sc=this.held?1.13:1;this.paint(true)}
 }
 paint(final){
  const el=this.el,st=Math.min(.45,Math.abs(this.vx)/1500);          /* stretch a little while it travels */
  const W=this.w*(1+st*.55),H=this.h*(1-st*.14),cx=this.x+this.w/2;
  el.style.width=W.toFixed(1)+'px';el.style.height=H.toFixed(1)+'px';
  el.style.transform='translate3d('+(cx-W/2).toFixed(2)+'px,'+(this.y+(this.h-H)/2).toFixed(2)+'px,0) scale('+this.sc.toFixed(3)+')';
  /* Settings > Look & feel > Dock refraction can turn the bending off (it is the heaviest part for the graphics chip) */
  if(REFRACT&&wantRefract())this.refract(W,H,final);
  else if(this.flt){this.el.style.backdropFilter='';this.el.style.webkitBackdropFilter='';this.flt.remove();this.flt=null}
 }
 /* the displacement map follows the lens size (the rim stays the same thickness); throttled, and swapped in as a new filter so the browser really redraws it */
 refract(W,H,final){
  const now=performance.now();
  if(this.flt&&!final&&(Math.abs(W-this.mw)<5&&Math.abs(H-this.mh)<3||now-this.mt<110))return;
  if(this.flt&&Math.abs(W-this.mw)<1.5&&Math.abs(H-this.mh)<1.5)return;
  const rad=parseFloat(getComputedStyle(this.el).borderTopLeftRadius)||H/2;
  const f=makeFilter(mapURL(W,H,rad),Math.round(H*.7));
  const old=this.flt;this.flt=f;this.mw=W;this.mh=H;this.mt=now;
  const v='url(#'+f.id+') saturate(1.8) brightness(1.14)';
  this.el.style.backdropFilter=v;this.el.style.webkitBackdropFilter=v;
  if(old)setTimeout(()=>old.remove(),250);
 }
 /* ---- pointer: hover, press, hold and slide ---- */
 bind(){
  const nav=this.nav,sel=this.sel;
  const hover=it=>{
   const h=this.hov;
   if(!it||it===this.active()&&!this.opt.hoverOnly){h.classList.remove('on');return}
   const r=this.rect(it);h.style.width=r.w+'px';h.style.height=r.h+'px';h.style.transform='translate3d('+r.x+'px,'+r.y+'px,0)';
   if(!h.classList.contains('on')&&!h.dataset.p){h.style.transition='none';void h.offsetWidth;h.style.transition=''}
   h.dataset.p='1';h.classList.add('on');
  };
  nav.addEventListener('pointermove',e=>{
   const d=this.down;
   if(d){
    if(e.pointerId!==d.id)return;
    if(!d.drag&&Math.abs(e.clientX-d.x)>7){d.drag=true;this.drag=true;try{nav.setPointerCapture(e.pointerId)}catch{}this.hov.classList.remove('on')}
    if(d.drag)this.dragTo(e.clientX);
    return;
   }
   if(e.pointerType!=='mouse')return;
   const it=e.target.closest&&e.target.closest(sel);
   hover(it&&nav.contains(it)?it:null);
  });
  nav.addEventListener('pointerleave',e=>{if(!this.down){this.hov.classList.remove('on');this.hov.dataset.p=''}});
  nav.addEventListener('pointerdown',e=>{
   if(!this.el||e.button!==0)return;
   const it=e.target.closest&&e.target.closest(sel);if(!it||!nav.contains(it))return;
   this.down={x:e.clientX,id:e.pointerId,drag:false};
   this.pressed=it;this.held=true;this.el.classList.add('held');this.hov.classList.remove('on');this.kick(600);
  });
  const up=e=>{
   const d=this.down;if(!d||e.pointerId!==d.id)return;
   const was=d.drag,it=was?this.itemAt(nav.getBoundingClientRect().left+nav.clientLeft+this.x+this.w/2):null;
   this.down=null;this.pressed=null;this.held=false;this.drag=false;this.dragT=null;this.el.classList.remove('held');
   this.peek(null);
   try{nav.releasePointerCapture(e.pointerId)}catch{}
   if(was){
    if(it&&it!==this.active()&&e.type==='pointerup')it.click();      /* let go over another tab: open it */
    /* the browser also sends a click for this press and release: swallow it (after the one above, which must go through) */
    this.suppress=true;setTimeout(()=>{this.suppress=false},80);
   }
   this.kick(900);
  };
  nav.addEventListener('pointerup',up);nav.addEventListener('pointercancel',up);
  nav.addEventListener('click',e=>{if(this.suppress){e.preventDefault();e.stopPropagation()}},true);
 }
 dragTo(clientX){
  const nav=this.nav,nr=nav.getBoundingClientRect(),L=this.items();
  const it=this.itemAt(clientX);if(!it)return;
  const r=this.rect(it),first=this.rect(L[0]),last=this.rect(L[L.length-1]);
  const minX=first.x,maxX=last.x+last.w-r.w;
  this.dragT={x:clamp(clientX-nr.left-nav.clientLeft-r.w/2,minX,maxX),w:r.w,y:r.y,h:r.h};
  this.peek(this.itemAt(nr.left+nav.clientLeft+this.dragT.x+r.w/2));
  this.kick(600);
 }
 peek(it){this.items().forEach(x=>x.classList.toggle('klq-peek',x===it))}
 /* ---- follow the open tab ---- */
 watch(){
  const k=()=>this.kick(900);
  new MutationObserver(k).observe(this.nav,{attributes:true,subtree:true,attributeFilter:['class']});
  addEventListener('hashchange',k);addEventListener('resize',k);
  if(window.ResizeObserver)new ResizeObserver(k).observe(this.nav);
  if(D.fonts&&D.fonts.ready)D.fonts.ready.then(k).catch(()=>{});
 }
}

/* the docks are built by other scripts, at different moments: attach when they exist */
const DOCKS=[['#kdl2','.kdi',{}],['#kdr2','.kdi',{hoverOnly:true}],['#kxm','.kxm-i',{}]];
function attach(){
 DOCKS.forEach(([q,sel,opt])=>{
  const nav=D.querySelector(q);
  if(nav&&!nav.__klq){try{nav.__klq=new Lens(nav,sel,opt)}catch(e){}}
 });
}
attach();
new MutationObserver(attach).observe(D.body,{childList:true});
addEventListener('load',attach);
setTimeout(attach,600);
})();
