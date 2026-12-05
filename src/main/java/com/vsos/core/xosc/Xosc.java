package com.vsos.core.xosc;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import com.vsos.core.aeb.AebParams;
import com.vsos.core.bridge.Bundle;
import com.vsos.core.common.Py;

/**
 * OpenSCENARIO của VehicSim: đọc metadata {@code vs_*} và profile thời gian từ file {@code .xosc} — port 1:1 từ {@code read_xosc} / {@code read_profile} của
 * {@code worker/openscenario_export.py} (ADR-042), kể cả thông báo lỗi. XML là cảnh thực thi; {@code ParameterDeclarations} giữ seed/AEB/xe/nguồn để controller
 * tái dùng đúng lõi của dự án.
 */
public final class Xosc {

    /**
     * v17 hiện hành (05/12/2026, ADR-084): như v16 nhưng controller xe ego và xe phía trước có thuộc tính {@code speed_hold = horizontal}: adapter giữ
     * tốc độ bằng cách đặt lại vận tốc ngang mỗi tick, để trọng lực và giảm xóc tác dụng, thay cho {@code enable_constant_velocity} theo trục xe (làm xe
     * lơ lửng 0,2 m sau khi ScenarioRunner đặt xe, TD-70). Lõi chấm và luật không đổi.
     */
    public static final String FORMAT = "vehicsim.xosc/v17";
    public static final String SIMULATOR_SUFFIX = "-xosc17";
    /** v16 (25/11/2026, ADR-066): như v15 nhưng va chạm người đi bộ phải được cảm biến va chạm CARLA xác nhận. Xe giữ tốc độ bằng {@code enable_constant_velocity}. */
    public static final String V16_FORMAT = "vehicsim.xosc/v16";
    public static final String V16_SIMULATOR_SUFFIX = "-xosc16";
    /**
     * v15 (23/11/2026, ADR-062): như v14 nhưng bỏ khởi hành sớm của người đi bộ ({@code DistanceCondition} = khoảng kích hoạt + nửa xe) vì bộ động học 1.4 đã
     * cho người tăng tốc dần như CARLA; bù pha tăng lực riêng Patrol 0,11 s / Sprinter 0,17 s (ADR-063). Đi cùng {@code vehicsim-kinematic-1.4}.
     */
    public static final String V15_FORMAT = "vehicsim.xosc/v15";
    public static final String V15_SIMULATOR_SUFFIX = "-xosc15";
    /**
     * v14 (23/11/2026, ADR-061): như v13 nhưng Patrol / Sprinter cũng được bù pha tăng lực (ADR-056). File giống v13 trừ {@code vs_format}; e-tron, Model 3
     * và xe chưa có bảng ra số giống v13.
     */
    public static final String V14_FORMAT = "vehicsim.xosc/v14";
    public static final String V14_SIMULATOR_SUFFIX = "-xosc14";
    /**
     * v13 (22/11/2026, ADR-059, ADR-060): như v12 nhưng Model 3 / Patrol / Sprinter đã hiệu chuẩn (migration 016) có bảng bàn đạp theo tốc độ như e-tron;
     * xe có bảng chuyển sang đặt tốc độ từ điểm dừng gấp đo được theo bàn đạp (thay 6 m/s) và khôi phục khâu bù theo giảm tốc đo. File giống v12 trừ
     * {@code vs_format}.
     */
    public static final String V13_FORMAT = "vehicsim.xosc/v13";
    public static final String V13_SIMULATOR_SUFFIX = "-xosc13";
    /**
     * v12 (22/11/2026, ADR-058): như v11 nhưng phanh tác dụng đúng mốc (không trễ do cộng dồn số thực) và xe có bảng bàn đạp đổi lệnh ra bàn đạp thuần
     * feed-forward (bỏ khâu bù 0,05 × sai số, nguyên nhân làm giảm tốc vọt ≥ 9,81 m/s² ở ~40 km/h). File giống v11 trừ {@code vs_format}.
     */
    public static final String V12_FORMAT = "vehicsim.xosc/v12";
    public static final String V12_SIMULATOR_SUFFIX = "-xosc12";
    /**
     * v11 (22/11/2026, ADR-057): như v10 nhưng hành lang AEB "trong đường đi" theo bề rộng của xe chạy thay cho 1,93 m cố định (e-tron). File giống
     * v10 trừ {@code vs_format}; xe rộng 1,93 m ra số giống v10.
     */
    public static final String V11_FORMAT = "vehicsim.xosc/v11";
    public static final String V11_SIMULATOR_SUFFIX = "-xosc11";
    /**
     * v10 (22/11/2026, ADR-056): như v9 nhưng xe đã hiệu chuẩn bàn đạp (e-tron) được bù pha tăng lực: trong lúc lệnh giảm tốc đang tăng, bàn đạp lấy
     * theo lệnh của {@code CarlaSession.RAMP_LEAD_S} giây sau, vì CARLA đạt lực phanh muộn hơn bàn đạp ~0,05 s. Hành lang AEB còn 1,93 m cho mọi xe.
     */
    public static final String V10_FORMAT = "vehicsim.xosc/v10";
    public static final String V10_SIMULATOR_SUFFIX = "-xosc10";
    /**
     * v9 (ADR-055, ADR-043 giai đoạn 2): như v8 nhưng AEB của ca người đi bộ trên CARLA nhận perception từ radar ({@code RadarTracker}) thay vì ground
     * truth. Xe phía trước (ADR-050) vẫn dùng ground truth. Chưa bù pha tăng lực. Backend không tạo / chạy lại run bằng profile này, không ghép với v10.
     */
    public static final String V9_FORMAT = "vehicsim.xosc/v9";
    public static final String V9_SIMULATOR_SUFFIX = "-xosc9";
    /**
     * v8 (19/11/2026, ADR-054): như v7 nhưng xe đã hiệu chuẩn bàn đạp (e-tron) đổi lệnh giảm tốc ra bàn đạp theo bảng đo được thay cho giả định
     * tuyến tính; AEB còn dùng ground truth. Backend không tạo / chạy lại run bằng profile này và không ghép với v9.
     */
    public static final String V8_FORMAT = "vehicsim.xosc/v8";
    public static final String V8_SIMULATOR_SUFFIX = "-xosc8";
    /** Bước mô phỏng 0,01 s (100 Hz, kế hoạch 20/10 D3, từ v3); perception/quyết định AEB vẫn theo chu kỳ cảm biến 0,05 s. */
    public static final double STEP_S = 0.01;
    /**
     * v7 (15/11/2026, ADR-053): như v6 nhưng dưới 6 m/s adapter đặt tốc độ xe theo mức giảm tốc AEB (đã kẹp μ·g) thay cho cú dừng gấp ~24 m/s²;
     * bàn đạp còn giả định tuyến tính. Backend không tạo / chạy lại run bằng profile này và không ghép với v9.
     */
    public static final String V7_FORMAT = "vehicsim.xosc/v7";
    public static final String V7_SIMULATOR_SUFFIX = "-xosc7";
    /** v6 (15/11/2026, ADR-052): lệnh giảm tốc ra bàn đạp kẹp ở μ·g, cú dừng gấp dưới 6 m/s của CARLA còn nguyên. */
    public static final String V6_FORMAT = "vehicsim.xosc/v6";
    public static final String V6_SIMULATOR_SUFFIX = "-xosc6";
    /** v5 (08/11/2026, ADR-051): mô-men phanh đã hiệu chuẩn; từ 11/11 thời tiết preset và a_avail theo phanh đo được; chưa kẹp μ·g. */
    public static final String V5_FORMAT = "vehicsim.xosc/v5";
    public static final String V5_SIMULATOR_SUFFIX = "-xosc5";
    /** v4 (23/10/2026, TD-47): như v5 nhưng không ép mô-men phanh (CARLA phanh hết cỡ ~4 m/s², TD-17); chỉ còn để chạy lại bằng chứng cũ ngoài web. */
    public static final String V4_FORMAT = "vehicsim.xosc/v4";
    public static final String V4_SIMULATOR_SUFFIX = "-xosc4";
    /** v3: như v4 nhưng người "dừng ở lề" đi tiếp vào làn (TD-47); chỉ còn để chạy lại bằng chứng cũ ngoài web. */
    public static final String V3_FORMAT = "vehicsim.xosc/v3";
    public static final String V3_SIMULATOR_SUFFIX = "-xosc3";
    /** Tham số (bỏ tiền tố {@code vs_}) mang mô-men phanh mọi bánh của xe đã hiệu chuẩn (v5). */
    public static final String WHEEL_BRAKE_TORQUE = "physics_wheel_max_brake_torque";
    public static final double PERCEPTION_PERIOD_S = 0.05;
    /** v2 (20 Hz) chỉ còn để chạy lại bằng chứng cũ ngoài web; backend không tạo run mới bằng profile này và không ghép với v3. */
    public static final String LEGACY_FORMAT = "vehicsim.xosc/v2";
    public static final String LEGACY_SIMULATOR_SUFFIX = "-xosc2";
    public static final double LEGACY_STEP_S = 0.05;
    public static final List<String> SOURCE_KEYS = List.of("run_id", "scenario_id", "scenario_version_id", "aeb_version_id", "carla_vehicle_model_id");

    private static final Pattern FLOAT = Pattern.compile("[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?");
    private static final Pattern INTEGER = Pattern.compile("[+-]?\\d+");

    private Xosc() {
    }

    /** (hậu tố định danh simulator, bước mô phỏng s, chu kỳ perception s) theo định dạng của file. */
    public record Profile(String suffix, double stepS, double perceptionPeriodS) {
    }

    /** Mọi {@code ParameterDeclaration} của file, bỏ tiền tố {@code vs_}, giữ thứ tự khai báo. */
    public static Map<String, String> parameters(String xml) {
        Document doc;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            doc = builder.parse(new InputSource(new StringReader(xml)));
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new Bundle.BundleError("File .xosc không phải XML hợp lệ: " + e.getMessage());
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (Node child = doc.getDocumentElement().getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element declarations && declarations.getTagName().equals("ParameterDeclarations")) {
                for (Node p = declarations.getFirstChild(); p != null; p = p.getNextSibling()) {
                    if (p instanceof Element param && param.getTagName().equals("ParameterDeclaration")) {
                        String name = param.getAttribute("name");
                        values.put(name.startsWith("vs_") ? name.substring(3) : name, param.getAttribute("value"));
                    }
                }
            }
        }
        return values;
    }

    public static Map<String, String> parameters(Path file) {
        return parameters(readFile(file));
    }

    private static String readFile(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new Bundle.BundleError("Không đọc được file .xosc: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ hành vi float()/int() của Python, kèm thông báo lỗi

    /** {@code KeyError} của Python khi thiếu khóa: {@code str(KeyError('x'))} = {@code 'x'}. */
    private static final class MissingKey extends RuntimeException {
        MissingKey(String key) {
            super(Py.repr(key));
        }
    }

    private static String need(Map<String, String> values, String key) {
        String v = values.get(key);
        if (v == null) {
            throw new MissingKey(key);
        }
        return v;
    }

    private static double pyFloat(String raw) {
        String t = raw.strip();
        String lower = t.toLowerCase(java.util.Locale.ROOT);
        switch (lower.startsWith("+") || lower.startsWith("-") ? lower.substring(1) : lower) {
            case "nan":
                return Double.NaN;
            case "inf", "infinity":
                return lower.startsWith("-") ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
            default:
                break;
        }
        if (!FLOAT.matcher(t).matches()) {
            throw new NumberFormatException("could not convert string to float: " + Py.repr(raw));
        }
        return Double.parseDouble(t);
    }

    private static long pyInt(String raw) {
        String t = raw.strip();
        if (!INTEGER.matcher(t).matches()) {
            throw new NumberFormatException("invalid literal for int() with base 10: " + Py.repr(raw));
        }
        BigInteger big = new BigInteger(t.startsWith("+") ? t.substring(1) : t);
        if (big.bitLength() > 63) {
            throw new NumberFormatException("seed ngoài khoảng 64 bit: " + Py.repr(raw));
        }
        return big.longValue();
    }

    private static double num(Map<String, String> values, String key) {
        return pyFloat(need(values, key));
    }

    // ------------------------------------------------------------------ đọc

    public static Bundle.RunSpec read(Path file) {
        return read(readFile(file));
    }

    /** {@code .xosc} → {@link Bundle.RunSpec}, qua cùng bộ kiểm của bundle (khoảng giá trị, tham số AEB, vật lý xe). */
    public static Bundle.RunSpec read(String xml) {
        Map<String, String> values = parameters(xml);
        String format = values.get("format");
        if ("vehicsim.xosc/v1".equals(format)) {
            throw new Bundle.BundleError("File .xosc v1 có hướng đi bộ cũ; cần xuất lại từ web để chạy người đi bộ băng ngang đường");
        }
        if (!FORMAT.equals(format) && !V16_FORMAT.equals(format) && !V15_FORMAT.equals(format) && !V14_FORMAT.equals(format) && !V13_FORMAT.equals(format) && !V12_FORMAT.equals(format) && !V11_FORMAT.equals(format) && !V10_FORMAT.equals(format) && !V9_FORMAT.equals(format) && !V8_FORMAT.equals(format) && !V7_FORMAT.equals(format) && !V6_FORMAT.equals(format) && !V5_FORMAT.equals(format)
                && !V4_FORMAT.equals(format) && !V3_FORMAT.equals(format)
                && !LEGACY_FORMAT.equals(format)) {
            throw new Bundle.BundleError("Cần file .xosc VehicSim xuất từ web (thiếu vs_format)");
        }
        try {
            Map<String, Object> variant = new LinkedHashMap<>();
            if (values.containsKey("category")) {
                // Xe phía trước (ADR-050): trường rỗng = không đặt (decel ngoài CCRb, overlap mặc định 100).
                variant.put("category", values.get("category"));
                for (String key : List.of("ego_speed_kmh", "target_speed_kmh", "initial_distance_m")) {
                    variant.put(key, num(values, key));
                }
                for (String key : List.of("target_decel_mps2", "lateral_overlap_pct")) {
                    variant.put(key, need(values, key).isEmpty() ? null : (Object) num(values, key));
                }
            } else {
                for (String key : List.of("ego_speed_kmh", "trigger_distance_m", "pedestrian_speed_mps")) {
                    variant.put(key, num(values, key));
                }
            }
            variant.put("friction", need(values, "friction").isEmpty() ? null : (Object) num(values, "friction"));
            if (!values.containsKey("category")) {
                variant.put("stops_at_curb", need(values, "stops_at_curb").equals("true"));
            }
            variant.put("weather", need(values, "weather"));
            variant.put("time_of_day", need(values, "time_of_day"));

            Map<String, Object> physics = new LinkedHashMap<>();
            for (String key : List.of("mass", "drag_coefficient")) {
                if (values.containsKey("physics_" + key)) {
                    physics.put(key, num(values, "physics_" + key));
                }
            }
            Map<String, Object> center = new LinkedHashMap<>();
            for (String key : List.of("x", "y", "z")) {
                if (values.containsKey("center_of_mass_" + key)) {
                    center.put(key, num(values, "center_of_mass_" + key));
                }
            }
            if (!center.isEmpty()) {
                physics.put("center_of_mass", center);
            }
            if (values.containsKey(WHEEL_BRAKE_TORQUE)) {  // v5, xe đã hiệu chuẩn (ADR-051): một giá trị cho mọi bánh
                Map<String, Object> wheels = new LinkedHashMap<>();
                wheels.put("max_brake_torque", num(values, WHEEL_BRAKE_TORQUE));
                physics.put("wheels", wheels);
            }
            Map<String, Object> source = new LinkedHashMap<>();
            for (String key : SOURCE_KEYS) {
                if (values.containsKey(key)) {
                    source.put(key, pyInt(values.get(key)));
                }
            }
            if (values.containsKey("source_simulator")) {
                source.put("simulator", values.get("source_simulator"));
            }
            // Thứ tự đánh giá như dict literal của bản Python (seed, rồi nhãn AEB, rồi tham số AEB, rồi xe) để khi có nhiều lỗi thì báo cùng lỗi đầu tiên.
            long seed = pyInt(need(values, "seed"));
            Map<String, Object> aeb = new LinkedHashMap<>();
            String label = need(values, "aeb_label");
            aeb.put("label", label.isEmpty() ? null : label);
            Map<String, Object> aebParams = new LinkedHashMap<>();
            for (String code : AebParams.CODES) {
                aebParams.put(code, num(values, code));
            }
            aeb.put("params", aebParams);

            Map<String, Object> vehicle = new LinkedHashMap<>();
            String name = need(values, "vehicle_name");
            vehicle.put("name", name.isEmpty() ? null : name);
            for (String key : List.of("length_m", "width_m", "max_brake_decel_mps2")) {
                vehicle.put(key, num(values, "vehicle_" + key));
            }
            Map<String, Object> carla = new LinkedHashMap<>();
            if (need(values, "carla_configured").equals("true")) {
                carla.put("blueprint", need(values, "blueprint"));
                carla.put("physics", physics);
                Map<String, Object> dimensions = new LinkedHashMap<>();
                for (String key : List.of("height_m", "wheelbase_m")) {
                    if (values.containsKey("dimension_" + key)) {
                        dimensions.put(key, num(values, "dimension_" + key));
                    }
                }
                carla.put("dimensions", dimensions);
                if (values.containsKey(Bundle.FULL_BRAKE_DECEL)) {
                    carla.put(Bundle.FULL_BRAKE_DECEL, num(values, Bundle.FULL_BRAKE_DECEL));
                }
            }
            vehicle.put("carla", carla);

            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("variant", variant);
            doc.put("seed", seed);
            doc.put("source", source);
            doc.put("aeb", aeb);
            doc.put("vehicle", vehicle);
            if (values.containsKey(com.vsos.core.simulation.AebMode.KEY)) {
                doc.put(com.vsos.core.simulation.AebMode.KEY, values.get(com.vsos.core.simulation.AebMode.KEY));
            }
            return Bundle.readSpec(doc);
        } catch (MissingKey | NumberFormatException | Bundle.BundleError e) { // BundleError là ValueError của Python: bị bọc như bản gốc
            throw new Bundle.BundleError("Metadata .xosc không hợp lệ: " + e.getMessage());
        }
    }

    public static Profile profile(Path file) {
        return profile(readFile(file));
    }

    public static Profile profile(String xml) {
        Map<String, String> values = parameters(xml);
        if (LEGACY_FORMAT.equals(values.get("format"))) {
            return new Profile(LEGACY_SIMULATOR_SUFFIX, LEGACY_STEP_S, LEGACY_STEP_S);
        }
        String format = values.get("format");
        String suffix = FORMAT.equals(format) ? SIMULATOR_SUFFIX
                : V16_FORMAT.equals(format) ? V16_SIMULATOR_SUFFIX
                : V15_FORMAT.equals(format) ? V15_SIMULATOR_SUFFIX
                : V14_FORMAT.equals(format) ? V14_SIMULATOR_SUFFIX
                : V13_FORMAT.equals(format) ? V13_SIMULATOR_SUFFIX
                : V12_FORMAT.equals(format) ? V12_SIMULATOR_SUFFIX
                : V11_FORMAT.equals(format) ? V11_SIMULATOR_SUFFIX
                : V10_FORMAT.equals(format) ? V10_SIMULATOR_SUFFIX
                : V9_FORMAT.equals(format) ? V9_SIMULATOR_SUFFIX
                : V8_FORMAT.equals(format) ? V8_SIMULATOR_SUFFIX
                : V7_FORMAT.equals(format) ? V7_SIMULATOR_SUFFIX
                : V6_FORMAT.equals(format) ? V6_SIMULATOR_SUFFIX
                : V5_FORMAT.equals(format) ? V5_SIMULATOR_SUFFIX
                : V4_FORMAT.equals(format) ? V4_SIMULATOR_SUFFIX
                : V3_FORMAT.equals(format) ? V3_SIMULATOR_SUFFIX : null;
        if (suffix == null) {
            throw new Bundle.BundleError("Cần file .xosc VehicSim xuất từ web (thiếu vs_format)");
        }
        double step;
        double period;
        try {
            step = num(values, "fixed_delta_seconds");
            period = num(values, "perception_period_s");
        } catch (MissingKey | NumberFormatException e) {
            throw new Bundle.BundleError("Metadata thời gian .xosc không hợp lệ: " + e.getMessage());
        }
        if (!(0 < step && step <= period) || Math.abs(Py.round(period / step) * step - period) > 1e-9) {
            throw new Bundle.BundleError("Bước " + Py.reprFloat(step) + " s và chu kỳ perception " + Py.reprFloat(period) + " s không tương thích");
        }
        return new Profile(suffix, step, period);
    }
}
