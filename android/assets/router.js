// Lee la página del router. Solo navega y lee: nunca guarda ni aplica nada.
// clave: '' o la contraseña, que se escribe una sola vez. tour: si puede pasar de página.
// goal: '' para leer, 'live' para el consumo por puerto, 'guest' o 'reboot' para dejar a la persona en esa página. report: describe la página.
(function(password,tour,goal,report){'use strict';
const docs=[],add=w=>{try{if(w.document&&w.document.body)docs.push(w.document);for(let i=0;i<w.frames.length;i++)add(w.frames[i])}catch(e){}};add(window);
const css=e=>e.ownerDocument.defaultView.getComputedStyle(e),seen=e=>e.getClientRects().length>0&&css(e).visibility!=='hidden';
const text=e=>(e.innerText||e.value||e.title||e.alt||'').replace(/\s+/g,' ').trim();
const all=docs.map(d=>d.body.innerText||'').join('\n'),out={login:false,sent:false,moved:'',wait:/autorizaci[oó]n fall[oó]|int[eé]ntelo de nuevo despu[eé]s/i.test(all),rows:[],hosts:[],light:''};
const values=docs.flatMap(d=>[...d.querySelectorAll('input')].filter(e=>e.type!=='password').map(e=>e.value||'')).join('\n');
const light=(all+'\n'+values).match(/-\d{1,2}(?:[.,]\d+)?\s?dBm/);if(light)out.light=light[0];
/** Lo que se puede tocar con ese texto exacto; si hay uno dentro de otro, el de adentro. */
const find=(d,re)=>{const some=[...d.querySelectorAll('button,input[type=submit],input[type=button],input[type=image],a,li,span,div,label,td,p,img')].filter(e=>seen(e)&&re.test(text(e)));return some.filter(e=>!some.some(x=>x!==e&&e.contains(x)))};
const GO=/^(entrar|acceder|aceptar|iniciar sesi[oó]n|ingresar|continuar|log ?in|sign in|ok)$/i;
const hides=e=>e.type==='password'||(css(e).webkitTextSecurity||'none')!=='none';
let inside=/cerrar sesi[oó]n|log ?out|nombre wifi|ssid|network map|mapa de red/i.test(all);
for(const d of docs){
 const fields=[...d.querySelectorAll('input')].filter(e=>seen(e)&&/^(text|password|)$/.test(e.getAttribute('type')||'')),go=find(d,GO);
 // Algunas páginas no marcan la casilla como contraseña: si es la única y piden una, es esa.
 const key=fields.filter(hides).length?fields.filter(hides):/contrase|password/i.test(d.body.innerText)&&fields.length===1?fields:[];
 if(!key.length||inside&&!(key.length===1&&go.length))continue;
 out.login=true;inside=false;if(!password||out.sent)continue;
 if(key.length!==1||go.length!==1){out.sent=out.user=true;continue}
 const k=key[0],put=Object.getOwnPropertyDescriptor(d.defaultView.HTMLInputElement.prototype,'value').set;k.focus();put.call(k,password);for(const t of ['input','keyup','change'])k.dispatchEvent(new d.defaultView.Event(t,{bubbles:true}));
 // Si también pide usuario no se adivina: lo completa la persona.
 out.sent=true;out.user=fields.some(e=>e!==k&&!e.value);if(!out.user)go[0].click()}
for(const d of docs){for(const r of d.querySelectorAll('tr')){const c=[...r.children].map(text);if(c.length>1&&c.length<9&&c[0]&&c.every(x=>x.length<120))out.rows.push(c)}}
const map=docs.some(d=>/network map|mapa de (la )?red/i.test(d.body.innerText));
if(map)for(const d of docs)for(const e of d.querySelectorAll('body *')){if(e.children.length||/^(SCRIPT|STYLE)$/.test(e.tagName))continue;const m=[e.textContent,e.title].join(' ').match(/\b(?:\d{1,3}\.){3}\d{1,3}\b/g);if(m)out.hosts.push(...m)}
out.map=map;out.hosts=[...new Set(out.hosts)].slice(0,99);out.rows=out.rows.slice(0,400);out.inside=inside;
if(report){ // Solo la forma de la página: sin valores y con los números tapados.
 const clean=t=>String(t||'').replace(/\d/g,'#').slice(0,40);
 out.shape=docs.map(d=>[...d.querySelectorAll('input,button,a,li,frame,iframe,[onclick]')].slice(0,90).map(e=>[e.tagName,e.type||'',clean(e.id),clean(e.name),clean(e.className&&e.className.baseVal===undefined?e.className:''),e.tagName==='INPUT'&&!/button|submit/.test(e.type)?'':clean(text(e)),seen(e)?'':'oculto'].join('|')));delete out.rows;delete out.hosts;delete out.light;return JSON.stringify(out)}
// Toques por su texto exacto y una vez cada uno. Ninguno guarda, reinicia ni cambia algo.
// El consumo pasa por varias páginas: lo tocado se recuerda en la sesión de esta ventana.
const live=goal==='live',keep=()=>{if(live)try{sessionStorage.setItem('vigia',JSON.stringify(once))}catch(e){}};
let past=null;if(live)try{past=JSON.parse(sessionStorage.getItem('vigia'))}catch(e){}
const once=live?past||{looks:0}:top.__vigia=top.__vigia||{looks:0};once.looks++;
const has=out.rows.some(r=>/^LAN ?[1-4]$/i.test(r[0]));
const tap=(name,re)=>{if(once[name])return false;for(const d of docs)for(const e of d.querySelectorAll('a,li,span,div,button,td,p,img')){if(!e.children.length&&re.test(text(e)||e.textContent.trim())){once[name]=1;out.moved=name;keep();e.click();return true}}return false};
const ADV=/^(configuraci[oó]n avanzada|advanced (settings?|configuration))$/i;
/** La tabla como se ve, repitiendo las celdas que ocupan varias filas o columnas. */
const grid=t=>{const g=[];[...t.rows].forEach((r,y)=>{g[y]=g[y]||[];let x=0;for(const c of r.cells){while(g[y][x]!==undefined)x++;const v=(c.innerText||c.textContent).replace(/\s+/g,' ').trim();for(let j=0;j<Math.min(c.rowSpan||1,9);j++)for(let i=0;i<Math.min(c.colSpan||1,12);i++)(g[y+j]=g[y+j]||[])[x+i]=v}});return g};
const PORT=/^LAN ?[1-4]$/i,SENT=/sent|transmi|\btx\b|enviad/i,GOT=/receiv|\brx\b|recibid/i,bytes=v=>/^\d[\d.,]*$/.test(v||'')?v.replace(/\D/g,''):'';
/** Bytes de cada puerto. Lo que el router envía por el puerto es lo que baja el aparato. */
const traffic=d=>{const out={};for(const t of d.querySelectorAll('table')){if(t.querySelector('table'))continue;const g=grid(t),put=(p,k,v)=>{v=bytes(v);if(v){p=p.toUpperCase().replace(' ','');out[p]=out[p]||{name:p};if(!out[p][k])out[p][k]=v}};
 const side=h=>!/bytes/i.test(h)||SENT.test(h)===GOT.test(h)?'':SENT.test(h)?'down':'up';
 const top=g.findIndex(r=>r.some(c=>PORT.test(c||''))),across=top>=0&&!PORT.test(g[top][0]||'');
 if(across){for(const r of g.slice(top+1)){const k=side([...new Set(r.slice(0,g[top].findIndex(c=>PORT.test(c||''))))].join(' '));if(k)g[top].forEach((c,x)=>{if(PORT.test(c||''))put(c,k,r[x])})}}
 else if(top>0){const heads=(g[top]||[]).map((_,x)=>g.slice(0,top).map(r=>r[x]||'').join(' '));for(const r of g.slice(top))if(PORT.test(r[0]||''))heads.forEach((h,x)=>{const k=side(h);if(k)put(r[0],k,r[x])})}}
 return Object.values(out).filter(p=>p.down&&p.up)};
if(live&&!out.login){for(const d of docs){const t=traffic(d);if(!t.length)continue;const w=d.defaultView,n=w.performance.timing;out.traffic=t;out.stamp=n.responseStart||Date.now();
  // Se vuelve a pedir la misma página para que el router cuente otra vez.
  for(const k in once)delete once[k];once.looks=once.miss=0;keep();if(d.readyState==='complete')w.location.reload();break}
 if(!out.traffic&&docs.every(d=>d.readyState==='complete'))once.miss=(once.miss||0)+1;
 if(tour&&once.miss>1){const STATS=/^(statistics|estad[ií]sticas?|traffic status|estado del? tr[aá]fico|tr[aá]fico)$/i;
  if(once.stats)docs.reverse();
  if(!tap('stats',STATS)&&!(once.stats&&(tap('lan',/^LAN$/i)))&&!once.stats&&!tap('avanzada',ADV))tap('monitor',/^(system monitor|monitor(izaci[oó]n)?( del? sistema)?|device info|informaci[oó]n del dispositivo)$/i);if(out.moved)once.miss=0}
 keep()}
else if(tour&&inside){if(goal==='guest')tap('invitados',/^wi-?fi (de )?invitados$/i);
 else if(goal==='reboot'){if(!tap('avanzada',ADV))tap('mantenimiento',/^(mantenimiento|maintenance)$/i)}
 else if(!has&&!tap('avanzada',ADV)&&map&&(out.hosts.length||once.looks>4))tap('estado',/^(status|estado)$/i)}
return JSON.stringify(out)})
