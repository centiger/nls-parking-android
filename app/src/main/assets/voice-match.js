// Field-oriented recognition post-processing. Only zone pronunciation and
// command words may be repaired; never map one valid parking number to another.
import {parsePassiveVoice,parseVoice,normalizeFillAlias} from './voice-commands.js';

const validTypes=new Set(['radio','parking','query','undo']);
const deny=/(?:(?:주지|채우지|비우지)\s*(?:마|말|않)|하지\s*마|하지\s*말|하지\s*않|하지\s*못|안\s*(?:채워|비워|(?:색\s*)?칠\s*해|해|할|하겠)|취소해라|아니야|말고|아니\s+(?:채워|비워|(?:색\s*)?칠\s*해)|그만|중지)/;
const zonePrefix=/^(?:(?:자|저기|주차\s*관리|엔엘에스|nls)\s*[,!]?\s*)?(?:[a-f](?=\s*(?:\d|구역|존|전체|모두|[일이삼사오육칠팔구십열]))|(?:에이|애이|비이|비|삐|씨이|씨|시|디이|디|띠|이이|이|에프|애프|에푸|애푸)(?=\s*(?:\d|구역|존|[일이삼사오육칠팔구십열한두세네원투]))|울타리|펜스|측면\s*도로|후문|농구장|농구\s*장|테니스\s*코트|체육관\s*(?:왼쪽|오른쪽|좌측|우측))/i;

function trim(s){
 return String(s??'').normalize('NFKC').replace(/[「」“”‘’]/g,'').replace(/\s+/g,' ').trim().replace(/[,.!?·。]+$/,'').trim();
}

// Restricted fuzzy matching: whole utterance must be a short radio command.
// One known prefix/action may be slightly distorted, but not both at once.
const radioPrefixes=['무전','무선','무전기','무선기'];
const prefixAliases=['무젠','무진','무존','무슨','무션','무신'];
const radioActions=['송신','송출','발신','시작','연결','켜줘','해줘','보내줘','통신시작'];
const actionAliases={'송심':'송신','송씬':'송신','송진':'송신','송싣':'송신','성신':'송신','송쉰':'송신','송싱':'송신','송친':'송신','종신':'송신','송신해':'송신','송실':'송신','송춘':'송출','송촐':'송출','송철':'송출','송쭐':'송출','송충':'송출','송츨':'송출','성출':'송출'};
function radioMatch(text){
 if(deny.test(text)||/뭐야|무엇|왜|방법|버튼|어떻게|테스트|할까요|할까|아냐|않|하지|말자|기능|설정|했어|했니|됐어|되나요|되니|인가|인지|지금부터/.test(text))return null;
 let s=text.toLowerCase().replace(/^(?:(?:주차\s*관리|엔엘에스|nls|자|저기)\s*[,!]?\s*)/,'').replace(/\s+/g,'');
 if(s==='무전'||s==='무선')return {type:'radio',fuzzy:false};
 if(parseVoice(text).type==='radio')return {type:'radio',fuzzy:false};
 // Strip polite tails without accepting arbitrary radio-related conversation.
 s=s.replace(/(?:좀)?(?:시작해줘|시작해주세요|해주라|해줘|해주세요|합니다|할게|할래|해주세요|부탁해|좀|요)$/,'');
 for(const pre of [...radioPrefixes,...prefixAliases]){
  if(!s.startsWith(pre))continue;
  const action=s.slice(pre.length).replace(/^좀/,'');
  if(!action)continue;
  const exactPrefix=radioPrefixes.includes(pre),exactAction=radioActions.includes(action);
  if(exactPrefix&&exactAction)return {type:'radio',fuzzy:false};
  if(!exactPrefix&&exactAction&&['송신','송출','발신','시작'].includes(action))return {type:'radio',fuzzy:true};
  // No unrestricted edit distance on numbers or full sentences.
  if(exactPrefix&&actionAliases[action])return {type:'radio',fuzzy:true};
 }
 return null;
}
function corrected(text){
 return normalizeFillAlias(text).replace(/^(?:자|저기|잠깐만|주차\s*관리|엔엘에스|nls)\s*[,!]?\s*/i,'')
 .replace(/농구\s+장/g,'농구장')
 .replace(/(?:체육간|체육관)\s*(?:왼편|왼쪽|좌측)/g,'체육관 왼쪽')
 .replace(/(?:체육간|체육관)\s*(?:오른편|오른쪽|우측)/g,'체육관 오른쪽')
 .replace(/울타릴(?=\s|\d)/g,'울타리')
 .replace(/(?:체워|채어|채워|채우어)\s*(?:조|죠|주어|줘요|줘|주세요|주세여|주십시오)?(?=$|\s*(?:요|부탁해|부탁합니다)$)/g,'채워줘')
 .replace(/(?:비워|비어|비우어)\s*(?:조|죠|주어|줘요|줘|주세요|주세여|주십시오)?(?=$|\s*(?:요|부탁해|부탁합니다)$)/g,'비워줘')
 .replace(/주차\s*(?:완뇨|완류|완료요)/g,'주차 완료')
 .replace(/출차\s*(?:완뇨|완류|완료요)/g,'출차 완료')
 .replace(/(?:체우기|채우기)\s*$/,'채워줘').replace(/비우기\s*$/,'비워줘')
 .replace(/(?:체워|채워)\s*주세?\s*$/,'채워줘').replace(/비워\s*주세?\s*$/,'비워줘')
 .replace(/\s*(?:부탁해요|부탁합니다|부탁해)\s*$/,'').trim();
}
export function matchVoice(input){
 const text=trim(input);
 if(!text)return {type:'unknown',text};
 const radio=radioMatch(text);
 if(radio)return {...radio,text,normalized:text};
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
 if(c.type==='radio')return {type:'unknown',text}; // radio matching is handled above with full-utterance guard.
 return {...c,text,normalized,fuzzy:normalized!==text};
}
function signature(c){
 return JSON.stringify([c.type,c.type==='parking'?c.value:null,!!c.unblock,[...(c.ids||[])].sort()]);
}
function conf(v){return typeof v==='number'&&v>=0&&v<=1?v:null;}
function domain(s){return zonePrefix.test(s)||/무전|무선|무젠|무진|송신|송출|채워|체워|칠\s*해|비워|주차|출차|빈\s*자리|명령|구역/.test(s);}

// A valid alternate can rescue a distorted top transcript. Do not choose between
// different valid bay numbers or opposite actions unless the leading confidence
// is clearly stronger. Recognition services may omit confidences.
export function selectVoice(input){
 const raw=Array.isArray(input)?input:[{text:String(input??'')}];
 const items=raw.slice(0,7).map((v,index)=>{const text=trim(typeof v==='string'?v:v?.text);return {index,confidence:conf(v?.confidence),...matchVoice(text)};}).filter(x=>x.text);
 if(!items.length)return {type:'unknown',text:''};
 const top=items[0];
 // Explicit negation or explicit out-of-range number cannot be "corrected" to a different instruction.
 if(deny.test(top.text)||top.type==='invalid'||(top.type!=='undo'&&/취소/.test(top.text)))return {type:top.type==='invalid'?'invalid':'unknown',text:top.text};
 const candidates=items.filter(x=>validTypes.has(x.type)&&!(x.confidence!==null&&x.confidence<.18));
 if(!candidates.length)return {type:'unknown',text:top.text};
 const chosen=candidates[0];
 const others=candidates.filter(x=>signature(x)!==signature(chosen));
 const supporters=candidates.filter(x=>signature(x)===signature(chosen)).length;
 if(chosen.index>0){
  if(chosen.index>3||(!domain(top.text)&&supporters<2))return {type:'unknown',text:top.text};
  if(top.confidence!==null&&chosen.confidence!==null&&top.confidence-chosen.confidence>.40&&supporters<2)return {type:'unknown',text:top.text};
 }
 const dangerous=others.filter(x=>x.index<=chosen.index+2||x.confidence!==null&&chosen.confidence!==null&&chosen.confidence-x.confidence<.18);
 if(dangerous.length){
  const strong=chosen.index===0&&chosen.confidence!==null&&chosen.confidence>=.72&&dangerous.every(x=>x.confidence!==null&&chosen.confidence-x.confidence>=.20);
  if(!strong)return {type:'ambiguous',text:top.text};
 }
 return {...chosen,alternate:chosen.index>0};
}
