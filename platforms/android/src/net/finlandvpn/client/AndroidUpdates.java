package net.finlandvpn.client;
import android.content.*;
import android.content.pm.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class AndroidUpdates {
    static final String CERT="51623108a6fbb78802ce47a52d60838ff0b1813d02d4b89656b0c3e7a2a7a446";
    private static final String ROOT="https://github.com/"+UpdateManifest.REPOSITORY+"/releases/download/android-v";
    private final Context context;private final Settings settings;private final AtomicBoolean cancel;
    static final class UserError extends IOException{UserError(String s){super(s);}}
    AndroidUpdates(Context c,AtomicBoolean cancelled){context=c;settings=new Settings(c);cancel=cancelled;}
    static File apk(Context c){return new File(c.getNoBackupFilesDir(),"verified-update.apk");}
    static String message(Exception e){return e instanceof UserError?e.getMessage():"Обновление не прошло проверку или недоступно. Установка не запускалась.";}
    private void cancelled()throws IOException{if(cancel.get())throw new IOException("Cancelled");}
    private PublicKey trustedKey()throws Exception{
        PackageInfo p=context.getPackageManager().getPackageInfo(context.getPackageName(),PackageManager.GET_SIGNATURES);
        if(p.signatures==null||p.signatures.length!=1)throw new SecurityException();
        byte[] cert=p.signatures[0].toByteArray();if(!UpdateManifest.hex(MessageDigest.getInstance("SHA-256").digest(cert)).equals(CERT))throw new UserError("Для этой диагностической подписи канал обновлений отключён.");
        return CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(cert)).getPublicKey();
    }
    UpdateManifest check()throws Exception{
        trustedKey();if(System.currentTimeMillis()/1000<settings.retry())throw new UserError("GitHub ограничил запросы. Повторите после "+new java.text.SimpleDateFormat("dd.MM HH:mm",Locale.getDefault()).format(new Date(settings.retry()*1000))+".");
        String best=null;
        for(int page=1;page<=3;page++){
            JSONArray items=new JSONArray(new String(get("https://api.github.com/repos/"+UpdateManifest.REPOSITORY+"/releases?per_page=30&page="+page,1024*1024),"UTF-8"));
            for(int i=0;i<items.length();i++){
                JSONObject r=items.getJSONObject(i);String tag=r.optString("tag_name","");
                // Android preview releases cannot become Windows releases/latest.
                if(r.getBoolean("draft")||!r.getBoolean("prerelease")||r.isNull("published_at")||!tag.matches("android-v[0-9]+\\.[0-9]+\\.[0-9]+"))continue;
                String v=tag.substring(9);
                try{if(UpdateManifest.compare(v,BuildConfig.VERSION)>0&&(best==null||UpdateManifest.compare(v,best)>0))best=v;}catch(SecurityException ignored){}
            }
            if(items.length()<30)break;
        }
        if(best==null)return null;
        byte[] data=get(ROOT+best+"/android-manifest.txt",16384),sig=get(ROOT+best+"/android-manifest.sig",384);
        UpdateManifest m=UpdateManifest.verify(data,sig,trustedKey(),context.getPackageName(),BuildConfig.VERSION,BuildConfig.CODE,settings.high(),System.currentTimeMillis()/1000);
        if(!m.version.equals(best))throw new SecurityException();settings.high(m.sequence);return m;
    }
    private byte[] get(String url,int limit)throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();fetch(url,out,limit);return out.toByteArray();}
    private void fetch(String address,OutputStream out,long limit)throws Exception{
        URL u=new URL(address);long deadline=android.os.SystemClock.elapsedRealtime()+15*60*1000;
        for(int redirects=0;redirects<5;redirects++){
            cancelled();if(!UpdateManifest.allowed(u))throw new SecurityException();
            HttpURLConnection c=(HttpURLConnection)u.openConnection();
            c.setConnectTimeout(15000);c.setReadTimeout(15000);c.setInstanceFollowRedirects(false);c.setRequestProperty("User-Agent","NVVPN-Android/"+BuildConfig.VERSION);c.setRequestProperty("Accept-Encoding","identity");
            if(u.getHost().equals("api.github.com")){c.setRequestProperty("Accept","application/vnd.github+json");c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");}
            try{
                int code=c.getResponseCode();
                if(code>=300&&code<400){String location=c.getHeaderField("Location");if(location==null)throw new IOException();u=new URL(u,location);continue;}
                if(code==403||code==429){
                    long now=System.currentTimeMillis()/1000,until=now+300;
                    try{until=Math.max(until,Long.parseLong(c.getHeaderField("X-RateLimit-Reset")));}catch(Exception ignored){}
                    String retry=c.getHeaderField("Retry-After");try{until=Math.max(until,now+Long.parseLong(retry));}catch(Exception ignored){try{until=Math.max(until,new java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z",Locale.US).parse(retry).getTime()/1000);}catch(Exception ignoredAgain){}}
                    settings.retry(until);throw new UserError("GitHub ограничил запросы. Повторите позже; токен не требуется.");
                }
                if(code!=200)throw new UserError("GitHub недоступен или файл выпуска отсутствует (HTTP "+code+").");
                if(c.getContentLengthLong()>limit)throw new SecurityException();
                try(InputStream in=c.getInputStream()){byte[] b=new byte[32768];long count=0;int n;
                    while((n=in.read(b))!=-1){cancelled();count+=n;if(count>limit||android.os.SystemClock.elapsedRealtime()>deadline)throw new SecurityException();out.write(b,0,n);}
                }cancelled();return;
            }finally{c.disconnect();}
        }throw new SecurityException();
    }
    void download(UpdateManifest m)throws Exception{
        File temp=new File(context.getNoBackupFilesDir(),"update.partial"),target=apk(context);
        try{
            try(FileOutputStream out=new FileOutputStream(temp)){fetch(ROOT+m.version+"/"+m.file,out,m.size);out.getFD().sync();}
            verifyFile(temp,m);cancelled();if(target.exists()&&!target.delete())throw new IOException();if(!temp.renameTo(target))throw new IOException();
            Diagnostics.record(context,Diagnostics.Event.UPDATE_VERIFIED);
        }catch(Exception e){temp.delete();Diagnostics.record(context,Diagnostics.Event.UPDATE_REJECTED);throw e;}
    }
    void verifyDownloaded(UpdateManifest m)throws Exception{verifyFile(apk(context),m);}
    private void verifyFile(File f,UpdateManifest m)throws Exception{
        if(m.expires<=System.currentTimeMillis()/1000||m.sequence<settings.high()||f.length()!=m.size)throw new SecurityException();
        UpdateManifest.verifyPayload(f,m.size,m.hash,()->cancel.get());
        PackageInfo p=context.getPackageManager().getPackageArchiveInfo(f.getAbsolutePath(),PackageManager.GET_SIGNATURES);
        if(p==null||!p.packageName.equals(context.getPackageName())||p.versionCode!=m.code||!m.version.equals(p.versionName)||p.signatures==null||p.signatures.length!=1)throw new SecurityException();
        if(!UpdateManifest.hex(MessageDigest.getInstance("SHA-256").digest(p.signatures[0].toByteArray())).equals(CERT))throw new SecurityException();
        trustedKey();
    }
}
