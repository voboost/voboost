package ru.voboost.voyemu;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static ru.voboost.voyemu.AndroidCrashObservation.Boundary.*;

class AndroidCrashObservationTest {
    private static final String SESSION = "a".repeat(32);
    private static final String BOOT = "12345678-1234-1234-1234-123456789abc";
    private static final String NEXT_BOOT = "22345678-1234-1234-1234-123456789abc";

    @Test void keepsAnExactStockCrashAndReportsARecurrenceAsNew() {
        var observer = new AndroidCrashObservation();
        observer.record(SESSION, STOCK_BASELINE, android(BOOT, fatal("com.qinggan.app.media", 41, 123)), anr(BOOT, "absent", ""));
        observer.record(SESSION, CHECKPOINT, android(BOOT, fatal("com.qinggan.app.media", 41, 123)), anr(BOOT, "absent", ""));
        assertFalse(observer.hasNewCrashes());
        observer.record(SESSION, CHECKPOINT, android(BOOT, fatal("com.qinggan.app.media", 42, 124)), anr(BOOT, "absent", ""));
        assertTrue(observer.hasNewCrashes());
        var incidents = observer.report().getAsJsonArray("incidents");
        assertEquals(2, incidents.size());
        assertEquals("stock_baseline", incidents.get(0).getAsJsonObject().get("classification").getAsString());
        assertEquals("new_other_process", incidents.get(1).getAsJsonObject().get("classification").getAsString());
    }

    @Test void separatesBootsAndReportsOnlyAllowedFields() {
        var observer = new AndroidCrashObservation();
        observer.record(SESSION, INITIAL_BASELINE, android(BOOT, ""), anr(BOOT, "absent", ""));
        observer.record(SESSION, CHECKPOINT, android(BOOT, fatal("ru.voboost.app:worker", 41, 123)), anr(BOOT, "absent", ""));
        observer.record(SESSION, CHECKPOINT, android(NEXT_BOOT, ""), anr(NEXT_BOOT, "present", """
            ,"record":{"process":"com.qinggan.app.navi","pid":53,"reason":"private reason","reported_time":"2026-11-27 12:34:56"}
            """));
        var report = observer.report();
        assertEquals(2, report.getAsJsonArray("boots").size());
        var incidents = report.getAsJsonArray("incidents");
        assertEquals("product_process", incidents.get(0).getAsJsonObject().get("classification").getAsString());
        assertEquals("anr", incidents.get(1).getAsJsonObject().get("kind").getAsString());
        assertEquals("unknown", incidents.get(1).getAsJsonObject().get("bootAssociation").getAsString());
        assertFalse(report.toString().contains("private reason"));
        assertFalse(report.toString().contains("private stack"));
        assertFalse(report.toString().contains(SESSION));
        assertFalse(report.get("continuous").getAsBoolean());
        assertEquals("unavailable", report.get("amCrashCoverage").getAsString());
    }

    @Test void rejectsForeignAndCrossBootEvidenceWithoutClaimingAbsence() {
        var observer = new AndroidCrashObservation();
        JsonObject mismatch = android(BOOT, fatal("ru.voboost.app", 41, 123));
        mismatch.addProperty("epoch", "b".repeat(32) + ":1:" + BOOT);
        observer.record(SESSION, STOCK_BASELINE, mismatch, null);
        observer.record(SESSION, CHECKPOINT, android(BOOT, ""), anr(NEXT_BOOT, "present", """
            ,"record":{"process":"ru.voboost.app","pid":41,"reason":"timeout"}
            """));
        var report = observer.report();
        assertEquals(1, report.get("unboundSamples").getAsInt());
        assertEquals(1, report.getAsJsonArray("boots").get(0).getAsJsonObject().get("anrUnavailable").getAsInt());
        assertEquals(0, report.getAsJsonArray("incidents").size());
        assertFalse(observer.hasNewCrashes());
    }

    @Test void firstUsableQuickBootCaptureEstablishesAnUnverifiedBaseline() {
        var observer = new AndroidCrashObservation();
        observer.record(SESSION, INITIAL_BASELINE, null, anr(BOOT, "absent", ""));
        observer.record(SESSION, CHECKPOINT, android(BOOT, fatal("ru.voboost.app", 41, 123)), anr(BOOT, "absent", ""));
        assertFalse(observer.hasNewCrashes());
        assertEquals("preexisting_product_process", observer.report().getAsJsonArray("incidents").get(0)
                .getAsJsonObject().get("classification").getAsString());

        observer.record(SESSION, CHECKPOINT, android(NEXT_BOOT, fatal("ru.voboost.app", 42, 124)), anr(NEXT_BOOT, "absent", ""));
        assertTrue(observer.hasNewCrashes());
    }

    @Test void identifyingTheProcessOfAnAlreadyObservedFatalDoesNotCreateANewIncident() {
        var observer = new AndroidCrashObservation();
        String fatal = fatal("com.qinggan.app.media", 41, 123);
        String headerOnly = fatal.substring(0, fatal.indexOf("},") + 1);
        observer.record(SESSION, STOCK_BASELINE, android(BOOT, headerOnly), anr(BOOT, "absent", ""));
        observer.record(SESSION, CHECKPOINT, android(BOOT, fatal), anr(BOOT, "absent", ""));
        assertFalse(observer.hasNewCrashes());
        var incidents = observer.report().getAsJsonArray("incidents");
        assertEquals(1, incidents.size());
        assertEquals("stock_baseline", incidents.get(0).getAsJsonObject().get("classification").getAsString());
        assertEquals("com.qinggan.app.media", incidents.get(0).getAsJsonObject().get("process").getAsString());
    }

    @Test void readsVoyemuJournalAcrossBootsAndEnrichmentDoesNotDuplicateAnIncident() {
        var observer = new AndroidCrashObservation();
        assertTrue(observer.recordIncidentPage(SESSION, STOCK_BASELINE, incidentPage(SESSION, "0", "")));
        assertTrue(observer.recordIncidentPage(SESSION, CHECKPOINT, incidentPage(SESSION, "2", """
            {"type":"gap","seq":"1","reason":"boot_changed"},
            {"type":"incident","seq":"2","change":"opened","incident":{
                "id":"journal:2","revision":1,"kind":"am_crash","boot_id":"%s",
                "process":{"name":"com.qinggan.app.video","pid":401},"reason":{"summary":"omitted"}}
            }
            """.formatted(NEXT_BOOT))));
        assertTrue(observer.hasNewCrashes());
        assertTrue(observer.recordIncidentPage(SESSION, CHECKPOINT, incidentPage(SESSION, "3", """
            {"type":"incident","seq":"3","change":"enriched","incident":{
                "id":"journal:2","revision":2,"kind":"java_fatal","boot_id":"%s",
                "process":{"name":"com.qinggan.app.video","pid":401},"reason":{"code":"java.lang.UnsatisfiedLinkError"}}
            }
            """.formatted(NEXT_BOOT))));
        var report = observer.report();
        assertEquals(1, report.getAsJsonArray("incidents").size());
        var crash = report.getAsJsonArray("incidents").get(0).getAsJsonObject();
        assertEquals(NEXT_BOOT, crash.get("bootId").getAsString());
        assertEquals("java_fatal", crash.get("kind").getAsString());
        assertEquals("new_other_process", crash.get("classification").getAsString());
        assertEquals("java.lang.UnsatisfiedLinkError", crash.get("reasonCode").getAsString());
        assertFalse(report.toString().contains("omitted"));
        assertEquals(1, report.getAsJsonObject("incidentJournal").getAsJsonObject("gaps")
                .get("boot_changed").getAsInt());
        assertEquals("3", observer.incidentCursor(SESSION).get("after_seq").getAsString());
        assertNull(observer.incidentCursor("b".repeat(32)));
    }

    @Test void rejectsAForeignIncidentCursorWithoutConsumingItsPage() {
        var observer = new AndroidCrashObservation();
        assertFalse(observer.recordIncidentPage(SESSION, CHECKPOINT, incidentPage("b".repeat(32), "0", "")));
        assertNull(observer.incidentCursor(SESSION));
        assertFalse(observer.hasNewCrashes());
    }

    @Test void incidentRequestUsesFixedReadScopeAndThePreviousCursor() {
        var client = new VoyemuClient((request, timeout) -> { throw new AssertionError("not dispatched"); });
        var owner = new VoyemuClient.Session(SESSION, "f".repeat(32));
        var cursor = incidentPage(SESSION, "0", "").getAsJsonObject("cursor");
        var request = json(client.androidIncidents("req", "profile", owner, cursor).json());
        assertEquals("session.logs", request.get("op").getAsString());
        assertEquals("incidents", request.get("source").getAsString());
        assertEquals("multimedia", request.get("system").getAsString());
        assertEquals(cursor, request.getAsJsonObject("cursor"));
        assertFalse(request.getAsJsonObject("session").has("ownership_id"));
    }

    private static JsonObject incidentPage(String session, String sequence, String records) {
        return json("""
            {"source":"incidents","system":"multimedia","status":"ready","cursor_reset":false,
             "has_more":false,"sources":{"logcat_events":{"status":"ready"},"logcat_text":{"status":"ready"}},
             "cursor":{"session_id":"%s","system":"multimedia","stream_id":"journal","after_seq":"%s"},
             "entries":[%s]}
            """.formatted(session, sequence, records));
    }

    @Test void snapshotsUseReadOnlySessionIdentityAndFixedSources() {
        var client = new VoyemuClient((request, timeout) -> { throw new AssertionError("not dispatched"); });
        var owner = new VoyemuClient.Session(SESSION, "f".repeat(32));
        var crash = json(client.androidCrashLog("req", "profile", owner, 5_000).json());
        var anr = json(client.retainedAnr("req", "profile", owner, 5_000).json());
        assertEquals("session.logs", crash.get("op").getAsString());
        assertEquals("android", crash.get("source").getAsString());
        assertTrue(crash.get("details").getAsBoolean());
        assertEquals("anr", anr.get("source").getAsString());
        assertFalse(anr.has("details"));
        assertEquals(SESSION, crash.getAsJsonObject("session").get("id").getAsString());
        assertFalse(crash.getAsJsonObject("session").has("ownership_id"));
        assertFalse(anr.getAsJsonObject("session").has("ownership_id"));
        assertThrows(IllegalArgumentException.class, () -> client.retainedAnr("req", "profile", owner, 10_001));
    }

    private static JsonObject android(String boot, String events) {
        return json("""
            {"source":"android","boot_id":"%s","epoch":"%s:1:%s","status":"ready","details":true,
             "continuous":false,"events":[%s]}
            """.formatted(boot, SESSION, boot, events));
    }

    private static JsonObject anr(String boot, String state, String record) {
        return json("""
            {"source":"anr","boot_id":"%s","session_id":"%s","status":"ready","continuous":false,
             "summary":{"status":"%s"%s}}
            """.formatted(boot, SESSION, state, record));
    }

    private static String fatal(String process, int pid, int second) {
        return """
            {"time":"1795770%d.001","clock":"android.realtime","pid":%d,"tid":%d,"level":"E","tag":"AndroidRuntime",
             "message":" FATAL EXCEPTION: main","message_omitted":false,"message_truncated":false},
            {"time":"1795770%d.001","clock":"android.realtime","pid":%d,"tid":%d,"level":"E","tag":"AndroidRuntime",
             "message":" Process: %s, PID: %d","message_omitted":false,"message_truncated":false},
            {"time":"1795770%d.001","clock":"android.realtime","pid":%d,"tid":%d,"level":"E","tag":"AndroidRuntime",
             "message":" java.lang.IllegalStateException: private stack","message_omitted":false,"message_truncated":false}
            """.formatted(second, pid, pid, second, pid, pid, process, pid, second, pid, pid);
    }

    private static JsonObject json(String input) {
        return JsonParser.parseString(input).getAsJsonObject();
    }
}
