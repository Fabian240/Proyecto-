// Vigía. © 2026 Fabian. Todos los derechos reservados.
// Dibuja códigos QR sin internet: texto en bytes, corrección M, versiones 1 a 10.
'use strict';
const qr=(()=>{
const EXP=[],LOG=[];let x=1;for(let i=0;i<255;i++){EXP[i]=x;LOG[x]=i;x<<=1;if(x&256)x^=285}
const mul=(a,b)=>a&&b?EXP[(LOG[a]+LOG[b])%255]:0;
// [corrección por bloque, bloques, datos por bloque, bloques largos] para nivel M
const V=[,[10,1,16,0],[16,1,28,0],[26,1,44,0],[18,2,32,0],[24,2,43,0],[16,4,27,0],[18,4,31,0],[22,2,38,2],[22,3,36,2],[26,4,43,1]];
const ALIGN=[,[],[6,18],[6,22],[6,26],[6,30],[6,34],[6,22,38],[6,24,42],[6,26,46],[6,28,50]];
const total=v=>V[v][2]*V[v][1]+(V[v][2]+1)*V[v][3];
function correct(data,n){let g=[1];for(let i=0;i<n;i++){const next=Array(g.length+1).fill(0);g.forEach((c,k)=>{next[k]^=c;next[k+1]^=mul(c,EXP[i])});g=next}
 const r=[...data,...Array(n).fill(0)];for(let i=0;i<data.length;i++){const c=r[i];if(c)g.forEach((v,k)=>r[i+k]^=mul(v,c))}return r.slice(data.length)}
const bch=(d,poly,len)=>{let r=d;const top=poly.toString(2).length-1;r<<=top;for(let i=r.toString(2).length-1;i>=top;i--)if(r>>i&1)r^=poly<<(i-top);return d<<top|r};
const MASK=[(r,c)=>(r+c)%2,(r)=>r%2,(r,c)=>c%3,(r,c)=>(r+c)%3,(r,c)=>((r>>1)+Math.floor(c/3))%2,(r,c)=>r*c%2+r*c%3,(r,c)=>(r*c%2+r*c%3)%2,(r,c)=>((r+c)%2+r*c%3)%2];
function make(text){const bytes=[...new TextEncoder().encode(text)],v=V.findIndex((x,i)=>x&&total(i)>=bytes.length+(i>9?3:2));if(v<0)throw new Error('Es demasiado largo para un código QR');
 let bits='0100'+bytes.length.toString(2).padStart(v>9?16:8,'0')+bytes.map(b=>b.toString(2).padStart(8,'0')).join('');const room=total(v)*8;bits+='0'.repeat(Math.min(4,room-bits.length));bits+='0'.repeat((8-bits.length%8)%8);
 const data=bits.match(/.{8}/g).map(b=>parseInt(b,2));for(let i=0;data.length<total(v);i++)data.push(i%2?17:236);
 const [ec,short,size,long]=V[v],blocks=[];let at=0;for(let i=0;i<short+long;i++){const n=size+(i>=short);blocks.push(data.slice(at,at+n));at+=n}
 const extra=blocks.map(b=>correct(b,ec)),all=[];for(let i=0;i<=size;i++)blocks.forEach(b=>i<b.length&&all.push(b[i]));for(let i=0;i<ec;i++)extra.forEach(b=>all.push(b[i]));
 const n=17+4*v,m=[...Array(n)].map(()=>Array(n).fill(null)),put=(r,c,b)=>{if(r>=0&&c>=0&&r<n&&c<n)m[r][c]=b};
 for(const [R,C] of [[0,0],[0,n-7],[n-7,0]])for(let r=-1;r<8;r++)for(let c=-1;c<8;c++)put(R+r,C+c,+(r>=0&&r<7&&c>=0&&c<7&&(r%6===0||c%6===0||r>1&&r<5&&c>1&&c<5)));
 for(const R of ALIGN[v])for(const C of ALIGN[v])if(m[R][C]===null)for(let r=-2;r<3;r++)for(let c=-2;c<3;c++)put(R+r,C+c,+(Math.max(Math.abs(r),Math.abs(c))!==1));
 for(let i=8;i<n-8;i++){m[6][i]=m[i][6]=+(i%2===0)}
 if(v>6){const info=bch(v,7973);for(let i=0;i<18;i++){const b=info>>i&1;m[Math.floor(i/3)][n-11+i%3]=b;m[n-11+i%3][Math.floor(i/3)]=b}}
 const format=(g,mask)=>{const f=bch(mask,1335)^21522;for(let i=0;i<15;i++){const b=f>>i&1;if(i<6)g[i][8]=b;else if(i<8)g[i+1][8]=b;else g[n-15+i][8]=b;if(i<8)g[8][n-1-i]=b;else if(i<9)g[8][7]=b;else g[8][14-i]=b}g[n-8][8]=1};
 format(m,0);const free=m.map(r=>r.map(c=>c===null));let k=0;const stream=all.flatMap(b=>[7,6,5,4,3,2,1,0].map(i=>b>>i&1));
 for(let c=n-1,up=true;c>0;c-=2,up=!up){if(c===6)c--;for(let i=0;i<n;i++){const r=up?n-1-i:i;for(const C of [c,c-1])if(free[r][C])m[r][C]=stream[k++]||0}}
 let best=null,least=Infinity;for(let mask=0;mask<8;mask++){const g=m.map((r,R)=>r.map((b,C)=>free[R][C]&&!MASK[mask](R,C)?b^1:b));format(g,mask);const p=penalty(g);if(p<least){least=p;best=g}}return best}
function penalty(g){const n=g.length;let p=0,dark=0;const lines=[...g,...g[0].map((_,c)=>g.map(r=>r[c]))];
 for(const l of lines){let run=1;for(let i=1;i<=n;i++){if(l[i]===l[i-1])run++;else{if(run>4)p+=run-2;run=1}}const s=l.join('');for(const f of ['10111010000','00001011101'])for(let i=s.indexOf(f);i>=0;i=s.indexOf(f,i+1))p+=40}
 for(let r=0;r<n;r++)for(let c=0;c<n;c++){dark+=g[r][c];if(r&&c&&g[r][c]===g[r-1][c]&&g[r][c]===g[r][c-1]&&g[r][c]===g[r-1][c-1])p+=3}
 return p+Math.floor(Math.abs(dark*20-n*n*10)/(n*n))*10}
return make})();
const qrSvg=text=>{const g=qr(text),n=g.length;return `<svg class="qr" viewBox="-4 -4 ${n+8} ${n+8}" role="img" aria-label="Código QR" shape-rendering="crispEdges"><rect x="-4" y="-4" width="${n+8}" height="${n+8}" fill="#fff"/><path fill="#120e17" d="${g.map((r,y)=>r.map((b,x)=>b?`M${x} ${y}h1v1h-1z`:'').join('')).join('')}"/></svg>`};
