package kr.nls.parking;

import java.util.ArrayList;
import java.util.Arrays;

/** Hints only: the speech service may ignore them. Validation is separate. */
final class VoiceBias {
    static ArrayList<String> commandWords(){
        ArrayList<String> words=new ArrayList<>(Arrays.asList(
            "무전", "무선", "무전기", "무선기","무전 전송","무선 전송","무전기 사용","무전기 큐","무전기 켜","무전기 시작","무전기 송신","무전기 송출", "무전 송신","무전 송출","무선 송신","무선 송출","무전 시작","무전기 켜줘",
            "만차","후문 만차","체육관 옆 만차","울타리 만차","농구장 만차","테니스장 만차","성가대석 만차","채워줘","칠해줘","칠해","색칠해줘","비워줘","채우기","비우기","주차 완료","출차 완료","빈자리","사용 불가","사용 가능","사용 불가 해제",
            "몇 자리 남았어","방금 명령 취소","번부터","번에서","번까지","구역 전체","구역 다","구역 전부","1번부터 5번까지","1번 3번 6번","채워","비워","1에서 6까지",
            "A구역","B구역","C구역","D구역","E구역","F구역",
            "에이 구역","비 구역","씨 구역","디 구역","이 구역","에프 구역",
            "채워 주세요","칠해 주세요","채워 놔","주차 처리","다 채워줘","다 칠해줘",
            "1번부터 3번까지 채워줘","1번부터 5번까지 칠해줘","1번 3번 6번 채워줘",
            "A1부터 A7까지","B1에서 6까지","C구역 1번부터 5번까지","울타리 1번부터 3번까지",
            "후문","울타리","측면도로","농구장","테니스코트","체육관 왼쪽","체육관 오른쪽","체육관 옆","후문쪽","울타리쪽","테니스장쪽","농구장쪽","성가대석","성가대석 전체 채워줘","울타리쪽 전부 채워줘","체육관 옆 전부 채워줘","후문쪽 다 채워줘","테니스장쪽 다 채워","농구장쪽 다 채워"));
        int[] max={15,7,16,14,8,10};
        String[] spoken={"에이","비","씨","디","이","에프"};
        for(int z=0;z<max.length;z++){
            words.add(spoken[z]+" 구역 만차");
            words.add(spoken[z]+" 구역 다 칠해줘");
            words.add(spoken[z]+" 구역 1번부터 3번까지 채워줘");
            for(int n=1;n<=max[z];n++)words.add(String.valueOf((char)('A'+z))+n);
            words.add(spoken[z]+" 1번 채워줘");
            words.add(spoken[z]+" 5번 칠해줘");
        }
        return words;
    }
    static ArrayList<String> endWords(){return new ArrayList<>(Arrays.asList("이상","이상입니다","종료","종료합니다","마칩니다","마치겠습니다","완료","완료했습니다","끝","끝입니다","롸저","로저","오버","송신 완료","송출 완료","무전 종료"));}
}
