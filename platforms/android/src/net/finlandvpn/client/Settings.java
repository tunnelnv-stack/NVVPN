package net.finlandvpn.client;
import android.content.*;
import java.util.*;
final class Settings {
    static final String TERMS="android-use-1.0";
    private final SharedPreferences prefs;
    Settings(Context c){prefs=c.getSharedPreferences("nvvpn-settings",Context.MODE_PRIVATE);}
    boolean accepted(){return TERMS.equals(prefs.getString("terms",""));}
    void accept(){prefs.edit().putString("terms",TERMS).apply();}
    Set<String> excluded(){return new HashSet<>(prefs.getStringSet("excluded",Collections.emptySet()));}
    void excluded(Set<String> names){prefs.edit().putStringSet("excluded",new HashSet<>(names)).apply();}
    long high(){return prefs.getLong("update-high",0);}
    void high(long n){if(n>high())prefs.edit().putLong("update-high",n).commit();}
    long retry(){return prefs.getLong("update-retry",0);}
    void retry(long n){prefs.edit().putLong("update-retry",n).apply();}
}
