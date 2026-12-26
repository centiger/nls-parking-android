package kr.nls.parking;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Standalone radio commands only. A background conversation or a parking
 * instruction must not accidentally open the microphone for transmission. */
final class BackgroundRadioWords {
    private static final String INTRO="(?:(?:자|저기|지금|주차관리|엔엘에스|nls))*";
    private static final String DEVICE="(?:무전기?|무선기?|워키토키|무[젠진존션신]기|무전[끼키]|무선[끼키]|무전긔|무전기이)";
    private static final String FUZZY="(?:무젠|무진|무존|무슨|무션|무신)";
    private static final String ACTION="(?:송신|송출|전송|발신|통신|송심|송씬|송진|송싣|성신|송쉰|송싱|송친|종신|송실|송춘|송촐|송철|송쭐|송충|송츨|성출|전숭|전쏭|선신|선출|전송신|전송출|시작|사용|큐|켜|열어|보내|연결|말하기|하기|사용하기|통신시작)";
    private static final String TAIL="(?:(?:좀|시작|해주세요|해줘요|해줘|해줄래|해주라|해주시겠어요|해주십시오|켜줘|켜주세요|주십시오|주세요|줘요|줘|주라|할게요|할게|할래요|할래|하겠습니다|합니다|하자|부탁합니다|부탁해요|부탁해|해|요|기))*";
    private static final Pattern COMMAND=Pattern.compile("^"+INTRO+"(?:"+DEVICE+"(?:좀)?(?:"+ACTION+")?|"+FUZZY+"(?:좀)?"+ACTION+"|(?:송신|송출|전송|발신)(?:시작|해줘|해주세요))"+TAIL+"$");
    private static final Pattern EXPLICIT=Pattern.compile("^"+INTRO+"(?:"+DEVICE+"(?:좀)?"+ACTION+"|"+FUZZY+"(?:좀)?"+ACTION+"|(?:송신|송출|전송|발신)(?:시작|해줘|해주세요))"+TAIL+"$");
    private static final Pattern VETO=Pattern.compile("종료|중단|중지|취소|그만|멈춰|정지|끄|꺼|닫아|해제|금지|하지마|하지말|하지않|켜지마|켜지말|말아|주지마|안(?:켜|해|할|쓰|되|돼|보내|전송|송신|송출|사용)|아니야|아냐|말고|완료|이상|끝|마칩니다|롸저|로저|오버|사용법|방법|설정|버튼|기능|설명|뭐야|뭔지|무엇|왜|어떻게|어디|어딨|있어|있니|있나요|있냐|있습니까|있나|없냐|되나요|되니|인가요|인지|고장|배터리|충전|분실|찾아|없어|안돼|안되|했어|됐어|이어폰|스피커|헤드폰|와이파이|인터넷|무선랜|무선마우스|무선키보드|무선전화|무선마이크|블루투스|수신|채워|채우|칠해|비워|비우|주차완료|주차해|출차|입차|빈자리|몇자리|구역");
    private static final Pattern CUE=Pattern.compile(DEVICE+"|"+FUZZY+"|송신|송출|전송");
    static String compact(String input){
        if(input==null)return "";
        return Normalizer.normalize(input,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("[\\s,，.!?。·「」“”‘’:\\-]","");
    }
    static boolean veto(String input){return input!=null&&(input.contains("?")||VETO.matcher(compact(input)).find());}
    static boolean matches(String input){
        String s=compact(input);return s.length()>0&&s.length()<=26&&!veto(input)&&COMMAND.matcher(s).matches();
    }
    static boolean explicit(String input){return matches(input)&&EXPLICIT.matcher(compact(input)).matches();}
    static boolean likely(String input){String s=compact(input);return s.length()>0&&s.length()<=26&&CUE.matcher(s).find();}
    static String select(List<String> candidates){
        if(candidates==null||candidates.isEmpty())return null;
        String top=candidates.get(0);
        if(veto(top))return null;
        if(matches(top))return top;
        // Rescue a short command-like recognition error, never general speech.
        String s=compact(top);
        if(!likely(top)||s.length()>16)return null;
        // An alternate is accepted only if the best result already resembles
        // a standalone command (not a sentence mentioning a radio).
        if(!s.matches("^"+INTRO+"(?:"+DEVICE+"|"+FUZZY+")(?:좀)?(?:송|전|선|발|통|시작|켜|큐|보내|연결)[가-힣]{0,7}$"))return null;
        for(int i=1;i<Math.min(5,candidates.size());i++){
            String candidate=candidates.get(i);
            if(explicit(candidate))return candidate;
        }
        return null;
    }
    static ArrayList<String> hints(){return new ArrayList<>(Arrays.asList(
        "무전송신","무전송출","무선송신","무선송출","무전전송","무선전송","무전기","무전기 사용","무전기 큐","무전기 켜줘","무전기 시작","무전 시작","무전 송신해줘","무전 전송해줘","무전","무선"));
    }
}
