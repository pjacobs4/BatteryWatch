package dev.watttrail.watch;

import android.content.*;
import android.content.pm.*;
import android.os.*;
import com.google.android.gms.wearable.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

final class Collector {
    static final ExecutorService worker=Executors.newSingleThreadExecutor();
    static final String PREF="watt";
    static SharedPreferences prefs(Context c){return c.getSharedPreferences(PREF,0);}
    static void dump(Consumer<String> lines,String... args) throws IOException {
        ArrayList<String> cmd=new ArrayList<>(Arrays.asList("/system/bin/dumpsys","-t","30"));
        Collections.addAll(cmd,args);
        java.lang.Process p=new ProcessBuilder(cmd).redirectErrorStream(true).start();
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(p.getInputStream(),StandardCharsets.UTF_8),32768)){
            String s;while((s=reader.readLine())!=null)lines.accept(s);
            if(!p.waitFor(2,TimeUnit.SECONDS)||p.exitValue()!=0)throw new IOException("System read failed");
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Interrupted");}
        finally{p.destroy();}
    }

    static final class History {
        final TreeMap<Long,Integer> levels=new TreeMap<>();
        final long now=System.currentTimeMillis();
        final ZoneId zone=ZoneId.systemDefault();
        final int year=LocalDate.now(zone).getYear();
        final DateTimeFormatter format=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.SSS",Locale.US);
        int last=-1;
        long bucket;
        final EventTrace trace=new EventTrace();
        // API 37 prints a wall clock timestamp followed by a 3-digit battery percentage.
        // Keep only aggregate counts of recognized event starts between level changes.
        void accept(String line){
            int k=0;while(k<line.length() && line.charAt(k)==' ')k++;
            if(line.length()<k+22 || line.charAt(k+2)!='-' || line.charAt(k+8)!=':' ||
                    line.charAt(k+18)!=' ' || !Character.isDigit(line.charAt(k+19)))return;
            try{
                int pct=Integer.parseInt(line.substring(k+19,k+22));
                if(pct<0 || pct>100)return;
                if(pct==last){trace.record(bucket,line);return;}
                LocalDateTime local=LocalDateTime.parse(year+"-"+line.substring(k,k+18),format);
                if(local.atZone(zone).toInstant().toEpochMilli()>now+60000)local=local.minusYears(1);
                long t=local.atZone(zone).toInstant().toEpochMilli();
                if(t>now-Archive.KEEP && t<=now){levels.put(t,pct);last=pct;bucket=t;trace.record(t,line);}
            }catch(RuntimeException ignored){}
        }
    }

    static Report capture(Context c,boolean manual) throws Exception {
        if(c.checkSelfPermission("android.permission.DUMP")!=PackageManager.PERMISSION_GRANTED)
            throw new IOException("Setup needed");
        BatteryParser parser=new BatteryParser();
        try{dump(parser::device,"sensorservice");}catch(IOException ignored){}
        dump(parser::line,"batterystats","--charged");
        Report r=parser.finish();
        History h=new History();
        boolean seed=manual && !prefs(c).getBoolean("hasHistory2",false);
        if(seed) {
            try{dump(h::accept,"batterystats","--history");}catch(IOException ignored){}
            r.events.addAll(h.trace.rows());
        }
        save(c,r,h.levels,manual);
        if(seed) prefs(c).edit().putBoolean("hasHistory2",true).putInt("groups",r.events.size()).apply();
        return r;
    }
    static void save(Context c,Report r,Map<Long,Integer> levels,boolean manual) throws Exception {
        r.captured=System.currentTimeMillis();
        r.level=c.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        if(r.level<0||r.level>100)r.level=-1;
        PackageManager pm=c.getPackageManager();
        Map<Integer,List<ApplicationInfo>> installed=new HashMap<>();
        for(ApplicationInfo a:pm.getInstalledApplications(0)){
            if(r.entries.containsKey(a.uid))installed.computeIfAbsent(a.uid,k->new ArrayList<>()).add(a);
        }
        SharedPreferences labels=c.getSharedPreferences("labels",0);
        SharedPreferences.Editor cache=labels.edit();
        for(Report.Entry e:r.entries.values()){
            if(e.energy==0 && e.activity.isEmpty())continue;
            List<ApplicationInfo> apps=installed.get(e.uid);
            String title=null;
            if(apps!=null && !apps.isEmpty()){
                e.packages.clear();
                for(ApplicationInfo app:apps)e.packages.add(app.packageName);
                ApplicationInfo first=apps.get(0);
                title=labels.getString(first.packageName,null);
                if(title==null || first.packageName.equals(c.getPackageName())){
                    try{title=pm.getApplicationLabel(first).toString().replace('\n',' ').trim();}
                    catch(Exception ignored){}
                    if(title!=null)cache.putString(first.packageName,title);
                }
            }
            if(title==null || title.isEmpty())title=e.packages.isEmpty()?"UID "+e.uid:e.packages.iterator().next();
            if(e.packages.size()>1)title=title+" +"+(e.packages.size()-1);
            e.name=switch(e.uid){
                case 0 -> "Kernel / root"; case 1000 -> "Android system"; case 1001 -> "Telephony";
                case 1002 -> "Bluetooth"; case 1010 -> "Wi-Fi service"; case 1013 -> "Media server";
                case 1041 -> "Audio server"; case 2000 -> "Android shell";
                default -> title;
            };
        }
        cache.apply();
        byte[] packet=Archive.encode(r,levels);
        while(packet.length>96000 && !r.events.isEmpty()){
            r.events.subList(0,Math.max(1,r.events.size()/3)).clear();
            packet=Archive.encode(r,levels);
        }
        if(packet.length>96000)packet=Archive.encode(r,Collections.emptyMap());
        Archive.get(c).save(packet);
        prefs(c).edit().remove("error").putLong("last",r.captured).putInt("points",Archive.get(c).levels(r.captured-Archive.KEEP,r.captured).size()).apply();
        send(c,r.captured,packet,manual);
    }
    static void send(Context c,long t,byte[] packet,boolean urgent){
        try{
            DataClient client=Wearable.getDataClient(c);
            PutDataRequest req=PutDataRequest.create(Archive.PATH+t).setData(packet);
            if(urgent) req.setUrgent();
            client.putDataItem(req).addOnSuccessListener(item->{
                prefs(c).edit().putLong("queued",t).apply();
                long now=System.currentTimeMillis();
                if(now-prefs(c).getLong("cleaned",0)>24*Archive.HOUR){
                    client.getDataItems().addOnSuccessListener(items->{
                        try{for(DataItem d:items){
                            String path=d.getUri().getPath();
                            if(path!=null && path.startsWith(Archive.PATH) &&
                                    Long.parseLong(d.getUri().getLastPathSegment())<now-Archive.KEEP)
                                client.deleteDataItems(d.getUri());
                        }}catch(RuntimeException ignored){}finally{items.release();}
                        prefs(c).edit().putLong("cleaned",now).apply();
                    });
                }
            }).addOnFailureListener(e->prefs(c).edit().putLong("syncFail",t).apply());
        }catch(RuntimeException ignored){prefs(c).edit().putLong("syncFail",t).apply();}
    }
    static String failure(Context c,Exception ex){
        String note=ex instanceof IOException?ex.getMessage():"Read failed";
        if(note==null || note.length()>48)note="Read failed";
        prefs(c).edit().putString("error",note).apply();return note;
    }
}
