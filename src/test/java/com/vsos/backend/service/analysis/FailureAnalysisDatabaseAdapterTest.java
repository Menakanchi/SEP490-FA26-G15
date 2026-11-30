package com.vsos.backend.service.analysis;

import com.vsos.backend.repository.analysis.FailureAnalysisDatabaseRepository;
import com.vsos.backend.repository.analysis.FailureAnalysisStore.Kind;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.service.simulation.RunService;
import com.vsos.backend.common.analysis.FailureAnalysisJson;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import static com.vsos.core.failureanalysis.Evidence.*;

class FailureAnalysisDatabaseAdapterTest {
    @TempDir Path root;
    FailureAnalysisDatabaseRepository repo;RunService runs;FailureAnalysisService service;FailureAnalysisDatabaseAdapter adapter;Row row;byte[] raw;
    FailureAnalysisMemoryStore store;
    static Row identity(byte[] raw) {
        var i=new LinkedHashMap<>((Map<String,Object>)at(FailureAnalysisJson.object(raw),"/dataset/identity"));
        i.put("id",i.get("run_id"));i.put("random_seed",i.get("seed"));i.put("simulator_version",i.get("simulator"));i.put("created_by_user_id",7L);return new Row(i);
    }
    @BeforeEach void setup()throws Exception {
        raw=FailureAnalysisServiceTest.input("result_run2499_full_dataset_v2.json");row=identity(raw);
        repo=mock(FailureAnalysisDatabaseRepository.class);runs=mock(RunService.class);store=new FailureAnalysisMemoryStore();service=new FailureAnalysisService(store);
        when(runs.runDir(anyLong())).thenAnswer(a->root.resolve("runs/"+a.getArgument(0)));
        when(repo.run(4,2499)).thenReturn(row);when(repo.variant(4,1033)).thenReturn(new Row(Map.of("id",1033L,"scenario_id",26L,"version_no",12L)));
        when(repo.members(4,1033)).thenReturn(List.of(row));Path file=runs.runDir(2499).resolve("result.json");Files.createDirectories(file.getParent());Files.write(file,raw);
        service.persistProducerResult(row,raw);
        adapter=new FailureAnalysisDatabaseAdapter(repo,service);
    }
    @Test void originalBytesAndProvenanceReachExistingPersistence()throws Exception {
        var before=adapter.inspect(4,2499,false);assertThat(before.get("can_analyze")).isEqualTo(true);
        var e=adapter.analyze(4,7,2499,false,before.get("source_sha256").toString());assertThat(e.get("analyzed")).isEqualTo(1L);
        assertThat(service.download(Kind.SOURCE,4,e.get("source_id").toString())).isEqualTo(raw);
        assertThat(at(service.metadata(Kind.SOURCE,4,e.get("source_id").toString()),"/database_input/run_id")).isEqualTo(2499L);
        assertThat(service.metadata(Kind.SOURCE,4,e.get("source_id").toString()).get("source_sha256")).isEqualTo(sha256(raw));
        assertThat(adapter.analyze(4,7,2499,false,null).get("id")).isEqualTo(e.get("id"));assertThat(Files.readAllBytes(runs.runDir(2499).resolve("result.json"))).isEqualTo(raw);
        var uploaded=service.ingest(4,7,new java.io.ByteArrayInputStream(raw),raw.length,null);
        assertThat(uploaded.get("identity_disagreement")).isEqualTo("NONE_DETECTED");
    }
    @Test void onOffComparisonUsesUniqueVerifiedProducerPairAndPreservesReport() throws Exception {
        byte[] collection = FailureAnalysisServiceTest.input("vsos-collections-2026-11-24/vehicsim-variant-1033-collection.json");
        List<?> members = (List<?>) at(FailureAnalysisJson.object(collection), "/runs");
        Object offDocument = members.stream().map(m -> at(m, "/result"))
                .filter(m -> "2511".equals(Objects.toString(at(m, "/dataset/identity/run_id")))).findFirst().orElseThrow();
        byte[] offBytes = FailureAnalysisJson.bytes(offDocument);
        Row off = identity(offBytes);
        service.persistProducerResult(off, offBytes);
        when(repo.run(4,2511)).thenReturn(off);
        when(repo.oppositeModeCandidates(4,row,"OFF")).thenReturn(List.of(off));
        var execution = adapter.analyze(4,7,2499,false,null);
        String report = service.list(Kind.REPORT,4,execution.get("id").toString(),20,0).getFirst().get("id").toString();
        byte[] before = service.download(Kind.REPORT,4,report);
        var result = adapter.onOffComparison(4,report);
        assertThat(result).containsEntry("status","MATCHED").containsEntry("on_run_id",2499L).containsEntry("off_run_id",2511L);
        assertThat(at(result,"/rows/outcome/on/value")).isEqualTo(true);
        assertThat(at(result,"/rows/outcome/off/value")).isEqualTo(true);
        assertThat(((Number)at(result,"/rows/impact_speed/on/value")).doubleValue()).isCloseTo(6.084, within(0.001));
        assertThat(((Number)at(result,"/rows/impact_speed/off/value")).doubleValue()).isCloseTo(13.999, within(0.001));
        assertThat(at(result,"/rows/brake_command/on/status")).isEqualTo("OBSERVED");
        assertThat(at(result,"/rows/brake_command/off/status")).isEqualTo("NOT_APPLICABLE");
        assertThat(at(result,"/rows/stopping_distance/on/value")).isNull();
        assertThat(at(result,"/rows/stopping_distance/on/status")).isEqualTo("NOT_APPLICABLE");
        assertThat(at(result,"/rows/stopping_distance/off/status")).isEqualTo("NOT_APPLICABLE");
        assertThat(((Number)at(result,"/rows/distance_to_contact/on/value")).doubleValue()).isBetween(49.0,51.0);
        assertThat(((Number)at(result,"/rows/distance_to_contact/off/value")).doubleValue()).isBetween(49.0,51.0);
        assertThat(service.download(Kind.REPORT,4,report)).isEqualTo(before);
        assertThatThrownBy(() -> adapter.onOffComparison(2,report)).hasMessage("RESOURCE_NOT_FOUND");

        when(repo.oppositeModeCandidates(4,off,"ON")).thenReturn(List.of(row));
        var offExecution = adapter.analyze(4,7,2511,false,null);
        String offReport = service.list(Kind.REPORT,4,offExecution.get("id").toString(),20,0).getFirst().get("id").toString();
        assertThat(adapter.onOffComparison(4,offReport)).containsEntry("status","MATCHED")
                .containsEntry("selected_run_id",2511L).containsEntry("selected_mode","OFF")
                .containsEntry("on_run_id",2499L).containsEntry("off_run_id",2511L);

        when(repo.oppositeModeCandidates(4,row,"OFF")).thenReturn(List.of(off,off));
        assertThat(adapter.onOffComparison(4,report)).containsEntry("status","UNAVAILABLE").containsEntry("reason_code","AMBIGUOUS_PAIR");
        when(repo.oppositeModeCandidates(4,row,"OFF")).thenReturn(List.of());
        assertThat(adapter.onOffComparison(4,report)).containsEntry("reason_code","NO_COMPATIBLE_PAIR");
        // Cùng cấu hình nhưng khác lần lặp: không ghép, nhưng nói rõ lượt nào và lần lặp nào để người dùng chạy lại họ.
        var otherRepetition = new LinkedHashMap<>(off.asMap()); otherRepetition.put("repetition", row.lng("repetition") + 1);
        when(repo.oppositeModeOtherRepetitions(4,row,"OFF")).thenReturn(List.of(new Row(otherRepetition)));
        assertThat(adapter.onOffComparison(4,report)).containsEntry("status","UNAVAILABLE").containsEntry("reason_code","REPETITION_MISMATCH")
                .containsEntry("selected_repetition", row.lng("repetition")).containsEntry("opposite_mode","OFF")
                .containsEntry("other_repetitions", List.of(Map.of("run_id", 2511L, "repetition", row.lng("repetition") + 1)));
        when(repo.oppositeModeOtherRepetitions(4,row,"OFF")).thenReturn(List.of());
        var missing = new LinkedHashMap<>(off.asMap()); missing.put("id",99999L);
        when(repo.oppositeModeCandidates(4,row,"OFF")).thenReturn(List.of(off,new Row(missing)));
        assertThat(adapter.onOffComparison(4,report)).containsEntry("reason_code","CANDIDATE_SOURCE_UNAVAILABLE");
        var retry = new LinkedHashMap<>(row.asMap()); retry.put("attempt",2L);
        when(repo.run(4,2499)).thenReturn(new Row(retry));
        assertThat(adapter.onOffComparison(4,report)).containsEntry("reason_code","REPORT_IDENTITY_CHANGED");
    }

    private byte[] collectionMember(String resource, String runId) throws Exception {
        byte[] collection = FailureAnalysisServiceTest.input(resource);
        List<?> members = (List<?>) at(FailureAnalysisJson.object(collection), "/runs");
        Object doc = members.stream().map(m -> at(m, "/result"))
                .filter(m -> runId.equals(Objects.toString(at(m, "/dataset/identity/run_id")))).findFirst().orElseThrow();
        return FailureAnalysisJson.bytes(doc);
    }

    @Test void onOffComparisonDistinguishesNoContactNoBrakingAndObservedStop() throws Exception {
        // Case A: neither run collided and AEB did not issue a brake command (variant 1032: 2498 ON vs 2510 OFF).
        byte[] on1032 = collectionMember("vsos-collections-2026-11-24/vehicsim-variant-1032-collection.json", "2498");
        byte[] off1032 = collectionMember("vsos-collections-2026-11-24/vehicsim-variant-1032-collection.json", "2510");
        Row onRow1032 = identity(on1032), offRow1032 = identity(off1032);
        service.persistProducerResult(onRow1032, on1032);
        service.persistProducerResult(offRow1032, off1032);
        when(repo.run(4, 2498)).thenReturn(onRow1032);
        when(repo.run(4, 2510)).thenReturn(offRow1032);
        when(repo.oppositeModeCandidates(4, onRow1032, "OFF")).thenReturn(List.of(offRow1032));
        var exec1032 = adapter.analyze(4, 7, 2498, false, null);
        String rep1032 = service.list(Kind.REPORT, 4, exec1032.get("id").toString(), 20, 0).getFirst().get("id").toString();
        var cmp1032 = adapter.onOffComparison(4, rep1032);
        assertThat(cmp1032).containsEntry("status", "MATCHED").containsEntry("on_run_id", 2498L).containsEntry("off_run_id", 2510L);
        assertThat(at(cmp1032, "/rows/outcome/on/value")).isEqualTo(false);
        assertThat(at(cmp1032, "/rows/outcome/on/status")).isEqualTo("CONDITIONAL");
        assertThat(at(cmp1032, "/rows/outcome/off/value")).isEqualTo(false);
        assertThat(at(cmp1032, "/rows/outcome/off/status")).isEqualTo("CONDITIONAL");
        assertThat(at(cmp1032, "/rows/impact_speed/on/status")).isEqualTo("NOT_APPLICABLE");
        assertThat(at(cmp1032, "/rows/impact_speed/off/status")).isEqualTo("NOT_APPLICABLE");
        assertThat(at(cmp1032, "/rows/brake_command/on/value")).isEqualTo(false);
        assertThat(at(cmp1032, "/rows/brake_command/on/status")).isEqualTo("CONDITIONAL");
        assertThat(com.vsos.backend.common.Json.asList(at(cmp1032, "/rows/brake_command/on/reason_codes"))).containsExactly("NO_RECORDED_AEB_COMMAND");
        assertThat(at(cmp1032, "/rows/brake_command/off/status")).isEqualTo("NOT_APPLICABLE");
        assertThat(at(cmp1032, "/rows/stopping_distance/on/status")).isEqualTo("NOT_APPLICABLE");
        assertThat(com.vsos.backend.common.Json.asList(at(cmp1032, "/rows/stopping_distance/on/reason_codes"))).containsExactly("NO_AEB_BRAKING_COMMAND");
        assertThat(at(cmp1032, "/rows/stopping_distance/off/status")).isEqualTo("NOT_APPLICABLE");
        assertThat(at(cmp1032, "/rows/distance_to_contact/on/status")).isEqualTo("NOT_APPLICABLE");
        assertThat(at(cmp1032, "/rows/distance_to_contact/off/status")).isEqualTo("NOT_APPLICABLE");

        // Case B: ON braked and stopped cleanly without collision (variant 1034: 2500 ON vs 2512 OFF).
        byte[] on1034 = collectionMember("vsos-collections-2026-11-24/vehicsim-variant-1034-collection.json", "2500");
        byte[] off1034 = collectionMember("vsos-collections-2026-11-24/vehicsim-variant-1034-collection.json", "2512");
        Row onRow1034 = identity(on1034), offRow1034 = identity(off1034);
        service.persistProducerResult(onRow1034, on1034);
        service.persistProducerResult(offRow1034, off1034);
        when(repo.run(4, 2500)).thenReturn(onRow1034);
        when(repo.run(4, 2512)).thenReturn(offRow1034);
        when(repo.oppositeModeCandidates(4, onRow1034, "OFF")).thenReturn(List.of(offRow1034));
        var exec1034 = adapter.analyze(4, 7, 2500, false, null);
        String rep1034 = service.list(Kind.REPORT, 4, exec1034.get("id").toString(), 20, 0).getFirst().get("id").toString();
        var cmp1034 = adapter.onOffComparison(4, rep1034);
        assertThat(cmp1034).containsEntry("status", "MATCHED").containsEntry("on_run_id", 2500L).containsEntry("off_run_id", 2512L);
        assertThat(at(cmp1034, "/rows/outcome/on/value")).isEqualTo(false);
        assertThat(at(cmp1034, "/rows/outcome/on/status")).isEqualTo("CONDITIONAL");
        assertThat(at(cmp1034, "/rows/brake_command/on/value")).isEqualTo(true);
        assertThat(at(cmp1034, "/rows/brake_command/on/status")).isEqualTo("OBSERVED");
        Map<String, Object> onDoc1034 = FailureAnalysisJson.object(on1034);
        double onsetT = ((Number) at(onDoc1034, "/outcome/metrics/brake_onset_t")).doubleValue();
        Double startX = null, expectedStop = null;
        for (Object f : (List<?>) at(onDoc1034, "/outcome/frames")) {
            double t = ((Number) at(f, "/t")).doubleValue(), v = ((Number) at(f, "/ego_v")).doubleValue(), x = ((Number) at(f, "/ego_x")).doubleValue();
            if (startX == null && Math.abs(t - onsetT) < 1e-8) startX = x;
            if (startX != null && v <= 0.1) { expectedStop = x - startX; break; }
        }
        assertThat(expectedStop).isNotNull();
        assertThat(at(cmp1034, "/rows/stopping_distance/on/status")).isEqualTo("DERIVED");
        assertThat(at(cmp1034, "/rows/stopping_distance/on/basis")).isEqualTo("CORE_FRAMES_BRAKE_ONSET_TO_STOP");
        assertThat(((Number) at(cmp1034, "/rows/stopping_distance/on/value")).doubleValue()).isCloseTo(expectedStop, within(1e-9));
        assertThat((List<?>) at(cmp1034, "/rows/stopping_distance/on/source_refs")).hasSize(2);
        assertThat(at(cmp1034, "/rows/stopping_distance/off/status")).isEqualTo("NOT_APPLICABLE");

        // Case C: ON braked without collision, but frames end while still moving — no extrapolation allowed.
        @SuppressWarnings("unchecked")
        Map<String, Object> movingDoc = FailureAnalysisJson.object(on1034);
        ((Map<String, Object>) movingDoc.get("source")).put("run_id", 2599L);
        ((Map<String, Object>) at(movingDoc, "/dataset/identity")).put("run_id", 2599L);
        List<?> allFrames = (List<?>) at(movingDoc, "/outcome/frames");
        List<Object> truncated = new ArrayList<>();
        for (Object f : allFrames) if (((Number) at(f, "/ego_v")).doubleValue() > 1.0) truncated.add(f);
        ((Map<String, Object>) movingDoc.get("outcome")).put("frames", truncated);
        byte[] movingBytes = FailureAnalysisJson.bytes(movingDoc);
        Row movingRow = identity(movingBytes);
        service.persistProducerResult(movingRow, movingBytes);
        when(repo.run(4, 2599)).thenReturn(movingRow);
        when(repo.oppositeModeCandidates(4, movingRow, "OFF")).thenReturn(List.of(offRow1034));
        var execMoving = adapter.analyze(4, 7, 2599, false, null);
        String repMoving = service.list(Kind.REPORT, 4, execMoving.get("id").toString(), 20, 0).getFirst().get("id").toString();
        var cmpMoving = adapter.onOffComparison(4, repMoving);
        assertThat(at(cmpMoving, "/rows/stopping_distance/on/value")).isNull();
        assertThat(at(cmpMoving, "/rows/stopping_distance/on/status")).isEqualTo("UNKNOWN");
        assertThat(com.vsos.backend.common.Json.asList(at(cmpMoving, "/rows/stopping_distance/on/reason_codes")))
                .containsExactly("OBSERVED_STOP_NOT_REACHED_IN_RECORDED_FRAMES");

        // Case D: conflicting collision flag keeps outcome and stopping_distance UNKNOWN (never promotes false).
        @SuppressWarnings("unchecked")
        Map<String, Object> conflictDoc = FailureAnalysisJson.object(on1034);
        ((Map<String, Object>) conflictDoc.get("source")).put("run_id", 2598L);
        ((Map<String, Object>) at(conflictDoc, "/dataset/identity")).put("run_id", 2598L);
        ((Map<String, Object>) at(conflictDoc, "/dataset/collisions")).put("flag_in_result", true);
        byte[] conflictBytes = FailureAnalysisJson.bytes(conflictDoc);
        Row conflictRow = identity(conflictBytes);
        service.persistProducerResult(conflictRow, conflictBytes);
        when(repo.run(4, 2598)).thenReturn(conflictRow);
        when(repo.oppositeModeCandidates(4, conflictRow, "OFF")).thenReturn(List.of(offRow1034));
        var execConflict = adapter.analyze(4, 7, 2598, false, null);
        String repConflict = service.list(Kind.REPORT, 4, execConflict.get("id").toString(), 20, 0).getFirst().get("id").toString();
        var cmpConflict = adapter.onOffComparison(4, repConflict);
        assertThat(at(cmpConflict, "/rows/outcome/on/value")).isNull();
        assertThat(at(cmpConflict, "/rows/outcome/on/status")).isEqualTo("UNKNOWN");
        assertThat(at(cmpConflict, "/rows/stopping_distance/on/value")).isNull();
        assertThat(at(cmpConflict, "/rows/stopping_distance/on/status")).isEqualTo("UNKNOWN");
    }
    @Test void playbackLinkPinsOriginalAttemptAndRefusesChangedProjectionOrForeignProject() throws Exception {
        var execution=adapter.analyze(4,7,2499,false,null);
        String report=service.list(Kind.REPORT,4,execution.get("id").toString(),20,0).getFirst().get("id").toString();
        Map<String,Object> producer=FailureAnalysisJson.object(raw);
        var playback=new LinkedHashMap<>(row.asMap());
        playback.put("simulator_type","CARLA");
        playback.put("telemetry_json",new String(FailureAnalysisJson.bytes(obj("frames",at(producer,"/outcome/frames"),
                "events",at(producer,"/outcome/events"))),java.nio.charset.StandardCharsets.UTF_8));
        when(repo.playbackRun(4,2499)).thenReturn(new Row(playback));
        var link=adapter.playbackLink(4,report);
        assertThat(link).containsEntry("report_id",report).containsEntry("execution_id",execution.get("id"))
                .containsEntry("identity_status","VERIFIED_CURRENT_PRODUCER")
                .containsEntry("producer_sha256",sha256(raw)).containsEntry("projection_status","VERIFIED_FRAMES_AND_EVENTS");
        var mappings=com.vsos.backend.common.Json.asList(link.get("event_frame_mapping"));
        assertThat(link).containsEntry("event_mapping_status","PARTIAL_EXACT_CORE_FRAMES");
        assertThat(mappings).anySatisfy(m -> {
            assertThat(at(m,"/event")).isEqualTo("aeb_decision");
            assertThat(((Number)at(m,"/frame_index")).intValue()).isEqualTo(235);
            assertThat(at(m,"/time_s")).isEqualTo(2.35);
            assertThat(at(m,"/status")).isEqualTo("VERIFIED_EXACT_CORE_SAMPLE");
        });
        assertThat(com.vsos.backend.common.Json.asList(link.get("reason_codes"))).contains("EVENT_CLOCK_OR_FRAME_LINK_UNVERIFIED");
        assertThatThrownBy(()->adapter.playbackLink(2,report)).hasMessage("RESOURCE_NOT_FOUND");

        var changed=new LinkedHashMap<>(playback);changed.put("attempt",row.lng("attempt")+1);
        when(repo.playbackRun(4,2499)).thenReturn(new Row(changed));
        assertThat(com.vsos.backend.common.Json.asList(adapter.playbackLink(4,report).get("reason_codes"))).contains("REPORT_PLAYBACK_ATTEMPT_MISMATCH");
        changed=new LinkedHashMap<>(playback);changed.put("scenario_version_id",999L);
        when(repo.playbackRun(4,2499)).thenReturn(new Row(changed));
        assertThat(com.vsos.backend.common.Json.asList(adapter.playbackLink(4,report).get("reason_codes"))).contains("REPORT_IDENTITY_MISMATCH:variant_id");
        changed=new LinkedHashMap<>(playback);changed.put("telemetry_json","{\"frames\":[],\"events\":[]}");
        when(repo.playbackRun(4,2499)).thenReturn(new Row(changed));
        assertThat(adapter.playbackLink(4,report)).containsEntry("projection_status","MISMATCH")
                .containsEntry("event_frame_mapping",List.of());
    }
    @Test void playbackLinkAcceptsDatabaseCollectionOnlyWhenMemberShaMatches() throws Exception {
        var execution=adapter.analyze(4,7,1033,true,null);
        String report=service.list(Kind.REPORT,4,execution.get("id").toString(),20,0).getFirst().get("id").toString();
        Map<String,Object> producer=FailureAnalysisJson.object(raw);
        var playback=new LinkedHashMap<>(row.asMap());
        playback.put("telemetry_json",new String(FailureAnalysisJson.bytes(obj("frames",at(producer,"/outcome/frames"),
                "events",at(producer,"/outcome/events"))),java.nio.charset.StandardCharsets.UTF_8));
        when(repo.playbackRun(4,2499)).thenReturn(new Row(playback));
        assertThat(adapter.playbackLink(4,report)).containsEntry("identity_status","VERIFIED_CURRENT_PRODUCER")
                .containsEntry("producer_sha256",sha256(raw)).containsEntry("projection_status","VERIFIED_FRAMES_AND_EVENTS");
    }
    @Test void playbackLinkReportsMissingOfficialSourceAndNeverReadsDisk() throws Exception {
        var execution=adapter.analyze(4,7,2499,false,null);
        String report=service.list(Kind.REPORT,4,execution.get("id").toString(),20,0).getFirst().get("id").toString();
        when(repo.playbackRun(4,2499)).thenReturn(row);
        String source=execution.get("source_id").toString();
        store.rows.remove(source);
        assertThat(com.vsos.backend.common.Json.asList(adapter.playbackLink(4,report).get("reason_codes"))).contains("DB_RESULT_NOT_PERSISTED");
        assertThat(Files.exists(runs.runDir(2499).resolve("result.json"))).isTrue();
    }
    @Test void playbackLinkRechecksAttemptAndProjectionBeforeReturningVerified() throws Exception {
        var execution=adapter.analyze(4,7,2499,false,null);
        String report=service.list(Kind.REPORT,4,execution.get("id").toString(),20,0).getFirst().get("id").toString();
        Map<String,Object> producer=FailureAnalysisJson.object(raw);
        var playback=new LinkedHashMap<>(row.asMap());
        playback.put("telemetry_json",new String(FailureAnalysisJson.bytes(obj("frames",at(producer,"/outcome/frames"),
                "events",at(producer,"/outcome/events"))),java.nio.charset.StandardCharsets.UTF_8));
        var changedAttempt=new LinkedHashMap<>(playback);changedAttempt.put("attempt",row.lng("attempt")+1);
        var changedTelemetry=new LinkedHashMap<>(playback);changedTelemetry.put("telemetry_json","{\"frames\":[],\"events\":[]}");
        for (Row changed : Arrays.asList(new Row(changedAttempt),new Row(changedTelemetry),null)) {
            when(repo.playbackRun(4,2499)).thenReturn(new Row(playback),changed);
            var link=adapter.playbackLink(4,report);
            assertThat(link).containsEntry("identity_status","UNVERIFIED").containsEntry("projection_status","UNVERIFIED")
                    .containsEntry("event_mapping_status","UNVERIFIED").containsEntry("event_frame_mapping",List.of());
            assertThat(com.vsos.backend.common.Json.asList(link.get("reason_codes"))).contains("PLAYBACK_CHANGED_RECHECK");
        }
    }
    @Test void playbackLinkDoesNotClaimMissingEventsWereVerified() throws Exception {
        Map<String,Object> producer=FailureAnalysisJson.object(raw);
        ((Map<String,Object>)producer.get("outcome")).remove("events");
        byte[] missingEvents=FailureAnalysisJson.bytes(producer);
        store.rows.clear();service.persistProducerResult(row,missingEvents);
        var execution=adapter.analyze(4,7,2499,false,null);
        String report=service.list(Kind.REPORT,4,execution.get("id").toString(),20,0).getFirst().get("id").toString();
        var playback=new LinkedHashMap<>(row.asMap());
        playback.put("telemetry_json",new String(FailureAnalysisJson.bytes(obj("frames",at(producer,"/outcome/frames"))),java.nio.charset.StandardCharsets.UTF_8));
        when(repo.playbackRun(4,2499)).thenReturn(new Row(playback));
        var link=adapter.playbackLink(4,report);
        assertThat(link).containsEntry("identity_status","VERIFIED_CURRENT_PRODUCER")
                .containsEntry("projection_status","VERIFIED_FRAMES_EVENTS_UNAVAILABLE");
        assertThat(com.vsos.backend.common.Json.asList(link.get("reason_codes"))).contains("PLAYBACK_EVENTS_UNAVAILABLE");
    }
    @Test void uploadedIdenticalBytesAreNotAnOfficialDatabaseReportSource() throws Exception {
        var upload=service.ingest(4,7,new java.io.ByteArrayInputStream(raw),raw.length,null);
        var execution=service.analyze(4,upload.get("id").toString(),null);
        String report=service.list(Kind.REPORT,4,execution.get("id").toString(),20,0).getFirst().get("id").toString();
        when(repo.playbackRun(4,2499)).thenReturn(row);
        var link=adapter.playbackLink(4,report);
        assertThat(link).containsEntry("identity_status","UNVERIFIED");
        assertThat(com.vsos.backend.common.Json.asList(link.get("reason_codes"))).contains("REPORT_PRODUCER_SOURCE_MISMATCH");
    }
    @Test void approvedContextStyleCollectionMembersAreBoundToOfficialSource() throws Exception {
        var execution=adapter.analyze(4,7,1033,true,null);
        byte[] collection=service.download(Kind.SOURCE,4,execution.get("source_id").toString());
        var producer=service.producerResult(row);
        var provenance=obj("origin","MODULE2_RESULT_DATABASE","selection_kind","COLLECTION","project_id",4,
                "members",obj("2499",obj("source_id",producer.id(),"source_sha256",sha256(raw),"attempt",row.lng("attempt"))));
        String source=service.ingestDatabase(4,7,collection,provenance).get("id").toString();
        var current=service.analyze(4,source,null);
        String report=service.list(Kind.REPORT,4,current.get("id").toString(),20,0).getFirst().get("id").toString();
        Map<String,Object> document=FailureAnalysisJson.object(raw);
        var playback=new LinkedHashMap<>(row.asMap());
        playback.put("telemetry_json",new String(FailureAnalysisJson.bytes(obj("frames",at(document,"/outcome/frames"),
                "events",at(document,"/outcome/events"))),java.nio.charset.StandardCharsets.UTF_8));
        when(repo.playbackRun(4,2499)).thenReturn(new Row(playback));
        assertThat(adapter.playbackLink(4,report)).containsEntry("identity_status","VERIFIED_CURRENT_PRODUCER");
    }
    @Test void noForeignProjectAndNoWritesToProducerRepository() {
        assertThatThrownBy(()->adapter.inspect(2,2499,false)).hasMessage("DB_SELECTION_NOT_FOUND");verify(repo,never()).artifacts(eq(2L),anyLong());
    }
    @Test void missingPersistedResultNeverFallsBackToExistingDiskFile()throws Exception {
        store.rows.clear();var detail=adapter.inspect(4,2499,false);
        assertThat(Files.exists(runs.runDir(2499).resolve("result.json"))).isTrue();
        assertThat(detail.get("can_analyze")).isEqualTo(false);assertThat(at(detail,"/members/0/issues/0/field")).isEqualTo("fa_json_sources");
        assertThatThrownBy(()->adapter.analyze(4,7,2499,false,null)).hasMessage("DB_RESULT_SOURCE_UNAVAILABLE_SEE_INSPECTION");
    }
    @Test void staleHashIsRejectedAndIdentityConflictHasExactField()throws Exception {
        assertThatThrownBy(()->adapter.analyze(4,7,2499,false,"0".repeat(64))).hasMessage("DB_SOURCE_CHANGED_REINSPECT");
        var bad=new LinkedHashMap<>(row.asMap());bad.put("random_seed",999L);when(repo.run(4,2499)).thenReturn(new Row(bad));
        var inspected=adapter.inspect(4,2499,false);assertThat(at(inspected,"/members/0/issues/0/field")).isEqualTo("/dataset/identity/seed");assertThat(inspected.get("can_analyze")).isEqualTo(false);
    }
    @Test void concurrentVehicleOrScenarioChangeRequiresReinspection() {
        for(String field:List.of("carla_vehicle_model_id","scenario_id","scenario_version_id","purpose")) {
            var changed=new LinkedHashMap<>(row.asMap());changed.put(field,"purpose".equals(field)?"EVALUATION":999L);
            when(repo.run(4,2499)).thenReturn(row,new Row(changed));
            assertThatThrownBy(()->adapter.inspect(4,2499,false)).hasMessage("DB_SELECTION_CHANGED_REINSPECT");
        }
    }
    @Test void unsafeOrAmbiguousDiskReferencesCannotReplaceTheOfficialDatabaseResult()throws Exception {
        when(repo.artifacts(4,2499)).thenReturn(List.of(new Row(Map.of("id",1L,"storage_url",root.resolve("other.json").toString()))));
        Files.writeString(runs.runDir(2499).resolve("result.json"),"invalid changed disk file");
        assertThat(adapter.inspect(4,2499,false)).containsEntry("can_analyze",true).containsEntry("source_sha256",sha256(raw));
        when(repo.artifacts(4,2499)).thenReturn(List.of(new Row(Map.of("id",1L)),new Row(Map.of("id",2L))));
        assertThat(adapter.inspect(4,2499,false)).containsEntry("can_analyze",true);
        verify(repo,never()).artifacts(anyLong(),anyLong());
    }
    @Test void missingDatasetIsNeverReconstructed()throws Exception {
        var old=FailureAnalysisJson.object(raw);old.remove("dataset");store.rows.clear();service.persistProducerResult(row,FailureAnalysisJson.bytes(old));
        assertThat(at(adapter.inspect(4,2499,false),"/members/0/issues/0/reason_code")).isEqualTo("DATASET_REQUIRED");verify(runs,never()).bundleForRun(any());
    }
    @Test void collectionBudgetRejectsWholeSelectionInsteadOfDroppingRepetitions() {
        when(repo.members(4,1033)).thenReturn(Collections.nCopies(17,row));
        assertThatThrownBy(()->adapter.inspect(4,1033,true)).hasMessage("DB_COLLECTION_MEMBER_LIMIT_NO_TRUNCATION");
    }
    @Test void databaseCollectionOverOneMiBPreservesEveryOriginalAndUploadLimit()throws Exception {
        var members = new ArrayList<Row>();
        var documents = new ArrayList<byte[]>();
        for (long runId = 2499; runId < 2503; runId++) {
            var doc = FailureAnalysisJson.object(raw);
            ((Map<String,Object>)doc.get("source")).put("run_id",runId);
            ((Map<String,Object>)at(doc,"/dataset/identity")).put("run_id",runId);
            byte[] bytes = FailureAnalysisJson.bytes(doc);
            Path file = runs.runDir(runId).resolve("result.json");
            Files.createDirectories(file.getParent());
            Files.write(file,bytes);
            service.persistProducerResult(identity(bytes),bytes);
            members.add(identity(bytes));
            documents.add(bytes);
        }
        when(repo.members(4,1033)).thenReturn(members);
        var inspection = adapter.inspect(4,1033,true);
        assertThat(inspection.get("can_analyze")).isEqualTo(true);
        var execution = adapter.analyze(4,7,1033,true,inspection.get("source_sha256").toString());
        assertThat(execution).containsEntry("expected",4L).containsEntry("analyzed",4L);
        byte[] saved = service.download(Kind.SOURCE,4,execution.get("source_id").toString());
        assertThat(saved.length).isGreaterThan(FailureAnalysisJson.SOURCE_BYTES)
                .isLessThanOrEqualTo(FailureAnalysisJson.DB_COLLECTION_BYTES);
        String text = new String(saved,java.nio.charset.StandardCharsets.UTF_8);
        for (byte[] bytes : documents) assertThat(text).contains(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
        assertThat(service.metadata(Kind.HANDOFF,4,execution.get("handoff_id").toString())).containsEntry("dispatch_allowed",false);
        assertThatThrownBy(()->service.ingest(4,7,new java.io.ByteArrayInputStream(saved),saved.length,null))
                .hasMessage("SOURCE_BYTES_EXCEEDED");
    }
    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="fa.real.collection",matches="true")
    void realCarlaCollectionCanBeAnalyzedWithoutDroppingMembers()throws Exception {
        String[] paths=System.getProperty("fa.real.paths","").split(",");
        assertThat(paths).hasSize(4);
        var members=new ArrayList<Row>();
        var originals=new ArrayList<byte[]>();
        long project=0,variant=0,scenario=0;
        for(String path:paths) {
            byte[] bytes=Files.readAllBytes(Path.of(path));
            var doc=FailureAnalysisJson.object(bytes);
            long runId=((Number)at(doc,"/dataset/identity/run_id")).longValue();
            long currentProject=((Number)at(doc,"/dataset/identity/project_id")).longValue();
            long currentVariant=((Number)at(doc,"/dataset/identity/scenario_version_id")).longValue();
            long currentScenario=((Number)at(doc,"/dataset/identity/scenario_id")).longValue();
            if(members.isEmpty()) {project=currentProject;variant=currentVariant;scenario=currentScenario;}
            assertThat(currentProject).isEqualTo(project);
            assertThat(currentVariant).isEqualTo(variant);
            assertThat(currentScenario).isEqualTo(scenario);
            Path file=runs.runDir(runId).resolve("result.json");
            Files.createDirectories(file.getParent());Files.write(file,bytes);
            originals.add(bytes);members.add(identity(bytes));
            service.persistProducerResult(identity(bytes),bytes);
        }
        when(repo.variant(project,variant)).thenReturn(new Row(Map.of("id",variant,"scenario_id",scenario,"version_no",1L)));
        when(repo.members(project,variant)).thenReturn(members);
        var inspection=adapter.inspect(project,variant,true);
        assertThat(inspection.get("can_analyze")).isEqualTo(true);
        var execution=adapter.analyze(project,7,variant,true,inspection.get("source_sha256").toString());
        assertThat(execution).containsEntry("expected",4L).containsEntry("analyzed",4L);
        byte[] saved=service.download(Kind.SOURCE,project,execution.get("source_id").toString());
        assertThat(saved.length).isGreaterThan(FailureAnalysisJson.SOURCE_BYTES).isLessThanOrEqualTo(FailureAnalysisJson.DB_COLLECTION_BYTES);
        String text=new String(saved,java.nio.charset.StandardCharsets.UTF_8);
        for(byte[] bytes:originals) assertThat(text).contains(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
        assertThat(service.metadata(Kind.HANDOFF,project,execution.get("handoff_id").toString())).containsEntry("dispatch_allowed",false);
    }
    @Test void databaseCollectionOverTwoMiBIsRejectedWithoutTruncation() {
        when(repo.members(4,1033)).thenReturn(Collections.nCopies(8,row));
        assertThatThrownBy(()->adapter.inspect(4,1033,true)).hasMessage("DB_COLLECTION_BYTE_LIMIT_NO_TRUNCATION");
    }
    @Test void collectionWrappingKeepsRawDocumentLexicalBytesAndDigest()throws Exception {
        byte[] original=("\n  "+new String(raw,java.nio.charset.StandardCharsets.UTF_8)+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);store.rows.clear();service.persistProducerResult(row,original);
        var e=adapter.analyze(4,7,1033,true,null);assertThat(e.get("analyzed")).isEqualTo(1L);
        assertThat(new String(service.download(Kind.SOURCE,4,e.get("source_id").toString()),java.nio.charset.StandardCharsets.UTF_8)).contains(new String(original,java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test void persistedResultSurvivesDiskRemovalButNeverFallsBackToAnotherAttempt()throws Exception {
        Files.delete(runs.runDir(2499).resolve("result.json"));
        assertThat(adapter.analyze(4,7,2499,false,sha256(raw))).containsEntry("analyzed",1L);
        var retry=new LinkedHashMap<>(row.asMap());retry.put("attempt",row.lng("attempt")+1);
        when(repo.run(4,2499)).thenReturn(new Row(retry));
        assertThat(adapter.inspect(4,2499,false)).containsEntry("can_analyze",false);
        assertThatThrownBy(()->adapter.analyze(4,7,2499,false,null)).hasMessage("DB_RESULT_SOURCE_UNAVAILABLE_SEE_INSPECTION");
    }

    @Test void producerAttemptIsIdempotentAndRejectsConflictingBytes()throws Exception {
        var first=service.persistProducerResult(row,raw);
        assertThat(service.persistProducerResult(row,raw).get("id")).isEqualTo(first.get("id"));
        assertThatThrownBy(()->service.persistProducerResult(row,(new String(raw,java.nio.charset.StandardCharsets.UTF_8)+" ").getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .hasMessage("DB_PRODUCER_RESULT_REVISION_CONFLICT");
        assertThat(service.producerResult(row).body()).isEqualTo(raw);
    }
    @Test void runPersistenceAvoidsInteractivePeerLookupButKeepsRevisionProtection() throws Exception {
        var isolated = spy(new FailureAnalysisMemoryStore());
        var producer = new FailureAnalysisService(isolated);
        producer.persistProducerResultForRun(row, raw);
        producer.persistProducerResultForRun(row, raw);
        verify(isolated, never()).identityPeers(anyLong(), anyString());
        verify(isolated, never()).identityPeersWithDifferentBytes(anyLong(), anyString(), anyString());
        assertThat(producer.producerResult(row).body()).isEqualTo(raw);
        assertThatThrownBy(() -> producer.persistProducerResultForRun(row, (new String(raw, java.nio.charset.StandardCharsets.UTF_8) + " ").getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .hasMessage("DB_PRODUCER_RESULT_REVISION_CONFLICT");
        assertThat(producer.persistProducerResult(row, raw)).containsKey("identity_disagreement");
    }
}
