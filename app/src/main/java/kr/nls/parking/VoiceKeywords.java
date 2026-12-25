package kr.nls.parking;

import java.util.regex.Pattern;

/** Strict standalone radio trigger to avoid ordinary conversation starting transmission. */
final class VoiceKeywords {
    private static final Pattern START=Pattern.compile(
        "^(?:(?:주차\\s*관리|nls|엔엘에스)\\s*[,!]?\\s*)?(?:(?:무전|무선)\\s*(?:좀\\s*)?(?:송신|송출|발신|시작|보내(?:\\s*줘|\\s*주세요|기)?|할게|하기|해(?:줘|주세요)?|통신(?:시작)?)|(?:무전기|무전)\\s*(?:켜(?:줘|주세요)?|연결|열어(?:줘|주세요)?)|(?:송신|송출)\\s*(?:시작|해줘|해주세요))(?:\\s*(?:시작|해\\s*줘|해\\s*주세요|할게|할까요|합니다|할래|해주세요|해|줘|주세요|요|좀|부탁해))*[.!?\\s]*$",
        Pattern.CASE_INSENSITIVE);
    static boolean startWord(String s){return s!=null&&START.matcher(s.trim()).matches();}
}
