package com.vsos.backend.service.scenario;

import com.vsos.core.aeb.AebParams;
import com.vsos.core.simulation.LeadVehicleCase;
import com.vsos.core.simulation.Simulator;
import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.common.Vs.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import com.vsos.backend.common.Json;
import com.vsos.backend.common.Vs;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.service.simulation.RunService;

/**
 * Họ kịch bản (FE-07): người đi bộ băng qua đường ({@link FamilySpec}) hoặc xe phía trước cùng làn CCRs/CCRm/CCRb ({@link LeadFamilySpec},
 * ADR-050). Category lấy từ định nghĩa họ, không còn gán cứng.
 * <p>
 * Một họ = một dòng ``scenarios`` + một hay nhiều bản gốc (``scenario_versions`` source MANUAL / NATURAL_LANGUAGE, giữ không
 * gian tham số trong ``scenario_ir_json``) + các biến thể dạng lưới của từng bản gốc (source GENERATED, ``parent_version_id`` =
 * bản gốc). Sửa họ không sửa đè: tạo bản gốc mới với bộ biến thể mới (v2, v3…), bản cũ và run của nó giữ nguyên để baseline
 * cũ vẫn tái lập được; bộ biến thể đang dùng là con của bản gốc mới nhất.
 */
@Service
public class FamilyService {

    public static final String MOTIF = "pedestrian_crossing";
    public static final String MOTIF_NAME = "Pedestrian Crossing";
    /** Map CARLA mà bộ xuất .xosc nạp ({@code XoscExport}, Town04 road 40); run ghi map thật nạp vào {@code simulation_runs.map_name}. */
    public static final String DEFAULT_MAP = "Town04";
    public static final int MAX_VARIANTS = 300;
    /**
     * Nhãn tập thử của biến thể (task 5): DANGEROUS = AEB phải phanh, SAFE = AEB không nên phanh. Chỉ dùng để chọn tập dữ liệu
     * (giữ đủ ca an toàn khi tối ưu / regression); không đổi cách chấm phanh oan / phanh sót của run.
     */
    public static final String RISK_DANGEROUS = "DANGEROUS";
    public static final String RISK_SAFE = "SAFE";
    /** Bỏ nhãn sửa tay, quay về nhãn tự suy. */
    public static final String RISK_AUTO = "AUTO";

    /** Tốc độ người đi bộ lớn nhất đã đo trên CARLA (TD-47); xem {@link #IR_BOUNDS}. */
    public static final double MAX_PEDESTRIAN_SPEED_MPS = 6.0;
    /** Category của họ người đi bộ (Euro NCAP CPFA / CPNA / CPNCO); nhóm xe phía trước xem {@link LeadFamilySpec}. */
    public static final String CATEGORY = ScenarioRules.CP_CROSSING;
    public static final String TARGET_TYPE = ScenarioRules.PEDESTRIAN;
    public static final String LEAD_MOTIF = "lead_vehicle";
    public static final String LEAD_MOTIF_NAME = "Lead Vehicle";

    /** Định nghĩa một họ kịch bản: category + không gian tham số. Mỗi điểm lưới là IR của một biến thể. */
    public interface FamilyDefinition {
        String name();

        String description();

        String category();

        String targetType();

        void validate();

        int variantCount();

        List<Map<String, Object>> grid();

        Map<String, Object> parameterSpace();

        /** Điểm lưới → tham số cho {@link ScenarioRules} (đơn vị km/h, m, m/s²). */
        ScenarioRules.Point rulePoint(Map<String, Object> point);
    }

    public static final List<String> WEATHERS = List.of("CLEAR", "CLOUDY", "RAIN", "HEAVY_RAIN", "FOG");
    public static final List<String> TIMES = List.of("DAY", "DUSK", "NIGHT");

    /** Counts exactly while representable, otherwise saturates to prevent the variant limit from being bypassed. */
    private static int variantProduct(int... sizes) {
        for (int size : sizes) {
            if (size == 0) return 0;
        }
        int product = 1;
        for (int size : sizes) {
            if (product > Integer.MAX_VALUE / size) return Integer.MAX_VALUE;
            product *= size;
        }
        return product;
    }
    /**
     * Khoảng nhận khi tạo họ / trích xuất mô tả. Người đi bộ tối đa 6 m/s: hành vi trên CARLA mới đo tới 6 m/s (TD-47, 23/10/2026), nên
     * chưa cho tạo biến thể nhanh hơn. {@code Bundle} vẫn nhận tới 8 m/s để run cũ chạy lại / xuất .xosc được.
     */
    public static final Map<String, double[]> IR_BOUNDS = Map.of(
            "ego_speed_kmh", new double[]{10.0, 130.0},
            "trigger_distance_m", new double[]{5.0, 80.0},
            "pedestrian_speed_mps", new double[]{0.5, MAX_PEDESTRIAN_SPEED_MPS});

    /**
     * Không gian tham số của họ kịch bản. Mỗi trục là một danh sách giá trị rời rạc;
     * toàn bộ các biến thể hợp lệ được sinh ra từ tích Descartes (Cartesian grid).
     */
    public record FamilySpec(
            String name,
            String description,
            List<Double> egoSpeedsKmh,
            List<Double> triggerDistancesM,
            List<Double> pedestrianSpeedsMps,
            List<Boolean> stopsAtCurb,
            List<String> weathers,
            List<String> timesOfDay) implements FamilyDefinition {

        @Override
        public String category() {
            return CATEGORY;
        }

        @Override
        public String targetType() {
            return TARGET_TYPE;
        }

        @Override
        public ScenarioRules.Point rulePoint(Map<String, Object> point) {
            return new ScenarioRules.Point(((Number) point.get("ego_speed_kmh")).doubleValue(), targetSpeedKmh(point), null, null, null,
                    ((Number) point.get("trigger_distance_m")).doubleValue());
        }

        public void validate() {
            checkAxis("ego_speeds_kmh", egoSpeedsKmh, IR_BOUNDS.get("ego_speed_kmh"));
            checkAxis("trigger_distances_m", triggerDistancesM, IR_BOUNDS.get("trigger_distance_m"));
            checkAxis("pedestrian_speeds_mps", pedestrianSpeedsMps, IR_BOUNDS.get("pedestrian_speed_mps"));
            if (stopsAtCurb == null || stopsAtCurb.isEmpty() || stopsAtCurb.stream().anyMatch(java.util.Objects::isNull)) {
                throw new InvalidRequestException("stops_at_curb cần ít nhất một giá trị");
            }
            if (weathers == null || weathers.isEmpty() || weathers.stream().anyMatch(w -> w == null || !WEATHERS.contains(w))) {
                throw new InvalidRequestException("weathers phải thuộc " + WEATHERS);
            }
            if (timesOfDay == null || timesOfDay.isEmpty() || timesOfDay.stream().anyMatch(x -> x == null || !TIMES.contains(x))) {
                throw new InvalidRequestException("times_of_day phải thuộc " + TIMES);
            }
            int count = variantCount();
            if (count > MAX_VARIANTS) {
                throw new InvalidRequestException((count == Integer.MAX_VALUE ? "Số" : count) + " biến thể vượt trần " + MAX_VARIANTS);
            }
            List<String> late = unreachablePairs();
            if (!late.isEmpty()) {
                throw new InvalidRequestException("Xe không tới được điểm băng ngang trong " + g(Simulator.MAX_DURATION_S)
                        + " s mô phỏng (cần khoảng cách kích hoạt / tốc độ xe + " + g(Simulator.LEAD_TIME_S) + " s < " + g(Simulator.MAX_DURATION_S)
                        + " s): " + String.join("; ", late.subList(0, Math.min(5, late.size())))
                        + (late.size() > 5 ? " và " + (late.size() - 5) + " cặp khác" : "")
                        + ". Tăng tốc độ xe hoặc giảm khoảng cách kích hoạt.");
            }
        }

        /**
         * Cặp (tốc độ xe, khoảng cách kích hoạt) mà xe chạy đều không tới vạch băng ngang trước khi hết thời gian mô phỏng: run kết thúc
         * TIMEOUT mà xe chưa gặp người đi bộ, kết quả vô nghĩa. Cùng hằng số với bộ động học và bộ xuất .xosc (StopTrigger).
         */
        public List<String> unreachablePairs() {
            List<String> out = new ArrayList<>();
            for (double speed : new TreeSet<>(egoSpeedsKmh)) {
                for (double dist : new TreeSet<>(triggerDistancesM)) {
                    double arrival = arrivalSeconds(speed, dist);
                    if (arrival >= Simulator.MAX_DURATION_S) {
                        out.add(g(speed) + " km/h + " + g(dist) + " m (tới vạch sau " + String.format(java.util.Locale.ROOT, "%.1f", arrival) + " s)");
                    }
                }
            }
            return out;
        }

        static void checkAxis(String name, List<Double> values, double[] bounds) {
            if (values == null || values.isEmpty() || values.stream().anyMatch(java.util.Objects::isNull)) {
                throw new InvalidRequestException(name + " cần ít nhất một giá trị, không được để trống");
            }
            List<Double> bad = values.stream().filter(v -> !Double.isFinite(v) || v < bounds[0] || v > bounds[1]).toList();
            if (!bad.isEmpty()) {
                throw new InvalidRequestException(name + " ngoài khoảng [" + g(bounds[0]) + ", " + g(bounds[1]) + "]: " + bad);
            }
        }

        public int variantCount() {
            return variantProduct(new TreeSet<>(egoSpeedsKmh).size(), new TreeSet<>(triggerDistancesM).size(),
                    new TreeSet<>(pedestrianSpeedsMps).size(), new TreeSet<>(stopsAtCurb).size(),
                    new LinkedHashSet<>(weathers).size(), new LinkedHashSet<>(timesOfDay).size());
        }

        public List<Map<String, Object>> grid() {
            List<Map<String, Object>> out = new ArrayList<>();
            for (double speed : new TreeSet<>(egoSpeedsKmh)) {
                for (double dist : new TreeSet<>(triggerDistancesM)) {
                    for (double ped : new TreeSet<>(pedestrianSpeedsMps)) {
                        for (boolean stop : new TreeSet<>(stopsAtCurb)) {
                            for (String weather : new LinkedHashSet<>(weathers)) {
                                for (String tod : new LinkedHashSet<>(timesOfDay)) {
                                    out.add(Json.obj("motif", MOTIF, "ego_speed_kmh", speed, "trigger_distance_m", dist,
                                            "pedestrian_speed_mps", ped, "stops_at_curb", stop, "weather", weather, "time_of_day", tod));
                                }
                            }
                        }
                    }
                }
            }
            return out;
        }

        public Map<String, Object> parameterSpace() {
            return Json.obj(
                    "ego_speed_kmh", new ArrayList<>(new TreeSet<>(egoSpeedsKmh)),
                    "trigger_distance_m", new ArrayList<>(new TreeSet<>(triggerDistancesM)),
                    "pedestrian_speed_mps", new ArrayList<>(new TreeSet<>(pedestrianSpeedsMps)),
                    "stops_at_curb", new ArrayList<>(new TreeSet<>(stopsAtCurb)),
                    "weather", new ArrayList<>(new LinkedHashSet<>(weathers)),
                    "time_of_day", new ArrayList<>(new LinkedHashSet<>(timesOfDay)));
        }
    }

    /**
     * Họ "xe phía trước cùng làn" (ADR-050): CCRS (đứng yên), CCRM (chạy chậm hơn), CCRB (đang chạy rồi phanh gấp). Chỉ bộ động học chạy được.
     * {@code lateralOverlapsPct} trống = [100] (chồng hết); giá trị ≤ 0 là xe ở làn bên — ca đo phanh oan.
     */
    public record LeadFamilySpec(
            String name,
            String description,
            String category,
            List<Double> egoSpeedsKmh,
            List<Double> targetSpeedsKmh,
            List<Double> initialDistancesM,
            List<Double> targetDecelsMps2,
            List<Double> lateralOverlapsPct,
            List<String> weathers,
            List<String> timesOfDay) implements FamilyDefinition {

        public static final Map<String, double[]> BOUNDS = com.vsos.core.bridge.Bundle.LEAD_BOUNDS;

        @Override
        public String targetType() {
            return ScenarioRules.VEHICLE;
        }

        private boolean braking() {
            return LeadVehicleCase.CCRB.equals(category);
        }

        private List<Double> overlaps() {
            return lateralOverlapsPct == null || lateralOverlapsPct.isEmpty() ? List.of(100.0) : lateralOverlapsPct;
        }

        private List<Double> decels() {
            return braking() ? targetDecelsMps2 : java.util.Collections.singletonList(null);
        }

        @Override
        public void validate() {
            if (!LeadVehicleCase.CATEGORIES.contains(category)) {
                throw new InvalidRequestException("category của họ xe phía trước phải thuộc " + LeadVehicleCase.CATEGORIES + ", nhận " + category);
            }
            FamilySpec.checkAxis("ego_speeds_kmh", egoSpeedsKmh, BOUNDS.get("ego_speed_kmh"));
            FamilySpec.checkAxis("target_speeds_kmh", targetSpeedsKmh, BOUNDS.get("target_speed_kmh"));
            FamilySpec.checkAxis("initial_distances_m", initialDistancesM, BOUNDS.get("initial_distance_m"));
            if (braking()) {
                FamilySpec.checkAxis("target_decels_mps2", targetDecelsMps2, BOUNDS.get("target_decel_mps2"));
            } else if (targetDecelsMps2 != null && !targetDecelsMps2.isEmpty()) {
                throw new InvalidRequestException("target_decels_mps2 chỉ dùng cho CCRB (xe phía trước phanh gấp)");
            }
            FamilySpec.checkAxis("lateral_overlaps_pct", overlaps(), BOUNDS.get("lateral_overlap_pct"));
            if (weathers == null || weathers.isEmpty() || weathers.stream().anyMatch(w -> w == null || !WEATHERS.contains(w))) {
                throw new InvalidRequestException("weathers phải thuộc " + WEATHERS);
            }
            if (timesOfDay == null || timesOfDay.isEmpty() || timesOfDay.stream().anyMatch(x -> x == null || !TIMES.contains(x))) {
                throw new InvalidRequestException("times_of_day phải thuộc " + TIMES);
            }
            switch (category) {
                case LeadVehicleCase.CCRS -> {
                    if (targetSpeedsKmh.stream().anyMatch(v -> v != 0.0)) {
                        throw new InvalidRequestException("CCRS: xe phía trước đứng yên, target_speeds_kmh chỉ được là 0");
                    }
                }
                case LeadVehicleCase.CCRM -> {
                    double slowestEgo = egoSpeedsKmh.stream().mapToDouble(Double::doubleValue).min().orElse(0);
                    double fastestTarget = targetSpeedsKmh.stream().mapToDouble(Double::doubleValue).max().orElse(0);
                    if (fastestTarget >= slowestEgo) {
                        throw new InvalidRequestException("CCRM: mọi tốc độ xe ego phải lớn hơn mọi tốc độ xe phía trước (ego chậm nhất "
                                + g(slowestEgo) + " km/h, xe trước nhanh nhất " + g(fastestTarget) + " km/h)");
                    }
                }
                default -> { // CCRB
                    if (targetSpeedsKmh.stream().anyMatch(v -> v <= 0.0)) {
                        throw new InvalidRequestException("CCRB: xe phía trước phải đang chạy (target_speeds_kmh > 0) rồi mới phanh");
                    }
                }
            }
            int count = variantCount();
            if (count > MAX_VARIANTS) {
                throw new InvalidRequestException((count == Integer.MAX_VALUE ? "Số" : count) + " biến thể vượt trần " + MAX_VARIANTS);
            }
            List<String> late = unreachable();
            if (!late.isEmpty()) {
                throw new InvalidRequestException("Xe ego không đuổi kịp xe phía trước trong " + g(Simulator.MAX_DURATION_S) + " s mô phỏng: "
                        + String.join("; ", late.subList(0, Math.min(5, late.size()))) + (late.size() > 5 ? " và " + (late.size() - 5) + " tổ hợp khác" : "")
                        + ". Giảm khoảng cách ban đầu hoặc tăng chênh lệch tốc độ.");
            }
            List<String> early = startsInsideAebZone();
            if (!early.isEmpty()) {
                throw new InvalidRequestException("Xe ego bắt đầu quá gần xe phía trước: TTC lúc bắt đầu phải từ " + g(MIN_START_TTC_S)
                        + " s (ngưỡng TTC mặc định " + g(AebParams.DEFAULT.ttcThreshold()) + " s + " + g(START_SETTLE_S)
                        + " s để xe ổn định sau khi xuất hiện), nếu không AEB phanh ngay đầu lượt: "
                        + String.join("; ", early.subList(0, Math.min(5, early.size()))) + (early.size() > 5 ? " và " + (early.size() - 5) + " tổ hợp khác" : "")
                        + ". Tăng khoảng cách ban đầu hoặc giảm chênh lệch tốc độ.");
            }
        }

        /** Thời gian đầu lượt để xe ổn định sau khi xuất hiện; cùng cửa sổ khởi tạo 0,5 s của dữ liệu cảm biến (CLAUDE.md mục 7.5, ADR-083). */
        public static final double START_SETTLE_S = 0.5;
        /**
         * TTC lúc bắt đầu tối thiểu của tổ hợp có xe trước trong làn (ADR-083): ngưỡng TTC mặc định + {@link #START_SETTLE_S}. Thấp hơn thì AEB quyết
         * định phanh trước khi xe ổn định; trên CARLA xe ego lúc đó còn lơ lửng sau khi xuất hiện và cú phanh cho giảm tốc giả (run 285: 29 m/s²).
         */
        public static final double MIN_START_TTC_S = AebParams.DEFAULT.ttcThreshold() + START_SETTLE_S;

        /**
         * Tổ hợp có xe trước trong làn ({@code lateral_overlap_pct} > 0) mà TTC lúc bắt đầu, khoảng cách / (v ego − v xe trước), dưới
         * {@link #MIN_START_TTC_S}. Xe trước ở làn bên (ca đo phanh oan) không xét.
         */
        public List<String> startsInsideAebZone() {
            List<String> out = new ArrayList<>();
            if (overlaps().stream().noneMatch(o -> o > 0)) {
                return out;
            }
            for (double ego : new TreeSet<>(egoSpeedsKmh)) {
                for (double target : new TreeSet<>(targetSpeedsKmh)) {
                    double closing = (ego - target) / 3.6;
                    if (closing <= 0) {
                        continue;
                    }
                    for (double dist : new TreeSet<>(initialDistancesM)) {
                        double ttc = dist / closing;
                        if (ttc < MIN_START_TTC_S - 1e-9) {
                            out.add(g(ego) + "/" + g(target) + " km/h cách " + g(dist) + " m (TTC lúc bắt đầu "
                                    + String.format(java.util.Locale.ROOT, "%.2f", ttc) + " s)");
                        }
                    }
                }
            }
            return out;
        }

        /**
         * Tổ hợp mà ego chạy đều không chạm đuôi xe trước trước khi hết thời gian mô phỏng (run TIMEOUT vô nghĩa). CCRB tính khi xe trước đã
         * dừng hẳn: quãng đuổi = khoảng cách + quãng xe trước đi được tới lúc dừng.
         */
        public List<String> unreachable() {
            List<String> out = new ArrayList<>();
            for (double ego : new TreeSet<>(egoSpeedsKmh)) {
                for (double target : new TreeSet<>(targetSpeedsKmh)) {
                    for (double dist : new TreeSet<>(initialDistancesM)) {
                        for (Double decel : decels()) {
                            double seconds = catchUpSeconds(ego, target, dist, decel);
                            if (seconds >= Simulator.MAX_DURATION_S) {
                                out.add(g(ego) + "/" + g(target) + " km/h cách " + g(dist) + " m" + (decel == null ? "" : ", phanh " + g(decel) + " m/s²")
                                        + (Double.isInfinite(seconds) ? " (không bao giờ tới)" : " (tới sau " + String.format(java.util.Locale.ROOT, "%.1f", seconds) + " s)"));
                            }
                        }
                    }
                }
            }
            return out;
        }

        static double catchUpSeconds(double egoKmh, double targetKmh, double distanceM, Double decelMps2) {
            double ego = egoKmh / 3.6;
            double target = targetKmh / 3.6;
            if (decelMps2 == null || decelMps2 >= 0) {
                return ego > target ? distanceM / (ego - target) : Double.POSITIVE_INFINITY;
            }
            double brakeStart = LeadVehicleCase.TARGET_BRAKE_START_S;
            double targetTravel = target * brakeStart + target * target / (2 * -decelMps2);
            return (distanceM + targetTravel) / ego; // chặn trên: coi như xe trước dừng ngay từ đầu quãng đuổi
        }

        @Override
        public int variantCount() {
            return variantProduct(new TreeSet<>(egoSpeedsKmh).size(), new TreeSet<>(targetSpeedsKmh).size(),
                    new TreeSet<>(initialDistancesM).size(), braking() ? new TreeSet<>(targetDecelsMps2).size() : 1,
                    new TreeSet<>(overlaps()).size(), new LinkedHashSet<>(weathers).size(), new LinkedHashSet<>(timesOfDay).size());
        }

        @Override
        public List<Map<String, Object>> grid() {
            List<Map<String, Object>> out = new ArrayList<>();
            List<Double> decelAxis = braking() ? new ArrayList<>(new TreeSet<>(targetDecelsMps2)) : decels();
            for (double ego : new TreeSet<>(egoSpeedsKmh)) {
                for (double target : new TreeSet<>(targetSpeedsKmh)) {
                    for (double dist : new TreeSet<>(initialDistancesM)) {
                        for (Double decel : decelAxis) {
                            for (double overlap : new TreeSet<>(overlaps())) {
                                for (String weather : new LinkedHashSet<>(weathers)) {
                                    for (String tod : new LinkedHashSet<>(timesOfDay)) {
                                        Map<String, Object> ir = Json.obj("motif", LEAD_MOTIF, "category", category, "ego_speed_kmh", ego,
                                                "target_speed_kmh", target, "initial_distance_m", dist);
                                        if (decel != null) {
                                            ir.put("target_decel_mps2", decel);
                                        }
                                        ir.put("lateral_overlap_pct", overlap);
                                        ir.put("weather", weather);
                                        ir.put("time_of_day", tod);
                                        out.add(ir);
                                    }
                                }
                            }
                        }
                    }
                }
            }
            return out;
        }

        @Override
        public Map<String, Object> parameterSpace() {
            Map<String, Object> space = Json.obj(
                    "ego_speed_kmh", new ArrayList<>(new TreeSet<>(egoSpeedsKmh)),
                    "target_speed_kmh", new ArrayList<>(new TreeSet<>(targetSpeedsKmh)),
                    "initial_distance_m", new ArrayList<>(new TreeSet<>(initialDistancesM)));
            if (braking()) {
                space.put("target_decel_mps2", new ArrayList<>(new TreeSet<>(targetDecelsMps2)));
            }
            space.put("lateral_overlap_pct", new ArrayList<>(new TreeSet<>(overlaps())));
            space.put("weather", new ArrayList<>(new LinkedHashSet<>(weathers)));
            space.put("time_of_day", new ArrayList<>(new LinkedHashSet<>(timesOfDay)));
            return space;
        }

        @Override
        public ScenarioRules.Point rulePoint(Map<String, Object> point) {
            return new ScenarioRules.Point(((Number) point.get("ego_speed_kmh")).doubleValue(), ((Number) point.get("target_speed_kmh")).doubleValue(),
                    ((Number) point.get("initial_distance_m")).doubleValue(), ((Number) point.get("lateral_overlap_pct")).doubleValue(),
                    point.get("target_decel_mps2") instanceof Number n ? n.doubleValue() : null, null);
        }
    }

    /** Biến thể thuộc nhóm xe phía trước (ADR-050)? */
    public static boolean isLeadVehicle(Map<String, Object> ir) {
        Object category = ir.get("category");
        return category != null && LeadVehicleCase.CATEGORIES.contains(category.toString());
    }

    /**
     * Nhãn tự suy. Người đi bộ: dừng ở lề → SAFE (phanh là phanh oan), băng qua làn → DANGEROUS. Xe phía trước: còn chồng lấn với xe ego
     * ({@code lateral_overlap_pct} > 0) → DANGEROUS, ở làn bên (≤ 0) → SAFE.
     */
    public static String autoRiskLabel(Map<String, Object> ir) {
        if (isLeadVehicle(ir)) {
            return !(ir.get("lateral_overlap_pct") instanceof Number n) || n.doubleValue() > 0 ? RISK_DANGEROUS : RISK_SAFE;
        }
        return Boolean.TRUE.equals(ir.get("stops_at_curb")) ? RISK_SAFE : RISK_DANGEROUS;
    }

    /** Nhãn đang dùng: nhãn sửa tay ({@code scenario_ir_json.risk_label}) nếu có, không thì nhãn tự suy. */
    public static String riskLabel(Map<String, Object> ir) {
        Object manual = ir.get("risk_label");
        return RISK_SAFE.equals(manual) || RISK_DANGEROUS.equals(manual) ? (String) manual : autoRiskLabel(ir);
    }

    public static boolean riskLabelManual(Map<String, Object> ir) {
        Object manual = ir.get("risk_label");
        return RISK_SAFE.equals(manual) || RISK_DANGEROUS.equals(manual);
    }

    /** Số biến thể theo nhãn, luôn đủ hai khoá. */
    public static Map<String, Object> riskCounts(List<Row> variants) {
        long safe = variants.stream().filter(v -> RISK_SAFE.equals(riskLabel(v.json("scenario_ir_json")))).count();
        return Json.obj(RISK_DANGEROUS, variants.size() - safe, RISK_SAFE, safe);
    }

    /** Giây từ đầu run tới khi mũi xe tới vạch băng ngang nếu chạy đều: {@code CrossingCase.crossingX() / v}. */
    static double arrivalSeconds(double egoSpeedKmh, double triggerDistanceM) {
        return triggerDistanceM / (egoSpeedKmh / 3.6) + Simulator.LEAD_TIME_S;
    }

    /** Tốc độ người đi bộ của một điểm lưới đổi sang km/h cho cột {@code target_speed_kmh} (IR giữ m/s). */
    static double targetSpeedKmh(Map<String, Object> point) {
        return Vs.round(((Number) point.get("pedestrian_speed_mps")).doubleValue() * 3.6, 2);
    }

    /** Python ``f"{x:g}"`` cho thông báo lỗi (bỏ ".0" ở số nguyên). */
    static String g(double x) {
        return x == Math.rint(x) && Math.abs(x) < 1e15 ? String.valueOf((long) x) : String.valueOf(x);
    }

    private final Db db;

    public FamilyService(Db db) {
        this.db = db;
    }

    /** Xóa họ chưa được sử dụng; giữ nguyên mọi run và dữ liệu nghiệp vụ phụ thuộc. */
    @Transactional
    public void deleteFamily(long projectId, long scenarioId) {
        // Giữ khóa trạng thái tới khi xóa xong: lưu trữ không thể chen sau kiểm tra ở request.
        Row project = db.first("""
                SELECT p.status, p.workspace_id, w.status AS workspace_status
                  FROM projects p LEFT JOIN workspaces w ON w.id = p.workspace_id
                 WHERE p.id = ? FOR UPDATE
                """, projectId);
        if (project == null) throw new NotFoundException("project");
        if (!"ACTIVE".equals(project.str("status"))
                || (!project.isNull("workspace_id") && !"ACTIVE".equals(project.str("workspace_status")))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Project hoặc workspace đang lưu trữ, chỉ có thể xem");
        }
        // Khóa họ trong suốt transaction để ngăn tạo bản hoặc tham chiếu mới đồng thời.
        if (db.first("SELECT id FROM scenarios WHERE id = ? AND project_id = ? FOR UPDATE", scenarioId, projectId) == null) {
            throw new NotFoundException("scenario family");
        }
        for (String table : List.of("simulation_runs", "analysis_results", "optimization_runs", "regression_tests")) {
            if (db.first("SELECT 1 AS used FROM " + table + " WHERE project_id = ? AND scenario_id = ? LIMIT 1", projectId, scenarioId) != null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "This scenario family has runs or related analysis, optimization or regression data and cannot be deleted");
            }
        }
        try {
            // GENERATED tham chiếu bản gốc bằng FK RESTRICT, nên xóa các con trước.
            db.update("DELETE FROM scenario_versions WHERE scenario_id = ? AND parent_version_id IS NOT NULL", scenarioId);
            db.update("DELETE FROM scenario_versions WHERE scenario_id = ?", scenarioId);
            db.update("DELETE FROM scenarios WHERE id = ? AND project_id = ?", scenarioId, projectId);
        } catch (DataIntegrityViolationException ex) {
            // Các ràng buộc DB là hàng rào cuối nếu có dữ liệu phụ thuộc khác / ghi đồng thời.
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This scenario family is in use and cannot be deleted", ex);
        }
    }

    /**
     * Tạo họ + bản gốc + toàn bộ biến thể trong **một** transaction.
     * ``origin`` (từ bước 1 "Sinh từ mô tả"): natural_language_input, llm_model, described.
     */
    @Transactional
    public Map<String, Object> createFamily(long projectId, FamilyDefinition spec, long userId, Map<String, Object> origin) {
        spec.validate();
        String nlText = origin == null ? "" : String.valueOf(origin.getOrDefault("natural_language_input", "")).trim();
        if ("null".equals(nlText)) {
            nlText = "";
        }
        LocalDateTime ts = Vs.now();
        if (db.first("SELECT id FROM projects WHERE id = ?", projectId) == null) {
            throw new NotFoundException("project");
        }
        checkRules(spec);
        String code = nextCode(projectId);
        long scenarioId = db.insert(
                "INSERT INTO scenarios (project_id, category, code, name, description, created_by_user_id, created_date, updated_at) VALUES (?,?,?,?,?,?,?,?)",
                projectId, spec.category(), code, familyName(projectId, spec.name(), code, spec),
                spec.description() == null || spec.description().isEmpty() ? null : spec.description(), userId, ts, ts);

        Map<String, Object> baseIr = baseIr(spec);
        if (!nlText.isEmpty() && origin.get("described") != null) {
            baseIr.put("described", origin.get("described"));
        }
        Object llmModel = nlText.isEmpty() || origin.get("llm_model") == null || String.valueOf(origin.get("llm_model")).isEmpty()
                ? null : origin.get("llm_model");
        long baseId = insertBase(scenarioId, 1, nlText.isEmpty() ? "MANUAL" : "NATURAL_LANGUAGE", nlText.isEmpty() ? null : nlText,
                llmModel, baseIr, spec.targetType(), nlText.isEmpty() ? "Family definition (parameter space)" : "Family from natural-language description",
                userId, ts);
        insertVariants(scenarioId, 2, baseId, spec, userId, ts);
        return Json.obj("scenario_id", scenarioId, "code", code, "base_version_id", baseId, "version", 1, "variants", spec.variantCount());
    }

    /**
     * Sửa tay nhãn tập thử của một biến thể (DANGEROUS / SAFE), hoặc AUTO để quay về nhãn tự suy. Nhãn nằm trong
     * {@code scenario_ir_json} nên run tạo sau đó chép theo vào {@code run_config_json}; run đã có giữ cấu hình lúc chạy.
     */
    @Transactional
    /**
     * Thiết lập "chạy kèm lượt AEB tắt" của họ ({@code scenarios.run_aeb_off}, ADR-055): mặc định cho mọi lần chạy baseline của họ,
     * kể cả chạy ngay khi tạo / sửa họ. Họ không tồn tại hoặc DB chưa có cột (chưa chạy migration 039) thì coi là bật.
     */
    public boolean runAebOff(long projectId, long scenarioId) {
        Row row = db.first("SELECT * FROM scenarios WHERE id = ? AND project_id = ?", scenarioId, projectId);
        return row == null || !Boolean.FALSE.equals(row.boolOrNull("run_aeb_off"));
    }

    @Transactional
    public Map<String, Object> setRunAebOff(long projectId, long scenarioId, boolean runAebOff) {
        if (db.update("UPDATE scenarios SET run_aeb_off = ? WHERE id = ? AND project_id = ?", runAebOff, scenarioId, projectId) == 0) {
            throw new NotFoundException("scenario");
        }
        return Json.obj("scenario_id", scenarioId, "run_aeb_off", runAebOff);
    }

    public Map<String, Object> setRiskLabel(long projectId, long scenarioId, long variantId, String label) {
        if (!List.of(RISK_DANGEROUS, RISK_SAFE, RISK_AUTO).contains(label)) {
            throw new InvalidRequestException("Nhãn phải là " + RISK_DANGEROUS + ", " + RISK_SAFE + " hoặc " + RISK_AUTO);
        }
        Row variant = db.first("SELECT v.id FROM scenario_versions v JOIN scenarios s ON s.id = v.scenario_id "
                + "WHERE v.id = ? AND v.scenario_id = ? AND s.project_id = ? AND v.source = 'GENERATED'", variantId, scenarioId, projectId);
        if (variant == null) {
            throw new NotFoundException("variant");
        }
        if (RISK_AUTO.equals(label)) {
            db.update("UPDATE scenario_versions SET scenario_ir_json = JSON_REMOVE(scenario_ir_json, '$.risk_label') WHERE id = ?", variantId);
        } else {
            db.update("UPDATE scenario_versions SET scenario_ir_json = JSON_SET(scenario_ir_json, '$.risk_label', ?) WHERE id = ?", label, variantId);
        }
        Map<String, Object> ir = db.first("SELECT scenario_ir_json FROM scenario_versions WHERE id = ?", variantId).json("scenario_ir_json");
        return Json.obj("scenario_version_id", variantId, "risk_label", riskLabel(ir), "auto_label", autoRiskLabel(ir),
                "manual", riskLabelManual(ir));
    }

    /** Run chưa xong của họ: còn run thì chưa cho tạo bản mới (kết quả đang chạy thuộc bộ biến thể cũ). */
    static final List<String> UNFINISHED_RUN_STATUSES = List.of("PENDING", "RUNNING", "PAUSED");

    /**
     * Sửa họ = tạo bản gốc mới (v2, v3…) với không gian tham số mới và bộ biến thể mới, trong **một** transaction. Bản cũ, biến thể
     * cũ và run của chúng giữ nguyên (baseline cũ vẫn tái lập được); từ đây chạy cơ sở / regression / tối ưu dùng bộ biến thể mới
     * vì chúng đều lấy {@link #latestBaseVersionId}. Chặn khi họ còn run chưa xong hoặc không gian tham số không đổi.
     */
    @Transactional
    public Map<String, Object> createVersion(long projectId, long scenarioId, FamilyDefinition spec, long userId) {
        spec.validate();
        // Khoá dòng họ: hai người sửa cùng lúc không lấy trùng version_no.
        Row scenario = db.first("SELECT id, code FROM scenarios WHERE id = ? AND project_id = ? FOR UPDATE", scenarioId, projectId);
        if (scenario == null) {
            throw new NotFoundException("scenario");
        }
        Object category = db.scalar("SELECT category FROM scenarios WHERE id = ?", scenarioId);
        if (category != null && !spec.category().equals(category.toString())) {
            // Một họ = một category (ADR-050): regression / tối ưu chỉ so cùng loại tình huống.
            throw new InvalidRequestException("Họ " + scenario.str("code") + " thuộc category " + category + "; bản mới phải cùng category, nhận "
                    + spec.category());
        }
        String code = scenario.str("code");
        Object unfinished = db.scalar("SELECT COUNT(*) FROM simulation_runs WHERE scenario_id = ? AND status IN ('"
                + String.join("','", UNFINISHED_RUN_STATUSES) + "')", scenarioId);
        long busy = unfinished == null ? 0 : ((Number) unfinished).longValue();
        if (busy > 0) {
            throw new InvalidRequestException("Họ " + code + " còn " + busy + " lượt chạy đang chờ / đang chạy; đợi chạy xong hoặc hủy rồi mới sửa");
        }
        Row current = db.first("SELECT scenario_ir_json FROM scenario_versions WHERE id = ?", latestBaseVersionId(scenarioId));
        if (sameSpace(spec.parameterSpace(), Json.asMap(current.json("scenario_ir_json").get("parameter_space")))) {
            throw new InvalidRequestException("Không gian tham số không đổi so với bản hiện hành; sửa ít nhất một giá trị rồi mới tạo bản mới");
        }
        checkRules(spec);
        LocalDateTime ts = Vs.now();
        Object maxNo = db.scalar("SELECT MAX(version_no) FROM scenario_versions WHERE scenario_id = ?", scenarioId);
        int next = (maxNo == null ? 0 : ((Number) maxNo).intValue()) + 1;
        long baseId = insertBase(scenarioId, next, "MANUAL", null, null, baseIr(spec), spec.targetType(),
                "Edited parameter space (new family version)", userId, ts);
        insertVariants(scenarioId, next + 1, baseId, spec, userId, ts);
        if (spec.description() != null && !spec.description().isBlank()) {
            db.update("UPDATE scenarios SET description = ?, updated_at = ? WHERE id = ?", spec.description().strip(), ts, scenarioId);
        } else {
            db.update("UPDATE scenarios SET updated_at = ? WHERE id = ?", ts, scenarioId);
        }
        return Json.obj("scenario_id", scenarioId, "code", code, "base_version_id", baseId, "version", baseVersions(scenarioId).size(),
                "variants", spec.variantCount());
    }

    /** So hai không gian tham số theo giá trị (JSON đọc lại có thể trả 40 thay vì 40.0). */
    static boolean sameSpace(Map<String, Object> a, Map<String, Object> b) {
        return normalized(a).equals(normalized(b));
    }

    private static Map<String, List<Object>> normalized(Map<String, Object> space) {
        Map<String, List<Object>> out = new java.util.TreeMap<>();
        space.forEach((axis, values) -> out.put(axis, Json.asList(values).stream()
                .map(v -> v instanceof Number n ? (Object) n.doubleValue() : v).toList()));
        return out;
    }

    /** Luật theo category kiểm trước khi ghi gì (DB không biết category nào cần cột nào). */
    private static void checkRules(FamilyDefinition spec) {
        for (Map<String, Object> point : spec.grid()) {
            ScenarioRules.check(spec.category(), spec.targetType(), spec.rulePoint(point));
        }
    }

    /** IR của bản gốc. Họ người đi bộ giữ đúng dạng cũ {motif, parameter_space}; họ khác thêm category. */
    private static Map<String, Object> baseIr(FamilyDefinition spec) {
        if (spec instanceof LeadFamilySpec) {
            return Json.obj("motif", LEAD_MOTIF, "category", spec.category(), "parameter_space", spec.parameterSpace());
        }
        return Json.obj("motif", MOTIF, "parameter_space", spec.parameterSpace());
    }

    /** Bản gốc giữ không gian tham số trong IR; ego / thời tiết / giờ nhận giá trị giữ chỗ (DEFAULT) của bản chuẩn (TD-43). */
    private long insertBase(long scenarioId, int versionNo, String source, String nlText, Object llmModel, Map<String, Object> baseIr,
                            String targetType, String statusMessage, long userId, LocalDateTime ts) {
        return db.insert(
                "INSERT INTO scenario_versions (scenario_id, version_no, source, natural_language_input, llm_model, scenario_ir_json, "
                        + "target_type, max_duration_s, map_name, validation_status, status_message, created_by_user_id, created_date) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                scenarioId, versionNo, source, nlText, llmModel, baseIr, targetType, RunService.MAX_DURATION_S, DEFAULT_MAP, "VALID",
                statusMessage, userId, ts);
    }

    /**
     * Cột lọc của biến thể = đúng điểm lưới trong IR (IR vẫn tính bằng m/s; cột target_speed_kmh = m/s × 3,6); ma sát suy từ thời
     * tiết như bộ động học. {@code version_no} nối tiếp từ {@code firstNo}.
     */
    private void insertVariants(long scenarioId, int firstNo, long baseId, FamilyDefinition spec, long userId, LocalDateTime ts) {
        if (spec instanceof LeadFamilySpec) {
            insertLeadVariants(scenarioId, firstNo, baseId, spec, userId, ts);
            return;
        }
        List<Object[]> rows = new ArrayList<>();
        int index = firstNo;
        for (Map<String, Object> ir : spec.grid()) {
            rows.add(new Object[]{scenarioId, index++, "GENERATED", baseId, ir, TARGET_TYPE, ir.get("ego_speed_kmh"), targetSpeedKmh(ir),
                    ir.get("trigger_distance_m"), ir.get("stops_at_curb"), ir.get("weather"), ir.get("time_of_day"),
                    Vs.WEATHER_FRICTION.getOrDefault((String) ir.get("weather"), 1.0), RunService.MAX_DURATION_S, DEFAULT_MAP, "VALID",
                    userId, ts});
        }
        db.batchInsert(
                "INSERT INTO scenario_versions (scenario_id, version_no, source, parent_version_id, scenario_ir_json, target_type, "
                        + "ego_speed_kmh, target_speed_kmh, trigger_distance_m, stops_at_curb, weather, time_of_day, road_friction, "
                        + "max_duration_s, map_name, validation_status, created_by_user_id, created_date) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                rows);
    }

    /** Biến thể xe phía trước: cột target/initial/overlap/decel lấy thẳng từ điểm lưới; trigger_distance_m, stops_at_curb để NULL. */
    private void insertLeadVariants(long scenarioId, int firstNo, long baseId, FamilyDefinition spec, long userId, LocalDateTime ts) {
        List<Object[]> rows = new ArrayList<>();
        int index = firstNo;
        for (Map<String, Object> ir : spec.grid()) {
            rows.add(new Object[]{scenarioId, index++, "GENERATED", baseId, ir, spec.targetType(), ir.get("ego_speed_kmh"), ir.get("target_speed_kmh"),
                    ir.get("initial_distance_m"), ir.get("lateral_overlap_pct"), ir.get("target_decel_mps2"), ir.get("weather"), ir.get("time_of_day"),
                    Vs.WEATHER_FRICTION.getOrDefault((String) ir.get("weather"), 1.0), RunService.MAX_DURATION_S, DEFAULT_MAP, "VALID", userId, ts});
        }
        db.batchInsert(
                "INSERT INTO scenario_versions (scenario_id, version_no, source, parent_version_id, scenario_ir_json, target_type, "
                        + "ego_speed_kmh, target_speed_kmh, initial_distance_m, lateral_overlap_pct, target_decel_mps2, stops_at_curb, weather, time_of_day, "
                        + "road_friction, max_duration_s, map_name, validation_status, created_by_user_id, created_date) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,NULL,?,?,?,?,?,?,?,?)",
                rows);
    }

    private String nextCode(long projectId) {
        Set<String> taken = new LinkedHashSet<>();
        for (Row r : db.list("SELECT code FROM scenarios WHERE project_id = ?", projectId)) {
            taken.add(r.str("code"));
        }
        if (!taken.contains("PX")) {
            return "PX";
        }
        int n = 2;
        while (taken.contains("PX" + n)) {
            n++;
        }
        return "PX" + n;
    }

    /** ``scenarios`` UNIQUE (project_id, name): tên đã có thì thêm mã họ, như migration 005. */
    private String familyName(long projectId, String rawName, String code, FamilyDefinition spec) {
        String name = rawName == null ? "" : rawName.strip();
        name = name.length() > 150 ? name.substring(0, 150) : name;
        if (name.isEmpty()) {
            name = spec instanceof LeadFamilySpec ? LEAD_MOTIF_NAME + " " + spec.category() : MOTIF_NAME;
        }
        boolean taken = db.first("SELECT id FROM scenarios WHERE project_id = ? AND name = ?", projectId, name) != null;
        return taken ? (name.length() > 140 ? name.substring(0, 140) : name) + " (" + code + ")" : name;
    }

    /** Các bản gốc của họ theo thứ tự tạo: phần tử thứ i là bản v(i+1). */
    public List<Row> baseVersions(long scenarioId) {
        return db.list("SELECT * FROM scenario_versions WHERE scenario_id = ? AND source != 'GENERATED' ORDER BY id", scenarioId);
    }

    /** Bản gốc mới nhất của họ — bộ biến thể đang dùng là con của nó. */
    public long latestBaseVersionId(long scenarioId) {
        Object base = db.scalar("SELECT MAX(id) FROM scenario_versions WHERE scenario_id = ? AND source != 'GENERATED'", scenarioId);
        if (base == null) {
            throw new NotFoundException("scenario base version");
        }
        return ((Number) base).longValue();
    }

    public List<Row> variantsOf(long baseVersionId) {
        return db.list("SELECT * FROM scenario_versions WHERE parent_version_id = ? ORDER BY version_no", baseVersionId);
    }

    /** Chỉ id các biến thể (theo version_no) — cho màn chỉ cần đếm, khỏi kéo IR của từng biến thể. */
    public List<Long> variantIdsOf(long baseVersionId) {
        return db.list("SELECT id FROM scenario_versions WHERE parent_version_id = ? ORDER BY version_no", baseVersionId)
                .stream().map(r -> r.lng("id")).toList();
    }

    /** Bản đồ id -> dòng, giữ thứ tự version_no. */
    public Map<Long, Row> variantsById(long baseVersionId) {
        Map<Long, Row> out = new LinkedHashMap<>();
        for (Row v : variantsOf(baseVersionId)) {
            out.put(v.lng("id"), v);
        }
        return out;
    }
}
