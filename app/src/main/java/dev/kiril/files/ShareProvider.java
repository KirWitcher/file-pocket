package dev.kiril.files;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;

public class ShareProvider extends ContentProvider {
    static final Map<String,File> grants=new java.util.concurrent.ConcurrentHashMap<>();
    static Uri uri(Context c,File f) {
        String token=UUID.randomUUID().toString(); grants.put(token,f);
        c.getSharedPreferences("shares",0).edit().putString(token,f.getAbsolutePath()).apply();
        return new Uri.Builder().scheme("content").authority("dev.kiril.files.share").appendPath(token).appendPath(f.getName()).build();
    }
    private File file(Uri uri) throws FileNotFoundException {
        if(uri.getPathSegments().size()!=2) throw new FileNotFoundException();
        String token=uri.getPathSegments().get(0); File f=grants.get(token);
        if(f==null) {String p=getContext().getSharedPreferences("shares",0).getString(token,null); if(p!=null) f=new File(p);}
        if(f==null || !f.isFile()) throw new FileNotFoundException(); return f;
    }
    @Override public boolean onCreate(){return true;}
    @Override public ParcelFileDescriptor openFile(Uri u,String mode) throws FileNotFoundException {
        if(!"r".equals(mode)) throw new FileNotFoundException("Только чтение"); return ParcelFileDescriptor.open(file(u),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public String getType(Uri u){try{return MainActivity.mime(file(u));}catch(Exception e){return "application/octet-stream";}}
    @Override public Cursor query(Uri u,String[] projection,String s,String[] args,String sort) {
        try {File f=file(u); if(projection==null) projection=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}; MatrixCursor c=new MatrixCursor(projection); Object[] row=new Object[projection.length]; for(int i=0;i<row.length;i++) row[i]=projection[i].equals(OpenableColumns.DISPLAY_NAME)?f.getName():projection[i].equals(OpenableColumns.SIZE)?f.length():null; c.addRow(row); return c;} catch(Exception e){return null;}
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
