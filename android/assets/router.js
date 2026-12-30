// Lee la página del router que el usuario abrió. Solo navega y lee: nunca guarda ni aplica nada.
// clave: '' o la contraseña, que se escribe una sola vez. tour: si puede pasar de página.
(function(password,tour){'use strict';
const docs=[],add=w=>{try{if(w.document&&w.document.body)docs.push(w.document);for(let i=0;i<w.frames.length;i++)add(w.frames[i])}catch(e){}};add(window);
const seen=e=>e.getClientRects().length>0,text=e=>(e.innerText||e.value||e.title||'').replace(/\s+/g,' ').trim();
const all=docs.map(d=>d.body.innerText||'').join('\n'),out={login:false,sent:false,moved:'',wait:/autorizaci[oó]n fall[oó]|int[eé]ntelo de nuevo despu[eé]s/i.test(all),rows:[],hosts:[]};
const inside=/cerrar sesi[oó]n|log ?out|nombre wifi|ssid|network map|mapa de red/i.test(all);
if(!inside)for(const d of docs){const keys=[...d.querySelectorAll('input[type=password]')].filter(seen);if(!keys.length)continue;out.login=true;
 if(!password||keys.length!==1||out.sent)continue;
 const k=keys[0],box=k.form||d,put=Object.getOwnPropertyDescriptor(d.defaultView.HTMLInputElement.prototype,'value').set;k.focus();put.call(k,password);for(const t of ['input','keyup','change'])k.dispatchEvent(new d.defaultView.Event(t,{bubbles:true}));
 // Si también pide usuario no se adivina: lo completa la persona.
 const user=[...box.querySelectorAll('input:not([type]),input[type=text]')].some(e=>seen(e)&&!e.value);
 const go=[...box.querySelectorAll('button,input[type=submit],input[type=button],a')].filter(e=>seen(e)&&/^(entrar|acceder|aceptar|iniciar sesi[oó]n|ingresar|continuar|log ?in|sign in|ok)$/i.test(text(e)));
 out.sent=true;out.user=user||go.length!==1;if(!out.user)go[0].click()}
for(const d of docs){for(const r of d.querySelectorAll('tr')){const c=[...r.children].map(text);if(c.length>1&&c.length<9&&c[0]&&c.every(x=>x.length<120))out.rows.push(c)}}
const map=docs.some(d=>/network map|mapa de (la )?red/i.test(d.body.innerText));
if(map)for(const d of docs)for(const e of d.querySelectorAll('body *')){if(e.children.length||/^(SCRIPT|STYLE)$/.test(e.tagName))continue;const m=[e.textContent,e.title].join(' ').match(/\b(?:\d{1,3}\.){3}\d{1,3}\b/g);if(m)out.hosts.push(...m)}
out.map=map;out.hosts=[...new Set(out.hosts)].slice(0,99);out.rows=out.rows.slice(0,400);
// Dos únicos toques, por su texto exacto, y una vez cada uno: abrir lo avanzado y ver el estado.
const once=top.__vigia=top.__vigia||{looks:0};once.looks++;
const has=out.rows.some(r=>/^LAN ?[1-4]$/i.test(r[0])),tap=(name,re)=>{if(once[name])return false;for(const d of docs)for(const e of d.querySelectorAll('a,li,span,div,button,td,p,img')){if(!e.children.length&&re.test(text(e))){once[name]=1;out.moved=name;e.click();return true}}return false};
if(tour&&inside&&!has&&!tap('avanzada',/^(configuraci[oó]n avanzada|advanced (settings?|configuration))$/i)&&map&&(out.hosts.length||once.looks>4))tap('estado',/^(status|estado)$/i);
return JSON.stringify(out)})
