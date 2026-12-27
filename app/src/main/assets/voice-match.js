// Field-oriented recognition post-processing. Only zone pronunciation and
// command words may be repaired; never map one valid parking number to another.
import {parsePassiveVoice,parseVoice,normalizeFillAlias} from './voice-commands.js';
import {radioIntent,radioVeto,hasRadioCue} from './radio-intent.js';
import {hasZoneReference,zoneReference,limits} from './parking-targets.js';

const validTypes=new Set(['radio','parking','query','undo']);
const deny=/(?:(?:주지|채우지|비우지)\s*(?:마|말|않)|하지\s*마|하지\s*말|하지\s*않|하지\s*못|안\s*(?:채워|비워|(?:색\s*)?칠\s*해|해|할|하겠)|취소해라|아니야|말고|아니\s+(?:채워|비워|(?:색\s*)?칠\s*해)|그만|중지)/;
const zonePrefix={test:hasZoneReference};

function trim(s){
 return String(s??'').normalize('NFKC').replace(/[「」“”‘’]/g,'').replace(/\s+/g,' ').trim().replace(/[,.!·。]+$/,'').trim();
}

function corrected(text){
 return normalizeFillAlias(text).replace(/^(?:자|저기|잠깐만|주차\s*관리|엔엘에스|nls)\s*[,!]?\s*/i,'')
 .replace(/농구\s+장/g,'농구장')
 .replace(/(?:체육간|체육관)\s*(?:왼편|왼쪽|좌측)/g,'체육관 왼쪽')
 .replace(/(?:체육간|체육관)\s*(?:오른편|오른쪽|우측)/g,'체육관 오른쪽')
 .replace(/울타릴(?=\s|\d)/g,'울타리')
 .replace(/(?:체워|채어|채워|채우어|체어|채우|체우)\s*(?:놔(?:줘|주세요)?|놓아(?:줘|주세요)?|조|죠|주어|줘요|줘|주세요|주세여|주십시오|줄래|줄래요|세요)?(?=$|\s*(?:요|부탁해|부탁합니다)$)/g,'채워줘')
 .replace(/(?:비워|비어|비우어)\s*(?:조|죠|주어|줘요|줘|주세요|주세여|주십시오)?(?=$|\s*(?:요|부탁해|부탁합니다)$)/g,'비워줘')
 .replace(/(?:색\s*)?칠\s*(?:해|혜|해조|해죠)\s*(?:조|죠|줘|줘요|주세요|주세여|줄래)?$/g,'채워줘')
 .replace(/주차\s*(?:완뇨|완류|완료요)/g,'주차 완료')
 .replace(/출차\s*(?:완뇨|완류|완료요)/g,'출차 완료')
 .replace(/(?:체우기|채우기)\s*$/,'채워줘').replace(/비우기\s*$/,'비워줘')
 .replace(/(?:체워|채워)\s*주세?\s*$/,'채워줘').replace(/비워\s*주세?\s*$/,'비워줘')
 .replace(/\s*(?:부탁해요|부탁합니다|부탁해)\s*$/,'').trim();
}
export function matchVoice(input){
 const text=trim(input);
 if(!text||/[?？]/.test(text))return {type:'unknown',text};
 const radio=radioIntent(text);
 if(radio&&!deny.test(text))return {...radio,text,normalized:text};
 if(deny.test(text))return {type:'unknown',text};
 // Use the existing parser so the same absolute parking actions and protection rules apply.
 const normalized=corrected(text);
 let c=parsePassiveVoice(normalized);
 // A clear zone-leading short state is also a valid natural instruction.
 // Do not use this fallback for unrelated sentences or questions.
 if(c.type==='unknown'&&zonePrefix.test(normalized)&&!/\?|뭐야|아니|않|하지|할까|할까요|인지|인가|있니|있는지/.test(normalized)){
  if(/(?:주차|입차|출차|빈\s*자리|채움|비움|주차\s*(?:했어|됐어|완료)|차\s*(?:들어갔어|빠졌어|나갔어|뺐어))$/.test(normalized))c=parseVoice(normalized);
 }
 if(c.type==='parking'&&!zonePrefix.test(normalized))return {type:'unknown',text};
 if(c.type==='radio')return {type:'unknown',text}; // Radio intent is evaluated above.
 return {...c,text,normalized,fuzzy:normalized!==text};
}
function signature(c){
 return JSON.stringify([c.type,c.type==='parking'?c.value:null,!!c.unblock,[...(c.ids||[])].sort()]);
}
function conf(v){return typeof v==='number'&&v>=0&&v<=1?v:null;}
// Only likely parking commands are surfaced in the diagnostic UI.
export function isParkingCue(s){
 const n=corrected(trim(s));
 return hasZoneReference(n)||/^(?:[a-f]|에이|애이|비이?|삐|씨이?|시|디이?|띠|이이?|에프|애프|에푸|애푸)\s*(?:구역|구혁|지역|구간|라인|존|주차|[0-9])/i.test(n)||
 /^(?:후문|울타리|울타릴|펜스|농구\s*장|테니스\s*(?:코트|장)?|성가대|체육관|측면\s*도로)/.test(n)||
 /(?:만\s*차|채워|체워|칠\s*해|비워|주차\s*완료|출차\s*완료)\s*(?:줘요?|주세요|조|죠|요)?$/.test(n);
}
function domain(s){return hasRadioCue(s)||isParkingCue(s)||/무전|무선|무젠|무진|송신|송출|명령/.test(s);}
const legacyDomain=s=>hasRadioCue(s)||zonePrefix.test(s)||/무전|무선|무젠|무진|송신|송출|채워|체워|칠\s*해|비워|주차|출차|빈\s*자리|명령|구역/.test(s);
const isParking=c=>c.type==='parking';
const valid=c=>validTypes.has(c.type);
// Treat a reported confidence as a relative clue, not an absolute threshold.
// Providers often return low or missing scores for Korean letter + number commands.
const gap=(a,b)=>a.confidence!==null&&b.confidence!==null?a.confidence-b.confidence:null;
function weakAgainst(other,chosen){
 const d=gap(chosen,other);
 return d!==null&&d>=.18&&(other.confidence<.25||d>=.28);
}
function countSupport(items,c){
 return new Set(items.filter(x=>signature(x)===signature(c)).map(x=>x.text.replace(/\s|[,.!?]/g,''))).size;
}

export function selectVoice(input){
 const raw=Array.isArray(input)?input:[{text:String(input??'')}];
 const items=raw.slice(0,7).map((v,index)=>{const text=trim(typeof v==='string'?v:v?.text);return {index,confidence:conf(v?.confidence),...matchVoice(text)};}).filter(x=>x.text);
 if(!items.length)return {type:'unknown',text:''};
 const top=items[0], heard=top.text;
 const reject=(type='unknown')=>({type,text:heard,heard});
 // Never repair explicit negation, an out-of-range number or a cross-zone range.
 if(/[?？]/.test(heard)||deny.test(heard)||(top.type==='invalid'&&['bounds','cross-zone'].includes(top.reason))||(top.type==='unknown'&&radioVeto(heard))||(top.type!=='undo'&&/취소/.test(heard)))return reject(top.type==='invalid'?'invalid':'unknown');
 const parkingCue=isParkingCue(heard);
 if(top.type==='radio'||(!parkingCue&&!items.some(isParking)))return {...selectNonParkingVoice(input),heard};
 const candidates=items.filter(x=>valid(x)&&(!parkingCue||x.type!=='radio'||top.type==='radio'));
 if(!candidates.length)return reject(top.type==='invalid'?'invalid':'unknown');
 // Prefer a valid top result, even with a weak score. For a distorted top result,
 // a plausible complete parking alternative can recover a missed instruction.
 const chosen=candidates[0];
 // A truncated candidate cannot replace an explicit clear/blocked/query command.
 const clearCue=/비워|비우|비어|출차|빈\s*자리|남았|몇\s*(?:자리|대|칸)|사용\s*불가|사용\s*가능|차단|해제/;
 if(!valid(top)&&isParking(chosen)&&chosen.value===1&&clearCue.test(heard))return reject('ambiguous');
 if(chosen.implicit&&((!valid(top)&&clearCue.test(heard))||candidates.some(x=>isParking(x)&&!x.implicit&&x.value!==1&&x.ids?.some(id=>chosen.ids.includes(id)))))return reject('ambiguous');
 const supporters=countSupport(candidates,chosen);
 if(chosen.index>0){
  if(!domain(heard)&&supporters<2)return reject();
  if(isParking(chosen)){
   if(!parkingCue)return reject();
   const onlyZone=chosen.ids?.[0]?.[0];
   const full=onlyZone&&chosen.ids.length===limits[onlyZone]&&chosen.ids.every(id=>id[0]===onlyZone);
   if(full){
    // Never turn a garbled number or another zone into an entire-zone update.
    // A near "만차" transcription requires a matching complete alternate.
    const anchored=zoneReference(heard)===onlyZone;
    const completeScope=/(?:전부|전체|모두|몽땅|싹\s*다|다\s*(?:채|체|칠|비))|만\s*(?:차|자|찬|짜|쵸)/.test(heard);
    if(!anchored||!completeScope||/\d|(?:[일이삼사오육칠팔구십한두세네다섯여섯]+)\s*(?:번|칸|면)/.test(heard))return reject('ambiguous');
   }
   // Do not accept a deep, unsupported guess or a truncated implicit alternative.
   if(chosen.index>3&&supporters<2)return reject();
   if(chosen.confidence!==null&&chosen.confidence<.18&&supporters<2&&chosen.index>1)return reject();
   if(chosen.implicit&&supporters<2&&top.type==='invalid')return reject('ambiguous');
   if(gap(top,chosen)!==null&&gap(top,chosen)>.45&&supporters<2)return reject();
  }else if(chosen.index>3||((gap(top,chosen)??0)>.40&&supporters<2))return reject();
 }
 // A different valid target or action is a real conflict. Ignore only
 // substantially weaker alternatives; never guess between close candidates.
 const others=candidates.filter(x=>signature(x)!==signature(chosen));
 const dangerous=others.filter(x=>{
  if(weakAgainst(x,chosen))return false;
  // Missing scores: two or more distinct equivalent transcripts support the
  // leading interpretation, but competing early candidates remain ambiguous.
  if(chosen.index===0&&supporters>=2&&x.index>=3&&countSupport(candidates,x)===1&&gap(chosen,x)===null)return false;
  // Protect the former radio decision policy; parking has no low-score cutoff.
  if(!isParking(chosen)&&x.index>chosen.index+2&&(gap(chosen,x)===null||gap(chosen,x)>=.18))return false;
  return true;
 });
 if(dangerous.length)return reject('ambiguous');
 return {...chosen,heard,alternate:chosen.index>0};
}

// Keep the established radio/query path unchanged.
function selectNonParkingVoice(input){
 const raw=Array.isArray(input)?input:[{text:String(input??'')}];
 const items=raw.slice(0,7).map((v,index)=>{const text=trim(typeof v==='string'?v:v?.text);return {index,confidence:conf(v?.confidence),...matchVoice(text)};}).filter(x=>x.text);
 if(!items.length)return {type:'unknown',text:''};
 const top=items[0];
 // Explicit negation or explicit out-of-range number cannot be "corrected" to a different instruction.
 if(/[?？]/.test(top.text)||deny.test(top.text)||top.type==='invalid'||(top.type==='unknown'&&radioVeto(top.text))||(top.type!=='undo'&&/취소/.test(top.text)))return {type:top.type==='invalid'?'invalid':'unknown',text:top.text};
 const candidates=items.filter(x=>validTypes.has(x.type)&&(!(x.confidence!==null&&x.confidence<.18)||(x.index===0&&x.type==='radio'&&!x.fuzzy)));
 if(!candidates.length)return {type:'unknown',text:top.text};
 const chosen=candidates[0];
 // A truncated alternate must not turn an explicit clear/block instruction into an implicit fill.
 if(chosen.implicit&&((top.type==='unknown'&&/비워|비우|비어|출차|빈\s*자리|남았|몇\s*(?:자리|대|칸)|사용\s*불가|차단|해제/.test(top.text))||items.some(x=>x.type==='parking'&&!x.implicit&&x.value!==1&&x.ids?.some(id=>chosen.ids.includes(id)))))return {type:'ambiguous',text:top.text};
 const others=candidates.filter(x=>signature(x)!==signature(chosen));
 const supporters=candidates.filter(x=>signature(x)===signature(chosen)).length;
 if(chosen.index>0){
  if(chosen.index>3||(!legacyDomain(top.text)&&supporters<2))return {type:'unknown',text:top.text};
  if(top.confidence!==null&&chosen.confidence!==null&&top.confidence-chosen.confidence>.40&&supporters<2)return {type:'unknown',text:top.text};
 }
 const dangerous=others.filter(x=>x.index<=chosen.index+2||x.confidence!==null&&chosen.confidence!==null&&chosen.confidence-x.confidence<.18);
 if(dangerous.length){
  const strong=chosen.index===0&&chosen.confidence!==null&&chosen.confidence>=.72&&dangerous.every(x=>x.confidence!==null&&chosen.confidence-x.confidence>=.20);
  if(!strong)return {type:'ambiguous',text:top.text};
 }
 return {...chosen,alternate:chosen.index>0};
}
