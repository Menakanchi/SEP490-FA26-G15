package com.vsos.core.failureanalysis;

import java.util.*;
import static com.vsos.core.failureanalysis.Evidence.*;
import static com.vsos.core.failureanalysis.DiagnosticSupport.*;

/** Descriptive, claim-local inventory. It does not grant analysis or optimizer authority. */
public final class DataFoundation {
    public Map<String,Object> inspect(Run run, Map<String,Object> report, AnalysisContextValidator.Result context) {
        List<Issue> issues = new EvidenceValidator().validate(run);
        Map<String,Object> groups = new LinkedHashMap<>();
        groups.put("identity_source", group("Danh tính và nguồn", "Cần xác định đúng lượt và bản dữ liệu trước khi đối chiếu.",
                List.of(field(run,"result","/dataset/identity/run_id",null,null,"OBSERVED"),
                        field(run,"result","/dataset/identity/project_id",null,null,"OBSERVED"),
                        field(run,"result","/dataset/identity/scenario_id",null,null,"OBSERVED"),
                        field(run,"result","/dataset/identity/attempt",null,null,"OBSERVED"),
                        field(run,"result","/dataset/identity/variant_id",null,null,"OBSERVED"),
                        field(run,"result","/dataset/identity/seed",null,null,"OBSERVED"),
                        field(run,"result","/dataset/identity/repetition",null,null,"OBSERVED"),
                        field(run,"result","/dataset/identity/aeb_mode",null,null,"OBSERVED"),
                        field(run,"result","/simulator",null,null,"OBSERVED"),
                        field(run,"result","/dataset/provenance/git_commit",null,null,"OBSERVED")), issues, run));
        groups.put("ego_motion", trace(run,"result","/outcome/frames",List.of("t","ego_x","ego_v"),issues,
                "Vị trí và tốc độ xe", "Chưa đủ mẫu vị trí, tốc độ và thời gian hợp lệ để mô tả chuyển động của xe."));
        groups.put("target_motion", trace(run,"result","/outcome/frames",List.of("t","ped_x","ped_y"),issues,
                "Vị trí và chuyển động mục tiêu", "Chưa đủ mẫu vị trí mục tiêu theo thời gian; không suy ra quỹ đạo đầy đủ."));
        groups.put("perception", group("Nhận thức", "Thiếu thời điểm phát hiện không có nghĩa hệ thống chắc chắn không phát hiện mục tiêu.",
                List.of(fromReport(report,"/aeb_timeline/detection","OBSERVED")), issues, run));
        groups.put("ttc", group("TTC", "TTC là ước tính tại thời điểm ra quyết định, không phải thời điểm va chạm chắc chắn.",
                List.of(field(run,"result","/outcome/metrics/aeb_decision_ttc_s","s","core","MODELED")),issues,run));
        groups.put("decision", group("Quyết định phanh", "Khi AEB tắt, quyết định mô phỏng thử không phải lệnh phanh thực thi.",
                List.of(fromReport(report,"/aeb_timeline/event_evidence/aeb_decision","OBSERVED"),
                        fromReport(report,"/aeb_timeline/event_evidence/shadow_decision","OBSERVED")),issues,run));
        groups.put("command", group("Lệnh phanh", "Mốc lệnh của core không tự chứng minh phanh đã tác động lên xe.",
                List.of(fromReport(report,"/aeb_timeline/command_onset","OBSERVED")),issues,run));
        groups.put("applied_control", group("Lệnh được áp dụng", "Hoạt động bàn đạp quan sát được không tự xác định nguồn lệnh hoặc việc mô phỏng đã áp dụng lệnh AEB.",
                List.of(fromReport(report,"/aeb_timeline/first_pedal_sample","DERIVED"),
                        fromReport(report,"/aeb_timeline/control_writer","MISSING"),
                        fromReport(report,"/aeb_timeline/physics_consumption","MISSING")),issues,run));
        groups.put("physical_braking", group("Phản ứng giảm tốc", "Không suy ra thời điểm giảm tốc thực từ thời điểm ra lệnh phanh.",
                List.of(fromReport(report,"/aeb_timeline/physical_onset","MISSING")),issues,run));
        groups.put("collision", group("Va chạm", "Không có sự kiện ghi nhận không tự chứng minh không có va chạm khi chưa kiểm tra phạm vi cảm biến.",
                List.of(fromReport(report,"/collision_evidence/canonical_collision","OBSERVED"),
                        fromReport(report,"/collision_evidence/sensor_event_count","DERIVED"),
                        fromReport(report,"/collision_evidence/absence_coverage","MISSING")),issues,run));
        groups.put("stopped", group("Tốc độ cuối được ghi nhận", "Nhóm này chỉ cho biết có số tốc độ cuối hay không; tốc độ bằng không sau làm tròn không chứng minh xe đã dừng hẳn.",
                List.of(field(run,"result","/outcome/metrics/ego_final_speed_mps","m/s","core","OBSERVED")),issues,run));
        groups.put("baseline_parameters", group("Tham số AEB", "Tham số cấu hình không phải đáp ứng giảm tốc đã đo của xe.",
                List.of(field(run,"result","/outcome/params/ttc_threshold","s",null,"CONFIGURED"),
                        field(run,"result","/outcome/params/brake_activation_delay","s",null,"CONFIGURED"),
                        field(run,"result","/outcome/params/max_deceleration","m/s²",null,"CONFIGURED"),
                        field(run,"result","/outcome/params/brake_buildup_rate","m/s³",null,"CONFIGURED")),issues,run));
        groups.put("road", group("Điều kiện đường", "Cấu hình ma sát không chứng minh đáp ứng mặt đường đã được hiệu chuẩn.",
                List.of(field(run,"result","/outcome/case/road_friction","1",null,"CONFIGURED")),issues,run));
        groups.put("clock", group("Đồng bộ thời gian", "Chưa xác minh hai đồng hồ thì chỉ so sánh các mốc trong từng nguồn riêng.",
                List.of(fromReport(report,"/aeb_timeline/command_to_physical_delay","DERIVED")),issues,run));
        groups.put("calibration", group("Hiệu chuẩn", "Tên cấu hình hoặc hash không phải giấy xác nhận hiệu chuẩn.",
                context.calibrations().stream().<Object>map(c -> obj("semantic","REVIEWED_DOMAIN", "value",c,
                        "status",c.get("status"),"source_refs",c.get("source_refs"))).toList(),issues,run));
        List<Object> objectiveEvidence = new ArrayList<>();
        for(String key:CanonicalObjectiveReader.KEYS) objectiveEvidence.add(fromReport(report,"/objectives/"+key+"/canonical_value","OBSERVED"));
        groups.put("objectives",group("Ba chỉ số", "Giữ nguyên số producer; một chỉ số thiếu không tự làm mất những chỉ số khác.",objectiveEvidence,issues,run));

        Map<String,Object> objectives = objectiveSemantics(run,report);
        List<Object> reasons = new ArrayList<>();
        if(!"IN_DOMAIN".equals(context.calibration("conditional_braking_model"))) reasons.add(reason("CALIBRATION_UNVERIFIED",
                "OUT_OF_DOMAIN".equals(context.calibration("conditional_braking_model"))?"Điều kiện của lượt chạy nằm ngoài phạm vi của hồ sơ hiệu chuẩn được rà soát.":"Chưa xác minh được hiệu chuẩn phù hợp cho điều kiện xe và mặt đường đang xét.",
                "Chưa thể khẳng định mô hình phù hợp với xe thật.","Các diễn biến đã ghi trong mô phỏng vẫn được giữ riêng."));
        if(modeIs(run,"ON")&&"OBSERVED".equals(at(report,"/aeb_timeline/command_onset/status"))
                &&at(report,"/aeb_timeline/command_onset/value")!=null
                &&at(report,"/aeb_timeline/command_to_physical_delay/value")==null) reasons.add(reason("CLOCK_OR_PHYSICAL_ONSET_UNVERIFIED",
                "Chưa xác định được đồng hồ tương ứng và thời điểm xe thực sự bắt đầu giảm tốc.",
                "Chưa thể tính chính xác độ trễ từ lệnh đến phản ứng vật lý.","Các mốc hợp lệ của từng nguồn vẫn được giữ riêng."));
        if("MOVING_AT_END".equals(at(objectives,"/stopping_distance_m/end_state"))
                &&"OBSERVED".equals(at(report,"/objectives/stopping_distance_m/canonical_value/status"))
                &&!"NOT_APPLICABLE".equals(at(report,"/objectives/stopping_distance_m/canonical_applicability"))
                &&!"FAIL".equals(at(report,"/objectives/stopping_distance_m/quality/canonical_integrity"))) reasons.add(reason("STOPPING_DISTANCE_MAY_INCLUDE_MODEL_TAIL",
                "Xe còn di chuyển khi mô phỏng kết thúc; chỉ số quãng dừng có thể gồm phần ước tính.",
                "Không thể gọi toàn bộ chỉ số là quãng đường đã quan sát đến lúc xe dừng hẳn.","Giá trị canonical vẫn được giữ nguyên."));
        Artifact source=run.artifact("result");
        String format=Objects.toString(source.provenance().get("input_format"),"");
        String hashScope="vehicsim.run-collection/v1".equals(format)?"COLLECTION_CONTAINER_BYTES_NOT_MEMBER_BYTES":
                "vehicsim.result/v1".equals(format)?"STANDALONE_RESULT_BYTES":"RESULT_ARTIFACT_BYTES";
        return obj("schema_version","vehicsim.fa-data-foundation/v1","groups",groups,
                "source_integrity",obj("artifact_id",source.id(),"sha256",source.sha256(),"integrity",source.integrity().name(),
                        "scope",hashScope,"limitation","HASH_IS_NOT_SOURCE_CODE_OR_CALIBRATION_CERTIFICATION", "provenance",source.provenance()),
                "calibration",calibration(run,context),"objectives",objectives,"reason_details",reasons,
                "authority","DESCRIPTIVE_ONLY; NO_NEW_APPROVAL_OR_OPTIMIZER_ELIGIBILITY");
    }

    private static Map<String,Object> objectiveSemantics(Run run,Map<String,Object> report) {
        var descriptor=MetricProvenanceResolver.descriptor(run);
        Object speed=run.get("result","/outcome/metrics/ego_final_speed_mps");
        String endState=!finiteNonnegative(speed)?"UNKNOWN":((Number)speed).doubleValue()>0?"MOVING_AT_END":"RECORDED_ZERO_AT_END";
        String profile=Objects.toString(run.get("result","/simulator"),"");
        String engine=Objects.toString(run.get("result","/engine"),"");
        String impact="UNKNOWN";
        if("vsos-core-java/1".equals(engine)) {
            if(profile.matches("carla-0\\.9\\.16-xosc[1-8]")||"vehicsim-kinematic-1.0".equals(profile)) impact="EGO_SPEED_AT_CORE_COLLISION_TICK";
            else if(profile.matches("carla-0\\.9\\.16-xosc(?:9|1[0-6])")||Set.of("vehicsim-kinematic-1.1","vehicsim-kinematic-1.2","vehicsim-kinematic-1.3","vehicsim-kinematic-1.4").contains(profile)) impact="RELATIVE_SPEED_AT_CORE_COLLISION_TICK";
        }
        return obj("rms_jerk_mps3",obj("canonical_ref","/report/objectives/rms_jerk_mps3/canonical_value",
                        "method_status",descriptor.supported()?"CONDITIONAL":"UNKNOWN","source_runtime_equivalence","UNVERIFIED",
                        "signal",descriptor.supported()?"ego_a":null,"filter",descriptor.supported()?(descriptor.carla()?"BUTTERWORTH_FORWARD_BACKWARD":"RAW_UNFILTERED"):null,
                        "window",descriptor.supported()?(descriptor.carla()?"T_AEB_TO_RUN_END":"COMMAND_ONSET_TO_RUN_END"):null,
                        "sampling_interval_s",descriptor.dt(),"profile",profile.isEmpty()?null:profile,
                        "limitation","RMS jerk đơn lẻ không chứng minh mức độ an toàn hay thoải mái."),
                "impact_speed_mps",obj("canonical_ref","/report/objectives/impact_speed_mps/canonical_value",
                        "basis",impact,"basis_status",impact.equals("UNKNOWN")?"UNKNOWN":"CONDITIONAL",
                        "basis_source_ref",run.ref("result","/simulator").json(),"runtime_source_equivalence","UNVERIFIED",
                        "ego_speed",field(run,"result","/outcome/metrics/ego_impact_speed_mps","m/s","core","OBSERVED"),
                        "recorded_precontact_relative_speed_ref","/report/impact_analysis/recorded_relative_speed",
                        "limitation","Vận tốc tại tick core, tốc độ xe và tốc độ tương đối trước tiếp xúc là các đại lượng hoặc mốc khác nhau."),
                "stopping_distance_m",obj("canonical_ref","/report/objectives/stopping_distance_m/canonical_value",
                        "end_state",endState,"final_speed",field(run,"result","/outcome/metrics/ego_final_speed_mps","m/s","core","OBSERVED"),
                        "trace_component_ref","/report/objectives/stopping_distance_m/decomposition/trace_component",
                        "modeled_tail_ref","/report/objectives/stopping_distance_m/decomposition/extrapolated_component",
                        "limitation","Thành phần ngoại suy chỉ được dùng khi decomposition hiện có đủ dữ liệu và nêu giả định; không thay giá trị canonical."));
    }

    private static Map<String,Object> calibration(Run run,AnalysisContextValidator.Result context) {
        Map<String,Object> fields=new LinkedHashMap<>();
        for(String name:List.of("pedal_to_deceleration","conditional_braking_model","stopping_extrapolation")) {
            Object reviewed=context.calibrations().stream().filter(c->name.equals(c.get("field"))).findFirst().orElse(null);
            fields.put(name,obj("status",context.calibration(name),"reviewed_evidence",reviewed));
        }
        return obj("fields",fields,"vehicle",field(run,"result","/dataset/identity/carla_vehicle_model_id",null,null,"CONFIGURED"),
                "simulator",field(run,"result","/simulator",null,null,"OBSERVED"),
                "road_friction",field(run,"result","/outcome/case/road_friction","1",null,"CONFIGURED"),
                "speed_domain","SEE_REVIEWED_CONSTRAINTS_OR_UNKNOWN","residual","SEE_REVIEWED_EVIDENCE_OR_UNKNOWN",
                "reason","Không tự áp dụng hồ sơ hiệu chuẩn nếu chưa có bằng chứng và review đúng phạm vi.");
    }
    private static Map<String,Object> field(Run r,String artifact,String pointer,String unit,String clock,String semantic) {
        Map<String,Object> data=new LinkedHashMap<>(r.read(artifact,pointer,unit,clock).json());
        Object raw=data.get("value");
        if(raw!=null&&unit!=null&&(!(raw instanceof Number n)||!Double.isFinite(n.doubleValue())
                ||(pointer.endsWith("/t")||pointer.endsWith("/ego_v")||pointer.endsWith("/ego_final_speed_mps")||pointer.endsWith("/aeb_decision_ttc_s"))&&((Number)raw).doubleValue()<0)) {
            data.put("value",null);data.put("status","INVALID");data.put("reason_codes",List.of("VALUE_INVALID_FOR_UNIT_OR_SOURCE"));
        }
        data.put("semantic",data.get("value")==null?("INVALID".equals(data.get("status"))?"INVALID":"MISSING"):semantic);return data;
    }
    private static Map<String,Object> fromReport(Map<String,Object> report,String pointer,String semantic) {
        Object value=at(report,pointer);
        if(!(value instanceof Map<?,?> m))return obj("status","UNKNOWN","value",null,"semantic","MISSING","source_refs",List.of());
        Map<String,Object> result=new LinkedHashMap<>();m.forEach((k,v)->result.put(k.toString(),v));
        result.put("semantic",result.get("value")==null?("INVALID".equals(result.get("status"))?"INVALID":
                "NOT_APPLICABLE".equals(result.get("status"))?"NOT_APPLICABLE":"MISSING"):semantic);return result;
    }
    private static Map<String,Object> group(String label,String limitation,List<Object> fields,List<Issue> issues,Run run) {
        long applicable=fields.stream().filter(f->!"NOT_APPLICABLE".equals(at(f,"/status"))).count();
        long usable=fields.stream().filter(f->at(f,"/value")!=null&&!List.of("INVALID","CONFLICTING","UNKNOWN").contains(at(f,"/status"))).count();
        boolean invalid=fields.stream().anyMatch(f->List.of("INVALID","CONFLICTING").contains(at(f,"/status")));
        String state=invalid?"INVALID":applicable==0&&!fields.isEmpty()?"NOT_APPLICABLE":usable==0?"MISSING":usable==applicable?"AVAILABLE":"PARTIAL";
        var conflicts=issues.stream()
                        .filter(i->i.status()==Status.INVALID||i.status()==Status.CONFLICTING)
                        .filter(i->fields.stream().anyMatch(f->HandoffSnapshots.list(at(f,"/source_refs")).stream().anyMatch(ref->Objects.equals(at(ref,"/artifact_id"),i.source().artifactId())&&Objects.equals(at(ref,"/locator"),i.source().locator()))))
                        .map(Issue::json).toList();
        if(!conflicts.isEmpty())state="INVALID";
        List<Object> missing=fields.stream().filter(f->!"NOT_APPLICABLE".equals(at(f,"/status")))
                .filter(f->at(f,"/value")==null||List.of("INVALID","CONFLICTING").contains(at(f,"/status")))
                .map(f->(Object)obj("status",at(f,"/status"),"source_refs",at(f,"/source_refs"),"reason_codes",at(f,"/reason_codes"),
                        "missing_vi","Thiếu hoặc chưa thể sử dụng dữ liệu ở nguồn được chỉ ra.",
                        "why_vi","Cần dữ liệu này để kiểm tra "+label.toLowerCase(Locale.ROOT)+" theo phạm vi ghi nhận.",
                        "impact_vi",limitation,"retained_vi","Các dữ liệu khác có căn cứ vẫn được giữ và đánh giá riêng.")).toList();
        return obj("label_vi",label,"status",state,"evidence",fields,"limitations_vi",List.of(limitation),
                "missing_details",missing,"completeness_scope","LISTED_FIELDS_ONLY_NOT_CERTIFICATION", "conflicts",conflicts);
    }
    private static Map<String,Object> trace(Run run,String artifact,String pointer,List<String> keys,List<Issue> issues,String label,String limitation) {
        List<Map<String,Object>> rows=rows(run,artifact,pointer);List<Object> fields=new ArrayList<>();
        if(!rows.isEmpty())for(String key:keys) fields.add(field(run,artifact,pointer+"/0/"+key,key.equals("t")?"s":key.endsWith("_v")?"m/s":"m","core","OBSERVED"));
        else fields.add(field(run,artifact,pointer,null,"core","OBSERVED"));
        Map<String,Object> out=group(label,limitation,fields,issues,run);
        out.put("sample_count",rows.size());out.put("coverage","NOT_VALIDATED");
        if(blocked(run,issues,artifact))out.put("status","INVALID");
        else if("AVAILABLE".equals(out.get("status")))out.put("status","PARTIAL"); // first sample alone is not complete trace coverage
        return out;
    }
    private static Map<String,Object> reason(String code,String missing,String impact,String retained) {
        return obj("code",code,"missing_vi",missing,"impact_vi",impact,"retained_vi",retained);
    }
}
