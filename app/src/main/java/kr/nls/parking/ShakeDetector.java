package kr.nls.parking;

/** Two distinct motion impulses, including horizontal shaking. Gravity is
 * estimated from the sensor vector rather than relying on total magnitude. */
final class ShakeDetector {
    private long first=-1,last=-1,blockedUntil,lastSample=-1;
    private boolean high,initialized;
    private double gx,gy,gz,px,py,pz;
    private double lastRaw,lastMotion,maxRaw,maxMotion;
    private int peaks,gestures;
    void reset(){
        first=-1;last=-1;blockedUntil=0;lastSample=-1;high=false;initialized=false;
        lastRaw=lastMotion=maxRaw=maxMotion=0;peaks=gestures=0;px=py=pz=0;
    }
    int peaks(){return peaks;}
    int gestures(){return gestures;}
    double maxRaw(){return maxRaw;}
    double maxMotion(){return maxMotion;}
    boolean sample(double x,double y,double z,long now){
        double magnitude=Math.sqrt(x*x+y*y+z*z);
        if(!Double.isFinite(magnitude))return false;
        lastRaw=magnitude;maxRaw=Math.max(maxRaw,magnitude);
        if(!initialized){
            // Avoid treating the first arbitrary orientation as a movement.
            double norm=Math.max(1e-6,magnitude);
            gx=x/norm;gy=y/norm;gz=z/norm;initialized=true;lastSample=now;
            return false;
        }
        long dt=Math.max(5,Math.min(100,now-lastSample));lastSample=now;
        // A slow gravity estimate keeps horizontal/back-and-forth impulses
        // visible even when total vector magnitude is close to 1 g.
        double alpha=Math.exp(-dt/420.0);
        gx=alpha*gx+(1-alpha)*x;gy=alpha*gy+(1-alpha)*y;gz=alpha*gz+(1-alpha)*z;
        double dx=x-gx,dy=y-gy,dz=z-gz;
        double motion=Math.sqrt(dx*dx+dy*dy+dz*dz);
        lastMotion=motion;maxMotion=Math.max(maxMotion,motion);
        if(magnitude<1.48&&motion<0.72)high=false;
        boolean strong=magnitude>=1.9||motion>=1.18;
        if(!strong)return false;
        double previous=Math.sqrt(px*px+py*py+pz*pz);
        // A true reversal is a distinct impulse even if total acceleration
        // has not crossed the low hysteresis threshold in between.
        boolean reversed=motion>=1.0&&previous>=0.7&&(dx*px+dy*py+dz*pz)<-0.18*motion*previous;
        if(high&&!reversed)return false;
        if(now<blockedUntil||(last>=0&&now-last<145))return false;
        high=true;last=now;px=dx;py=dy;pz=dz;peaks++;
        if(first<0||now-first>1250){first=now;return false;}
        first=-1;blockedUntil=now+1600;gestures++;return true;
    }
}
