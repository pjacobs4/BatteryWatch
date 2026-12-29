package dev.watttrail.watch;

import android.app.job.*;
import android.content.*;

public final class SampleJob extends JobService {
    static final int ID=317;
    static void schedule(Context c,boolean on){
        JobScheduler scheduler=c.getSystemService(JobScheduler.class);
        if(!on){scheduler.cancel(ID);return;}
        if(scheduler.getPendingJob(ID)!=null)return;
        scheduler.schedule(new JobInfo.Builder(ID,new ComponentName(c,SampleJob.class))
                .setPeriodic(30*60000L).setPersisted(true).build());
    }
    private volatile boolean stopped;
    @Override public boolean onStartJob(JobParameters p){
        stopped=false;
        Collector.worker.execute(()->{
            if(!stopped && Collector.prefs(this).getBoolean("auto",true)
                    && System.currentTimeMillis()-Collector.prefs(this).getLong("last",0)>10*60000L){
                try{Collector.capture(this,false);}catch(Exception ex){Collector.failure(this,ex);}
            }
            if(!stopped)jobFinished(p,false);
        });
        return true;
    }
    @Override public boolean onStopJob(JobParameters p){stopped=true;return false;}
}
