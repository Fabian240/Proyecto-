// Lee la página del router. Solo navega y lee: nunca guarda ni aplica nada.
// clave: '' o la contraseña, que se escribe una sola vez. tour: si puede pasar de página.
// goal: '' para leer, 'guest' o 'reboot' para dejar a la persona en esa página. report: describe la página.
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
const once=top.__vigia=top.__vigia||{looks:0};once.looks++;
const has=out.rows.some(r=>/^LAN ?[1-4]$/i.test(r[0]));
const tap=(name,re)=>{if(once[name])return false;for(const d of docs)for(const e of d.querySelectorAll('a,li,span,div,button,td,p,img')){if(!e.children.length&&re.test(text(e)||e.textContent.trim())){once[name]=1;out.moved=name;e.click();return true}}return false};
const ADV=/^(configuraci[oó]n avanzada|advanced (settings?|configuration))$/i;
if(tour&&inside){if(goal==='guest')tap('invitados',/^wi-?fi (de )?invitados$/i);
 else if(goal==='reboot'){if(!tap('avanzada',ADV))tap('mantenimiento',/^(mantenimiento|maintenance)$/i)}
 else if(!has&&!tap('avanzada',ADV)&&map&&(out.hosts.length||once.looks>4))tap('estado',/^(status|estado)$/i)}
return JSON.stringify(out)})
