package net.finlandvpn.client;
import android.content.Context;
import android.os.SystemClock;
import java.io.*;
import java.nio.charset.StandardCharsets;
/** Fixed codes only: no caller-controlled text, exception messages, identifiers or configs. */
final class Diagnostics {
    enum Event { CONNECT_REQUEST, INTERFACE_UP, PEER_CONFIRMED, NO_NETWORK, NETWORK_AVAILABLE,
        CONNECTION_FAILED, USER_STOP, REVOKED, SERVICE_DESTROYED, PROFILE_IMPORTED, PROFILE_REJECTED,
        PROBE_OK, PROBE_FAILED, UPDATE_VERIFIED, UPDATE_REJECTED }
    private static long until;
    static synchronized boolean enabled(){return until>SystemClock.elapsedRealtime();}
    static synchronized void enable(boolean value){until=value?SystemClock.elapsedRealtime()+15*60*1000:0;}
    static File file(Context c){return new File(c.getNoBackupFilesDir(),"diagnostics.log");}
    static synchronized void record(Context c,Event e){
        if(!enabled())return;
        try{
            File f=file(c);
            if(f.length()>1024*1024-256){try(FileOutputStream truncate=new FileOutputStream(f)){}}
            try(FileOutputStream out=new FileOutputStream(f,true)){
                out.write((System.currentTimeMillis()+" "+e.name()+"\n").getBytes(StandardCharsets.UTF_8));
            }
        }catch(IOException ignored){}
    }
    static synchronized void clear(Context c){file(c).delete();}
    static synchronized String read(Context c)throws IOException{
        File f=file(c);if(!f.exists())return "Журнал пуст.";
        if(f.length()>1024*1024)throw new IOException();
        try(InputStream in=new FileInputStream(f);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toString("UTF-8");
        }
    }
}
