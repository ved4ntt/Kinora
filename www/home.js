/* Kinora Home: one clean screen that replaces the old stacked banner, hover and resume patches.
   Uses the app's data layer (cats, call, LS, M) and its own kh- classes, so the old patches cannot touch it. */
(()=>{
const D=document,A=()=>D.getElementById('app');
const mins=s=>{const m=Math.max(1,Math.round(s/60));return m>=60?Math.floor(m/60)+'h '+(m%60)+'m':m+'m'};
const yr=m=>String(m.releaseInfo||m.year||'');
const STAR='<svg class="ks-i" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 2.6l2.75 5.78 6.35.82-4.67 4.36 1.2 6.3L12 16.78 6.37 19.86l1.2-6.3L2.9 9.2l6.35-.82z"/></svg>';
window.KSTAR=STAR;

const tile=m=>{
 if(CFG().hideAdult&&adult(m))return'';
 M[m.type+'|'+m.id]=m;
 return'<a class="kh-c" data-k="'+h(m.type+'|'+m.id)+'" href="'+dt(m)+'"><div class="kh-i"><img loading="lazy" decoding="async" src="'+h(poster(m))+'" alt="">'+(m.imdbRating?'<em class="kh-r">'+STAR+h(m.imdbRating)+'</em>':'')+'<div class="kh-pk">'+h((m.genres||[]).slice(0,2).join(' \u00b7 ')||yr(m))+'</div></div><span>'+h(m.name)+'</span><small>'+h(yr(m))+'</small></a>';
};

const cont=()=>{
 /* one card per title: the newest unfinished episode (a finished episode must not sit beside the next one) */
 const ew=LS.get('ew',{}),seen=new Set();
 const l=Object.values(LS.get('prog',{})).filter(p=>p&&p.id&&p.name&&(!p.d||(p.t>=20&&p.t/p.d<.92))&&!(p.vid&&ew[p.vid])).sort((a,b)=>b.at-a.at).filter(p=>{const k=p.type+'|'+p.id;if(seen.has(k))return false;seen.add(k);return true}).slice(0,14);
 if(!l.length)return'';
 return'<section class="kh-row"><h2>Continue watching</h2><div class="kh-sc">'+l.map(p=>{
  const f=p.d?Math.min(100,100*p.t/p.d):0;
  try{const k=p.type+'|'+p.id;M[k]=M[k]||{type:p.type,id:p.id,name:p.name,poster:poster(p)}}catch{}
  return'<a class="kh-c" data-cw="1" data-k="'+h(p.type+'|'+p.id)+'" href="#/title/'+p.type+'/'+encodeURIComponent(p.id)+'"><div class="kh-i"><img loading="lazy" src="'+h(poster(p))+'" alt="">'+(p.d?'<em class="kh-r">'+mins(p.d-p.t)+' left</em>':'')+'<div class="kh-b"><i style="width:'+f+'%"></i></div></div><span>'+h(p.name)+'</span></a>';
 }).join('')+'</div></section>';
};

function hero(it){
 const short=s=>{s=String(s||'').replace(/\s+/g,' ').trim();if(s.length<=115)return s;return s.slice(0,115).replace(/\s+\S*$/,'')+'\u2026'};
 const el=D.getElementById('kh-hero');if(!el)return;
 if(!it.length){el.remove();const k=Q1('.kh');if(k)k.classList.add('nohero');return}
 el.innerHTML='';
 const bgs=it.map(m=>{const b=D.createElement('div');b.className='kh-bg';b.style.backgroundImage='url('+JSON.stringify(m.background)+')';el.append(b);return b});
 const inn=D.createElement('div');inn.className='kh-in';el.append(inn);
 const dw=D.createElement('div');dw.className='kh-dots';el.append(dw);
 const dots=it.map((_,k)=>{const d=D.createElement('i');d.onclick=()=>{show(k);start()};dw.append(d);return d});
 let i=0,t;
 function show(k){
  i=(k+it.length)%it.length;const m=it[i];try{setAmb(m.background)}catch{}
  bgs.forEach((b,j)=>b.classList.toggle('on',j===i));dots.forEach((d,j)=>d.classList.toggle('on',j===i));
  inn.innerHTML=(window.KLogo?KLogo(m):'<h1 class="kh-h">'+h(m.name)+'</h1>')+
   '<div class="kh-meta">'+(m.imdbRating?'<b>'+STAR+h(m.imdbRating)+'</b>':'')+'<span>'+h(typeLabel(m.type))+'</span>'+(yr(m)?'<span>'+h(yr(m))+'</span>':'')+(m.genres||[]).slice(0,3).map(g=>'<span>'+h(g)+'</span>').join('')+'</div>'+
   '<p class="kh-d">'+h(short(m.description))+'</p><div class="kh-acts"><a class="kh-btn" href="'+dt(m)+'">'+ic('play')+'Play</a><a class="kh-btn kh-b2" href="'+dt(m)+'">More info</a><button type="button" class="kh-btn kh-b3" aria-label="My list"></button></div>';
  const lb=inn.querySelector('.kh-b3');
  if(lb){const sync=()=>{let on=false;try{on=!!inLib(m)}catch{}lb.classList.toggle('on',on);lb.innerHTML=on?'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M20 6 9 17l-5-5"/></svg>':'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M12 5v14M5 12h14"/></svg>'};sync();lb.onclick=e=>{e.preventDefault();e.stopPropagation();try{toggleLib(m)}catch{}sync()}}
  inn.classList.remove('kh-fade');void inn.offsetWidth;inn.classList.add('kh-fade');
  /* slides whose catalog entry has no title logo ask for it once and swap it in */
  if(!m.logo&&window.KLogoFetch)KLogoFetch(m).then(l=>{if(l&&it[i]===m&&inn.isConnected){const hh=inn.querySelector('.kh-h');if(hh&&!hh.classList.contains('kh-logo'))hh.outerHTML=KLogo(m)}}).catch(()=>{});
 }
 function start(){clearInterval(t);t=setInterval(()=>{if(!el.isConnected){clearInterval(t);return}show(i+1)},8000)}
 show(0);start();
 it.slice(0,4).forEach(m=>{const a=addons.find(x=>has(x,'meta',m.type,m.id));if(a)call(a,'meta',m.type,m.id).catch(()=>{});(new Image()).src=m.background});
}
const Q1=s=>D.querySelector(s);

window.KTile=tile;
V.home=async function(){
 const app=A();
 if(!addons.length)return app.innerHTML='<div class="msg">Could not load the default catalog. Check your connection and reload.</div>';
 const gr=x=>(x.c.extra||[]).some(e=>e.name==='genre'&&e.isRequired);
 const cs=cats().filter(x=>/^(movie|series)$/.test(x.c.type)&&x.c.showInHome!==false&&!gr(x)&&!(window.KSvcOf&&KSvcOf(x))).slice(0,40);
 const P=cs.map(({a,c})=>call(a,'catalog',c.type,c.id).then(r=>r.metas||[]).catch(()=>[]));
 app.innerHTML='<div class="kh"><section class="kh-hero" id="kh-hero"><div class="kh-sk"></div></section>'+(window.KSvcRow?KSvcRow():'')+cont()+
  cs.map((x,i)=>'<section class="kh-row" id="khr'+i+'"><h2>'+h((x.c.name||x.c.id)+' '+typeLabel(x.c.type).toLowerCase())+'<a class="kh-all" href="#/discover/'+x.c.type+'/'+Math.max(0,cats().filter(y=>y.c.type===x.c.type).findIndex(y=>y.c.id===x.c.id&&y.a===x.a))+'">See all</a></h2><div class="kh-sc">'+'<i class="kh-ph"></i>'.repeat(9)+'</div></section>').join('')+'</div>';
 P.forEach((p,i)=>p.then(m=>{const s=Q1('#khr'+i+' .kh-sc');if(!s)return;const t=m.slice(0,30).map(tile).join('');t?s.innerHTML=t:s.parentNode.remove()}));
 /* streaming rows: a poster row per service and type from the Streaming Catalogs add-on (Netflix, Prime Video, Disney+ ...), filled in as they scroll into view */
 try{
  const sr=window.KSvcCatRows?KSvcCatRows():[],wrap=Q1('.kh');
  if(sr.length&&wrap){
   sr.forEach((x,i)=>{
    const sec=document.createElement('section');sec.className='kh-row ksvr';sec.id='ksr'+i;
    sec.innerHTML='<h2>'+h(x.name+' '+(x.c.type==='series'?'series':'movies'))+'<a class="kh-all" href="#/streaming/'+x.key+'">See all</a></h2><div class="kh-sc">'+'<i class="kh-ph"></i>'.repeat(9)+'</div>';
    wrap.appendChild(sec);
   });
   const io=new IntersectionObserver(es=>es.forEach(e=>{
    if(!e.isIntersecting)return;io.unobserve(e.target);
    const x=sr[+e.target.id.slice(3)];if(!x)return;
    call(x.a,'catalog',x.c.type,x.c.id).then(r=>{
     const s=e.target.querySelector('.kh-sc'),t=(r.metas||[]).slice(0,30).map(m=>{m.type=m.type||x.c.type;return tile(m)}).join('');
     if(!s)return;if(t)s.innerHTML=t;else e.target.remove();
    }).catch(()=>e.target.remove());
   }),{rootMargin:'700px'});
   wrap.querySelectorAll('.ksvr').forEach(s=>io.observe(s));
  }
 }catch{}
 const [a=[],b=[]]=await Promise.all([P[0],P[1]]);
 const pool=[],A1=a.filter(m=>m.background).slice(0,24),B1=b.filter(m=>m.background).slice(0,24);
 for(let k=0;k<24;k++){if(A1[k])pool.push(A1[k]);if(B1[k])pool.push(B1[k])}
 const good=pool.filter(m=>+m.imdbRating>=7);
 hero((good.length>=4?good:pool).slice(0,8));
};
})();
