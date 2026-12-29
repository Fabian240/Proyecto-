// Vigía en el navegador: hace de teléfono para la misma pantalla. En la app no hace nada.
'use strict';
if(!window.Native){(()=>{
const post=async(action,data)=>{let r;try{r=await(await fetch('api/'+action,{method:'POST',headers:{'X-Vigia':'1'},body:JSON.stringify(data||{})})).json()}catch{r={ok:false,code:'network',error:'Sin conexión con el servidor'}}if(r.ok)return r.data;throw r};
const token=async(password,salt)=>{const key=await crypto.subtle.importKey('raw',new TextEncoder().encode(password),'PBKDF2',false,['deriveBits']);
 const bits=await crypto.subtle.deriveBits({name:'PBKDF2',hash:'SHA-256',salt:Uint8Array.from(atob(salt),c=>c.charCodeAt(0)),iterations:210000},key,256);return [...new Uint8Array(bits)].map(b=>b.toString(16).padStart(2,'0')).join('')};
const OPS={
 session:async()=>{const s=await post('session');return {state:s.open?'open':'locked',name:s.user,finger:false,cloud:false,web:true}},
 unlock:async a=>{const user=a.user.trim(),{salt}=await post('salt',{user});await post('login',{user,token:await token(a.password,salt)});return {}},
 servers:async()=>[{id:1,name:'Tu servidor',host:location.hostname,port:0}],
 connect:async()=>({id:1,state:'ready',system:''}),
 panel:a=>post('panel',{command:a.command,data:a.data}),
 lock:()=>post('logout')};
window.Native={call(id,op,args){(OPS[op]?OPS[op](JSON.parse(args)):Promise.reject({ok:false,code:'none',error:'Eso solo está en la app'})).then(data=>onNative(id,JSON.stringify({ok:true,data}))).catch(e=>onNative(id,JSON.stringify({ok:false,code:e.code||'bug',error:e.error||'Error de la página'})))},
 copy:t=>navigator.clipboard?.writeText(t),share:t=>navigator.share?navigator.share({text:t}).catch(()=>{}):navigator.clipboard?.writeText(t),canNotify:()=>true,askNotify(){},hasFingerprint:()=>false,modes:()=>'{}'};
})()}
