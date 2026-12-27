package kr.nls.parking;

/** Accelerometer-only, orientation-independent deliberate back-and-forth
 * gesture. Count alternating acceleration lobes, not steps or raw g peaks.
 * One shake is one complete back-and-forth motion (two opposing lobes). */
final class ShakeDetector {
    static final String DEFAULT="normal";
    private static final long MIN_GAP=75, COOLDOWN=1600, QUIET_MS=280;
    private String mode=DEFAULT;
    private double threshold=1.35;
    private long maxGap=225;
    private int needed=4;
    private long last=-1,blockedUntil,lastSample=-1,quietSince=-1;
    private boolean high,initialized,waitingQuiet;
    private double gx,gy,gz,px,py,pz,ax,ay,az;
    private double maxRaw,maxMotion;
    private int peaks,gestures,streak,rejected;
    static String validated(String value){
        return "high".equals(value)||"low".equals(value)||"safe".equals(value)?value:DEFAULT;
    }
    static String label(String value){
        switch(validated(value)){
            case "high":return "감도 높음";
            case "low":return "감도 낮음";
            case "safe":return "오작동 방지";
            default:return "감도 보통";
        }
    }
    static String instruction(String value){return "빠른 왕복 "+("safe".equals(validated(value))?"3회":"2회");}
    void setMode(String value){
        String next=validated(value);
        if(next.equals(mode))return;
        mode=next;
        switch(mode){
            case "high":threshold=1.10;maxGap=225;needed=4;break;
            case "low":threshold=1.65;maxGap=225;needed=4;break;
            case "safe":threshold=1.35;maxGap=220;needed=6;break;
            default:threshold=1.35;maxGap=225;needed=4;break;
        }
        reset();
    }
    void reset(){
        clearSequence();blockedUntil=0;lastSample=-1;high=false;initialized=false;waitingQuiet=false;quietSince=-1;
        maxRaw=maxMotion=0;peaks=gestures=rejected=0;
    }
    private void clearSequence(){last=-1;streak=0;px=py=pz=ax=ay=az=0;}
    int peaks(){return peaks;}
    int gestures(){return gestures;}
    int rejected(){return rejected;}
    int progress(){return streak;}
    int required(){return needed;}
    double maxRaw(){return maxRaw;}
    double maxMotion(){return maxMotion;}
    boolean sample(double x,double y,double z,long now){
        double magnitude=Math.sqrt(x*x+y*y+z*z);
        if(!Double.isFinite(magnitude))return false;
        maxRaw=Math.max(maxRaw,magnitude);
        if(!initialized||now<=lastSample||now-lastSample>300){
            double norm=Math.max(1e-6,magnitude);
            gx=x/norm;gy=y/norm;gz=z/norm;initialized=true;lastSample=now;
            clearSequence();high=false;quietSince=-1;
            return false;
        }
        long dt=Math.max(5,Math.min(100,now-lastSample));lastSample=now;
        double alpha=Math.exp(-dt/420.0);
        gx=alpha*gx+(1-alpha)*x;gy=alpha*gy+(1-alpha)*y;gz=alpha*gz+(1-alpha)*z;
        double dx=x-gx,dy=y-gy,dz=z-gz;
        double motion=Math.sqrt(dx*dx+dy*dy+dz*dz);
        maxMotion=Math.max(maxMotion,motion);
        if(motion<threshold*.43){high=false;}
        if(motion<0.58){
            if(quietSince<0)quietSince=now;
        }else quietSince=-1;
        // A continuous swing cannot immediately start/stop a second transmission.
        if(waitingQuiet){
            if(now<blockedUntil||quietSince<0||now-quietSince<QUIET_MS)return false;
            waitingQuiet=false;high=false;clearSequence();
        }
        if(streak>0&&now-last>maxGap){rejected++;clearSequence();}
        if(motion<threshold)return false;
        double ux=dx/motion,uy=dy/motion,uz=dz/motion;
        double opposite=ux*px+uy*py+uz*pz;
        boolean reversal=streak>0&&opposite<=-.58;
        // A sustained shock and its plateau are one pulse, not several.
        if(high&&!reversal)return false;
        if(last>=0&&now-last<MIN_GAP)return false;
        high=true;peaks++;
        // Require the next impulse to reverse direction along a consistent axis.
        double axis=ux*ax+uy*ay+uz*az;
        if(streak==0||!reversal||Math.abs(axis)<.70){
            if(streak>0)rejected++;
            streak=1;ax=ux;ay=uy;az=uz;
        }else streak++;
        px=ux;py=uy;pz=uz;last=now;
        if(streak<needed)return false;
        clearSequence();blockedUntil=now+COOLDOWN;waitingQuiet=true;quietSince=-1;gestures++;return true;
    }
}
