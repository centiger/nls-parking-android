// Radio mode is intentionally recall-oriented: a short utterance mentioning a
// radio is enough. This ruleset consumes speech recognition text, not audio.
// Explicit parking instructions, stop/negation and unrelated wireless devices
// still take precedence so ordinary instructions do not accidentally transmit.
const compact=input=>String(input??'').normalize('NFKC').toLowerCase()
 .replace(/[\s,，.!?。·「」“”‘’:\-]/g,'');
const literal=/(?:무전기?|무선기?|워키토키)/;
const deviceAlias=/(?:무[젠진존션신]기|무전[끼키]|무선[끼키]|무전긔|무전기이)/;
const prefixAlias=/(?:무젠|무진|무존|무슨|무션|무신)/;
const action=/(?:송신|송출|전송|발신|통신|송심|송씬|송진|송싣|성신|송쉰|송싱|송친|종신|송실|송춘|송촐|송철|송쭐|송충|송츨|성출|전숭|전쏭|전송신|전송출)/;
const stop=/(?:종료|중단|중지|취소|그만|멈춰|멈추|정지|끄|꺼|닫아|해제|오프|off|stop|사용금지|금지|하지마|하지말|하지않|하지못|주지마|켜지마|켜지말|하지말자|안(?:켜|해|할|쓰|되|돼|보내|전송|송신|송출|사용)|아니야|말고|송신완료|송출완료|전송완료|무전완료|무전기완료|무선완료|무전끝|무선끝|무전이상|무전기끝|무전기이상|무전기완료|무전기?안|무선기?안)/;
const info=/(?:사용법|방법|기능|설정|버튼|설명|뭐야|뭔지|무엇|왜|어떻게|어디(?:에|있|야)|있(?:어|니|나요|습니까)|되나요|되니|인가요|인지|고장|수리|배터리|충전|분실|구매|가격|찾아|찾았|없어|없네|안돼|안되|했어|됐어|했니|됐니|송금|취식|이어폰|스피커|헤드폰|와이파이|인터넷|네트워크|무선랜|무선마우스|무선키보드|무선전화|무선청소기|무선마이크|무선카메라|블루투스|공유기|리모컨)/;
const parkingAction=/(?:만차|채워|채우|체워|칠해|칠하기|색칠|비워|비우|주차완료|주차해|주차처리|출차|입차|사용불가|사용가능|몇자리|몇칸|몇대|빈자리|남았|전체초기화|명령취소)/;
// Real bay reference plus a parking action => never reinterpret as a radio call.
const bay=/(?:[a-f](?:구역|존|[0-9일이삼사오육칠팔구십열한두세네원투])|(?:에이|애이|비이|비|삐|씨이|씨|시|디이|디|띠|이이|이|에프|애프|에푸|애푸)(?:구역|존|[0-9일이삼사오육칠팔구십열한두세네원투])|울타리|펜스|후문|농구장|테니스코트|테니스장|성가대석|성가대|체육관|측면도로)/;
const bareAction=/^(?:자|저기|지금|주차관리|nls|엔엘에스)?(?:송신|송출|전송|발신|통신|무전시작)(?:좀|시작|해줘|해주세요|해|할게|할게요|합니다|부탁해|부탁합니다|요|해줄래)*$/;
export function hasRadioCue(input){const s=compact(input);return literal.test(s)||deviceAlias.test(s)||(prefixAlias.test(s)&&action.test(s))||bareAction.test(s);}
export function radioVeto(input){
 const s=compact(input);
 if(!hasRadioCue(s))return false;
 // A clear negative or an explicit information request must not be rescued by
 // an alternate recognition candidate containing only "무전기".
 return stop.test(s)||info.test(s)||/(?:이상(?:입니다)?|완료(?:입니다|했습니다|합니다|하겠습니다|됐습니다|되었습니다|했어요|해요)?|끝(?:입니다|낼게요|낼게|냅니다|났습니다|났어요)?|마칩니다|마치겠습니다|마칠게요|마칠게|마무리합니다|롸저|로저|로져|오버)$/.test(s)||(parkingAction.test(s)&&(bay.test(s)||/(?:주차완료|주차해|출차|빈자리|채워|칠해|비워)/.test(s)))||
  /(?:^|무전기?|무선기?)(?:수신대기|수신확인|수신만)/.test(s);
}
export function radioIntent(input){
 const s=compact(input);
 if(!s||s.length>42||radioVeto(s))return null;
 if(literal.test(s))return {type:'radio',fuzzy:false};
 if(deviceAlias.test(s))return {type:'radio',fuzzy:true};
 // Ambiguous words such as "무슨" only count when paired with a radio action.
 if(prefixAlias.test(s)&&action.test(s)&&s.length<=24)return {type:'radio',fuzzy:true};
 if(bareAction.test(s))return {type:'radio',fuzzy:false};
 return null;
}
