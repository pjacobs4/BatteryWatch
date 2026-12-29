package dev.watttrail.watch;

import java.util.*;

final class Trends {
    static final long HOUR=3600000L;
    static final class Interval {
        final long from,to; final double amount;
        Interval(long from,long to,double amount){this.from=from;this.to=to;this.amount=amount;}
        double rate(){return amount*HOUR/(to-from);}
    }
    // Adjacent observations, grouped into roughly half-hour or longer windows for 1% resolution.
    // If charging is observed, discard the crossing window instead of treating it as discharge.
    static List<Interval> drain(SortedMap<Long,Integer> readings,long step){
        return drain(readings,step,Collections.emptySet());
    }
    static List<Interval> drain(SortedMap<Long,Integer> readings,long step,Set<Long> reports){
        List<Interval> out=new ArrayList<>();
        boolean anchored=false;
        long start=0,prev=0; int first=-1,last=-1;
        for(Map.Entry<Long,Integer> e:readings.entrySet()){
            long now=e.getKey(); int level=e.getValue();
            boolean sample=reports.contains(now);
            if(first<0 || level>last || now-prev>3*HOUR) {
                start=now;first=level;anchored=sample;
            } else if(sample && !anchored) {
                if(now-start>=step/2 && first>level)out.add(new Interval(start,now,first-level));
                start=now;first=level;anchored=true;
            } else if((!anchored || sample) && (now-start>=step ||
                    (sample && now==readings.lastKey() && now-start>=300000 && first>level))){
                out.add(new Interval(start,now,first-level));
                start=now;first=level;anchored=sample;
            }
            prev=now; last=level;
        }
        return out;
    }
}
