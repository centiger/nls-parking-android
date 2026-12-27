// Deterministic natural-language parking commands. No network/microphone access.
import {radioIntent} from './radio-intent.js';
import {parseParkingTarget} from './parking-targets.js';
export const normalizeFillAlias=input=>String(input??'').replace(/(?:색\s*)?칠\s*해/g,'채워').replace(/(?:색\s*)?칠\s*하기/g,'채우기');
const clean=input=>normalizeFillAlias(input).normalize('NFKC').trim().replace(/[,.!?。·]+$/,'').trim()
 .replace(/^(?:(?:자|저기|잠깐만|주차\s*관리|엔엘에스|nls|지금)\s*[,!]?\s*)+/i,'');
const negative=/(?:취소|하지\s*(?:마|말|않)|(?:주지|채우지|비우지)\s*(?:마|말|않)|안\s*(?:채워|비워|해|할)|그만|중지|아니야|말고)/;
const undo=/^(?:방금|마지막)(?:\s*(?:명령|변경|작업|실행))?(?:을|를)?\s*(?:취소|되돌려|원상복구)(?:\s*(?:해\s*(?:줘|주세요)?|줘|주세요))?$/;
const undoLoose=/^(?:실행\s*)?(?:취소|되돌려|원상복구)(?:\s*(?:해\s*(?:줘|주세요)?|줘|주세요))?$/;
// Match the action at the END, so stray numbers/words in an utterance are rejected.
const polite='(?:\\s*(?:해\\s*)?(?:줘요|줘|주세요|주세여|주라|주십시오|부탁해요|부탁합니다|부탁해|요|해|하세요))?';
const request=(expr)=>new RegExp('(?:'+expr+')'+polite+'\\s*$','i');
const actions=[
 {value:0,unblock:true,re:request('사용\\s*불가\\s*(?:해제|풀어)|(?:차단|막은\\s*것)\\s*(?:해제|풀어)|사용\\s*가능(?:으로|하게)?(?:\\s*처리)?')},
 {value:2,re:request('사용\\s*불가(?:\\s*설정)?|폐쇄|막아|차단')},
 {value:0,re:request('비워|비우(?:기|세요)|비움|빈\\s*자리(?:로|변경|처리)?|출차(?:\\s*(?:완료|처리))?|차(?:가|를)?\\s*(?:빠졌(?:어|어요|습니다)?|나갔(?:어|어요|습니다)?|뺐(?:어|어요|습니다)?|빼)|주차\\s*해제|공석|차\\s*빼|빼줘')},
 {value:1,whole:true,re:request('만\\s*차(?:로|\\s*처리)?')},
 {value:1,re:request('채워|채우(?:기|세요)|채움|채워\\s*놔|채워\\s*놓아|주차(?:\\s*(?:완료|했(?:어|어요|습니다)?|됐(?:어|어요|습니다)?|되었(?:어|어요|습니다)?|시켜|처리|로|해))?|차(?:가|를)?\\s*(?:들어갔(?:어|어요|습니다)?|댔(?:어|어요|습니다)?|세웠(?:어|어요|습니다)?|있어)|입차|찼(?:어|어요|습니다)')}
];
const query=/(?:몇\s*(?:대|개|자리|칸)(?:\s*(?:남았(?:어|나요|니|습니까)?|있(?:어|나요|니|습니까)?))?|얼마나\s*남았(?:어|나요|니|습니까)?|(?:주차\s*)?현황(?:\s*(?:알려\s*(?:줘|주세요)|보여\s*(?:줘|주세요)))?|(?:남은\s*자리|빈\s*자리|주차\s*가능(?:한\s*자리)?)(?:\s*(?:알려\s*(?:줘|주세요)|몇\s*(?:대|자리|개|칸)|있(?:어|나요|니|습니까)))|자리\s*있(?:어|냐|나|나요))\s*$/;
function selection(body,{allowZoneOnly=false}={}){
 return parseParkingTarget(body.replace(/\s*(?:좀|부탁)\s*$/,'').trim(),{allowZoneOnly});
}
export function parseVoice(input){
 if(/[?？]/.test(String(input??'')))return {type:'unknown'};
 let s=clean(input);
 if(!s)return {type:'unknown'};
 if(radioIntent(s))return {type:'radio'};
 if(undo.test(s)||undoLoose.test(s))return {type:'undo'};
 if(negative.test(s))return {type:'unknown'};
 const q=s.match(query);
 if(q){
  const body=s.slice(0,q.index).trim();
  if(!body||/^(?:전체|전부|모든\s*구역)$/.test(body))return {type:'query',ids:[]};
  const p=selection(body,{allowZoneOnly:true});
  if(p.type==='selection')return {type:'query',ids:p.ids};
  return p.type==='invalid'?p:{type:'unknown'};
 }
 for(const a of actions){
  const m=s.match(a.re);
  if(!m)continue;
  const body=s.slice(0,m.index).trim();
  const p=selection(body,{allowZoneOnly:!!a.whole});
  if(p.type==='selection')return {type:'parking',ids:p.ids,value:a.value,unblock:!!a.unblock};
  if(p.type==='invalid')return p;
  return {type:'unknown'};
 }
 // A complete bare RANGE or LIST is a fill request, e.g. "B1에서 6까지".
 // A lone bay/zone/whole-zone reference (or a regular sentence) is not enough.
 const p=selection(s);
 if(p.type==='selection'&&['range','list'].includes(p.scope)&&p.ids.length>=2){
  return {type:'parking',ids:p.ids,value:1,unblock:false,implicit:true};
 }
 if(p.type==='invalid'&&['bounds','cross-zone'].includes(p.reason))return p;
 return {type:'unknown'};
}
export function parsePassiveVoice(input){
 const s=clean(input),c=parseVoice(input);
 if(c.type==='undo')return /^(?:방금|마지막)\s*(?:명령|변경|작업|실행)/.test(s)?c:{type:'unknown'};
 return c;
}
