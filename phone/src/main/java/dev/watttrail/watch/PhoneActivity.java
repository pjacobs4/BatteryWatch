package dev.watttrail.watch;

import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.google.android.gms.wearable.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static dev.watttrail.watch.Report.*;

public final class PhoneActivity extends Dashboard implements DataClient.OnDataChangedListener {
    static final ExecutorService io=Executors.newSingleThreadExecutor();
    DataClient client;
    boolean settings,started;
    String status="Checking watch…";
    int saved;
    TextView statusView;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);init(false);
        latest=db.read(0);chooseBase(0);render();
    }
    @Override protected void onStart(){
        super.onStart();started=true;
        try{
            client=Wearable.getDataClient(this);
            client.addListener(this);
            pull();
        }catch(Exception ex){say("Google Play services unavailable");}
    }
    @Override protected void onStop(){
        started=false;
        if(client!=null)client.removeListener(this);
        super.onStop();
    }
    void say(String s){status=s;if(statusView!=null)statusView.setText(s);}
    void request(){
        if(client==null){say("Google Play services unavailable");return;}
        say("Checking connection…");
        pull();
        Wearable.getNodeClient(this).getConnectedNodes().addOnSuccessListener(nodes->{
            if(nodes.isEmpty()){say("Watch offline · showing saved readings");return;}
            for(Node n:nodes)Wearable.getMessageClient(this).sendMessage(n.getId(),"/batterywatch/refresh",new byte[0])
                .addOnSuccessListener(id->{
                    say("Refresh requested");
                    new Handler(Looper.getMainLooper()).postDelayed(()->{
                        if(started && "Refresh requested".equals(status))pull();
                    },6000);
                })
                .addOnFailureListener(e->say("Open BatteryWatch on the watch to refresh"));
        }).addOnFailureListener(e->say("Watch connection unavailable"));
    }
    void pull(){
        client.getDataItems().addOnSuccessListener(items->{
            io.execute(()->{
                try{for(DataItem d:items)accept(d,false);}
                finally{items.release();}
                getSharedPreferences("archive",0).edit().putBoolean("import2",true).apply();
                runOnUiThread(this::received);
            });
        }).addOnFailureListener(e->say("Check the watch connection"));
    }
    @Override public void onDataChanged(DataEventBuffer events){
        for(DataEvent event:events){
            if(event.getType()!=DataEvent.TYPE_CHANGED)continue;
            DataItem item=event.getDataItem().freeze();
            io.execute(()->{accept(item,true);runOnUiThread(this::received);});
        }
    }
    void accept(DataItem item,boolean replace){
        String path=item.getUri().getPath();
        if(path==null||!path.startsWith(Archive.PATH))return;
        try{
            long t=Long.parseLong(item.getUri().getLastPathSegment());
            if(replace || !db.has(t) || !getSharedPreferences("archive",0).getBoolean("import2",false))db.save(item.getData());
        }catch(Exception ex){runOnUiThread(()->say("Could not read this update"));}
    }
    void received(){
        if(!started)return;
        Report r=db.read(0);
        if(r==null){say("Waiting for a watch reading");return;}
        say("Updated "+date(r.captured,"MMM d, HH:mm"));
        restore=scroll.getScrollY();latest=r;if(picked==null)chooseBase(mark);
        if(selected>=0&&!data.entries.containsKey(selected))selected=-1;
        render();
    }
    boolean historyOnly;
    Map<Integer,int[]> observed=Collections.emptyMap();
    long chartEnd;
    @Override long plotEnd(){return picked==null?latest.captured:chartEnd;}
    String window(){
        if(picked==null)return "";
        String first=date(picked.from,"MMM d");
        return first+" · "+date(picked.from,"HH:mm")+" – "+
            date(picked.to,first.equals(date(picked.to,"MMM d"))?"HH:mm":"MMM d HH:mm");
    }
    void clearPick(){
        picked=null;historyOnly=false;observed=Collections.emptyMap();limit=8;
        chooseBase(0);
    }
    @Override void selectInterval(Trends.Interval interval){
        if(interval==null){
            if(picked!=null){restore=scroll.getScrollY();clearPick();render();}
            Toast.makeText(this,"No drain recorded here. Tap a blue bar.",Toast.LENGTH_SHORT).show();return;
        }
        chartEnd=plotEnd();
        picked=interval;limit=8;tab=0;mark=0;base=null;
        Report a=db.read(interval.from),b=db.read(interval.to);
        historyOnly=b==null || !b.comparable(a);
        if(historyOnly){
            data=latest;
            observed=db.activity(interval.from,interval.to);
        }else{
            data=b.since(a);observed=Collections.emptyMap();
        }
        if(historyOnly && observed.keySet().stream().noneMatch(uid->!new Entry(uid).system()))tab=1;
        if(!historyOnly && data.ranked(null,false).isEmpty() && !data.ranked(null,true).isEmpty())tab=1;
        restore=scroll.getScrollY();
        render();
        ScrollView target=scroll;View chart=drainPanel;
        target.post(()->{
            if(chart==null||scroll!=target)return;
            // Keep the selected bar in view while revealing the contributing apps below.
            int ideal=Math.max(0,chart.getTop()-dp(16));
            if(target.getScrollY()<ideal)target.smoothScrollTo(0,ideal);
        });
    }
    static int count(int[] a){
        int total=0;for(int n:a)total+=n;return total;
    }
    void historicList(){
        List<Integer> keys=new ArrayList<>(observed.keySet());
        keys.removeIf(uid->new Entry(uid).system()!=(tab==1));
        keys.sort((l,r)->Integer.compare(count(observed.get(r)),count(observed.get(l))));
        if(keys.isEmpty()){
            note(observed.isEmpty()?"No app events were recorded for this interval.":"No starts in this group. Check the other tab.");
            return;
        }
        int max=count(observed.get(keys.get(0)));
        for(int i=0;i<Math.min(keys.size(),limit);i++){
            int uid=keys.get(i);
            Entry e=latest.entries.get(uid);
            String name=e==null?"UID "+uid:e.name;
            int[] counts=observed.get(uid);int sum=count(counts);
            row(name,sum+(sum==1?" event":" events"),(double)sum/max,tab==0?BLUE:CORAL,e,()->{
                StringBuilder details=new StringBuilder(window()+"\n\n");
                String[] labels={"Jobs","Wake locks","Top app","Syncs","Foreground events"};
                for(int k=0;k<counts.length;k++)if(counts[k]>0)
                    details.append(labels[k]).append("   ").append(counts[k]).append("\n");
                details.append("\nCounts show recorded activity starts. Energy estimates are unavailable for this interval.");
                new android.app.AlertDialog.Builder(this).setTitle(name).setMessage(details)
                        .setPositiveButton("Done",null).show();
            });
        }
        if(keys.size()>limit)button("Show more  ·  "+(keys.size()-limit),false,()->{
            restore=scroll.getScrollY();limit+=12;render();
        });
    }
    void contributors(){
        LinearLayout title=box(true);
        title.addView(single(historyOnly?"Recorded activity":"Contributing apps",20,WHITE,true),flex());
        TextView clear=label("Clear",14,GREEN,true);
        click(clear,TILE,22,()->{restore=scroll.getScrollY();clearPick();render();});
        title.addView(clear,lp(78,42,0));add(title,FILL,WRAP,11);
        text(window()+"  ·  "+num(picked.rate())+"%/h",15,BLUE,true,2);
        note(historyOnly?
             "Energy estimates are unavailable for this interval. Tap an app to see recorded job starts, wake locks and other activity.":
             "Estimated mAh used in this interval, calculated from two watch readings. Tap an app for details.");
        tabs(historyOnly?new String[]{"Apps","System"}:new String[]{"Apps","System","Sensors"},tab,
            n->{restore=scroll.getScrollY();tab=n;limit=8;render();});
        if(historyOnly)historicList();
        else if(tab==2)sensors();
        else {
            list(null,tab==1);
            if(data.revised)note("Wear OS revised some totals downward. Only increases appear here.");
        }
    }

    void goBack(){
        if(settings){settings=false;restore=saved;}
        else if(selected>=0){selected=-1;restore=savedList;}
        else if(metric!=null){metric=null;restore=savedHome;}
        else if(picked!=null){restore=scroll.getScrollY();clearPick();}
        else{finish();return;}
        render();
    }
    void toolbar(){
        boolean child=settings||selected>=0||metric!=null;
        LinearLayout top=box(true);
        if(child){
            TextView back=label("‹",32,GREEN,true);back.setContentDescription("Back");
            click(back,TILE,24,this::goBack);top.addView(back,lp(43,43,0));
        }else{
            ImageView logo=new ImageView(this);logo.setImageResource(R.mipmap.launcher);top.addView(logo,lp(46,46,0));
        }
        LinearLayout group=box(false);group.setPadding(dp(10),0,dp(5),0);
        group.addView(single(settings?"Settings":"BatteryWatch",21,WHITE,true),lp(FILL,WRAP,0));
        statusView=single(status,12,MUTE,false);group.addView(statusView,lp(FILL,WRAP,2)); top.addView(group,flex());
        if(!settings){
            TextView sync=label("Sync",14,GREEN,true);click(sync,TILE,30,this::request);
            top.addView(sync,lp(64,44,0));
            TextView more=label("⋮",24,WHITE,true);
            more.setContentDescription("Settings and watch installer");
            click(more,Color.TRANSPARENT,22,()->{saved=scroll.getScrollY();settings=true;render();});
            top.addView(more,lp(40,44,0));
        }
        add(top,FILL,WRAP,0);
    }
    void ranges(){
        tabs(new String[]{"6 hours","24 hours","7 days"},hours==6?0:hours==24?1:2,n->{
            restore=scroll.getScrollY();hours=new int[]{6,24,168}[n];if(picked!=null && selected<0)clearPick();render();
        });
    }
    void reportRange(){
        LinearLayout range=box(true);
        range.setPadding(dp(2),dp(4),dp(2),dp(4));
        range.addView(single(base==null?span():"Change since "+date(mark,"MMM d, HH:mm"),14,MUTE,false),flex());
        TextView compare=label(base==null?"Compare":"Full report",14,BLUE,true);
        click(compare,TILE,24,()->{
            if(base!=null){restore=scroll.getScrollY();chooseBase(0);render();return;}
            List<Long> times=db.times();times.removeIf(t->t>=latest.captured);
            if(times.size()==0){Toast.makeText(this,"Sync another reading to compare.",Toast.LENGTH_LONG).show();return;}
            String[] options=new String[times.size()];
            for(int i=0;i<times.size();i++)options[i]=date(times.get(i),"EEE, MMM d · HH:mm:ss");
            new android.app.AlertDialog.Builder(this).setTitle("Compare from a reading")
                    .setItems(options,(d,i)->{
                        chooseBase(times.get(i));
                        if(base==null)Toast.makeText(this,"Choose a reading from the same charge period.",Toast.LENGTH_LONG).show();
                        restore=scroll.getScrollY();render();
                    }).show();
        });
        range.addView(compare,lp(106,43,0));add(range,FILL,WRAP,5);
        if(base!=null)note("Only increases between those readings are shown. Android can revise earlier estimates.");
    }
    @Override void render(){
        begin();toolbar();
        if(settings){
            section("Watch installer");
            note("This phone app contains the matching signed Wear OS installer. Save it to transfer or reinstall with Android Debug Bridge.");
            button("Save watch APK",true,()->export(91));
            section("Your data");
            note("BatteryWatch stores up to seven days of reports. A paired watch shares estimates, package names, activity totals and battery levels through Wear OS. It never reads your heart rate or location.");
            if(latest!=null)button("Export readings as CSV",false,()->export(92));
            section("How to read the charts");
            note("Battery level comes from the watch. Drain rate averages percentage points lost per hour. A gap can mean charging, a long sample gap or too few readings.");
            note("Select a drain bar for app estimates between matching watch readings. Older history may show activity counts only. The counts cannot identify an app’s share of battery use.");
            note("Per-app charts show the change in estimated mAh per hour between snapshots in the same reporting period. Negative revisions are omitted. App totals can differ from the physical battery loss.");
            note("Change automatic sampling on the watch under Battery use → Trends.");
        }else if(latest==null){
            text("Connect your watch",28,WHITE,true,38);
            note("Open BatteryWatch on your paired watch and let it finish reading. Tap Sync here to request the latest report.");
            button("Sync watch",true,this::request);
            button("Save watch APK",false,()->export(91));
        }else if(selected>=0){
            Entry e=data.entry(selected);
            text(e.name,28,WHITE,true,22);
            text(e.energy>0?amount(null,e.energy):"No energy estimate",30,GREEN,true,6);
            note(picked!=null?window():base==null?"Estimated · "+span():"Change since "+date(mark,"MMM d, HH:mm"));
            ranges();energyPlot(selected);
            note("Average estimated use per hour between watch readings. Tap or drag across the bars for details.");
            detail(e);
        }else if(metric!=null){
            resource();
        }else{
            LinearLayout summary=box(true);
            summary.addView(single(latest.level>=0?latest.level+"%":"—",39,GREEN,true),flex());
            LinearLayout right=box(false);
            right.addView(single("Pixel Watch 5",17,WHITE,true),lp(FILL,WRAP,0));
            right.addView(single(duration(latest.onBattery)+" on battery",13,MUTE,false),lp(FILL,WRAP,3));
            summary.addView(right,lp(WRAP,WRAP,0));add(summary,FILL,WRAP,18);
            ranges();plots();
            if(picked!=null)contributors();
            else{
            text("Tap a drain bar to see apps active at that time.",13,MUTE,false,9);
            section("Battery use");
            reportRange();
            tabs(new String[]{"Apps","System","Sensors"},tab,n->{restore=scroll.getScrollY();tab=n;limit=8;render();});
            if(tab==2)sensors();else{
                list(null,tab==1);
                note("Android estimates for the reporting period. Each bar compares with the largest estimate in this list.");
            }
            }
            button("Settings & export",false,()->{saved=scroll.getScrollY();settings=true;render();});
        }
        end();
    }
    void export(int code){
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(code==91?"application/vnd.android.package-archive":"text/csv")
                .putExtra(Intent.EXTRA_TITLE,code==91?"BatteryWatch-watch.apk":"BatteryWatch.csv");
        startActivityForResult(intent,code);
    }
    static String csv(String s){
        if(s.matches("^[=+@\\-\\t\\r].*"))s="'"+s;
        return "\""+s.replace("\"","\"\"")+"\"";
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        io.execute(()->{
            try(OutputStream stream=getContentResolver().openOutputStream(data.getData())){
                if(code==91){
                    try(InputStream in=getAssets().open("BatteryWatch-watch.apk")){
                        byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1)stream.write(b,0,n);
                    }
                }else{
                    BufferedWriter out=new BufferedWriter(new OutputStreamWriter(stream,java.nio.charset.StandardCharsets.UTF_8));
                    out.write("timestamp,cycle,level_pct,uid,app,packages,estimated_mah,wifi_bytes,bluetooth_bytes,gps_ms,heart_rate_ms,cpu_ms\n");
                    List<Long> times=db.times();Collections.reverse(times);
                    for(long t:times){
                        Report r=db.read(t);if(r==null)continue;
                        for(Entry e:r.entries.values()){
                            out.write(date(t,"yyyy-MM-dd'T'HH:mm:ssXXX")+","+r.start+","+r.level+","+e.uid+","+csv(e.name)+","+csv(String.join(" ",e.packages))+","+e.energy);
                            for(String key:List.of(WIFI,BT,GPS,HR,CPU))out.write(","+(e.activity.containsKey(key)?Math.round(e.activity.get(key)):""));
                            out.write("\n");
                        }
                    }
                    out.flush();
                }
                runOnUiThread(()->Toast.makeText(this,"Saved",Toast.LENGTH_SHORT).show());
            }catch(Exception ex){runOnUiThread(()->Toast.makeText(this,"Unable to save file",Toast.LENGTH_LONG).show());}
        });
    }
}
