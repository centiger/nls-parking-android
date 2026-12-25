package kr.nls.parking;

import java.util.regex.Pattern;

/** Only complete, unambiguous partial phrases may request final recognition early; final intent is evaluated in JavaScript. */
final class VoiceKeywords {
    private static final Pattern START=Pattern.compile(
        "^(?:(?:주차\\s*관리|nls|엔엘에스)\\s*[,!]?\\s*)?(?:(?:무전기?|무선기?)\\s*(?:좀\\s*)?(?:송신|송출|전송|발신|시작|사용해줘|사용할게|큐|보내(?:\\s*줘|\\s*주세요|기)?|할게|하기|해(?:줘|주세요)?|통신(?:시작)?)|(?:무전기?|무선기?)\\s*(?:켜(?:줘|주세요)?|연결|열어(?:줘|주세요)?)|(?:송신|송출)\\s*(?:시작|해줘|해주세요))(?:\\s*(?:시작|해\\s*줘|해\\s*주세요|할게|합니다|할래|해주세요|해|줘|주세요|요|좀|부탁해))*[.!?\\s]*$",
        Pattern.CASE_INSENSITIVE);
    static boolean startWord(String s){return s!=null&&START.matcher(s.trim()).matches();}
}
