// Vigía. © 2026 Fabian. Todos los derechos reservados.
// La música: lo que suena, mandarla a la PS4, listas que duran lo que uno quiere jugar y la banda sonora de cada partida.
'use strict';

// ---------- Lo que suena ----------
const progress=()=>song.length?Math.min(song.length,(song.progress||0)+(song.playing?Date.now()-(song.at||Date.now()):0)):0,mmss=ms=>`${Math.floor(ms/6e4)}:${String(Math.floor(ms/1e3)%60).padStart(2,'0')}`;
const songArt=(c='')=>!named()?pic('','',c,'music'):song.cover?songPic(song.cover,c):song.art?`<img class="pic ${c}" alt="" src="data:image/jpeg;base64,${song.art}">`:pic('','',c,'music');
const track=()=>named()&&song.length?`<span class="track"><u data-prog style="width:${(progress()/song.length*100).toFixed(1)}%"></u></span>`:'';
const musicText=()=>named()?[song.title,[song.artist,song.device].filter(Boolean).join(' · ')||'Spotify']:song.playing?['Hay música sonando','Toca para ver los botones']:['Poner música','Sigue con lo último de Spotify'];
const musicBar=()=>{const [a,b]=musicText(),off=!song.playing&&!named();return `${track()}<div class="tune">${songArt()}<button class="who" ${off?'data-do="music" data-arg="play"':'data-go="musica"'}><strong>${esc(a)}</strong><small>${esc(b)}</small></button><button class="bare" data-do="music" data-arg="toggle" aria-label="${song.playing?'Pausar':'Poner música'}">${svg(song.playing?'pause':'play')}</button>${off?'':`<button class="bare" data-do="music" data-arg="next" aria-label="Siguiente">${svg('next')}</button>`}</div>`};
/** Suena en otro aparato: los botones van por Spotify y no por este teléfono. */
const away=()=>song.linked&&!song.here&&named(),onConsole=()=>away()&&(song.deviceType==='GameConsole'||/playstation|ps ?[45]|xbox/i.test(song.device||''));
const place=()=>onConsole()?'en la PS4':song.device?`en ${song.device}`:'';
const loved=new Map();
/** Pregunta una vez si la canción está en tus Me gusta. */
const askLove=()=>{const u=song.uri;if(!song.likes||!u||!/:track:/.test(u)||loved.has(u))return;loved.set(u,null);spot0('liked',u).then(v=>{loved.set(u,!!v);paintMusic()}).catch(()=>{})};
const heart=(c='bare')=>{const on=loved.get(song.uri);return named()&&/:track:/.test(song.uri||'')&&song.linked?`<button class="${c}${on?' c-mu':''}" data-do="love" aria-pressed="${!!on}" aria-label="Me gusta">${svg(on?'hearton':'heart')}${c==='bare'?'':'Me gusta'}</button>`:''};
const deckBtn=(k,i,l,c='bare',p)=>`<button class="${c}" data-do="music" data-arg="${k}" aria-label="${l}"${p===undefined?'':` aria-pressed="${p}"`}>${svg(i)}</button>`;
const volume=()=>!song.playing?'':!away()?`<div class="volrow">${deckBtn('quieter','minus','Bajar volumen','')}<span>Volumen del celular</span>${deckBtn('louder','plus','Subir volumen','')}</div>`:song.loud?`<div class="volrow">${deckBtn('quieter','minus','Bajar la música','')}<span>Música al ${song.volume} %</span>${deckBtn('louder','plus','Subir la música','')}</div>`:`<p class="dim">${onConsole()?'La PS4':'Ese aparato'} no deja cambiar su volumen desde aquí.</p>`;
const musicBig=()=>`<div class="album" id="album">${songArt()}</div><div class="songhead"><div><h1>${named()?esc(song.title):song.playing?'Hay música sonando':'Nada sonando'}</h1><p class="dim">${named()?esc([song.artist||'Spotify',!song.here&&song.device?'en '+song.device:''].filter(Boolean).join(', ')):song.playing?'Con estos botones la controlas':'Toca el botón y Spotify sigue con lo último'}</p></div>${heart()}</div>${song.problem?`<p class="dim">${esc(song.problem)}</p>`:''}
 ${named()&&song.length?song.linked&&!song.here?`<input type="range" class="seek" data-seek min="0" max="1000" value="${Math.round(progress()/song.length*1000)}" aria-label="Adelantar la canción">`:track():''}${named()&&song.length?`<div class="times"><span data-now>${mmss(progress())}</span><span>${mmss(song.length)}</span></div>`:''}
 <div class="deck">${away()?deckBtn('shuffle','shuf','Aleatorio','bare'+(song.shuffle?' c-mu':''),!!song.shuffle):''}${deckBtn('prev','prev','Anterior')}${deckBtn('toggle',song.playing?'pause':'play',song.playing?'Pausar':'Seguir','main')}${deckBtn('next','next','Siguiente')}${away()?deckBtn('repeat','rep','Repetir esta canción','bare'+(song.repeat==='track'?' c-mu':''),song.repeat==='track'):''}</div>${volume()}`;
let seeking=false;
const paintMusic=()=>{const was=song.uri;readMusic();if(!document.querySelector('[data-music]')||busy||seeking||swipe)return;askLove();document.querySelectorAll('[data-music]').forEach(e=>{const t=document.createElement('div');t.innerHTML={big:musicBig,bar:musicBar,play:musicPlay}[e.dataset.music]();morph(e,t)});if(view==='musica'&&song.linked&&(was!==song.uri||!queue))readQueue()};
const soonMusic=()=>{setTimeout(paintMusic,450);setTimeout(paintMusic,1700)};
let queue=null,queued='',found2=null;
async function readQueue(){if(queued===song.uri||!named())return;queued=song.uri;try{queue=await spot0('queue')}catch{queue=[]}if(view==='musica')paint()}
DO.music=k=>{readMusic();if(away()&&!/^(louder|quieter)$/.test(k)){const send={shuffle:['shuffle',song.shuffle?'off':'on'],repeat:['repeat',song.repeat==='track'?'off':'track'],toggle:['order',song.playing?'pause':'play']}[k]||['order',k];spot0(...send).then(paintMusic).catch(e=>say(e.message))}
 else if(away()&&song.playing){if(!song.loud)return say(`${onConsole()?'La PS4':'Ese aparato'} no deja cambiar su volumen desde aquí`);spot0('volume',String(song.volume+(k==='louder'?10:-10))).then(paintMusic).catch(()=>say(`${onConsole()?'La PS4':'Ese aparato'} no aceptó el cambio de volumen`))}
 else N.musicDo?.(k);soonMusic()};
DO.love=()=>{const u=song.uri,on=!loved.get(u);if(!song.likes)return say('Conecta Spotify otra vez en Música: el corazón pide un permiso nuevo');loved.set(u,on);paintMusic();spot0(on?'like':'unlike',u).then(()=>say(on?'Guardada en tus Me gusta':'Quitada de tus Me gusta')).catch(e=>{loved.set(u,!on);paintMusic();say(e.message)})};
addEventListener('input',e=>{if(e.target.dataset.seek===undefined)return;seeking=true;const n=document.querySelector('[data-now]');if(n)n.textContent=mmss(e.target.value/1000*song.length)});
addEventListener('change',e=>{if(e.target.dataset.seek===undefined)return;const at=Math.round(e.target.value/1000*song.length);e.target.blur();song.progress=at;song.at=Date.now();spot0('seek',String(at)).catch(x=>say(x.message)).finally(()=>{seeking=false;paintMusic()})});
// Deslizar la carátula cambia de canción.
let swipe=null;
addEventListener('pointerdown',e=>{const a=e.target.closest?.('#album');if(a&&named())swipe={a,x:e.clientX,y:e.clientY}});
addEventListener('pointermove',e=>{if(swipe)swipe.a.style.transform=`translateX(${(e.clientX-swipe.x)*.6}px)`});
const letAlbum=e=>{if(!swipe)return;const d=e.clientX-swipe.x,ok=e.type==='pointerup'&&Math.abs(d)>50&&Math.abs(d)>Math.abs(e.clientY-swipe.y);swipe.a.style.transform='';swipe=null;if(ok)DO.music(d<0?'next':'prev')};
addEventListener('pointerup',letAlbum);addEventListener('pointercancel',letAlbum);
const MUSIC=/^(musica|jugando|copiloto|mezcla)\b/;
every(2,()=>{if(visible()&&document.querySelector('[data-music]'))paintMusic()});
every(8,()=>{if(visible()&&song.linked&&viewIs(MUSIC))spot0('watch').catch(()=>{})});
every(1,()=>{if(!visible()||seeking||!song.playing||!song.length)return;const now=progress(),n=document.querySelector('[data-now]'),s=document.querySelector('[data-seek]');document.querySelectorAll('[data-prog]').forEach(e=>e.style.width=(now/song.length*100).toFixed(1)+'%');if(s)s.value=now/song.length*1000;if(n)n.textContent=mmss(now)});

// ---------- Poner música ----------
/** Pone {uri} o {uris}. En la PS4 pide que Spotify esté abierto allá. */
const putOn=async(what,ok)=>{readMusic();if(!song.linked)throw new Error('Conecta Spotify en Música primero');await spot0('play',JSON.stringify(what));if(ok)say(ok);queued='';soonMusic()};
DO.toconsole=()=>run(async()=>{await spot0('console');say('La música pasó a la PS4');queued='';players=await spot0('devices').catch(()=>players);soonMusic()});
DO.musicplaces=()=>run(async()=>{players=await spot0('devices')});
DO.move=d=>run(async()=>{await spot0('move',d);await wait(900);players=await spot0('devices');soonMusic()});
const where2=()=>!song.linked?'':`<h2 class="sec">Suena en</h2>${players?.length?`<div class="chips">${players.map(d=>`<button data-do="move" data-arg="${esc(d.id)}" aria-pressed="${d.active}">${esc(d.name)}</button>`).join('')}</div>`:players?empty('No veo aparatos. Abre Spotify en la PS4, el TV o el celular.'):''}<div class="duo">${onConsole()?'':btn('toconsole','Poner en la PS4','main')}${btn('musicplaces','Buscar aparatos','')}</div>`;
const songRow=(x,r='')=>`<li class="row">${songPic(x.cover??x.c)}<span><strong>${esc(x.title??x.t)}</strong><small>${esc(x.artist??x.a)}</small></span>${r}</li>`;
const listShelf=(all,act)=>`<div class="shelf">${all.map(l=>`<button data-do="${act}" data-arg="${esc(l.uri)}">${songPic(l.cover)}<small>${esc(l.name)}</small></button>`).join('')}</div>`;
/** Pide las playlists una vez, sin bloquear la pantalla. */
let asked2=false;const needLists=()=>{if(!song.linked||lists||asked2)return;asked2=true;spot0('lists').then(l=>{lists=l;soon()}).catch(()=>{}).finally(()=>setTimeout(()=>asked2=false,20000))};
let asked3=false;const needPlaces=()=>{if(!song.linked||players||asked3)return;asked3=true;spot0('devices').then(d=>{players=d;soon()}).catch(()=>{}).finally(()=>setTimeout(()=>asked3=false,20000))};
PAGES.musica={tab:'ahora',title:'Música',draw(){readMusic();const mine=(H.songs||[]).slice(-6).reverse(),g=current();return `${named()&&song.cover?ambience('song:'+song.cover):''}<div data-music="big">${musicBig()}</div>${song.linked&&(!song.likes||!song.saves)?`<div class="card mt"><b>Conecta Spotify una vez más</b><p class="dim">El corazón, tus Me gusta y las playlists nuevas piden un permiso que tu conexión no tiene.</p>${btn('link','Conectar otra vez','main wide nomargin')}</div>`:''}
 ${where2()}${song.linked?ul([go('pad','Botones grandes para jugar',g?`${esc(g)}`:'Pausa y cambia casi sin mirar','jugando'),go('clock','Juega hasta que acabe la música','Una lista que dura lo que tú escojas','mezcla')]):''}
 ${song.linked&&queue?.length?`<h2 class="sec">Lo que sigue</h2><ul class="list">${queue.map(x=>songRow(x)).join('')}</ul>`:''}
 ${song.linked?`<h2 class="sec">Poner algo</h2><form class="f" data-form="findsong"><div class="inline"><input name="q" maxlength="80" autocomplete="off" placeholder="Artista o canción" aria-label="Artista o canción"><button class="main">Buscar</button></div></form>${found2?ul([...found2.artists.slice(0,3).map(x=>tap('usuarios',esc(x.title),'Artista','start',x.uri,right('Poner'))),...found2.tracks.map(x=>`<li class="row"><button class="who" data-do="start" data-arg="${esc(x.uri)}"><strong>${esc(x.title)}</strong><small>${esc(x.artist)}</small></button>${btn('later','A la cola','',x.uri)}</li>`)])||empty('No encontré nada con ese nombre.'):''}<h2 class="sec">Tus playlists</h2>${lists?lists.length?listShelf(lists.slice(0,18),'start'):empty('No encontré playlists en tu cuenta.'):empty('Buscando tus playlists...')}`:account()}
 ${mine.length?`<h2 class="sec">Lo último que sonó</h2><ul class="list">${mine.map(x=>songRow(x,`<em>${clock(x.s*1000)}</em>`)).join('')}</ul>`:''}
 <h2 class="sec">Al tocar «Voy a jugar»</h2>${P().playlist?`<div class="acts">${btn('playlist','Poner la playlist','')}${btn('noplaylist','Quitarla','')}</div>`:`<form class="f" data-form="playlist">${field('url','Enlace de una playlist','placeholder="https://open.spotify.com/playlist/..." autocapitalize="none"')}<button>Guardar</button></form>`}${ul([sw('playMusic','Poner música al tocarlo','Si no hay playlist, sigue con lo último',P().playMusic)])}
 ${named()&&song.url?btn('opensong','Abrir en Spotify','wide'):''}${song.linked?btn('unlink','Desconectar Spotify','link'):''}`},after(){askLove();needLists();needPlaces();if(song.linked)readQueue()}};
FORMS.findsong=async f=>{found2=await spot0('search',need(f.q,'Escribe un artista o una canción'));document.activeElement?.blur()};
DO.later=u=>run(async()=>{await spot0('later',u);queued='';say('Va después de esta')});

// ---------- Botones grandes ----------
const gameList=g=>(P().gameLists||{})[g];
const musicPlay=()=>`<h1>${named()?esc(song.title):'Nada sonando'}</h1><p class="dim">${named()?esc([song.artist,place()].filter(Boolean).join(', ')):'Toca Seguir y Spotify continúa con lo último'}</p><div class="giant"><button class="main" data-do="music" data-arg="toggle">${svg(song.playing?'pause':'play')}${song.playing?'Pausar':'Seguir'}</button><button data-do="music" data-arg="next">${svg('next')}Siguiente</button>${heart('')||`<button data-do="music" data-arg="prev">${svg('prev')}Anterior</button>`}</div>${volume()}`;
PAGES.jugando={tab:'juegos',title:'Música para jugar',draw(){readMusic();const g=current(),l=g&&gameList(g);return `${named()&&song.cover?ambience('song:'+song.cover):''}${g?`<div class="top"><span>${nowOn()?'Jugando':'Lo último que jugaste'}</span><span>${esc(g)}</span></div>`:''}<div data-music="play">${musicPlay()}</div>${g?l?`${btn('gamemusic',`Poner «${esc(l.name)}»`,'wide',g)}${ul([go('music','Cambiar la música de este juego',esc(l.name),'lista/'+encodeURIComponent(g))])}`:ul([go('music','Escoger música para este juego','Una de tus playlists','lista/'+encodeURIComponent(g))]):''}`},after:askLove2};
function askLove2(){askLove()}
DO.gamemusic=g=>run(()=>putOn({uri:gameList(g).uri,console:!!ps()},`Va la música de ${g}`));
PAGES.lista={tab:'juegos',title:'Música del juego',draw(a){readMusic();const g=decodeURIComponent(a||''),l=gameList(g);return `<h1>${esc(g)}</h1><p class="dim">${l?`Ahora tiene «${esc(l.name)}».`:'Escoge una de tus playlists. Sonará cuando tú toques el botón.'}</p>${!song.linked?account():lists?lists.length?listShelf(lists,'picklist'):empty('No encontré playlists en tu cuenta.'):empty('Buscando tus playlists...')}${l?btn('nolist','Quitarla','wide',g):''}`},after:needLists};
DO.picklist=u=>run(async()=>{const g=decodeURIComponent(view.split('/')[1]),l=lists.find(x=>x.uri===u);await pref('gameLists',{...(P().gameLists||{}),[g]:{uri:u,name:l.name}});say('Guardada')}).then(()=>{if(view.startsWith('lista'))history.back()});
DO.nolist=g=>run(async()=>{const {[g]:_,...o}=P().gameLists||{};await pref('gameLists',o)});

// ---------- Una lista que dura lo que uno quiere jugar ----------
let mix={min:60,from:'',pool:null,list:[],busy:false};
/** Canciones al azar hasta llenar esos minutos, sin repetir. */
function fill(pool,min,rnd=Math.random){const left=[...new Map(pool.map(x=>[x.uri,x])).values()],out=[];let t=min*6e4;while(left.length&&t>6e4&&out.length<100){const x=left.splice(Math.floor(rnd()*left.length),1)[0];if(x.length<=t+45e3){out.push(x);t-=x.length}}return out}
const mixTime=()=>mix.list.reduce((n,x)=>n+x.length,0);
DO.mixmin=n=>{mix.min=+n;if(mix.pool)mix.list=fill(mix.pool,mix.min);drawPage(true)};DO.mixagain=()=>{mix.list=fill(mix.pool,mix.min);drawPage(true)};
DO.mixfrom=u=>run(async()=>{mix.from=u;mix.pool=null;mix.list=[];const all=await spot0('tracks',u);if(!all.length)throw new Error('Esa lista está vacía');mix.pool=all;mix.list=fill(all,mix.min)});
DO.mixplay=w=>run(async()=>{if(!mix.list.length)return;await putOn({uris:mix.list.map(x=>x.uri),console:w==='ps4'});if(song.repeat&&song.repeat!=='off')await spot0('repeat','off').catch(()=>{});say(`Termina cerca de las ${clock(Date.now()+mixTime()).replace(/\.$/,'')}`)});
PAGES.mezcla={tab:'ahora',title:'Mezcla',draw(){readMusic();const t=mixTime();return `<h1>Juega hasta que acabe la música</h1><p class="dim">Escoges cuánto quieres jugar y Vigía arma una lista con tus canciones. Cuando se acaba, ya sabes que es hora.</p>${!song.linked?account():`<div class="chips four">${[[30,'30 min'],[60,'1 h'],[90,'1 h 30'],[120,'2 h']].map(([n,l])=>`<button data-do="mixmin" data-arg="${n}" aria-pressed="${mix.min===n}">${l}</button>`).join('')}</div>
 ${mix.list.length?`<p><b>${mix.list.length} canciones, ${mins(t/6e4)}.</b> Terminarías cerca de las ${clock(Date.now()+t).replace(/\.$/,'')}.${t<(mix.min-6)*6e4?' En esa lista no hay más canciones.':''}</p>${btn('mixplay','Ponerla en la PS4','main wide','ps4')}<div class="duo">${btn('mixplay','Ponerla aquí','','here')}${btn('mixagain','Otras canciones','')}</div><ul class="list">${mix.list.slice(0,5).map(x=>songRow(x,`<em>${mmss(x.length)}</em>`)).join('')}</ul><p class="dim">Si Spotify sigue solo al terminar, apaga «Reproducción automática» en sus ajustes.</p>`:''}
 <h2 class="sec">¿De dónde saco las canciones?</h2>${ul([tap('hearton','Tus Me gusta','Las que guardaste con el corazón','mixfrom','likes',mix.from==='likes'?right('Escogida'):'')])}${lists?listShelf(lists.filter(l=>l.uri),'mixfrom'):empty('Buscando tus playlists...')}`}`},after:needLists};

// ---------- La banda sonora de una partida ----------
const matchAt=a=>matches().find(x=>String(x.s)===a);
DO.replay=a=>{const [m,i]=a.split('/'),p=matchAt(m),all=songsIn(p.s,p.e).slice(+i||0).map(x=>x.u);run(()=>putOn({uris:all,console:i===undefined},i===undefined?'Suena otra vez toda la partida':'Suena desde ese momento'))};
/** Qué pasaba en el internet durante esa canción. */
const during=x=>{const p=H.pings.filter(y=>y[0]>=x.s-60&&y[0]<=x.e+60).map(y=>y[1]),n=normal();if(!p.length)return '';if(p.some(v=>v<0))return 'Aquí se fue el internet';const top=Math.max(...p);return top>Math.max(80,n*2.5)?`Aquí el internet saltó a ${top} ms`:`Internet en ${median(p)} ms`};
