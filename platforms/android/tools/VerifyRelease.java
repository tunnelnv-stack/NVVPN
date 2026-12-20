package net.finlandvpn.client;
import com.android.apksig.ApkVerifier;
import java.io.File;
import java.nio.file.*;
import java.security.MessageDigest;

/** Host check of the real signed APK and envelope through the application's verifier. */
public final class VerifyRelease {
    public static void main(String[] args)throws Exception{
        File apk=new File(args[0]);Path root=apk.toPath().getParent();
        ApkVerifier.Result result=new ApkVerifier.Builder(apk).setMinCheckedPlatformVersion(26).build().verify();
        if(!result.isVerified()||result.getSignerCertificates().size()!=1)throw new SecurityException("APK verification failed");
        java.security.cert.X509Certificate cert=result.getSignerCertificates().get(0);
        String fingerprint=UpdateManifest.hex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
        if(!fingerprint.equals("51623108a6fbb78802ce47a52d60838ff0b1813d02d4b89656b0c3e7a2a7a446"))throw new SecurityException("Unexpected Android signer");
        UpdateManifest manifest=UpdateManifest.verify(Files.readAllBytes(root.resolve("android-manifest.txt")),Files.readAllBytes(root.resolve("android-manifest.sig")),cert.getPublicKey(),"net.finlandvpn.client","0.1.0",1,0,System.currentTimeMillis()/1000);
        UpdateManifest.verifyPayload(apk,manifest.size,manifest.hash,()->false);
        if(!manifest.version.equals(args[1])||manifest.code!=Long.parseLong(args[2]))throw new SecurityException();
        System.out.println("PASS: original Android certificate, real APK signature, Android manifest signature, version, size and SHA-256");
    }
}
