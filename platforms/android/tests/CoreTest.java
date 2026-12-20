package net.finlandvpn.client;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.net.URL;

public class CoreTest {
    static int checks;
    static KeyPair keys;
    static final long NOW=1805673600L;
    static void check(boolean pass){checks++;if(!pass)throw new AssertionError("Core check "+checks);}
    static byte[] sign(String s)throws Exception{Signature signature=Signature.getInstance("SHA256withRSA");signature.initSign(keys.getPrivate());signature.update(s.getBytes(StandardCharsets.UTF_8));return signature.sign();}
    static String manifest(){return "NVVPN-ANDROID-UPDATE-1\nrepository=tunnelnv-stack/NVVPN\napplicationId=net.finlandvpn.client\nplatform=android\nchannel=android-preview\nversion=0.3.0\nversionCode=3\nsequence=3\nissued="+(NOW-60)+"\nexpires="+(NOW+3600)+"\nsize=123\nsha256="+new String(new char[64]).replace('\0','a')+"\nfile=NVVPN-Android-0.3.0.apk\n";}
    static UpdateManifest verify(String s,byte[] sig,long high)throws Exception{return UpdateManifest.verify(s.getBytes(StandardCharsets.UTF_8),sig,keys.getPublic(),"net.finlandvpn.client","0.2.0",2,high,NOW);}
    static void reject(String s)throws Exception{try{verify(s,sign(s),0);throw new AssertionError("Unsafe signed manifest accepted");}catch(SecurityException|IllegalArgumentException expected){checks++;}}
    public static void main(String[] args)throws Exception{
        TunnelHealth.Counters c=TunnelHealth.Counters.parse("private_key=DO_NOT_REPORT\nrx_bytes=0\ntx_bytes=1\nlast_handshake_time_sec=100\n");
        check(TunnelHealth.evaluate(c,101,0,true)==TunnelHealth.State.CONNECTING);
        check(TunnelHealth.evaluate(c,101,45000,true)==TunnelHealth.State.ERROR);
        c.rx=1;check(TunnelHealth.evaluate(c,101,0,true)==TunnelHealth.State.CONNECTED);
        check(TunnelHealth.evaluate(c,101,60000,false)==TunnelHealth.State.CONNECTING);
        check(TunnelHealth.evaluate(c,280,60000,true)==TunnelHealth.State.ERROR);
        check(TunnelHealth.evaluate(c,90,60000,true)==TunnelHealth.State.ERROR);
        c.handshake=0;check(TunnelHealth.evaluate(c,101,60000,true)==TunnelHealth.State.ERROR);
        c.handshake=100;c.rx=100;c.tx=200;
        TunnelHealth.PathProof path=new TunnelHealth.PathProof();
        check(path.observe(c));path.changed(c);
        check(!path.observe(c));
        check(TunnelHealth.evaluate(c,101,0,true,path.observe(c))==TunnelHealth.State.CONNECTING);
        check(TunnelHealth.evaluate(c,101,45000,true,path.observe(c))==TunnelHealth.State.ERROR);
        c.tx++;check(!path.observe(c)); // An unanswered outgoing packet is not proof.
        c.rx++;check(path.observe(c));
        check(TunnelHealth.evaluate(c,101,0,true,path.observe(c))==TunnelHealth.State.CONNECTED);
        path.changed(c);check(!path.observe(c)); // Another handoff invalidates prior proof.
        c.rx++;check(!path.observe(c));c.tx++;check(path.observe(c));
        check(TunnelHealth.evaluate(c,101,0,false,path.observe(c))==TunnelHealth.State.CONNECTING);
        try{TunnelHealth.Counters.parse("rx_bytes=-1");throw new AssertionError();}catch(IllegalArgumentException ok){checks++;}
        KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA");generator.initialize(3072);keys=generator.generateKeyPair();
        String m=manifest();UpdateManifest verified=verify(m,sign(m),3);check(verified.code==3&&verified.size==123&&verified.version.equals("0.3.0"));
        try{verify(m,sign(m),4);throw new AssertionError();}catch(SecurityException ok){checks++;}
        byte[] signature=sign(m);signature[0]^=1;try{verify(m,signature,0);throw new AssertionError();}catch(SecurityException|SignatureException ok){checks++;}
        for(String[] replacement:new String[][]{
            {"platform=android","platform=windows-x64"},{"channel=android-preview","channel=stable"},
            {"repository=tunnelnv-stack/NVVPN","repository=other/NVVPN"},{"applicationId=net.finlandvpn.client","applicationId=other.client"},
            {"version=0.3.0","version=0.2.0"},{"version=0.3.0","version=0.1.0"},{"version=0.3.0","version=00.3.0"},
            {"versionCode=3","versionCode=2"},{"sequence=3","sequence=0"},{"sequence=3","sequence=-1"},
            {"size=123","size=0"},{"size=123","size=999999999999"},{"size=123","size=00123"},
            {"issued="+(NOW-60),"issued="+(NOW+1000)},{"expires="+(NOW+3600),"expires="+(NOW-1)},
            {"file=NVVPN-Android-0.3.0.apk","file=../payload.apk"},{"sha256=aa","sha256=AA"},
            {"\nsize=123\n","\nsize=123\nsize=456\n"},{"\n","\r\n"}})reject(m.replace(replacement[0],replacement[1]));
        reject(m+"untrusted=extra\n");reject(m.substring(0,m.length()-1));
        check(UpdateManifest.compare("0.10.0","0.9.9")>0);check(UpdateManifest.compare("1.0.0","0.99.99")>0);
        check(UpdateManifest.allowed(new URL("https://github.com/tunnelnv-stack/NVVPN")));
        for(String s:new String[]{"http://github.com/a","https://github.com.attacker.test/a","https://user@github.com/a","https://github.com:444/a","https://localhost/a"})check(!UpdateManifest.allowed(new URL(s)));
        java.nio.file.Path payload=java.nio.file.Files.createTempFile("nvvpn-synthetic-payload",".tmp");
        try{
            byte[] data={1,2,3};java.nio.file.Files.write(payload,data);String hash=UpdateManifest.hex(MessageDigest.getInstance("SHA-256").digest(data));
            UpdateManifest.verifyPayload(payload.toFile(),3,hash,()->false);checks++;
            try{UpdateManifest.verifyPayload(payload.toFile(),4,hash,()->false);throw new AssertionError();}catch(SecurityException ok){checks++;}
            java.nio.file.Files.write(payload,new byte[]{3,2,1});
            try{UpdateManifest.verifyPayload(payload.toFile(),3,hash,()->false);throw new AssertionError();}catch(SecurityException ok){checks++;}
            try{UpdateManifest.verifyPayload(payload.toFile(),3,hash,()->true);throw new AssertionError();}catch(java.io.IOException ok){checks++;}
        }finally{java.nio.file.Files.deleteIfExists(payload);}
        System.out.println("Core checks passed: "+checks);
    }
}
