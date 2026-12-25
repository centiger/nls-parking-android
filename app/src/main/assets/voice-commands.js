// Deterministic, conservative Korean command parser. No microphone or network access.
const limits={A:15,B:7,C:16,D:14,E:8,F:10};
const words={일:1,이:2,삼:3,사:4,오:5,육:6,칠:7,팔:8,구:9,십:10,원:1,투:2,쓰리:3,포:4,파이브:5,식스:6,세븐:7,에이트:8,나인:9,한:1,두:2,세:3,네:4,다섯:5,여섯:6,일곱:7,여덟:8,아홉:9,열:10,하나:1,둘:2,셋:3,넷:4};
const sino=['','일','이','삼','사','오','육','칠','팔','구'];
for(let n=11;n<=99;n++){let tens=Math.floor(n/10),ones=n%10;words[(tens===1?'십':sino[tens]+'십')+sino[ones]]=n;}
Object.assign(words,{영:0,공:0,제로:0});
Object.assign(words,{열한:11,열하나:11,열두:12,열둘:12,열세:13,열셋:13,열네:14,열넷:14,열다섯:15,열여섯:16});
const num='(?:[0-9]+|'+Object.keys(words).sort((a,b)=>b.length-a.length).join('|')+')';
const nval=s=>/^\d+$/.test(s)?Number(s):words[s];
const normalized=s=>String(s??'').normalize('NFKC').toLowerCase().replace(/에이|애이/g,'a').replace(/(?:비이|삐|비)(?=\s*(?:[0-9일이삼사오육칠팔구십열한두세네원투]|구역|존))/g,'b').replace(/(?:씨이|씨|시)(?=\s*(?:[0-9일이삼사오육칠팔구십열]|구역|존))/g,'c').replace(/(?:디이|띠|디)(?=\s*(?:[0-9일이삼사오육칠팔구십열]|구역|존))/g,'d').replace(/이이(?=\s*(?:[0-9일이삼사오육칠팔구십열]|구역|존))/g,'e').replace(/이(?=\s*(?:[0-9]|구역|존))/g,'e').replace(/에프|애프|에푸|애푸/g,'f').replace(/\s+/g,' ').trim();
const radio=s=>/^(?:(?:주차\s*관리|nls|엔엘에스)\s*[,!]?\s*)?(?:(?:무전|무선)\s*(?:좀\s*)?(?:송신|송출|발신|시작|보내(?:\s*줘|\s*주세요|기)?|할게|하기|해(?:줘|주세요)?|통신(?:시작)?)|(?:무전기|무전)\s*(?:켜(?:줘|주세요)?|연결|열어(?:줘|주세요)?)|(?:송신|송출)\s*(?:시작|해줘|해주세요))(?:\s*(?:시작|해\s*줘|해\s*주세요|할게|할까요|합니다|할래|해주세요|해|줘|주세요|요|좀|부탁해))*[.!?\s]*$/i.test(s);
export const normalizeFillAlias=input=>String(input??'').replace(/(?:색\s*)?칠\s*해/g,'채워').replace(/(?:색\s*)?칠\s*하기/g,'채우기');
export function parseVoice(input){
 const original=normalizeFillAlias(input).trim();
 if(!original)return {type:'unknown'};
 if(radio(original))return {type:'radio'};
 if(/(?:취소|하지\s*마|하지\s*않|안\s*(?:채워|비워|해)|그만|중지|아니야|말고)/.test(original)){
  if(/^(?:방금\s*|마지막\s*)?(?:실행\s*)?(?:취소|되돌려|원상복구)(?:해\s*줘|해\s*주세요|줘|주세요)?[.!\s]*$/.test(original)||/^(?:방금|마지막)\s*(?:명령|변경|작업)(?:을|를)?\s*(?:취소|되돌려)/.test(original))return {type:'undo'};
  return {type:'unknown'};
 }
 let s=normalized(original.replace(/(^|(?:부터|에서|하고|그리고|및|,|~|–|-)\s*)(?:이|이이)\s+(?=(?:[0-9]+|[일이삼사오육칠팔구십열한두세네원투])\s*(?:번|칸|면|부터|에서|까지|\s|$))/g,'$1e '))
  .replace(/(?:울타리|측면\s*도로|펜스)\s*(?:옆|쪽|앞|주차장|구역|라인|측)?/g,'c 구역 ')
  .replace(/후문\s*(?:쪽|앞|주차장|구역|라인)?/g,'a 구역 ')
  .replace(/체육관\s*(?:왼쪽|좌측|좌편)\s*(?:쪽|앞|주차장|구역|라인)?/g,'b 구역 ')
  .replace(/체육관\s*(?:오른쪽|우측|우편)\s*(?:쪽|앞|주차장|구역|라인)?/g,'f 구역 ')
  .replace(/농구장\s*(?:쪽|앞|주차장|구역|라인)?/g,'d 구역 ')
  .replace(/테니스\s*코트\s*(?:쪽|앞|주차장|구역|라인)?/g,'e 구역 ')
  .replace(/\b([a-f])\s*구역\s*(?=[0-9일이삼사오육칠팔구십열])/g,'$1')
  .replace(/십\s+([일이삼사오육칠팔구])/g,'십$1').replace(/([0-9일이삼사오육칠팔구십열])\s+(번|칸|면)(?=\s|부터|에서|까지|$)/g,'$1$2');
 const query=/몇\s*(?:대|개|자리|칸)|얼마나\s*남|현황|빈\s*자리.*(?:알려|있[어나])|주차\s*가능.*(?:알려|있[어나])|자리\s*있[어냐나]|남은\s*자리|남았/.test(s);
 const unblock=/사용\s*불가\s*(?:해제|풀어)|(?:차단|막은\s*것)\s*(?:해제|풀어)|사용\s*가능(?:으로|하게|처리)/.test(s);
 const blocked=!unblock&&/사용\s*불가|폐쇄|막아|차단/.test(s);
 const empty=!unblock&&/비워|비우|빈\s*자리(?:로|변경|처리)|출차|차\s*(?:빠졌|나갔|뺐|빼)|주차\s*해제|공석|빈\s*자리\s*$|비움\s*$/.test(s);
 const occupied=/채워|채우|주차\s*(?:완료|했|됐|되었|시켜|처리|로|해\s*줘|해\s*주세요)|차\s*(?:들어갔|댔|있어)|만차|입차|주차\s*$|채움\s*$/.test(s);
 if(!query&&[unblock,blocked,empty,occupied].filter(Boolean).length!==1)return {type:'unknown'};
 const spotRe=new RegExp('([a-f])\\s*'+num+'(?:번|칸|면)?(?=\\s|$|[,~–.!?]|부터|에서|까지|하고|랑|와|과|및|그리고|을|를|에|은|는|도|채|체|비|주차|출차|입차|사용|빈|차|막|몇|남|만차)','gi');
 const rangeRe=new RegExp('([a-f])\\s*('+num+')(?:번|칸|면)?\\s*(?:부터|에서|~|～|–|-|까지)\\s*([a-f])?\\s*('+num+')(?:번|칸|면)?\\s*(?:까지)?','gi');
 const selected=new Set();let invalid=false;let count=0;
 const zones=[];s=s.replace(/(?:^|[^a-z])([a-f])\s*(?:구역|존|전체|전부|모두)/gi,(m,z)=>{zones.push(z.toUpperCase());return ' ';});
 const add=(z,n)=>{z=z.toUpperCase();if(!Number.isInteger(n)||n<1||n>limits[z])invalid=true;else selected.add(z+n);};
 s=s.replace(rangeRe,(m,a,x,b,y)=>{count++;a=a.toUpperCase();b=(b||a).toUpperCase();x=nval(x);y=nval(y);if(a!==b||x<1||y<1||x>limits[a]||y>limits[a])invalid=true;else for(let i=Math.min(x,y);i<=Math.max(x,y);i++)add(a,i);return ' ';});
 // Handle same-zone number lists, e.g. A1, 3, 5 / A1하고 3번.
 const listRe=new RegExp('([a-f])\\s*('+num+')(?:번|칸|면)?((?:\\s*(?:,|하고|랑|와|과|및|그리고)\\s*'+num+'(?:번|칸|면)?)+)','gi');
 s=s.replace(listRe,(m,z,first,rest)=>{count++;add(z,nval(first));const re=new RegExp('(?:,|하고|랑|와|과|및|그리고)\\s*('+num+')','g');for(const item of rest.matchAll(re))add(z,nval(item[1]));return ' ';});
 const spokenList=new RegExp('([a-f])\\s*('+num+')번((?:\\s+'+num+'번)+)','gi');
 s=s.replace(spokenList,(m,z,first,rest)=>{count++;add(z,nval(first));for(const pair of rest.matchAll(new RegExp('('+num+')번','g')))add(z,nval(pair[1]));return ' ';});
 s=s.replace(spotRe,m=>{count++;const match=m.match(new RegExp('([a-f])\\s*('+num+')','i'));add(match[1],nval(match[2]));return ' ';});

 // For queries, bare A/B etc are also accepted, but mutation requires explicit spots or zone-wide wording.
 if(query&&!count&&!zones.length){const bare=s.match(/(?:^|[^a-z])([a-f])(?:\s|$)/i);if(bare)zones.push(bare[1].toUpperCase());}
 if(invalid||/(?:부터|까지|에서)\s*(?:[a-f]|[0-9]|[일이삼사오육칠팔구십열])/.test(s)||(!query&&new RegExp('(?:^|\\s)'+num+'\\s*(?:번|칸|면)').test(s)))return {type:'invalid'};
 if(!count&&zones.length&&!query&&!/(?:전체|전부|모두|다\s*(?:채워|비워)|만차)/.test(original))return {type:'unknown'};
 if(!count&&zones.length){for(const z of zones)for(let i=1;i<=limits[z];i++)add(z,i);}
 if(!selected.size){if(query&&!/[a-f]\s*(?:구역|존|\d)/i.test(s))return {type:'query',ids:[]};return {type:'unknown'};}
 if(query)return {type:'query',ids:[...selected]};
 return {type:'parking',ids:[...selected],value:unblock||empty?0:blocked?2:1,unblock};
}


// Automatic standby hears incidental conversation as well as commands.
// Only explicit requests may mutate parking. The one-shot gesture parser retains
// the more permissive natural language behavior.
export function parsePassiveVoice(input){
 const s=normalizeFillAlias(input).trim().replace(/[,.!?·]+$/,'').trim();
 const c=parseVoice(s);
 if(c.type==='radio')return c;
 if(c.type==='undo')return /^(?:방금|마지막)\s*(?:명령|변경|작업|실행)/.test(s)?c:{type:'unknown'};
 if(c.type==='query')return /(?:알려\s*(?:줘|주세요)|몇\s*(?:대|개|자리|칸).*(?:남았어|남았나요|있어|있나요)|얼마나\s*남았어|현황\s*(?:알려줘|보여줘))$/.test(s)?c:{type:'unknown'};
 if(c.type==='parking'||c.type==='invalid'){
  const request=/(?:채워(?:\s*(?:줘|주세요))?|채우(?:기|세요)|채움|비워(?:\s*(?:줘|주세요))?|비우(?:기|세요)|비움|주차\s*(?:완료|했(?:어|어요|습니다)|됐(?:어|어요|습니다)|처리(?:해\s*(?:줘|주세요))?|해\s*(?:줘|주세요))|주차|입차|출차|빈\s*자리|차\s*(?:들어갔|나갔|빠졌|뺐)(?:어|어요|습니다)|출차\s*(?:처리(?:해\s*(?:줘|주세요))?|완료)|사용\s*불가\s*(?:설정|해제)(?:해\s*(?:줘|주세요))?|(?:막아|차단)\s*(?:줘|주세요)|사용\s*가능(?:으로|하게)\s*(?:처리)?(?:해\s*(?:줘|주세요))?)$/.test(s);
  return request?c:{type:'unknown'};
 }
 return {type:'unknown'};
}
