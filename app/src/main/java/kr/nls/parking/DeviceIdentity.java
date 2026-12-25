package kr.nls.parking;

import android.content.Context;
import android.content.SharedPreferences;

/** A private, random installation key. It is not the hardware identifier or account. */
final class DeviceIdentity {
    private static String key;
    static synchronized String get(Context context){
        if(key!=null)return key;
        SharedPreferences p=context.getSharedPreferences("nls_installation",Context.MODE_PRIVATE);
        key=p.getString("key",null);
        if(key==null||key.isEmpty()){
            key=java.util.UUID.randomUUID().toString();
            p.edit().putString("key",key).commit();
        }
        return key;
    }
}
