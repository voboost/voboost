package ru.voboost.voyemu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Records positive findings from bounded Voyemu log snapshots at lifecycle boundaries. */
public final class AndroidCrashObservation {
    public enum Boundary { STOCK_BASELINE, INITIAL_BASELINE, CHECKPOINT }

    private static final Pattern BOOT_ID = Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final Pattern LOG_TIME = Pattern.compile("[0-9]{1,12}\\.[0-9]{1,9}");
    private static final Pattern ANR_TIME = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}(?:\\.[0-9]{1,9})?(?:[+-][0-9]{4})?");
    private static final String APP_NAME = "[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+(?::[A-Za-z][A-Za-z0-9_.]*)?";
    private static final Pattern PACKAGE = Pattern.compile(APP_NAME);
    private static final Pattern JAVA_PROCESS = Pattern.compile("Process: ([A-Za-z0-9_.:-]+), PID: ([1-9][0-9]{0,9})");
    private static final Pattern SIGNAL_PROCESS = Pattern.compile(".*\\bpid ([1-9][0-9]{0,9}) \\(([A-Za-z0-9_.:-]+)\\)$");
    private static final Set<String> SYSTEM_PROCESSES = Set.of("system_server", "surfaceflinger", "zygote", "zygote64", "voboost-daemon");
    private static final int INCIDENT_LIMIT = 512;
    public static final int INCIDENT_PAGE_SIZE = 32;
    private static final Set<String> JOURNAL_KINDS =
            Set.of("java_fatal", "native_fatal", "debuggerd", "am_crash", "am_anr");
    private static final int BOOT_LIMIT = 128;

    private record Event(String kind, String process, Integer pid, Integer tid, String time) {}
    private record EventKey(String kind, String anrProcess, Integer pid, Integer tid, String time, String undatedBoot) {}
    private record Incident(Boundary boundary, JsonObject evidence) {}
    private record Reporter(int pid, int tid) {}

    private static final class Boot {
        int androidCaptured, androidPartial, androidUnavailable, anrCaptured, anrUnavailable;

        JsonObject report(String id) {
            var result = new JsonObject();
            result.addProperty("bootId", id);
            result.addProperty("androidCaptured", androidCaptured);
            result.addProperty("androidPartial", androidPartial);
            result.addProperty("androidUnavailable", androidUnavailable);
            result.addProperty("anrCaptured", anrCaptured);
            result.addProperty("anrUnavailable", anrUnavailable);
            return result;
        }
    }

    private final Map<String, Boot> boots = new LinkedHashMap<>();
    private final Map<EventKey, Incident> incidents = new LinkedHashMap<>();
    private record JournalIncident(Boundary boundary, int revision, JsonObject evidence) {}
    private final Map<String, JournalIncident> journalIncidents = new LinkedHashMap<>();
    private final Map<String, JsonObject> incidentCursors = new LinkedHashMap<>();
    private final Map<String, Integer> journalGaps = new LinkedHashMap<>();
    private int journalReads, journalUnavailable;
    private boolean eventsSourceReady;
    private int unboundSamples;
    private String sampledSession;
    private boolean androidBaseline, anrBaseline;
    private boolean eventLimitReached, hasNewCrashes;

    public void record(String sessionId, Boundary boundary, JsonObject android, JsonObject anr) {
        java.util.Objects.requireNonNull(boundary);
        if (!sessionId.equals(sampledSession)) {
            sampledSession = sessionId;
            androidBaseline = false;
            anrBaseline = false;
        }
        String androidBoot = androidBoot(sessionId, android);
        String anrBoot = anrBoot(sessionId, anr);
        String bootId = androidBoot.isEmpty() ? anrBoot : androidBoot;
        if (bootId.isEmpty() || !boots.containsKey(bootId) && boots.size() >= BOOT_LIMIT) {
            unboundSamples++;
            return;
        }
        var boot = boots.computeIfAbsent(bootId, key -> new Boot());
        if (androidBoot.isEmpty()) {
            boot.androidUnavailable++;
        } else {
            if (recordLog(bootId, baseline(boundary, androidBaseline), android)) boot.androidCaptured++;
            else boot.androidPartial++;
            androidBaseline = true;
        }

        if (!bootId.equals(anrBoot) || !recordAnr(bootId, baseline(boundary, anrBaseline), anr)) {
            boot.anrUnavailable++;
        } else {
            boot.anrCaptured++;
            anrBaseline = true;
        }
    }

    private static Boundary baseline(Boundary requested, boolean established) {
        return requested == Boundary.CHECKPOINT && !established ? Boundary.INITIAL_BASELINE : requested;
    }

    public JsonObject incidentCursor(String sessionId) {
        var cursor = incidentCursors.get(sessionId);
        return cursor == null ? null : cursor.deepCopy();
    }

    public boolean recordIncidentPage(String sessionId, Boundary boundary, JsonObject page) {
        JsonObject cursor = object(page, "cursor");
        JsonObject previous = incidentCursors.get(sessionId);
        String stream = text(cursor, "stream_id");
        BigInteger after = unsigned(text(cursor, "after_seq"));
        JsonArray entries = page != null && page.has("entries") && page.get("entries").isJsonArray()
                ? page.getAsJsonArray("entries") : null;
        boolean reset = flag(page, "cursor_reset", true);
        if (!"incidents".equals(text(page, "source")) || !"multimedia".equals(text(page, "system"))
                || !Set.of("ready", "partial", "unavailable").contains(text(page, "status"))
                || !sessionId.equals(text(cursor, "session_id")) || !"multimedia".equals(text(cursor, "system"))
                || !stream.matches("[A-Za-z0-9_-]{1,64}") || after == null
                || entries == null || entries.size() > INCIDENT_PAGE_SIZE
                || (!flag(page, "has_more", true) && !flag(page, "has_more", false))
                || (!reset && !flag(page, "cursor_reset", false))
                || (previous != null && (!reset && (!stream.equals(text(previous, "stream_id"))
                    || after.compareTo(unsigned(text(previous, "after_seq"))) < 0)))) {
            journalUnavailable++;
            return false;
        }
        journalReads++;
        eventsSourceReady = "ready".equals(text(object(object(page, "sources"), "logcat_events"), "status"));
        if (reset) journalGaps.merge("stream_reset", 1, Integer::sum);
        for (var entry : entries) {
            if (!entry.isJsonObject()) {
                journalGaps.merge("invalid_entry", 1, Integer::sum);
                continue;
            }
            var row = entry.getAsJsonObject();
            if ("gap".equals(text(row, "type"))) {
                String reason = text(row, "reason");
                journalGaps.merge(reason.matches("[a-z_]{1,40}") ? reason : "unknown", 1, Integer::sum);
            } else if (!"incident".equals(text(row, "type"))
                    || !retainJournalIncident(sessionId, stream, boundary, object(row, "incident"))) {
                journalGaps.merge("invalid_entry", 1, Integer::sum);
            }
        }
        incidentCursors.put(sessionId, cursor.deepCopy());
        return true;
    }

    private boolean retainJournalIncident(String sessionId, String stream, Boundary boundary, JsonObject incident) {
        String id = text(incident, "id"), boot = text(incident, "boot_id"), kind = text(incident, "kind");
        int revision = pid(incident, "revision");
        if (!id.startsWith(stream + ":") || unsigned(id.substring(stream.length() + 1)) == null
                || !BOOT_ID.matcher(boot).matches() || !JOURNAL_KINDS.contains(kind) || revision < 1) return false;
        String key = sessionId + ":" + id;
        JournalIncident prior = journalIncidents.get(key);
        if (prior != null) {
            if (!boot.equals(text(prior.evidence(), "bootId"))) return false;
            if (revision <= prior.revision()) return true;
            boundary = prior.boundary();
        }
        if (boundary == Boundary.CHECKPOINT) hasNewCrashes = true;
        if (prior == null && incidents.size() + journalIncidents.size() >= INCIDENT_LIMIT) {
            eventLimitReached = true;
            return true;
        }
        var evidence = new JsonObject();
        evidence.addProperty("kind", kind);
        evidence.addProperty("bootId", boot);
        evidence.addProperty("source", "voyemu-incident-journal");
        var process = object(incident, "process");
        String name = text(process, "name");
        if (name.isEmpty() && prior != null) name = text(prior.evidence(), "process");
        identifyProcess(evidence, boundary, name.matches("[A-Za-z0-9_.:-]{1,255}") ? name : "");
        int pid = pid(process, "pid"), tid = pid(process, "tid");
        if (pid > 0) evidence.addProperty("pid", pid);
        if (tid > 0) evidence.addProperty("tid", tid);
        String reason = text(object(incident, "reason"), "code");
        if (reason.matches("[A-Za-z0-9_.$:-]{1,128}")) evidence.addProperty("reasonCode", reason);
        String time = text(object(incident, "guest_time"), "unix_ns");
        if (unsigned(time) != null) evidence.addProperty("reportedUnixNs", time);
        journalIncidents.put(key, new JournalIncident(boundary, revision, evidence));
        return true;
    }

    private static BigInteger unsigned(String value) {
        if (!value.matches("0|[1-9][0-9]{0,19}")) return null;
        var parsed = new BigInteger(value);
        return parsed.bitLength() <= 64 ? parsed : null;
    }

    public boolean hasNewCrashes() { return hasNewCrashes; }

    public JsonObject report() {
        var result = new JsonObject();
        result.addProperty("schemaVersion", 1);
        result.addProperty("source", "voyemu.session.logs");
        result.addProperty("continuous", false);
        result.addProperty("coverage", journalReads > 0 ? "best-effort Voyemu incident journal"
                : "bounded recent Android log and retained last ANR at sampled lifecycle boundaries");
        result.addProperty("classificationScope", "newly observed relative to a sampled baseline; product process does not establish cause");
        result.addProperty("amCrashCoverage", eventsSourceReady ? "best_effort" : "unavailable");
        if (journalReads > 0 || journalUnavailable > 0) {
            var journal = new JsonObject();
            journal.addProperty("reads", journalReads);
            journal.addProperty("unavailableReads", journalUnavailable);
            var gaps = new JsonObject();
            journalGaps.forEach(gaps::addProperty);
            journal.add("gaps", gaps);
            result.add("incidentJournal", journal);
        }
        result.addProperty("unboundSamples", unboundSamples);
        result.addProperty("eventLimitReached", eventLimitReached);
        var sampledBoots = new JsonArray();
        boots.forEach((id, boot) -> sampledBoots.add(boot.report(id)));
        result.add("boots", sampledBoots);
        var observations = new JsonArray();
        incidents.values().forEach(event -> observations.add(event.evidence().deepCopy()));
        journalIncidents.values().forEach(event -> observations.add(event.evidence().deepCopy()));
        result.add("incidents", observations);
        return result;
    }

    private boolean recordLog(String boot, Boundary boundary, JsonObject log) {
        var pending = new LinkedHashMap<Reporter, String>();
        var events = log.getAsJsonArray("events");
        boolean complete = "ready".equals(text(log, "status")) && events.size() < 128;
        for (var value : events) {
            if (!value.isJsonObject()) { complete = false; continue; }
            JsonObject row = value.getAsJsonObject();
            String tag = text(row, "tag"), level = text(row, "level");
            boolean runtime = "AndroidRuntime".equals(tag) && Set.of("E", "F").contains(level);
            if (!runtime && !("libc".equals(tag) && "F".equals(level))) continue;
            String time = text(row, "time"), message = text(row, "message").strip();
            int pid = pid(row, "pid"), tid = pid(row, "tid");
            if (!"android.realtime".equals(text(row, "clock")) || !LOG_TIME.matcher(time).matches()
                    || pid < 1 || tid < 1 || !flag(row, "message_omitted", false)
                    || !flag(row, "message_truncated", false) || message.length() > 2048) {
                complete = false;
                continue;
            }
            if (runtime) {
                var reporter = new Reporter(pid, tid);
                if (message.startsWith("FATAL EXCEPTION:") || message.startsWith("FATAL EXCEPTION IN SYSTEM PROCESS:")) {
                    String earlier = pending.put(reporter, time);
                    if (earlier != null) retain(boot, boundary, new Event("java_fatal", "", pid, tid, earlier));
                } else if (message.startsWith("Process: ")) {
                    var process = JAVA_PROCESS.matcher(message);
                    if (process.matches() && Integer.toString(pid).equals(process.group(2)) && pending.containsKey(reporter)) {
                        retain(boot, boundary, new Event("java_fatal", process(process.group(1)), pid, tid, pending.remove(reporter)));
                    } else complete = false;
                }
            } else if (message.startsWith("Fatal signal ")) {
                var process = SIGNAL_PROCESS.matcher(message);
                String name = process.matches() && Integer.toString(pid).equals(process.group(1)) ? process(process.group(2)) : "";
                retain(boot, boundary, new Event("native_fatal", name, pid, tid, time));
            }
        }
        pending.forEach((reporter, time) -> retain(boot, boundary,
                new Event("java_fatal", "", reporter.pid(), reporter.tid(), time)));
        return complete && pending.isEmpty();
    }

    private boolean recordAnr(String boot, Boundary boundary, JsonObject response) {
        var summary = object(response, "summary");
        String status = text(summary, "status");
        if ("absent".equals(status)) return true;
        if (!"present".equals(status)) return false;
        var record = object(summary, "record");
        String reported = text(record, "process");
        String name = process(reported.split("\\s+", 2)[0]);
        int pid = pid(record, "pid");
        String time = text(record, "reported_time");
        if (!ANR_TIME.matcher(time).matches()) time = "";
        if (name.isEmpty() && pid < 1) return false;
        retain(boot, boundary, new Event("anr", name, pid < 1 ? null : pid, null, time));
        return true;
    }

    private void retain(String boot, Boundary boundary, Event event) {
        // A retained record can recur in a later boot snapshot. Only an exact dated identity can cross epochs.
        String anrProcess = "anr".equals(event.kind()) ? event.process() : "";
        var key = new EventKey(event.kind(), anrProcess, event.pid(), event.tid(), event.time(),
                event.time().isEmpty() ? boot : "");
        var observed = incidents.get(key);
        if (observed != null) {
            if (!event.process().isEmpty() && !observed.evidence().has("process")) {
                identifyProcess(observed.evidence(), observed.boundary(), event.process());
            }
            return;
        }
        if (boundary == Boundary.CHECKPOINT) hasNewCrashes = true;
        if (incidents.size() + journalIncidents.size() >= INCIDENT_LIMIT) { eventLimitReached = true; return; }
        var result = new JsonObject();
        result.addProperty("kind", event.kind());
        result.addProperty("collectionBootId", boot);
        result.addProperty("bootAssociation", "unknown");
        identifyProcess(result, boundary, event.process());
        if (event.pid() != null) result.addProperty("pid", event.pid());
        if (event.tid() != null) result.addProperty("tid", event.tid());
        if (!event.time().isEmpty()) result.addProperty("reportedTime", event.time());
        incidents.put(key, new Incident(boundary, result));
    }

    private static void identifyProcess(JsonObject evidence, Boundary boundary, String name) {
        boolean product = name.equals("ru.voboost") || name.startsWith("ru.voboost.")
                || name.startsWith("ru.voboost:") || name.equals("voboost-daemon");
        evidence.addProperty("classification", classify(boundary, name, product));
        if (!name.isEmpty()) evidence.addProperty("process", name);
    }

    private static String classify(Boundary boundary, String name, boolean product) {
        if (boundary == Boundary.CHECKPOINT) {
            if (product) return "product_process";
            return name.isEmpty() ? "new_unattributed" : "new_other_process";
        }
        if (product) return "preexisting_product_process";
        if (name.isEmpty()) return "preexisting_unattributed";
        return boundary == Boundary.STOCK_BASELINE ? "stock_baseline" : "initial_baseline";
    }

    private static String androidBoot(String sessionId, JsonObject response) {
        String boot = text(response, "boot_id"), state = text(response, "status");
        if (!"android".equals(text(response, "source")) || !Set.of("ready", "partial").contains(state)
                || !flag(response, "details", true) || !flag(response, "continuous", false)
                || !BOOT_ID.matcher(boot).matches() || !response.has("events") || !response.get("events").isJsonArray()
                || response.getAsJsonArray("events").size() > 128) return "";
        String[] epoch = text(response, "epoch").split(":", -1);
        return epoch.length == 3 && sessionId.equals(epoch[0]) && epoch[1].matches("[0-9]{1,20}")
                && boot.equals(epoch[2]) ? boot : "";
    }

    private static String anrBoot(String sessionId, JsonObject response) {
        String boot = text(response, "boot_id");
        return "anr".equals(text(response, "source")) && sessionId.equals(text(response, "session_id"))
                && "ready".equals(text(response, "status")) && flag(response, "continuous", false)
                && BOOT_ID.matcher(boot).matches() ? boot : "";
    }

    private static String process(String value) {
        return value.length() <= 255 && (PACKAGE.matcher(value).matches() || SYSTEM_PROCESSES.contains(value)) ? value : "";
    }

    private static int pid(JsonObject value, String name) {
        if (value == null || !value.has(name) || !value.get(name).isJsonPrimitive()
                || !value.getAsJsonPrimitive(name).isNumber()) return 0;
        String number = value.get(name).getAsString();
        if (!number.matches("[1-9][0-9]{0,9}")) return 0;
        long parsed = Long.parseLong(number);
        return parsed <= Integer.MAX_VALUE ? (int) parsed : 0;
    }

    private static JsonObject object(JsonObject value, String name) {
        return value != null && value.has(name) && value.get(name).isJsonObject() ? value.getAsJsonObject(name) : null;
    }

    private static String text(JsonObject value, String name) {
        return value != null && value.has(name) && value.get(name).isJsonPrimitive()
                && value.getAsJsonPrimitive(name).isString() ? value.get(name).getAsString() : "";
    }

    private static boolean flag(JsonObject value, String name, boolean expected) {
        return value != null && value.has(name) && value.get(name).isJsonPrimitive()
                && value.getAsJsonPrimitive(name).isBoolean() && value.get(name).getAsBoolean() == expected;
    }
}
