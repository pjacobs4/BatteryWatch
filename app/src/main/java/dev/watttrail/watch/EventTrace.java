package dev.watttrail.watch;

import java.util.*;
import java.util.regex.*;

/** Counts app-attributed starts between successive historical battery observations.
 * Nothing following the UID, such as job names and alarm payloads, is retained. */
final class EventTrace {
    static final List<String> KINDS=List.of("job","wake_lock","top","sync","fg");
    static final Pattern EVENT=Pattern.compile("\\+(job|wake_lock|top|sync|fg)=(u\\d+[ais]\\d+|\\d+):");
    final Map<Long,Map<Integer,int[]>> groups=new TreeMap<>();
    void record(long bucket,String line){
        if(bucket<=0 || line.indexOf('+')<0)return;
        Matcher m=EVENT.matcher(line);
        while(m.find()){
            int uid=BatteryParser.uid(m.group(2)),type=KINDS.indexOf(m.group(1));
            int[] counts=groups.computeIfAbsent(bucket,k->new TreeMap<>())
                    .computeIfAbsent(uid,k->new int[5]);
            counts[type]++;
        }
    }
    List<long[]> rows(){
        List<long[]> rows=new ArrayList<>();
        groups.forEach((t,map)->map.forEach((id,c)->rows.add(new long[]{t,id,c[0],c[1],c[2],c[3],c[4]})));
        return rows;
    }
}
