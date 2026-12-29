package dev.watttrail.watch;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import org.json.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** Each data item holds one compressed report plus optional historical battery levels. */
final class Archive extends SQLiteOpenHelper {
    static final String PATH="/watttrail/v1/";
    static final long HOUR=3600000L, KEEP=7*24*HOUR;
    private static Archive instance;
    static synchronized Archive get(Context ctx) {
        if(instance==null) instance=new Archive(ctx.getApplicationContext());
        return instance;
    }
    private Archive(Context c){super(c,"readings.db",null,2);}
    public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE readings (t INTEGER PRIMARY KEY, packet BLOB, cycle TEXT, totals TEXT)");
        db.execSQL("CREATE TABLE levels (t INTEGER PRIMARY KEY, pct INTEGER)");
        createEvents(db);
    }
    private void createEvents(SQLiteDatabase db){
        db.execSQL("CREATE TABLE IF NOT EXISTS events (t INTEGER, uid INTEGER, jobs INTEGER, locks INTEGER, top INTEGER, sync INTEGER, fg INTEGER, PRIMARY KEY(t,uid))");
    }
    public void onUpgrade(SQLiteDatabase db,int old,int newer){if(old<2)createEvents(db);}

    static byte[] encode(Report r,Map<Long,Integer> levels) throws Exception {
        JSONObject data=new JSONObject().put("t",r.captured).put("level",r.level)
                .put("start",r.start).put("time",r.onBattery).put("mac",r.fromMac);
        JSONArray entries=new JSONArray();
        for(Report.Entry e:r.entries.values()){
            if(e.energy<=0 && e.activity.isEmpty()) continue;
            entries.put(new JSONArray().put(e.uid).put(e.name).put(new JSONArray(e.packages))
                    .put(e.energy).put(new JSONObject(e.components)).put(new JSONObject(e.activity))
                    .put(new JSONObject(e.states)));
        }
        data.put("apps",entries);
        JSONArray history=new JSONArray();
        levels.forEach((t,p)->history.put(t.longValue()).put(p.intValue()));
        data.put("levels",history);
        JSONArray events=new JSONArray();
        for(long[] row:r.events){
            JSONArray batch=new JSONArray();
            for(long number:row)batch.put(number);
            events.put(batch);
        }
        data.put("events",events);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(GZIPOutputStream out=new GZIPOutputStream(bytes)){
            out.write(data.toString().getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }
    private static JSONObject unpack(byte[] data) throws Exception {
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        try(GZIPInputStream in=new GZIPInputStream(new ByteArrayInputStream(data))){
            byte[] block=new byte[8192]; int n;
            while((n=in.read(block))!=-1){
                if(buf.size()+n>2000000) throw new IOException("Oversized report");
                buf.write(block,0,n);
            }
        }
        return new JSONObject(buf.toString("UTF-8"));
    }
    static void map(JSONObject obj,Map<String,Double> out) throws Exception {
        Iterator<String> it=obj.keys();
        while(it.hasNext()){String key=it.next();out.put(key,obj.getDouble(key));}
    }
    private static Report decode(JSONObject json) throws Exception {
        Report r=new Report();
        r.captured=json.getLong("t");r.level=json.getInt("level");r.start=json.getString("start");
        r.onBattery=json.getLong("time");r.fromMac=json.optBoolean("mac");
        JSONArray entries=json.getJSONArray("apps");
        for(int i=0;i<entries.length();i++){
            JSONArray a=entries.getJSONArray(i);
            Report.Entry e=r.entry(a.getInt(0));e.name=a.getString(1);
            JSONArray pkgs=a.getJSONArray(2);
            for(int j=0;j<pkgs.length();j++) e.packages.add(pkgs.getString(j));
            e.energy=a.getDouble(3);
            map(a.getJSONObject(4),e.components);map(a.getJSONObject(5),e.activity);map(a.getJSONObject(6),e.states);
        }
        return r;
    }
    synchronized void save(byte[] packet) throws Exception {
        JSONObject data=unpack(packet);
        Report r=decode(data);
        long now=System.currentTimeMillis();
        if(r.captured<now-KEEP || r.captured>now+HOUR) return;
        JSONObject totals=new JSONObject();
        for(Report.Entry e:r.entries.values()) totals.put(String.valueOf(e.uid),e.energy);
        SQLiteDatabase db=getWritableDatabase(); db.beginTransaction();
        try{
            db.execSQL("INSERT OR REPLACE INTO readings VALUES(?,?,?,?)",
                    new Object[]{r.captured,packet,r.start,totals.toString()});
            JSONArray p=data.getJSONArray("levels");
            for(int i=0;i+1<p.length();i+=2){
                long t=p.getLong(i);int v=p.getInt(i+1);
                if(t>=now-KEEP && t<=r.captured && v>=0 && v<=100)
                    db.execSQL("INSERT OR IGNORE INTO levels VALUES(?,?)",new Object[]{t,v});
            }
            if(r.level>=0 && r.level<=100) db.execSQL("INSERT OR REPLACE INTO levels VALUES(?,?)",new Object[]{r.captured,r.level});
            JSONArray events=data.optJSONArray("events");
            if(events!=null)for(int j=0;j<events.length();j++){
                JSONArray a=events.getJSONArray(j);
                if(a.length()!=7 || a.getLong(0)<now-KEEP || a.getLong(0)>r.captured) continue;
                db.execSQL("INSERT OR REPLACE INTO events VALUES(?,?,?,?,?,?,?)",
                    new Object[]{a.getLong(0),a.getInt(1),a.getInt(2),a.getInt(3),a.getInt(4),a.getInt(5),a.getInt(6)});
            }
            db.execSQL("DELETE FROM events WHERE t<?",new Object[]{now-KEEP});
            db.execSQL("DELETE FROM levels WHERE t<?",new Object[]{now-KEEP});
            db.execSQL("DELETE FROM readings WHERE t<?",new Object[]{now-KEEP});
            db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }
    Map<Integer,int[]> activity(long start,long end){
        Map<Integer,int[]> rows=new LinkedHashMap<>();
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT uid,sum(jobs),sum(locks),sum(top),sum(sync),sum(fg) FROM events WHERE t>=? AND t<? GROUP BY uid",
                new String[]{""+start,""+end})){
            while(c.moveToNext()){
                int[] totals={c.getInt(1),c.getInt(2),c.getInt(3),c.getInt(4),c.getInt(5)};
                rows.put(c.getInt(0),totals);
            }
        }
        return rows;
    }
    boolean has(long time) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM readings WHERE t=?",new String[]{""+time})){
            return c.moveToFirst();
        }
    }
    byte[] packet(long t){
        String clause=t==0?"ORDER BY t DESC LIMIT 1":"WHERE t="+t;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT packet FROM readings "+clause,null)){
            return c.moveToFirst()?c.getBlob(0):null;
        }
    }
    Report read(long t) {
        try{byte[] b=packet(t);return b==null?null:decode(unpack(b));}
        catch(Exception err){return null;}
    }
    TreeMap<Long,Integer> levels(long start,long end) {
        TreeMap<Long,Integer> map=new TreeMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT t,pct FROM levels WHERE t BETWEEN ? AND ? ORDER BY t",
                new String[]{""+start,""+end})){
            while(c.moveToNext())map.put(c.getLong(0),c.getInt(1));
        }
        return map;
    }
    List<Trends.Interval> usage(long start,long end,int uid) {
        List<Trends.Interval> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT t,cycle,totals FROM readings WHERE t BETWEEN ? AND ? ORDER BY t",
                new String[]{""+start,""+end})){
            long t=0;String cycle=""; double prev=Double.NaN;
            while(c.moveToNext()){
                long next=c.getLong(0);String id=c.getString(1);
                double val=new JSONObject(c.getString(2)).optDouble(""+uid,Double.NaN);
                if(id.equals(cycle) && next-t>=60000 && val>=prev)
                    out.add(new Trends.Interval(t,next,val-prev));
                if(!id.equals(cycle) || next-t>=60000){
                    prev=val; t=next; cycle=id;
                }
            }
        } catch(JSONException ignored){}
        return out;
    }
    List<Long> times(){
        List<Long> times=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT t FROM readings ORDER BY t DESC",null)){
            while(c.moveToNext())times.add(c.getLong(0));
        }
        return times;
    }
}
