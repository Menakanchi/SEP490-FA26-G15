package com.vsos.core.failureanalysis;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.*;
import static com.vsos.core.failureanalysis.Evidence.*;

/** Deterministic presentation of existing claims; never grants diagnostic authority. */
public final class HumanReadableExplanation {
    public Map<String,Object> build(Run run, Map<String,Object> report) {
        List<Object> sections = new ArrayList<>();
        String behavior = Objects.toString(report.get("observed_behavior") instanceof Map<?,?> b ? b.get("value") : null, "UNKNOWN");
        boolean off = "OFF_HYPOTHETICAL_ONLY".equals(behavior);
        boolean on = !off && !"UNKNOWN".equals(behavior);
        List<?> candidates = list(report.get("failure_candidates"));
        String assessment = Objects.toString(at(report,"/functional_assessment/value"), "INCONCLUSIVE");
        String outcome = Objects.toString(at(report,"/physical_outcome/value"), "UNKNOWN");
        String conclusion = conclusion(off, assessment, candidates);
        sections.add(section("CONCLUSION", "Kết luận ngắn", conclusion,
                List.of("/report/functional_assessment", "/report/failure_candidates", "/report/confirmed_root_cause")));

        String outcomeText = switch(outcome) {
            case "COLLISION" -> "Dữ liệu ghi nhận một sự kiện va chạm phù hợp với lượt chạy.";
            case "SAFE", "NEAR_MISS" -> "Không ghi nhận va chạm trong phạm vi dữ liệu và điều kiện đánh giá đã được xác minh.";
            default -> "Chưa đủ căn cứ xác định kết quả va chạm; việc thiếu sự kiện không chứng minh xe không va chạm.";
        };
        Double finalSpeed = number(at(report,"/data_foundation/objectives/stopping_distance_m/final_speed"));
        if(finalSpeed != null && finalSpeed > 0) outcomeText += " Tốc độ được ghi ở cuối lượt là " + format(finalSpeed) + " m/s; xe còn di chuyển.";
        else if(finalSpeed != null) outcomeText += " Tốc độ cuối được ghi là 0 m/s; riêng số đã làm tròn này chưa chứng minh xe dừng hẳn.";
        else outcomeText += " Chưa xác định được xe đã dừng hẳn khi lượt chạy kết thúc.";
        sections.add(section("SIMULATION", "Trong mô phỏng đã xảy ra gì?", outcomeText,
                List.of("/report/physical_outcome", "/report/physical_outcome_basis", "/report/data_foundation/objectives/stopping_distance_m/final_speed")));

        Double detection = number(at(report,"/aeb_timeline/event_evidence/detection"));
        Double decision = number(at(report,off?"/aeb_timeline/event_evidence/shadow_decision":"/aeb_timeline/event_evidence/aeb_decision"));
        Double command = number(at(report,"/aeb_timeline/event_evidence/command"));
        String detectionText = detection == null ? "Chưa ghi nhận được mốc phát hiện hợp lệ; điều này chưa chứng minh hệ thống không phát hiện." :
                "Đã ghi nhận mốc phát hiện mục tiêu ở " + format(detection) + " s theo đồng hồ core; chưa xác minh danh tính mục tiêu từ mốc này.";
        String actionText;
        if(off) actionText = decision == null ? "AEB đang tắt; chưa có quyết định giả lập hợp lệ." :
                "AEB đang tắt. Mốc " + format(decision) + " s là quyết định giả lập, không phải lệnh phanh thực.";
        else if(!on) actionText = "Chưa xác định được chế độ AEB hoặc mốc điều khiển hợp lệ; chưa thể kết luận hành vi phanh.";
        else if(decision == null) actionText = "Chưa ghi nhận quyết định phanh hợp lệ; việc thiếu mốc không tự chứng minh hệ thống đã bỏ sót quyết định." +
                (command == null ? "" : " Lệnh tại core được ghi ở " + format(command) + " s; điều đó chưa chứng minh lệnh đã được áp dụng vào mô phỏng.");
        else actionText = "Quyết định phanh được ghi ở " + format(decision) + " s." + (command == null ?
                " Chưa ghi nhận lệnh phanh hợp lệ; cần kiểm tra thời gian chờ, trạng thái hủy và độ đầy đủ của bản ghi." :
                " Lệnh tại core được ghi ở " + format(command) + " s; điều đó chưa chứng minh lệnh đã được áp dụng vào mô phỏng.");
        Double latency=number(at(report,"/aeb_timeline/command_latency"));
        if(on&&latency!=null)actionText+=" Khoảng từ quyết định đến lệnh core là "+format(latency)+" s; đây không phải toàn bộ độ trễ phanh vật lý.";
        sections.add(section("AEB_BEHAVIOR", "Hệ thống đã làm gì?", detectionText + " " + actionText,
                List.of("/report/observed_behavior", "/report/aeb_timeline/event_evidence", "/report/aeb_timeline/command_latency")));

        String modelText = "Chưa đủ dữ liệu hợp lệ để tính quãng dừng tại mốc đang xét; các kết quả quan sát khác vẫn dùng được.";
        String modelRef = "/report/feasibility_results/0";
        Double gap = number(at(report,"/feasibility_results/0/available_distance"));
        Double stop = number(at(report,"/feasibility_results/0/stopping_distance"));
        Double margin = number(at(report,"/feasibility_results/0/unbuffered_stopping_margin"));
        String basis=Objects.toString(at(report,"/feasibility_results/0/reference_basis"),"");
        String reference = basis.startsWith("HYPOTHETICAL_GT_") ? "mốc quyết định giả định từ dữ liệu ground truth" :
                off ? "mốc quyết định giả lập" : "mốc quyết định";
        if(gap==null || stop==null || margin==null) {
            gap=number(at(report,"/feasibility_results/0/pointwise_screens/0/available_distance"));
            stop=number(at(report,"/feasibility_results/0/pointwise_screens/0/stopping_distance"));
            margin=number(at(report,"/feasibility_results/0/pointwise_screens/0/unbuffered_stopping_margin"));
            modelRef="/report/feasibility_results/0/pointwise_screens/0";reference="mốc phát hiện";
        }
        if(gap!=null && stop!=null && margin!=null) modelText = "Tại " + reference + ", khoảng cách dọc theo hình học lõi là " + format(gap) + " m; " +
                "mô hình ước tính cần " + format(stop) + " m để dừng. " +
                (margin < 0 ? "Theo mô hình, khoảng cách còn thiếu khoảng " + format(-margin) + " m." :
                        margin > 0 ? "Theo mô hình, khoảng cách còn dư khoảng " + format(margin) + " m." :
                                "Theo mô hình, khoảng cách vừa đủ tại mốc này.") +
                " Đây là phép tính có điều kiện, không chứng minh tránh được va chạm hai chiều hoặc hệ thống đã phanh muộn. Chưa xác minh được thứ tự mốc này so với sự kiện va chạm nếu có.";
        Double cap = number(at(report,"/feasibility_results/0/available_deceleration"));
        if(cap!=null) modelText += " Mô hình dùng giới hạn giảm tốc " + format(cap) + " m/s²; đây không phải mức giảm tốc thực đo.";
        Double adapterCap=number(at(report,"/feasibility_results/0/model_parameter_sources/adapter_deceleration_cap"));
        Double configuredCap=number(at(report,"/feasibility_results/0/model_parameter_sources/configured_max_deceleration"));
        if(cap!=null&&adapterCap!=null&&configuredCap!=null&&Double.compare(cap,adapterCap)==0&&adapterCap<configuredCap)
            modelText+=" Giới hạn adapter đang thấp hơn mức AEB cấu hình trong phép tính; tăng riêng mức cấu hình chưa chắc làm thay đổi giới hạn mô hình.";
        sections.add(section("PHYSICS", "Phép tính cho thấy điều gì?", modelText,
                List.of(modelRef, "/report/feasibility_results/0/available_deceleration", "/report/physics_comparison")));

        Double onSpeed=number(at(report,"/paired_mitigation/on_relative_speed"));
        Double offSpeed=number(at(report,"/paired_mitigation/off_relative_speed"));
        Double reduction=number(at(report,"/paired_mitigation/observed_speed_reduction"));
        String pairText = reduction==null || onSpeed==null || offSpeed==null ?
                "Chưa có đủ dữ liệu phù hợp để so sánh mức độ giảm nhẹ va chạm giữa lượt bật và tắt AEB." :
                "Ở cặp lượt có thông tin khớp theo khai báo, tốc độ tương đối trước tiếp xúc khi bật là " + format(onSpeed) +
                        " m/s và khi tắt là " + format(offSpeed) + " m/s; chênh lệch ghi nhận là " + format(reduction) +
                        " m/s. Đây là đối chiếu quan sát, chưa chứng minh toàn bộ chênh lệch do AEB hay đạt yêu cầu.";
        sections.add(section("PAIRED_COMPARISON", "AEB có thể đã giúp gì?", pairText, List.of("/report/paired_mitigation")));

        List<Object> reasoning = new ArrayList<>();
        for(int i=0;i<candidates.size();i++) {
            Object c=candidates.get(i);String type=Objects.toString(at(c,"/type"), "UNKNOWN");
            String status=Objects.toString(at(c,"/status"), "UNKNOWN");
            int h=findHypothesis(report, at(c,"/id"));
            String dossier=h<0?null:"/report/root_cause_hypotheses/"+h;
            List<String> supporting=new ArrayList<>(List.of("/report/failure_candidates/"+i+"/evidence"));
            List<String> contrary=new ArrayList<>(), missing=new ArrayList<>(), tests=new ArrayList<>(), parameters=new ArrayList<>();
            if(dossier!=null){addIfPresent(report,supporting,dossier+"/supporting_evidence");addIfPresent(report,contrary,dossier+"/counterevidence");
                addIfPresent(report,missing,dossier+"/missing_evidence"); addIfPresent(report,tests,dossier+"/falsification_tests");
                addIfPresent(report,parameters,dossier+"/parameter_investigations");}
            missing.add("/report/failure_candidates/"+i+"/missing_evidence");
            reasoning.add(obj("failure_candidate_ref","/report/failure_candidates/"+i,"type",type,"status",status,
                    "finding_vi",finding(type,status),"why_vi",why(type),"possible_causes_vi",causes(type),
                    "observation_refs",List.of("/report/physical_outcome","/report/aeb_timeline/event_evidence"),
                    "calculation_refs",List.of(modelRef),"comparison_refs",List.of("/report/physics_comparison","/report/paired_mitigation"),
                    "hypothesis_refs",dossier==null?List.of():List.of(dossier),"supporting_evidence_refs",supporting,
                    "counterevidence_refs",contrary,"missing_evidence_refs",missing,"investigation_refs",tests,"parameter_investigation_refs",parameters,
                    "next_step_vi",next(type),"root_cause_status","UNCONFIRMED"));
        }
        if(report.get("unresolved_command_investigation")!=null) {
            String ref="/report/unresolved_command_investigation";
            reasoning.add(obj("type","DECISION_COMMAND_INVESTIGATION","status","INCONCLUSIVE",
                    "finding_vi","Đã ghi nhận quyết định nhưng chưa ghi nhận lệnh phanh hợp lệ; chưa đủ căn cứ kết luận đây là lỗi.",
                    "observation_refs",List.of("/report/aeb_timeline/event_evidence"),"hypothesis_refs",List.of(ref),
                    "supporting_evidence_refs",List.of(ref+"/supporting_evidence"),"counterevidence_refs",List.of(ref+"/counterevidence"),
                    "missing_evidence_refs",List.of(ref+"/missing_evidence"),"parameter_investigation_refs",List.of(ref+"/parameter_investigations"),
                    "next_step_vi","Kiểm tra lịch phát lệnh, trạng thái chờ hoặc hủy và độ đầy đủ bản ghi.","root_cause_status","UNCONFIRMED"));
        }
        String causesText=off?"AEB đang tắt nên không quy lỗi AEB cho lượt này.":candidates.isEmpty()?
                "Chưa có loại lỗi AEB được hỗ trợ trong phạm vi dữ liệu hiện có; điều này chưa chứng minh hệ thống hoạt động đúng hoặc an toàn." +
                    (report.get("unresolved_command_investigation")!=null?" Có quyết định nhưng chưa ghi nhận lệnh; cần kiểm tra trạng thái chờ, lệnh và độ đầy đủ bản ghi.":""):
                "Các dấu hiệu và hướng điều tra được trình bày riêng dưới đây. Loại lỗi không đồng nghĩa với nguyên nhân đã được xác nhận.";
        List<String> causesRefs=new ArrayList<>(List.of("/report/failure_candidates","/report/root_cause_hypotheses","/report/confirmed_root_cause"));
        if(report.get("unresolved_command_investigation")!=null)causesRefs.add("/report/unresolved_command_investigation");
        sections.add(section("CAUSES", "Hệ thống có thể gặp vấn đề ở đâu?",causesText,causesRefs));
        String nextText=off?"Có thể dùng lượt tắt để đối chiếu với lượt bật khi điều kiện và dữ liệu phù hợp.":
                decision==null?"Kiểm tra vị trí và chuyển động của mục tiêu tại mốc phát hiện nếu có, điều kiện kích hoạt và độ đầy đủ bản ghi quyết định. Các dữ liệu này giúp xác định có nguy cơ và có cần phanh hay không.":
                "Kiểm tra thông tin phát hiện và nguy cơ tại thời điểm quyết định, dấu vết lệnh đã được áp dụng, thời điểm xe bắt đầu giảm tốc và sự đồng bộ thời gian. Những dữ liệu này giúp phân biệt thời điểm ra quyết định với đáp ứng phanh thực tế.";
        sections.add(section("NEXT_STEPS", "Cần kiểm tra tiếp điều gì?",nextText,List.of("/report/aeb_timeline/event_evidence","/report/aeb_timeline/clock_comparison","/report/inconclusive_reasons")));
        List<Object> missingDetails=new ArrayList<>();
        List<?> codes=list(report.get("inconclusive_reasons"));
        for(int i=0;i<codes.size();i++) if(codes.get(i) instanceof String code)
            missingDetails.add(missingDetail(code,"/report/inconclusive_reasons/"+i));
        List<Object> objectives=List.of(
                objective(report,"rms_jerk_mps3","Mức thay đổi gia tốc", "m/s³","Chỉ số mô tả biến thiên gia tốc theo phương pháp của lượt chạy; riêng số này không xác nhận an toàn hoặc nguyên nhân."),
                objective(report,"impact_speed_mps","Tốc độ va chạm", "m/s","Giá trị canonical giữ định nghĩa theo profile; tốc độ tương đối trước tiếp xúc từ recorder là phép đo riêng."),
                objective(report,"stopping_distance_m","Quãng dừng", "m","Chỉ số có thể gồm phần ước tính thêm; không đồng nhất toàn bộ với quãng đường đã ghi đến lúc xe dừng."));
        return obj("schema_version","vehicsim.fa-human-explanation/v1","conclusion_vi",conclusion,"sections",sections,
                "reasoning",reasoning,"objectives",objectives,"missing_information",missingDetails,"technical_report_ref","/report",
                "scope","DESCRIPTIVE_ONLY_EXISTING_CLAIMS_NO_AUTHORITY");
    }

    private static String conclusion(boolean off,String assessment,List<?> candidates) {
        if(off)return "Không đánh giá lỗi AEB vì AEB đang tắt.";
        if(!candidates.isEmpty()) {
            List<String> names=new ArrayList<>();for(Object c:candidates)names.add(finding(Objects.toString(at(c,"/type"),""),Objects.toString(at(c,"/status"),"UNKNOWN")));
            return String.join(" ",names)+" Chưa xác nhận nguyên nhân.";
        }
        if("NO_SUPPORTED_FAILURE".equals(assessment))return "Chưa phát hiện lỗi được hỗ trợ trong phạm vi đánh giá; chưa thể kết luận hệ thống an toàn hoặc hoạt động đúng trong mọi tình huống.";
        return "Chưa đủ căn cứ xác định lỗi thuộc về đâu.";
    }
    private static String finding(String type,String status) {
        String name=switch(type){case "NO_BRAKING"->"không phanh khi cần thiết";case "INEFFECTIVE_BRAKING"->"phanh nhưng không đủ hiệu quả";case "FALSE_BRAKING"->"phanh khi không cần thiết";default->"loại lỗi chưa được giải thích";};
        return switch(status){case "SUSPECTED"->"Nghi ngờ "+name+".";case "SUPPORTED"->"Có bằng chứng hỗ trợ nhận định "+name+".";default->"Chưa đủ căn cứ kết luận về "+name+".";};
    }
    private static String why(String type){return switch(type){
        case "NO_BRAKING"->"Chưa ghi nhận lệnh phanh cùng với dấu hiệu nguy cơ; cần kiểm tra điều kiện bắt buộc kích hoạt và độ đầy đủ bản ghi.";
        case "INEFFECTIVE_BRAKING"->"Đã ghi nhận lệnh ở core và sự kiện tiếp xúc; chỉ hai dấu hiệu này chưa chứng minh yêu cầu phanh bị vi phạm. Thứ tự hai mốc chưa được xác minh giữa các nguồn.";
        case "FALSE_BRAKING"->"Đã ghi nhận lệnh ở core; hình học và chuyển động sau đó cho thấy mục tiêu dừng ngoài hành lang giả định. Diễn biến về sau không xác định thông tin hệ thống có lúc quyết định.";
        default->"Cần xem căn cứ gốc để hiểu dấu hiệu này.";};}
    private static List<String> causes(String type){return switch(type){
        case "NO_BRAKING"->List.of("Khả năng nhận biết mục tiêu hoặc điều kiện ra quyết định cần được kiểm tra.","Thời gian chờ, việc hủy hoặc thiếu bản ghi cũng có thể giải thích việc chưa thấy lệnh.");
        case "INEFFECTIVE_BRAKING"->List.of("Cần kiểm tra thời điểm quyết định và liệu trước đó có cơ hội hợp lệ hay không.","Cần kiểm tra lệnh đã được áp dụng, đáp ứng phanh và giới hạn mô phỏng; không suy nguyên nhân chỉ từ khoảng cách thiếu.");
        case "FALSE_BRAKING"->List.of("Cần kiểm tra dự đoán mục tiêu tại thời điểm quyết định.","Một nguy cơ khác hoặc phản ứng thận trọng hợp lệ có thể giải thích lệnh phanh.");
        default->List.of("Cần kiểm tra các giả thuyết và bằng chứng liên quan.");};}
    private static String next(String type){return switch(type){
        case "NO_BRAKING"->"Đối chiếu bản ghi phát hiện, điều kiện kích hoạt, trạng thái chờ và lệnh với yêu cầu được duyệt.";
        case "INEFFECTIVE_BRAKING"->"Kiểm tra cơ hội trước quyết định, lệnh thực sự được áp dụng, đồng hồ và đáp ứng giảm tốc đã hiệu chuẩn.";
        case "FALSE_BRAKING"->"Kiểm tra quỹ đạo dự đoán tại lúc quyết định, nguy cơ của mọi đối tượng và quy tắc phanh thận trọng được duyệt.";
        default->"Kiểm tra evidence và lý do chưa kết luận được.";};}
    private static int findHypothesis(Map<String,Object> report,Object candidateId){
        List<?> hs=list(report.get("root_cause_hypotheses"));for(int i=0;i<hs.size();i++)if(list(at(hs.get(i),"/related_failure_candidate_ids")).contains(candidateId))return i;return -1;
    }
    private static void addIfPresent(Map<String,Object> report,List<String> refs,String ref){
        if(at(report,ref.substring("/report".length()))!=null)refs.add(ref);
    }
    private static Map<String,Object> section(String id,String title,String text,List<String> refs){return obj("id",id,"title_vi",title,"text_vi",text,"report_refs",refs);}
    private static Map<String,Object> objective(Map<String,Object> report,String key,String name,String unit,String meaning){
        String ref="/report/objectives/"+key+"/canonical_value";
        Double value=number(at(report,"/objectives/"+key+"/canonical_value"));
        String status=Objects.toString(at(report,"/objectives/"+key+"/canonical_value/status"),"UNKNOWN");
        String missing="NOT_APPLICABLE".equals(status)?"Chỉ số không áp dụng cho lượt chạy này. ":
                "INVALID".equals(status)||"CONFLICTING".equals(status)?"Giá trị chỉ số không hợp lệ hoặc có nguồn mâu thuẫn, cần kiểm tra lại. ":
                "Chưa đủ dữ liệu hợp lệ để xác định chỉ số này. ";
        return obj("objective_key",key,"label_vi",name,"text_vi",value==null?missing+meaning:
                "Giá trị được lưu: "+format(value)+" "+unit+". "+meaning,"value_ref",ref);
    }
    private static Map<String,Object> missingDetail(String code,String ref){
        String what=switch(code){
            case "OBSERVABILITY_UNPROVEN"->"Chưa xác minh mục tiêu có nằm trong phạm vi hệ thống có thể phát hiện.";
            case "CONTROL_WRITER_UNKNOWN"->"Chưa biết nguồn phát lệnh điều khiển đã được ghi.";
            case "P05_CERTIFICATE_MISSING"->"Chưa có chứng nhận tập hành động và khả năng tránh va chạm trong điều kiện xét.";
            case "REQUIREMENT_UNAPPROVED"->"Chưa có yêu cầu chức năng được phê duyệt cho đánh giá này.";
            case "CALIBRATION_DOMAIN_UNKNOWN"->"Chưa xác minh hiệu chuẩn cho xe và điều kiện mô phỏng.";
            case "AEB_MODE_UNRESOLVED"->"Chưa xác định được AEB đang bật hay tắt.";
            case "RESPONSE_WINDOW_RIGHT_CENSORED"->"Lượt chạy kết thúc trước khi hết thời gian chờ phát lệnh.";
            case "COLLISION_AUTHORITY_DISAGREEMENT"->"Các nguồn ghi nhận va chạm chưa thống nhất.";
            case "CONTACT_COVERAGE_OR_APPROVED_ENCOUNTER_POLICY_MISSING"->"Chưa xác minh đủ phạm vi ghi nhận tiếp xúc và quy tắc đánh giá tình huống.";
            default->"Chưa có diễn giải riêng cho mã " + code + "; cần xem chi tiết kỹ thuật tương ứng.";
        };
        String effect=switch(code){
            case "OBSERVABILITY_UNPROVEN"->"Không thể xác nhận bỏ sót phát hiện chỉ từ việc thiếu mốc.";
            case "CONTROL_WRITER_UNKNOWN"->"Không thể gán hoạt động điều khiển được ghi cho AEB.";
            case "P05_CERTIFICATE_MISSING"->"Không thể khẳng định va chạm tránh được hay không thể tránh.";
            case "REQUIREMENT_UNAPPROVED"->"Không thể xác nhận vi phạm yêu cầu chức năng.";
            case "CALIBRATION_DOMAIN_UNKNOWN"->"Không thể coi mô hình là đáp ứng vật lý đã được xác thực.";
            case "AEB_MODE_UNRESOLVED"->"Không thể quy kết hành vi phanh cho AEB.";
            case "RESPONSE_WINDOW_RIGHT_CENSORED"->"Không thể kết luận lệnh bị bỏ sót trong khoảng thời gian chưa quan sát.";
            case "COLLISION_AUTHORITY_DISAGREEMENT"->"Cần đối chiếu các nguồn trước khi dùng kết quả để đánh giá.";
            case "CONTACT_COVERAGE_OR_APPROVED_ENCOUNTER_POLICY_MISSING"->"Thiếu sự kiện không chứng minh xe không va chạm.";
            default->"Mức ảnh hưởng cần được kiểm tra theo mã và evidence gốc.";
        };
        return obj("reason_code",code,"what_is_missing_vi",what,"effect_vi",effect,
                "still_usable_vi","Các quan sát độc lập có nguồn hợp lệ vẫn có thể xem riêng.","report_ref",ref);
    }
    private static List<?> list(Object value){return value instanceof List<?> l?l:List.of();}
    private static Double number(Object evidence){Object value=at(evidence,"/value"), status=at(evidence,"/status");
        if(!(value instanceof Number n)||!Double.isFinite(n.doubleValue())||status==null||!List.of("OBSERVED","DERIVED","CONDITIONAL").contains(status))return null;return n.doubleValue();}
    private static String format(double n){return new DecimalFormat("0.###",DecimalFormatSymbols.getInstance(Locale.forLanguageTag("vi-VN"))).format(n);}
}
