package net.finlandvpn.client;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;

/** A single read-only URI. Android grants it only to the explicitly invoked installer. */
public final class UpdateProvider extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    private void check(Uri uri){if(!uri.getAuthority().equals(getContext().getPackageName()+".updates")||!"/verified.apk".equals(uri.getPath())||uri.getQuery()!=null||uri.getFragment()!=null)throw new SecurityException();}
    @Override public String getType(Uri uri){check(uri);return "application/vnd.android.package-archive";}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{check(uri);if(!mode.equals("r"))throw new SecurityException();return ParcelFileDescriptor.open(AndroidUpdates.apk(getContext()),ParcelFileDescriptor.MODE_READ_ONLY);}
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){
        check(uri);String[] columns=projection==null?new String[]{"_display_name","_size"}:projection;MatrixCursor result=new MatrixCursor(columns);Object[] values=new Object[columns.length];
        for(int i=0;i<columns.length;i++){if(columns[i].equals("_display_name"))values[i]="NVVPN-update.apk";else if(columns[i].equals("_size"))values[i]=AndroidUpdates.apk(getContext()).length();}result.addRow(values);return result;
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new SecurityException();}
    @Override public int delete(Uri u,String s,String[] a){throw new SecurityException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new SecurityException();}
}
