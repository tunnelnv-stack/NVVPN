package net.finlandvpn.client;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Canonical, signed Android-only envelope. No URLs or arbitrary paths from metadata. */
final class UpdateManifest {
    static final String REPOSITORY="tunnelnv-stack/NVVPN";
    final String version,hash,file;
    final long code,sequence,size,expires;
    private UpdateManifest(String v,long c,long seq,long s,String h,String f,long exp){version=v;code=c;sequence=seq;size=s;hash=h;file=f;expires=exp;}
    static UpdateManifest verify(byte[] bytes,byte[] sig,PublicKey key,String app,String current,long currentCode,long high,long now)throws Exception{
        if(bytes.length==0||bytes.length>16384||sig.length!=384||!key.getAlgorithm().equals("RSA")||((java.security.interfaces.RSAKey)key).getModulus().bitLength()!=3072)throw new SecurityException();
        Signature check=Signature.getInstance("SHA256withRSA");check.initVerify(key);check.update(bytes);if(!check.verify(sig))throw new SecurityException();
        String text=new String(bytes,StandardCharsets.UTF_8);
        if(!Arrays.equals(text.getBytes(StandardCharsets.UTF_8),bytes)||text.indexOf('\r')>=0)throw new SecurityException();
        String[] lines=text.split("\n",-1);
        String[] names={"repository","applicationId","platform","channel","version","versionCode","sequence","issued","expires","size","sha256","file"};
        if(lines.length!=14||!lines[0].equals("NVVPN-ANDROID-UPDATE-1")||!lines[13].isEmpty())throw new SecurityException();
        String[] v=new String[12];for(int i=0;i<names.length;i++){String prefix=names[i]+"=";if(!lines[i+1].startsWith(prefix))throw new SecurityException();v[i]=lines[i+1].substring(prefix.length());}
        if(!v[0].equals(REPOSITORY)||!v[1].equals(app)||!v[2].equals("android")||!v[3].equals("android-preview"))throw new SecurityException();
        if(compare(v[4],current)<=0)throw new SecurityException();
        long code=number(v[5]),sequence=number(v[6]),issued=number(v[7]),expires=number(v[8]),size=number(v[9]);
        if(code<=currentCode||code>2100000000L||sequence<high||sequence<=0||issued>now+600||expires<=now||expires<=issued||expires-issued>366L*86400||size<1||size>256L*1024*1024)throw new SecurityException();
        if(!v[10].matches("[0-9a-f]{64}")||!v[11].equals("NVVPN-Android-"+v[4]+".apk"))throw new SecurityException();
        return new UpdateManifest(v[4],code,sequence,size,v[10],v[11],expires);
    }
    static long number(String s){if(!s.matches("0|[1-9][0-9]{0,14}"))throw new SecurityException();return Long.parseLong(s);}
    static int compare(String a,String b){int[] x=version(a),y=version(b);for(int i=0;i<3;i++)if(x[i]!=y[i])return Integer.compare(x[i],y[i]);return 0;}
    private static int[] version(String s){
        if(!s.matches("(0|[1-9][0-9]{0,4})\\.(0|[1-9][0-9]{0,4})\\.(0|[1-9][0-9]{0,4})"))throw new SecurityException();
        String[] p=s.split("\\.");return new int[]{Integer.parseInt(p[0]),Integer.parseInt(p[1]),Integer.parseInt(p[2])};
    }
    static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte n:b)s.append(String.format(Locale.ROOT,"%02x",n&255));return s.toString();}
    static void verifyPayload(java.io.File file,long size,String expected,java.util.function.BooleanSupplier cancelled)throws Exception{
        if(file.length()!=size)throw new SecurityException();MessageDigest hash=MessageDigest.getInstance("SHA-256");
        try(java.io.InputStream in=new java.io.FileInputStream(file)){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){if(cancelled.getAsBoolean())throw new java.io.IOException("Cancelled");hash.update(b,0,n);}}
        if(!hex(hash.digest()).equals(expected))throw new SecurityException();
    }
    static boolean allowed(java.net.URL u){return u.getProtocol().equals("https")&&(u.getPort()==-1||u.getPort()==443)&&u.getUserInfo()==null&&Arrays.asList("api.github.com","github.com","release-assets.githubusercontent.com","objects.githubusercontent.com").contains(u.getHost());}
}
