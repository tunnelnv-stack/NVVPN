package net.finlandvpn.client;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;

final class ProfileStore {
    private static final String ALIAS="FinlandVPN.Profile.v1";
    private final AtomicFile file,undo;
    ProfileStore(Context context) {
        file=new AtomicFile(new File(context.getNoBackupFilesDir(),"profile.aes"));
        undo=new AtomicFile(new File(context.getNoBackupFilesDir(),"endpoint-undo.aes"));
    }
    boolean exists() { return file.getBaseFile().exists() || new File(file.getBaseFile()+".bak").exists(); }
    private SecretKey key(boolean create) throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore"); store.load(null);
        if(!store.containsAlias(ALIAS)) {
            if(!create)throw new IOException("Profile key unavailable");
            KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
            generator.generateKey();
        }
        return (SecretKey)store.getKey(ALIAS,null);
    }
    void save(String value) throws Exception {
        Profile.parse(value);
        synchronized(ProfileStore.class){
            write(file,value,null);
            undo.delete();
        }
    }
    private void write(AtomicFile target,String value,byte[] aad)throws Exception{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,key(target==file));
        if(aad!=null)cipher.updateAAD(aad);
        byte[] plain=value.getBytes(StandardCharsets.UTF_8), encrypted;
        try { encrypted=cipher.doFinal(plain); } finally { Arrays.fill(plain,(byte)0); }
        FileOutputStream out=null;
        try { out=target.startWrite(); out.write(cipher.getIV()); out.write(encrypted); target.finishWrite(out); }
        catch(Exception e) { if(out!=null)target.failWrite(out); throw e; }
        if(!read(target,aad).equals(value))throw new IOException("Storage verification failed");
    }
    Profile load() throws Exception {
        synchronized(ProfileStore.class){return Profile.parse(read(file,null));}
    }
    private String read(AtomicFile target,byte[] aad)throws Exception{
        if(target.getBaseFile().length()>270000)throw new IOException("Invalid profile storage");
        byte[] bytes=target.readFully(); if(bytes.length<29||bytes.length>270000)throw new IOException("Invalid profile storage");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Arrays.copyOfRange(bytes,0,12)));
        if(aad!=null)cipher.updateAAD(aad);
        byte[] plain=cipher.doFinal(bytes,12,bytes.length-12);
        try { return new String(plain,StandardCharsets.UTF_8); } finally { Arrays.fill(plain,(byte)0); }
    }
    // The undo file contains only the old IP, authenticated against the exact new profile.
    private static byte[] binding(Profile p)throws Exception{
        byte[] bytes=p.config.getBytes(StandardCharsets.UTF_8);
        try{return java.security.MessageDigest.getInstance("SHA-256").digest(bytes);}
        finally{Arrays.fill(bytes,(byte)0);}
    }
    String previous(Profile p){
        synchronized(ProfileStore.class){
            try{return read(undo,binding(p));}catch(Exception e){return null;}
        }
    }
    private void requireCurrent(Profile expected)throws Exception{
        if(!load().config.equals(expected.config))throw new Profile.Invalid("Профиль изменился. Откройте его заново.");
    }
    void change(Profile p,String ip,boolean restore)throws Exception{
        synchronized(ProfileStore.class){
            requireCurrent(p);
            if(restore&&(ip==null||!ip.equals(previous(p))))throw new Profile.Invalid("Предыдущий адрес недоступен.");
            Profile next=p.changeHost(ip,restore);
            String prior=previous(p);
            try{
                write(undo,p.host(),binding(next));
                write(file,next.config,null);
            }catch(Exception e){
                if(prior!=null&&load().config.equals(p.config))write(undo,prior,binding(p));
                throw e;
            }
        }
    }
    void delete(Profile expected) throws Exception {
        synchronized(ProfileStore.class){
            requireCurrent(expected);
            file.delete();
            if(exists())throw new IOException("Delete failed");
            undo.delete();
            KeyStore store=KeyStore.getInstance("AndroidKeyStore"); store.load(null); store.deleteEntry(ALIAS);
        }
    }
}
