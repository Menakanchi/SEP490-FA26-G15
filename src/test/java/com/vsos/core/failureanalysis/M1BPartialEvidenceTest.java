package com.vsos.core.failureanalysis;

import com.vsos.core.common.MiniJson;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static com.vsos.core.failureanalysis.Evidence.*;

class M1BPartialEvidenceTest {
    @TempDir Path dir;
    private Run run(String profile) throws Exception {
        Path folder=dir.resolve("runs/UNIT/rep1_a1/sensors");Files.createDirectories(folder);
        var metrics=obj("collision",false,"rms_jerk_mps3",null,"impact_speed_mps",null,"stopping_distance_m",null,"aeb_decision_t",null,"brake_onset_t",null);
        var raw=obj("format","vehicsim.result/v1","simulator",profile,"seed",42,"source",obj(),"engine","vsos-core-java/1",
                "outcome",obj("metrics",metrics,"case",obj(),"params",obj(),"frames",List.of(obj("t",0.0,"ego_x",0.0),obj("t",.01,"ego_x",.1))),"evaluation",obj("aeb_result",metrics));
        Files.writeString(folder.getParent().resolve("result.json"),MiniJson.write(raw));Files.writeString(folder.resolve("collisions.json"),"[]");
        try(var adapter=new RawArtifactAdapter(dir)){return adapter.read("runs/UNIT/rep1_a1");}
    }
    @Test void plainExplanationKeepsObservedModelAndSuspectedCauseSeparate() throws Exception {
        var r=run("vehicsim-kinematic-1.4");var ref=r.ref("result","/outcome/frames/0");
        var gap=value(15.0,Status.OBSERVED,"m","core",List.of(ref)).json();
        var stop=value(18.0,Status.CONDITIONAL,"m","core",List.of(ref),"MODEL_ASSUMPTIONS_REQUIRED").json();
        var margin=value(-3.0,Status.CONDITIONAL,"m","core",List.of(ref),"MODEL_ASSUMPTIONS_REQUIRED").json();
        var candidate=obj("id","ineffective-braking","type","INEFFECTIVE_BRAKING","status","SUSPECTED","evidence",gap,"missing_evidence",List.of("MISSING_APPLIED"));
        var report=obj("observed_behavior",obj("value","AEB_COMMAND_ENGAGED"),"physical_outcome",obj("value","COLLISION"),
                "functional_assessment",obj("value","INCONCLUSIVE"),"failure_candidates",List.of(candidate),
                "root_cause_hypotheses",List.of(obj("id","response","related_failure_candidate_ids",List.of("ineffective-braking"),"counterevidence",List.of("x"),"parameter_investigations",List.of())),
                "feasibility_results",List.of(obj("reference_basis","HYPOTHETICAL_GT_SHADOW_DECISION_NOT_OBSERVABILITY","available_distance",gap,"stopping_distance",stop,"unbuffered_stopping_margin",margin)),
                "aeb_timeline",obj("event_evidence",obj("aeb_decision",value(2.0,Status.OBSERVED,"s","core",List.of(ref)).json(),
                        "command",value(2.2,Status.OBSERVED,"s","core",List.of(ref)).json())),
                "inconclusive_reasons",List.of("FUTURE_REASON_NOT_MAPPED"));
        var explanation=new HumanReadableExplanation().build(r,report);
        assertThat(at(explanation,"/conclusion_vi").toString()).contains("Nghi ngờ", "Chưa xác nhận nguyên nhân");
        assertThat(at(explanation,"/sections/3/text_vi").toString()).contains("15 m", "18 m", "không chứng minh", "phanh muộn", "mốc quyết định giả định từ dữ liệu ground truth");
        assertThat(at(explanation,"/reasoning/0/counterevidence_refs")).isEqualTo(List.of("/report/root_cause_hypotheses/0/counterevidence"));
        assertThat(at(explanation,"/reasoning/0/parameter_investigation_refs")).isEqualTo(List.of("/report/root_cause_hypotheses/0/parameter_investigations"));
        assertThat(at(explanation,"/missing_information/0/what_is_missing_vi").toString()).contains("FUTURE_REASON_NOT_MAPPED");
        assertThat(MiniJson.write(explanation)).doesNotContain("NaN","Infinity");
    }
    @Test void plainExplanationOffAndInvalidValuesNeverInventActualBrakeOrNumbers() throws Exception {
        var r=run("vehicsim-kinematic-1.4");
        var report=obj("observed_behavior",obj("value","OFF_HYPOTHETICAL_ONLY"),"physical_outcome",obj("value","COLLISION"),
                "functional_assessment",obj("status","NOT_APPLICABLE"),"failure_candidates",List.of(),
                "aeb_timeline",obj("event_evidence",obj("shadow_decision",obj("value",2.35,"status","OBSERVED"))),
                "data_foundation",obj("objectives",obj("stopping_distance_m",obj("final_speed",obj("value",Double.NaN,"status","OBSERVED")))),
                "feasibility_results",List.of(obj("available_distance",obj("value",Double.POSITIVE_INFINITY,"status","OBSERVED"))));
        var explanation=new HumanReadableExplanation().build(r,report);
        assertThat(at(explanation,"/conclusion_vi").toString()).contains("AEB đang tắt");
        assertThat(at(explanation,"/sections/2/text_vi").toString()).contains("quyết định giả lập", "không phải lệnh phanh thực");
        assertThat(at(explanation,"/sections/3/text_vi").toString()).contains("Chưa đủ dữ liệu");
        assertThat(MiniJson.write(explanation)).doesNotContain("NaN","Infinity","null");
        assertThat(at(explanation,"/reasoning")).isEqualTo(List.of());
    }
    @Test void explanationRetainsRecordedCommandWhenDecisionIsMissing() throws Exception {
        var r=run("vehicsim-kinematic-1.4");
        var command=value(2.2,Status.OBSERVED,"s","core",List.of(r.ref("result","/outcome/metrics/brake_onset_t"))).json();
        var report=obj("observed_behavior",obj("value","AEB_COMMAND_ENGAGED"),"failure_candidates",List.of(),
                "aeb_timeline",obj("event_evidence",obj("command",command)));
        var explanation=new HumanReadableExplanation().build(r,report);
        assertThat(at(explanation,"/sections/2/text_vi").toString()).contains("Chưa ghi nhận quyết định", "Lệnh tại core được ghi ở 2,2 s", "chưa chứng minh");
    }
    @Test void missingGeometryAndPhysicalSignalsStayUnknownWithoutThrowing() throws Exception {
        var report=new DiagnosticReport().analyze(run("carla-0.9.16-xosc15"));
        assertThat(at(report,"/report/geometry_results/0/conflict/status")).isEqualTo("UNKNOWN");
        assertThat(at(report,"/report/geometry_results/0/minimum_clearance/value")).isNull();
        assertThat(at(report,"/report/braking/jerk_rms/value")).isNull();
        assertThat(at(report,"/report/braking/partial_horizontal_travel/value")).isNull();
        assertThat(at(report,"/report/functional_candidates")).isEqualTo(List.of());
        assertThatCode(()->MiniJson.write(report)).doesNotThrowAnyException();
    }
    @Test void unsupportedProducerProfileCannotAcquireAssumedGeometryOrStoppingModel() throws Exception {
        var report=new DiagnosticReport().analyze(run("unknown-simulator/v99"));
        assertThat(at(report,"/report/geometry_results/0/conflict/value")).isNull();
        assertThat(at(report,"/report/feasibility_results/0/stopping_distance/value")).isNull();
        assertThat(at(report,"/report/objectives/stopping_distance_m/decomposition/trace_component/value")).isNull();
    }
    @Test void m1bDoesNotMutateM1AInputObjectsOrHistoricalBytes() throws Exception {
        var r=run("carla-0.9.16-xosc15");String before=MiniJson.write(r.artifact("result").data());
        Path result=dir.resolve("runs/UNIT/rep1_a1/result.json");byte[] bytes=Files.readAllBytes(result);
        var report=new DiagnosticReport().analyze(r);
        assertThat(MiniJson.write(r.artifact("result").data())).isEqualTo(before);assertThat(Files.readAllBytes(result)).isEqualTo(bytes);
        assertThat(at(new EvidenceReport().analyze(r),"/report/physical_outcome/status")).isEqualTo("UNKNOWN");
        assertThat(report.get("content_digest")).isEqualTo(EvidenceReport.contentDigest(report));
    }
    @Test void replayDigestIsStableAcrossFreshAnalysisIdentities() throws Exception {
        var r=run("carla-0.9.16-xosc15");var a=new DiagnosticReport().analyze(r);var b=new DiagnosticReport().analyze(r);
        assertThat(a.get("analysis_id")).isNotEqualTo(b.get("analysis_id"));assertThat(a.get("content_digest")).isEqualTo(b.get("content_digest"));
    }
    @Test void invalidOptionalAccelerationDoesNotEraseIndependentPositiveContact() throws Exception {
        run("carla-0.9.16-xosc15");Path sensors=dir.resolve("runs/UNIT/rep1_a1/sensors");
        Files.writeString(sensors.resolve("frames.csv"),"frame,sim_time_s\n10,0.0\n11,0.01\n");
        Files.writeString(sensors.resolve("ground_truth.csv"),"frame,sim_time_s,actor_id,role,vx_ms,vy_ms,vz_ms,a_along_v_ms2\n10,0.0,100,ego,10,0,0,NaN\n10,0.0,101,target,0,1,0,0\n");
        Files.writeString(sensors.resolve("collisions.json"),MiniJson.write(List.of(obj("frame",11,"sim_time_s",.01,"gt_frame_before",10,"other_actor_id",101,"relative_speed_before_ms",10.05,"impulse_ns",0))));
        try(var adapter=new RawArtifactAdapter(dir)){
            var r=adapter.read("runs/UNIT/rep1_a1");var issues=new EvidenceValidator().validate(r);
            assertThat(issues).extracting(Issue::code).contains("STREAM_NUMBER_INVALID");
            assertThat(new ImpactAnalyzer().extract(r,issues).admissible()).isTrue();
            assertThat(at(new DiagnosticReport().analyze(r),"/report/physical_outcome/value")).isEqualTo("COLLISION");
        }
    }

    @Test void comparisonPreservesValidScreenAndBlocksIncompatibleDifferences() throws Exception {
        Run r=run("vehicsim-kinematic-1.4");var ref=r.ref("result","/outcome/frames/0");
        var gap=value(15.0,Status.OBSERVED,"m","core",List.of(ref)).json();
        var stop=value(18.0,Status.CONDITIONAL,"m","core",List.of(ref),"MODEL_ASSUMPTIONS_REQUIRED").json();
        var margin=value(-3.0,Status.CONDITIONAL,"m","core",List.of(ref),"MODEL_ASSUMPTIONS_REQUIRED").json();
        var model=obj("available_distance",gap,"stopping_distance",stop,"unbuffered_stopping_margin",margin);
        var report=obj("feasibility_results",List.of(model),"objectives",obj("stopping_distance_m",obj("canonical_value",gap)),
                "aeb_timeline",obj(),"impact_analysis",obj(),"braking",obj());
        var comparison=new PhysicsComparison().build(r,report);
        assertThat(at(comparison,"/items/0/comparability")).isEqualTo("CONDITIONAL_SCREEN");
        assertThat(at(comparison,"/items/0/difference/value")).isEqualTo(-3.0);
        assertThat(at(comparison,"/items/1/comparability")).isEqualTo("NOT_COMPARABLE");
        assertThat(at(comparison,"/items/1/difference")).isNull();
        assertThat(at(comparison,"/items/3/difference")).isNull();
        assertThat(at(comparison,"/items/4/difference")).isNull();
        assertThat(at(comparison,"/simulator/value")).isEqualTo("vehicsim-kinematic-1.4");
        assertThat(at(comparison,"/items/0/investigation_meaning_vi").toString()).doesNotContain("phanh muộn");
        model.put("available_distance",unknown("FIELD_MISSING","m").json());
        comparison=new PhysicsComparison().build(r,report);
        assertThat(at(comparison,"/items/0/comparability")).isEqualTo("INSUFFICIENT_DATA");
        assertThat(at(comparison,"/items/1/observed/value")).isEqualTo(15.0);
    }

    @Test void onOffPairRequiresIdentityAndEnvironmentAndDoesNotInventContact() throws Exception {
        Run original=run("carla-0.9.16-xosc15");
        Run on=pairRun(original,"ON",1,42,"CLEAR"),off=pairRun(original,"OFF",1,42,"CLEAR");
        var contactOn=contact(on,7.0);var contactOff=contact(off,10.0);
        var analyzer=new ImpactAnalyzer();var good=analyzer.compare(on,off,contactOn,contactOff);
        assertThat(good.get("pairing_status")).isEqualTo("MATCHED_DECLARED_CONTEXT");
        assertThat(at(good,"/observed_speed_reduction/value")).isEqualTo(3.0);
        assertThat(at(good,"/causal_contribution/value")).isNull();
        for(Run invalid:List.of(pairRun(original,"OFF",2,42,"CLEAR"),pairRun(original,"OFF",1,43,"CLEAR"),
                pairRun(original,"OFF",1,42,"RAIN"),withPairIdentity(off,"run_id",1),withPairIdentity(off,"attempt",null),
                withPairIdentity(off,"project_id",9),withPairIdentity(off,"variant_id",9))) {
            var bad=analyzer.compare(on,invalid,contactOn,contactOff);
            assertThat(bad.get("pairing_status")).isEqualTo("UNKNOWN");
            assertThat(at(bad,"/observed_speed_reduction/value")).isNull();
        }
        var noContact=new ImpactAnalyzer.Contact(false,null,null,null,null,null,List.of(),List.of("NO_RECORDED_CONTACT"),
                obj("contact_time",unknown("NO_RECORDED_CONTACT","s").json(),"recorded_relative_speed",unknown("NO_RECORDED_CONTACT","m/s").json()));
        var absent=analyzer.compare(on,off,contactOn,noContact);
        assertThat(at(absent,"/observed_speed_reduction/value")).isNull();
        assertThat(at(absent,"/off_relative_speed/value")).isNull();
    }

    private Run pairRun(Run source,String mode,int repetition,int seed,String weather) {
        var identity=obj("run_id","ON".equals(mode)?1:2,"attempt",1,"project_id",1,"scenario_id",2,"variant_id",3,"repetition",repetition,"carla_vehicle_model_id",4,"aeb_version_id",5);
        var dataset=obj("identity",identity,"provenance",obj("simulator","carla-0.9.16-xosc15","carla_version","0.9.16","core_jar_sha256","a".repeat(64)));
        var scenario=obj("aeb_mode",mode,"weather",weather,"time_of_day","DAY","road_friction",1.0,"ego_speed_kmh",50.0,
                "trigger_distance_m",30.0,"pedestrian_speed_mps",1.5,"stops_at_curb",false,
                "carla",obj("map","Town04","fixed_delta_seconds",.01,"physics_applied",obj("mass",1000)));
        var data=obj("format","vehicsim.result/v1","simulator","carla-0.9.16-xosc15","seed",seed,"dataset",dataset,
                "outcome",obj("case",scenario,"params",obj("max_deceleration",8)));
        var artifacts=new LinkedHashMap<>(source.artifacts());var old=source.artifact("result");
        artifacts.put("result",new Artifact(old.id(),source.runKey(),old.uri(),old.sha256(),old.mediaType(),Integrity.VERIFIED,data,List.of()));
        var bundle=source.artifact("bundle");
        artifacts.put("bundle",new Artifact(bundle.id(),source.runKey(),bundle.uri(),null,"application/json",Integrity.VERIFIED,
                obj("vehicle",obj("name","vehicle"),"variant",obj("id",3)),List.of()));
        return new Run(source.runKey(),source.caseKey(),source.directory(),artifacts,List.of());
    }
    @SuppressWarnings("unchecked") private Run withPairIdentity(Run source,String field,Object value) {
        var data=(Map<String,Object>)MiniJson.parse(MiniJson.write(source.artifact("result").data()));
        ((Map<String,Object>)at(data,"/dataset/identity")).put(field,value);
        var artifacts=new LinkedHashMap<>(source.artifacts());var original=source.artifact("result");
        artifacts.put("result",new Artifact(original.id(),source.runKey(),original.uri(),original.sha256(),original.mediaType(),original.integrity(),data,List.of()));
        return new Run(source.runKey(),source.caseKey(),source.directory(),artifacts,List.of());
    }
    private ImpactAnalyzer.Contact contact(Run run,double speed) {
        var ref=run.ref("result","/outcome/case");
        return new ImpactAnalyzer.Contact(true,1.0,"1",speed,null,null,List.of(ref),List.of(),
                obj("contact_time",value(1.0,Status.OBSERVED,"s","recorder",List.of(ref)).json(),
                        "recorded_relative_speed",value(speed,Status.OBSERVED,"m/s","recorder",List.of(ref)).json()));
    }

    private Map<String,Object> timelineWithRecorder(String frames,String groundTruth) throws Exception {
        run("carla-0.9.16-xosc15");Path sensors=dir.resolve("runs/UNIT/rep1_a1/sensors");
        Files.writeString(sensors.resolve("frames.csv"),"frame,sim_time_s,brake\n"+frames);
        if(groundTruth!=null)Files.writeString(sensors.resolve("ground_truth.csv"),"frame,sim_time_s,actor_id,role\n"+groundTruth);
        try(var adapter=new RawArtifactAdapter(dir)) {
            var r=adapter.read("runs/UNIT/rep1_a1");return new AebTimelineBuilder().build(r,new EvidenceValidator().validate(r)).json();
        }
    }
    @Test void clockSupportIsOnlyForMatchedRecorderFrames() throws Exception {
        var t=timelineWithRecorder("10,0.0,0\n11,0.01,0\n", "10,0.0,100,ego\n");
        assertThat(at(t,"/clock_comparison/recorder_frames_to_ground_truth/status")).isEqualTo("VERIFIED_MATCHED_FRAMES");
        assertThat(at(t,"/clock_comparison/recorder_frames_to_ground_truth/matched_rows")).isEqualTo(1);
        assertThat(at(t,"/clock_comparison/core_to_recorder/status")).isEqualTo("UNVERIFIED");
        assertThat(at(t,"/clock_comparison/core_to_recorder/offset_s")).isNull();
        assertThat(at(t,"/event_evidence/physical_braking_onset/value")).isNull();
    }
    @Test void conflictingRecorderClockDoesNotInventOffsetOrEraseCoreEvents() throws Exception {
        var t=timelineWithRecorder("10,0.0,0\n11,0.01,0\n", "10,0.005,100,ego\n");
        assertThat(at(t,"/clock_comparison/recorder_frames_to_ground_truth/status")).isEqualTo("INCOMPATIBLE");
        assertThat(at(t,"/clock_comparison/core_to_recorder/offset_s")).isNull();
        assertThat(at(t,"/event_evidence/last_core_sample/value")).isEqualTo(.01);
    }
    @Test void missingRecorderMappingAndFrameGapsAreNotClaimedAsSynchronized() throws Exception {
        var t=timelineWithRecorder("10,0.0,0\n12,0.02,0\n", "13,0.03,100,ego\n");
        assertThat(at(t,"/clock_comparison/recorder_frames_to_ground_truth/status")).isEqualTo("UNVERIFIED");
        assertThat(at(t,"/clock_comparison/recorder_trace/frame_id_gaps")).isEqualTo(1);
        assertThat(at(t,"/event_evidence/scenario_end/value")).isNull();
    }
    @Test void timestampRepeatedOnDifferentFramesOrMovingBackwardsIsInvalid() throws Exception {
        var t=timelineWithRecorder("10,0.01,0\n11,0.01,0\n", "10,0.01,100,ego\n");
        assertThat(at(t,"/clock_comparison/recorder_frames_to_ground_truth/status")).isEqualTo("INVALID");
    }
    @Test void invalidRecorderTimeOrFrameCannotSupportClockComparison() throws Exception {
        for(String rows:List.of("10,-1,0\n", "10,NaN,0\n", "bad,0.01,0\n",
                "11,0.01,0\n10,0.02,0\n", "10,0.01,0\n10,0.02,0\n")) {
            var t=timelineWithRecorder(rows,"10,0.01,100,ego\n");
            assertThat(at(t,"/clock_comparison/recorder_frames_to_ground_truth/status")).as(rows).isEqualTo("INVALID");
            assertThat(at(t,"/clock_comparison/core_to_recorder/offset_s")).isNull();
        }
    }
    @Test void aebOffDecisionIsExplicitlyShadowAndNotAppliedControl() throws Exception {
        Run source=run("carla-0.9.16-xosc15");
        @SuppressWarnings("unchecked") var data=(Map<String,Object>)MiniJson.parse(MiniJson.write(source.artifact("result").data()));
        @SuppressWarnings("unchecked") var outcome=(Map<String,Object>)data.get("outcome");
        @SuppressWarnings("unchecked") var metrics=(Map<String,Object>)outcome.get("metrics");
        metrics.put("aeb_decision_t",.01);outcome.put("case",obj("aeb_mode","OFF"));
        var artifacts=new LinkedHashMap<>(source.artifacts());var old=source.artifact("result");
        artifacts.put("result",new Artifact(old.id(),source.runKey(),old.uri(),old.sha256(),old.mediaType(),old.integrity(),data,old.issues(),old.provenance()));
        var r=new Run(source.runKey(),source.caseKey(),source.directory(),artifacts,source.identityIssues());
        var t=new AebTimelineBuilder().build(r,new EvidenceValidator().validate(r)).json();
        assertThat(at(t,"/event_evidence/aeb_decision/status")).isEqualTo("NOT_APPLICABLE");
        assertThat(at(t,"/event_evidence/shadow_decision/value")).isEqualTo(.01);
        assertThat(at(t,"/event_evidence/applied_aeb_control/status")).isEqualTo("NOT_APPLICABLE");
        assertThat(at(t,"/event_evidence/physical_braking_onset/value")).isNull();
        var report=new DiagnosticReport().analyze(r);
        assertThat(at(report,"/report/feasibility_results/0/reference_basis")).isEqualTo("HYPOTHETICAL_AEB_OFF_SHADOW_DECISION_NOT_OBSERVABILITY");
        assertThat(at(report,"/report/feasibility_results/0/pointwise_screens/1/event")).isEqualTo("SHADOW_DECISION");
    }

    @Test void stoppingScreenRetainsPointwiseValuesButDoesNotInventUnbrakedWindow() throws Exception {
        Run source=run("carla-0.9.16-xosc15");
        @SuppressWarnings("unchecked") var data=(Map<String,Object>)MiniJson.parse(MiniJson.write(source.artifact("result").data()));
        @SuppressWarnings("unchecked") var outcome=(Map<String,Object>)data.get("outcome");
        @SuppressWarnings("unchecked") var metrics=(Map<String,Object>)outcome.get("metrics");
        metrics.put("first_detection_t",0.0);metrics.put("aeb_decision_t",.01);metrics.put("brake_onset_t",.02);
        outcome.put("case",obj("aeb_mode","ON","road_friction",.8,"carla",obj("full_brake_decel",9.0,"fixed_delta_seconds",.01)));
        outcome.put("params",obj("max_deceleration",8.0,"brake_buildup_rate",20.0,"brake_activation_delay",.15));
        outcome.put("frames",List.of(obj("t",0.0,"ego_x",0.0,"ego_v",10.0,"ego_a",0.0,"ped_x",30.0,"ped_y",0.0,"ped_vy",0.0),
                obj("t",.01,"ego_x",.1,"ego_v",9.0,"ego_a",-1.0,"ped_x",30.0,"ped_y",0.0,"ped_vy",0.0),
                obj("t",.02,"ego_x",.19,"ego_v",8.0,"ego_a",-1.0,"ped_x",30.0,"ped_y",0.0,"ped_vy",0.0)));
        var artifacts=new LinkedHashMap<>(source.artifacts());var old=source.artifact("result");
        artifacts.put("result",new Artifact(old.id(),source.runKey(),old.uri(),old.sha256(),old.mediaType(),old.integrity(),data,old.issues(),old.provenance()));
        var bundle=source.artifact("bundle");
        artifacts.put("bundle",new Artifact(bundle.id(),source.runKey(),bundle.uri(),bundle.sha256(),bundle.mediaType(),Integrity.UNVERIFIED,
                obj("vehicle",obj("max_brake_decel_mps2",9.0,"length_m",4.0,"width_m",2.0)),List.of()));
        var result=new DiagnosticReport().analyze(new Run(source.runKey(),source.caseKey(),source.directory(),artifacts,source.identityIssues()));
        String path="/report/feasibility_results/0";
        assertThat(at(result,path+"/unbuffered_predecision_screen_windows")).isEqualTo(List.of());
        assertThat(at(result,path+"/unbuffered_screen_latest/value")).isNull();
        assertThat(at(result,path+"/predecision_window_evidence/status")).isEqualTo("UNKNOWN");
        assertThat(at(result,path+"/stopping_distance/value")).isNotNull();
        assertThat(at(result,path+"/pointwise_screens/0/event")).isEqualTo("DETECTION");
        assertThat(at(result,path+"/pointwise_screens/0/stopping_distance/value")).isNotNull();
        assertThat(at(result,path+"/pointwise_screens/1/precontact_order/status")).isEqualTo("UNKNOWN");
        assertThat(at(result,path+"/pointwise_screens/2/stopping_distance/value")).isNull();
    }
}
