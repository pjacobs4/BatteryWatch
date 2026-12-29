package dev.watttrail.watch;

import android.app.Activity;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import static dev.watttrail.watch.Report.*;

/** Shared chart and report controls for the two screen sizes. */
abstract class Dashboard extends Activity {
    static final int GREEN=0xffc3f78b, BLUE=0xff88d8fa, CORAL=0xffffb69b, WHITE=0xfff3f6f5,
            MUTE=0xffacb9b9, DIM=0xff879497, TILE=0xff1a2123, TRACK=0xff323d3e, INK=0xff102015;
    static final int FILL=-1,WRAP=-2;
    boolean watch;
    int width, height, tab=0, limit=8,hours=24,selected=-1;
    String metric;
    LinearLayout body;
    ScrollView scroll;
    Archive db;
    Report latest,data,base;
    int restore;
    Trends.Interval picked;
    View drainPanel;
    void selectInterval(Trends.Interval b){}
    long mark;
    abstract void render();
    abstract void goBack();
    int dp(float d){return Math.round(d*getResources().getDisplayMetrics().density);}
    void init(boolean small){
        watch=small;
        width=getResources().getConfiguration().screenWidthDp;
        height=getResources().getConfiguration().screenHeightDp;
        db=Archive.get(this);
        if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::goBack);
    }
    // Legacy fallback for API 30–32. Newer Android versions use the dispatcher registered in init().
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed(){goBack();}
    void begin(){
        scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(!watch);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackgroundColor(watch?Color.BLACK:0xff0c1011);
        body=box(false);
        int pad=watch?0:dp(Math.max(18,(width-650)/2));
        body.setPadding(pad,dp(watch?12:16),pad,dp(watch?56:42));
        scroll.addView(body,new ScrollView.LayoutParams(FILL,WRAP));
        if(!watch)scroll.setOnApplyWindowInsetsListener((v,in)->{
            Insets i=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(i.left,i.top,i.right,i.bottom);
            return in;
        });
    }
    void end(){
        setContentView(scroll);
        ScrollView target=scroll;
        if(restore>0){int y=restore;target.post(()->target.scrollTo(0,y));restore=0;}
        scroll.requestFocus();
    }
    LinearLayout box(boolean horizontal){
        LinearLayout b=new LinearLayout(this);
        b.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        b.setGravity(horizontal?Gravity.CENTER_VERTICAL:Gravity.CENTER_HORIZONTAL);return b;
    }
    GradientDrawable shape(int c,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(c);g.setCornerRadius(dp(radius));return g;
    }
    void click(View v,int c,int radius,Runnable action){
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x38ffffff),shape(c,radius),null));
        v.setOnClickListener(x->action.run());v.setFocusable(true);
    }
    TextView label(String s,float size,int c,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(c);t.setTextSize(size);
        t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        t.setIncludeFontPadding(false);t.setGravity(Gravity.CENTER);
        return t;
    }
    TextView single(String s,float size,int c,boolean bold){
        TextView t=label(s,size,c,bold);t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);return t;
    }
    LinearLayout.LayoutParams lp(int w,int h,int margin){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w>0?dp(w):w,h>0?dp(h):h);
        p.topMargin=dp(margin);return p;
    }
    LinearLayout.LayoutParams flex(){return new LinearLayout.LayoutParams(0,WRAP,1);}
    void add(View v,int w,int h,int gap){body.addView(v,lp(w,h,gap));}
    int card(){return watch?(int)(width*.84f):FILL;}
    int inner(){return watch?(int)(width*.74f):FILL;}
    void text(String s,float size,int tint,boolean bold,int gap){
        TextView t=label(s,size,tint,bold);if(!watch)t.setGravity(Gravity.START);
        t.setLineSpacing(0,1.09f);add(t,inner(),WRAP,gap);
    }
    void note(String s){text(s,watch?12:14,MUTE,false,9);}
    void section(String s){text(s,watch?15:19,WHITE,true,watch?16:23);}
    void button(String s,boolean primary,Runnable action){
        TextView t=label(s,watch?14:15,primary?INK:WHITE,true);
        t.setPadding(dp(10),dp(9),dp(10),dp(9));t.setMinHeight(dp(watch?43:48));
        click(t,primary?GREEN:TILE,28,action);add(t,inner(),WRAP,9);
    }
    void tabs(String[] labels,int active,java.util.function.IntConsumer select){
        LinearLayout strip=box(true);strip.setBackground(shape(TILE,28));strip.setPadding(dp(3),dp(3),dp(3),dp(3));
        for(int i=0;i<labels.length;i++){
            int n=i;
            TextView t=label(labels[i],watch?12:14,i==active?INK:MUTE,true);
            t.setSelected(i==active);
            click(t,i==active?GREEN:Color.TRANSPARENT,24,()->select.accept(n));
            strip.addView(t,new LinearLayout.LayoutParams(0,FILL,watch&&labels.length==3&&i==2?1.23f:1));
        }
        add(strip,watch?(int)(width*.81f):FILL,watch?39:47,watch?6:14);
    }
    static String date(long t,String f){return new SimpleDateFormat(f,Locale.getDefault()).format(new Date(t));}
    static String duration(double value){
        long ms=Math.round(value),m=ms/60000;
        if(m>=60)return m/60+"h "+(m%60)+"m";
        if(m>0)return m+"m "+ms/1000%60+"s";
        if(ms>=1000)return ms/1000+"s";
        return ms+"ms";
    }
    static String num(double n){return n>0 && n<.001?"<0.001":TrendView.format(n);}
    static String amount(String key,double n){
        if(key==null)return num(n)+" mAh";
        if(!BYTES.contains(key))return duration(n);
        int i=0;while(n>=1024 && i<3){i++;n/=1024;}
        return num(n)+new String[]{" B"," KB"," MB"," GB"}[i];
    }
    void row(String name,String value,double fraction,int tint,Entry e,Runnable action){
        LinearLayout root=box(true);
        int pad=dp(watch?11:15);root.setPadding(pad,dp(watch?8:13),pad,dp(watch?8:13));
        root.setMinimumHeight(dp(watch?46:63));
        if(action!=null)click(root,TILE,watch?25:17,action);else root.setBackground(shape(TILE,watch?20:17));
        if(e!=null){
            Drawable icon=null;
            if(watch && !e.packages.isEmpty()){
                try{icon=getPackageManager().getApplicationIcon(e.packages.iterator().next());}catch(Exception ignored){}
            }
            View logo;
            if(icon!=null){
                ImageView iv=new ImageView(this);iv.setImageDrawable(icon);logo=iv;
            }else{
                TextView monogram=label(name.isEmpty()?"?":name.substring(0,1).toUpperCase(Locale.US),watch?13:16,tint,true);
                monogram.setBackground(shape((tint&0xffffff)|0x22000000,25));logo=monogram;
            }
            LinearLayout.LayoutParams p=lp(watch?26:36,watch?26:36,0);p.rightMargin=dp(watch?6:12);root.addView(logo,p);
        }
        LinearLayout middle=box(false),line=box(true);
        TextView title=single(name,watch?13:16,WHITE,true);
        if(e==null){title.setSingleLine(false);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);}
        line.addView(title,flex());
        TextView stat=label(value,watch?12:14,tint,true);
        stat.setPadding(dp(4),0,0,0);line.addView(stat,lp(WRAP,WRAP,0));
        middle.addView(line,lp(FILL,WRAP,0));
        if(fraction>=0){
            LinearLayout meter=box(true);meter.setBackground(shape(TRACK,5));meter.setWeightSum(1f);
            View fill=new View(this);fill.setBackground(shape(tint,5));
            meter.addView(fill,new LinearLayout.LayoutParams(0,FILL,(float)Math.min(1,fraction)));
            middle.addView(meter,lp(FILL,watch?4:5,watch?5:8));
        }
        root.addView(middle,flex());
        if(action!=null)root.setContentDescription(name+", "+value+". Show details");
        add(root,card(),WRAP,watch?5:7);
    }
    int savedList;
    void list(String key,Boolean system){
        List<Entry> ranked=data.ranked(key,system);
        if(ranked.isEmpty()){
            note(key==null?"No estimates yet. Use the watch and refresh later.":"No app activity reported for this period.");
            return;
        }
        double max=ranked.get(0).amount(key);
        for(int i=0;i<Math.min(limit,ranked.size());i++){
            Entry e=ranked.get(i);double n=e.amount(key);
            row(e.name,amount(key,n),n/max,key!=null?BLUE:e.system()?CORAL:GREEN,e,()->{
                savedList=scroll.getScrollY(); selected=e.uid;render();
            });
        }
        if(ranked.size()>limit)button("Show more  ·  "+(ranked.size()-limit),false,()->{
            restore=scroll.getScrollY();limit+=12;render();
        });
    }
    int savedHome;
    void sensors(){
        Set<String> keys=new LinkedHashSet<>(List.of(WIFI,GPS,HR,BT,MOBILE,SCANS));
        for(Entry e:data.entries.values())keys.addAll(e.activity.keySet());
        for(String key:keys){
            List<Entry> list=data.ranked(key,null);
            double total=0;for(Entry e:list)total+=e.amount(key);
            row(key,total>0?amount(key,total):"No data",-1,total>0?BLUE:DIM,null,()->{
                savedHome=scroll.getScrollY();metric=key;limit=8;render();
            });
        }
        note("Totals combine app requests. Shared sensors can count the same minute for multiple apps.");
    }
    void breakdown(String title,Map<String,Double> values,boolean energy){
        if(values.isEmpty())return;
        section(title);
        ArrayList<String> keys=new ArrayList<>(values.keySet());
        keys.sort((a,b)->Double.compare(values.get(b),values.get(a)));
        double max=values.get(keys.get(0));
        for(String k:keys){
            double v=values.get(k);
            row(k,amount(energy?null:k,v),energy?v/max:-1,energy?GREEN:BLUE,null,energy?null:()->{
                metric=k;selected=-1;tab=2;limit=8;savedHome=0;render();
            });
        }
    }
    void detail(Entry e){
        breakdown("Energy by component",e.components,true);
        breakdown("Activity",e.activity,false);
        breakdown("Energy by app state",e.states,true);
        if(!e.states.isEmpty())note("App states split the same total a different way. Estimates may differ due to rounding and attribution.");
        note("UID "+e.uid+(e.packages.size()>1?" · Shared by "+e.packages.size()+" packages":""));
        if(!e.packages.isEmpty())text(String.join("\n",e.packages),watch?11:13,DIM,false,6);
    }
    void resource(){
        section(metric);
        if(BYTES.contains(metric))note("Sent + received. Traffic indicates activity, not a direct energy measurement.");
        else if(HR.equals(metric))note("Direct heart-rate requests only. Health Services can hide the requesting app. No pulse readings are collected.");
        else if(GPS.equals(metric))note("GPS request time. Location provided by a phone or a shared service may be absent.");
        else note("Time reported by Wear OS. Overlapping requests can be counted more than once.");
        list(metric,null);
    }
    void chart(String title,String unit,int tint,long from,long to,SortedMap<Long,Integer> levels,List<Trends.Interval> bars){
        LinearLayout panel=box(false);panel.setBackground(shape(TILE,watch?20:22));
        int pad=dp(watch?9:16);panel.setPadding(pad,pad,pad,dp(watch?7:12));
        LinearLayout line=box(true);line.addView(single(title,watch?13:16,WHITE,true),flex());
        line.addView(label(unit,watch?11:13,tint,true));panel.addView(line,lp(FILL,WRAP,0));
        if(bars==null?levels.size()>=2:!bars.isEmpty()){
            TrendView plot=new TrendView(this,watch,from,to,tint,unit,levels,bars);
            if(!watch && selected<0){
                plot.picked=picked;
                if(bars!=null){
                    drainPanel=panel;
                    plot.onPick=this::selectInterval;
                    if(picked!=null)plot.cursor=picked.from+(picked.to-picked.from)/2;
                }
            }
            panel.addView(plot,lp(FILL,watch?88:152,watch?6:0));
        }else{
            TextView hint=label(selected>=0?"Waiting for another reading in this charge period.":"More readings needed for this range.",watch?12:14,MUTE,false);
            panel.addView(hint,lp(FILL,WRAP,15));
        }
        add(panel,card(),WRAP,watch?8:12);
    }
    long plotEnd(){return latest.captured;}
    void plots(){
        long end=plotEnd(),start=end-hours*Archive.HOUR;
        TreeMap<Long,Integer> levels=db.levels(start,end);
        chart("Battery level","%",GREEN,start,end,levels,null);
        chart("Drain rate","%/h",BLUE,start,end,null,Trends.drain(levels,hours>24?2*Archive.HOUR:hours==24?Archive.HOUR/2:Archive.HOUR/4,new HashSet<>(db.times())));
    }
    void energyPlot(int uid){
        long end=latest.captured,start=end-hours*Archive.HOUR;
        List<Trends.Interval> bars=db.usage(start,end,uid);
        if(!bars.isEmpty())start=Math.max(start,bars.get(0).from);
        chart("App usage","mAh/h",BLUE,start,end,null,bars);
    }
    void chooseBase(long t){
        mark=t;base=t==0?null:db.read(t);
        data=latest!=null && latest.comparable(base)?latest.since(base):latest;
        if(data==latest){base=null;mark=0;}
    }
    String span(){
        if(base!=null)return "Since "+date(mark,"HH:mm")+" · "+duration(data.onBattery);
        return duration(data.onBattery)+" on battery";
    }
}
