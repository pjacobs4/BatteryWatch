package dev.watttrail.watch;

import com.google.android.gms.wearable.*;
import java.util.concurrent.*;

public final class RefreshListener extends WearableListenerService {
    @Override public void onMessageReceived(MessageEvent message){
        if(!"/batterywatch/refresh".equals(message.getPath()))return;
        try{
            Collector.worker.submit(()->{
                Archive db=Archive.get(this);Report prior=db.read(0);
                if(prior!=null && System.currentTimeMillis()-prior.captured<60000){
                    Collector.send(this,prior.captured,db.packet(prior.captured),true);
                }else{
                    try{Collector.capture(this,true);}
                    catch(Exception ex){Collector.failure(this,ex);}
                }
            }).get(32,TimeUnit.SECONDS);
        }catch(Exception ignored){}
    }
}
