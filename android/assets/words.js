// Vigía. © 2026 Fabian. Todos los derechos reservados.
// Entiende frases sencillas, escritas o dichas. No usa internet ni guarda lo que oye.
'use strict';
const plain=t=>t.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g,'').replace(/[¿?¡!]/g,'').replace(/\s+/g,' ').trim();
const cap=t=>{t=t.replace(/^[\s,.:]+|[\s,.:]+$/g,'');return t.charAt(0).toUpperCase()+t.slice(1)};
const isoDay=d=>new Date(d.getTime()-d.getTimezoneOffset()*6e4).toISOString().slice(0,10);
const DAYS=['domingo','lunes','martes','miercoles','jueves','viernes','sabado'],MONTHS=['enero','febrero','marzo','abril','mayo','junio','julio','agosto','septiembre','octubre','noviembre','diciembre'];
/** «20», «9,99», «120.000», «20 mil» o «1,5 millones». */
const amount=t=>{const m=t.match(/\$?\s*(\d+(?:[.,]\d+)*)\s*(mil(?:lones|lon)?\b)?/);if(!m)return null;let n=m[1];n=/^\d{1,3}([.,]\d{3})+$/.test(n)?n.replace(/[.,]/g,''):n.replace(/[.,](?=.*[.,])/g,'').replace(',','.');return +n*({mil:1e3,millon:1e6,millones:1e6}[m[2]]||1)};
/** Busca un día en la frase. Devuelve [fecha, frase sin el día, número de día suelto]. */
function dayIn(text,now=new Date()){const p=plainKeep(text),d=new Date(now);d.setHours(12,0,0,0);let m;const out=(x,y)=>{const i=y.index,rest=text.slice(0,i)+' '+text.slice(i+y[0].length);return [x,rest.replace(/\s+/g,' ').trim()]};
 if(m=/\bpasado manana\b/.exec(p)){d.setDate(d.getDate()+2);return out(d,m)}
 if(m=/(?<!por la |de la |en la )\bmanana\b/.exec(p)){d.setDate(d.getDate()+1);return out(d,m)}
 if(m=/\b(hoy|esta noche|esta tarde)\b/.exec(p))return out(d,m);
 if(m=new RegExp(`\\b(?:el |para el )?(\\d{1,2}) de (${MONTHS.join('|')})(?: del? (\\d{4}))?`).exec(p)){const x=new Date(+(m[3]||d.getFullYear()),MONTHS.indexOf(m[2]),+m[1],12);if(!m[3]&&x<d&&isoDay(x)!==isoDay(d))x.setFullYear(x.getFullYear()+1);return out(x,m)}
 if(m=new RegExp(`\\b(?:el |este |proximo )*(${DAYS.join('|')})\\b`).exec(p)){d.setDate(d.getDate()+((DAYS.indexOf(m[1])-d.getDay()+7)%7||7));return out(d,m)}
 if(m=/\bel (?:dia )?(\d{1,2})\b(?! ?(?:%|:))/.exec(p)){const n=+m[1];if(n>0&&n<32){const x=new Date(d);if(n<x.getDate())x.setMonth(x.getMonth()+1,1);x.setDate(Math.min(n,new Date(x.getFullYear(),x.getMonth()+1,0).getDate()));return [...out(x,m),n]}}
 return [null,text]}
/** Como plain, pero sin cambiar el largo, para poder recortar la frase original. */
const plainKeep=t=>[...t].map(c=>{const x=c.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g,'');return x.length===c.length?x:c}).join('');
/** «a las 8», «a las 8:30 de la noche», «a las 20:00». Devuelve [hora, minuto, frase sin la hora]. */
function timeIn(text,night=true){const p=plainKeep(text),m=/\b(?:a|para) las? (\d{1,2})(?::(\d{2})| y (media|cuarto|\d{1,2}))?(?:\s*(a\.? ?m\b\.?|p\.? ?m\b\.?|de la (?:manana|tarde|noche|madrugada)|del dia))?/.exec(p);if(!m||+m[1]>23)return [null,0,text];
 let h=+m[1];const min=m[2]?+m[2]:m[3]==='media'?30:m[3]==='cuarto'?15:+(m[3]||0),w=m[4]||'';if(min>59)return [null,0,text];if(/^p|tarde|noche/.test(w)&&h<12)h+=12;else if(/^a|madrugada/.test(w)&&h===12)h=0;else if(!w&&night&&h>0&&h<=11)h+=12;
 return [h,min,(text.slice(0,m.index)+' '+text.slice(m.index+m[0].length)).replace(/\s+/g,' ').trim()]}

/** Convierte una frase en algo para guardar: {kind, ...}. */
function jot(text,now=new Date()){text=text.replace(/\s+/g,' ').trim();const p=plainKeep(text);let m;const cutAt=n=>text.slice(n);
 if(m=/^(?:nota|anota que)[:, ]+/.exec(p))return {kind:'note',text:cap(cutAt(m[0].length))};
 if(m=/^(?:me )?(?:quede|voy) en (?!la casa|casa)/.exec(p))return {kind:'spot',text:cap(cutAt(m[0].length))};
 if(/^(?:me )?(?:gaste|pague|compre)\b/.test(p)){const n=amount(p);if(n){let x=null;if(m=/^(?:me )?(?:gaste|pague)\s+\$?[\d.,]+(?: mil(?:lones|lon)?)?(?: (?:pesos|dolares))?\s+(?:en|de|por)\s+(?:el |la |los |las |un |una )?/.exec(p))x=cutAt(m[0].length);else if(m=/^(?:me )?(?:compre|pague)\s+(.+?)\s+(?:por|en|a)\s+\$?([\d.,]+(?: mil(?:lones|lon)?)?)/.exec(p))return {kind:'cost',title:cap(text.slice(m.index+p.indexOf(m[1]),p.indexOf(m[1])+m[1].length)),price:amount(m[2])};if(x)return {kind:'cost',title:cap(x),price:n}}}
 if(m=/^(?:comprar |quiero )(.+?) (?:cuando (?:baje|este)|si baja|en oferta|a menos de)(?: a| en)?(.*)$/.exec(p)){const at=p.indexOf(m[1]);return {kind:'wish',name:cap(text.slice(at,at+m[1].length)),target:amount(m[2])||0}}
 if(m=/^jug(?:ar|amos|ue)(?: a)? (.+?) con (.+)$/.exec(p)){const [h,min,a]=timeIn(text),[d,b]=dayIn(a,now),x=/^jug\S+(?: a)? (.+?) con (.+)$/i.exec(b);if(h!==null&&x){const t=new Date(d||now);t.setHours(h,min,0,0);if(!d&&t<now)t.setDate(t.getDate()+1);return {kind:'play',game:cap(x[1]),who:cap(x[2]),at:Math.floor(t/1000)}}}
 if(m=/^(?:me )?llega(?: el| la| mi)? /.exec(p)){const [d,b]=dayIn(cutAt(m[0].length),now);return {kind:'order',title:cap(b),date:d?isoDay(d):''}}
 const [d,rest,n]=dayIn(text,now);
 if(/^(?:pagar|pago d)/.test(p)&&d&&(n||/cada mes/.test(p)))return {kind:'bill',title:cap(rest.replace(/^(?:pagar|pago del?)\s+(?:el |la |los |las )?/i,'').replace(/\s*(?:de )?cada mes/i,'')),day:n||d.getDate()};
 const clean=rest.replace(/^(?:recu[eé]rdame|acu[eé]rdame|tengo que|anota|pendiente:?)\s+(?:de |que )?/i,'');return {kind:'todo',title:cap(clean),date:d?isoDay(d):''}}

/** Órdenes que se pueden decir. Devuelve [acción, argumento] o null. */
function order(text,now=new Date()){const p=plain(text).replace(/[.,;]+$/,'').replace(/^(?:oye |hola )?vigia[, ]+/,''),tv=/\b(tele|television|televisor|tv)\b/.test(p);let m;
 if(/\bse (?:trabo|pego|congelo)\b/.test(p))return ['stuck'];
 if(m=/\b((?:ce|nw|ws|wv|su|np|e)[- ]?\d{5}[- ]?\d|e[- ]?8\d{6}[a-z0-9])\b/.exec(p))return ['error',m[1].toUpperCase()];
 if(/^(voy a jugar|vamos a jugar|a jugar|quiero jugar)$/.test(p))return ['play'];
 if(/\b(ya termine|termine de jugar|deje de jugar)\b/.test(p))return ['finish'];
 if(/\b(me voy a dormir|a dormir|buenas noches)\b/.test(p))return ['sleep'];
 if(m=/\b(?:despiertame|alarma|despertador)\b.*?(a|para) las? /.exec(p)){const [h,min]=timeIn(p,false);if(h!==null)return ['alarm',`${String(h).padStart(2,'0')}:${String(min).padStart(2,'0')}`]}
 if(m=/^busca(?:me)? (.+?) en (?:el |la )?(youtube|tele|television|televisor|tv)$/.exec(p))return [m[2]==='youtube'?'youtube':'tvyoutube',m[1]];
 if(m=/^(?:abre|pon|abrir) (youtube|netflix|spotify|disney|prime|max)\b/.exec(p))return m[1]==='spotify'?['music','play']:['tvapp',m[1]];
 if(/^(?:prende|enciende|prender|encender)\b/.test(p)&&/\b(play|ps4|consola|playstation)\b/.test(p))return ['wake'];
 if(/^(?:pon|cambia)\b.*\b(play|ps4|consola|playstation)\b/.test(p))return ['tvps'];
 if(tv&&/^(?:prende|enciende|prender|encender)\b/.test(p))return ['tv','on'];
 if(tv&&/^(?:apaga|apagar)\b/.test(p))return ['tv','off'];
 if(tv&&/^(?:silencia|calla)|\bmute\b|sin sonido/.test(p))return ['tv','mute'];
 if(/^(?:sube|subele|mas alto)\b/.test(p))return tv?['tv','louder']:['music','louder'];
 if(/^(?:baja|bajale|mas bajo)\b/.test(p))return tv?['tv','quieter']:['music','quieter'];
 if(/^(?:pausa|para|deten|quita)\b.*\b(musica|cancion|spotify)?$/.test(p)&&/^pausa|musica|cancion|spotify/.test(p))return ['music','pause'];
 if(/\b(siguiente|otra cancion|cambia la cancion|salta)\b/.test(p))return ['music','next'];
 if(/\b(cancion anterior|la anterior)\b/.test(p))return ['music','prev'];
 if(/\bque (?:cancion|musica)? ?(?:es (?:esta|esa)|esta sonando|suena)\b|\bcomo se llama (?:esta|esa|la) cancion\b/.test(p))return ['song'];
 if(m=/^(?:pon|reproduce)(?:me)? (?:la |mi )?(?:playlist|lista)(?: de)? (.+)$/.exec(p))return ['list',m[1]];
 if(/^(?:pon|sigue|continua|reproduce)\b.*\b(musica|cancion)\b|^sigue$/.test(p))return ['music','play'];
 if(m=/^(?:pon|reproduce|toca)(?:me)? (?:a |algo de |musica de )(.+)$/.exec(p))return ['artist',m[1]];
 if(/\b(?:donde (?:quede|iba|voy)|en que (?:iba|quede))\b/.test(p))return ['spot'];
 if(/\bque (?:tengo|hay)\b.*\b(hoy|pendiente|pendientes)\b|mis pendientes/.test(p))return ['today'];
 if(/^(?:y )?(?:cuant[oa]s?|cuando|que|cual|a que hora)\b/.test(p)&&(/\b(?:ayer|anoche|hoy|semana|mes)\b/.test(p)&&/\b(?:jug\w+|son[oó]|escuch\w+|vi|gast\w+|prendi|encendi|cayo|fallo)\b/.test(p)||/\b(?:son[oó]|escuche|gaste|prendi|encendi|se cayo|fallo)\b/.test(p)||/\bcuanto (?:llevo|jugue|he jugado) (?:a|en|de)\b/.test(p)))return ['ask',text];
 if(/\bcuanto (?:he jugado|llevo|jugue)\b/.test(p))return ['time'];
 if(/\b(?:como (?:esta|va|anda)|revisa|mide)\b.*\b(internet|wifi|ping)\b/.test(p))return ['net'];
 if(/\bquien(?:es)?\b.*\b(wifi|conectad)/.test(p))return ['who'];
 if(/\bque (?:juego|puedo jugar|me recomiendas)\b/.test(p))return ['pick'];
 return null}
