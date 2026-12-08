/* Kinora player popup: Subtitles, Audio and Quality.
   This file only builds the markup (and the live preview); kplay.js owns the state and the clicks, so every data-* attribute below is the one kplay.js already
   understands (data-tab, data-l, data-a, data-q, data-r, data-t, data-sz, data-col, data-bg, data-edge, data-font, data-bold, data-pos, data-dl, data-reset, data-d)
   plus three new ones: data-close, data-rng (sliders) and data-q="0" (Auto quality).
   The look is in kpop.css. Opus's v14.css is not touched: it keeps styling the popup's glass container; everything inside is new. */
(()=>{
'use strict';
const esc=s=>String(s==null?'':s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const svg=(p,w)=>'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="'+(w||1.8)+'" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'+p+'</svg>';
const IC={
 cc:svg('<rect x="3" y="5" width="18" height="14" rx="3"/><path d="M10 10.2a2.2 2.2 0 1 0 0 3.6M17 10.2a2.2 2.2 0 1 0 0 3.6"/>'),
 au:svg('<path d="M4 10v4h3.5L12 18V6L7.5 10z"/><path d="M15.5 9a4 4 0 0 1 0 6M18 6.5a8 8 0 0 1 0 11"/>'),
 hd:svg('<rect x="3" y="6" width="18" height="12" rx="3"/><path d="M7 10v4M11 10v4M7 12h4M14.5 10v4h1.4a2 2 0 0 0 0-4z"/>'),
 ck:svg('<path d="M5 12.5l4.5 4.5L19 7.5"/>',2.4),
 x:svg('<path d="M6 6l12 12M18 6L6 18"/>',2),
 play:svg('<path d="M8 5v14l11-7z" fill="currentColor"/>'),
 heart:svg('<path d="M12 20s-7-4.4-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.6-7 10-7 10z"/>'),
 off:svg('<circle cx="12" cy="12" r="8.5"/><path d="M6 6l12 12"/>')
};
const TABS=[['subs','Subtitles',IC.cc],['lang','Audio',IC.au],['qual','Quality',IC.hd]];
const QNAME={2160:'Ultra HD',1440:'Quad HD',1080:'Full HD',720:'HD',480:'SD',360:'Low'};
const FONTS={sans:'Manrope,system-ui,sans-serif',serif:'Georgia,serif',mono:'ui-monospace,monospace'};
const EDGE={none:'none',shadow:'0 2px 6px #000,0 0 2px #000',outline:'-1px -1px #000,1px -1px #000,-1px 1px #000,1px 1px #000,0 0 4px #000'};
const COLS=[['#ffffff','White'],['#ffe45c','Yellow'],['#7de3ff','Cyan'],['#8dffa0','Green'],['#ff9ec7','Pink'],['#ffb15c','Orange']];
const rgba=(hex,a)=>{const m=/^#?([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec(hex||'');return m?'rgba('+parseInt(m[1],16)+','+parseInt(m[2],16)+','+parseInt(m[3],16)+','+a+')':'rgba(0,0,0,'+a+')'};
const posName=p=>p>=91?'Low':p>=83?'Normal':'High';
const pxName=p=>p>0?p+' px':'Auto';
const bgName=b=>b<.1?'None':b<.45?'Soft':b<.75?'Dark':'Solid';

/* "Hindi · E-AC-3 5.1" -> a title and small badges */
function split(n){
 const a=String(n||'').split(' \u00b7 ').map(s=>s.trim()).filter(Boolean);
 const title=a.shift()||'Track',tags=[];
 a.forEach(x=>{const m=/^(.*?)\s+(\d(?:\.\d)?|\d+ch)$/.exec(x);if(m&&m[1]){tags.push(m[1]);tags.push(m[2])}else tags.push(x)});
 return{title,tags};
}
const tags=a=>a&&a.length?'<span class="kq-tags">'+a.map(t=>'<b>'+esc(t)+'</b>').join('')+'</span>':'';
const ck='<i class="kq-ck">'+IC.ck+'</i>';

/* ---- one subtitle line in the style the person chose, in a small frame (a preview, so changes are seen while they are made) ---- */
function cueCss(o,frameH){
 /* the small frame stands for the whole screen: pixel sizes are scaled by the same ratio */
 const k=frameH*2.3/Math.max(300,(typeof innerHeight==='number'&&innerHeight)||720);
 const fs=o.px>0?Math.max(8,Math.round(o.px*k*10)/10):Math.max(9,Math.round(frameH*.042*2.3*(o.sz||100)/100*10)/10);
 return 'font-size:'+fs+'px;line-height:'+(o.lh||1.38)+';letter-spacing:'+(((o.ls||0)*k).toFixed(2))+'px;font-family:'+(FONTS[o.font]||FONTS.sans)+';font-weight:'+(o.bold?700:500)+';color:'+rgba(o.col||'#ffffff',o.op==null?1:o.op)+';text-shadow:'+(EDGE[o.edge||'shadow']||EDGE.shadow)+';background:'+rgba(o.bgc||'#000000',o.bg==null?.55:o.bg);
}
/* one-tap looks for the Style tab (they leave position and timing alone) */
const PRESETS=[
 ['Classic',{sz:100,px:0,col:'#ffffff',bg:.55,edge:'shadow',font:'sans',bold:false}],
 ['Cinema',{sz:110,px:0,col:'#ffffff',bg:0,edge:'outline',font:'serif',bold:false}],
 ['Soft',{sz:100,px:0,col:'#ffffff',bg:.35,edge:'shadow',font:'sans',bold:false}],
 ['Yellow',{sz:120,px:0,col:'#ffe45c',bg:0,edge:'outline',font:'sans',bold:true}],
 ['Large print',{sz:170,px:0,col:'#ffffff',bg:.9,edge:'none',font:'sans',bold:true}]
];
const isPre=(o,p)=>Object.keys(p).every(k=>{const a=o[k],b=p[k];if(k==='bg')return Math.abs((a==null?.55:a)-b)<.13;if(k==='sz')return Math.abs((a||100)-b)<12;if(k==='col')return String(a||'#ffffff').toLowerCase()===b;if(k==='px')return !(a>0);if(k==='bold')return !!a===b;return (a||(k==='edge'?'shadow':k==='font'?'sans':''))===b});
const preCss=p=>'color:'+p.col+';background:'+rgba('#000000',p.bg)+';text-shadow:'+(EDGE[p.edge]||'none')+';font-family:'+(FONTS[p.font]||FONTS.sans)+';font-weight:'+(p.bold?800:500);
const FRAME_H=132;
/* the real position is a percentage of the whole screen; in the small frame it is spread so the line never touches the edge */
const prevTop=p=>Math.max(28,Math.min(88,30+((p==null?88:p)-66)*2));
function preview(o){
 return '<div class="kq-prev" aria-hidden="true"><div class="kq-pf"><span class="kq-cue" style="top:'+prevTop(o.pos)+'%;'+cueCss(o,FRAME_H)+'">The corridors never end, do they?</span></div></div>';
}

const sec=(t,extra)=>'<h6 class="kq-h"><span>'+t+'</span>'+(extra||'')+'</h6>';
const empty=t=>'<p class="kq-empty"><i class="kq-sp"></i>'+t+'</p>';

/* ---------------------------------------------------------------- Audio */
function lang(d){
 let h='';
 const A=d.audio||[];
 if(A.length>1){
  h+=sec('In this video','<small>switches instantly</small>')+'<div class="kq-list">'+A.map((a,i)=>{const s=split(a.n);
   return'<button class="kq-row'+(a.on?' on':'')+'" data-a="'+i+'" role="option" aria-selected="'+(!!a.on)+'"><span class="kq-t">'+esc(s.title)+'</span>'+tags(s.tags)+ck+'</button>'}).join('')+'</div>';
 }
 const L=d.langs||[];
 h+=sec(A.length>1?'Other sources':'Audio language',L.length?'<small>'+L.length+(L.length===1?' language':' languages')+'</small>':'');
 h+=L.length?'<div class="kq-grid">'+L.map(l=>'<button class="kq-tile'+(l.on?' on':'')+'" data-l="'+esc(l.n)+'" role="option" aria-selected="'+(!!l.on)+'"><b>'+esc(l.n)+'</b><small>'+esc(l.note||'')+'</small>'+ck+'</button>').join('')+'</div>':empty('Looking for audio languages\u2026');
 return h;
}

/* ---------------------------------------------------------------- Quality */
function qual(d){
 let h='';
 if(d.now&&(d.now.prov||d.now.tech)){
  const chips=String(d.now.tech||'').split(' \u00b7 ').filter(Boolean);
  h+='<div class="kq-now"><i>'+IC.play+'</i><div><small>Playing from</small><b>'+esc(d.now.prov||'')+'</b></div></div>'+(chips.length?'<div class="kq-chips">'+chips.map(c=>'<b>'+esc(c)+'</b>').join('')+'</div>':'');
 }
 const spdTxt=d.netMbps>0?(Math.round(d.netMbps*10)/10)+' Mbps':'Measuring\u2026';
 h+='<div class="kq-net"><span>Your speed: <b>'+esc(spdTxt)+'</b></span><div style="display:flex;gap:12px;align-items:center">'+(d.hasFailedAddons||d.recoveringAddons&&d.recoveringAddons.length?'<button class="kq-link" data-rfaddons="1" type="button">'+(d.recoveringAddons&&d.recoveringAddons.length?'Refreshing\u2026':'Refresh add-ons')+'</button>':'')+'<button class="kq-link" data-retest="1" type="button">Re-test</button></div></div>';
 if(d.recoveringAddons&&d.recoveringAddons.length)h+='<p class="kq-empty" style="padding:6px 0"><i class="kq-sp"></i>Refreshing add-ons: '+esc(d.recoveringAddons.slice(0,3).join(', '))+'</p>';
 const Q=d.quals||[];
 h+=sec('Quality');
 h+='<div class="kq-list" role="listbox">'+
  '<button class="kq-row'+(d.auto?' on':'')+'" data-q="0" role="option" aria-selected="'+(!!d.auto)+'"><span class="kq-t">Auto<small>Best quality & bitrate for your speed</small></span>'+ck+'</button>'+
  (Q.length?Q.map(q=>'<button class="kq-row'+(q.on&&!d.auto?' on':'')+'" data-q="'+q.q+'" role="option" aria-selected="'+(!!(q.on&&!d.auto))+'"><span class="kq-t">'+esc(q.label)+(QNAME[q.q]?'<small>'+QNAME[q.q]+'</small>':'')+'</span>'+tags(q.tags)+ck+'</button>').join(''):'<p class="kq-empty"><i class="kq-sp"></i>Looking for qualities\u2026</p>')+'</div>';
 const S=d.sources||[];
 if(S.length){
  h+=sec('Sources at this quality','<small>how fast each one starts</small>');
  h+='<div class="kq-list kq-srcs" role="listbox">'+S.map(s=>{
   const t=s.ms?'Started in '+(s.ms/1000).toFixed(1)+' s':s.fail?'Failed: '+esc(s.fail):'Not tried yet';
   const rp=s.rep?'<span class="kq-rs">'+(s.rep.g?'+'+s.rep.g+' ':'')+(s.rep.b?'-'+s.rep.b+' ':'')+(s.rep.s?'slow '+s.rep.s:'')+'</span>':'';
   return '<div class="kq-src"><button class="kq-row'+(s.on?' on':'')+'" data-src="'+esc(s.key)+'" role="option" aria-selected="'+(!!s.on)+'"><span class="kq-t">'+esc(s.prov)+'<small>'+(s.fit===0?'Smooth for your speed':s.fit===1?'May buffer slightly':'Heavy for your speed')+'</small></span>'+tags(s.tags)+ck+'</button>'+
    '<div class="kq-rb"><span class="kq-ms'+(s.ms?' ok':s.fail?' bad':'')+'">'+t+'</span>'+rp+'<button type="button" class="kq-rp" data-rep="'+esc(s.key)+'">Report</button></div>'+
    (window.KPop&&KPop.repOpen===s.key?'<div class="kq-rc"><button type="button" data-repv="good" data-k="'+esc(s.key)+'">Works well</button><button type="button" data-repv="bad" data-k="'+esc(s.key)+'">Does not play</button><button type="button" data-repv="slow" data-k="'+esc(s.key)+'">Buffers</button></div>':'')+'</div>';
  }).join('')+'</div>';
  if(S.length>1)h+='<button type="button" class="kq-sw" data-swsrc="1">Switch source</button>';
 }
 h+=sec('Playback speed');
 h+='<div class="kq-seg" role="group">'+[.5,.75,1,1.25,1.5,2].map(r=>'<button data-r="'+r+'" class="'+(d.rate===r?'on':'')+'">'+r+'\u00d7</button>').join('')+'</div>';
 return h;
}

/* ---------------------------------------------------------------- Subtitles */
const seg=(attr,list,cur,same)=>'<div class="kq-seg" role="group">'+list.map(([v,n])=>'<button '+attr+'="'+v+'" class="'+((same?same(v,cur):String(v)===String(cur))?'on':'')+'">'+n+'</button>').join('')+'</div>';
function subs(d){
 const o=d.opts||{},T=d.tracks||[];
 let h='<div class="kq-stick">'+preview(o)+'<div class="kq-stabs" role="tablist"><button type="button" role="tab" data-stab="tracks" aria-selected="'+(KPOPS()!=='style')+'" class="'+(KPOPS()!=='style'?'on':'')+'">Tracks</button><button type="button" role="tab" data-stab="style" aria-selected="'+(KPOPS()==='style')+'" class="'+(KPOPS()==='style'?'on':'')+'">Style</button></div></div><div class="kq-sub kq-sub-tracks">';
 const langsT=[];T.forEach(t=>{const n=split(t.n).title,f=langsT.find(x=>x.n===n);if(f)f.c++;else langsT.push({n,c:1})});
 const curT=T.find(t=>t.on);
 h+=sec('Track',T.length?'<small>'+(d.offOn?'Off':curT?esc(split(curT.n).title):'')+'</small>':'');
 if(langsT.length>1)h+='<div class="kq-fl" role="group" aria-label="Filter by language"><button type="button" data-sfl="" class="on">All <small>'+T.length+'</small></button>'+langsT.map(l=>'<button type="button" data-sfl="'+esc(l.n)+'">'+esc(l.n)+' <small>'+l.c+'</small></button>').join('')+'</div>';
 if(T.length>8)h+='<div class="kq-find"><input type="search" data-sfq placeholder="Search subtitles" aria-label="Search subtitles" autocomplete="off" spellcheck="false"></div>';
 h+='<div class="kq-list" role="listbox"><button class="kq-row'+(d.offOn?' on':'')+'" data-t="off" role="option" aria-selected="'+(!!d.offOn)+'"><span class="kq-t">Off</span>'+ck+'</button>'+
  T.map(t=>'<button class="kq-row'+(t.on?' on':'')+'" data-t="'+esc(t.id)+'" data-lang="'+esc(split(t.n).title)+'" data-find="'+esc(String(t.n||'').toLowerCase())+'" role="option" aria-selected="'+(!!t.on)+'"><span class="kq-t">'+esc(split(t.n).title)+'</span>'+tags([t.kind==='video'?'In video':'Add-on'].concat(split(t.n).tags))+ck+'</button>').join('')+'</div>';
 if(!T.length)h+=empty('No subtitles from your add-ons yet. They load a few seconds after the video starts.');
 else h+='<p class="kq-none" hidden>No subtitles match.</p>';
 h+='</div><div class="kq-sub kq-sub-style">';
 h+=sec('Presets')+'<div class="kq-pre">'+PRESETS.map(([n,p])=>'<button type="button" data-preset="'+esc(JSON.stringify(p))+'" class="'+(isPre(o,p)?'on':'')+'"><span class="kq-pv" style="'+preCss(p)+'">Aa</span><b>'+n+'</b></button>').join('')+'</div>';
 h+=sec('Appearance','<button class="kq-link" data-reset="1">Reset</button>');
 const bg=o.bg==null?.55:o.bg;
 h+='<div class="kq-ctl"><label>Size</label><div class="kq-rng"><input type="range" data-rng="sz" min="50" max="220" step="5" value="'+(o.sz||100)+'" aria-label="Subtitle size"><output data-out="sz">'+(o.sz||100)+'%</output></div></div>'+
  '<div class="kq-ctl"><label>Size in pixels<small>overrides the size above</small></label><div class="kq-rng"><input type="range" data-rng="px" min="0" max="80" step="1" value="'+(o.px||0)+'" aria-label="Subtitle size in pixels"><output data-out="px">'+pxName(o.px)+'</output></div></div>'+
  '<div class="kq-ctl"><label>Line spacing</label><div class="kq-rng"><input type="range" data-rng="lh" min="1" max="2" step="0.05" value="'+(o.lh||1.38)+'" aria-label="Subtitle line spacing"><output data-out="lh">'+(+(o.lh||1.38)).toFixed(2)+'</output></div></div>'+
  '<div class="kq-ctl"><label>Position</label><div class="kq-rng"><input type="range" data-rng="pos" min="66" max="96" step="1" value="'+(o.pos==null?88:o.pos)+'" aria-label="Subtitle position"><output data-out="pos">'+posName(o.pos==null?88:o.pos)+'</output></div></div>'+
  '<div class="kq-ctl"><label>Text colour</label><div class="kq-sw">'+COLS.map(([c,n])=>'<button data-col="'+c+'" class="'+((o.col||'#ffffff').toLowerCase()===c?'on':'')+'" style="--c:'+c+'" aria-label="'+n+'" title="'+n+'"></button>').join('')+'</div></div>'+
  '<div class="kq-ctl"><label>Background</label>'+seg('data-bg',[['0','None'],['.35','Soft'],['.6','Dark'],['.9','Solid']],bg,(v,c)=>Math.abs(+v-c)<.13)+'</div>'+
  '<div class="kq-ctl"><label>Edge</label>'+seg('data-edge',[['none','None'],['shadow','Shadow'],['outline','Outline']],o.edge||'shadow')+'</div>'+
  '<div class="kq-ctl"><label>Font</label><div class="kq-seg" role="group">'+[['sans','Sans'],['serif','Serif'],['mono','Mono']].map(([v,n])=>'<button data-font="'+v+'" class="'+((o.font||'sans')===v?'on':'')+'">'+n+'</button>').join('')+'<button data-bold="'+(o.bold?0:1)+'" class="'+(o.bold?'on':'')+'"><b>B</b></button></div></div>'+
  '<div class="kq-ctl"><label>Timing<small>if subtitles come too early or late</small></label><div class="kq-step"><button data-dl="-0.5" aria-label="Show subtitles earlier">\u2212</button><b data-out="dl">'+((+o.dl||0)>0?'+':'')+(+(o.dl||0)).toFixed(1)+' s</b><button data-dl="0.5" aria-label="Show subtitles later">+</button></div></div></div>';
 return h;
}

/* ---------------------------------------------------------------- the whole popup */
function render(d){
 const want=d.tabs&&d.tabs.length?d.tabs:['subs','lang','qual'];
 const tab=want.includes(d.tab)?d.tab:want[0];
 const body=tab==='subs'?subs(d):tab==='lang'?lang(d):qual(d);
 const shown=TABS.filter(t=>want.includes(t[0]));
 /* one tab: a plain title (the Subtitles popup); several: the segmented tabs (Audio | Quality) */
 const head=shown.length>1
  ?'<div class="kq-tabs" role="tablist">'+shown.map(([k,n,i])=>'<button role="tab" aria-selected="'+(tab===k)+'" data-tab="'+k+'" class="'+(tab===k?'on':'')+'">'+i+'<span>'+n+'</span></button>').join('')+'</div>'
  :'<div class="kq-title">'+shown[0][2]+'<b>'+shown[0][1]+'</b></div>';
 return '<div class="kq-top">'+head+
  (d.heart?'<button class="kq-ib kheart" data-d aria-label="Support the add-on" title="Support the add-on">'+IC.heart+'</button>':'')+
  '<button class="kq-ib kq-x" data-close aria-label="Close">'+IC.x+'</button></div>'+
  '<div class="kpb kq-body" data-pane="'+tab+'" data-st="'+KPOPS()+'" role="tabpanel">'+body+'</div>';
}

/* update the preview and the value labels while a slider moves, without redrawing the popup (a redraw would drop the slider) */
function live(root,o){
 if(!root)return;
 const c=root.querySelector('.kq-cue');
 if(c){c.style.cssText='top:'+prevTop(o.pos)+'%;'+cueCss(o,FRAME_H)}
 const set=(k,t)=>{const e=root.querySelector('[data-out="'+k+'"]');if(e)e.textContent=t};
 set('sz',(o.sz||100)+'%');set('px',pxName(o.px));set('lh',(+(o.lh||1.38)).toFixed(2));set('pos',posName(o.pos==null?88:o.pos));set('dl',((+o.dl||0)>0?'+':'')+(+(o.dl||0)).toFixed(1)+' s');
}

const KPOPS=()=>(window.KPop&&window.KPop.stab==='style')?'style':'tracks';
window.KPop={stab:'tracks',repOpen:'',render,live,split,posName,bgName,cueCss,preview};
})();
