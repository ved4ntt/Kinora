/* Kinora details + banner polish (kdetail.js). Works with kdetail.css; title.js and home.js call KLogo().
   - KLogo(m): the movie or show's own title logo (the name in its official lettering) for banners, plain text when there is none
   - KLogoFetch(m): looks the logo up once for entries whose catalog row does not carry one
   - Seasons row: drag with the mouse, Enter or Space opens an episode card */
(()=>{
'use strict';
const D=document;
const esc=s=>String(s==null?'':s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));

window.KLogo=function(m){
 const n=esc(m&&m.name);
 if(m&&m.logo&&/^https?:/i.test(m.logo))return '<h1 class="kh-h kh-logo" aria-label="'+n+'"><img class="kt-logo" src="'+esc(m.logo)+'" alt="'+n+'" decoding="async"></h1>';
 return '<h1 class="kh-h">'+n+'</h1>';
};

const cache=new Map();
window.KLogoFetch=function(m){
 const k=(m&&m.type)+'|'+(m&&m.id);
 if(cache.has(k))return cache.get(k);
 const p=(async()=>{
  try{
   const a=addons.find(x=>has(x,'meta',m.type,m.id));if(!a)return'';
   const r=await call(a,'meta',m.type,m.id),l=r&&r.meta&&r.meta.logo;
   if(l&&/^https?:/i.test(l)){m.logo=l;return l}
  }catch{}
  return'';
 })();
 cache.set(k,p);return p;
};

/* a logo that fails to load falls back to the plain title */
D.addEventListener('error',e=>{
 const i=e.target;if(!i||i.tagName!=='IMG'||!i.classList.contains('kt-logo'))return;
 const hh=i.closest('.kh-logo');if(hh){hh.classList.remove('kh-logo');hh.textContent=i.alt}
},true);

/* episode cards are divs: make Enter and Space open them like buttons */
D.addEventListener('keydown',e=>{
 const t=e.target;
 if((e.key==='Enter'||e.key===' ')&&t&&t.classList&&t.classList.contains('kte')&&!e.target.closest('.kt-w:focus')){e.preventDefault();t.click()}
});

/* drag the seasons row with the mouse (touch and trackpads already scroll it) */
let drag=null;
const stop=e=>{e.stopPropagation();e.preventDefault()};
D.addEventListener('pointerdown',e=>{
 if(e.pointerType!=='mouse'||e.button!==0)return;
 const r=e.target.closest&&e.target.closest('#kt-el');if(!r)return;
 drag={r,x:e.clientX,s:r.scrollLeft,m:false};
});
D.addEventListener('pointermove',e=>{
 if(!drag)return;
 const dx=e.clientX-drag.x;
 if(!drag.m&&Math.abs(dx)>6){drag.m=true;drag.r.classList.add('drag')}
 if(drag.m)drag.r.scrollLeft=drag.s-dx;
});
const end=()=>{
 if(drag&&drag.m){const r=drag.r;D.addEventListener('click',stop,true);setTimeout(()=>{D.removeEventListener('click',stop,true);r.classList.remove('drag')},0)}
 drag=null;
};
D.addEventListener('pointerup',end);
D.addEventListener('pointercancel',end);
})();
