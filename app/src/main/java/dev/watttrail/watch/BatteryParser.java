package dev.watttrail.watch;

import java.io.*;
import java.util.*;
import java.util.regex.*;

import static dev.watttrail.watch.Report.*;

/** Streaming parser for the non-resetting human-readable "batterystats --charged" report. */
final class BatteryParser {
    private static final String NUM = "(\\d+(?:\\.\\d+)?(?:[Ee][+-]?\\d+)?)";
    private static final String ID = "(\\d+|u\\d+[ais]\\d+)";
    private static final Pattern POWER = Pattern.compile("^(?i:UID) "+ID+":\\s*"+NUM+"(?:\\s|$)");
    private static final Pattern BLOCK = Pattern.compile("^"+ID+":$");
    private static final Pattern COMPONENT = Pattern.compile("(?:^|\\s)([a-zA-Z0-9_]+)="+NUM+"(?:\\s*\\(([^)]*)\\))?");
    private static final Pattern STATE = Pattern.compile("\\s(fg|bg|fgs|cached):\\s*"+NUM);
    private static final Pattern DURATION = Pattern.compile("(\\d+)\\s*(ms|d|h|m|s)\\b");
    private static final Pattern SENSOR = Pattern.compile("^Sensor (GPS|-?\\d+):\\s*(.+?) realtime(?:\\s|$)");
    private static final Pattern DEVICE = Pattern.compile("^(0x[0-9a-fA-F]+|[0-9]+)\\)\\s*([^|]+)\\|.*?type:\\s*([^\\s(]+)");
    private static final Pattern NETWORK = Pattern.compile("^(Wi-Fi|Wifi|Bluetooth|Mobile) network:\\s*"+NUM+"\\s*([KMGT]?i?B) received,\\s*"+NUM+"\\s*([KMGT]?i?B) sent");
    private static final Pattern PACKAGE = Pattern.compile("^Apk ([a-zA-Z0-9_.]+):$");
    private static final Map<String,String> COMPONENTS = Map.ofEntries(
            Map.entry("screen","Display"), Map.entry("cpu","CPU"), Map.entry("sensors","Sensors"),
            Map.entry("bluetooth",BT), Map.entry("gnss",GPS), Map.entry("gps",GPS), Map.entry("wifi",WIFI),
            Map.entry("wakelock","Wake locks"), Map.entry("mobile_radio","Cell radio"),
            Map.entry("ambient_display","Always-on display"), Map.entry("audio","Audio"),
            Map.entry("video","Video"), Map.entry("camera","Camera"), Map.entry("idle","Idle"),
            Map.entry("phone","Calls"), Map.entry("flashlight","Flashlight"));
    private static final Map<String,String> STATES = Map.of("fg","Foreground","bg","Background",
            "fgs","Foreground service","cached","Cached");
    private final Map<Integer,String> names = new HashMap<>();
    private final Report report = new Report();
    private Entry power, details;
    private boolean powerSection, header, truncated;
    private String problem;

    static int uid(String id) {
        if (id.charAt(0)!='u') return Integer.parseInt(id);
        int i=1;
        while (Character.isDigit(id.charAt(i))) ++i;
        int offset = switch(id.charAt(i)) { case 'a' -> 10000; case 'i' -> 99000; default -> 0; };
        return Integer.parseInt(id.substring(1,i))*100000 + offset + Integer.parseInt(id.substring(i+1));
    }
    static long duration(String value) {
        Matcher m = DURATION.matcher(value);
        long total = 0;
        while (m.find()) {
            long scale = switch (m.group(2)) {
                case "d" -> 86400000L; case "h" -> 3600000L; case "m" -> 60000L;
                case "s" -> 1000L; default -> 1L;
            };
            total += Long.parseLong(m.group(1))*scale;
        }
        return total;
    }
    private static double bytes(String digits,String unit) {
        return Double.parseDouble(digits) * Math.pow(1024, "KMGT".indexOf(unit.charAt(0))+1);
    }
    void device(String line) {
        if (line.length()>1000 || !line.contains("type:")) return;
        Matcher m=DEVICE.matcher(line.trim());
        if (!m.find()) return;
        String raw=m.group(1), type=m.group(3);
        int id=(int)(raw.startsWith("0x")?Long.parseLong(raw.substring(2),16):Long.parseLong(raw));
        String name=switch(type) {
            case "android.sensor.heart_rate","com.google.sensor.heart_rate_extended" -> HR;
            case "android.sensor.wrist_tilt_gesture" -> "Tilt to wake";
            case "android.sensor.low_latency_offbody_detect" -> "Wrist detection";
            case "android.sensor.step_counter" -> "Step counter";
            case "android.sensor.step_detector" -> "Step detector";
            case "android.sensor.light" -> "Ambient light";
            case "android.sensor.accelerometer" -> "Accelerometer";
            case "android.sensor.gyroscope" -> "Gyroscope";
            case "android.sensor.pressure" -> "Barometer";
            case "android.sensor.magnetic_field" -> "Compass";
            case "com.google.sensor.raise_to_talk" -> "Raise to talk";
            case "com.google.sensor.raise_to_talk_state" -> "Raise to talk state";
            case "com.google.wear.sensor.ppg" -> "Optical pulse (PPG)";
            default -> m.group(2).trim().replace(" (wake-up)","");
        };
        names.put(id,name);
    }
    private void parts(String s) {
        Matcher m=COMPONENT.matcher(s);
        while (m.find()) {
            String key=m.group(1);
            double mah=Double.parseDouble(m.group(2));
            if (mah>0) power.components.put(COMPONENTS.getOrDefault(key,key.replace('_',' ')),mah);
            if ("wakelock".equals(key) && m.group(3)!=null) {
                double time=duration(m.group(3));
                if(time>0) power.activity.put(LOCK,time);
            }
        }
    }
    private void details(String s) {
        Matcher m;
        if (s.startsWith("Sensor ") && (m=SENSOR.matcher(s)).find()) {
            String handle=m.group(1);
            int id="GPS".equals(handle)?-10000:Integer.parseInt(handle);
            String label=id==-10000?GPS:names.getOrDefault(id,"Sensor "+id);
            // The first duration may be shared ("blamed") time. Use actual request time.
            String times=m.group(2);
            double time=duration(times.substring(times.lastIndexOf(',')+1));
            if (time>0) details.activity.merge(label,time,Double::sum);
        } else if (s.contains(" network:") && (m=NETWORK.matcher(s)).find()) {
            String key=switch(m.group(1)) { case "Bluetooth" -> BT; case "Mobile" -> MOBILE; default -> WIFI; };
            double total=bytes(m.group(2),m.group(3))+bytes(m.group(4),m.group(5));
            if (total>0) details.activity.put(key,total);
        } else if (s.startsWith("Apk ") && (m=PACKAGE.matcher(s)).matches()) {
            details.packages.add(m.group(1));
        } else {
            String key=null;
            if (s.startsWith("Foreground activities:")) key=FG;
            if (s.startsWith("Foreground services:")) key=SERVICES;
            if (s.startsWith("Total cpu time:")) key=CPU;
            if (s.startsWith("Wifi Scan (actual):") || s.startsWith("Wi-Fi Scan (actual):")) key=SCANS;
            if (key!=null) {
                String time=s.substring(s.indexOf(':')+1).split("\\(",2)[0];
                double total=duration(time);
                if (total>0) details.activity.put(key,total);
            }
        }
    }
    void line(String line) {
        String s=line.trim();
        if (s.isEmpty() || s.length()>16384) return;
        if (s.startsWith("Permission Denial") || s.startsWith("Security exception") ||
                s.startsWith("Can't find service")) { problem="Access unavailable"; return; }
        if (s.startsWith("***") && s.contains("TIMEOUT")) { truncated=true; return; }
        if (s.startsWith("Time on battery:")) {
            report.onBattery=duration(s.split("\\(",2)[0]);
        } else if (s.startsWith("Start clock time:")) {
            report.start=s.substring(s.indexOf(':')+1).trim();
        } else if (s.startsWith("Estimated power use (mAh)")) {
            header=true; powerSection=true; details=null;
        } else if (powerSection && s.startsWith("UID ")) {
            Matcher m=POWER.matcher(s);
            power=null;
            if (m.find()) {
                power=report.entry(uid(m.group(1)));
                power.energy=Double.parseDouble(m.group(2));
                Matcher state=STATE.matcher(s);
                while(state.find()) {
                    double value=Double.parseDouble(state.group(2));
                    if(value>0) power.states.put(STATES.get(state.group(1)),value);
                }
                parts(s); // Android 14 places the component list on the same line.
            }
        } else if (s.endsWith(":") && s.length()<=24 && Character.isDigit(s.charAt(0)) ||
                s.startsWith("u") && s.endsWith(":") && s.length()<=24) {
            Matcher m=BLOCK.matcher(s);
            if (m.matches()) {
                powerSection=false; power=null;
                details=report.entry(uid(m.group(1)));
            }
        } else if (powerSection && power!=null && s.indexOf('=')>0 && !s.startsWith("(")) {
            // API 37 has a summary plus four nested power/screen states. Use only the summary.
            if (s.matches("[a-zA-Z0-9_]+=.*")) parts(s);
        } else if (details!=null && line.startsWith("    ") && !line.startsWith("     ")) {
            details(s);
        }
    }
    Report finish() throws IOException {
        if (problem!=null) throw new IOException(problem);
        if (truncated) throw new IOException("Read timed out");
        if (!header || report.start.isEmpty()) throw new IOException("Incomplete report");
        report.captured=System.currentTimeMillis();
        return report;
    }
}
