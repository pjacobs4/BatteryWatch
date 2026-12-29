package dev.watttrail.watch;

import org.junit.Test;
import java.io.IOException;
import java.util.*;
import static org.junit.Assert.*;

public class BatteryWatchTest {
    private static BatteryParser parser() {
        BatteryParser b=new BatteryParser();
        b.line("  Start clock time: 2026-05-04-08-09-12");
        b.line("  Time on battery: 1d 2h 12m 10s 306ms (95.8%) realtime, 5h 6s (20.8%) uptime");
        b.line("  Estimated power use (mAh):");
        return b;
    }
    @Test public void api37TotalsExcludeNestedSlices() throws Exception{
        BatteryParser b=parser();
        b.line("  UID u0a120: 4.20 fg: 2.5 (1m 10s) bg: 1.7");
        b.line("      cpu=3.1 cpu:bg=1.1 sensors=0.2 wakelock=0.9 (1h 1m 23ms)");
        b.line("      (on battery, screen off/doze) cpu=1.1 sensors=0.04");
        b.line("      (not on battery, screen on) cpu=0.2");
        b.line("  UID 1000: 6.0 bg: 6.0");
        b.line("      cpu=6.0");
        Report r=b.finish();
        Report.Entry e=r.entry(10120);
        assertEquals(94330306,r.onBattery);
        assertEquals(4.2,e.energy,0);
        assertEquals(3.1,e.components.get("CPU"),0);
        assertEquals(.2,e.components.get("Sensors"),0);
        assertEquals(1.7,e.states.get("Background"),0);
        assertEquals(3660023,e.amount(Report.LOCK),0);
        assertEquals(1,r.ranked(null,false).size());
        assertEquals(1000,r.ranked(null,true).get(0).uid);
    }
    @Test public void wear5InlinePowerAndSharedPackages() throws Exception{
        BatteryParser b=parser();
        b.line("    UID u0a9: 1.10 ( cpu=0.85 (8ms) wifi=0.25 )");
        b.line("  u0a9:");
        b.line("    Apk dev.a:");
        b.line("    Apk dev.b:");
        Report.Entry e=b.finish().entry(10009);
        assertEquals(2,e.packages.size());
        assertEquals(.25,e.components.get("Wi-Fi"),0);
        assertEquals(1.1,e.energy,0);
    }
    @Test public void sensorsUseActualTimeNotBlamedOrBackground() throws Exception{
        BatteryParser b=parser();
        b.device("0x0001001f) HeartRate | Google | type: android.sensor.heart_rate(21) |");
        b.device("0x00010002) Accelerometer | Google | type: android.sensor.accelerometer(1) |");
        b.line("  u0a221:");
        b.line("    Sensor 65567: 1m 8s 1ms blamed realtime, 2m 3s 45ms realtime (2 times), 1s background (2 times)");
        b.line("    Sensor 65538: 1s 900ms realtime (3 times)");
        b.line("    Sensor GPS: 22m 2s 100ms realtime (19 times)");
        b.line("    Sensor 988: 125ms realtime (1 times)");
        Report.Entry e=b.finish().entry(10221);
        assertEquals(123045,e.amount(Report.HR),0);
        assertEquals(1900,e.amount("Accelerometer"),0);
        assertEquals(1322100,e.amount(Report.GPS),0);
        assertEquals(125,e.amount("Sensor 988"),0);
        assertTrue(e.components.isEmpty());
    }
    @Test public void networkIsActivityNotEnergy() throws Exception{
        BatteryParser b=parser();b.line("  u0a3:");
        b.line("    Wi-Fi network: 1.5MB received, 12KB sent (packets 120 received, 94 sent)");
        b.line("    Bluetooth network: 138B received, 2KB sent");
        b.line("    Total cpu time: u=2m 3s 56ms s=3s 4ms");
        b.line("    Foreground activities: 3m 30s 1ms realtime (5 times)");
        Report.Entry e=b.finish().entry(10003);
        assertEquals(1585152,e.amount(Report.WIFI),0);
        assertEquals(2186,e.amount(Report.BT),0);
        assertEquals(126060,e.amount(Report.CPU),0);
        assertEquals(210001,e.amount(Report.FG),0);
        assertTrue(e.components.isEmpty());
    }
    @Test public void refusePartialReports(){
        BatteryParser b=parser();b.line("*** SERVICE 'batterystats' DUMP TIMEOUT (10000ms) EXPIRED ***");
        assertThrows(IOException.class,b::finish);
        BatteryParser denied=new BatteryParser();denied.line("Permission Denial: can't dump");
        assertThrows(IOException.class,denied::finish);
    }
    @Test public void selectedIntervalRanksDeltasInsteadOfCumulativeUsage(){
        Report a=new Report(),b=new Report();
        a.start=b.start="period";a.captured=20;b.captured=40;
        a.entry(10001).energy=70;b.entry(10001).energy=70.2;
        a.entry(10002).energy=1;b.entry(10002).energy=6;
        a.entry(10002).components.put("CPU",.8);b.entry(10002).components.put("CPU",5.8);
        a.entry(10003).energy=12;b.entry(10003).energy=11;
        a.entry(10002).activity.put(Report.WIFI,24d);b.entry(10002).activity.put(Report.WIFI,124d);
        Report delta=b.since(a);
        assertEquals(10002,delta.ranked(null,false).get(0).uid);
        assertEquals(5,delta.entry(10002).energy,0);
        assertEquals(5,delta.entry(10002).components.get("CPU"),0);
        assertEquals(100,delta.entry(10002).amount(Report.WIFI),0);
        assertTrue(delta.revised);
        assertEquals(2,delta.ranked(null,false).size());
        b.start="new period";assertFalse(b.comparable(a));
        assertThrows(IllegalArgumentException.class,()->b.since(a));
    }
    @Test public void chargingAndGapsAreNotDischarge(){
        long h=Trends.HOUR;
        TreeMap<Long,Integer> m=new TreeMap<>();
        m.put(0L,80);m.put(h/2,78);m.put(h,90);m.put(3*h/2,89);m.put(h*8,50);
        List<Trends.Interval> a=Trends.drain(m,h/2);
        assertEquals(2,a.size());assertEquals(4,a.get(0).rate(),0);assertEquals(2,a.get(1).rate(),0);
    }
    @Test public void recentBarsUseSnapshotBoundaries(){
        long minute=60000;
        TreeMap<Long,Integer> m=new TreeMap<>();
        for(int i=0;i<=10;i++)m.put(i*10*minute,90-i);
        Set<Long> snapshots=Set.of(40*minute,55*minute,80*minute,100*minute);
        List<Trends.Interval> a=Trends.drain(m,30*minute,snapshots);
        Trends.Interval last=a.get(a.size()-1);
        assertEquals(80*minute,last.from);assertEquals(100*minute,last.to);
        assertEquals(6,last.rate(),0);
        assertEquals(40*minute,a.get(a.size()-2).from);
    }
    @Test public void historicalCountsNeverIncludeEndsOrNames(){
        EventTrace t=new EventTrace();
        t.record(10,"+job=u0a7:\"sample\" +wake_lock=u0a7:\"tag\"");
        t.record(10,"-job=u0a7:\"sample\"");
        t.record(10,"+top=u0a7:\"dev.app\"");
        t.record(20,"+sync=1000:\"sync\"");
        assertArrayEquals(new long[]{10,10007,1,1,1,0,0},t.rows().get(0));
        assertArrayEquals(new long[]{20,1000,0,0,0,1,0},t.rows().get(1));
    }
}
