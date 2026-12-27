// Parse a complete parking target, never a substring of an unrelated sentence.
// Bounds and the actual parking map are authoritative; no fuzzy number guessing.
export const limits=Object.freeze({A:15,B:7,C:16,D:14,E:8,F:10});
const words={일:1,이:2,삼:3,사:4,오:5,육:6,칠:7,팔:8,구:9,십:10,원:1,투:2,쓰리:3,포:4,파이브:5,식스:6,세븐:7,에이트:8,나인:9,한:1,두:2,세:3,네:4,다섯:5,여섯:6,일곱:7,여덟:8,아홉:9,열:10,하나:1,둘:2,셋:3,넷:4,영:0,공:0,제로:0};
const sino=['','일','이','삼','사','오','육','칠','팔','구'];
for(let n=11;n<=99;n++){let tens=Math.floor(n/10);words[(tens===1?'십':sino[tens]+'십')+sino[n%10]]=n;}
Object.assign(words,{열한:11,열하나:11,열두:12,열둘:12,열세:13,열셋:13,열네:14,열넷:14,열다섯:15,열여섯:16});
const numRe=new RegExp('^(?:[0-9]+|'+Object.keys(words).sort((a,b)=>b.length-a.length).join('|')+')');
const ZONES=[
 ['A',/^(?:후문|후몬|에이|애이|a)/],
 ['B',/^(?:(?:체육관|체육간)\s*(?:왼쪽|왼편|좌측|좌편|옆쪽|옆)|비이|비|삐|b)/],
 ['C',/^(?:울타리|울타릴|펜스|측면\s*도로|씨이|씨|시|c)/],
 ['D',/^(?:농구\s*장|디이|디|띠|d)/],
 ['E',/^(?:테니스\s*(?:코트|장)?|이이|이|e)/],
 ['F',/^(?:성가대석|성가대썩|성가대\s*자리|성가대|(?:체육관|체육간)\s*(?:오른쪽|오른편|우측|우편)|에프|애프|에푸|애푸|f)/]
];
const tidy=s=>String(s??'').normalize('NFKC').toLowerCase().replace(/[\u3000\s]+/g,' ').trim()
 .replace(/^(?:(?:자|저기|잠깐만|주차\s*관리|엔엘에스|nls|지금)\s*[,!]?\s*)+/,'')
 .replace(/십\s+([일이삼사오육칠팔구])/g,'십$1')
 .replace(/열\s+(한|하나|두|둘|세|셋|네|넷|다섯|여섯)/g,'열$1');
const whole=/^(?:(?:싹\s*)?다|(?:전부|전체|모두|몽땅)(?:\s*다)?|모든\s*(?:주차\s*면|자리)|통째로|전석|전\s*구간|가득|꽉)$/;
const range=/^\s*(?:에서부터|부터서|부터|에서|~|～|–|—|-|내지)\s*/;
const list=/^\s*(?:[,、;\/]|이랑|하고|랑|와|과|및|그리고|또|플러스)\s*/;
function readZone(s,repeated=false){
 s=s.trimStart();
 for(const [z,re] of ZONES){
  const m=s.match(re);if(!m)continue;
  let rest=s.slice(m[0].length);
  const marker=rest.match(/^(?:\s*(?:주차\s*구역|구역|구혁|지역|구획|존|라인|구간|측|쪽|앞|옆|주차장))+/);
  // In a list, "이" is number 2 unless it explicitly names E or starts "이이".
  if(repeated&&m[0]==='이'&&!marker)continue;
  if(marker)rest=rest.slice(marker[0].length);
  if(/^[a-z]/.test(rest)&&!marker)continue;
  return {zone:z,explicit:!!marker||m[0].length>1||/[a-f]/.test(m[0]),rest:rest.replace(marker?/^\s*(?:(?:에서|의|에|은|는)\s*)?[,·:]?\s*(?:번호\s*)?/:/^\s*의\s*/,'')};
 }
 return null;
}
function readNumber(s){
 const m=s.trimStart().match(numRe);if(!m)return null;
 const v=/^\d+$/.test(m[0])?Number(m[0]):words[m[0]];
 let rest=s.trimStart().slice(m[0].length);
 rest=rest.replace(/^\s*(?:번(?:째)?|칸|면|호)(?:\s*자리)?/,'');
 return {value:v,rest};
}
export function hasZoneReference(s){const z=readZone(tidy(s));return !!z&&(z.explicit||!!readNumber(z.rest)||whole.test(z.rest.trim())||/^\s*만\s*(?:차|자|찬|짜|쵸)/.test(z.rest));}
export function zoneReference(s){return readZone(tidy(s))?.zone??null;}
export function parseParkingTarget(input,{allowZoneOnly=false}={}){
 let s=tidy(input).replace(/[.!?。·]+$/,'').trim();
 // Polite/grammatical suffix belongs to the selection, not a bay number.
 s=s.replace(/(?:\s*(?:을|를|에|은|는|도|까지는|만|씩|좀|주차\s*면|자리))$/,'').trim();
 let z=readZone(s);
 if(!z)return {type:'unknown'};
 let zone=z.zone,rest=z.rest.trim();
 const result=new Set();let segments=0,rangeCount=0;
 const fail=reason=>({type:'invalid',reason});
 const add=(zone,n)=>{if(!Number.isSafeInteger(n)||n<1||n>limits[zone])return false;result.add(zone+n);return true;};
 if(whole.test(rest)||(!rest&&allowZoneOnly)){
  return {type:'selection',scope:'zone',ids:Array.from({length:limits[zone]},(_,i)=>zone+(i+1))};
 }
 if(!rest)return {type:'unknown'};
 // "1번부터 5번까지 모두", "1, 3, 6 전부": scope modifiers follow exact targets.
 rest=rest.replace(/\s*(?:모두|전부|싹\s*다|다|전체)\s*$/,'').trim();
 for(let loop=0;loop<80;loop++){
  const first=readNumber(rest);
  if(!first)return fail('syntax');
  segments++;
  let tail=first.rest;
  const connector=tail.match(range);
  if(connector){
   tail=tail.slice(connector[0].length);
   const endZone=readZone(tail,true);
   if(endZone){if(endZone.zone!==zone)return fail('cross-zone');tail=endZone.rest;}
   const last=readNumber(tail);
   if(!last)return fail('syntax');
   if(first.value<1||last.value<1||first.value>limits[zone]||last.value>limits[zone])return fail('bounds');
   for(let n=Math.min(first.value,last.value);n<=Math.max(first.value,last.value);n++)if(!add(zone,n))return fail('bounds');
   rangeCount++;
   tail=last.rest.replace(/^\s*까지/,'');
  }else{
   if(!add(zone,first.value))return fail('bounds');
  }
  if(!tail.trim())return {type:'selection',scope:rangeCount?'range':segments>1?'list':'single',ids:[...result]};
  // Unfinished ranges and alternatives ("또는", "혹은") are not complete selections.
  if(/^\s*(?:또는|혹은|아니면|중에|사이|까지)/.test(tail))return fail('syntax');
  const separator=tail.match(list);
  if(separator)tail=tail.slice(separator[0].length);
  else if(/^\s+/.test(tail))tail=tail.trimStart();
  else return fail('syntax');
  const nextZone=readZone(tail,true);
  if(nextZone){zone=nextZone.zone;tail=nextZone.rest;}
  rest=tail;
 }
 return fail('syntax');
}
