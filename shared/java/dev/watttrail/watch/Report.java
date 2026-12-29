package dev.watttrail.watch;

import java.util.*;

/** Estimates are per UID. Components, process states and activity are separate views. */
final class Report {
    static final String WIFI = "Wi-Fi", BT = "Bluetooth", MOBILE = "Mobile data",
            HR = "Heart rate", GPS = "GPS", CPU = "CPU time", FG = "On screen",
            SCANS = "Wi-Fi scans", LOCK = "Wake lock time", SERVICES = "Active services";
    static final List<String> BYTES = Arrays.asList(WIFI, BT, MOBILE);
    static final class Entry {
        final int uid;
        final Set<String> packages = new LinkedHashSet<>();
        double energy;
        String name = "";
        final Map<String, Double> components = new LinkedHashMap<>();
        final Map<String, Double> states = new LinkedHashMap<>();
        final Map<String, Double> activity = new LinkedHashMap<>(); // milliseconds or bytes
        Entry(int uid) { this.uid = uid; }
        boolean system() { return uid % 100000 < 10000 || uid % 100000 >= 90000; }
        double amount(String metric) { return metric == null ? energy : activity.getOrDefault(metric, 0d); }
    }
    final List<long[]> events = new ArrayList<>();
    String start = "";
    long captured = System.currentTimeMillis(), onBattery;
    int level = -1;
    boolean fromMac, revised;
    final Map<Integer,Entry> entries = new LinkedHashMap<>();
    Entry entry(int id) { return entries.computeIfAbsent(id, Entry::new); }

    List<Entry> ranked(String metric, Boolean system) {
        List<Entry> chosen = new ArrayList<>();
        for (Entry e : entries.values()) {
            if ((system == null || e.system() == system) && e.amount(metric)>0) chosen.add(e);
        }
        chosen.sort(Comparator.<Entry>comparingDouble(e->e.amount(metric)).reversed()
                .thenComparingInt(e->e.uid));
        return chosen;
    }

    boolean comparable(Report earlier) {
        return earlier != null && !start.isEmpty() && start.equals(earlier.start)
                && captured >= earlier.captured && onBattery >= earlier.onBattery;
    }

    // The OS can reassign or round a prior estimate. Never present a negative drain.
    Report since(Report prior) {
        if (!comparable(prior)) throw new IllegalArgumentException("Different reporting periods");
        Report d = new Report();
        d.start = start; d.level = level; d.captured = captured; d.fromMac = fromMac;
        d.onBattery = onBattery - prior.onBattery;
        for (Entry now : entries.values()) {
            Entry before = prior.entries.get(now.uid);
            if (before == null) before = new Entry(now.uid);
            if (!now.packages.isEmpty() && !before.packages.isEmpty()
                    && Collections.disjoint(now.packages, before.packages)) {
                d.revised = true;
                continue;
            }
            Entry e = d.entry(now.uid);
            e.name=now.name; e.packages.addAll(now.packages);
            if (now.energy < before.energy) d.revised = true;
            e.energy = Math.max(0, now.energy - before.energy);
            difference(now.components, before.components, e.components);
            difference(now.states, before.states, e.states);
            difference(now.activity, before.activity, e.activity);
        }
        return d;
    }
    private static void difference(Map<String,Double> a, Map<String,Double> b, Map<String,Double> dest) {
        a.forEach((key,value)->{
            double change = value - b.getOrDefault(key,0d);
            if (change > 0) dest.put(key,change);
        });
    }
}
