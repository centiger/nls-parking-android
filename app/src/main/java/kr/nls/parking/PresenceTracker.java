package kr.nls.parking;

import android.os.Handler;
import com.google.android.gms.tasks.Task;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ServerValue;
import java.util.HashMap;
import java.util.Map;

/** Session-scoped presence with server timestamps. The installation key only
 * groups display rows; each session retains an independent disconnect cleanup. */
final class PresenceTracker {
    static final long HEARTBEAT_MS=15000;
    final Handler h; final DatabaseReference member; final String key, name;
    boolean active=true, connected=false, armed=false;
    int epoch;
    Runnable heartbeat, retry;
    PresenceTracker(Handler h, DatabaseReference member, String key, String name){
        this.h=h;this.member=member;this.key=key;this.name=name;
    }
    void connection(boolean value){
        if(!active)return;
        if(connected==value&&armed)return;
        connected=value;armed=false;clearTimers();
        int token=++epoch;
        if(value)arm(token);
    }
    boolean current(int token){return active&&connected&&epoch==token;}
    void arm(int token){
        if(!current(token))return;
        // Register server-side disconnect cleanup BEFORE publishing presence.
        member.onDisconnect().removeValue().addOnCompleteListener(t->{
            if(!current(token))return;
            if(t.isSuccessful()){armed=true;beat(token);}
            else{retry=()->arm(token);h.postDelayed(retry,5000);}
        });
    }
    void beat(int token){
        if(!current(token)||!armed)return;
        Map<String,Object> m=new HashMap<>();
        m.put("name",name);m.put("deviceKey",key);m.put("lastSeen",ServerValue.TIMESTAMP);
        member.setValue(m);
        heartbeat=()->beat(token);h.postDelayed(heartbeat,HEARTBEAT_MS);
    }
    void clearTimers(){
        if(heartbeat!=null)h.removeCallbacks(heartbeat);
        if(retry!=null)h.removeCallbacks(retry);
        heartbeat=null;retry=null;
    }
    Task<Void> stop(){
        if(!active)return null;
        active=false;connected=false;armed=false;epoch++;clearTimers();
        // Do not cancel the onDisconnect operation: it is the fallback if the
        // client goes offline before the explicit remove reaches the server.
        return member.removeValue();
    }
}
