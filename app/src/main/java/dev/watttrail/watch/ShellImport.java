package dev.watttrail.watch;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.*;

/** Optional Mac refresh. Only the authorized ADB shell may submit a report. No data export. */
public final class ShellImport extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    private void shell(){
        if(Binder.getCallingUid()!=2000)throw new SecurityException("ADB shell only");
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        shell();
        if(!"/reading".equals(uri.getPath()) || !mode.startsWith("w"))throw new FileNotFoundException();
        try{
            ParcelFileDescriptor[] pipe=ParcelFileDescriptor.createPipe();
            Collector.worker.execute(()->{
                try(BufferedReader reader=new BufferedReader(new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(pipe[0])))){
                    BatteryParser p=new BatteryParser();
                    String s; boolean end=false; boolean battery=false;
                    while((s=reader.readLine())!=null){
                        if(s.equals("WATT_END")){end=true;break;}
                        if(s.equals("WATT_STATS")){battery=true;continue;}
                        if(battery)p.line(s);else p.device(s);
                    }
                    if(!end)throw new IOException("Interrupted import");
                    Report r=p.finish();r.fromMac=true;
                    Collector.save(getContext(),r,Collections.emptyMap(),true);
                }catch(Exception ex){Collector.failure(getContext(),ex);}
            });
            return pipe[1];
        }catch(IOException e){throw new FileNotFoundException();}
    }
    @Override public Bundle call(String method,String arg,Bundle extras){
        shell();Bundle b=new Bundle();
        if("status".equals(method)){
            SharedPreferences prefs=Collector.prefs(getContext());
            for(String k:List.of("last","queued","syncFail"))b.putLong(k,prefs.getLong(k,0));
            b.putString("error",prefs.getString("error","none"));
            b.putInt("groups",prefs.getInt("groups",0));
            b.putInt("points",prefs.getInt("points",0));
            Report r=Archive.get(getContext()).read(0);
            if(r!=null){
                b.putInt("apps",r.ranked(null,false).size());b.putBoolean("fromMac",r.fromMac);
                b.putInt("wifi",r.ranked(Report.WIFI,null).size());
            }
        }return b;
    }
    public String getType(Uri u){return null;}
    public Cursor query(Uri u,String[] p,String s,String[] a,String o){return null;}
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
