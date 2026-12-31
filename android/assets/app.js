// Vigía. © 2026 Fabian. Todos los derechos reservados.
'use strict';
const $=i=>document.getElementById(i),esc=t=>String(t).replace(/[&<>"']/g,c=>'&#'+c.charCodeAt(0)+';');
const ICON={resumen:'<path d="M4 20V10M10 20V4M16 20v-7M22 20H2"/>',usuarios:'<circle cx="9" cy="8" r="4"/><path d="M2 21c1-5 3-7 7-7s6 2 7 7M16 4a4 4 0 0 1 0 8M19 15c2 1 3 3 3 6"/>',alertas:'<path d="M6 9a6 6 0 0 1 12 0v5l2 3H4l2-3zM10 21h4"/>',pad:'<path d="M7 7h10a5 5 0 0 1 5 5l-1 5c-1 2-3 2-4 0l-1-2H8l-1 2c-1 2-3 2-4 0l-1-5a5 5 0 0 1 5-5zM7 10v3M5.500 11.500h3M16 11.500h1"/>',servidores:'<rect x="3" y="4" width="18" height="7" rx="2"/><rect x="3" y="13" width="18" height="7" rx="2"/><path d="M7 7.500h.01M7 16.500h.01"/>',perfil:'<circle cx="12" cy="8" r="4"/><path d="M4 21c1-5 4-7 8-7s7 2 8 7"/>',inicio:'<path d="M3 11l9-7 9 7v9h-6v-6H9v6H3z"/>',casa:'<rect x="3" y="4" width="18" height="12" rx="2"/><path d="M8 20h8"/>',wifi:'<path d="M2 9c6-5 14-5 20 0M5.500 13c4-3 9-3 13 0M9 16.500c2-1.300 4-1.300 6 0M12 20h.01"/>',phone:'<rect x="7" y="2" width="10" height="20" rx="2"/><path d="M11 18h2"/>',computer:'<rect x="5" y="5" width="14" height="10" rx="1"/><path d="M2 19h20"/>',ask:'<circle cx="12" cy="12" r="9"/><path d="M9.500 9.500a2.500 2.500 0 1 1 3.500 2.300c-.7.400-1 .8-1 1.700M12 17h.01"/>',ok:'<path d="M5 12l5 5 9-10"/>',x:'<path d="M6 6l12 12M18 6L6 18"/>',mute:'<path d="M4 9v6h4l5 4V5L8 9zM17 9l4 6M21 9l-4 6"/>',bad:'<circle cx="12" cy="12" r="9"/><path d="M12 7v6M12 17h.01"/>',minus:'<path d="M5 12h14"/>',photo:'<rect x="3" y="5" width="18" height="14" rx="2"/><circle cx="8.500" cy="10" r="1.500"/><path d="M4 18l5-5 4 4 3-3 4 4"/>',brush:'<path d="M14 4l6 6-8 8H6v-6zM4 21h16"/>',bolt:'<path d="M13 2L5 14h6l-1 8 8-12h-6z"/>',clock:'<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 3"/>',star:'<path d="M12 3l2.700 5.700 6.300.8-4.600 4.300 1.200 6.200L12 17l-5.600 3 1.200-6.200L3 9.500l6.300-.8z"/>',note:'<path d="M6 3h9l4 4v14H6zM9 11h7M9 15h7"/>',money:'<rect x="3" y="6" width="18" height="12" rx="2"/><circle cx="12" cy="12" r="2.500"/>',cup:'<path d="M8 4h8v6a4 4 0 0 1-8 0zM8 6H4c0 3 1 5 4 5M16 6h4c0 3-1 5-4 5M12 14v4M8 21h8"/>',week:'<rect x="4" y="5" width="16" height="15" rx="2"/><path d="M4 10h16M8 3v4M16 3v4"/>',brain:'<path d="M9 4a3 3 0 0 0-3 3 3 3 0 0 0-1 6 3 3 0 0 0 3 5 3 3 0 0 0 4 1V6a3 3 0 0 0-3-2zM15 4a3 3 0 0 1 3 3 3 3 0 0 1 1 6 3 3 0 0 1-3 5 3 3 0 0 1-4 1"/>',ajustes:'<path d="M4 7h10M18 7h2M4 17h2M10 17h10"/><circle cx="16" cy="7" r="2"/><circle cx="8" cy="17" r="2"/>',tv:'<rect x="2" y="5" width="20" height="13" rx="2"/><path d="M8 21h8"/>',music:'<path d="M9 18V5l11-2v13"/><circle cx="6.500" cy="18" r="2.500"/><circle cx="17.500" cy="16" r="2.500"/>',mic:'<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3"/>',play:'<path d="M7 5l12 7-12 7z" fill="currentColor"/>',pause:'<path d="M8 5v14M16 5v14" stroke-width="4"/>',next:'<path d="M6 6l9 6-9 6z" fill="currentColor"/><path d="M19 6v12"/>',prev:'<path d="M18 6l-9 6 9 6z" fill="currentColor"/><path d="M5 6v12"/>',power:'<path d="M12 3v8M6.500 6.500a8 8 0 1 0 11 0"/>',undo:'<path d="M8 5L4 9l4 4M4 9h10a5 5 0 0 1 0 10h-3"/>',plus:'<path d="M12 5v14M5 12h14"/>',box:'<path d="M12 3l8 4.500v9L12 21l-8-4.500v-9zM4 7.500l8 4.500 8-4.500M12 12v9"/>',moon:'<path d="M20 14A8 8 0 0 1 10 4a8 8 0 1 0 10 10z"/>',rule:'<path d="M4 6h7M4 6l3-3M4 6l3 3M20 18h-7M20 18l-3-3M20 18l-3 3M14 6h2a4 4 0 0 1 4 4M10 18H8a4 4 0 0 1-4-4"/>',alarm:'<circle cx="12" cy="13" r="8"/><path d="M12 9v4l3 2M3 6l3-3M21 6l-3-3"/>',map:'<path d="M9 4L3 6v14l6-2 6 2 6-2V4l-6 2zM9 4v14M15 6v14"/>',qr:'<path d="M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2v2h-2zM18 18h2v2h-2zM14 19v1M19 14h1"/>',pin:'<path d="M12 21c5-5 7-8 7-11a7 7 0 0 0-14 0c0 3 2 6 7 11z"/><circle cx="12" cy="10" r="2.500"/>',link:'<path d="M10 14a4 4 0 0 0 6 0l3-3a4 4 0 0 0-6-6l-1 1M14 10a4 4 0 0 0-6 0l-3 3a4 4 0 0 0 6 6l1-1"/>',flag:'<path d="M6 21V4h12l-3 4 3 4H6"/>',tag:'<path d="M3 12V4h8l10 10-8 8z"/><path d="M7.500 8.500h.01"/>',card:'<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M3 10h18"/>',up:'<path d="M6 15l6-6 6 6"/>',down:'<path d="M6 9l6 6 6-6"/>',left:'<path d="M15 6l-6 6 6 6"/>',right:'<path d="M9 6l6 6-6 6"/>',capsule:'<path d="M6 3h12M6 21h12M7 3c0 5 10 5 10 9S7 16 7 21M17 3c0 5-10 5-10 9s10 4 10 9"/>',shuf:'<path d="M3 7h3.500c4 0 6.500 10 10.500 10h4M3 17h3.500c1.600 0 3-1.600 4.200-3.600M13.300 10.600C14.400 8.600 15.700 7 17 7h4M18.500 4.500L21 7l-2.500 2.500M18.500 14.500L21 17l-2.500 2.500"/>',rep:'<path d="M4 11V9a3 3 0 0 1 3-3h12M16.500 3.500L19 6l-2.500 2.500M20 13v2a3 3 0 0 1-3 3H5M7.500 20.500L5 18l2.500-2.500"/>',heart:'<path d="M12 20S4 15.200 4 9.400A4.400 4.400 0 0 1 12 7a4.400 4.400 0 0 1 8 2.400C20 15.200 12 20 12 20z"/>',hearton:'<path fill="currentColor" d="M12 20S4 15.200 4 9.400A4.400 4.400 0 0 1 12 7a4.400 4.400 0 0 1 8 2.400C20 15.200 12 20 12 20z"/>',lock:'<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/>',key:'<circle cx="8" cy="15" r="4"/><path d="M11 12l8-8M16 7l3 3"/>',router:'<rect x="3" y="13" width="18" height="7" rx="2"/><path d="M7 16.500h.01M11 16.500h.01M17 13V5"/>'};
const TABS={panel:[['resumen','Resumen'],['usuarios','Usuarios'],['alertas','Alertas'],['ajustes','Ajustes']],home:[['ahora','Inicio','inicio'],['control','Control','tv'],['internet','Internet','wifi'],['juegos','Juegos','pad'],['yo','Yo','perfil']]};
const VIEWS=['new','import','cloud','recover','lock','page','servidores','agregar','perfil','setup','resumen','usuarios','nuevo','usuario','alertas','ajustes'];
const svg=k=>`<svg class="i" viewBox="0 0 24 24">${ICON[k]}</svg>`;
const PAGES={}; // las pantallas de la casa, en home.js
const tabs=()=>$('tabs').innerHTML=(TABS[stage]||[]).map(([k,t,i])=>`<a href="#${k}">${svg(i||k)}${t}${k==='alertas'?'<span id="badge" hidden></span>':''}</a>`).join('');
document.querySelectorAll('.biglogo,#splash').forEach(b=>b.append(document.querySelector('header .logo').cloneNode(true)));
const mem={get:k=>{try{return localStorage.getItem(k)}catch{return null}},set:(k,v)=>{try{localStorage.setItem(k,v)}catch{}}};

let H=null,host='',system='',data=null,stage='',view='',uid=0,busy=false,sure='',timer,poll,seq=Math.floor(Math.random()*1e9),rates={},hist=[],uhist={},prev=null,usage=null,read=0,sid=0,servers=[],checks={},me={},copy='';
const waiting={};
window.onNative=(id,text)=>{const f=waiting[id];delete waiting[id];if(f)f(JSON.parse(text))};
const ask=send=>new Promise((ok,no)=>{waiting[++seq]=a=>{if(a.ok)return ok(a.data);const e=new Error(a.error);e.code=a.code;if(e.code==='locked')window.onLock();no(e)};send(seq)});
const api=(op,args)=>ask(id=>window.Native.call(id,op,JSON.stringify(args||{})));
const panel=(command,args)=>api('panel',{server:sid,command,data:args||{}});
const tz=()=>new Date().getTimezoneOffset();
const say=t=>{if(!t)return;$('msg').hidden=false;$('msg').textContent=t;clearTimeout(timer);timer=setTimeout(()=>$('msg').hidden=true,5000)};
const fail=(id,t)=>{$(id).hidden=!t;$(id).textContent=t||''};
const status=(t,c='')=>{$('state').textContent=t;$('state').className=c};
function lock(on){busy=on;document.querySelectorAll('main button,main select,#refresh,#home').forEach(b=>b.disabled=on)}

// ---------- Formatos ----------
const num=(n,d)=>n.toLocaleString('es',{maximumFractionDigits:d});
const bytes=b=>b<1e3?num(b,0)+' B':b<1e6?num(b/1e3,0)+' KB':b<1e9?num(b/1e6,b<1e7?1:0)+' MB':num(b/1e9,2)+' GB';
const speed=b=>{const s=b*8;return s<1e6?[num(s/1e3,0),'kbps']:[num(s/1e6,1),'Mbps']};
const spd=b=>speed(b).join(' ');
const date=t=>new Date(t).toLocaleString('es',{dateStyle:'medium',timeStyle:'short'});
const left=s=>s<=0?'Sin días':s<3600?'Menos de 1 hora':s<86400?Math.floor(s/3600)+' h restantes':Math.floor(s/86400)+(s<172800?' día restante':' días restantes');
const NAMES={ACTIVE:'Activo',SUSPENDED:'Suspendido',EXPIRED:'Vencido'};
const state=u=>u.reason==='quota'?'Sin datos este mes':u.reason==='panic'?'Suspendido por pánico':NAMES[u.status]||esc(u.status);
const hidden=()=>mem.get('hide')!=='0';
const ip=()=>hidden()?'•••.•••.•••.•••':host;
const address=()=>data.address||host;
const limit=()=>data.limit?data.limit+' a la vez':'Sin límite';
const kpi=list=>list.map(([v,t])=>`<div class="card"><small>${t}</small><b>${v}</b></div>`).join('');
const rows=list=>list.map(([a,b])=>`<dt>${a}</dt><dd>${esc(b)}</dd>`).join('');

// ---------- Gráficos ----------
function nice(max){const p=10**Math.floor(Math.log10(max||1));return [1,2,5,10].map(x=>x*p).find(x=>x>=max)||1}
function columns(id,days,o={}){const el=$(id),w=el.clientWidth;if(!w)return;const fmt=o.fmt||bytes,h=120,top=nice(Math.max(...days.map(d=>d[0]),o.min||1e6)),lab=fmt(top),x0=8+lab.length*6.6,n=days.length,slot=(w-x0)/n,bw=Math.min(24,slot-2),y=v=>96-(v/top)*84;
 el.setAttribute('viewBox',`0 0 ${w} ${h}`);const now=new Date();const at=i=>{const d=new Date(now);d.setDate(d.getDate()-(n-1-i));return d.toLocaleDateString('es',{day:'numeric',month:'short'})};
 el.innerHTML=`<path d="M${x0} 12H${w}M${x0} 96H${w}" stroke="var(--line)"/><text x="0" y="16">${lab}</text><text x="0" y="100">0</text>`+days.map(([v],i)=>{const x=x0+i*slot+(slot-bw)/2,t=y(v),r=Math.min(4,bw/2,96-t);return `<rect data-i="${i}" x="${x0+i*slot}" y="0" width="${slot}" height="104" fill="transparent"/>`+(v?`<path pointer-events="none" d="M${x} 96V${t+r}q0 ${-r} ${r} ${-r}h${bw-2*r}q${r} 0 ${r} ${r}V96z" fill="var(--data)"/>`:'')}).join('')+`<text x="${x0}" y="115">${at(0)}</text><text x="${w}" y="115" text-anchor="end">hoy</text>`;
 const tip=$(id+'tip'),show=i=>tip.textContent=`${i===n-1?'Hoy':at(i)}: `+(o.fmt?fmt(days[i][0]):`${bytes(days[i][0])} de bajada, ${bytes(days[i][1])} de subida`);show(n-1);
 el.onpointerdown=el.onpointermove=e=>{const r=e.target.dataset?.i;if(r!==undefined)show(+r)}}
function line(id,vals,o={}){const el=$(id),w=el.clientWidth;if(!w)return;const top=o.fmt?nice(Math.max(...vals,o.min)):nice(Math.max(...vals.map(v=>v*8),1e5))/8,lab=(o.fmt||spd)(top),n=o.fmt?Math.max(vals.length,2):60,x=i=>w-6-(vals.length-1-i)*(w-6)/(n-1),y=v=>100-(v/top)*76;
 el.setAttribute('viewBox',`0 0 ${w} 120`);const pts=vals.map((v,i)=>`${x(i).toFixed(1)} ${y(v).toFixed(1)}`);
 el.innerHTML=`<path d="M0 24H${w}M0 100H${w}" stroke="var(--line)"/><text x="0" y="18">${lab}</text><text x="0" y="116">${o.from||'hace 5 min'}</text><text x="${w}" y="116" text-anchor="end">ahora</text>`+(pts.length>1?`<path d="M${pts.join('L')}L${x(vals.length-1)} 100L${x(0)} 100z" fill="var(--data)" opacity=".1"/><path d="M${pts.join('L')}" fill="none" stroke="var(--data)" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"/>`:'')+(pts.length?`<circle cx="${x(vals.length-1)}" cy="${y(vals.at(-1))}" r="4" fill="var(--data)" stroke="var(--card)" stroke-width="2"/>`:'')}

// ---------- Navegación ----------
function route(){const h=location.hash.slice(1),was=view;
 if(stage==='panel'){view=['usuarios','nuevo','usuario','alertas','ajustes'].includes(h)?h:'resumen';if(view==='usuario'&&!data.users.some(u=>u.id===uid))view='usuarios'}
 else if(stage==='home')view=['agregar','perfil','servidores'].includes(h)?h:PAGES[h.split('/')[0]]?h:'ahora';
 else view=stage;
 const page=stage==='home'&&PAGES[view.split('/')[0]];VIEWS.forEach(v=>$('v-'+v).hidden=page?v!=='page':v!==view);const inside=stage==='panel',home=stage==='home',sub=home&&(!page||!!page.title);
 document.querySelector('nav').hidden=!inside&&!home;$('refresh').hidden=!inside&&view!=='servidores';$('top').hidden=!inside&&!sub&&stage!=='setup';$('home').hidden=!inside&&!sub;$('state').hidden=!inside;document.querySelector('header .logo').style.display=inside||sub?'none':'';
 $('where').textContent=inside?servers.find(x=>x.id===sid)?.name||'Servidor':page?.title||(view==='perfil'?'Perfil':sub?'Servidores':'Vigía');
 const tab={nuevo:'usuarios',usuario:'usuarios',agregar:'yo',servidores:'yo',perfil:'yo'}[view]||page?.tab||view;document.querySelectorAll('nav a').forEach(a=>a.hash==='#'+tab?a.setAttribute('aria-current','page'):a.removeAttribute('aria-current'));
 if(was!==view){scrollTo(0,0);sure='';document.querySelectorAll('input[type=password]').forEach(x=>x.value='');if(was==='usuario'){$('cred').hidden=true;$('ctext').textContent=''}}
 if(inside)draw();if(view==='servidores')drawServers();if(view==='perfil')drawProfile();if(page)drawPage(was!==view);window.onView?.()}
function show(s){stage=s;clearTimeout(poll);tabs();route()}
const goto=h=>{if(location.hash==='#'+h)route();else location.hash=h};

// ---------- Conexión e instalación ----------
async function start(){me=await api('session');document.body.classList.toggle('web',!!me.web);if(me.state==='open')return home();$('cloudhelp').hidden=!me.cloud;$('rescuebox').hidden=!me.paper;$('hello').textContent=me.web?'Panel de tu servidor':`Hola, ${me.name}`;$('finger').hidden=!(me.finger&&window.Native.hasFingerprint());show(me.state==='new'?'new':'lock');if(me.state==='locked'&&!$('finger').hidden)finger()}
// Al bloquear se recarga la página: así no queda ningún dato en memoria ni en la pantalla.
window.onLock=()=>{if(['','new','import','lock','cloud','recover'].includes(stage))return;stage='';document.body.hidden=true;location.reload()};
async function home(h=''){me=await api('session');servers=await api('servers');sid=0;data=null;if(me.web)return opened(await api('connect',{id:1}));H=await api('home:home');applyTheme();history.replaceState(null,'','#'+h);show('home');look();freshen();arrive()}
const finger=()=>ask(id=>window.Native.fingerprint(id,false)).then(()=>home()).catch(e=>fail('lerr',e.message));
// Consulta cada servidor de la lista con su propia conexión.
function look(){for(const s of servers){const c=checks[s.id]||(checks[s.id]={});if(c.busy)continue;c.busy=true;api('check',{id:s.id}).then(r=>{checks[s.id]={...r,at:Date.now()}}).catch(e=>{checks[s.id]={error:e.message}}).finally(()=>{if(view==='servidores')drawServers();if(view==='yo')drawPage()})}drawServers()}
async function enter(id){if(busy)return;lock(true);say('Conectando...');try{await opened(await api('connect',{id}))}catch(e){const s=servers.find(x=>x.id===id);if(!s)return;addForm(s);fail('aerr',e.message);$('msg').hidden=true}finally{lock(false)}}
let edit=0;function addForm(s){edit=s?s.id:0;$('atitle').textContent=s?s.name:'Agregar servidor';$('sname').value=s?s.name:'';$('host').value=s?s.host:'';$('port').value=s?s.port:22;$('drop').hidden=!s;$('drop').textContent='Quitar de mi perfil';fail('aerr');goto('agregar')}
async function opened(r){sid=r.id;system=r.system;host=servers.find(x=>x.id===sid).host;read=+(mem.get('read'+sid)||0);$('msg').hidden=true;if(r.state==='ready')await open();else offer(r.state)}
async function open(){prev=null;hist=[];uhist={};take(await panel('status',{tz:tz()}));history.replaceState(null,'','#');show('panel');usual()}
const usual=()=>{if(window.Native.canNotify&&!window.Native.canNotify()&&!mem.get('asked')){mem.set('asked',1);window.Native.askNotify()}};
function offer(state){show('setup');$('ilog').hidden=true;$('install').hidden=false;const up=state==='outdated';$('ititle').textContent=up?'Actualización disponible':'Preparar servidor';
 $('itext').textContent=up?'Esta versión mejora tu servidor. Se conservan los usuarios; sus conexiones se cortan un momento.':`Conexión correcta con ${system}. Se instalará el panel, los puertos y la protección.`;$('install').textContent=up?'Actualizar':'Instalar';if(state==='running')watch()}
async function install(){lock(true);try{await api('install');watch()}catch(e){say(e.message)}finally{lock(false)}}
function watch(){show('setup');$('install').hidden=true;$('ilog').hidden=false;$('ititle').textContent='Instalando...';$('itext').textContent='Tarda unos minutos. Puedes salir: sigue en el servidor.';let bad=0;
 const id=sid,step=async()=>{if(sid!==id||view!=='setup')return;try{const p=await api('progress');bad=0;$('ilog').textContent=p.log||'Empezando...';$('ilog').scrollTop=1e6;
   if(p.state==='done'){await open();say('Servidor listo');return}
   if(p.state!=='running'){$('ititle').textContent='No se pudo instalar';$('itext').textContent='Revisa las últimas líneas. Puedes volver a intentarlo sin perder nada.';$('install').hidden=false;$('install').textContent='Intentar otra vez';return}
  }catch(e){if(++bad>3)$('itext').textContent=e.message+' Sigo intentando...'}
  poll=setTimeout(step,3000)};step()}

// ---------- Datos ----------
function take(d){const dt=prev?d.clock-prev.clock:0;
 // Con menos de 3 s entre lecturas la velocidad sale falsa: se mantiene la anterior.
 if(!prev||dt<0||dt>=3){let total=0;const next={};
  for(const u of d.users){const p=prev?.users.find(x=>x.id===u.id),ok=p&&dt>0&&u.down>=p.down&&u.up>=p.up,r=ok?[(u.down-p.down)/dt,(u.up-p.up)/dt]:[0,0];next[u.id]=r;total+=r[0]+r[1];if(dt>0)uhist[u.id]=(uhist[u.id]||[]).concat(r[0]+r[1]).slice(-60)}
  if(dt>0)hist=hist.concat(total).slice(-60);rates=next;prev=d}
 for(const u of d.users)rates[u.id]=rates[u.id]||[0,0];
 data=d;status('En línea','ok');window.Native.seen?.(sid,d.lastEvent)}
async function refresh(quiet){if(busy||stage!=='panel')return;const id=sid;if(!quiet)lock(true);
 try{const d=await panel('status',{tz:tz()});if(stage!=='panel'||sid!==id)return;take(d);if(view!=='nuevo'||!quiet)draw()}catch(e){if(stage!=='panel'||sid!==id)return;status('Sin conexión','off');if(!quiet)say(e.message)}finally{if(!quiet)lock(false)}}
async function act(work){if(busy)return;lock(true);try{await work()}catch(e){say(e.message)}
 try{take(await panel('status',{tz:tz()}))}catch{status('Sin conexión','off')}lock(false);if(stage==='panel')route()}

// ---------- Pantallas ----------
function draw(){if(!data)return;const cnt=s=>data.users.filter(u=>u.status===s).length,sum=k=>data.users.reduce((n,u)=>n+u[k],0),news=data.events.filter(e=>e.notify&&e.id>read).length;
 if(view==='alertas'&&data.lastEvent>read){read=data.lastEvent;mem.set('read'+sid,read)}else if(data.lastEvent<read){read=0;mem.set('read'+sid,0)}
 $('badge').hidden=!news||view==='alertas';$('badge').textContent=news>9?'9+':news;
 if(view==='resumen'){const [v,u]=speed(hist.at(-1)||0);$('speed').innerHTML=hist.length?`${v} <small>${u}</small>`:'<small>Midiendo...</small>';line('line',hist);
  $('kpis').innerHTML=kpi([[sum('online'),'Conectados'],[`${cnt('ACTIVE')} <small>de ${data.users.length}</small>`,'Usuarios activos'],[bytes(sum('today')),'Consumo hoy'],[bytes(sum('month')),'Últimos 30 días']]);columns('days',data.days);
  const top=[...data.users].filter(x=>x.today).sort((a,b)=>b.today-a.today).slice(0,5);
  $('topusers').innerHTML=top.map(x=>`<div style="margin:9px 0"><div class="split" style="font-size:14px"><span>${esc(x.name)}</span><b>${bytes(x.today)}</b></div><div class="bar" style="display:block;margin:4px 0"><i style="display:block"><u style="width:${x.today/top[0].today*100}%"></u></i></div></div>`).join('')||'<p class="dim" style="margin:0">Nadie ha usado datos hoy.</p>';
  $('res').innerHTML=[['CPU',data.cpu],['RAM',data.ram],['Disco',data.disk]].map(([n,x])=>`<div class="bar"><span>${n}</span><i><u style="width:${+x}%"></u></i><b>${Math.round(x)}%</b></div>`).join('')}
 if(view==='usuarios'){const q=$('find').value.trim().toLowerCase(),list=data.users.filter(u=>u.name.toLowerCase().includes(q));
  $('users').innerHTML=list.map(u=>`<li><button class="row" data-u="${u.id}"><span><strong>${esc(u.name)}</strong><small class="dot ${esc(u.status)}">${state(u)}${u.trial?', prueba':''}, ${left(u.left).toLowerCase()}</small></span><em>${u.online?spd(rates[u.id][0]+rates[u.id][1]):'Sin conexión'}<small>${bytes(u.today)} hoy</small></em></button></li>`).join('')||`<li class="dim" style="padding:18px 0">${q?'Nadie con ese nombre.':'Todavía no hay usuarios.'}</li>`}
 if(view==='usuario')drawUser();if(view==='resumen')drawExtra();if(view==='usuarios')drawPanic();
 if(view==='alertas'){const on=window.Native.canNotify?.();$('ntext').textContent=on?'Notificaciones activas. Con la app cerrada, el teléfono revisa cada 15 minutos o más. Si no llegan, quita la restricción de batería a Vigía.':'Activa las notificaciones para enterarte con la app cerrada.';$('nbtn').hidden=on;
  $('events').innerHTML=data.events.map(e=>`<li><div class="row"><span><strong>${esc(e.name)}</strong><small>${esc(e.text)}</small></span><em style="color:var(${e.notify?'--bad':'--dim'})">${e.count>1?num(e.count,0)+' veces':'1 vez'}<small>${date(e.at*1000)}</small></em></div></li>`).join('')||'<li class="dim" style="padding:18px 0">Sin alertas. Aquí verás los intentos bloqueados y las cuentas compartidas.</li>'}
 if(view==='ajustes'){if(document.activeElement!==$('limit')){$('limit').innerHTML=[1,2,3,5,data.limit,0].filter((n,i,a)=>a.indexOf(n)===i).map(n=>`<option value="${n}">${n||'Sin límite'}</option>`).join('');$('limit').value=data.limit}
  if(document.activeElement!==$('rname')&&!$('rname').dataset.edit)$('rname').value=servers.find(x=>x.id===sid)?.name||'';if(document.activeElement!==$('domain')&&!$('domain').dataset.edit)$('domain').value=data.address;
  $('sinfo').innerHTML=rows([['Dirección IP',ip()],['Sistema',system],['Puerto SSH',data.ports.ssh],['Puerto HTTP',data.ports.http],['Puerto SSL',data.ports.ssl],['Versión de la app','1.5.3']]);$('forget').textContent=sure==='forget'?'Toca otra vez':'Quitar';drawSettings()}}
function drawServers(){const one=s=>{const c=checks[s.id]||{},d=c.status,st=c.error?['off',c.error]:c.state?['ok',{ready:'En línea',missing:'Sin instalar',outdated:'Actualización disponible',running:'Instalando'}[c.state]]:['','Consultando...'],news=d?d.events.filter(e=>e.notify&&e.id>+(mem.get('read'+s.id)||0)).length:0;
 return `<button class="srv" data-s="${s.id}"${busy?' disabled':''}><strong>${esc(s.name)}</strong><small class="dot ${st[0]}">${esc(st[1])}</small>${d?`<span class="nums"><span><small>Conectados</small><b>${d.users.reduce((n,u)=>n+u.online,0)}</b></span><span><small>Consumo hoy</small><b>${bytes(d.users.reduce((n,u)=>n+u.today,0))}</b></span><span><small>Alertas nuevas</small><b${news?' style="color:var(--bad)"':''}>${news}</b></span></span>`:''}</button>`};
 $('servers').innerHTML=servers.map(one).join('')||'<div class="card">Todavía no tienes servidores. Agrega el primero con su IP y su contraseña.</div>';$('needs').innerHTML=servers.length?'':'<h2 class="out">Con un servidor podrás</h2><ul class="card list">'+[['perfil','Entrar desde cualquier lugar','Tu perfil en la nube, con un enlace seguro'],['alertas','Recibir avisos en segundos','Torrents, cuentas compartidas, topes'],['usuarios','Poner límites','Datos, velocidad, cuentas de prueba'],['ajustes','Bloquear juegos y anuncios','Y un botón de pánico']].map(([i,a,c])=>`<li class="row"><span class="q">${svg(i)}</span><span><strong>${a}</strong><small>${c}</small></span><em class="dim">Necesita<br>un servidor</em></li>`).join('')+'</ul>'}
function drawProfile(){const has=window.Native.hasFingerprint();$('pname').textContent=me.name;$('usefinger').checked=me.finger;$('usefinger').disabled=!has&&!me.finger;$('fhelp').textContent=has?'Sirve cualquier huella registrada en este teléfono.':'Primero registra tu huella en los ajustes del teléfono.';$('hide').checked=hidden();document.querySelectorAll('#themes button').forEach(b=>b.setAttribute('aria-pressed',b.dataset.theme===(H?.lists.prefs?.theme||'dark')));$('battery').hidden=modes().battery;$('papertext').textContent=me.paper?'Ya tienes un código en papel. Si lo perdiste, crea otro.':'Un código en papel para entrar si olvidas tu contraseña.'}
function drawUser(){const u=data.users.find(x=>x.id===uid);if(!u)return;const r=rates[uid]||[0,0],[v,t]=speed(r[0]+r[1]);$('uname').textContent=u.name;
 $('uspeed').innerHTML=!u.online?'<small>Sin conexión</small>':uhist[uid]?`${v} <small>${t}</small>`:'<small>Midiendo...</small>';line('uline',uhist[uid]||[]);
 $('ukpis').innerHTML=kpi([[spd(r[0]),'Bajada'],[spd(r[1]),'Subida'],[bytes(u.today),'Consumo hoy'],[bytes(u.month),'Últimos 30 días']]);
 if(usage?.id===uid)columns('udays',usage.days);
 const al=data.events.filter(e=>e.name===u.name&&e.notify).length;
 $('uinfo').innerHTML=rows([['Estado',state(u)+(u.trial?', de prueba':'')],[u.status==='EXPIRED'?'Venció':'Vence',date(u.expire)],['Tiempo',left(u.left)],['Dispositivos conectados',`${u.online} (${limit().toLowerCase()})`],['Alertas recientes',al]]);
 const b=(a,x,c='')=>`<button class="${c}" data-a="${a}"${busy?' disabled':''}>${x}</button>`;
 $('uacts').innerHTML=b('d30','Renovar 30 días','main')+b('d7','Renovar 7 días')+(u.status==='ACTIVE'?b('suspend','Suspender'):u.status==='SUSPENDED'?b('activate','Activar'):'')+b('reset','Nueva contraseña')+b('delete',sure==='delete'?'Toca otra vez':'Eliminar','bad');
 $('quota').innerHTML=u.quota?`<div class="split"><b>Este mes</b><b>${bytes(u.cycle)} de ${num(u.quota,0)} GB</b></div><div class="meter"><u style="width:${Math.min(100,u.cycle/u.quota/1e7)}%"></u></div><small>Al llegar al tope se suspende hasta el día 1</small>`:`<small>Este mes: ${bytes(u.cycle)}, sin tope</small>`;if($('limits').dataset.for!=uid){$('limits').dataset.for=uid;$('qgb').value=u.quota;$('qspeed').value=u.speed}}
async function loadUsage(){const id=uid;$('udays').innerHTML='';$('udaystip').textContent='';try{const d=await panel('usage',{id,tz:tz()});usage={id,days:d.days};if(view==='usuario')drawUser()}catch{}}
function openUser(id){uid=id;goto('usuario');loadUsage()}
function credentials(name,password,expire){const p=data.ports,a=address();$('ctext').textContent=`Servidor: ${a}\nUsuario: ${name}\nContraseña: ${password}\nVence: ${date(expire)}\nPuertos: SSH ${p.ssh}, HTTP ${p.http}, SSL ${p.ssl}\nDispositivos: ${limit()}\n\nPayload (puerto ${p.http}):\nGET / HTTP/1.1[crlf]Host: ${a}[crlf]Upgrade: websocket[crlf]Connection: Upgrade[crlf][crlf]`;$('cred').hidden=false;scrollTo(0,0)}
// ---------- Acciones ----------
const form=(id,err,work)=>$(id).onsubmit=async e=>{e.preventDefault();if(busy)return;fail(err);lock(true);try{await work()}catch(x){fail(err,x.message)}finally{lock(false)}};
const twice=(a,b)=>{if($(a).value!==$(b).value)throw new Error('Las contraseñas no son iguales')};
form('create','nerr',async()=>{twice('npass','npass2');await api('create',{name:$('nname').value,password:$('npass').value});await home()});
form('unlock','lerr',async()=>{try{await api('unlock',{user:$('wuser').value,password:$('pass').value});await home()}finally{$('pass').value=''}});
form('import','ierr',async()=>{await api('restore',{text:copy,password:$('ipass').value});copy='';await home()});
form('add','aerr',async()=>{$('enter').textContent='Conectando...';try{const r=await api('add',{name:$('sname').value,host:$('host').value,port:Number($('port').value)||0,password:$('password').value});$('sname').value=$('host').value=$('password').value='';$('port').value=22;servers=await api('servers');await opened(r)}finally{$('enter').textContent='Conectar'}});
form('backup','berr',async()=>{const text=await api('backup',{password:$('bpass').value});$('bpass').value='';try{await ask(id=>window.Native.saveFile(id,'vigia-copia.vigia',text));say('Copia guardada')}catch(e){if(e.code!=='cancel')throw e}});
form('change','cerr',async()=>{twice('cnew','cnew2');await api('password',{old:$('cold').value,new:$('cnew').value});$('cold').value=$('cnew').value=$('cnew2').value='';say('Contraseña cambiada. Las copias anteriores siguen con la antigua.')});
form('rename','derr',async()=>{await api('rename',{id:sid,name:$('rname').value});delete $('rname').dataset.edit;servers=await api('servers');route();say('Nombre guardado')});
$('rname').oninput=()=>$('rname').dataset.edit=1;
$('goimport').onclick=async()=>{fail('nerr');try{copy=await ask(id=>window.Native.openFile(id));$('iname').textContent='Escribe la contraseña que tenías al guardarla';fail('ierr');show('import')}catch(e){fail('nerr',e.message)}};
$('noimport').onclick=()=>{copy='';show('new')};$('finger').onclick=()=>{fail('lerr');finger()};
$('wipe').onclick=async()=>{if(sure!=='wipe'){sure='wipe';$('wipe').textContent='Toca otra vez para borrar';return}await api('wipe');try{localStorage.clear()}catch{}$('wipe').textContent='Borrar perfil';fail('lerr');start()};
$('usefinger').onchange=async e=>{const on=e.target.checked;try{me=await ask(id=>on?window.Native.fingerprint(id,true):window.Native.noFingerprint(id))}catch(x){say(x.message)}drawProfile()};
$('locknow').onclick=()=>api('lock').then(window.onLock);
$('goadd').onclick=()=>addForm();$('drop').onclick=async()=>{if(sure!=='drop'){sure='drop';$('drop').textContent='Toca otra vez';return}try{await api('remove',{id:edit});delete checks[edit];await home('servidores')}catch(e){fail('aerr',e.message)}};$('servers').onclick=e=>{const b=e.target.closest('button');if(b)enter(+b.dataset.s)};
$('home').onclick=()=>me.web?api('lock').then(window.onLock):stage==='panel'?home('servidores').catch(e=>say(e.message)):history.length>1?history.back():goto('ahora');$('later').onclick=()=>home('servidores').catch(e=>say(e.message));
$('install').onclick=$('again').onclick=install;$('refresh').onclick=()=>stage==='home'?look():refresh();
$('forget').onclick=async()=>{if(sure!=='forget'){sure='forget';return draw()}try{await api('remove',{id:sid});delete checks[sid];await home('servidores')}catch(e){say(e.message)}};
$('gonew').onclick=()=>{fail('uerr');goto('nuevo')};
$('new').onsubmit=async e=>{e.preventDefault();if(busy)return;fail('uerr');lock(true);
 try{const r=await panel('create',{name:$('name').value.trim().toLowerCase(),...($('kind').value?{trial:true,hours:+$('kind').value}:{days:Number($('days2').value)})});$('name').value='';take(await panel('status',{tz:tz()}));const u=data.users.find(x=>x.name===r.name);lock(false);uid=u.id;view='';history.replaceState(null,'','#usuario');route();loadUsage();credentials(r.name,r.password,u.expire)}
 catch(x){fail('uerr',x.message)}finally{lock(false)}};
$('users').onclick=e=>{const b=e.target.closest('button');if(b)openUser(+b.dataset.u)};
$('uacts').onclick=e=>{const a=e.target.closest('button')?.dataset.a,u=data.users.find(x=>x.id===uid);if(!a||busy||!u)return;
 if(a==='delete'&&sure!=='delete'){sure='delete';return drawUser()}
 sure='';act(async()=>{const d={d7:7,d30:30}[a],r=await panel(d?'renew':a,d?{id:u.id,days:d}:{id:u.id});
  if(a==='reset')credentials(u.name,r.password,u.expire);else say(a==='delete'?u.name+' eliminado':r.message);if(a==='delete')history.replaceState(null,'','#usuarios')})};
$('limit').onchange=e=>{const n=+e.target.value;e.target.blur();act(async()=>{await panel('limit',{limit:n});say('Límite guardado')})};
$('hide').onchange=e=>{mem.set('hide',e.target.checked?'1':'0')};
$('domain').oninput=()=>$('domain').dataset.edit=1;
$('addr').onsubmit=e=>{e.preventDefault();fail('derr');act(async()=>{try{await panel('address',{host:$('domain').value});delete $('domain').dataset.edit;say('Dominio guardado')}catch(x){fail('derr',x.message)}})};
$('find').oninput=draw;$('nbtn').onclick=()=>window.Native.askNotify();window.onNotify=()=>{draw();if(H&&PAGES[view.split('/')[0]])drawPage()};
$('copy').onclick=()=>{window.Native.copy($('ctext').textContent);say('Copiado')};$('share').onclick=()=>window.Native.share($('ctext').textContent);
addEventListener('hashchange',route);addEventListener('resize',()=>{draw();if(PAGES[view.split('/')[0]])drawPage()});
setInterval(()=>{if(!document.hidden)refresh(true)},5000);
setInterval(()=>{if(!document.hidden&&(view==='servidores'||view==='yo'))look()},60000);

// ---------- Lo nuevo del servidor ----------
const modes=()=>{try{return JSON.parse(window.Native.modes())}catch{return {}}};
/** Pide tocar dos veces lo que no se puede deshacer. */
const again=(el,key,text)=>{if(sure===key){sure='';el.textContent=text;return true}sure=key;el.textContent='Toca otra vez';setTimeout(()=>{if(sure===key){sure='';el.textContent=text}},4000);return false};
function drawExtra(){const soon=data.users.filter(u=>u.status==='ACTIVE'&&!u.trial&&u.left<7*86400);
 $('soon').innerHTML=soon.length?`<button class="card row" id="gosoon" style="padding:12px 16px"><span class="q">${svg('clock')}</span><span><strong>${soon.length===1?'1 usuario vence':soon.length+' usuarios vencen'} esta semana</strong><small>${soon.slice(0,3).map(u=>`${esc(u.name)}: ${left(u.left).toLowerCase()}`).join(', ')}</small></span></button>`:'';
 const price=+(H?.lists.prefs?.prices?.[sid]||0),now=new Date(),days=new Date(now.getFullYear(),now.getMonth()+1,0).getDate(),part=(now.getDate()-1+now.getHours()/24)/days;
 $('cost').innerHTML=price?`<div class="card"><div class="split"><b>Gasto del mes</b><b>US$ ${num(price*part,2)}</b></div><div class="meter"><u style="width:${part*100}%"></u></div><small>Calculado con tu precio de US$ ${num(price,2)} al mes. Un servidor apagado también se cobra.</small></div>`:''}
function drawPanic(){const n=data.users.filter(u=>u.status==='ACTIVE').length,p=data.users.filter(u=>u.reason==='panic').length;if(sure!=='panic')$('panic').textContent=n?`Suspender a ${n===1?'1 usuario':n+' usuarios'}`:'Nadie activo';$('panic').disabled=!n||busy;$('calm').hidden=!p;$('calm').textContent=`Volver a activar a ${p}`}
function drawSettings(){if(me.web)return;const c=data.cloud||{},s=servers.find(x=>x.id===sid)||{},up=data.upgrade||{};
 document.querySelectorAll('#blocks input').forEach(i=>i.checked=data.block?.includes(i.dataset.b));$('instant').checked=!!modes().instant;
 $('upstate').textContent=up.state==='running'?'Actualizando el sistema. Tarda unos minutos.':up.state==='failed'?'La última actualización falló. Puedes intentarlo otra vez.':up.reboot?'Hay que reiniciar para terminar de actualizar.':up.state==='done'?'Sistema actualizado.':'';
 if(document.activeElement!==$('usd'))$('usd').value=H.lists.prefs?.prices?.[sid]||'';
 if(!$('nube').contains(document.activeElement))$('nube').innerHTML='<h2>Tu nube</h2>'+(paper?`<p>Este es tu código de papel. Escríbelo en un papel y guárdalo: no se volverá a mostrar.</p><p class="paper">${esc(paper)}</p><button class="main wide" data-do="paper">Ya lo escribí</button>`:!c.on||me.cloudServer!==sid?`<p class="dim">Guarda tu perfil cifrado en este servidor, para abrirlo desde cualquier navegador o teléfono, y recuperarlo si olvidas la contraseña.${c.on?' Este servidor ya guarda otro perfil: se reemplazará por el tuyo.':''}</p><form data-form="cloudon" class="f"><label>Tu contraseña de Vigía<input name="password" type="password" autocomplete="off"></label><button class="main">Activar la nube</button></form>`:
  `<p class="dim">${c.link==='done'?'Entra con tu usuario y contraseña de Vigía en este enlace:':c.link==='running'?'Creando el enlace seguro. Tarda uno o dos minutos.':c.link==='failed'?'No se pudo crear el enlace. Revisa que el puerto 80 esté abierto y, si usas dominio, que apunte a este servidor.':'Tu perfil está guardado. Falta el enlace seguro para entrar desde un navegador.'}</p>${c.link==='done'?`<p style="overflow-wrap:anywhere"><b>${esc(c.url)}</b></p><div class="acts"><button data-do="copylink">Copiar</button><button data-do="sharelink">Compartir</button></div>`:c.link==='running'?'':'<button class="main wide" data-do="link">Crear el enlace</button>'}
  <h2 class="out">Recuperar por correo</h2>${c.mail?`<p class="dim">Los códigos llegan a ${esc(c.mail)}.</p>`:'<p class="dim">Abre una cuenta gratis en resend.com con tu Gmail, crea una clave (API Key) y pégala aquí. Se guarda solo en tu servidor.</p>'}<form data-form="mail" class="f"><label>Tu correo<input name="email" type="email" autocomplete="off" value="${esc(c.mail||'')}"></label><label>Clave de Resend<input name="key" type="password" autocomplete="off"></label><button>${c.mail?'Cambiar':'Probar y guardar'}</button></form><button class="bad wide mt" data-do="cloudoff">Apagar la nube</button>`);
 $('llave').innerHTML='<h2>Entrada con llave</h2>'+(!s.key?'<p class="dim">En vez de la contraseña de root, tu teléfono usa una llave que nadie puede adivinar.</p><button class="wide" data-do="usekey">Crear la llave</button>':`<p class="dim">Este teléfono ya entra con su llave.</p><label class="sw">Cerrar la entrada con contraseña<input type="checkbox" id="only"${s.only?' checked':''}></label><p class="dim nomargin">Antes guarda una copia de seguridad: si pierdes el teléfono sin copia, solo podrás entrar por la consola web de tu proveedor.</p>`)}
let paper='';
const DO={paper(){paper='';drawSettings()},link:()=>act(async()=>{await panel('link');say('Creando el enlace seguro')}),copylink(){window.Native.copy(data.cloud.url);say('Copiado')},sharelink(){window.Native.share(data.cloud.url)},
 cloudoff(a,el){if(again(el,'cloudoff','Apagar la nube'))act(async()=>{await api('cloudoff',{server:sid});me=await api('session');say('Nube apagada y borrada del servidor')})},
 usekey:()=>act(async()=>{await api('usekey',{server:sid});servers=await api('servers');say('Llave creada y probada')})};
const FORMS={cloudon:async f=>{const r=await api('cloudon',{server:sid,password:f.password});paper=r.paper;me=await api('session');document.activeElement.blur();if(r.link!=='done')await panel('link').catch(e=>say(e.message))},
 mail:async f=>{await panel('mail',f);document.activeElement.blur();say('Correo enviado. Revisa tu bandeja.')}};
addEventListener('click',e=>{const g=e.target.closest('[data-go]');if(g&&!busy)return goto(g.dataset.go);const b=e.target.closest('[data-do]');if(b&&!busy)DO[b.dataset.do](b.dataset.arg,b)});
addEventListener('submit',e=>{const f=e.target.closest('[data-form]');if(!f)return;e.preventDefault();const v=Object.fromEntries(new FormData(f));if(stage==='panel')act(()=>FORMS[f.dataset.form](v));else run(()=>FORMS[f.dataset.form](v,e.submitter?.value))});
/** Para lo de la casa: bloquea los botones, muestra el error y vuelve a dibujar. */
async function run(work){if(busy)return;lock(true);try{await work()}catch(e){say(e.message)}lock(false);if(stage==='home'&&PAGES[view.split('/')[0]])drawPage()}
$('soon').onclick=()=>goto('usuarios');
$('panic').onclick=e=>{if(sure==='panic'){sure='';act(async()=>{const r=await panel('panic');say(r.count+' suspendidos')})}else{sure='panic';e.target.textContent='Toca otra vez';setTimeout(()=>{if(sure==='panic'){sure='';draw()}},4000)}};
$('calm').onclick=()=>act(async()=>{const r=await panel('calm');say(r.count+' activos otra vez')});
$('kind').onchange=()=>{const t=!!$('kind').value;$('dayslabel').hidden=t;$('trialhelp').hidden=!t};
$('limits').onsubmit=e=>{e.preventDefault();act(async()=>{await panel('limits',{id:uid,quota:Number($('qgb').value),speed:Number($('qspeed').value)});say('Límites guardados')})};
$('blocks').onchange=()=>act(async()=>{await panel('block',{block:[...document.querySelectorAll('#blocks input:checked')].map(i=>i.dataset.b)});say('Bloqueo guardado')});
$('llave').onchange=e=>act(async()=>{const on=e.target.checked;await api('onlykey',{server:sid,on});servers=await api('servers');say(on?'Ya nadie entra con contraseña':'La contraseña vuelve a servir')});
$('instant').onchange=e=>{window.Native.mode(e.target.checked?'instant':'noinstant')};
$('upgrade').onclick=()=>act(async()=>{await panel('upgrade');say('Actualizando. Puedes seguir usando la app.')});
$('reboot').onclick=e=>{if(again(e.target,'reboot','Reiniciar'))act(async()=>{await panel('reboot');say('Reiniciando. Vuelve en un minuto.')})};
$('price').onsubmit=e=>{e.preventDefault();document.activeElement.blur();act(async()=>{await pref('prices',{...(H.lists.prefs?.prices||{}),[sid]:+$('usd').value||0});say('Precio guardado')})};
form('ubackup','uberr',async()=>{const text=await api('exportusers',{server:sid,password:$('ubpass').value});try{await ask(id=>window.Native.saveFile(id,'vigia-usuarios.vigia',text));say('Copia guardada')}catch(e){if(e.code!=='cancel')throw e}});
$('uimport').onclick=async()=>{fail('uberr');const password=$('ubpass').value;if(!password)return fail('uberr','Escribe la contraseña que tenías al guardar la copia');try{const text=await ask(id=>window.Native.openFile(id));await act(async()=>{const r=await api('importusers',{server:sid,text,password});say(`${r.added} usuarios traídos, ${r.skipped} omitidos`)})}catch(e){if(e.code!=='cancel')fail('uberr',e.message)}};
$('battery').onclick=()=>window.Native.allow('battery');
$('themes').onclick=async e=>{const t=e.target.dataset.theme;if(!t)return;await pref('theme',t).catch(x=>say(x.message));applyTheme();drawProfile()};
const dark=matchMedia('(prefers-color-scheme: dark)');
function applyTheme(){const t=H?.lists.prefs?.theme||mem.get('theme')||'dark';mem.set('theme',t);document.documentElement.dataset.theme=t==='auto'?(dark.matches?'dark':'light'):t;window.Native.theme?.(t)}
dark.onchange=applyTheme;
$('gocloud').onclick=()=>{fail('clerr');show('cloud')};$('nocloud').onclick=()=>show('new');
form('cloudform','clerr',async()=>{await api('cloudopen',{url:$('curl').value,user:$('cuser').value,password:$('cpass').value});await home()});
const recover=async err=>{if(busy)return;fail(err);lock(true);try{const r=await api('recover',{url:$('curl').value,user:$('cuser').value});$('rtext').textContent=`Enviamos un código a ${r.to}. Vence en 10 minutos.`;fail('rerr');show('recover')}catch(e){fail(err,e.message)}finally{lock(false)}};
$('cforgot').onclick=()=>recover('clerr');$('gorecover').onclick=()=>recover('lerr');$('norecover').onclick=()=>start();
form('recover','rerr',async()=>{twice('rpass','rpass2');await api('recovered',{url:$('curl').value,code:$('rcode').value,paper:$('rpaper').value,password:$('rpass').value});await home();say('Contraseña nueva guardada')});
