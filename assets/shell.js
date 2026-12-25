'use strict';
const $=s=>document.querySelector(s), all=s=>document.querySelectorAll(s);
const tabs=['home','apps','control','servers'];
const modes={auto:'Auto',light:'Claro',dark:'Oscuro',darker:'Más oscuro'};
const root=document.documentElement.style;
let page='home',previous='home',state={},apps=[],library,choice,mode='auto',toastTimer;
function load(key,fallback){
  try{return JSON.parse(localStorage.getItem(key))??fallback}catch{return fallback}
}
function save(key,value){try{localStorage.setItem(key,JSON.stringify(value))}catch{}}
function icon(el,key){
  el.style.setProperty('--symbol','"'+symbols[key]+'"');
  el.dataset.icon=key;
}
function toast(msg){
  clearTimeout(toastTimer);
  $('#toast').textContent=msg;
  $('#toast').classList.add('show');
  toastTimer=setTimeout(()=>$('#toast').classList.remove('show'),2400);
}
async function api(name,body){
  const r=await fetch('/api/'+name,body?{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}:{});
  const data=await r.json();
  if(!r.ok)throw Error(data.error||'Sin conexión');
  return data;
}
function failure(err){toast(err.message||'No se pudo conectar con .eter OS')}
function drawFrame(){
  const w=$('#book').clientWidth,h=$('#book').clientHeight,s=w-86;
  if(!w||!h)return;
  const path='M24 0H'+s+' Q'+(s+16)+' 0 '+(s+19)+' 14 Q'+(s+21)+' 20 '+(s+29)+' 20 H'+(w-24)
    +' Q'+w+' 20 '+w+' 44 V'+(h-24)+' Q'+w+' '+h+' '+(w-24)+' '+h+' H24 Q0 '+h+' 0 '+(h-24)+' V24 Q0 0 24 0Z';
  for(const el of all('#frame path'))el.setAttribute('d',path);
  $('#frame path:last-child').setAttribute('transform','translate(6 6) scale('+((w-12)/w)+' '+((h-12)/h)+')');
  setTab();
}
function setTab(){
  const nav=tabs.includes(page)?page:page==='profile'?'control':previous;
  for(const b of all('nav button,.spaces button')){
    if(b.dataset.page===nav)b.setAttribute('aria-current','page');else b.removeAttribute('aria-current');
  }
  root.setProperty('--tab',tabs.indexOf(nav)*$('nav').clientWidth/4+'px');
}
function fold(hide){
  $('#book').hidden=hide;
  $('#dock').hidden=!hide;
  $('#fold').setAttribute('aria-expanded',String(!hide));
  $(hide?'#dock':'#playerSlot').append($('#player'));
  if(!hide)drawFrame();
}
function go(next){
  if(next==='walls')return openWalls();
  if(tabs.includes(page))previous=page;
  root.setProperty('--shift',tabs.indexOf(next)<tabs.indexOf(page)?'-11px':'11px');
  page=next;
  $('#query').blur();
  $('#book').classList.toggle('compact',page==='home');
  for(const section of all('.page'))section.hidden=section.id!==page;
  $('#back').hidden=tabs.includes(page);
  $('#'+page).scrollTop=0;
  fold(false);
  if(page==='apps')loadApps();
  if(page==='profile')setPortrait(load('profile',defaultProfile));
  if(page==='control')readSound();
  if(page==='home')readMedia();
  if(page==='servers'||page==='home')readSwarm();
  if(page==='control'||page==='servers'||page==='power')refresh();
  context();
}
function context(){
  const online=state.swarm===undefined?'Conectando…':state.swarm?'Swarm en línea':'Swarm inactivo';
  $('#context').textContent=page==='control'?(state.wifi?'Wi-Fi activo':'Sin Wi-Fi'):
    page==='servers'?'Servidores':page==='power'?'Energía':page==='profile'?'Perfil':page==='apps'?'Android':online;
}
function updateClock(){
  const d=new Date(),time=d.toTimeString().slice(0,5);
  const date=d.toLocaleDateString('es-MX',{weekday:'long',day:'2-digit',month:'long'});
  $('#time').textContent=time;
  for(const el of all('time'))el.textContent=time;
  for(const el of all('.date'))el.textContent=date[0].toUpperCase()+date.slice(1);
}
let refreshing=false;
async function refresh(){
  if(refreshing||document.hidden)return;
  refreshing=true;
  try{
    const s=await api('status');
    state=s;
    $('#percent').textContent=s.battery+'%';
    icon($('#wifiIcon'),s.wifi?'wifi':'wifi_off');
    icon($('#cell'),s.charging?'battery_charging_full':s.battery>=95?'battery_full':'battery_5_bar');
    $('#charge').textContent=s.battery+' %'+(s.limited80?' · En pausa':s.charging?' · Cargando':'');
    for(const k of ['storage','ip','uptime','load','version'])$('#'+k).textContent=s[k]||'—';
    $('#ram').textContent=s.ram_pct+' %';
    $('#swarm').textContent=s.swarm?'En línea':'Sin conexión';
    $('#cameras').textContent='go2rtc · '+(s.cameras?'En línea':'Sin conexión');
    $('#ssh').textContent=!s.debian?'Chroot no disponible':s.ssh?'SSH en línea':'SSH inactivo';
    for(const b of all('[data-toggle]')){
      if(b.dataset.busy)continue;
      b.setAttribute('aria-checked',s[b.dataset.toggle]);
      b.disabled=false;
    }
    showLevel($('#brightness'),s.brightness);
    context();
  }catch(e){$('#context').textContent='Sin conexión';failure(e)}
  finally{refreshing=false}
}
async function readSwarm(){
  try{
    const s=await api('swarm');
    const summary=s.pending?s.pending+(s.pending===1?' aprobación pendiente':' aprobaciones pendientes'):
      s.busy?'Misión en curso':s.total!=null?s.online+' de '+s.total+' con sesión':'Sin conexión';
    $('#summary').textContent=summary;
    $('#swarm').textContent=summary;
  }catch{$('#summary').textContent='Sin conexión'}
}
function renderLevel(input){
  const pos=(input.value-input.min)/(input.max-input.min)*100;
  input.style.setProperty('--fill',pos+'%');
  input.nextElementSibling.value=Math.round(input.value/(input.id==='zoom'?100:input.max)*100)+'%';
}
function showLevel(input,value){
  if(input.matches(':active')||input.dataset.busy)return;
  input.disabled=value==null;
  if(value==null){input.nextElementSibling.value='—';return}
  input.value=value;
  renderLevel(input);
}
async function readSound(){
  try{
    const s=await api('sound');
    $('#volume').max=s.maximum;
    showLevel($('#volume'),s.volume);
  }catch(e){failure(e)}
}
async function setLevel(input){
  input.dataset.busy=1;
  try{await api(input.id,{value:Number(input.value)})}
  catch(e){failure(e);setTimeout(()=>input.id==='volume'?readSound():refresh(),100)}
  finally{delete input.dataset.busy}
}
async function toggle(b){
  const kind=b.dataset.toggle,enable=b.getAttribute('aria-checked')!=='true';
  b.disabled=true;b.dataset.busy=1;
  try{
    await api('toggle',{kind,enable});
    b.setAttribute('aria-checked',enable);
    await refresh();
  }finally{b.disabled=false;delete b.dataset.busy}
}
async function readMedia(key){
  if(location.hostname!=='127.0.0.1'&&location.hostname!=='localhost')return;
  try{
    const s=await api('media',key?{key}:null);
    $('#title').textContent=s.title||'Tu música';
    $('#artist').textContent=s.artist||(s.active?(s.playing?'Reproduciendo':'En pausa'):'Sin reproducción');
    icon($('#play'),s.playing?'pause':'play_arrow');
    $('#play').setAttribute('aria-label',s.playing?'Pausar':'Reproducir');
    $('#player').classList.toggle('playing',s.playing);
    if(key&&!s.active)toast('Abre un reproductor en Android');
  }catch(e){if(key)failure(e)}
}
const normalize=str=>str.normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLowerCase();
async function loadApps(){
  if(!apps.length)$('#results').textContent='Buscando aplicaciones…';
  try{
    apps=(await api('apps')).sort((a,b)=>a.name.localeCompare(b.name,'es'));
    $('#pins').replaceChildren();
    for(const pkg of ['com.android.chrome','com.android.documentsui','com.termux','com.android.settings']){
      const app=apps.find(a=>a.pkg===pkg);
      if(!app)continue;
      const b=document.createElement('button');
      icon(b,app.ico);b.dataset.pkg=pkg;b.textContent=app.name;
      $('#pins').append(b);
    }
    renderApps();
  }catch(e){$('#results').textContent='No se pudo consultar Android';failure(e)}
}
function renderApps(){
  const q=normalize($('#query').value.trim());
  $('#clear').hidden=!q;$('#pins').hidden=!!q;
  const rows=apps.filter(a=>normalize(a.name+' '+a.pkg).includes(q));
  if(q)rows.sort((a,b)=>Number(normalize(b.name).startsWith(q))-Number(normalize(a.name).startsWith(q)));
  $('#count').textContent=rows.length;
  const list=$('#results');
  list.replaceChildren();list.scrollTop=0;
  if(!rows.length)list.textContent='Sin resultados';
  let last;
  for(const a of rows){
    const b=document.createElement('button'),letter=a.name[0].toUpperCase();
    b.className='entry'+(letter!==last?' group':'');b.dataset.pkg=a.pkg;
    b.innerHTML='<span class="letter"></span><span class="item"><span></span></span>';
    b.firstChild.textContent=letter===last?'':letter;
    icon(b.lastChild,a.ico);
    b.lastChild.firstChild.textContent=a.name;
    if(q){
      const pkg=document.createElement('small');
      pkg.textContent=a.pkg;b.lastChild.firstChild.append(pkg);
    }
    last=letter;list.append(b);
  }
}

// Encuadre de ProfileAvatar.qml, en coordenadas relativas a la imagen.
const defaultProfile={cx:.6718883656,cy:.3089642377,zoom:1.7724350613};
let profile;
function setPortrait(p){
  const x=3835/2155*p.zoom,y=p.zoom;
  profile={cx:clamp(p.cx,.5/x,1-.5/x),cy:clamp(p.cy,.5/y,1-.5/y),zoom:p.zoom};
  const offset=(v,span)=>span===1?'50%':(v*span-.5)/(span-1)*100+'%';
  root.setProperty('--zoom',x*100+'% auto');
  root.setProperty('--pos',offset(profile.cx,x)+' '+offset(profile.cy,y));
  showLevel($('#zoom'),Math.round(y*100));
}
const portrait=$('#portrait');
portrait.onpointerdown=e=>{
  portrait.setPointerCapture(e.pointerId);
  const original=profile,size=portrait.clientWidth*profile.zoom;
  portrait.onpointermove=m=>setPortrait({...original,cx:original.cx-(m.clientX-e.clientX)/(size*3835/2155),cy:original.cy-(m.clientY-e.clientY)/size});
};
portrait.onlostpointercapture=()=>portrait.onpointermove=null;
$('#save').onclick=()=>{save('profile',profile);go(previous)};
$('#reset').onclick=()=>setPortrait(defaultProfile);
$('#back').onclick=$('#cancel').onclick=()=>go(previous);
$('#zoom').oninput=e=>{setPortrait({...profile,zoom:e.target.value/100});renderLevel(e.target)};

const wallURL=id=>id==='original'?'/original.jpg':'/assets/'+id+'.jpg';
let palette,wallOrder=[],preview,loading=false;
function setTheme(p){
  theme(p,mode);
  $('#mode').textContent=modes[mode];
}
function cycleMode(){
  const order=Object.keys(modes);
  mode=order[(order.indexOf(mode)+1)%order.length];
  save('mode',mode);
  setTheme($('#walls').hidden?palette:preview||palette);
  if($('#walls').hidden)toast('Apariencia · '+modes[mode]);
}
async function paletteFor(id){
  if(id==='original'||id==='marea')return library.theme;
  const stored=load('color-'+id,null);
  if(stored)return stored;
  const img=new Image();
  img.src=wallURL(id);
  await img.decode();
  const color=sample(img);
  save('color-'+id,color);
  return color;
}
async function initWalls(){
  library=await api('wallpapers');
  wallOrder=Object.keys(library.items);
  palette=await paletteFor(library.current);
  root.setProperty('--wall','url('+wallURL(library.current)+')');
  setTheme(palette);
}
function openWalls(){
  if(!library)return toast('Cargando fondos…');
  choice=wallOrder.indexOf(library.current);
  $('#walls').hidden=false;$('#desktop').inert=true;
  carousel(0);
}
function closeWalls(){
  $('#walls').hidden=true;$('#desktop').inert=false;
  $('#carousel').replaceChildren();
  $('#blur').style.backgroundImage='none';
  setTheme(palette);
}
async function carousel(delta){
  if(loading)return;
  const n=wallOrder.length;
  choice=(choice+delta+n)%n;
  const id=wallOrder[choice];
  $('#blur').style.backgroundImage='url('+wallURL(id)+')';
  $('#wallName').textContent=library.items[id];
  $('#apply').textContent=id===library.current?'Equipado':'Equipar';
  $('#apply').disabled=true;
  for(const node of all('.cone')){
    if(Math.abs(Number(node.dataset.slot)-delta)>1)node.remove();
  }
  for(let slot=-1;slot<=1;slot++){
    const k=wallOrder[(choice+slot+n)%n];
    let b=$('#cone-'+k);
    if(!b){
      b=document.createElement('button');b.id='cone-'+k;
      b.innerHTML='<figure><img alt=""><figcaption>✦✦✦✦</figcaption></figure>';
      b.querySelector('img').src=wallURL(k);
      if(k==='neon')b.style.setProperty('--crop','78% center');
      b.setAttribute('aria-label',library.items[k]);
      $('#carousel').append(b);
    }
    b.dataset.slot=slot;
    b.className='cone'+(slot===0?' focus':'')+(k===library.current?' current':'');
    b.style.setProperty('--slot',slot);
  }
  try{
    const p=await paletteFor(id);
    if(id!==wallOrder[choice]||$('#walls').hidden)return;
    preview=p;setTheme(p);
    $('#apply').disabled=false;
  }catch{toast('No se pudo leer este fondo')}
}
async function equip(){
  if(loading||$('#apply').disabled)return;
  const id=wallOrder[choice];
  if(id===library.current)return closeWalls();
  loading=true;
  try{
    await api('wallpaper',{id});
    library.current=id;palette=preview;
    root.setProperty('--wall','url('+wallURL(id)+')');
    closeWalls();
    toast('Fondo aplicado');
  }catch(e){failure(e)}
  finally{loading=false}
}
$('#mode').onclick=$('#contrast').onclick=cycleMode;
$('#dismiss').onclick=()=>{if(!loading)closeWalls()};
$('#prev').onclick=()=>carousel(-1);
$('#next').onclick=()=>carousel(1);
$('#apply').onclick=equip;
$('#background').onclick=()=>$('#book').hidden?fold(false):openWalls();
$('#fold').onclick=()=>fold(!$('#book').hidden);
$('#query').oninput=renderApps;
$('#query').onkeydown=e=>{if(e.key==='Enter')$('#results button')?.click()};
$('#clear').onclick=()=>{$('#query').value='';renderApps();$('#query').focus()};
for(const input of all('#control input')){
  input.oninput=()=>renderLevel(input);
  input.onchange=()=>setLevel(input);
}
let startTouch,ignoreClick=0;
document.addEventListener('touchstart',e=>{
  startTouch=e.touches.length===1&&!e.target.closest('input,#portrait')?e.touches[0]:null;
},{passive:true});
document.addEventListener('touchcancel',()=>{startTouch=null});
document.addEventListener('touchend',e=>{
  if(!startTouch)return;
  const dx=e.changedTouches[0].clientX-startTouch.clientX,dy=e.changedTouches[0].clientY-startTouch.clientY;
  startTouch=null;
  if(Math.abs(dx)>45&&Math.abs(dx)>Math.abs(dy)*1.5){
    ignoreClick=Date.now()+250;
    const dir=dx<0?1:-1;
    if(!$('#walls').hidden)carousel(dir);
    else if(tabs.includes(page))go(tabs[clamp(tabs.indexOf(page)+dir,0,3)]);
    else if(dx>0)go(previous);
  }else if($('#walls').hidden&&Math.abs(dy)>54&&Math.abs(dy)>Math.abs(dx)*1.5){
    if(e.target.closest('.heading,#background,#dock')&&dy>0)fold(true);
    else if(e.target.closest('#background,#dock')&&dy<0)go($('#book').hidden?'home':'apps');
  }
},{passive:true});
document.addEventListener('click',async e=>{
  const b=e.target.closest('button');
  if(!b||Date.now()<ignoreClick)return;
  const d=b.dataset;
  try{
    if(d.slot!=null)return Number(d.slot)?carousel(Number(d.slot)):equip();
    if(d.page)return go(d.page);
    if(d.toggle)await toggle(b);
    if(d.media)await readMedia(d.media);
    if(d.system)await api('system',{key:d.system});
    if(d.pkg)await api('launch-android',{pkg:d.pkg});
    if(d.port)await api('open-url',{url:'http://127.0.0.1:'+d.port});
    if(d.linux)await api('launch-linux',{app:d.linux});
  }catch(e){failure(e)}
});
$('#control .masthead').replaceWith($('#home .masthead').cloneNode(true));
for(const el of all('[data-icon]'))icon(el,el.dataset.icon);
mode=load('mode','auto');
palette={c1:'#5ed6f3',auto_mode:'light'};
setTheme(palette);
setPortrait(load('profile',defaultProfile));
new ResizeObserver(drawFrame).observe($('#book'));
updateClock();
initWalls().catch(failure);
go('home');
refresh();
function resume(){
  if(document.hidden)return;
  updateClock();refresh();
  if(page==='control')readSound();
  if(page==='apps')loadApps();
  if(page==='home'||page==='servers')readSwarm();
  if(page==='home'||$('#book').hidden)readMedia();
}
document.addEventListener('visibilitychange',resume);
setInterval(()=>{if(!document.hidden)updateClock()},10000);
setInterval(()=>{if(!document.hidden){refresh();if(page==='servers')readSwarm()}},60000);
