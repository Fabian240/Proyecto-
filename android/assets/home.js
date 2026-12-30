// Vigía. © 2026 Fabian. Todos los derechos reservados.
// Las pantallas de la casa: consolas, internet, listas y memoria. H es lo que sabe el teléfono.
'use strict';
const CONSOLES={ps4:['PlayStation 4','Estado y juego'],ps5:['PlayStation 5','Estado y juego'],xone:['Xbox One','Si está encendida'],xseries:['Xbox Series','Si está encendida'],x360:['Xbox 360','Solo si está en la red'],switch:['Nintendo Switch','Solo si está en la red']};
const hm=async(op,args)=>{const r=await api('home:'+op,args);if(r?.consoles)H=r;return r};
const list=k=>H.lists[k]||[];
const setList=(key,value)=>hm('set',{key,value});
const pref=(k,v)=>setList('prefs',{...(H.lists.prefs||{}),[k]:v});
const nowS=()=>Date.now()/1000;
const mins=m=>m<60?`${Math.floor(m)} min`:`${Math.floor(m/60)} h${m%60>=1?` ${Math.floor(m%60)} min`:''}`;
const ago=t=>{const m=(nowS()-t)/60;return m<1?'ahora mismo':m<60?`hace ${Math.floor(m)} min`:m<1440?`hace ${Math.floor(m/60)} h`:`hace ${Math.floor(m/1440)} d`};
const day0=(back=0)=>{const d=new Date();d.setHours(0,0,0,0);d.setDate(d.getDate()-back);return d/1000};
const row=(icon,a,b,right='',go='')=>`<li><${go?`button data-go="${go}"`:'div'} class="row"><span class="q">${svg(icon)}</span><span><strong>${a}</strong><small>${b}</small></span>${right}</${go?'button':'div'}></li>`;
const ul=items=>items.length?`<ul class="card list">${items.join('')}</ul>`:'';
const em=(t,c)=>`<em class="${c}">${t}</em>`;
const btn=(act,t,c='wide',arg='')=>`<button class="${c}" data-do="${act}" data-arg="${esc(arg)}">${t}</button>`;
const median=a=>{const s=[...a].sort((x,y)=>x-y);return s[Math.floor(s.length/2)]};
/** Horas jugadas entre dos momentos, de una consola o de todas. */
const played=(from,to=Infinity,id=0)=>H.sessions.reduce((n,s)=>n+(id&&s.c!==id?0:Math.max(0,Math.min(s.e,to)-Math.max(s.s,from))),0)/3600;
const byGame=(from,id=0)=>{const g={};for(const s of H.sessions){if(id&&s.c!==id||!s.g)continue;const t=Math.max(0,s.e-Math.max(s.s,from));if(t)g[s.g]=(g[s.g]||0)+t/60}return Object.entries(g).sort((a,b)=>b[1]-a[1])};
const isOn=c=>c.on&&nowS()-c.seen<2400;
/** Solo las PlayStation dicen el juego. */
const gameOf=c=>c.game||(c.type[0]==='p'?'Menú principal':'Encendida');
const stateOf=c=>isOn(c)?['Encendida','on']:!c.seen?['Sin revisar','dim']:c.answered?['En reposo','dim']:['Apagada','dim'];
/** Rato seguido de juego en la partida de ahora. */
const streak=c=>{let start=0;for(const s of [...H.sessions].reverse()){if(s.c!==c.id)continue;if(start?s.e<start:nowS()-s.e>2400)break;start=s.s}return start?(nowS()-start)/60:0};
/** Rato en el juego de ahora, sin contar el menú ni otros juegos. */
const inGame=c=>{const s=[...H.sessions].reverse().find(x=>x.c===c.id);return c.game&&s&&s.g===c.game&&nowS()-s.e<=2400?(nowS()-s.s)/60:0};
const since=c=>{const a=streak(c),g=inGame(c);return a<1?'Recién encendida':g>=1&&a-g>=2?`Unos ${mins(g)} en este juego, ${mins(a)} encendida`:`Encendida hace unos ${mins(a)}`};
const lastPing=()=>H.pings.at(-1),lastSpeed=()=>H.speeds.at(-1);
const here=()=>H.devices.filter(d=>d.last>=(H.scanned||0)),fresh=()=>here().filter(d=>!d.known);
const devName=d=>d.label||d.name||'Aparato sin nombre';
const plan=()=>H.lists.prefs?.plan||500;
const rate=ms=>ms<0?['Sin internet','no']:ms<=60?['Bueno','on']:ms<=100?['Regular','warn']:['Alto','no'];
const insight=i=>`<div class="card"><b>${esc(i.title)}</b><p class="dim" style="margin:4px 0 0">${esc(i.why)}</p><p style="margin:6px 0 0">${esc(i.todo)}</p></div>`;
const consoleRow=c=>{const [t,k]=stateOf(c);return row('pad',esc(c.name),esc(isOn(c)?c.type[0]==='p'?gameOf(c):'No dice el juego':c.seen?`Visto ${ago(c.seen)}`:CONSOLES[c.type][0]),em(t,k),'consola/'+c.id)};
const favs=()=>H.lists.prefs?.favs||[];
const star=k=>`<button class="wide" data-do="fav" data-arg="${k}">${svg('star')}${favs().includes(k)?'Quitar de favoritos':'Poner en favoritos'}</button>`;

function drawPage(force){if(!H)return;const [k,arg]=view.split('/'),p=PAGES[k],el=$('v-page');if(!p)return;
 // No se redibuja debajo de quien está escribiendo.
 if(!force&&el.contains(document.activeElement)&&/INPUT|TEXTAREA|SELECT/.test(document.activeElement.tagName))return;
 el.innerHTML=p.draw(arg);p.after?.(arg)}

/** Al abrir la app: mira las consolas y el ping sin que haya que pedirlo. */
let freshening=false;
async function freshen(){if(freshening||!modes().wifi)return;freshening=true;try{if(H.consoles.length)await hm('look');await hm('ping');await hm('home')}catch{}freshening=false;if(stage==='home')drawPage()}
setInterval(()=>{if(!document.hidden&&stage==='home'&&!busy&&(['inicio','casa'].includes(view)||view.startsWith('consola/')))freshen()},60000);

// ---------- Inicio ----------
PAGES.inicio={tab:'inicio',draw(){const h=new Date().getHours(),hi=h<5?'Buenas noches':h<12?'Buenos días':h<19?'Buenas tardes':'Buenas noches';
 const downs=servers.filter(s=>checks[s.id]?.error),on=H.consoles.filter(isOn),sp=lastSpeed(),pg=lastPing(),m=modes();
 const trouble=downs.map(s=>`<button class="hero trouble" data-go="servidores"><span class="split"><span>${svg('servidores')}${esc(s.name)}</span><span class="no">Con problemas</span></span><span class="g">No responde</span><small>${esc(checks[s.id].error)}</small></button>`).join('');
 const heroes=on.map(c=>`<button class="hero" data-go="consola/${c.id}"><span class="split"><span>${svg('pad')}${esc(c.name)}</span><small style="color:#fff">● Encendida</small></span><span class="g">${esc(gameOf(c))}</span><small>${since(c)}</small></button>`).join('');
 const dates=list('dates').map(d=>({...d,left:Math.round((new Date(d.date+'T00:00')-new Date(new Date().toDateString()))/864e5)})).filter(d=>d.left>=0&&d.left<=14).sort((a,b)=>a.left-b.left);
 const fav=favs().map(f=>{if(f[0]==='c'){const c=H.consoles.find(x=>'c'+x.id===f);return c&&!isOn(c)?consoleRow(c):''}const q=SHORT.find(x=>x[0]===f);return q?row(q[1],q[2],q[3],'',q[0]):''}).filter(Boolean);
 const rest=H.consoles.filter(c=>!isOn(c)&&!favs().includes('c'+c.id)).map(consoleRow);
 const srv=servers.filter(s=>!checks[s.id]?.error).map(s=>{const d=checks[s.id]?.status;return row('servidores',esc(s.name),d?`${d.users.reduce((n,u)=>n+u.online,0)} conectados, ${bytes(d.users.reduce((n,u)=>n+u.today,0))} hoy`:'Consultando...',d?em('En línea','on'):'','servidores')});
 return `<h1>${hi}, ${esc(me.name)}</h1>${trouble}${heroes}${H.consoles.length?'':`<button class="hero" data-go="nueva"><span class="split"><span>${svg('pad')}Tu consola</span></span><span class="g">Agrégala para empezar</span><small>PlayStation, Xbox o Nintendo Switch</small></button>`}
 <button class="main wide" data-go="gamer">${svg('bolt')}${m.gamer?'Modo Gamer activo':'Modo Gamer'}</button>
 <div class="kpis"><button class="card" data-go="wifi"><small>Aparatos en tu wifi</small><b>${H.scanned?here().length:'--'}</b><small class="${fresh().length?'warn':''}">${fresh().length?`${fresh().length} por revisar`:H.scanned?`revisado ${ago(H.scanned)}`:'toca para revisar'}</small></button>
 <button class="card" data-go="internet"><small>Tu internet</small><b>${sp?`${num(sp[1],0)} <small style="display:inline">Mbps</small>`:pg&&pg[1]>=0?`${pg[1]} <small style="display:inline">ms</small>`:'--'}</b><small>${sp?`medido ${ago(sp[0])}`:pg?`ping ${ago(pg[0])}`:'toca para medir'}</small></button></div>
 ${fav.length?'<h2 class="out">Favoritos</h2>'+ul(fav):''}${dates.length?ul(dates.slice(0,3).map(d=>row('week',esc(d.title),d.left===0?'Es hoy':d.left===1?'Es mañana':`Faltan ${d.left} días`,'','fechas'))):''}
 ${ul([...rest,...srv])}${H.insights.length?'<h2 class="out">Vigía aprendió</h2>'+insight(H.insights[Math.floor(Date.now()/864e5)%H.insights.length]):''}`}};

// ---------- Casa ----------
const SHORT=[['wifi','wifi','¿Quién está en mi wifi?','Los aparatos conectados'],['internet','resumen','Internet','Ping, velocidad y mejores horas'],['router','router','Mi router','Cortes, cable de la consola y aparatos'],['lento','ask','¿Por qué está lento?','Vigía busca la causa'],['juegos','star','Mis juegos','Jugando, terminados y pendientes'],['fechas','week','Fechas','Estrenos, PS Plus y recordatorios'],['notas','note','Notas','Trucos, claves de partidas, lo que sea'],['gastos','money','Gastos','Juegos y suscripciones'],['semana','resumen','Tu semana','Resumen para compartir'],['logros','cup','Logros','Lo que has conseguido'],['memoria','brain','Memoria de Vigía','Lo que aprendió de tu casa']];
PAGES.casa={tab:'casa',draw:()=>`<div class="split" style="align-items:center"><h1>Casa</h1><button class="link" data-go="nueva">Agregar consola</button></div>${ul(H.consoles.map(consoleRow))||'<div class="card">Agrega tu consola para llevar tu diario de juego.</div>'}
 <h2 class="out">Wifi e internet</h2>${ul(SHORT.slice(0,4).map(([k,i,a,b])=>row(i,a,b,k==='wifi'&&fresh().length?em(fresh().length+' nuevos','warn'):'',k)))}<h2 class="out">Lo tuyo</h2>${ul(SHORT.slice(4).map(([k,i,a,b])=>row(i,a,b,'',k)))}`};

let pick='ps4',found=null,near=null;
PAGES.nueva={tab:'casa',title:'Agregar consola',draw(){const silent=['x360','switch'].includes(pick);return `<p class="dim">¿Qué consola tienes?</p><div class="acts">${Object.entries(CONSOLES).map(([k,[a,b]])=>`<button class="pick" data-do="pick" data-arg="${k}" aria-pressed="${k===pick}">${svg('pad')}<span>${a}<small>${b}</small></span></button>`).join('')}</div>
 <form class="card f mt" data-form="find"><label>Nombre<input name="name" maxlength="40" autocomplete="off" value="${esc(draft.name||CONSOLES[pick][0])}"></label><label>IP de la consola${silent?'':' (opcional)'}<input name="ip" inputmode="decimal" autocomplete="off" placeholder="${silent?'192.168.1.20':'Automático'}" value="${esc(draft.ip||'')}"></label><button class="main">${silent?'Agregar':'Buscar en mi wifi'}</button></form>
 ${silent?`<p class="dim">Esta consola no responde búsquedas. Escribe su IP, que sale en sus ajustes de red, o escógela de la lista de tu wifi.</p>${btn('near','Ver los aparatos de mi wifi')}${near?ul(near.map(d=>`<li><button class="row" data-do="useip" data-arg="${esc(d.ip)}"><span class="q">${svg('ask')}</span><span><strong>${esc(devName(d))}</strong><small>${esc(d.ip)}</small></span></button></li>`)):''}`:''}
 ${found?found.length?'<h2 class="out">Encontré</h2>'+ul(found.map(c=>`<li><button class="row" data-do="addfound" data-arg="${esc(c.ip)}"><span class="q">${svg('pad')}</span><span><strong>${esc(c.name||CONSOLES[pick][0])}</strong><small>${c.on?'Encendida':'En reposo'}, ${esc(c.ip)}</small></span>${em('Agregar','on')}</button></li>`)):'<div class="card">No encontré ninguna. Comprueba que esté encendida o en modo reposo y en el mismo wifi o router que el celular.</div>':''}`}};
let draft={};
const addConsole=async ip=>{await hm('addConsole',{type:pick,name:draft.name||CONSOLES[pick][0],ip});found=null;draft={};lock(false);history.replaceState(null,'','#casa');route();goto('consola/'+H.consoles.at(-1).id)};
DO.pick=k=>{pick=k;found=null;draft={};drawPage(true)};
DO.addfound=ip=>run(()=>addConsole(ip));DO.near=()=>run(async()=>{await hm('scan');near=here()});DO.useip=ip=>{draft={name:document.querySelector('[name=name]').value,ip};drawPage(true)};
FORMS.find=async f=>{draft=f;document.activeElement.blur();if(['x360','switch'].includes(pick)){if(!f.ip)throw new Error('Escribe la IP de la consola');return addConsole(f.ip)}found=await api('home:find',{type:pick,ip:f.ip.trim()})};

PAGES.consola={tab:'casa',title:'Consola',draw(id){const c=H.consoles.find(x=>x.id===+id);if(!c)return '<div class="card">Esa consola ya no está.</div>';const [t]=stateOf(c),on=isOn(c),games=byGame(day0(6),c.id),today=played(day0(),Infinity,c.id)*60,clean=c.cleanEvery?Math.ceil((c.cleaned+c.cleanEvery*86400-nowS())/86400):0;
 return `<h1>${esc(c.name)}</h1><div class="hero"><small>${on?'Jugando ahora':c.seen?`Revisada ${ago(c.seen)}`:'Sin revisar todavía'}</small><span class="g" style="margin-top:4px">${on?esc(gameOf(c)):t}</span><small>${on?since(c):`Hoy: ${mins(today)}`}</small></div>
 <button class="wide" data-do="look">Actualizar</button>
 <div class="card"><div class="split"><b>Diario de juego</b><b>${num(played(day0(6),Infinity,c.id),1)} h</b></div><small>Horas por día, esta semana</small><svg class="chart" id="diary" role="img" aria-label="Horas de juego por día"></svg><div class="tip" id="diarytip"></div></div>
 ${ul(games.slice(0,6).map(([g,m])=>row('pad',esc(g),`${mins(m)} esta semana`)))}
 <div class="card"><h2>Batería del control</h2>${c.padLeft===null?`<p class="dim">Toca cuando termine de cargar y Vigía calculará cuánto le queda.</p>${btn('charged','Ya lo cargué','wide nomargin',c.id)}`:`<div class="big">${mins(c.padLeft)}</div><div class="meter"><u style="width:${Math.min(100,c.padLeft/c.padLife*100)}%"></u></div><p class="dim">Calculado con ${c.padLearned?'lo que duró otras veces':'una duración normal de 5 horas; aprende la tuya cuando se descargue'}. La consola no dice la carga real.</p><div class="acts">${btn('charged','Ya lo cargué','',c.id)}${btn('drained','Se descargó','',c.id)}</div>`}</div>
 <form class="card f" data-form="edit"><h2 class="nomargin">Ajustes</h2><input type="hidden" name="id" value="${c.id}"><label>Nombre<input name="name" maxlength="40" autocomplete="off" value="${esc(c.name)}"></label><label>Meta de juego al día, en minutos (0 es sin meta)<input name="goal" type="number" inputmode="numeric" min="0" max="1440" value="${c.goal}"></label><label>Recordar limpieza cada tantos días (0 es nunca)<input name="cleanEvery" type="number" inputmode="numeric" min="0" max="730" value="${c.cleanEvery}"></label><button>Guardar</button></form>
 <div class="card"><div class="split"><span><b>Limpieza de polvo</b><br><small>${!c.cleanEvery?'Sin recordatorio':clean>0?`Toca en ${clean} días`:'Ya toca limpiarla'}</small></span>${btn('cleaned','Ya la limpié','',c.id)}</div></div>
 <div class="card"><dl>${rows([['Modelo',CONSOLES[c.type][0]],['Versión del sistema',version(c.version)],['IP en tu casa',c.ip||'Automática']])}</dl></div>${star('c'+c.id)}${btn('dropconsole','Quitar consola','bad wide',c.id)}
 <p class="dim">El tiempo es aproximado: cuenta cuando Vigía alcanza a revisar, cada 15 minutos o cada minuto en Modo Gamer. Ninguna consola comparte su temperatura.</p>`},
 after(id){if(H.consoles.some(x=>x.id===+id))columns('diary',[6,5,4,3,2,1,0].map(b=>[played(day0(b),day0(b-1),+id)]),{fmt:v=>num(v,1)+' h',min:1})}};
const version=v=>/^\d{8}$/.test(v||'')?`${+v.slice(0,2)}.${v.slice(2,4)}`:v||'Sin dato';
DO.look=()=>run(()=>hm('look'));DO.charged=id=>run(async()=>{await hm('charged',{id:+id});say('Batería llena anotada')});DO.drained=id=>run(async()=>{await hm('drained',{id:+id});say('Aprendido. La próxima cuenta será más exacta.')});DO.cleaned=id=>run(()=>hm('cleaned',{id:+id}));
DO.dropconsole=(id,el)=>{if(again(el,'dropconsole','Quitar consola'))run(async()=>{await hm('removeConsole',{id:+id});lock(false);history.replaceState(null,'','#casa');route()})};
DO.fav=k=>run(()=>pref('favs',favs().includes(k)?favs().filter(x=>x!==k):[...favs(),k]));
FORMS.edit=async f=>{await hm('editConsole',{id:+f.id,name:f.name,goal:+f.goal,cleanEvery:+f.cleanEvery});document.activeElement.blur();say('Guardado')};

// ---------- Wifi ----------
const KIND={phone:'phone',computer:'computer',tv:'casa',router:'wifi',console:'pad'};
PAGES.wifi={tab:'casa',title:'Mi wifi',draw(){const all=[...H.devices].sort((a,b)=>b.last-a.last||a.ip.localeCompare(b.ip,'es',{numeric:true})),now=new Set(here());
 return `<h1>${H.scanned?`${here().length} aparatos conectados`:'¿Quién está en mi wifi?'}</h1><button class="main wide" data-do="scan">${busy?'Buscando...':'Buscar aparatos'}</button>
 ${fresh().map(d=>`<form class="card f" data-form="device" style="border-color:var(--warn)"><div class="split" style="justify-content:start;align-items:center"><span class="warn">${svg('ask')}</span><span><b>${esc(devName(d))}</b><br><small>Lo vi por primera vez ${ago(d.first)}, ${esc(d.ip)}</small></span></div><input type="hidden" name="key" value="${esc(d.key)}"><label>Ponle nombre (opcional)<input name="label" maxlength="40" autocomplete="off"></label><button>Lo conozco</button></form>`).join('')}
 ${ul(all.filter(d=>d.known).map(d=>`<li><button class="row" data-go="aparato/${encodeURIComponent(d.key)}"><span class="q">${svg(KIND[d.kind]||'ask')}</span><span><strong>${esc(devName(d))}</strong><small>${esc([d.maker,d.model].filter(Boolean).join(' ')||d.ip)}</small></span>${now.has(d)?em('En línea','on'):em(ago(d.last),'dim')}</button></li>`))}
 <p class="dim">Algunos aparatos no dicen su nombre: pónselo una vez y Vigía lo recuerda. Si el router les cambia la dirección, pueden salir como nuevos. Android no deja ver cuántos datos gasta cada uno.</p>${star('wifi')}`}};
PAGES.aparato={tab:'casa',title:'Mi wifi',draw(key){const d=H.devices.find(x=>x.key===decodeURIComponent(key));if(!d)return '<div class="card">Ese aparato ya no está en la lista.</div>';
 return `<h1>${esc(devName(d))}</h1><form class="card f" data-form="device"><input type="hidden" name="key" value="${esc(d.key)}"><label>Nombre<input name="label" maxlength="40" autocomplete="off" value="${esc(d.label)}" placeholder="${esc(d.name)}"></label><button>Guardar</button></form><div class="card"><dl>${rows([['Se presenta como',d.name||'No dice su nombre'],['Marca',d.maker||'No lo dice'],['Modelo',d.model||'No lo dice'],['Dirección',d.ip],['Visto por primera vez',date(d.first*1000)],['Visto por última vez',date(d.last*1000)]])}</dl></div>${btn('dropdevice','Olvidar aparato','bad wide',d.key)}`}};
DO.scan=()=>{if(busy)return;const p=run(async()=>{await hm('scan')});drawPage(true);lock(true);return p};
DO.dropdevice=(key,el)=>{if(again(el,'dropdevice','Olvidar aparato'))run(async()=>{await hm('device',{key,remove:true});lock(false);history.back()})};
FORMS.device=async f=>{await hm('device',f);document.activeElement.blur();say('Guardado')};

// ---------- Router ----------
const CUT={router:['Se reinició el router','Se apagó, se fue la luz o alguien lo reinició.'],fiber:['Se cayó la fibra','El router siguió encendido, pero perdió la señal de la empresa.'],company:['Se cortó la conexión','El router y la fibra siguieron bien: fue la conexión con la empresa.']};
const when=t=>new Date(t*1000).toLocaleString('es-CO',{weekday:'short',day:'numeric',month:'short',hour:'numeric',minute:'2-digit'});
/** Un puerto lento solo importa con la consola encendida: en reposo es normal. */
const slowPort=r=>{const p=r.ports.filter(x=>x.up),c=H.consoles.find(x=>isOn(x)&&Math.abs(x.seen-r.at)<600);return c&&p.length===1&&p[0].mbps<=100?[c,p[0]]:null};
PAGES.router={tab:'casa',title:'Mi router',draw(){const r=H.router,saved=modes().router,slow=r&&slowPort(r),age=r?nowS()-r.at:0;
 return `<h1>Mi router</h1>${r?`<div class="hero"><small>Internet sin cortes</small><span class="g" style="margin-top:4px">${mins(((r.net??r.up)+age*(age<3600))/60)}</span><small>Leído ${ago(r.at)}</small></div>`:'<div class="card">Vigía abre la página de tu router y lee su estado. Solo mira: no cambia nada.</div>'}
 <button class="main wide" data-do="router">${r?'Leer otra vez':'Leer mi router'}</button>
 ${slow?insight({title:`El cable de ${slow[0].name} va a ${slow[1].mbps} Mbps`,why:`Está en ${slow[1].name} y la consola está encendida: debería ir a 1000.`,todo:'Vuelve a conectar el cable en los dos lados o prueba otro puerto. Si sigue igual, cambia el cable por uno Cat 5e o Cat 6.'}):''}
 ${r?`<h2 class="out">Cortes</h2>${ul([...r.cuts].reverse().slice(0,10).map(([t,k])=>row('ask',CUT[k][0],`${CUT[k][1]} Volvió el ${when(t)}`)))||`<div class="card dim">Ninguno desde ${when(r.from)}. Los comparo cada vez que lees el router.</div>`}
 <div class="card"><h2>Estado</h2><dl>${rows([...r.ports.map(p=>[p.name,p.up?`${p.mbps||'--'} Mbps`:'Sin cable']),...(r.cpu>=0?[['Procesador',r.cpu+' %']]:[]),...(r.memory>=0?[['Memoria',r.memory+' %']]:[]),['Router encendido',mins(r.up/60)]])}</dl></div>`:''}
 ${saved?`<div class="card"><b>Contraseña guardada</b><p class="dim">Cifrada en este celular. Vigía la escribe una sola vez cada vez que lees, para no bloquear el router.</p>${btn('routerforget','Olvidar contraseña','wide nomargin')}</div>`:`<form class="card f" data-form="router"><label>Contraseña del router (opcional)<input name="password" type="password" autocomplete="off" autocapitalize="none" maxlength="64"></label><small>Está en la etiqueta, en «Datos de acceso al equipo». Se guarda cifrada en este celular. Sin ella, la escribes tú en la página.</small><button>Guardar</button></form>`}
 <p class="dim">Hecho para el MitraStar GPT-2841GX2X2. No guarda tu IP pública ni las claves del wifi. El router no dice cuántos datos gasta cada aparato.</p>${star('router')}`}};
DO.router=()=>{if(!modes().wifi)return say('Conéctate al wifi de tu casa');window.Native.router()};
DO.routerforget=()=>run(async()=>{await ask(id=>window.Native.routerPassword(id,''));say('Contraseña borrada')});
FORMS.router=async f=>{if(!f.password)throw new Error('Escribe la contraseña del router');await ask(id=>window.Native.routerPassword(id,f.password));document.activeElement.blur();say('Guardada y cifrada')};
window.onRouter=()=>{if(H&&stage==='home')hm('home').then(()=>drawPage()).catch(()=>{})};

// ---------- Internet ----------
let test=null;
const verdict=(ms,mb)=>ms<0?['No hay internet','no']:ms>100||mb!==null&&mb<5?['Mejor espera','no']:ms>60||mb!==null&&mb<15?['Se puede, con algún salto','warn']:['Listo para jugar','on'];
PAGES.internet={tab:'casa',title:'Internet',draw(){const p=lastPing(),s=lastSpeed(),r=p&&rate(p[1]),best=H.insights.find(i=>i.title.startsWith('Tu mejor hora'));
 return `<h1>Internet</h1><div class="card"><div class="split"><div><h2>Ping</h2><div class="big">${p?p[1]<0?'--':p[1]:'--'} <small>ms</small></div></div>${r?`<b class="${r[1]}">${r[0]}</b>`:''}</div><svg class="chart" id="pings" role="img" aria-label="Historial del ping"></svg><small>${p?`Medido ${ago(p[0])} desde este celular`:'Todavía sin medir'}</small>${btn('ping','Medir ping','wide mt')}</div>
 <div class="card"><div class="split"><div><h2>Velocidad de bajada</h2><div class="big">${s?num(s[1],0):'--'} <small>Mbps</small></div></div>${s?`<b>${Math.round(s[1]/plan()*100)} %</b>`:''}</div><div class="meter"><u style="width:${s?Math.min(100,s[1]/plan()*100):0}%"></u></div><small>${s?`Medido ${ago(s[0])}. `:''}Tu plan es de ${plan()} Mbps</small>${btn('speed','Medir velocidad','main wide mt')}<p class="dim nomargin">Gasta hasta 250 MB. Por wifi el celular casi nunca alcanza todo el plan; la consola por cable sí puede.</p></div>
 <div class="card"><h2>Prueba antes de jugar</h2>${test?`<div class="big ${test[1]}">${test[0]}</div><p class="dim">${test[2]}</p>`:'<p class="dim">Mide el ping y la velocidad, y te dice si es buen momento.</p>'}${btn('pretest','Hacer la prueba','wide nomargin')}</div>
 ${best?insight(best):'<div class="card"><h2>Mejores horas</h2><p class="dim nomargin">Con varios días de mediciones te diré a qué horas va mejor.</p></div>'}
 <form class="card f" data-form="plan"><label>Tu plan en Mbps<input name="plan" type="number" inputmode="numeric" min="1" max="10000" value="${plan()}"></label><button>Guardar</button></form>${star('internet')}`},
 after(){const v=H.pings.slice(-60).filter(p=>p[1]>=0);if(v.length)line('pings',v.map(p=>p[1]),{fmt:n=>num(n,0)+' ms',min:60,from:ago(v[0][0])})}};
const speedTest=async()=>{try{return await hm('speed')}catch(e){if(e.code!=='data')throw e;if(sure!=='data'){sure='data';throw new Error(e.message+' Toca otra vez para seguir.')}sure='';return hm('speed',{data:true})}};
DO.ping=()=>run(async()=>{await hm('ping');await hm('home')});DO.speed=()=>run(async()=>{say('Midiendo, unos 6 segundos...');await speedTest();await hm('home');$('msg').hidden=true});
DO.pretest=()=>run(async()=>{say('Midiendo...');const {ms}=await hm('ping'),{mbps}=await speedTest(),v=verdict(ms,mbps);test=[...v,`Ping de ${ms} ms y ${num(mbps,0)} Mbps. El ping dentro de la partida depende del servidor del juego.`];await hm('home');$('msg').hidden=true});
FORMS.plan=async f=>{await pref('plan',+f.plan);document.activeElement.blur()};

let steps=[];
const stepRow=s=>`<li class="step"><span>${s.busy?'<div class="spin"></div>':`<span class="${s.c||'on'}">${svg(s.c==='no'?'x':'ok')}</span>`}</span><span><b>${s.t}</b><small>${s.d||''}</small></span></li>`;
/** Corre pasos uno por uno, mostrándolos. Cada uno devuelve [detalle, color]. */
async function sequence(items){steps=[];for(const [t,work] of items){const s={t,busy:true};steps.push(s);drawPage(true);try{const [d,c]=await work();s.d=d;s.c=c}catch(e){s.d=esc(e.message);s.c='no'}s.busy=false}drawPage(true)}
let answer=null;
PAGES.lento={tab:'casa',title:'¿Por qué está lento?',draw:()=>`<h1>¿Por qué está lento?</h1><p class="dim">Mide por partes: tu wifi, tu proveedor y la velocidad.</p>${btn('why','Buscar la causa','main wide')}${steps.length&&steps.kind!=='gamer'?ul(steps.map(stepRow)):''}${answer?insight(answer):''}`};
DO.why=()=>run(async()=>{answer=null;let r=-1,p=-1,m=null;await sequence([['Tu wifi',async()=>{r=(await hm('router')).ms;return r<0?['El router no contesta esta prueba','warn']:[`El router responde en ${r} ms`,r>30?'no':'on']}],['Tu proveedor',async()=>{p=(await hm('ping')).ms;return p<0?['Sin internet','no']:[`Internet responde en ${p} ms`,p>100?'no':p>60?'warn':'on']}],['La velocidad',async()=>{m=(await speedTest()).mbps;return [`${num(m,0)} de ${plan()} Mbps`,m<plan()*.1?'no':'on']}]]);await hm('home');
 answer=p<0?{title:'No hay internet',why:r>=0?'El router responde, pero no sale a internet.':'Ni el router ni internet responden.',todo:'Apaga el router un minuto y enciéndelo. Si sigue igual, llama a tu proveedor.'}:r>30?{title:'El problema es el wifi',why:`Llegar al router ya tarda ${r} ms; lo normal es menos de 10.`,todo:'Acércate al router, usa la red de 5 GHz o conecta la consola por cable.'}:p>100?{title:'La demora está fuera de tu casa',why:`Tu wifi va bien, pero internet tarda ${p} ms.`,todo:'Mira si alguien está descargando algo grande. Si no, es tu proveedor: prueba más tarde.'}:m!==null&&m<plan()*.1?{title:'Hay poca velocidad',why:`Llegan ${num(m,0)} Mbps de los ${plan()} de tu plan.`,todo:'Puede ser una descarga en otro aparato o que estés lejos del router. Repite la prueba cerca.'}:{title:'Tu internet está bien',why:`Ping de ${p} ms${m!==null?` y ${num(m,0)} Mbps`:''}.`,todo:'Si un juego va lento, lo más probable es que sea el servidor del juego.'}});

// ---------- Modo Gamer ----------
PAGES.gamer={tab:'inicio',title:'Modo Gamer',draw(){const m=modes();return `<div class="mid" style="margin:6px 0 20px"><div style="width:116px;height:116px;border-radius:50%;background:#0b6b69;color:#fff;display:grid;place-items:center;margin:0 auto 16px"><svg class="i" style="width:54px;height:54px" viewBox="0 0 24 24">${ICON.bolt}</svg></div><h1 style="margin-bottom:6px">${m.gamer?'Modo Gamer activo':'Prepárate para jugar'}</h1><p class="dim">${m.gamer?'Miro tu consola y tu ping cada minuto. Termina solo cuando la apagues.':'Busca tu consola, mide tu internet y silencia el celular.'}</p></div>
 ${steps.kind==='gamer'?ul(steps.map(stepRow)):''}${m.gamer?btn('ungame','Terminar Modo Gamer','main wide'):btn('game','Empezar','main wide')}
 ${m.quiet?'':`<div class="card"><h2>Silenciar el celular</h2><p class="dim">Dale permiso a Vigía para usar No molestar. Las llamadas siguen tus ajustes.</p>${btn('quiet','Dar permiso','wide nomargin')}</div>`}
 ${m.nfc?`<div class="card"><h2>Etiqueta NFC</h2><p class="dim">Graba una etiqueta, pégala junto a la consola y acerca el celular desbloqueado para empezar.</p>${btn('tag','Grabar etiqueta','wide nomargin')}</div>`:''}
 <div class="card"><h2>Más rápido</h2><p class="dim nomargin">Desliza desde arriba, toca el lápiz y arrastra «Modo Gamer» a tus botones rápidos. También está en los widgets: mantén pulsada la pantalla de inicio y busca Vigía.</p></div>`}};
DO.game=()=>run(async()=>{window.Native.mode('gamer');const s=[];if(H.consoles.length)s.push(['Consola',async()=>{await hm('look');const c=H.consoles.find(isOn);return c?[`${esc(c.name)} encendida`]:['Aún no está encendida','warn']}]);
 s.push(['Internet',async()=>{const {ms}=await hm('ping');return [ms<0?'Sin internet':`Responde en ${ms} ms`,rate(ms)[1]]}],['Celular en silencio',async()=>modes().quiet?['Hasta que termines']:['Falta darle permiso','warn']]);const p=sequence(s);steps.kind='gamer';await p;await hm('home')});
DO.ungame=()=>{steps=[];window.Native.mode('end');setTimeout(()=>drawPage(true),400)};DO.quiet=()=>window.Native.allow('quiet');
DO.tag=()=>{say('Acerca la etiqueta a la parte de atrás del celular...');ask(id=>window.Native.tag(id)).then(()=>say('Etiqueta lista. Acércala para probar.')).catch(e=>say(e.message))};
addEventListener('hashchange',()=>window.Native.noTag?.());

// ---------- Listas ----------
const STATES={play:'Jugando',todo:'Pendientes',done:'Terminados'};
const drop=(k,i)=>`<button class="icon" data-do="drop" data-arg="${k}/${i}" aria-label="Borrar">${svg('x')}</button>`;
PAGES.juegos={tab:'casa',title:'Mis juegos',draw(){const g=list('games'),names=new Set(g.map(x=>x.name.toLowerCase())),seen=byGame(0).map(x=>x[0]).filter(n=>!names.has(n.toLowerCase())).slice(0,5),time=Object.fromEntries(byGame(0));
 return `<h1>Mis juegos</h1><form class="card f" data-form="game"><label>Juego<input name="name" maxlength="80" autocomplete="off"></label><label>Estado<select name="state">${Object.entries(STATES).map(([k,t])=>`<option value="${k}">${t}</option>`).join('')}</select></label><button class="main">Agregar</button></form>
 ${seen.length?`<h2 class="out">Los vi en tu consola</h2>${ul(seen.map(n=>`<li><button class="row" data-do="addgame" data-arg="${esc(n)}"><span class="q">${svg('pad')}</span><span><strong>${esc(n)}</strong><small>${mins(time[n])}</small></span>${em('Agregar','on')}</button></li>`))}`:''}
 ${Object.entries(STATES).map(([k,t])=>{const some=g.map((x,i)=>[x,i]).filter(([x])=>x.state===k);return some.length?`<h2 class="out">${t}</h2>${ul(some.map(([x,i])=>`<li class="row"><span><strong>${esc(x.name)}</strong><small>${time[x.name]?mins(time[x.name])+' jugados':'Sin tiempo anotado'}</small></span><button data-do="movegame" data-arg="${i}">${k==='todo'?'Empezar':k==='play'?'Terminé':'Otra vez'}</button>${drop('games',i)}</li>`))}`:''}).join('')||'<p class="dim">Agrega el que estás jugando y los que tienes pendientes.</p>'}`}};
FORMS.game=async(v,f)=>{if(!v.name.trim())throw new Error('Escribe el nombre del juego');await setList('games',[...list('games'),{name:v.name.trim(),state:v.state}]);document.activeElement.blur()};
DO.addgame=n=>run(()=>setList('games',[...list('games'),{name:n,state:'play'}]));DO.movegame=i=>run(()=>setList('games',list('games').map((g,k)=>k===+i?{...g,state:{todo:'play',play:'done',done:'play'}[g.state]}:g)));
DO.drop=(arg,el)=>{if(sure!=='d'+arg){sure='d'+arg;say('Toca otra vez para borrar');return}sure='';const [k,i]=arg.split('/');run(()=>setList(k,list(k).filter((x,n)=>n!==+i)))};
PAGES.fechas={tab:'casa',title:'Fechas',draw(){const d=list('dates').map((x,i)=>[x,i]).sort((a,b)=>a[0].date.localeCompare(b[0].date));return `<h1>Fechas</h1><form class="card f" data-form="date"><label>Qué<input name="title" maxlength="80" autocomplete="off" placeholder="Vence PS Plus"></label><label>Cuándo<input name="date" type="date"></label><button class="main">Agregar</button></form>${ul(d.map(([x,i])=>{const n=Math.round((new Date(x.date+'T00:00')-new Date(new Date().toDateString()))/864e5);return `<li class="row"><span class="q">${svg('week')}</span><span><strong>${esc(x.title)}</strong><small>${new Date(x.date+'T00:00').toLocaleDateString('es',{day:'numeric',month:'long',year:'numeric'})}, ${n<0?'ya pasó':n===0?'es hoy':n===1?'es mañana':`faltan ${n} días`}</small></span>${drop('dates',i)}</li>`}))||'<p class="dim">Estrenos, el fin de PS Plus o lo que no quieras olvidar.</p>'}<p class="dim">Te aviso tres días antes, el día anterior y el mismo día.</p>`}};
FORMS.date=async f=>{if(!f.title.trim()||!f.date)throw new Error('Escribe qué es y escoge el día');await setList('dates',[...list('dates'),{title:f.title.trim(),date:f.date}]);document.activeElement.blur()};
PAGES.notas={tab:'casa',title:'Notas',draw:()=>`<h1>Notas</h1><form class="card f" data-form="note"><label>Nota nueva<textarea name="text" maxlength="4000"></textarea></label><button class="main">Guardar</button></form>${list('notes').map((n,i)=>`<div class="card split"><span style="white-space:pre-wrap;overflow-wrap:anywhere">${esc(n.text)}<br><small>${date(n.at*1000)}</small></span>${drop('notes',i)}</div>`).join('')||'<p class="dim">Trucos, misiones, equipos... Solo quedan en este teléfono y en tus copias.</p>'}`};
FORMS.note=async f=>{if(!f.text.trim())throw new Error('La nota está vacía');await setList('notes',[{text:f.text.trim(),at:Math.floor(nowS())},...list('notes')]);document.activeElement.blur()};
const money=n=>num(n,2);
PAGES.gastos={tab:'casa',title:'Gastos',draw(){const c=list('costs'),month=new Date().toLocaleDateString('sv').slice(0,7),year=month.slice(0,4),sum=a=>a.reduce((n,x)=>n+x.price,0);
 return `<h1>Gastos</h1><div class="kpis">${kpi([[money(sum(c.filter(x=>x.every==='month'))+sum(c.filter(x=>x.every==='year'))/12+sum(c.filter(x=>x.every==='once'&&x.date.startsWith(month)))),'Este mes'],[money(sum(c.filter(x=>x.every==='once'&&x.date.startsWith(year)))),`Compras de ${year}`]])}</div><form class="card f" data-form="cost"><label>Qué<input name="title" maxlength="80" autocomplete="off"></label><label>Precio<input name="price" type="number" inputmode="decimal" min="0" step="0.01"></label><label>Se paga<select name="every"><option value="once">Una vez</option><option value="month">Cada mes</option><option value="year">Cada año</option></select></label><button class="main">Agregar</button></form>${ul(c.map((x,i)=>`<li class="row"><span><strong>${esc(x.title)}</strong><small>${{once:date(x.date+'T12:00').split(',')[0],month:'Cada mes',year:'Cada año'}[x.every]}</small></span><b>${money(x.price)}</b>${drop('costs',i)}</li>`))||'<p class="dim">Anota juegos y suscripciones en tu moneda. Lo anual se reparte entre los meses.</p>'}`}};
FORMS.cost=async f=>{if(!f.title.trim()||!(+f.price>0))throw new Error('Escribe qué es y cuánto costó');await setList('costs',[{title:f.title.trim(),price:+f.price,every:f.every,date:new Date().toLocaleDateString('sv')},...list('costs')]);document.activeElement.blur()};

// ---------- Semana, logros y memoria ----------
const week=()=>{const from=day0(6),g=byGame(from),p=H.pings.filter(x=>x[0]>=from&&x[1]>=0).map(x=>x[1]),users=servers.flatMap(s=>checks[s.id]?.status?.users||[]);return {hours:played(from),before:played(day0(13),from),game:g[0],ping:p.length?median(p):null,data:users.length?users.reduce((n,u)=>n+(u.week||0),0):null,days:[6,5,4,3,2,1,0].map(b=>played(day0(b),day0(b-1)))}};
PAGES.semana={tab:'casa',title:'Tu semana',draw(){const w=week();return `<h1>Tu semana</h1><div class="hero"><small>Últimos 7 días</small><span class="g">${num(w.hours,1)} horas de juego</span><small>${w.before?`${num(w.before,1)} h la semana anterior`:'Tu primera semana con Vigía'}</small></div><div class="card"><h2>Horas por día</h2><svg class="chart" id="wdays" role="img" aria-label="Horas por día"></svg><div class="tip" id="wdaystip"></div></div>${ul([w.game?row('pad',esc(w.game[0]),`Lo más jugado, ${mins(w.game[1])}`):'',w.ping!==null?row('wifi',`Ping de ${w.ping} ms`,'Valor normal de la semana'):'',w.data!==null?row('servidores',bytes(w.data),'Usaron tus clientes'):''].filter(Boolean))}${btn('share','Compartir como imagen','main wide')}`},after(){columns('wdays',week().days.map(h=>[h]),{fmt:v=>num(v,1)+' h',min:1})}};
DO.share=()=>run(async()=>{const w=week(),c=document.createElement('canvas');c.width=1080;c.height=1350;const x=c.getContext('2d'),t=(s,X,Y,size,color='#eef1f0',weight=400,max=920)=>{x.font=`${weight} ${size}px system-ui,sans-serif`;x.fillStyle=color;while(x.measureText(s).width>max&&s.length>4)s=s.slice(0,-2).trimEnd()+'…';x.fillText(s,X,Y)};
 x.fillStyle='#121514';x.fillRect(0,0,1080,1350);x.fillStyle='#0b6b69';x.beginPath();x.roundRect(60,190,960,330,44);x.fill();t('Vigía',80,130,58,'#eef1f0',700);x.textAlign='right';t('Mi semana',1000,128,36,'#a0aaa7');x.textAlign='left';
 t('Tiempo de juego',110,275,38,'#d3e8e6');t(`${num(w.hours,1)} horas`,110,385,104,'#fff',700,860);t(w.game?w.game[0]:'Sin juegos vistos',110,465,42,'#d3e8e6',400,860);
 const top=Math.max(...w.days,1);w.days.forEach((h,i)=>{const X=80+i*134,H2=h/top*300;x.fillStyle='#2e3432';x.beginPath();x.roundRect(X,620,96,300,14);x.fill();if(h){x.fillStyle='#338ced';x.beginPath();x.roundRect(X,920-Math.max(H2,14),96,Math.max(H2,14),14);x.fill()}const d=new Date();d.setDate(d.getDate()-6+i);x.textAlign='center';t(d.toLocaleDateString('es',{weekday:'short'}).slice(0,3),X+48,970,30,'#a0aaa7');x.textAlign='left'});
 t(w.ping!==null?`${w.ping} ms`:'Sin medir',80,1130,64,'#eef1f0',700,440);t('Ping normal',80,1180,34,'#a0aaa7');t(w.game?mins(w.game[1]):'0 min',560,1130,64,'#eef1f0',700,440);t('En el más jugado',560,1180,34,'#a0aaa7');t('Tiempos aproximados. Hecho con Vigía.',80,1290,28,'#a0aaa7');
 await ask(id=>window.Native.shareImage(id,c.toDataURL('image/png').split(',')[1]))});
const AWARDS=()=>{const total=played(0),games=new Set(H.sessions.map(s=>s.g).filter(Boolean)).size,done=list('games').filter(g=>g.state==='done').length,best=H.pings.filter(p=>p[1]>0).reduce((m,p)=>Math.min(m,p[1]),999),fast=Math.max(0,...H.speeds.map(s=>s[1])),days=new Set(H.sessions.map(s=>new Date(s.s*1000).toDateString())).size;
 return [['Primera partida','Vigía te vio jugar',total,.01],['Calentando','10 horas de juego',total,10],['Dedicación','50 horas de juego',total,50],['Leyenda','200 horas de juego',total,200],['Explorador','5 juegos distintos',games,5],['Constante','Jugar en 7 días distintos',days,7],['Créditos finales','Terminar un juego',done,1],['Coleccionista','Terminar 10 juegos',done,10],['Reflejos','Ping de 30 ms o menos',best<=30?1:0,1],['Fibra de verdad','Medir 300 Mbps o más',fast,300],['Portero','Reconocer 5 aparatos',H.devices.filter(d=>d.known&&d.label).length,5],['Guardián','Tener un servidor',servers.length,1]]};
PAGES.logros={tab:'casa',title:'Logros',draw(){const a=AWARDS(),n=a.filter(x=>x[2]>=x[3]).length;return `<h1>${n} de ${a.length} logros</h1>${ul(a.sort((x,y)=>(y[2]>=y[3])-(x[2]>=x[3])).map(([t,d,v,g])=>row(v>=g?'cup':'clock',t,d,v>=g?em('Conseguido','on'):em(`${Math.floor(v/g*100)} %`,'dim'))))}`}};
PAGES.memoria={tab:'casa',title:'Memoria',draw:()=>`<h1>Memoria de Vigía</h1><p class="dim">Aprende con cuentas sencillas sobre lo que ve en tu casa. No usa inteligencia artificial y nada sale de este teléfono, salvo en tus copias cifradas.</p>${H.insights.map(insight).join('')||'<div class="card">Todavía estoy aprendiendo. Necesito al menos 5 días de juego y 30 mediciones de ping.</div>'}
 <h2 class="out">Lo que tengo guardado</h2><div class="card"><dl>${rows([['Ratos de juego',H.sessions.length],['Mediciones de ping',H.pings.length],['Mediciones de velocidad',H.speeds.length],['Aparatos vistos',H.devices.length]])}</dl></div>${btn('forget','Borrar lo aprendido','bad wide')}<p class="dim">Borra lo de esta lista. Tus consolas, juegos, notas y gastos se quedan.</p>`};
DO.forget=(a,el)=>{if(again(el,'forget','Borrar lo aprendido'))run(async()=>{await hm('forgetMemory');say('Memoria borrada')})};

// ---------- Buscador ----------
PAGES.buscar={tab:'inicio',title:'Buscar',draw:()=>'<input id="query" type="search" autocomplete="off" placeholder="Consolas, juegos, usuarios, ajustes" aria-label="Buscar"><div id="results" class="mt"></div>',after(){$('query').oninput=results;$('query').focus();results()}};
function results(){const q=$('query').value.trim().toLowerCase(),has=(...t)=>t.join(' ').toLowerCase().includes(q);
 const all=[...H.consoles.map(c=>[c.name+' '+CONSOLES[c.type][0]+' consola',consoleRow(c)]),...SHORT.map(([k,i,a,b])=>[a+' '+b,row(i,a,b,'',k)]),['modo gamer jugar nfc silencio',row('bolt','Modo Gamer','Prepararlo todo para jugar','','gamer')],['perfil apariencia tema oscuro claro huella contraseña copia seguridad batería',row('perfil','Perfil','Apariencia, bloqueo y copias','','perfil')],
  ...servers.map(s=>[s.name+' servidor',row('servidores',esc(s.name),'Servidor','','servidores')]),...servers.flatMap(s=>(checks[s.id]?.status?.users||[]).map(u=>[u.name+' usuario',row('usuarios',esc(u.name),`Usuario en ${esc(s.name)}`,'','servidores')])),...H.devices.map(d=>[devName(d)+' '+d.name+' '+d.maker+' '+d.ip,row(KIND[d.kind]||'ask',esc(devName(d)),'En tu wifi','','aparato/'+encodeURIComponent(d.key))]),
  ...list('games').map(g=>[g.name+' juego',row('star',esc(g.name),STATES[g.state],'','juegos')]),...list('notes').map(n=>[n.text+' nota',row('note',esc(n.text.slice(0,60)),'Nota','','notas')]),...list('dates').map(d=>[d.title+' fecha',row('week',esc(d.title),d.date,'','fechas')])];
 $('results').innerHTML=q?ul(all.filter(([t])=>has(t)).slice(0,30).map(x=>x[1]))||'<p class="dim">Nada con ese nombre.</p>':'<p class="dim">Escribe lo que buscas.</p>'}

document.documentElement.dataset.theme=(t=>t==='auto'?(dark.matches?'dark':'light'):t||'dark')(mem.get('theme'));
if(location.hash)history.replaceState(null,'','#');
start().catch(e=>say(e.message));
