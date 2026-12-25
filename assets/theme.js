// Theme.qml. sRGB en [0,1]. Qt.darker divide V en HSV, sin cambiar el matiz.
const white=[1,1,1], black=[0,0,0];
const rgb=hex=>hex.slice(1).match(/../g).map(v=>parseInt(v,16)/255);
const css=c=>'rgb('+c.map(x=>Math.round(x*255)).join(',')+')';
const mix=(a,b,t)=>a.map((x,i)=>x+(b[i]-x)*t);
const clamp=(v,a,b)=>Math.min(Math.max(v,a),b);
function accentFor([r,g,b]){
  const max=Math.max(r,g,b),min=Math.min(r,g,b),diff=max-min,l=(max+min)/2;
  const h=!diff?0:max===r?((g-b)/diff+6)%6:max===g?(b-r)/diff+2:(r-g)/diff+4;
  const s=clamp(diff?diff/(1-Math.abs(2*l-1)):0,.28,.65),light=clamp(l,.4,.56);
  const chroma=(1-Math.abs(2*light-1))*s,x=chroma*(1-Math.abs(h%2-1));
  return [[chroma,x,0],[x,chroma,0],[0,chroma,x],[0,x,chroma],[x,0,chroma],[chroma,0,x]][Math.floor(h)]
    .map(v=>v+light-chroma/2);
}
function lum(c){
  const [r,g,b]=c.map(x=>x<=.04045?x/12.92:((x+.055)/1.055)**2.4);
  return .2126*r+.7152*g+.0722*b;
}
function textOn(c,bg,ratio=4.5){
  const y=lum(bg);
  function meets(a){
    const x=lum(a);
    return (Math.max(x,y)+.05)/(Math.min(x,y)+.05)>=ratio;
  }
  if(meets(c))return c;
  const end=y<.17913?white:black;
  let lo=0,hi=1;
  for(let i=0;i<9;i++){
    const m=(lo+hi)/2;
    if(meets(mix(c,end,m)))hi=m;else lo=m;
  }
  return mix(c,end,hi);
}
function theme(palette,mode){
  const dark=(mode==='auto'?palette.auto_mode:mode)!=='light';
  const accent=accentFor(rgb(palette.c1));
  const paper=mix(rgb(dark?(mode==='darker'?'#111014':'#17161a'):'#fff8f0'),accent,dark?.09:.045);
  const ink=textOn(dark?rgb('#f6efe8'):accent.map(c=>c/2.4),paper,7);
  const soft=mix(paper,accent,dark?.28:.27),line=mix(paper,accent,dark?.5:.45);
  const shadow=accent.map(c=>c/1.15),wash=mix(paper,accent,.16);
  const colors={paper,accent,ink,soft,line,shadow,wash,em:textOn(shadow,paper),
    accentInk:textOn(white,accent),softInk:textOn(ink,soft),softHighlight:textOn(accent,soft),
    muted:textOn(mix(paper,ink,.68),paper),washInk:textOn(mix(paper,ink,.68),wash),
    rule:mix(paper,ink,.32),hair:mix(paper,line,.7)};
  for(const [name,color] of Object.entries(colors))document.documentElement.style.setProperty('--'+name,css(color));
  document.querySelector('meta[name=theme-color]').content=css(paper);
  document.documentElement.style.colorScheme=dark?'dark':'light';
}
// Una muestra pequeña por imagen, solo al elegir un fondo de la biblioteca.
function sample(img){
  const canvas=document.createElement('canvas');
  canvas.width=canvas.height=32;
  const ctx=canvas.getContext('2d');
  ctx.drawImage(img,0,0,32,32);
  const pixels=ctx.getImageData(0,0,32,32).data,bins=new Map();
  let light=0;
  for(let i=0;i<pixels.length;i+=4){
    const [r,g,b]=pixels.slice(i,i+3),c=[r,g,b];
    light+=(r*.2126+g*.7152+b*.0722)/255;
    const key=c.map(x=>x>>5).join();
    const bucket=bins.get(key)||{rgb:c,n:0};
    bucket.n+=1+Math.pow((Math.max(...c)-Math.min(...c))/32,2);
    bins.set(key,bucket);
  }
  const best=[...bins.values()].sort((a,b)=>b.n-a.n)[0];
  return {c1:'#'+best.rgb.map(x=>x.toString(16).padStart(2,'0')).join(''),auto_mode:light/1024<.52?'dark':'light'};
}
