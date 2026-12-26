package kr.nls.parking;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/** End-of-transmission intent in the recognized transcript.
 * A terminal word may be directly attached to the previous spoken sentence.
 * We deliberately do not match keywords in the middle of an utterance.
 */
final class RadioEndWords {
    private static final Pattern END=Pattern.compile(
        "(?:이상(?:입니다|이에요)?|종료(?:합니다|하겠습니다|할게요|할게|해줘|해주세요|됐습니다|되었습니다)?|"+
        "마칩니다|마치겠습니다|마칠게요|마칠게|마무리합니다|"+
        "완료(?:입니다|했습니다|합니다|하겠습니다|됐습니다|되었습니다|했어요|해요)?|"+
        "끝(?:입니다|낼게요|낼게|냅니다|났습니다|났어요)?|"+
        "롸저|롸져|라저|로저|라져|로져|roger|오버)$"
    );
    // Threshold phrases are not sign-offs, including transcripts with no spaces.
    private static final String NUM="(?:[0-9]+|[영공일이삼사오육칠팔구십백천만]+|몇|하나|한|둘|두|셋|세|넷|네|다섯|여섯|일곱|여덟|아홉|열(?:한|두|세|네|다섯|여섯|일곱|여덟|아홉)?)";
    private static final String UNIT="(?:대|개|칸|면|명|번|자리|곳|초|분|시간|미터|킬로미터|km|m|퍼센트|프로|원|장|건|회|층)";
    private static final Pattern QUANTITY=Pattern.compile(NUM+UNIT+"이상(?:입니다|이에요)?$");
    private static final Pattern DIGIT_THRESHOLD=Pattern.compile("[0-9]+이상(?:입니다|이에요)?$");
    private static final Pattern WORD_THRESHOLD=Pattern.compile("(?:^|[\\s,，、.;。!?！？:·])"+NUM+"\\s*이\\s*상(?:\\s*(?:입니다|이에요))?$");
    private static final Pattern DISTINCT_SIGNOFF=Pattern.compile("[,，、.;。!?！？:·]\\s*이\\s*상(?:\\s*(?:입니다|이에요))?$");
    private static final Pattern TRAILING=Pattern.compile("[\\s\\p{P}]+$");
    private static final Pattern SEPARATORS=Pattern.compile("[\\s\\p{P}]+");

    static boolean isEndWord(String text){
        if(text==null)return false;
        String raw=TRAILING.matcher(Normalizer.normalize(text,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).trim()).replaceAll("");
        if(raw.isEmpty())return false;
        String glued=SEPARATORS.matcher(raw).replaceAll("");
        if(!END.matcher(glued).find())return false;
        if((QUANTITY.matcher(glued).find()||DIGIT_THRESHOLD.matcher(glued).find()||WORD_THRESHOLD.matcher(raw).find())&&!DISTINCT_SIGNOFF.matcher(raw).find())return false;
        return true;
    }
}
