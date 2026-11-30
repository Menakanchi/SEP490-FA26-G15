package com.vsos.backend.service.analysis;

import com.vsos.backend.repository.analysis.FailureAnalysisDatabaseRepository;
import com.vsos.backend.repository.analysis.FailureAnalysisStore.Kind;
import com.vsos.backend.common.Json;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.exception.analysis.FailureAnalysisException;
import com.vsos.core.common.MiniJson;
import com.vsos.core.failureanalysis.*;
import org.springframework.stereotype.Service;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Semaphore;
import static com.vsos.core.failureanalysis.Evidence.*;
import static com.vsos.backend.common.analysis.FailureAnalysisJson.*;

/** Read existing Module 2 storage only. Database ownership is not baseline/calibration authority. */
@Service
public class FailureAnalysisDatabaseAdapter {
    private static final byte[] RUNS_FIELD = ",\"runs\":[".getBytes(StandardCharsets.UTF_8);
    private static final byte[] ENVELOPE_END = "]}".getBytes(StandardCharsets.UTF_8);
    private static final List<String> MEMBER_FIELDS = List.of("aeb_mode", "aeb_version_id", "carla_vehicle_model_id", "repetition", "attempt", "purpose");
    private static final List<String> IDENTITY_FIELDS = List.of("run_id", "project_id", "scenario_id", "scenario_version_id", "variant_id",
            "aeb_version_id", "carla_vehicle_model_id", "seed", "aeb_mode", "repetition", "attempt", "purpose", "simulator");
    /** Ego speed at or below this counts as stopped in recorded core frames (m/s), matching PredictionComparison. */
    private static final double STOPPED_MPS = 0.1;
    private static final Set<String> RESULT_BLOCKING_ISSUES = Set.of("TIMESTAMP_INVALID", "TIMESTAMP_NON_MONOTONIC",
            "TIMESTAMP_DUPLICATE", "FRAME_ID_INVALID", "FRAME_ID_NON_MONOTONIC", "ACTOR_ID_INVALID",
            "DUPLICATE_FRAME_DISAGREEMENT", "CLOCK_MISMATCH", "INCONSISTENT_IDENTITY", "RESULT_SCHEMA_UNSUPPORTED",
            "HASH_MISMATCH", "SIZE_MISMATCH", "SCHEMA_PARSE_ERROR", "BOOLEAN_TYPE_INVALID",
            "JSON_COLLISION_FLAG_COPY_DISAGREEMENT");

    private final FailureAnalysisDatabaseRepository db;
    private final FailureAnalysisService analysis;
    private final Semaphore readers = new Semaphore(2);

    public FailureAnalysisDatabaseAdapter(FailureAnalysisDatabaseRepository db, FailureAnalysisService analysis) {
        this.db = db;
        this.analysis = analysis;
    }

    private record Document(byte[] bytes, Map<String, Object> json, Map<String, Object> provenance, List<Map<String, Object>> issues) {
    }

    private record Snapshot(byte[] bytes, Map<String, Object> provenance, List<Map<String, Object>> members, String sourceId) {
    }

    private void acquire() {
        if (!readers.tryAcquire()) {
            throw new FailureAnalysisException(429, "FA_DATABASE_SOURCE_CAPACITY_REACHED");
        }
    }

    private static void paging(int limit, int offset) {
        if (limit < 1 || limit > 20 || offset < 0 || offset > 10000) {
            throw new FailureAnalysisException(400, "PAGINATION_INVALID");
        }
    }

    public Map<String, Object> list(long project, boolean collection, int limit, int offset) {
        paging(limit, offset);
        var rows = collection ? db.collections(project, limit, offset) : db.runs(project, limit, offset);
        var items = rows.stream().map(r -> {
            var m = new LinkedHashMap<>(r.asMap());
            m.remove("storage_url");
            return m;
        }).toList();
        return obj("schema_version", "vehicsim.fa-db-input/v1", "selection_kind", collection ? "COLLECTION" : "RUN", "project_id", project,
                "items", items, "limit", limit, "offset", offset);
    }

    public Map<String, Object> inspect(long project, long id, boolean collection) throws IOException {
        acquire();
        try {
            Snapshot s = snapshot(project, id, collection);
            Map<String, Object> manifest = null;
            if (s.bytes() != null) {
                manifest = new RestJsonAnalysis().parse(s.bytes(), policy(RESOURCE_BYTES)).manifest();
            }
            return obj("schema_version", "vehicsim.fa-db-input/v1", "selection_kind", collection ? "COLLECTION" : "RUN",
                    "selection_id", id, "project_id", project,
                    "can_analyze", s.bytes() != null, "source_sha256", s.bytes() == null ? null : sha256(s.bytes()),
                    "availability", manifest == null ? "BLOCKED" : manifest.get("status"), "members", s.members(), "input_manifest", manifest,
                    "database_provenance", s.provenance(), "freshness", "OBSERVED_SELECTION_NOT_AUTHORIZED_FROZEN_COHORT");
        } finally {
            readers.release();
        }
    }

    /**
     * Link the immutable report to the currently committed playback projection. This is
     * an assessment, not a new source of data or a clock-alignment assertion.
     */
    public Map<String, Object> playbackLink(long project, String reportId) throws IOException {
        Map<String,Object> report = analysis.metadata(Kind.REPORT, project, reportId);
        Map<String,Object> identity = Json.asMap(report.get("run_identity"));
        Object declaredRun = at(identity, "/run_id/value");
        Object declaredAttempt = at(identity, "/attempt/value");
        Map<String,Object> result = new LinkedHashMap<>(obj("schema_version", "vehicsim.fa-playback-link/v1",
                "project_id", project, "report_id", reportId, "execution_id", report.get("execution_id"),
                "report_source_id", report.get("source_id"), "report_source_sha256", report.get("source_sha256"),
                "run_id", declaredRun, "report_attempt", declaredAttempt, "playback_attempt", null,
                "telemetry_source", "simulation_runs.telemetry_json", "producer_source_id", null,
                "producer_sha256", null, "source_revision", null, "source_revision_status", "UNKNOWN",
                "identity_status", "UNVERIFIED", "projection_status", "UNVERIFIED", "event_frame_mapping", List.of(),
                "event_mapping_status", "UNVERIFIED", "assessment_scope", "SNAPSHOT_RECHECK_BEFORE_USE",
                "reason_codes", new ArrayList<String>()));
        @SuppressWarnings("unchecked") List<String> reasons = (List<String>) result.get("reason_codes");
        if (declaredRun == null || declaredAttempt == null || !declaredRun.toString().matches("[1-9][0-9]*")) {
            reasons.add("REPORT_IDENTITY_MISSING");
            return finishPlaybackLink(result, reasons);
        }
        long runId;
        try { runId = Long.parseLong(declaredRun.toString()); }
        catch (NumberFormatException e) { reasons.add("REPORT_IDENTITY_INVALID"); return finishPlaybackLink(result, reasons); }
        Row run = db.playbackRun(project, runId);
        if (run == null) { reasons.add("PLAYBACK_RUN_UNAVAILABLE"); return finishPlaybackLink(result, reasons); }
        result.put("run_id", runId);
        result.put("playback_attempt", run.get("attempt"));
        result.put("simulator_type", run.get("simulator_type"));
        result.put("simulator_version", run.get("simulator_version"));
        result.put("scenario_id", run.get("scenario_id"));
        result.put("scenario_family", run.get("scenario_family"));
        result.put("variant_id", run.get("scenario_version_id"));
        result.put("seed", run.get("random_seed"));
        result.put("repetition", run.get("repetition"));
        result.put("aeb_mode", run.get("aeb_mode"));
        if (!Objects.equals(Objects.toString(declaredAttempt), Objects.toString(run.get("attempt")))) {
            reasons.add("REPORT_PLAYBACK_ATTEMPT_MISMATCH");
            return finishPlaybackLink(result, reasons);
        }
        for (String field : List.of("project_id", "run_id", "scenario_id", "variant_id", "aeb_version_id",
                "carla_vehicle_model_id", "seed", "aeb_mode", "repetition", "attempt", "purpose")) {
            Object expected = identity(run, field);
            Object observed = at(identity, "/" + field + "/value");
            if (expected == null || observed == null || !Objects.equals(expected.toString(), observed.toString())) {
                reasons.add(observed == null || expected == null ? "REPORT_IDENTITY_MISSING:" + field : "REPORT_IDENTITY_MISMATCH:" + field);
            }
        }
        if (!reasons.isEmpty()) return finishPlaybackLink(result, reasons);
        Document doc = read(project, run);
        if (doc.bytes() == null) {
            reasons.add(doc.issues().isEmpty() ? "DB_RESULT_NOT_PERSISTED" : Objects.toString(doc.issues().getFirst().get("reason_code")));
            return finishPlaybackLink(result, reasons);
        }
        String producerSha = sha256(doc.bytes());
        result.put("producer_source_id", doc.provenance().get("source_id"));
        result.put("producer_sha256", producerSha);
        Object revision = at(doc.json(), "/dataset/provenance/git_commit");
        result.put("source_revision", revision);
        result.put("source_revision_status", revision == null || revision.toString().isBlank() ? "UNKNOWN" : "PRODUCER_DECLARED");
        Map<String,Object> reportBody = object(analysis.download(Kind.REPORT, project, reportId));
        Object reportRevision = at(reportBody, "/input/source_commit/value");
        if (revision != null && reportRevision != null && !Objects.equals(revision.toString(), reportRevision.toString())) {
            reasons.add("SOURCE_REVISION_MISMATCH"); return finishPlaybackLink(result, reasons);
        }
        if (!reportSourceMatches(project, report, runId, run.lng("attempt"), producerSha,
                Objects.toString(doc.provenance().get("source_id"), null))) {
            reasons.add("REPORT_PRODUCER_SOURCE_MISMATCH"); return finishPlaybackLink(result, reasons);
        }
        result.put("identity_status", "VERIFIED_CURRENT_PRODUCER");
        if (revision == null || reportRevision == null) reasons.add("SOURCE_REVISION_UNAVAILABLE");
        Map<String,Object> telemetry = run.json("telemetry_json");
        Object frames = at(doc.json(), "/outcome/frames");
        if (!(frames instanceof List<?> list) || list.isEmpty() || !(telemetry.get("frames") instanceof List<?>)) {
            reasons.add("PLAYBACK_FRAMES_UNAVAILABLE");
        } else if (!AnalysisService.sameValue(frames, telemetry.get("frames"))
                || !AnalysisService.sameValue(at(doc.json(), "/outcome/events"), telemetry.get("events"))) {
            result.put("projection_status", "MISMATCH"); reasons.add("PLAYBACK_PROJECTION_MISMATCH");
        } else {
            Object producerEvents = at(doc.json(), "/outcome/events");
            if (producerEvents instanceof List<?>) result.put("projection_status", "VERIFIED_FRAMES_AND_EVENTS");
            else if (producerEvents == null) {
                result.put("projection_status", "VERIFIED_FRAMES_EVENTS_UNAVAILABLE");
                reasons.add("PLAYBACK_EVENTS_UNAVAILABLE");
            } else {
                result.put("projection_status", "VERIFIED_FRAMES_EVENTS_INVALID");
                reasons.add("PLAYBACK_EVENTS_INVALID");
            }
            List<Object> mapping = exactCoreFrameMappings(reportBody, doc.json(), list, run.str("aeb_mode"));
            result.put("event_frame_mapping", mapping);
            if (!mapping.isEmpty()) result.put("event_mapping_status", "PARTIAL_EXACT_CORE_FRAMES");
        }
        // A matching trace establishes source identity, not that every core, recorder and
        // collision event shares its timebase. No nearest-frame guesses are made here.
        reasons.add("EVENT_CLOCK_OR_FRAME_LINK_UNVERIFIED");
        // A completed run can be retried or its projection can change while source and
        // report are read. Refuse a verified link if the row no longer matches this view.
        Row current = db.playbackRun(project, runId);
        if (current == null || !signature(List.of(run)).equals(signature(List.of(current)))
                || !Objects.equals(run.get("simulator_type"), current.get("simulator_type"))
                || !AnalysisService.sameValue(telemetry, current.json("telemetry_json"))) {
            result.put("identity_status", "UNVERIFIED"); result.put("projection_status", "UNVERIFIED");
            result.put("event_mapping_status", "UNVERIFIED"); result.put("event_frame_mapping", List.of());
            reasons.add("PLAYBACK_CHANGED_RECHECK");
        }
        return finishPlaybackLink(result, reasons);
    }

    private static List<Object> exactCoreFrameMappings(Map<String,Object> report, Map<String,Object> producer,
                                                        List<?> frames, String aebMode) {
        // A duplicate, negative or non-monotonic core timestamp makes even an exact
        // numeric match ambiguous. Recorder timestamps never enter this mapping.
        double previous = -1;
        for (Object frame : frames) {
            Object raw = at(frame, "/t");
            if (!(raw instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() < 0 || n.doubleValue() <= previous)
                return List.of();
            previous = n.doubleValue();
        }
        List<Object> mappings = new ArrayList<>();
        for (String[] event : List.of(new String[]{"detection","first_detection_t"},
                new String[]{"aeb_decision","aeb_decision_t"}, new String[]{"shadow_decision","aeb_decision_t"},
                new String[]{"command","brake_onset_t"})) {
            if ((event[0].equals("aeb_decision") || event[0].equals("command")) && !"ON".equals(aebMode)) continue;
            if (event[0].equals("shadow_decision") && !"OFF".equals(aebMode)) continue;
            String path = "/report/aeb_timeline/event_evidence/" + event[0];
            Object value = at(report,path + "/value");
            if (!"OBSERVED".equals(at(report,path + "/status")) || !"core".equals(at(report,path + "/clock_id"))
                    || !(value instanceof Number) || !AnalysisService.sameValue(value,at(producer,"/outcome/metrics/"+event[1]))) continue;
            boolean eventRef = false, frameRef = false;
            for (Object ref : Json.asList(at(report,path + "/source_refs"))) {
                String locator = Objects.toString(at(ref,"/locator"),"");
                eventRef |= locator.endsWith("/outcome/metrics/"+event[1]);
                frameRef |= locator.endsWith("/outcome/frames");
            }
            if (!eventRef || !frameRef) continue;
            for (int i=0; i<frames.size(); i++) if (AnalysisService.sameValue(value,at(frames.get(i),"/t"))) {
                mappings.add(obj("event",event[0],"report_pointer",path,"frame_index",i,"time_s",value,
                        "offset_s",0,"status","VERIFIED_EXACT_CORE_SAMPLE","clock_id","core",
                        "scope","OUTCOME_CORE_ONLY_NOT_RECORDER_OR_PHYSICAL_ONSET"));
                break;
            }
        }
        return mappings;
    }

    private static Map<String,Object> finishPlaybackLink(Map<String,Object> result, List<String> reasons) {
        List<Object> details = new ArrayList<>();
        for (String code : reasons) {
            String explanation = switch (code.split(":", 2)[0]) {
                case "REPORT_IDENTITY_MISSING", "REPORT_IDENTITY_INVALID" -> "Báo cáo thiếu định danh cần thiết để xác định đúng lượt chạy.";
                case "REPORT_IDENTITY_MISMATCH" -> "Định danh trong báo cáo khác lượt phát lại hiện tại; không thể ghép hai dữ liệu.";
                case "PLAYBACK_RUN_UNAVAILABLE" -> "Không tìm thấy lượt phát lại đã hoàn tất trong dự án hiện tại.";
                case "REPORT_PLAYBACK_ATTEMPT_MISMATCH" -> "Báo cáo và lượt phát lại thuộc hai lần thử khác nhau; không thể ghép hai dữ liệu.";
                case "DB_RESULT_NOT_PERSISTED" -> "Không tìm thấy kết quả gốc của lần thử hiện tại trong cơ sở dữ liệu.";
                case "SOURCE_REVISION_MISMATCH" -> "Phiên bản mã nguồn ghi trong báo cáo khác phiên bản của kết quả gốc.";
                case "SOURCE_REVISION_UNAVAILABLE" -> "Kết quả chưa cung cấp đầy đủ phiên bản mã nguồn để kiểm tra.";
                case "REPORT_PRODUCER_SOURCE_MISMATCH" -> "Không xác minh được báo cáo dùng đúng nội dung kết quả gốc đã lưu.";
                case "PLAYBACK_FRAMES_UNAVAILABLE" -> "Thiếu khung hình cần thiết để đối chiếu báo cáo với phát lại.";
                case "PLAYBACK_EVENTS_UNAVAILABLE" -> "Hai nguồn không có danh sách sự kiện; chỉ kiểm được các khung hình.";
                case "PLAYBACK_EVENTS_INVALID" -> "Danh sách sự kiện không hợp lệ; chỉ kiểm được các khung hình.";
                case "PLAYBACK_PROJECTION_MISMATCH" -> "Khung hình hoặc sự kiện phát lại khác kết quả gốc; không thể ghép dữ liệu.";
                case "PLAYBACK_CHANGED_RECHECK" -> "Lượt chạy hoặc dữ liệu phát lại đã đổi trong khi kiểm tra; cần kiểm tra lại trước khi liên kết.";
                case "EVENT_CLOCK_OR_FRAME_LINK_UNVERIFIED" -> "Chưa xác minh được đồng hồ và khung hình của từng sự kiện; chưa thể nhảy chính xác tới sự kiện.";
                default -> "Không xác minh được kết quả gốc của lượt chạy; kiểm tra mã lý do và dữ liệu nguồn.";
            };
            details.add(obj("code", code, "explanation_vi", explanation,
                    "affected", "REPORT_PLAYBACK_LINK", "other_results_remain_available", true));
        }
        result.put("reason_details", details);
        return result;
    }

    private boolean reportSourceMatches(long project, Map<String,Object> report, long runId, long attempt,
                                        String sha, String producerSourceId) {
        Object sourceId = report.get("source_id");
        if (!(sourceId instanceof String id)) return false;
        Map<String,Object> source = analysis.metadata(Kind.SOURCE, project, id);
        if (!"MODULE2_RESULT_DATABASE".equals(at(source, "/database_input/origin"))
                || !Objects.equals(Long.toString(project), Objects.toString(at(source, "/database_input/project_id")))) return false;
        Object kind = at(source, "/database_input/selection_kind");
        if ("RUN".equals(kind)) {
            return Objects.equals(sha, report.get("source_sha256")) && Objects.equals(sha, source.get("source_sha256"))
                    && Objects.equals(Long.toString(runId), Objects.toString(at(source, "/database_input/run_id")))
                    && Objects.equals(Long.toString(attempt), Objects.toString(at(source, "/database_input/attempt")));
        }
        if (!"COLLECTION".equals(kind) || (!Objects.equals(source.get("source_sha256"), report.get("source_sha256"))
                && !Objects.equals(sha, report.get("source_sha256")))) return false;
        Object members = at(source, "/database_input/members");
        if (members instanceof List<?> list) {
            for (Object member : list) {
                if (Objects.equals(Long.toString(runId), Objects.toString(at(member, "/run_id")))
                        && memberMatches(member, attempt, sha, producerSourceId)) return true;
            }
        } else if (members instanceof Map<?,?> map) {
            // Approved context stores the same provenance by run ID rather than as a list.
            return memberMatches(map.get(Long.toString(runId)), attempt, sha, producerSourceId);
        }
        return false;
    }

    private static boolean memberMatches(Object member, long attempt, String sha, String producerSourceId) {
        Object memberSha = at(member, "/source_sha256");
        if (memberSha == null) memberSha = at(member, "/byte_sha256");
        return producerSourceId != null && Objects.equals(producerSourceId, at(member, "/source_id"))
                && Objects.equals(Long.toString(attempt), Objects.toString(at(member, "/attempt")))
                && Objects.equals(sha, memberSha);
    }

    /** Compare only an unambiguous, currently persisted ON/OFF pair. This does not modify
     * the signed report, create an execution, or treat matching declarations as causality. */
    public Map<String,Object> onOffComparison(long project, String reportId) throws IOException {
        Map<String,Object> report = analysis.metadata(Kind.REPORT, project, reportId);
        Object rawId = at(report, "/run_identity/run_id/value");
        if (rawId == null || !rawId.toString().matches("[1-9][0-9]*")) return pairUnavailable(project, reportId, rawId, "REPORT_IDENTITY_MISSING");
        long id;
        try { id = Long.parseLong(rawId.toString()); }
        catch (NumberFormatException e) { return pairUnavailable(project, reportId, rawId, "REPORT_IDENTITY_INVALID"); }
        acquire();
        try {
            Row current = db.run(project, id);
            if (current == null) return pairUnavailable(project, reportId, rawId, "CURRENT_RUN_UNAVAILABLE");
            for (String f : List.of("project_id", "run_id", "scenario_id", "variant_id", "aeb_version_id",
                    "carla_vehicle_model_id", "seed", "aeb_mode", "repetition", "attempt", "purpose")) {
                Object expected = identity(current, f), actual = at(report, "/run_identity/" + f + "/value");
                if (expected == null || actual == null || !expected.toString().equals(actual.toString()))
                    return pairUnavailable(project, reportId, rawId, "REPORT_IDENTITY_CHANGED");
            }
            String mode = current.str("aeb_mode");
            if (!"ON".equals(mode) && !"OFF".equals(mode)) return pairUnavailable(project, reportId, rawId, "MODE_UNKNOWN");
            Document selected = read(project, current);
            if (selected.bytes() == null || !reportSourceMatches(project, report, id, current.lng("attempt"),
                    sha256(selected.bytes()), Objects.toString(selected.provenance().get("source_id"), null)))
                return pairUnavailable(project, reportId, rawId, "REPORT_PRODUCER_SOURCE_MISMATCH");
            RestJsonAnalysis parser = new RestJsonAnalysis();
            var source = parser.parseProducer(selected.bytes(), policy(RESOURCE_BYTES), sha256(selected.bytes()));
            if (source.runs().size() != 1 || !source.complete()) return pairUnavailable(project, reportId, rawId, "SOURCE_INVALID");
            Run selectedRun = source.runs().getFirst();
            String opposite = "ON".equals(mode) ? "OFF" : "ON";
            List<Row> candidates = db.oppositeModeCandidates(project, current, opposite);
            if (candidates.size() > 16) return pairUnavailable(project, reportId, rawId, "TOO_MANY_CANDIDATES");
            Row matchedRow = null; Run matchedRun = null; Map<String,Object> matchedComparison = null; String matchedSha = null;
            var impact = new ImpactAnalyzer();
            for (Row candidate : candidates) {
                if (!opposite.equals(candidate.str("aeb_mode")) || candidate.lng("id") == id) continue;
                boolean same = true;
                for (String field : List.of("project_id", "scenario_id", "variant_id", "aeb_version_id",
                        "carla_vehicle_model_id", "seed", "repetition", "simulator", "purpose")) {
                    Object a = identity(current, field), b = identity(candidate, field);
                    if (a == null || b == null || !a.toString().equals(b.toString())) { same = false; break; }
                }
                if (!same) continue;
                Document other = read(project, candidate);
                if (other.bytes() == null) return pairUnavailable(project, reportId, rawId, "CANDIDATE_SOURCE_UNAVAILABLE");
                RestJsonAnalysis.Parsed parsed;
                try { parsed = parser.parseProducer(other.bytes(), policy(RESOURCE_BYTES), sha256(other.bytes())); }
                catch (InputRejectedException e) { return pairUnavailable(project, reportId, rawId, "CANDIDATE_SOURCE_INVALID"); }
                if (!parsed.complete() || parsed.runs().size() != 1) return pairUnavailable(project, reportId, rawId, "CANDIDATE_SOURCE_INVALID");
                Run r = parsed.runs().getFirst();
                Run on = "ON".equals(mode) ? selectedRun : r, off = "OFF".equals(mode) ? selectedRun : r;
                var comparison = impact.compare(on, off, impact.extract(on, new EvidenceValidator().validate(on)),
                        impact.extract(off, new EvidenceValidator().validate(off)));
                if (!List.of("MATCHED_DECLARED_CONTEXT", "MATCHED_RECORDED_CONTEXT").contains(comparison.get("pairing_status"))) continue;
                if (matchedRow != null) return pairUnavailable(project, reportId, rawId, "AMBIGUOUS_PAIR");
                matchedRow = candidate; matchedRun = r; matchedComparison = comparison; matchedSha = sha256(other.bytes());
            }
            if (matchedRow == null && candidates.isEmpty()) {
                // Lượt đối chứng cùng cấu hình nhưng khác lần lặp (vd. run tạo trước bản sửa 83ccd6c8): nói rõ để người dùng chạy lại họ.
                List<Map<String,Object>> others = db.oppositeModeOtherRepetitions(project, current, opposite).stream()
                        .map(r -> obj("run_id", r.lng("id"), "repetition", r.lng("repetition"))).toList();
                if (!others.isEmpty()) {
                    Map<String,Object> result = new LinkedHashMap<>(pairUnavailable(project, reportId, rawId, "REPETITION_MISMATCH"));
                    result.put("selected_repetition", current.lng("repetition"));
                    result.put("opposite_mode", opposite);
                    result.put("other_repetitions", others);
                    return result;
                }
            }
            if (matchedRow == null) return pairUnavailable(project, reportId, rawId, "NO_COMPATIBLE_PAIR");
            Row now = db.run(project, id), otherNow = db.run(project, matchedRow.lng("id"));
            if (now == null || otherNow == null || !signature(List.of(current, matchedRow)).equals(signature(List.of(now, otherNow)))
                    || !signature(candidates).equals(signature(db.oppositeModeCandidates(project, now, opposite))))
                return pairUnavailable(project, reportId, rawId, "PAIR_CHANGED_RECHECK");
            Document selectedAgain = read(project, now), otherAgain = read(project, otherNow);
            if (selectedAgain.bytes() == null || otherAgain.bytes() == null
                    || !sha256(selected.bytes()).equals(sha256(selectedAgain.bytes()))
                    || !matchedSha.equals(sha256(otherAgain.bytes()))) return pairUnavailable(project, reportId, rawId, "PAIR_CHANGED_RECHECK");
            Run on = "ON".equals(mode) ? selectedRun : matchedRun, off = "OFF".equals(mode) ? selectedRun : matchedRun;
            var validator = new EvidenceValidator();
            var onIssues = validator.validate(on);
            var offIssues = validator.validate(off);
            var onContact = impact.extract(on, onIssues);
            var offContact = impact.extract(off, offIssues);
            var timeline = new AebTimelineBuilder().build(on, onIssues);
            Map<String,Object> rows = obj(
                    "outcome", obj("on", contactValue(on, onIssues, onContact), "off", contactValue(off, offIssues, offContact)),
                    "impact_speed", obj("on", impactSpeedValue(on, onIssues, onContact, matchedComparison.get("on_relative_speed")),
                            "off", impactSpeedValue(off, offIssues, offContact, matchedComparison.get("off_relative_speed")), "unit", "m/s"),
                    "brake_command", obj("on", brakeCommandOn(on, timeline),
                            "off", obj("value", false, "status", "NOT_APPLICABLE", "reason_codes", List.of("AEB_OFF_NO_BRAKING"))),
                    "distance_to_contact", obj("on", distanceToContactValue(on, onIssues, onContact),
                            "off", distanceToContactValue(off, offIssues, offContact), "unit", "m"),
                    "stopping_distance", obj("on", stoppingDistanceOn(on, onIssues, onContact, timeline),
                            "off", obj("value", null, "status", "NOT_APPLICABLE", "unit", "m",
                                    "reason_codes", List.of("AEB_OFF_NO_BRAKING")), "unit", "m"));
            return obj("schema_version", "vehicsim.fa-on-off-comparison/v1", "status", "MATCHED",
                    "project_id", project, "report_id", reportId, "selected_run_id", id, "selected_mode", mode,
                    "pairing_status", matchedComparison.get("pairing_status"), "on_run_id", Long.parseLong(on.runKey()),
                    "off_run_id", Long.parseLong(off.runKey()), "rows", rows,
                    "speed_basis", "RECORDED_RELATIVE_PRECONTACT_SCALAR", "scope", "OBSERVATIONAL_NOT_CAUSAL");
        } finally { readers.release(); }
    }

    private static boolean resultBlocked(Run run, List<Issue> issues) {
        Artifact result = run.artifact("result");
        if (result == null || !result.usable()) return true;
        if (run.identityIssues().stream().anyMatch(i -> i.status() == Status.INVALID || i.status() == Status.CONFLICTING)) return true;
        return issues.stream().anyMatch(i -> i.source().artifactId().equals(result.id())
                && (i.status() == Status.INVALID || i.status() == Status.CONFLICTING)
                && RESULT_BLOCKING_ISSUES.contains(i.code()));
    }

    /** True only when the collision recorder ran unblocked with zero events and the core also reports no collision.
     * Coverage remains unproven, so callers emit CONDITIONAL "no contact recorded" rather than verified SAFE. */
    private static boolean noContactRecorded(Run run, List<Issue> issues, ImpactAnalyzer.Contact contact) {
        return !contact.admissible()
                && contact.reasons().contains("NO_RECORDED_CONTACT")
                && !resultBlocked(run, issues)
                && Boolean.FALSE.equals(run.get("result", "/outcome/metrics/collision"));
    }

    private static List<Map<String,Object>> noContactRefs(Run run) {
        return List.of(run.ref("collisions", "").json(), run.ref("result", "/outcome/metrics/collision").json());
    }

    private static Map<String,Object> contactValue(Run run, List<Issue> issues, ImpactAnalyzer.Contact contact) {
        if (contact.admissible()) return obj("value", true, "status", "OBSERVED");
        if (noContactRecorded(run, issues, contact)) {
            return obj("value", false, "status", "CONDITIONAL",
                    "reason_codes", List.of("NO_CONTACT_RECORDED_COVERAGE_UNVERIFIED"),
                    "source_refs", noContactRefs(run));
        }
        return obj("value", null, "status", "UNKNOWN");
    }

    private static Object impactSpeedValue(Run run, List<Issue> issues, ImpactAnalyzer.Contact contact, Object recordedSpeed) {
        if (noContactRecorded(run, issues, contact)) {
            return obj("value", null, "status", "NOT_APPLICABLE", "unit", "m/s",
                    "reason_codes", List.of("NO_CONTACT_RECORDED"),
                    "source_refs", noContactRefs(run));
        }
        return recordedSpeed;
    }

    private static Map<String,Object> brakeCommandOn(Run on, AebTimelineBuilder.Timeline timeline) {
        if (timeline.command() != null) {
            return obj("value", true,
                    "status", at(timeline.json(), "/command_onset/status"),
                    "source_refs", at(timeline.json(), "/command_onset/source_refs"));
        }
        if ("NO_RECORDED_AEB_COMMAND".equals(timeline.behavior()) || "AEB_DECISION_PENDING".equals(timeline.behavior())) {
            return obj("value", false, "status", "CONDITIONAL",
                    "reason_codes", List.of(timeline.behavior()),
                    "source_refs", List.of(on.ref("result", "/outcome/metrics/brake_onset_t").json(),
                            on.ref("result", "/outcome/metrics/aeb_decision_t").json()));
        }
        return obj("value", null, "status", "UNKNOWN", "reason_codes", List.of(timeline.behavior()));
    }

    private static Map<String,Object> distanceToContactValue(Run run, List<Issue> issues, ImpactAnalyzer.Contact contact) {
        if (contact.admissible()) return recordedTravel(run, issues, contact);
        if (noContactRecorded(run, issues, contact)) {
            return obj("value", null, "status", "NOT_APPLICABLE", "unit", "m",
                    "reason_codes", List.of("NO_CONTACT_RECORDED"),
                    "source_refs", noContactRefs(run));
        }
        return obj("value", null, "status", "UNKNOWN", "unit", "m");
    }

    /** Observed stopping distance in recorded core frames from brake onset to the first stopped frame.
     * Never extrapolates when the vehicle has not stopped, and marks contact / no-braking runs NOT_APPLICABLE. */
    private static Map<String,Object> stoppingDistanceOn(Run on, List<Issue> onIssues,
            ImpactAnalyzer.Contact onContact, AebTimelineBuilder.Timeline timeline) {
        if (onContact.admissible()) {
            return obj("value", null, "status", "NOT_APPLICABLE", "unit", "m",
                    "reason_codes", List.of("RUN_ENDED_BY_CONTACT"));
        }
        if (resultBlocked(on, onIssues)) {
            return obj("value", null, "status", "UNKNOWN", "unit", "m",
                    "reason_codes", List.of("RESULT_STREAM_OR_IDENTITY_BLOCKED"));
        }
        if (Boolean.TRUE.equals(on.get("result", "/outcome/metrics/collision"))) {
            return obj("value", null, "status", "NOT_APPLICABLE", "unit", "m",
                    "reason_codes", List.of("RUN_ENDED_BY_CONTACT"));
        }
        if ("NO_RECORDED_AEB_COMMAND".equals(timeline.behavior()) || "AEB_DECISION_PENDING".equals(timeline.behavior())) {
            return obj("value", null, "status", "NOT_APPLICABLE", "unit", "m",
                    "reason_codes", List.of("NO_AEB_BRAKING_COMMAND"));
        }
        if (on.artifact("collisions") != null && !noContactRecorded(on, onIssues, onContact)) {
            return obj("value", null, "status", "UNKNOWN", "unit", "m",
                    "reason_codes", List.of("CONTACT_STATUS_UNRESOLVED"));
        }
        Double commandTime = timeline.command();
        if (commandTime == null || !Boolean.FALSE.equals(on.get("result", "/outcome/metrics/collision"))) {
            return obj("value", null, "status", "UNKNOWN", "unit", "m",
                    "reason_codes", List.of("OBSERVED_STOP_UNAVAILABLE"));
        }
        Object rawFrames = on.get("result", "/outcome/frames");
        if (!(rawFrames instanceof List<?> frames) || frames.isEmpty()) {
            return obj("value", null, "status", "UNKNOWN", "unit", "m",
                    "reason_codes", List.of("RECORDED_FRAME_STATE_MISSING"));
        }
        int startIndex = -1;
        Double xStart = null;
        for (int i = 0; i < frames.size(); i++) {
            if (!(frames.get(i) instanceof Map<?,?> frame)) {
                return obj("value", null, "status", "UNKNOWN", "unit", "m",
                        "reason_codes", List.of("RECORDED_FRAME_STATE_MISSING"));
            }
            Double t = finiteDouble(frame.get("t"));
            if (t != null && Math.abs(t - commandTime) < 1e-8) {
                startIndex = i;
                xStart = finiteDouble(frame.get("ego_x"));
                break;
            }
        }
        if (startIndex < 0 || xStart == null) {
            return obj("value", null, "status", "UNKNOWN", "unit", "m",
                    "reason_codes", List.of("BRAKE_ONSET_FRAME_MISSING"));
        }
        for (int i = startIndex; i < frames.size(); i++) {
            if (!(frames.get(i) instanceof Map<?,?> frame)) {
                return obj("value", null, "status", "UNKNOWN", "unit", "m",
                        "reason_codes", List.of("RECORDED_FRAME_STATE_MISSING"));
            }
            Double v = finiteDouble(frame.get("ego_v")), xi = finiteDouble(frame.get("ego_x"));
            if (v == null || xi == null) {
                return obj("value", null, "status", "UNKNOWN", "unit", "m",
                        "reason_codes", List.of("RECORDED_FRAME_STATE_MISSING"));
            }
            if (v <= STOPPED_MPS) {
                if (xi < xStart) {
                    return obj("value", null, "status", "UNKNOWN", "unit", "m",
                            "reason_codes", List.of("NON_MONOTONIC_STOPPING_POSITION"));
                }
                return obj("value", xi - xStart, "status", "DERIVED", "unit", "m",
                        "basis", "CORE_FRAMES_BRAKE_ONSET_TO_STOP", "clock_id", "core",
                        "source_refs", List.of(on.ref("result", "/outcome/frames/" + startIndex).json(),
                                on.ref("result", "/outcome/frames/" + i).json()));
            }
        }
        return obj("value", null, "status", "UNKNOWN", "unit", "m",
                "reason_codes", List.of("OBSERVED_STOP_NOT_REACHED_IN_RECORDED_FRAMES"));
    }

    private static Double finiteDouble(Object raw) {
        if (!(raw instanceof Number number)) return null;
        double value = number.doubleValue();
        return Double.isFinite(value) ? value : null;
    }

    /** Horizontal recorded polyline from recorder t=0 up to the final pre-contact frame.
     * It is neither the AEB stopping distance nor a continuous measured trajectory. */
    private static Map<String,Object> recordedTravel(Run run, List<Issue> issues, ImpactAnalyzer.Contact contact) {
        Map<String,Object> unknown = obj("value", null, "status", "UNKNOWN", "unit", "m");
        if (!contact.admissible() || contact.eventFrame() == null || run.artifact("ground_truth") == null
                || !run.artifact("ground_truth").usable()) return unknown;
        if (issues.stream().anyMatch(i -> i.source().artifactId().equals(run.artifact("ground_truth").id())
                && (i.status() == Status.INVALID || i.status() == Status.CONFLICTING))) return unknown;
        Object rawDt = run.get("result", "/outcome/case/carla/fixed_delta_seconds");
        Object rawRows = run.get("ground_truth", "");
        if (!(rawDt instanceof Number step) || !Double.isFinite(step.doubleValue()) || step.doubleValue() <= 0
                || !(rawRows instanceof List<?> rows)) return unknown;
        long hit;
        try { hit = Long.parseLong(contact.eventFrame()); } catch (NumberFormatException e) { return unknown; }
        List<PhysicalBrakingAnalyzer.Position> samples = new ArrayList<>();
        Long previous = null; String egoActor = null;
        for (Object row : rows) {
            if (!"ego".equals(at(row, "/role"))) continue;
            Object f = at(row, "/frame"), t = at(row, "/sim_time_s"), x = at(row, "/x_m"), y = at(row, "/y_m"), actor = at(row, "/actor_id");
            if (f == null || !f.toString().matches("[0-9]+") || !(t instanceof Number time)
                    || !(x instanceof Number px) || !(y instanceof Number py) || actor == null) return unknown;
            long frame;
            try { frame = Long.parseLong(f.toString()); } catch (NumberFormatException e) { return unknown; }
            if (frame >= hit) continue;
            if (egoActor == null) egoActor = actor.toString();
            if (!egoActor.equals(actor.toString()) || previous != null && frame != previous + 1) return unknown;
            previous = frame;
            samples.add(new PhysicalBrakingAnalyzer.Position(time.doubleValue(), px.doubleValue(), py.doubleValue(), null));
        }
        if (samples.size() < 2 || previous == null || previous != hit - 1
                || Math.abs(samples.getFirst().time()) > 1e-9
                || Math.abs(samples.getLast().time() - (contact.time() - step.doubleValue())) > 1e-6) return unknown;
        var travel = PhysicalBrakingAnalyzer.travel(samples, step.doubleValue() + 1e-6, true);
        if (travel.totalM() == null) return unknown;
        return obj("value", travel.totalM(), "status", "DERIVED", "unit", "m",
                "basis", "HORIZONTAL_RECORDED_PATH_START_TO_PRECONTACT", "clock_id", "recorder",
                "source_refs", List.of(run.ref("ground_truth", "").json()),
                "note", "POLYLINE_FROM_RECORDED_SAMPLES_NOT_STOPPING_DISTANCE");
    }

    private static Map<String,Object> pairUnavailable(long project, String reportId, Object selectedRunId, String reason) {
        return obj("schema_version", "vehicsim.fa-on-off-comparison/v1", "status", "UNAVAILABLE", "reason_code", reason,
                "project_id", project, "report_id", reportId, "selected_run_id", selectedRunId);
    }

    public Map<String, Object> analyze(long project, long user, long id, boolean collection, String expected) throws IOException {
        analysis.requireDatabaseWrite(project);
        if (expected != null && !expected.matches("[a-f0-9]{64}")) {
            throw new FailureAnalysisException(400, "DB_EXPECTED_SHA256_INVALID");
        }
        acquire();
        try {
            Snapshot s = snapshot(project, id, collection);
            if (s.bytes() == null) {
                throw new FailureAnalysisException(422, "DB_RESULT_SOURCE_UNAVAILABLE_SEE_INSPECTION");
            }
            if (expected != null && !expected.equals(sha256(s.bytes()))) {
                throw new FailureAnalysisException(409, "DB_SOURCE_CHANGED_REINSPECT");
            }
            String sourceId = s.sourceId() != null ? s.sourceId()
                    : analysis.ingestDatabase(project, user, s.bytes(), s.provenance()).get("id").toString();
            return analysis.analyze(project, sourceId, null);
        } finally {
            readers.release();
        }
    }

    private Snapshot snapshot(long project, long id, boolean collection) throws IOException {
        if (id < 1) {
            throw new FailureAnalysisException(404, "DB_SELECTION_NOT_FOUND");
        }
        Row variant = collection ? db.variant(project, id) : null;
        Row one = collection ? null : db.run(project, id);
        if (collection ? variant == null : one == null) {
            throw new FailureAnalysisException(404, "DB_SELECTION_NOT_FOUND");
        }
        List<Row> selected = collection ? db.members(project, id) : List.of(one);
        if (selected.isEmpty()) {
            throw new FailureAnalysisException(404, "DB_COLLECTION_NO_COMPLETED_CARLA_RUNS");
        }
        if (selected.size() > MEMBERS) {
            throw new FailureAnalysisException(413, "DB_COLLECTION_MEMBER_LIMIT_NO_TRUNCATION");
        }
        var manifest = new ArrayList<Object>();
        var memberInfo = new ArrayList<Map<String, Object>>();
        var docs = new ArrayList<byte[]>();
        var origins = new ArrayList<Object>();
        byte[] standalone = null;
        String standaloneSource = null;
        long retainedBytes = 0;
        for (Row row : selected) {
            Document doc = read(project, row);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("run_id", row.lng("id"));
            for (String f : MEMBER_FIELDS) {
                m.put(f, row.get(f));
            }
            m.put("seed", row.get("random_seed"));
            m.put("simulator", row.get("simulator_version"));
            boolean usable = doc.bytes() != null;
            if (!collection) {
                standalone = doc.bytes();
                standaloneSource = Objects.toString(doc.provenance().get("source_id"), null);
            }
            m.put("document_state", obj("state", usable ? "OK" : "MISSING", "reason", usable ? null : "See database_provenance member issues"));
            if (usable) {
                m.put("document_sha256", sha256(MiniJson.write(doc.json())));
                if (collection) {
                    var prefix = ("{\"run_id\":" + row.lng("id") + ",\"result\":").getBytes(StandardCharsets.UTF_8);
                    retainedBytes += prefix.length + doc.bytes().length + 2;
                    if (retainedBytes > DB_COLLECTION_BYTES) {
                        throw new FailureAnalysisException(413, "DB_COLLECTION_BYTE_LIMIT_NO_TRUNCATION");
                    }
                    var entry = new ByteArrayOutputStream();
                    entry.write(prefix);
                    entry.write(doc.bytes());
                    entry.write('}');
                    docs.add(entry.toByteArray());
                }
            }
            manifest.add(m);
            origins.add(doc.provenance());
            memberInfo.add(obj("run_id", row.lng("id"), "identity", m, "availability", usable ? "READABLE" : "BLOCKED", "issues", doc.issues()));
        }
        var provenance = obj("adapter_version", "fa-db-source/2", "origin", "MODULE2_RESULT_DATABASE",
                "selection_kind", collection ? "COLLECTION" : "RUN", "selection_id", id, "project_id", project, "members", origins,
                "baseline_authority", "UNKNOWN", "original_result_bytes_preserved", true);
        if (!collection) {
            Row current = db.run(project, id);
            if (current == null || !signature(selected).equals(signature(List.of(current))))
                throw new FailureAnalysisException(409, "DB_SELECTION_CHANGED_REINSPECT");
            return new Snapshot(standalone, provenance, memberInfo, standaloneSource);
        }
        boolean complete = docs.size() == selected.size();
        var envelope = obj("format", "vehicsim.run-collection/v1",
                "collection", obj("kind", "variant", "project_id", project, "scenario_id", variant.get("scenario_id"),
                        "variant_id", id, "variant_version_no", variant.get("version_no"), "sealed", false,
                        "selection", "DB COMPLETED CARLA members; includes every seed/repetition/attempt; no reconstruction"),
                "rules", obj("document_digest_spec", "SHA-256 of Python json.dumps(value, ensure_ascii=False); MiniJson compatible",
                        "no_cross_run_aggregation", true),
                "manifest", manifest,
                "status", obj("state", complete ? "OK" : "MISSING",
                        "reason", complete ? null : "Missing or invalid original result; see manifest/database provenance"));
        String head = MiniJson.write(envelope);
        var output = new ByteArrayOutputStream();
        output.write(head.substring(0, head.length() - 1).getBytes(StandardCharsets.UTF_8));
        output.write(RUNS_FIELD);
        for (int i = 0; i < docs.size(); i++) {
            if (i > 0) {
                output.write(',');
            }
            if (output.size() + docs.get(i).length > DB_COLLECTION_BYTES) {
                throw new FailureAnalysisException(413, "DB_COLLECTION_BYTE_LIMIT_NO_TRUNCATION");
            }
            output.write(docs.get(i));
        }
        output.write(ENVELOPE_END);
        if (output.size() > DB_COLLECTION_BYTES) {
            throw new FailureAnalysisException(413, "DB_COLLECTION_BYTE_LIMIT_NO_TRUNCATION");
        }
        // A second metadata read rejects concurrent membership/identity changes, without writing Module 2.
        if (!signature(selected).equals(signature(db.members(project, id)))) {
            throw new FailureAnalysisException(409, "DB_SELECTION_CHANGED_REINSPECT");
        }
        return new Snapshot(output.toByteArray(), provenance, memberInfo, null);
    }

    private static String signature(List<Row> rows) {
        return MiniJson.write(rows.stream().map(r -> IDENTITY_FIELDS.stream()
                .map(f -> Objects.toString(identity(r, f))).toList()).toList());
    }

    private static Object identity(Row row, String field) {
        return switch (field) {
            case "run_id" -> row.get("id");
            case "variant_id" -> row.get("scenario_version_id");
            case "seed" -> row.get("random_seed");
            case "simulator" -> row.get("simulator_version");
            default -> row.get(field);
        };
    }

    private Document read(long project, Row row) throws IOException {
        long id = row.lng("id");
        var issues = new ArrayList<Map<String, Object>>();
        Map<String, Object> provenance = obj("run_id", id, "reference_table", "fa_json_sources", "attempt", row.get("attempt"),
                "source_id", null, "byte_sha256", null, "issues", issues);
        var stored = analysis.producerResult(row);
        if (stored == null) {
            issues.add(problem("DB_RESULT_NOT_PERSISTED", "fa_json_sources"));
            return new Document(null, Map.of(), provenance, issues);
        }
        byte[] raw = stored.body();
        provenance.put("source_id", stored.id());
        provenance.put("byte_sha256", sha256(raw));
        provenance.put("size_bytes", raw.length);
        Map<String, Object> json;
        try {
            json = object(raw);
        } catch (RuntimeException e) {
            issues.add(problem("DB_RESULT_JSON_INVALID", "result.json"));
            return new Document(null, Map.of(), provenance, issues);
        }
        if (!"vehicsim.result/v1".equals(json.get("format"))) {
            issues.add(problem("DB_RESULT_SCHEMA_UNSUPPORTED", "/format"));
        }
        if (!(json.get("dataset") instanceof Map<?, ?>)) {
            issues.add(problem("DATASET_REQUIRED", "/dataset"));
        }
        for (String f : IDENTITY_FIELDS) {
            Object expected = identity(row, f);
            Object observed = at(json, "/dataset/identity/" + f);
            if (observed == null || expected == null || !Objects.toString(expected).equals(Objects.toString(observed))) {
                issues.add(problem(observed == null ? "DB_IDENTITY_FIELD_MISSING" : "DB_IDENTITY_CONFLICT", "/dataset/identity/" + f));
            }
        }
        if (raw.length >= 3 && (raw[0] & 255) == 239 && (raw[1] & 255) == 187 && (raw[2] & 255) == 191) {
            issues.add(problem("DB_RESULT_BOM_NOT_EMBEDDABLE_WITHOUT_BYTE_CHANGE", "result.json"));
        }
        return new Document(issues.isEmpty() ? raw : null, json, provenance, issues);
    }

    private static Map<String, Object> problem(String code, String field) {
        return obj("reason_code", code, "field", field, "required_from", "MODULE2_RESULT_DATABASE");
    }
}
