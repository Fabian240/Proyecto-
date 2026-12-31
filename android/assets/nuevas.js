// Vigía. © 2026 Fabian. Todos los derechos reservados.
// El internet en vivo, el copiloto, lo que usa el micrófono, los juegos cortos y la caja fuerte.
'use strict';

// ---------- El internet en vivo ----------
let netSpan=2,spot2=0,oldNet=null,netFrom=0;
const isSlow=ms=>ms>Math.max(80,(normal()||30)*2.5);
const netData=()=>oldNet?oldNet.p:beats.filter(b=>nowS()-b[0]<netSpan*60);
/** Qué se sabe de ese momento. La causa solo se dice cuando hay un dato que la apoya. */
function moment(t,ms){const s=H.sessions.find(x=>x.s-30<=t&&x.e+90>=t),c=(H.songs||[]).find(x=>x.s-5<=t&&x.e+30>=t),f=flow.filter(x=>Math.abs(x[0]-t)<8).at(-1),down=f?Math.max(0,...Object.values(f[1])):null,out=[];
 if(s)out.push(s.g?`Jugabas ${s.g}`:'La consola estaba encendida');if(c)out.push(`Sonaba ${c.t}`);if(down!==null)out.push(`El cable bajaba ${mbit(down)} Mbps`);
 const bad=ms<0||isSlow(ms);return [out,!bad?'Todo normal.':ms<0&&!modes().wifi?'El celular no está en tu wifi.':down!==null&&down>=(cable()||plan())*.6?'Algo estaba descargando fuerte por el cable: puede ser eso.':'No sé la causa: no tengo un dato que la muestre.']}
function netChart(p,at){const W=360,Hh=300,end=oldNet?p.at(-1)?.[0]||1:nowS(),from=oldNet?p[0]?.[0]||0:end-netSpan*60,X=t=>34+(t-from)/Math.max(1,end-from)*(W-42),top=nice(Math.max(60,...p.map(x=>x[1]))),Y=v=>v<0?14:Hh-26-v/top*(Hh-48);let d='',l=0;for(const [t,v] of p){if(v<0){l=0;continue}d+=`${l&&t-l<(oldNet?.gap||12)?'L':'M'}${X(t).toFixed(1)} ${Y(v).toFixed(1)}`;l=t}
 const lim=Math.max(80,(normal()||30)*2.5),hit=at&&p.length?near2(p,at,1e9):p.at(-1);
 return `<svg class="netlive" id="net" data-from="${from}" data-to="${end}" viewBox="0 0 ${W} ${Hh}" role="img" aria-label="Respuesta de tu internet en milisegundos">${[0,.5,1].map(k=>`<path d="M34 ${Y(top*k)}H${W}" stroke="var(--line)"/><text x="28" y="${Y(top*k)+4}" text-anchor="end">${num(top*k)}</text>`).join('')}${lim<top?`<path d="M34 ${Y(lim)}H${W}" stroke="var(--dim)" stroke-dasharray="3 5"/>`:''}<path d="${d||'M34 0'}" fill="none" stroke="var(--ne)" stroke-width="2" stroke-linejoin="round" stroke-linecap="round"/>${p.filter(x=>x[1]<0).map(x=>`<circle cx="${X(x[0]).toFixed(1)}" cy="14" r="4" fill="var(--bad)"/>`).join('')}${hit?`${at?`<path d="M${X(hit[0]).toFixed(1)} 8V${Hh-26}" stroke="var(--ink)" stroke-width="1.500"/>`:''}<circle cx="${X(hit[0]).toFixed(1)}" cy="${Y(hit[1]).toFixed(1)}" r="5" fill="${hit[1]<0?'var(--bad)':'var(--ne)'}" stroke="var(--page)" stroke-width="2"/>`:''}<text x="34" y="${Hh-6}">${oldNet?clock(from*1000):`hace ${netSpan} min`}</text><text x="${W}" y="${Hh-6}" text-anchor="end">${oldNet?clock(end*1000):'ahora'}</text></svg>`}
PAGES.grafica={tab:'internet',title:'Internet en vivo',draw(){const p=netData(),x=spot2&&p.length?near2(p,spot2,1e9):p.at(-1),good=p.filter(b=>b[1]>=0).map(b=>b[1]),m=x&&moment(...x),bad=x&&(x[1]<0||isSlow(x[1])),saved=list('nets');
 return `<div class="top"><span>${oldNet?first(when(oldNet.at)).replace(/\.$/,''):spot2&&x?clock(x[0]*1000):'Ahora mismo'}</span><span>${p.length?`${p.filter(b=>b[1]<0||isSlow(b[1])).length} saltos o cortes`:'Midiendo'}</span></div><div class="big huge">${!x?'--':x[1]<0?'Sin red':`${x[1]} <small>ms</small>`}</div><p class="${bad?'no':'dim'}">${!x?'El primer dato llega en segundos.':x[1]<0?'No contestó':bad?'Un salto':rate(x[1])[0]}</p>
 ${netChart(p,spot2)}${oldNet?btn('netlive','Volver a en vivo','main wide mt'):`<div class="chips">${[2,10,30].map(n=>`<button data-do="span" data-arg="${n}" aria-pressed="${netSpan===n}">${n} min</button>`).join('')}${spot2?btn('netnow','Ahora',''):''}</div>`}
 ${m?`<div class="last"><b>${esc(m[1])}</b><span>${m[0].length?esc(m[0].join('. '))+'.':'Desliza el dedo sobre la gráfica para ver cada momento.'}</span></div>`:''}
 <div class="nums"><span><small>Normal</small><b>${good.length?median(good)+' ms':'--'}</b></span><span><small>Peor</small><b>${good.length?Math.max(...good)+' ms':'--'}</b></span><span><small>Sin respuesta</small><b>${p.length-good.length}</b></span></div>
 ${oldNet?'':`<h2 class="sec">El cable</h2><div id="live">${liveBox()}</div>${ul([go('pad','Abrir el copiloto','Con el botón ¡Se trabó!','copiloto')])}`}
 ${saved.length?`<h2 class="sec">Lo que quedó guardado</h2>${ul(saved.map((n,i)=>`<li class="row"><button class="who" data-do="netopen" data-arg="${i}"><strong>${first(when(n.at)).replace(/\.$/,'')}</strong><small>${mins(Math.max(1,(n.p.at(-1)[0]-n.p[0][0])/60))}, lo peor ${Math.max(...n.p.map(x=>x[1]))} ms</small></button>${drop('nets',i)}</li>`))}`:''}<p class="dim">Mide cada 2 segundos, desde este celular por wifi, mientras tengas esta pantalla abierta. Al salir queda guardado.</p>`}};
DO.span=n=>{netSpan=+n;spot2=0;drawPage(true)};DO.netnow=()=>{spot2=0;drawPage(true)};DO.netlive=()=>{oldNet=null;spot2=0;drawPage(true)};
DO.netopen=i=>{oldNet=list('nets')[+i];spot2=0;drawPage(true);scrollTo(0,0)};
const netTouch=e=>{const s=e.target.closest?.('#net');if(!s||e.type==='pointermove'&&!e.buttons)return;const r=s.getBoundingClientRect(),a=+s.dataset.from,z=+s.dataset.to,k=((e.clientX-r.left)/r.width*360-34)/318;spot2=a+Math.min(1,Math.max(0,k))*(z-a);paint()};
addEventListener('pointerdown',netTouch);addEventListener('pointermove',netTouch);
/** Guarda lo medido al salir, con pocos puntos para que no pese. */
function keepNet(){const p=beats.filter(b=>b[0]>=netFrom);netFrom=0;if(p.length<15||!H)return;const n=Math.ceil(p.length/300),q=[];for(let i=0;i<p.length;i+=n){const g=p.slice(i,i+n);q.push(g.find(x=>x[1]<0)||g.reduce((a,b)=>b[1]>a[1]?b:a))}
 setList('nets',[{at:Math.floor(p[0][0]),gap:12+n*2,p:q.map(([t,v])=>[Math.floor(t),v])},...list('nets')].slice(0,10)).then(soon).catch(()=>{})}

// ---------- Copiloto ----------
/** Guarda los últimos dos minutos y dice si fue el internet. */
async function stuck(){const at=nowS();let p=beats.filter(b=>at-b[0]<120),before=p.length>=5;for(let i=0;i<3;i++){try{const {ms}=await api('home:pulse');p.push([nowS(),ms])}catch{}if(i<2)await wait(400)}
 const lost=p.filter(b=>b[1]<0).length,top=Math.max(0,...p.map(b=>b[1])),bad=!p.length?null:lost?'down':isSlow(top)?'slow':'fine',f=flow.filter(x=>at-x[0]<120).map(x=>Math.max(0,...Object.values(x[1])));
 const text=!p.length?'No pude medir tu internet.':lost?`Tu internet dejó de contestar ${lost} ${lost===1?'vez':'veces'}. Parece que fue el internet.`:bad==='slow'?`Hubo un salto a ${top} ms. Parece que fue el internet.`:before?`Tu internet estuvo bien (lo peor, ${top} ms). Parece cosa del juego o de su servidor.`:`Ahora tu internet responde bien (${top} ms). No estaba midiendo cuando se trabó, así que no sé qué fue.`;
 await setList('stuck',[{at:Math.floor(at),g:nowOn()?.game||'',bad,text,top,lost,...(f.length?{down:Math.round(Math.max(...f))}:{}),p:p.map(([t,v])=>[Math.floor(t),v])},...list('stuck')].slice(0,60));return text}
DO.stuck=()=>run(async()=>{lastStuck=await stuck()});let lastStuck='';
PAGES.copiloto={tab:'juegos',title:'Copiloto',draw(){readMusic();const c=nowOn(),g=current(),x=games().find(y=>y.name===g),n=x&&chapters(x),p=nowPing(),b=beats.filter(y=>nowS()-y[0]<120).map(y=>y[1]),f=live?.ports.length&&live.hist?.length,all=list('stuck'),sp=g&&spot(g);
 return `<div class="now">${g?cover(g):''}<div><small>${c?since(c):'La consola no está encendida'}</small><h1>${esc(g||'Sin juego')}</h1></div></div>
 <button class="main wide big1" data-do="stuck">¡Se trabó!</button>${lastStuck?`<div class="answer" role="status"><b>${esc(lastStuck)}</b></div>`:'<p class="dim">Tócalo cuando el juego se pegue: guarda los últimos dos minutos de tu internet y te dice si fue eso.</p>'}
 <button class="last" data-go="grafica"><b>${p?p[0]<0?'Sin internet':`${p[0]} ms, ${rate(p[0])[0].toLowerCase()}`:'Midiendo tu internet'}</b><span>${f?`Bajando ${mbit(Math.max(...live.ports.map(y=>y.down)))} Mbps`:'Toca para ver la gráfica'}</span>${b.length>1?spark(b,'ne',60):''}</button>
 <div data-music="bar">${musicBar()}</div>${btn('jugando2','Botones grandes de música','wide mt')}
 ${n?`<h2 class="sec">${x.ch?`Capítulo ${x.ch} de ${n}`:`${n} capítulos`}</h2><p class="dim">${x.ch?n-x.ch?`Te ${n-x.ch===1?'falta':'faltan'} ${n-x.ch} después de este.`:'Es el último.':'Marca por cuál vas.'}</p>${chapterBar(x)}`:''}${sp?`<div class="last mt"><b>Donde quedaste</b><span>${esc(sp.text)}</span></div>`:''}
 ${ul([go('bad','Me salió un error','Qué significa el código','errores'),...(g?[go('ask','Estoy trabado en una parte','Buscar una guía','trabado')]:[])])}
 ${all.length?`<h2 class="sec">Las veces que se trabó</h2>${ul(all.slice(0,12).map((s,i)=>`<li class="row"><span><strong>${first(when(s.at)).replace(/\.$/,'')}</strong><small>${s.g?esc(s.g)+'. ':''}${esc(s.text)}</small></span>${drop('stuck',i)}</li>`))}${btn('claimgo','Usarlo en mi informe para la empresa','wide')}`:''}`}};
DO.jugando2=()=>goto('jugando');DO.claimgo=()=>goto('reclamo');

// ---------- Micrófono ----------
let hearing='',level=0,tones=[],micNote='';
async function hear(who){micNote='';try{await ask(id=>N.mic(id,true));hearing=who;level=0;loud=[];over2=0;N.awake?.(true)}catch(e){hearing='';micNote=e.message}drawPage(true)}
function deaf(){if(!hearing)return;hearing='';N.mic(++seq,false);N.awake?.(false)}
window.onHush=()=>{if(hearing){hearing='';N.awake?.(false);if(stage==='home')drawPage(true)}};
window.onMic=(l,t)=>{if(!hearing)return;level+=(l-level)*(l>level?.5:.12);tones=t;if(hearing==='luces')glow();else nightBeat()};
DO.hear=k=>hear(k);DO.deaf=()=>{deaf();drawPage(true)};
const micHelp=()=>`${micNote?`<p class="no">${esc(micNote)}</p>`:''}<p class="dim">Usa el micrófono solo con esta pantalla abierta. No graba ni envía nada: cuenta qué tan duro suena y lo olvida.</p>`;

// Luces con la música
let tints=['#4a94f0','#1fa97a','#d9803a'],tintOf='',smooth=Array(12).fill(0),peak=12,floor=20;
/** Tres colores vivos de la carátula que está sonando. */
async function tint(){const k=song.cover?'song:'+song.cover:'';if(k===tintOf||!k)return;const d=art(k);if(!d)return;tintOf=k;const img=new Image();img.src=d;try{await img.decode()}catch{return}
 const c=document.createElement('canvas');c.width=c.height=12;const x=c.getContext('2d');x.drawImage(img,0,0,12,12);const a=x.getImageData(0,0,12,12).data,out=[];for(let i=0;i<a.length;i+=4){const [r,g,b]=[a[i],a[i+1],a[i+2]],hi=Math.max(r,g,b),lo=Math.min(r,g,b);out.push([hi?(hi-lo)/hi*Math.min(1,hi/110):0,r,g,b])}
 out.sort((p,q)=>q[0]-p[0]);const pickc=[];for(const [,r,g,b] of out){if(pickc.length===3)break;if(pickc.every(([u,v,w])=>Math.abs(u-r)+Math.abs(v-g)+Math.abs(w-b)>90))pickc.push([r,g,b])}while(pickc.length<3)pickc.push(pickc[0]||[74,148,240]);
 tints=pickc.map(([r,g,b])=>{const k=Math.max(1,150/Math.max(r,g,b,1));return `rgb(${[r,g,b].map(v=>Math.min(255,Math.round(v*k))).join()})`})}
/** Mueve las barras. Sube rápido y baja despacio, sin destellos. */
function glow(){const e=$('lights');if(!e||view!=='luces')return;const hi=Math.max(...tones);floor+=(Math.min(...tones)-floor)*.02;peak=Math.max(12,peak*.995,hi-floor);tones.forEach((v,i)=>{const w=Math.max(0,Math.min(1,(v-floor)/peak));smooth[i]+=(w-smooth[i])*(w>smooth[i]?.45:.14)});
 [...e.querySelectorAll('.lightbars i')].forEach((b,i)=>b.style.transform=`scaleY(${(.03+smooth[i]*.97).toFixed(3)})`);const low=(smooth[0]+smooth[1]+smooth[2])/3,mid=(smooth[4]+smooth[5]+smooth[6])/3,up=(smooth[8]+smooth[9]+smooth[10])/3;[...e.querySelectorAll('.glow')].forEach((g,i)=>{g.style.opacity=(.18+[low,mid,up][i]*.6).toFixed(3)})}
PAGES.luces={tab:'juegos',title:'Luces con la música',draw(){readMusic();if(hearing!=='luces')return `<h1>Luces con la música</h1><p>El celular se vuelve una luz que se mueve con lo que suena en el cuarto, con los colores de la carátula.</p><p class="dim">Apaga la luz, sube el brillo y ponlo de pie junto al TV. Los cambios son suaves, sin destellos.</p>${btn('hear','Empezar','main wide','luces')}${micHelp()}`;
 tint();return `<div id="lights" class="lights" style="--a:${tints[0]};--b:${tints[1]};--c:${tints[2]}"><div class="glow g1"></div><div class="glow g2"></div><div class="glow g3"></div><div class="lightbars">${smooth.map(v=>`<i style="transform:scaleY(${(.03+v*.97).toFixed(3)})"></i>`).join('')}</div><div class="lightsong">${songArt()}<span><b>${named()?esc(song.title):'Escuchando el cuarto'}</b><small>${named()?esc(song.artist||''):'Pon música y se mueve'}</small></span><button class="round" data-do="deaf" aria-label="Terminar">${svg('x')}</button></div></div>`}};
every(3,()=>{if(view==='luces'&&hearing)paint()});

// Modo noche
let loud=[],over2=0,warned=0;
const nightLimit=()=>P().noise||55;
function nightBeat(){const v=Math.round(level),e=$('noise'),now=Date.now();if(v>nightLimit()){over2=over2||now;if(now-over2>1200&&now-warned>15000){warned=now;N.buzz?.(400);say('Está sonando más duro de lo que marcaste')}}else over2=0;
 if(!loud.length||now-loud.at(-1)[0]>=1000){loud=[...loud,[now,v]].slice(-60)}if(e&&view==='noche'){e.textContent=v;const b=$('noisebar'),m=$('noiset');b.style.width=Math.min(100,v)+'%';b.className=v>nightLimit()?'over':'';m.textContent=v>nightLimit()?'Más duro que tu límite':v>nightLimit()-6?'Cerca de tu límite':'Tranquilo';m.className=v>nightLimit()?'no':'dim'}}
PAGES.noche={tab:'juegos',title:'Modo noche',draw(){const l=nightLimit(),on=hearing==='noche',v=Math.round(level);return `<h1>Modo noche</h1>${on?`<div class="big huge" id="noise">${v}</div><p id="noiset" class="dim">Escuchando</p><div class="noise"><u id="noisebar" style="width:${Math.min(100,v)}%"></u><s style="left:${l}%"></s></div><p>Tu límite: <b>${l}</b></p><div class="duo">${btn('noise','Bajar el límite','','-3')}${btn('noise','Subir el límite','','3')}</div>${btn('noisenow','Así de duro está bien','wide')}${modes().tv?`<h2 class="sec">Televisor</h2><p class="dim">${T?.on?`Volumen ${T.volume}`:'Bajar o silenciar desde aquí'}</p><div class="duo">${btn('tvless','Bajar el TV','main')}${btn('tv','Silenciar','','mute')}</div>`:'<p class="dim">Enlaza el televisor en Control para bajarlo desde aquí.</p>'}${btn('deaf','Terminar','wide')}`:`<p>Ponlo cerca de la puerta o de la pared de tu papá. Si suena más duro de lo que marques, el celular vibra y te avisa.</p>${btn('hear','Empezar','main wide','noche')}`}${micHelp()}<p class="dim">El número es aproximado: sirve para comparar en tu cuarto, no es un medidor profesional.</p>`}};
DO.noise=d=>run(()=>pref('noise',Math.max(25,Math.min(95,nightLimit()+ +d))));DO.noisenow=()=>run(async()=>{const v=Math.max(...loud.slice(-10).map(x=>x[1]),level);await pref('noise',Math.max(25,Math.min(95,Math.round(v)+3)));say('Marcado')});
DO.tvless=()=>run(async()=>{for(let i=0;i<3;i++)await tv('quieter');say('Bajé el TV tres puntos')});

// ---------- Radar del wifi ----------
let radar=false,radarMute=false,best=null,audio=null,radarT=0,radarHist=[];
const beep=v=>{if(radarMute||!audio)return;const o=audio.createOscillator(),g=audio.createGain(),t=audio.currentTime;o.frequency.value=440+Math.max(0,v+85)*14;g.gain.setValueAtTime(.12,t);g.gain.exponentialRampToValueAtTime(.001,t+.09);o.connect(g).connect(audio.destination);o.start(t);o.stop(t+.1)};
function radarStep(){clearTimeout(radarT);if(!radar)return;if(view!=='radar'||document.hidden)return radarStop();const v=modes().wifi?N.signal():0;if(v){beep(v);radarHist=[...radarHist,v].slice(-80);if(!best||v>best)best=v;const e=$('rad');if(e){e.firstChild.data=v+' ';$('radt').textContent=bars(v)[0];$('radt').className=bars(v)[1];$('radbar').style.width=radPct(v)+'%';$('radbest').textContent=`Lo mejor que encontré: ${best} dBm, ${bars(best)[0].toLowerCase()}`}}
 radarT=setTimeout(radarStep,v?Math.max(130,1300-radPct(v)*11.500):1500)}
const radPct=v=>Math.max(0,Math.min(100,(v+90)*2)),radarStop=()=>{if(!radar)return;radar=false;clearTimeout(radarT);N.awake?.(false)};
PAGES.radar={tab:'internet',title:'Radar del wifi',draw(){const v=radarHist.at(-1);return `<h1>Radar del wifi</h1>${!modes().wifi?empty('Conéctate al wifi de tu casa.'):radar?`<div class="big huge" id="rad">${v||'--'} <small>dBm</small></div><p id="radt" class="${v?bars(v)[1]:'dim'}">${v?bars(v)[0]:'Buscando'}</p><span class="noise"><u id="radbar" style="width:${v?radPct(v):0}%"></u></span><p class="dim" id="radbest"></p><div class="duo">${btn('radarstop','Terminar','main')}${btn('radarmute',radarMute?'Activar sonido':'Quitar sonido','')}</div>`:`<p>Camina por la casa: pita más rápido y más agudo donde el wifi llega mejor.</p><p class="dim">Muévete despacio. Android tarda unos segundos en actualizar la señal.</p>${btn('radar','Empezar','main wide')}${best?`<p>Lo mejor que encontraste fue ${best} dBm, señal ${bars(best)[0].toLowerCase()}.</p>`:''}`}${ul([go('pin','Mapa del wifi','Guarda la señal de cada cuarto','mapa')])}`}};
PAGES.radar.still=true;
DO.radar=()=>{const A=window.AudioContext||window.webkitAudioContext;audio=audio||(A?new A():null);audio?.resume?.();radar=true;best=null;radarHist=[];N.awake?.(true);drawPage(true);radarStep()};DO.radarstop=()=>{radarStop();drawPage(true)};DO.radarmute=()=>{radarMute=!radarMute;drawPage(true)};

// ---------- Reflejos ----------
let react={s:'',t:0,all:[]},reactT=0;
const scores=()=>P().scores||{},score=(k,v)=>pref('scores',{...scores(),[k]:v});
PAGES.reflejos={tab:'juegos',title:'Reflejos',still:true,draw(){const r=react,m=r.all.length?Math.round(r.all.reduce((a,b)=>a+b,0)/r.all.length):0,b=scores().react;return `<div class="top"><span>${r.all.length?`Intento ${Math.min(5,r.all.length+(r.s==='end'?0:1))} de 5`:'Cinco intentos'}</span><span>${b?`Tu récord: ${b} ms`:'Sin récord todavía'}</span></div><button id="react" class="react ${r.s}"><b>${{'':'Toca para empezar',wait:'Espera...',go:'¡Ya!',early:'Muy pronto',hit:r.all.at(-1)+' ms',end:m+' ms de promedio'}[r.s]}</b><span>${{'':'Cuando se ponga azul, toca lo más rápido que puedas',wait:'Todavía no',go:'',early:'Toca para intentarlo otra vez',hit:'Toca para seguir',end:r.record?'Récord nuevo':'Toca para jugar otra vez'}[r.s]}</span></button><p class="dim">El récord es el promedio de los cinco. La pantalla del celular también tarda un poco, así que sirve para compararte contigo.</p>`},after(){const e=$('react');e.onpointerdown=ev=>{ev.preventDefault();reactTap(ev.timeStamp)};e.onkeydown=ev=>{if((ev.key==='Enter'||ev.key===' ')&&!ev.repeat){ev.preventDefault();reactTap(ev.timeStamp)}}}};
const reactDraw=()=>{if(view==='reflejos')drawPage(true)};
function reactTap(at){const r=react;if(r.s==='wait'){clearTimeout(reactT);r.s='early'}
 else if(r.s==='go'){const ms=Math.max(1,Math.round(at-r.t));r.all.push(ms);r.s='hit';if(r.all.length===5){r.s='end';const m=Math.round(r.all.reduce((a,b)=>a+b,0)/5);if(!scores().react||m<scores().react){r.record=true;score('react',m).then(reactDraw).catch(()=>{})}}}
 else{if(r.s===''||r.s==='end')react={s:'',t:0,all:[]};react.s='wait';reactT=setTimeout(()=>{if(view!=='reflejos'||react.s!=='wait')return;react.s='go';reactDraw();react.t=performance.now();requestAnimationFrame(()=>react.t=performance.now())},1400+Math.random()*2800)}
 reactDraw()}

// ---------- Adivina la carátula ----------
let guessG=null,guessT=0;
/** Canciones y juegos tuyos con imagen conocida. */
const guessPool=()=>{const s=new Map(),g=[];for(const x of H.songs||[])if(x.c&&!s.has(x.t))s.set(x.t,{n:x.t,k:'song:'+x.c,w:'song'});for(const x of games()){const k=keyOf(x.name);if(k)g.push({n:x.name,k,w:'game'})}return [...s.values(),...g]};
const mixUp=a=>{a=[...a];for(let i=a.length-1;i>0;i--){const j=Math.floor(Math.random()*(i+1));[a[i],a[j]]=[a[j],a[i]]}return a};
const guessLeft=()=>Math.max(0,1-(Date.now()-guessG.at)/12000);
async function guessNext(){const g=guessG;clearInterval(guessT);if(g.i>=g.all.length){g.end=true;if(g.points>(scores().guess||0)){g.record=true;await score('guess',g.points).catch(()=>{})}return drawPage(true)}
 const x=g.all[g.i],pool=guessPool().filter(y=>y.n!==x.n),same=mixUp(pool.filter(y=>y.w===x.w)),rest=mixUp(pool.filter(y=>y.w!==x.w));let d='';try{d=arts.get(x.k)||await ask(id=>N.art(id,x.k))}catch{}if(guessG!==g)return;if(!d){g.all.splice(g.i,1);return guessNext()}arts.set(x.k,d);
 g.x=x;g.d=d;g.opts=mixUp([x,...[...same,...rest].slice(0,3)]);g.said='';g.at=Date.now();drawPage(true);guessT=setInterval(()=>{const e=$('gimg');if(view!=='adivina'||!e||g.said)return clearInterval(guessT);const l=guessLeft();e.style.filter=`blur(${(l*26).toFixed(1)}px)`;$('gleft').style.width=l*100+'%';if(!l){clearInterval(guessT);DO.guess('-1')}},100)}
DO.guessstart=()=>{const p=mixUp(guessPool()).slice(0,8);guessG={all:p,i:0,points:0,right:0};guessNext()};
DO.guess=i=>{const g=guessG;if(!g||g.said)return;clearInterval(guessT);const o=g.opts[+i],ok=o?.n===g.x.n,won=ok?10+Math.round(guessLeft()*90):0;g.points+=won;g.right+=ok?1:0;g.said=ok?`Correcto, ${won} puntos`:`Era ${g.x.n}`;g.ok=ok;g.pick=+i;drawPage(true)};DO.guessnext=()=>{guessG.i++;guessNext()};
PAGES.adivina={tab:'juegos',title:'Adivina la carátula',still:true,draw(){const g=guessG,b=scores().guess,n=guessPool().length;if(!g||g.end)return `<h1>${g?`${g.points} puntos`:'Adivina la carátula'}</h1><p>${g?`Acertaste ${g.right} de ${g.i}.${g.record?' Es tu récord.':''}`:'Aparece borrosa y se va aclarando. Entre más rápido aciertes, más puntos.'}</p>${b?`<p class="dim">Tu récord: ${b} puntos</p>`:''}${n<4?empty('Necesito al menos cuatro carátulas tuyas. Escucha música o juega con Vigía abierta y vuelve.'):btn('guessstart',g?'Jugar otra vez':'Empezar','main wide')}<p class="dim">Usa ${n} canciones y juegos tuyos.</p>`;
 if(!g.x)return empty('Preparando las carátulas...');return `<div class="top"><span>${g.i+1} de ${g.all.length}</span><span>${g.points} puntos</span></div><div class="guessbox"><img id="gimg" class="pic" alt="Carátula borrosa" src="${g.d}" style="filter:blur(${g.said?0:26}px)"></div><span class="noise"><u id="gleft" style="width:${g.said?0:100}%"></u></span>${g.said?`<p class="${g.ok?'on':'no'}" role="status"><b>${esc(g.said)}</b></p>`:''}<div class="opts">${g.opts.map((o,i)=>`<button data-do="guess" data-arg="${i}"${g.said?' disabled':''} class="${g.said&&o.n===g.x.n?'main':''}">${esc(o.n)}</button>`).join('')}</div>${g.said?btn('guessnext',g.i+1<g.all.length?'Siguiente':'Ver resultado','main wide mt'):''}`}};

// ---------- Errores de la PS4 ----------
// [código, qué significa, qué hacer, si sale en la página de PlayStation]
const FAULTS=[['CE-34878-0','Hubo un error en el juego o la aplicación, y se cerró.',['Cierra el juego y ábrelo otra vez','Con el juego marcado, botón Options, Buscar actualizaciones','Reinicia la PS4','Si siempre es el mismo juego, guarda tu partida en la nube o una USB, bórralo e instálalo de nuevo'],1],
['CE-30005-8','Falló al leer el disco duro o el disco del juego.',['Saca el disco y límpialo con un paño suave','Reinicia la PS4','Si pasa con juegos descargados, revisa el espacio libre'],1],
['CE-34335-8','La consola no encuentra su disco duro.',['Apágala del todo y desconéctala un minuto','Si sigue igual, llévala a un técnico: el disco puede estar suelto o dañado'],1],
['CE-34788-0','El archivo de la actualización no sirve.',['Reinicia la PS4 y busca la actualización otra vez','Si no, se instala desde una USB con el archivo de la página de PlayStation'],1],
['SU-30746-0','Falló la actualización del sistema.',['Reinicia e intenta otra vez','Si no, se instala desde una USB con el archivo de la página de PlayStation'],0],
['NW-31297-2','No pudo conectarse al wifi.',['Revisa la contraseña del wifi en la PS4','Acércala al router o conéctala por cable'],1,'net'],
['NW-31456-9','No se conecta a PlayStation Network o al servidor del juego.',['Mira si PlayStation está caído','Mira si el juego está en mantenimiento','Espera un rato e intenta otra vez'],1,'net'],
['WS-37397-9','No pudo conectarse al servidor.',['Mira si PlayStation está caído','Prueba el internet de la PS4 en Ajustes, Red'],1,'net'],
['WV-33907-2','El servidor tardó demasiado en contestar.',['Suele ser internet lento o servidor ocupado','Mira la gráfica de tu internet y prueba en unos minutos'],0,'net'],
['WS-37403-7','PlayStation Network está en mantenimiento u ocupado.',['Mira el estado de PlayStation','Casi siempre toca esperar'],0,'net'],
['WS-37337-3','La cuenta puede estar bloqueada o suspendida.',['Busca un correo de PlayStation que lo explique','Escribe al soporte oficial'],0]];
const faultKey=t=>String(t).toUpperCase().replace(/[^A-Z0-9]/g,'');let faultQ='';
const faultHits=q=>{const k=faultKey(q);return k?FAULTS.filter(f=>faultKey(f[0]).includes(k)):FAULTS};
const faultCard=f=>`<div class="card"><small>${f[0]}</small><h2>${f[1]}</h2><ol class="todo">${f[2].map(x=>`<li>${x}</li>`).join('')}</ol>${f[4]?`<div class="duo nomargin">${btn('psnstatus','¿Está caído?','')}<button data-go="grafica">Mi internet</button></div>`:''}${f[3]?'':'<p class="dim nomargin mt">Según guías de jugadores: no pude confirmarlo en la página oficial.</p>'}</div>`;
const faultList=()=>{const all=faultHits(faultQ);return all.length?all.length<3?all.map(faultCard).join(''):ul(all.map(f=>tap('bad',f[0],f[1],'fault',f[0]))):`<p>No tengo ese código anotado, y prefiero no inventar.</p>${btn('faultweb','Verlo en la página de PlayStation','main wide')}`};
PAGES.errores={tab:'juegos',title:'Errores de la PS4',still:true,draw(a){if(a)faultQ=decodeURIComponent(a);return `<h1>¿Qué código salió?</h1><form class="f" data-form="fault"><label>Código<input name="code" id="fcode" autocomplete="off" autocapitalize="characters" placeholder="CE-34878-0" value="${esc(faultQ)}"></label></form><div id="faults">${faultList()}</div>${btn('faultweb','Ver todos en la página de PlayStation','wide mt')}`},after(){$('fcode').oninput=e=>{faultQ=e.target.value;$('faults').innerHTML=faultList()}}};
FORMS.fault=async f=>{faultQ=f.code;document.activeElement?.blur()};DO.fault=c=>{faultQ=c;drawPage(true);scrollTo(0,0)};DO.faultweb=()=>N.go('link','https://www.playstation.com/support/error-codes/ps4/');DO.psnstatus=()=>N.go('psn');

// ---------- Caja fuerte ----------
let box=null,boxAt=0,boxShow='';
const boxSet=b=>{box=b;boxAt=nowS()},boxClose=()=>{if(!box&&!boxShow)return;box=null;boxShow='';api('boxclose').catch(()=>{})};
const boxRun=w=>run(async()=>{try{await w()}catch(e){if(e.code==='box'){box=null;boxShow=''}throw e}});
const KINDS=['Códigos de recuperación de PSN','Códigos de respaldo de Google','IMEI del celular','Serial de la PS4'];
PAGES.caja={tab:'yo',title:'Caja fuerte',still:true,draw(){if(!box)return `<h1>Caja fuerte</h1><p>Aquí guardas lo que necesitarías si pierdes el celular: códigos de respaldo, IMEI, seriales.</p><form class="f" data-form="boxopen">${field('password','Tu contraseña de Vigía','type="password"')}<button class="main">Abrir</button></form>${me.finger&&N.hasFingerprint()?btn('boxfinger','Abrir con huella','wide mt'):''}<p class="dim mt">Se guarda cifrada en este teléfono y viaja en tu copia de seguridad. Se cierra sola a los dos minutos.</p>`;
 return `<h1>Caja fuerte</h1>${ul(box.map(x=>`<li class="row"><button class="who" data-do="boxshow" data-arg="${x.id}" aria-expanded="${boxShow===x.id}"><strong>${esc(x.name)}</strong>${boxShow===x.id?`<span class="secret">${esc(x.secret)}</span>`:'<small>Toca para verlo</small>'}</button><button class="icon" data-do="boxdrop" data-arg="${x.id}" aria-label="Borrar ${esc(x.name)}">${svg('x')}</button></li>`))||empty('Todavía no hay nada.')}
 <h2 class="sec">Guardar algo</h2><form class="f" data-form="boxsave"><div class="chips">${KINDS.map(k=>`<button type="button" data-do="boxkind" data-arg="${k}">${k}</button>`).join('')}</div>${field('name','Nombre','maxlength="60"')}<label>Lo que quieres guardar<textarea name="secret" maxlength="2000" autocapitalize="none" spellcheck="false"></textarea></label><button class="main">Guardar</button></form><p class="dim mt">El IMEI sale marcando *#06# en el teléfono. No guardes aquí la contraseña de Vigía.</p>${btn('boxlock','Cerrar la caja','wide')}`}};
FORMS.boxopen=async f=>{try{boxSet(await api('boxopen',{password:need(f.password,'Escribe tu contraseña')}));document.activeElement?.blur()}finally{const e=document.querySelector('[data-form=boxopen]');e?.reset()}};
DO.boxfinger=()=>run(async()=>{try{await ask(id=>N.fingerprint(id,false))}catch(e){if(e.code==='cancel')return;throw e}boxSet(await api('box'))});
FORMS.boxsave=async f=>{try{boxSet(await api('boxsave',f))}catch(e){if(e.code==='box')box=null;throw e}done('Guardado en la caja')};
DO.boxkind=k=>{const f=document.querySelector('[data-form=boxsave]');f.elements.name.value=k;f.secret.focus()};DO.boxshow=id=>{boxShow=boxShow===id?'':id;drawPage(true)};DO.boxlock=()=>{boxClose();drawPage(true)};
DO.boxdrop=(id,el)=>{if(el.dataset.sure)return boxRun(async()=>boxSet(await api('boxdrop',{id})));el.dataset.sure=1;say('Toca otra vez para borrarlo');setTimeout(()=>delete el.dataset.sure,4000)};
every(2,()=>{if(box&&nowS()-boxAt>120){boxClose();if(view==='caja')drawPage(true)}});

// ---------- Código de recuperación ----------
let paperCode='';
PAGES.codigo={tab:'yo',title:'Código de recuperación',still:true,draw:()=>paperCode?`<h1>Anótalo en papel</h1><p class="paper card">${paperCode}</p><p>No se vuelve a mostrar. Guárdalo en tu casa, lejos del celular.</p><ul class="todo"><li>Si olvidas la contraseña, te deja poner otra.</li><li>Si pierdes el celular, abre tu copia de seguridad en el nuevo.</li></ul><p class="dim">${modes().copy>=0?'Tu copia diaria ya quedó con este código.':'Haz una copia de seguridad ahora: las anteriores no lo tienen.'}</p>${btn('paperdone','Ya lo anoté','main wide')}`:`<h1>Código de recuperación</h1><p>${me.paper?'Ya tienes uno. Si lo perdiste, crea otro: el de antes deja de servir en este teléfono.':'Un código de 20 letras y números para entrar si olvidas tu contraseña.'}</p><form class="f" data-form="papercode">${field('password','Tu contraseña de Vigía','type="password"')}<button class="main">${me.paper?'Crear otro código':'Crear mi código'}</button></form><p class="dim mt">Quien tenga el código y tu celular puede entrar. Trátalo como una llave.</p>`};
FORMS.papercode=async f=>{paperCode=(await api('paper',{password:need(f.password,'Escribe tu contraseña')})).code;me.paper=true;document.activeElement?.blur()};DO.paperdone=()=>{paperCode='';drawPage(true);history.back()};
const rescueForm=(id,err,op,more)=>form(id,err,async()=>{twice(id+'2',id+'3');await api(op,{code:$(id+'1').value,password:$(id+'2').value,...more()});$(id).reset();await home();say('Contraseña nueva guardada')});
rescueForm('rescue','rserr','rescue',()=>({}));rescueForm('irescue','irerr','restorecode',()=>({text:copy}));

// ---------- Al cambiar de pantalla ----------
let onPage='';
function pageChanged(k){if(k===onPage)return;const old=onPage;onPage=k;if(old==='grafica')keepNet();if(k==='grafica'){netFrom=nowS();spot2=0;oldNet=null}
 if(old==='luces'||old==='noche')deaf();if(old==='radar')radarStop();if(old==='caja')boxClose();if(old==='codigo')paperCode='';if(old==='reflejos'){clearTimeout(reactT);react={s:'',t:0,all:[]}}if(old==='adivina'){clearInterval(guessT);guessG=null}if(old==='copiloto')lastStuck='';if(old==='errores')faultQ='';
 if(/^(grafica|copiloto|tablero)$/.test(old)&&k!=='tablero')N.awake?.(false);if(/^(grafica|copiloto)$/.test(k))N.awake?.(true);micNote=''}
document.addEventListener('visibilitychange',()=>{if(document.hidden){if(onPage==='grafica'){keepNet();netFrom=nowS()}deaf();radarStop()}else if(/^(luces|noche|radar)$/.test(onPage))drawPage(true)});

// Va al final del último archivo: el teléfono contesta tan rápido que antes faltaría algo por cargar.
start().catch(e=>say(e.message));
