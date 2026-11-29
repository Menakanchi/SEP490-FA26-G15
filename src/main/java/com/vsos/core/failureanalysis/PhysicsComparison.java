package com.vsos.core.failureanalysis;

import java.util.*;
import static com.vsos.core.failureanalysis.Evidence.*;
import static com.vsos.core.failureanalysis.DiagnosticSupport.missing;

/** A presentation-ready comparison of existing evidence, never an optimizer input or a diagnosis. */
public final class PhysicsComparison {
    public Map<String,Object> build(Run run, Map<String,Object> report) {
        Object time=at(report,"/feasibility_results/0/reference_time");
        Object gap=at(report,"/feasibility_results/0/available_distance");
        Object stop=at(report,"/feasibility_results/0/stopping_distance");
        Object margin=at(report,"/feasibility_results/0/unbuffered_stopping_margin");
        boolean screen=number(gap)!=null&&number(stop)!=null&&number(margin)!=null;
        String conclusion=screen?(number(margin)>=0?
                "Theo mô hình một chiều, xe đủ khoảng cách để dừng trước mặt phẳng đang xét, trong các giả định đã nêu.":
                "Theo mô hình một chiều, xe không đủ khoảng cách để dừng trước mặt phẳng đang xét, trong các giả định đã nêu."):
                "Chưa đủ dữ liệu hợp lệ ở mốc này để tính khả năng dừng; những dữ liệu khác vẫn được giữ riêng.";
        List<Object> items=new ArrayList<>();
        items.add(item("STOPPING_SCREEN","Tại mốc được ghi rõ, xe còn đủ khoảng cách để dừng trước vị trí đang xét không?",
                gap,stop,time,"m",screen?"CONDITIONAL_SCREEN":"INSUFFICIENT_DATA",margin,
                "Đây là hiệu số khoảng cách, không phải sai số dự báo. Mặt phẳng gần được xây dựng từ hình học lõi; không phải khoảng trống giữa hai bề mặt hay bằng chứng tránh va chạm 2D. Chưa xác minh mốc này nằm trước va chạm recorder do chưa nối được đồng hồ.",
                "fa-formula/3.0.0:P02,P04",conclusion,screen?List.of("PRECONTACT_ORDER_UNVERIFIED"):List.of("FRAME_OR_STOP_MODEL_INPUT_UNAVAILABLE","PRECONTACT_ORDER_UNVERIFIED"),
                List.of("Đường phẳng; giới hạn giảm tốc và ramp theo cấu hình; đáp ứng thực và hiệu chuẩn chưa được xác nhận.")));
        items.add(item("OBSERVED_VS_MODEL_STOP_DISTANCE","Quãng dừng ghi nhận có khớp quãng mô hình không?",
                at(report,"/objectives/stopping_distance_m/canonical_value"),stop,time,"m","NOT_COMPARABLE",null,
                "Chỉ số canonical có thể chứa ngoại suy; với một số profile, nó bắt đầu ở lệnh core. Mô hình bắt đầu tại mốc đang xét và gồm trễ/ramp. Chưa chứng minh cùng mốc, xe dừng hoàn toàn và trace không bị va chạm hoặc cắt cụt.",
                "fa-formula/3.0.0:P02","Hai giá trị vẫn có thể xem riêng; không tính sai số khi định nghĩa khác nhau.",
                List.of("STOP_WINDOW_OR_DEFINITION_NOT_EQUIVALENT"),List.of("Số canonical không tự chứng minh xe đã dừng trong trace.")));
        items.add(item("DECELERATION","Giới hạn phanh cấu hình và phản ứng ghi nhận có giống nhau không?",
                at(report,"/braking/peak_decel"),at(report,"/feasibility_results/0/available_deceleration"),time,"m/s²","NOT_COMPARABLE",null,
                "Giới hạn mô hình không phải gia tốc đã đo; giá trị recorder là đỉnh trong cửa sổ mô tả, chưa gắn lệnh, clock hoặc hiệu chuẩn.",
                "fa-formula/3.0.0:P01,T02","Chưa thể suy ra lỗi phanh từ hiệu số hai giá trị này.",
                List.of("SIGNAL_WINDOW_CALIBRATION_OR_CLOCK_NOT_EQUIVALENT"),List.of("Recorder và core dùng nguồn, cửa sổ và mục đích đo khác nhau.")));
        items.add(item("COLLISION_TIME","Mô hình dự đoán thời điểm va chạm có khớp sự kiện ghi nhận không?",
                at(report,"/impact_analysis/contact_time"),missing("VERIFIED_2D_COLLISION_PREDICTION_UNAVAILABLE","s"),time,"s","NOT_COMPARABLE",null,
                "TTC dọc không phải thời điểm va chạm hai chiều với người đang băng qua đường.",null,
                "Chưa có dự báo va chạm phù hợp để đối chiếu; sự kiện sensor hợp lệ vẫn được giữ.",
                List.of("VERIFIED_2D_COLLISION_PREDICTION_UNAVAILABLE","CLOCK_ALIGNMENT_UNVERIFIED"),List.of("Không dùng quỹ đạo tương lai để giả làm dự báo tại thời điểm trước đó.")));
        items.add(item("IMPACT_SPEED","Tốc độ va chạm mô hình có khớp tốc độ được ghi nhận không?",
                at(report,"/impact_analysis/recorded_relative_speed"),missing("COMPARABLE_PREDICTED_IMPACT_SPEED_UNAVAILABLE","m/s"),time,"m/s","NOT_COMPARABLE",null,
                "Tốc độ tương đối trước tiếp xúc, tốc độ xe, tick core và tốc độ cuối run là những định nghĩa khác nhau.",null,
                "Chưa có tốc độ dự báo cùng sự kiện và cùng định nghĩa để đối chiếu.",
                List.of("COMPARABLE_PREDICTED_IMPACT_SPEED_UNAVAILABLE"),List.of("Không lấy tốc độ cuối run làm tốc độ va chạm.")));
        items.add(item("DECISION_TO_COMMAND","Từ quyết định đến lệnh core mất bao lâu?",
                at(report,"/aeb_timeline/command_latency"),null,at(report,"/aeb_timeline/event_evidence/aeb_decision"),"s",
                number(at(report,"/aeb_timeline/command_latency"))==null?"INSUFFICIENT_DATA":"SAME_CLOCK_INTERVAL",null,
                "Hai mốc này nằm trong nguồn core; khoảng này không bao gồm hoặc chứng minh thời gian phanh vật lý.",null,
                "Mốc quyết định và lệnh được ghi riêng; chưa suy thời điểm xe bắt đầu giảm tốc.",
                number(at(report,"/aeb_timeline/command_latency"))==null?List.of("VALID_DECISION_OR_COMMAND_MISSING"):List.of(),List.of("AEB tắt chỉ có quyết định shadow, không phải lệnh phanh.")));
        items.add(item("COMMAND_TO_PHYSICAL","Sau lệnh bao lâu xe thực sự giảm tốc?",
                at(report,"/aeb_timeline/command_to_physical_delay"),null,time,"s","INSUFFICIENT_DATA",null,
                "Chưa xác minh nguồn lệnh được áp dụng, mốc bắt đầu giảm tốc vật lý và đồng hồ giữa các nguồn.",null,
                "Chưa thể tính độ trễ từ lệnh đến phản ứng vật lý.",List.of("CONTROL_WRITER_PHYSICAL_ONSET_OR_CLOCK_UNVERIFIED"),List.of()));
        return obj("schema_version","vehicsim.fa-physics-comparison/v1", "simulator",run.read("result","/simulator",null,null).json(),
                "reference_basis",at(report,"/feasibility_results/0/reference_basis"),
                "stopping_components",at(report,"/feasibility_results/0/stopping_distance_components"),
                "pointwise_screens",at(report,"/feasibility_results/0/pointwise_screens"),
                "items",items,"paired_observation",report.get("paired_mitigation"),
                "uncertainty",missing("VALIDATED_UNCERTAINTY_NOT_AVAILABLE",null),
                "scope","DESCRIPTIVE_ONLY_NOT_CAUSAL_OR_OPTIMIZER_AUTHORITY");
    }

    private static Double number(Object evidence) {
        Object value=at(evidence,"/value");Object status=at(evidence,"/status");
        if(!(value instanceof Number n)||!Double.isFinite(n.doubleValue())||status==null||List.of("INVALID","CONFLICTING","UNKNOWN","NOT_APPLICABLE").contains(status))return null;
        return n.doubleValue();
    }
    private static Map<String,Object> item(String id,String question,Object observed,Object model,Object reference,String unit,
            String comparison,Object difference,String definition,String formula,String meaning,List<String> reasons,List<String> assumptions) {
        return obj("id",id,"question_vi",question,"observed",observed,"modeled",model,"reference_time",reference,
                "unit",unit,"comparability",comparison,"difference",difference,"definition_and_limit_vi",definition,
                "formula_reference",formula,"investigation_meaning_vi",meaning,"reason_codes",reasons,"assumptions_vi",assumptions);
    }
}
