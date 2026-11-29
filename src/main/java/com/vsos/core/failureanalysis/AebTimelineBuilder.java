package com.vsos.core.failureanalysis;

import java.util.*;
import static com.vsos.core.failureanalysis.Evidence.*;
import static com.vsos.core.failureanalysis.DiagnosticSupport.*;

/** T01: core command timing, recorder readback, and physical onset are independent evidence. */
public final class AebTimelineBuilder {
    public record Timeline(String behavior,boolean off,Double detection,Double decision,Double command,Double scheduled,
                           Double coreEnd,boolean pending,Double firstPedal,boolean unattributedPedal,Map<String,Object> json) {}
    public Timeline build(Run r,List<Issue> issues) {
        return build(r,issues,new ImpactAnalyzer().extract(r,issues));
    }
    Timeline build(Run r,List<Issue> issues,ImpactAnalyzer.Contact contact) {
        boolean off=modeIs(r,"OFF"),on=modeIs(r,"ON");
        boolean coreBlocked=blocked(r,issues,"result");
        Value detectionTime=EvidenceValidator.coreEventTime(r,"first_detection_t",issues),decisionTime=EvidenceValidator.coreEventTime(r,"aeb_decision_t",issues),
                commandTime=EvidenceValidator.coreEventTime(r,"brake_onset_t",issues);
        boolean eventsBlocked=java.util.stream.Stream.of(detectionTime,decisionTime,commandTime).anyMatch(v->v.status()==Status.INVALID||v.status()==Status.CONFLICTING)
                ||EvidenceValidator.AEB_TIMES.stream().anyMatch(f->r.get("result","/outcome/metrics/"+f)!=null&&EvidenceValidator.coreEventTime(r,f,issues).status()==Status.UNKNOWN);
        boolean timingBlocked=coreBlocked||eventsBlocked;
        Double detection=timingBlocked?null:n(detectionTime.value()),q=timingBlocked||!on&&!off?null:n(decisionTime.value()),
                b=!on||timingBlocked?null:n(commandTime.value()),delay=num(r,"result","/outcome/params/brake_activation_delay");
        var frames=rows(r,"result","/outcome/frames");
        Double end=coreBlocked||frames.isEmpty()?null:n(frames.getLast().get("t"));
        Double due=q!=null&&delay!=null&&delay>=0&&profile(r)?q+delay+COMMAND_DELAY:null;
        boolean pending=on&&q!=null&&b==null&&due!=null&&end!=null&&end<due;
        Double first=null,contactTime=contact.admissible()?contact.time():null;
        if(!blocked(r,issues,"frames"))for(var f:rows(r,"frames","")) {
            Double t=n(f.get("sim_time_s")),pedal=n(f.get("brake"));
            if(t!=null&&t>=.5&&pedal!=null&&pedal>.05&&(contactTime==null||t<contactTime)){first=t;break;}
        }
        String behavior=off?"OFF_HYPOTHETICAL_ONLY":!on||timingBlocked?"UNKNOWN":b!=null?"AEB_COMMAND_ENGAGED":pending?"AEB_DECISION_PENDING":q==null?"NO_RECORDED_AEB_COMMAND":"COMMAND_ENGAGEMENT_UNRESOLVED";
        List<SourceRef> refs=refs(r,"/outcome/metrics/first_detection_t","/outcome/metrics/aeb_decision_t","/outcome/metrics/brake_onset_t","/outcome/frames");
        List<String> assumptions=List.of("Source command schedule delay=config activation_delay+0.10 s; continuous timing descriptor, not physical lag",
                "Recorder time is not aligned with the core clock; no universal offset applied");
        List<String> reasons=new ArrayList<>();if(!on&&!off)reasons.add("AEB_MODE_UNRESOLVED");
        if(timingBlocked)reasons.add("AEB_EVENT_TIME_OR_CLOCK_INVALID");
        Map<String,Object> command=off?na("AEB_OFF_SHADOW_ONLY","s"):!on?value(null,Status.UNKNOWN,"s","core",EvidenceReport.mode(r).sourceRefs(),"AEB_MODE_UNRESOLVED").json():commandTime.json();
        Map<String,Object> output=obj("behavior",behavior,"hypothetical",off,"reason_codes",reasons,"detection",detectionTime.json(),
                "decision",decisionTime.json(),
                "command_onset",command,
                "scheduled_command",calculated(due,"T01","s","core",null,refs,assumptions,"SOURCE_SCHEDULE_CONDITIONAL"),
                "core_physics_end",calculated(end,"T01","s","core",null,refs,List.of()),
                "response_window",pending?"RIGHT_CENSORED":b!=null?"COMMAND_RECORDED":"UNKNOWN",
                "decision_latency",q!=null&&detection!=null?calculated(q-detection,"T01","s","core",null,refs,List.of()):missing("DETECTION_OR_DECISION_MISSING","s"),
                "command_latency",!off&&q!=null&&b!=null?calculated(b-q,"T01","s","core",null,refs,List.of()):off?na("AEB_OFF_SHADOW_ONLY","s"):missing(pending?"RESPONSE_WINDOW_RIGHT_CENSORED":"COMMAND_ONSET_MISSING","s"),
                "detection_from_observability",missing("OBSERVABILITY_UNPROVEN","s"),"physical_onset",missing("PHYSICAL_ONSET_POLICY_AND_BASELINE_MISSING","s"),
                "command_to_physical_delay",missing("CLOCK_ALIGNMENT_AND_PHYSICAL_ONSET_UNRESOLVED","s"),
                "first_pedal_sample",first==null?missing("NO_ELIGIBLE_PEDAL_SAMPLE","s"):calculated(first,"T01","s","recorder",null,List.of(r.ref("frames","")),
                        List.of("Recorder descriptive statistic: brake>0.05, time>=0.5s, pre-recorded-contact; not physical onset")),
                "control_activity",first==null?"NO_ELIGIBLE_PEDAL_SAMPLE":"CONTROL_ACTIVITY_UNATTRIBUTED",
                "control_writer",missing("CONTROL_WRITER_UNKNOWN",null),"physics_consumption",missing("PHYSICS_CONSUMPTION_UNKNOWN",null));
        // The legacy decision field is retained for compatibility; this view names the
        // OFF decision explicitly as hypothetical and never promotes a pedal readback
        // into an attributed command or a physical onset.
        output.put("event_evidence",obj(
                "vehicle_started",missing("VEHICLE_START_NOT_RECORDED","s"),
                "detection",detectionTime.json(),
                "hazard_assessment",missing("HAZARD_ASSESSMENT_EVENT_NOT_RECORDED","s"),
                "aeb_decision",off?na("AEB_OFF_SHADOW_ONLY","s"):!on?missing("AEB_MODE_UNRESOLVED","s"):decisionTime.json(),
                "shadow_decision",off?decisionTime.json():na("AEB_NOT_OFF","s"),
                "command",command,
                "applied_aeb_control",off?na("AEB_OFF_SHADOW_ONLY","s"):missing("CONTROL_WRITER_UNKNOWN","s"),
                "physical_braking_onset",missing("PHYSICAL_ONSET_POLICY_AND_BASELINE_MISSING","s"),
                "recorded_contact",contact.admissible()?contact.json().get("contact_time"):missing("CONTACT_NOT_ADMISSIBLE_OR_NOT_RECORDED","s"),
                "vehicle_stopped",missing("STOP_EVENT_NOT_PROVEN","s"),
                "scenario_end",missing("SCENARIO_END_TIME_NOT_PROVEN","s"),
                "last_core_sample",coreBlocked||frames.isEmpty()?missing("CORE_TRACE_UNAVAILABLE","s"):
                        r.read("result","/outcome/frames/"+(frames.size()-1)+"/t","s","core").json()));
        output.put("clock_comparison",clockComparison(r,issues));
        output.put("reason_details",List.of(
                detail("CLOCK_ALIGNMENT_UNKNOWN","Chưa xác minh được đồng hồ của dữ liệu core và recorder có cùng gốc thời gian hay không.","Không tính chênh lệch thời gian giữa hai nguồn; các mốc hợp lệ trong từng nguồn vẫn dùng được."),
                detail("PHYSICAL_ONSET_POLICY_AND_BASELINE_MISSING","Chưa có quy tắc và dữ liệu nền được duyệt để xác định lúc xe thực sự bắt đầu giảm tốc.","Lệnh phanh và dữ liệu bàn đạp không tự chứng minh thời điểm phanh vật lý."),
                detail("CONTROL_WRITER_UNKNOWN","Dữ liệu điều khiển chưa xác định được nguồn phát lệnh.","Không gán hoạt động bàn đạp cho AEB; tín hiệu ghi nhận vẫn có thể xem riêng.")));
        return new Timeline(behavior,off,detection,q,b,due,end,pending,first,first!=null,output);
    }

    private static Map<String,Object> detail(String code,String missing,String impact) {
        return obj("reason_code",code,"what_is_missing",missing,"effect",impact);
    }

    /** Only a shared recorder frame gives pointwise clock support; it is not a core mapping. */
    private static Map<String,Object> clockComparison(Run r,List<Issue> issues) {
        List<Map<String,Object>> frames=rows(r,"frames", ""),gt=rows(r,"ground_truth", "");
        boolean invalid=blocked(r,issues,"frames")||issues.stream().anyMatch(i ->
                i.source().artifactId().equals(r.artifact("ground_truth").id()) &&
                (i.status()==Status.INVALID||i.status()==Status.CONFLICTING) &&
                List.of("TIMESTAMP_INVALID","TIMESTAMP_NON_MONOTONIC","FRAME_ID_INVALID","ACTOR_ID_INVALID","DUPLICATE_FRAME_DISAGREEMENT").contains(i.code()));
        Map<String,Double> recorded=new LinkedHashMap<>();
        int repeated=0,gaps=0; java.math.BigInteger previous=null; Double previousTime=null;
        for(var row:frames) {
            String id=Objects.toString(row.get("frame"),"");Double t=n(row.get("sim_time_s"));
            if(!id.matches("\\d+")||t==null||t<0)continue;
            if(recorded.putIfAbsent(id,t)!=null) repeated++;
            var current=new java.math.BigInteger(id);
            if(previous!=null&&(current.compareTo(previous)<0 || current.compareTo(previous)>0&&t<=previousTime))invalid=true;
            if(previous!=null&&current.compareTo(previous.add(java.math.BigInteger.ONE))>0)gaps++;
            previous=current;previousTime=t;
        }
        int matched=0;boolean mismatch=false;
        for(var row:gt) {
            String id=Objects.toString(row.get("frame"),"");Double t=n(row.get("sim_time_s")), frameTime=recorded.get(id);
            if(frameTime!=null&&t!=null&&t>=0){matched++;if(Math.abs(frameTime-t)>EvidenceValidator.CLOCK_EQUALITY_S)mismatch=true;}
        }
        String status=invalid?"INVALID":mismatch?"INCOMPATIBLE":matched>0?"VERIFIED_MATCHED_FRAMES":"UNVERIFIED";
        return obj("core_to_recorder",obj("status","UNVERIFIED","reason_code","CLOCK_ALIGNMENT_UNKNOWN",
                        "scope","NO_CORE_TO_WORLD_FRAME_MAPPING","offset_s",null),
                "recorder_frames_to_ground_truth",obj("status",status,"matched_rows",matched,
                        "scope","MATCHED_FRAME_IDS_ONLY","unmatched_frames_are_not_proven_aligned",true,
                        "reason_code",invalid?"RECORDER_TIME_OR_FRAME_INVALID":mismatch?"CLOCK_MISMATCH":matched==0?"SHARED_FRAME_BINDING_MISSING":null,
                        "source_refs",List.of(r.ref("frames","").json(),r.ref("ground_truth","").json())),
                "recorder_trace",obj("repeated_frame_records",repeated,"frame_id_gaps",gaps,
                        "gap_interpretation","FRAME_ID_GAP_DOES_NOT_PROVE_MISSING_RECORDING_OR_SAMPLING_RATE",
                        "source_refs",List.of(r.ref("frames","").json())));
    }
}
