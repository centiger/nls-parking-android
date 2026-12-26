package kr.nls.parking;

/** Detect two distinct acceleration peaks; suppress repeated hits during a single impact. */
final class ShakeDetector {
    private long first=-1,last=-1,blockedUntil;
    private boolean high;
    void reset(){first=-1;last=-1;blockedUntil=0;high=false;}
    boolean sample(double magnitudeG,long now){
        if(magnitudeG<1.8){high=false;return false;}
        if(magnitudeG<2.6||high)return false;
        high=true;
        if(now<blockedUntil||(last>=0&&now-last<170))return false;
        last=now;
        if(first<0||now-first>950){first=now;return false;}
        first=-1;blockedUntil=now+1700;return true;
    }
}
