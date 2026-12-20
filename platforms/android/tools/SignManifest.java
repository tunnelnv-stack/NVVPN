import java.nio.file.*;
import java.security.*;
import java.util.Arrays;
import java.io.*;

/** Local publisher helper. Reads the existing Android keystore; never creates a key. */
public final class SignManifest {
    public static void main(String[] args)throws Exception{
        if(args.length!=3)throw new IllegalArgumentException("keystore manifest signature");
        char[] password=System.getenv("FINLAND_SIGNING_PASSWORD").toCharArray();
        try{
            KeyStore store=KeyStore.getInstance("JKS");try(InputStream in=Files.newInputStream(Paths.get(args[0]))){store.load(in,password);}
            PrivateKey key=(PrivateKey)store.getKey("finlandvpn",password);
            Signature signature=Signature.getInstance("SHA256withRSA");signature.initSign(key);byte[] bytes=Files.readAllBytes(Paths.get(args[1]));signature.update(bytes);byte[] signed=signature.sign();
            signature.initVerify(store.getCertificate("finlandvpn").getPublicKey());signature.update(bytes);if(!signature.verify(signed))throw new SecurityException();
            Files.write(Paths.get(args[2]),signed,StandardOpenOption.CREATE_NEW);
        }finally{Arrays.fill(password,'\0');}
    }
}
