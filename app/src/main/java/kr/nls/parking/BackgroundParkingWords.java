package kr.nls.parking;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** A complete explicit parking command, not a substring of conversation.
 * Zone aliases correspond to the physical map; all IDs remain unchanged. */
final class BackgroundParkingWords {
    private static final int[] LIMITS={15,7,16,14,8,10};
    private static final String[] ALIASES={
        "후문|후몬|에이|애이|a",
        "(?:체육관|체육간)(?:왼쪽|왼편|좌측|좌편|옆쪽|옆)|비이|비|삐|b",
        "울타리|울타릴|펜스|측면도로|씨이|씨|시|c",
        "농구장|디이|디|띠|d",
        "테니스코트|테니스장|테니스|이이|이|e",
        "성가대석|성가대썩|성가대자리|성가대|(?:체육관|체육간)(?:오른쪽|오른편|우측|우편)|에프|애프|에푸|애푸|f"};
    private static final String MARKER="(?:(?:주차구역|구역|구혁|지역|구획|존|라인|구간|측|쪽|앞|옆|주차장|자리))*(?:에서|의|에|은|는|을|를)?";
    private static final Pattern[] ZONES=new Pattern[6];
    private static final Pattern VETO=Pattern.compile("말고|하지마|하지말|하지않|주지마|주지말|안채|안칠|안비|못채|못칠|취소|아니야|아냐|어떻게|왜|몇자리|몇개|몇면|얼마|했어|했니|했나요|됐어|됐니|되었|되나요|되니|할까|할래|채울까|비울까|칠할까|채웠|칠했|비웠|전부아니|아닌|아닐|만차냐|만차니|만차인가|만차인지|만차나요|만차래|만차라고|내가말한|들었|맞아");
    private static final Pattern ACTION=Pattern.compile("(만차(?:로|처리)?|채워|체워|채어|체어|채우어|채우기|채우세요|색칠해|칠해|칠혜|칠하기|주차완료|주차완뇨|주차처리|주차해|비워|비어|비우어|비우기|비우세요|출차완료|출차완뇨|출차해|빈자리로)(?:놔|놓아|해)?(?:주세요|주세여|줘요|줘|조|죠|주어|주라|주십시오|줄래|주실래요|주시겠어요|부탁합니다|부탁해요|부탁해|요|세요)?$");
    private static final Pattern WHOLE=Pattern.compile("(?:(?:싹)?다|(?:전부|전체|모두|몽땅)(?:다)?|모든(?:주차면|자리|칸)|통째로|전석|전구간|전체주차면|전체자리|젼부|전부다|가득|꽉)(?:를|을)?");
    private static final Pattern RANGE=Pattern.compile("^(?:에서부터|부터서|부터|에서|~|–|—|-|내지)");
    private static final Pattern LIST=Pattern.compile("^(?:[,、;/]+|이랑|하고|랑|와|과|및|그리고|또|플러스)");
    private static final Map<String,Integer> NUMBERS=new HashMap<>();
    private static final Pattern NUM;
    static{
        for(int i=0;i<6;i++)ZONES[i]=Pattern.compile("^(?:"+ALIASES[i]+")"+MARKER);
        String[] sino={"","일","이","삼","사","오","육","칠","팔","구"};
        for(int i=1;i<=99;i++)NUMBERS.put(i<10?sino[i]:(i<20?"십":sino[i/10]+"십")+sino[i%10],i);
        String[] nativeWords={"한","두","세","네","다섯","여섯","일곱","여덟","아홉","열","열한","열두","열세","열네","열다섯","열여섯"};
        for(int i=0;i<nativeWords.length;i++)NUMBERS.put(nativeWords[i],i+1);
        String[] extras={"하나","둘","셋","넷","열하나","열둘","열셋","열넷","원","투","쓰리","포","파이브","식스","세븐","에이트","나인","영","공","제로"};
        int[] values={1,2,3,4,11,12,13,14,1,2,3,4,5,6,7,8,9,0,0,0};
        for(int i=0;i<extras.length;i++)NUMBERS.put(extras[i],values[i]);
        List<String> words=new ArrayList<>(NUMBERS.keySet());words.sort(Comparator.comparingInt(String::length).reversed());
        NUM=Pattern.compile("^(?:[0-9]+|"+String.join("|",words)+")");
    }
    static final class Command {
        final char zone; final List<String> ids; final int value;
        Command(int z,Collection<Integer> ns,int v){
            zone=(char)('A'+z);value=v;List<String> tmp=new ArrayList<>();
            for(int n:ns)tmp.add(""+zone+n);ids=Collections.unmodifiableList(tmp);
        }
        boolean same(Command b){return b!=null&&zone==b.zone&&value==b.value&&ids.equals(b.ids);}
    }
    private static String compact(String s){
        return s==null?"":Normalizer.normalize(s,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
          .replaceAll("(?<=\\d)\\s+(?=\\d)",",").replaceAll("[\\s.!。·:「」“”‘’]","").replaceAll("^(?:(?:자|저기|잠깐만|지금|주차관리|엔엘에스|nls)[,，]?)+","");
    }
    private static int zone(String s){for(int i=0;i<6;i++)if(ZONES[i].matcher(s).find())return i;return -1;}
    private static String stripZone(String s,int z){return ZONES[z].matcher(s).replaceFirst("");}
    private static boolean veto(String s){return s==null||s.contains("?")||VETO.matcher(compact(s)).find();}
    static boolean likely(String s){String t=compact(s);return zone(t)>=0&&(ACTION.matcher(t).find()||t.contains("채워")||t.contains("칠해")||t.contains("비워")||t.contains("주차완료")||wholeHint(s)>=0);}
    // Only use a lower-ranked hypothesis for a clearly zone-specific full-zone
    // command with a small action-word recognition error. Never infer a zone or number.
    private static int wholeHint(String input){
        if(veto(input))return -1;
        String s=compact(input);int z=zone(s);if(z<0)return -1;
        String rest=stripZone(s,z);
        if(rest.matches("(?:(?:다|전부|전체|모두|몽땅)(?:다)?)?(?:만자|만찬|만짜|만쵸)(?:요|로|처리)?"))return z;
        if(rest.matches("(?:다|전부|전체|모두|몽땅|싹다)(?:다)?(?:채워|체워|채어|체어|칠해|칠혜)(?:주|주세|주서|즈어)$"))return z;
        return -1;
    }
    static boolean clearCue(String s){return parse(s)!=null||wholeHint(s)>=0;}
    private static boolean weak(float[] scores,int better,int worse){
        return scores!=null&&scores.length>Math.max(better,worse)&&scores[better]>=0&&scores[worse]>=0&&scores[better]-scores[worse]>=.22f;
    }
    private static int readNumber(String s,Matcher m){try{return NUMBERS.containsKey(m.group())?NUMBERS.get(m.group()):Integer.parseInt(m.group());}catch(Exception e){return -1;}}
    private static String afterNumber(String s,Matcher m){return s.substring(m.end()).replaceFirst("^(?:번(?:째)?|칸|면|호)(?:자리)?","");}
    static Command parse(String input){
        if(veto(input))return null;
        String s=compact(input);if(s.length()>100)return null;
        Matcher action=ACTION.matcher(s);if(!action.find())return null;
        String a=action.group(1);
        int value=a.startsWith("비우")||a.startsWith("비워")||a.startsWith("비어")||a.startsWith("출차")||a.startsWith("빈자리")?0:1;
        s=s.substring(0,action.start()).replaceFirst("(?:좀|주차면을|자리를|을|를|만)$","");
        int z=zone(s);if(z<0)return null;
        String rest=stripZone(s,z);
        SortedSet<Integer> ids=new TreeSet<>();
        if(WHOLE.matcher(rest).matches()||(rest.isEmpty()&&a.startsWith("만차"))){for(int n=1;n<=LIMITS[z];n++)ids.add(n);return new Command(z,ids,value);}
        if(a.startsWith("만차"))return null; // a short full-zone report cannot designate a numbered bay
        // In background, a bare zone and bare range are never commands.
        rest=rest.replaceFirst("(?:모두|전부|전체|싹다|다)$","");
        for(int i=0;i<20;i++){
            Matcher first=NUM.matcher(rest);if(!first.find())return null;
            int n=readNumber(rest,first);if(n<1||n>LIMITS[z])return null;
            String tail=afterNumber(rest,first);
            Matcher range=RANGE.matcher(tail);
            if(range.find()){
                tail=tail.substring(range.end());
                // "이" alone can mean number 2; repeated E must explicitly name the zone.
                int endZone=zone(tail);
                if(tail.startsWith("이")&&!tail.startsWith("이구역")&&!tail.startsWith("이이"))endZone=-1;
                if(endZone>=0){if(endZone!=z)return null;tail=stripZone(tail,z);}
                Matcher end=NUM.matcher(tail);if(!end.find())return null;
                int k=readNumber(tail,end);if(k<1||k>LIMITS[z])return null;
                for(int j=Math.min(n,k);j<=Math.max(n,k);j++)ids.add(j);
                tail=afterNumber(tail,end).replaceFirst("^까지","");
            }else ids.add(n);
            if(tail.isEmpty())return new Command(z,ids,value);
            Matcher list=LIST.matcher(tail);
            if(list.find()){
                rest=tail.substring(list.end());
                int next=zone(rest);
                if(rest.startsWith("이")&&!rest.startsWith("이구역")&&!rest.startsWith("이이"))next=-1;
                if(next>=0){if(next!=z)return null;rest=stripZone(rest,z);}
            }else if(tail.matches("^(?:[0-9].*|[일이삼사오육칠팔구십한두세네다여아열].*)")&&rest.substring(0,first.end()).length()>0&&rest.substring(first.end()).matches("^(?:번|칸|면|호).*")){
                rest=tail; // spoken list with bay counters, e.g. 1번 3번 6번
            }else return null;
        }
        return null;
    }
    static Command select(List<String> choices,float[] scores){
        if(choices==null||choices.isEmpty()||veto(choices.get(0)))return null;
        Command best=parse(choices.get(0));int chosen=0;
        if(best==null){
            int z=wholeHint(choices.get(0));
            if(z<0)return null;
            for(int i=1;i<Math.min(4,choices.size());i++){
                Command c=parse(choices.get(i));
                if(c!=null&&c.zone=='A'+z&&c.value==1&&c.ids.size()==LIMITS[z]){
                    if(scores!=null&&scores.length>i&&scores[0]>=0&&scores[i]>=0&&scores[0]-scores[i]>.45f)return null;
                    best=c;chosen=i;break;
                }
            }
            if(best==null)return null;
        }
        for(int i=0;i<Math.min(7,choices.size());i++){
            if(i==chosen)continue;
            Command alternative=parse(choices.get(i));
            if(alternative==null||best.same(alternative))continue;
            // Conflicting near alternatives must not change a parking zone/count.
            if(i<Math.max(3,chosen+2)||scores!=null&&scores.length>i&&scores.length>chosen&&scores[i]>=0&&scores[chosen]>=0&&!weak(scores,chosen,i)){
                if(!weak(scores,chosen,i))return null;
            }
        }
        return best;
    }
    static ArrayList<String> hints(){
        ArrayList<String> out=new ArrayList<>();
        String[] names={"후문쪽","체육관 옆","울타리쪽","농구장쪽","테니스장쪽","성가대석"};
        for(int i=0;i<names.length;i++){
            out.add(names[i]+" 만차");out.add((char)('A'+i)+"구역 만차");out.add(names[i]+" 전부 채워줘");out.add(names[i]+" 다 채워줘");
            out.add(names[i]+" 전체 비워줘");out.add((char)('A'+i)+"구역 전체 채워줘");
        }
        return out;
    }
}
