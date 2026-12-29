package dev.watttrail.watch;

import android.os.*;
import android.content.pm.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import static dev.watttrail.watch.Report.*;

public final class MainActivity extends Dashboard {
    boolean busy, charts;
    String error="";
    long previous;
    final android.content.SharedPreferences.OnSharedPreferenceChangeListener update=(p,key)->{
        if("last".equals(key)&&!busy&&!isDestroyed())load();
    };
    @Override public void onCreate(Bundle b){
        super.onCreate(b);init(true);
        Collector.prefs(this).registerOnSharedPreferenceChangeListener(update);
        load();
        if(access() && (!Collector.prefs(this).getBoolean("hasHistory2",false) || latest==null || System.currentTimeMillis()-latest.captured>180000))refresh();
    }
    boolean access(){return checkSelfPermission("android.permission.DUMP")==PackageManager.PERMISSION_GRANTED;}
    @Override protected void onResume(){
        super.onResume();
        if(access()) SampleJob.schedule(this,Collector.prefs(this).getBoolean("auto",true));
        if(!busy && access() && latest!=null && System.currentTimeMillis()-latest.captured>300000)refresh();
    }
    @Override protected void onDestroy(){
        Collector.prefs(this).unregisterOnSharedPreferenceChangeListener(update);
        super.onDestroy();
    }
    void load(){
        latest=db.read(0);
        error=Collector.prefs(this).getString("error","");
        previous=Collector.prefs(this).getLong("mark",0);
        chooseBase(mark);
        if(selected>=0 && (data==null || !data.entries.containsKey(selected)))selected=-1;
        render();
    }
    void refresh(){
        if(busy)return;
        busy=true;error="";render();
        Collector.worker.execute(()->{
            try{Collector.capture(getApplicationContext(),true);}
            catch(Exception ex){Collector.failure(getApplicationContext(),ex);}
            runOnUiThread(()->{if(!isDestroyed()){busy=false;load();}});
        });
    }
    void goBack(){
        if(selected>=0){selected=-1;restore=savedList;}
        else if(metric!=null){metric=null;restore=savedHome;}
        else if(charts){charts=false;}
        else{finish();return;}
        render();
    }
    void header(){
        LinearLayout top=box(false);
        TextView status=label((latest.level>=0?latest.level+"%":"—")+"   ·   "+date(latest.captured,"HH:mm"),12,GREEN,true);
        top.addView(status);
        TextView title=label(charts?"Trends":busy?"Reading…":"Battery use",20,WHITE,true);
        top.addView(title,lp(WRAP,WRAP,2));
        if(!charts){
            TextView link=label(span()+"  ›",12,BLUE,true);
            top.addView(link,lp(WRAP,WRAP,2));
        }
        click(top,Color.TRANSPARENT,24,()->{charts=!charts;render();});
        top.setContentDescription("Battery "+latest.level+" percent. "+span()+". "+(charts?"Show apps":"Open charts and refresh"));
        add(top,inner(),WRAP,4);
    }
    void options(){
        header();
        tabs(new String[]{"6 h","24 h","7 d"},hours==6?0:hours==24?1:2,n->{hours=new int[]{6,24,168}[n];render();});
        plots();
        button(busy?"Reading…":"Refresh now",true,this::refresh);
        note("Gaps can mean charging or missing data. The rate uses changes in battery percentage.");
        section("Compare");
        if(base!=null)button("Full report",false,()->{chooseBase(0);charts=false;render();});
        Report saved=previous>0?db.read(previous):null;
        if(latest.comparable(saved) && previous<latest.captured){
            button("Since "+date(previous,"MMM d, HH:mm"),false,()->{chooseBase(previous);charts=false;render();});
        }
        if(previous!=latest.captured)button("Mark this reading",false,()->{
            previous=latest.captured;Collector.prefs(this).edit().putLong("mark",previous).apply();
            restore=scroll.getScrollY();render();
        });
        note(previous==latest.captured?"Marked. Refresh after your activity to compare.":"Mark a reading before a workout, then refresh and select the saved time.");
        section("Tracking");
        boolean auto=Collector.prefs(this).getBoolean("auto",true);
        button(auto?"Auto · every 30 min":"Auto · off",false,()->{
            Collector.prefs(this).edit().putBoolean("auto",!auto).apply();SampleJob.schedule(this,!auto);
            restore=scroll.getScrollY();render();
        });
        note("Wear OS may delay background readings. The last 7 days sync to BatteryWatch on your paired phone.");
        note("Energy is an Android estimate. Separate apps can share a UID. System services are on the OS tab.");
        button("Back to apps",false,()->{tab=0;charts=false;render();});
    }
    @Override void render(){
        begin();
        if(latest==null){
            text("BatteryWatch",20,GREEN,true,24);
            if(busy){
                ProgressBar ring=new ProgressBar(this);add(ring,35,35,12);
                note("Reading watch history…");
            }else{
                section(error.isEmpty()?"Connect your Mac":error);
                note("Run the included setup script or import a reading from your Mac.");
                button("Try again",true,this::refresh);
            }
        }else if(selected>=0){
            Entry e=data.entry(selected);
            text(e.name,18,WHITE,true,14);
            text(e.energy>0?amount(null,e.energy):"No estimate",22,GREEN,true,4);
            text("Estimated · "+span(),12,MUTE,false,3);
            detail(e);
            energyPlot(selected);
            button("Back",false,this::goBack);
        }else if(metric!=null){
            resource();
            button("Back",false,this::goBack);
        }else if(charts)options();
        else{
            header();
            if(!error.isEmpty())note(error+" · saved data");
            else if(latest.fromMac)note("Mac reading");
            if(base!=null && data.revised)note("Revised estimates omitted");
            tabs(new String[]{"Apps","OS","Sensors"},tab,n->{tab=n;limit=8;render();});
            if(tab==2)sensors();else list(null,tab==1);
            button("Charts & refresh",true,()->{charts=true;render();});
            if(tab!=2)note("Estimated mAh • Bars compare with the top item.");
        }
        end();
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent e){
        if(e.getAction()==MotionEvent.ACTION_SCROLL && e.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)){
            scroll.scrollBy(0,(int)(-e.getAxisValue(MotionEvent.AXIS_SCROLL)*dp(44)));return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }
    float x0,y0;
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN){x0=e.getX();y0=e.getY();}
        if(e.getActionMasked()==MotionEvent.ACTION_UP && e.getX()-x0>dp(width*.32f) && Math.abs(e.getY()-y0)<dp(40)){
            e.setAction(MotionEvent.ACTION_CANCEL);super.dispatchTouchEvent(e);goBack();return true;
        }
        return super.dispatchTouchEvent(e);
    }
}
