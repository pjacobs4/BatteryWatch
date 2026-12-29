package dev.watttrail.watch;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;
import java.text.SimpleDateFormat;

// Chart inputs come from the report. This view is never inflated from XML.
@android.annotation.SuppressLint("ViewConstructor")
final class TrendView extends View {
    final Path path=new Path(),area=new Path();
    LinearGradient gradient;
    final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    final float dp; final boolean watch;
    final long start,end;
    final int color;
    final String unit;
    final SortedMap<Long,Integer> levels;
    final List<Trends.Interval> bars;
    float max=100,left,right,top,bottom;
    long cursor=-1;
    Trends.Interval picked;
    java.util.function.Consumer<Trends.Interval> onPick;
    Trends.Interval find(long time){
        if(bars==null)return null;
        for(Trends.Interval b:bars)if(time>=b.from && time<b.to)return b;
        return !bars.isEmpty() && time==bars.get(bars.size()-1).to?bars.get(bars.size()-1):null;
    }
    TrendView(Context c,boolean small,long start,long end,int tint,String unit,
              SortedMap<Long,Integer> levels,List<Trends.Interval> bars){
        super(c);
        dp=getResources().getDisplayMetrics().density;
        watch=small;this.start=start;this.end=Math.max(end,start+1);
        color=tint;this.unit=unit;this.levels=levels;this.bars=bars;
        if(bars!=null){
            max=0;for(Trends.Interval b:bars)max=Math.max(max,(float)b.rate());
            max=max<=0?1f: max<1?(float)Math.ceil(max*100)/100f:(float)Math.ceil(max);
        }
        setContentDescription((bars==null?"Battery level":"Usage rate")+" over time in "+unit+
                ". "+(bars==null?levels.size()+" observations":bars.size()+(bars.size()==1?" interval":" intervals")));
        setClickable(!small);
    }
    float x(long t){return left+(right-left)*((float)(t-start)/(end-start));}
    float y(double val){return bottom-(bottom-top)*(float)(val/max);}
    String stamp(long t,boolean detail){
        String fmt=end-start>86400000L?(detail?"MMM d, HH:mm":"MMM d"):"HH:mm";
        return new SimpleDateFormat(fmt,Locale.getDefault()).format(new Date(t));
    }
    static String format(double n){
        if(n==0)return "0";
        return String.format(Locale.US,n<0.1?"%.3f":n<1?"%.2f":"%.1f",n).replaceAll("\\.?0+$","");
    }
    void words(Canvas c,String s,float x,float y,Paint.Align align,int tint){
        pen.setStyle(Paint.Style.FILL);pen.setColor(tint);pen.setTextAlign(align);c.drawText(s,x,y,pen);
    }
    void line(Canvas c,float x,float y,float a,float b,int tint){
        pen.setColor(tint);pen.setStrokeWidth(dp*.7f);c.drawLine(x,y,a,b,pen);
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        gradient=new LinearGradient(0,dp*(watch?9:23),0,h-dp*(watch?19:25),
                (color&0xffffff)|0x55000000,color&0xffffff,Shader.TileMode.CLAMP);
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        float font=dp*(watch?10:11.5f);
        pen.setTextSize(font);
        left=Math.max(watch?22:28,pen.measureText(format(max))/dp+5)*dp;
        right=getWidth()-dp*5;top=dp*(watch?9:23);bottom=getHeight()-dp*(watch?19:25);
        int grey=0xff9ba8ac;
        for(int i=0;i<=2;i++){
            double value=max*i/2;float h=y(value);
            line(c,left,h,right,h,0xff313b3d);
            words(c,format(value),left-5*dp,h+font*.33f,Paint.Align.RIGHT,grey);
        }
        for(int i=0;i<3;i++){
            long t=start+i*(end-start)/2;
            words(c,stamp(t,false),x(t),bottom+font*1.45f,i==0?Paint.Align.LEFT:i==2?Paint.Align.RIGHT:Paint.Align.CENTER,grey);
        }
        String tip=null; float tx=0,ty=0;
        if(picked!=null && bars==null){
            pen.setColor(0x3988d8fa);
            c.drawRect(x(picked.from),top,x(picked.to),bottom,pen);
        }
        if(bars==null){
            path.rewind();area.rewind();long last=-1, nearest=Long.MAX_VALUE;
            for(Map.Entry<Long,Integer> e:levels.entrySet()){
                long t=e.getKey();float a=x(t),b=y(e.getValue());
                if(last<0 || t-last>3*Trends.HOUR){
                    if(last>=0){area.lineTo(x(last),bottom);area.close();}
                    path.moveTo(a,b);area.moveTo(a,bottom);area.lineTo(a,b);
                }else{path.lineTo(a,b);area.lineTo(a,b);}
                if(cursor>=0 && Math.abs(t-cursor)<nearest){
                    tx=a;ty=b;tip=stamp(t,true)+"   "+e.getValue()+"%";nearest=Math.abs(t-cursor);
                }
                last=t;
            }
            if(last>=0){area.lineTo(x(last),bottom);area.close();}
            pen.setStyle(Paint.Style.FILL);pen.setColor(color);
            pen.setShader(gradient);
            c.drawPath(area,pen);pen.setShader(null);
            pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(dp*(watch?1.7f:2.5f));pen.setStrokeJoin(Paint.Join.ROUND);
            pen.setColor(color);c.drawPath(path,pen);pen.setStyle(Paint.Style.FILL);
            if(last>=0)c.drawCircle(x(last),y(levels.get(last)),3*dp,pen);
        }else{
            for(Trends.Interval b:bars){
                float l=x(b.from),r=x(b.to),h=y(b.rate());
                float pad=Math.min(dp,(r-l)*.12f);
                boolean selected=cursor>=b.from && cursor<b.to ||
                        (cursor==end && b.to==end);
                pen.setStyle(Paint.Style.FILL);pen.setColor(selected?Color.WHITE:picked!=null?0xff5991aa:color);
                c.drawRoundRect(l+pad,Math.min(h,bottom-dp),r-pad,bottom,dp*2,dp*2,pen);
                if(selected){
                    tx=(l+r)/2;ty=h;tip=stamp(b.from,true)+" – "+stamp(b.to,true)+"   "+format(b.rate())+" "+unit;
                }
            }
        }
        if(tip!=null){
            line(c,tx,top,tx,bottom,0xaaffffff);
            pen.setColor(Color.WHITE);c.drawCircle(tx,ty,dp*3,pen);
            words(c,tip,getWidth()/2f,font,Paint.Align.CENTER,Color.WHITE);
        }
    }
    float downX,downY;
    @Override public boolean onTouchEvent(MotionEvent ev){
        if(watch)return false;
        if(ev.getActionMasked()==MotionEvent.ACTION_DOWN){downX=ev.getX();downY=ev.getY();}
        if(ev.getActionMasked()==MotionEvent.ACTION_MOVE && Math.abs(ev.getX()-downX)>Math.abs(ev.getY()-downY)+4*dp)
            getParent().requestDisallowInterceptTouchEvent(true);
        
        cursor=(long)(start+(end-start)*Math.max(0,Math.min(1,(ev.getX()-left)/(right-left))));
        invalidate();
        if(ev.getActionMasked()==MotionEvent.ACTION_UP){
            performClick();
            if(onPick!=null)onPick.accept(find(cursor));
        }
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
}
