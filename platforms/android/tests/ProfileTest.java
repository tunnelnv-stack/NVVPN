package net.finlandvpn.client;
import java.util.*;

public class ProfileTest {
    static int checks=0;
    // Public synthetic fixture. Never a real peer, not bundled in the application.
    static final String K=Base64.getEncoder().encodeToString(new byte[]{1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31,32});
    static final String VALID="[Interface]\nPrivateKey="+K+"\nAddress=10.14.0.9/32\nDNS=1.1.1.1, 1.0.0.1\nHeaderProtectionKey="+K+"\nRandomTrailers=on\nDisableCookies=on\nS1=12\nS2=12\nS3=12\nS4=12\nH1=1\nH2=2\nH3=3\nH4=4\nJc=5\nJmin=10\nJmax=50\nContentPaddingAddition=10-100\nRekeyAfterTime=100-120\nRekeyTimeout=3-7\nRejectAfterTime=150-180\nKeepaliveTimeout=5-15\nMaxHandshakeAttempts=15-20\nI1=<r 2><b 0x858000010001>\n[Peer]\nPublicKey="+K+"\nPresharedKey="+K+"\nEndpoint=192.0.2.1:8443\nAllowedIPs=0.0.0.0/0, ::/0\nPersistentKeepalive=25\n";
    static void check(boolean pass){checks++;if(!pass)throw new AssertionError("Check "+checks);}
    static void reject(String value) throws Exception {
        try{Profile.parse(value);throw new AssertionError("Invalid profile accepted");}
        catch(Profile.Invalid e){check(!e.getMessage().contains(K));}
    }
    public static void main(String[] args) throws Exception {
        Profile p=Profile.parse(VALID);check(p.address.equals("10.14.0.9"));check(p.mtu==1280);check(p.dns.size()==2);
        String u=p.userspace();
        check(u.startsWith("private_key=010203"));check(u.contains("header_protection_key=010203"));
        check(u.contains("random_trailers=1\n"));check(u.contains("disable_cookies=1\n"));check(!u.contains(K));
        for(String s:Arrays.asList("content_padding_addition=10-100","rekey_after_time=100-120","rekey_timeout=3-7","reject_after_time=150-180","keepalive_timeout=5-15","max_handshake_attempts=15-20","i1=<r 2><b 0x858000010001>","persistent_keepalive_interval=25","allowed_ip=::/0"))check(u.contains(s+"\n"));
        check(u.indexOf("public_key=")<u.indexOf("allowed_ip="));
        check(Profile.parse("\uFEFF"+VALID.replace("\n","\r\n")).address.equals(p.address));
        reject(VALID.replace("::/0","2001:db8::/32"));
        reject(VALID.replace("0.0.0.0/0, ::/0","0.0.0.0/0"));
        reject(VALID.replace("RandomTrailers=on","RandomTrailers=off"));
        reject(VALID.replace("PrivateKey="+K,"PrivateKey=secret-not-for-logs"));
        reject(VALID.replace("[Peer]","PostUp=do-something\n[Peer]"));
        reject(VALID+"[Peer]\nPublicKey="+K);
        reject(VALID.replace("DNS=","DNS=1.1.1.1\nDNS="));
        reject(VALID.replace("192.0.2.1:8443","vpn.example.com:8443"));
        reject(VALID.replace("10.14.0.9/32","10.14.0.9/24"));
        reject(VALID.replace("Jmin=10","Jmin=70"));
        reject(VALID.replace("ContentPaddingAddition=10-100","ContentPaddingAddition=100-10"));
        reject(VALID.replace("H1=1","H1=4294967296"));
        reject(VALID.replace("<r 2><b 0x858000010001>","<r 2><b 0x8>"));
        reject(VALID.replace("DNS=1.1.1.1, 1.0.0.1","DNS=::1"));
        reject(VALID.replace("Endpoint=192.0.2.1:8443","Endpoint=192.0.2.1:0"));
        reject(VALID.replace("S1=12","S1=-1"));
        reject(VALID+"\u0000");reject(new String(new char[65537]).replace('\0','a'));
        String styled="\uFEFF"+VALID.replace("Endpoint=","  eNdPoInT  =  ").replace(":8443",":8443  # 192.0.2.1:8443").replace("\n","\r\n");
        Profile original=Profile.parse(styled);
        Profile edited=original.changeHost("9.9.9.9",false);
        check(edited.config.equals(styled.replace("=  192.0.2.1","=  9.9.9.9")));
        check(edited.endpoint.equals("9.9.9.9:8443"));
        check(edited.userspace().equals(u.replace("192.0.2.1","9.9.9.9")));
        check(edited.changeHost(original.host(),true).config.equals(styled));
        check(Profile.parse(VALID.replace(":8443",":443")).changeHost("8.8.4.4",false).port().equals("443"));
        for(String bad:new String[]{"","localhost","01.2.3.4","127.0.0.1","9.9.9.9","10.0.0.1","100.64.0.1","169.254.1.1","192.168.0.1","172.31.1.4","203.0.113.1","224.0.0.1","8.8.8.8:80","1.2.3.256","::1"," 8.8.4.4","8.8.4.4\n"}){
            try{edited.changeHost(bad,false);throw new AssertionError("Invalid address accepted");}
            catch(Profile.Invalid e){check(!e.getMessage().contains(K));}
        }
        System.out.println("Profile checks passed: "+checks);
    }
}
