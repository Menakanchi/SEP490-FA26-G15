package com.vsos.core.xosc;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.vsos.core.bridge.Bundle;
import com.vsos.core.common.Py;
import com.vsos.core.simulation.CrossingCase;
import com.vsos.core.simulation.LeadVehicleCase;
import com.vsos.core.simulation.Simulator;
import com.vsos.core.simulation.VehicleSpec;

/**
 * Xuất {@code .xosc} (OpenSCENARIO 1.0) tất định cho một lần chạy, không cần CARLA hay LLM — port 1:1 từ {@code export_xosc} của
 * {@code worker/openscenario_export.py} (ADR-042), ghi cùng từng byte. XML là cảnh thực thi (entities, môi trường, hành vi và trigger khoảng cách);
 * {@code ParameterDeclarations} giữ seed/AEB/xe/nguồn để controller tái dùng đúng lõi của dự án.
 */
public final class XoscExport {

    /**
     * Thuộc tính controller (từ v17, ADR-088): cách adapter giữ tốc độ xe ego / xe phía trước. {@code horizontal} = mỗi tick đặt lại vận tốc ngang theo
     * hướng xe, giữ vận tốc đứng để xe tiếp đất và bám mặt đường; thiếu thuộc tính (file ≤ v16) = {@code enable_constant_velocity} theo trục xe như cũ.
     */
    public static final String SPEED_HOLD = "speed_hold";
    public static final String SPEED_HOLD_HORIZONTAL = "horizontal";

    /** Town04 road 40: đoạn line dài 228 m, bốn làn phải, lane -4 ngoài cùng. LanePosition để ScenarioRunner lấy đúng cao độ đường (đoạn này có dốc). */
    private static final String ROAD_ID = "40";
    private static final String LANE_ID = "-4";
    private static final double START_S = 20.0;
    /** Chiều dài đoạn line của road 40; xe mục tiêu CCR phải nằm trọn trong đoạn này suốt run (ADR-050). */
    static final double ROAD_LENGTH_M = 228.0;
    /** Blueprint xe mục tiêu CCR — sedan cỡ mục tiêu GVT; kích thước thật lấy từ bounding box CARLA lúc chạy. */
    public static final String LEAD_BLUEPRINT = "vehicle.toyota.prius";
    /** {@code PedestrianControl.run_step} (ScenarioRunner 0.9.16) bỏ waypoint khi còn cách dưới 1,0 m theo mặt phẳng ngang. */
    static final double SR_WALKER_ARRIVAL_RADIUS_M = 1.0;
    /**
     * Người đi bộ trên CARLA 0.9.16 còn đi thêm một đoạn tỉ lệ với tốc độ sau khi bị đặt tốc độ 0, nên điểm dừng lùi lại đúng đoạn đó.
     * Đo 23/10/2026 (3 tốc độ, qua ScenarioRunner): 0,8 / 1,5 / 3 m/s trượt 0,04 / 0,10 / 0,21 m → 0,07 s (v4–v7). Đo lại 16/11/2026
     * (carla-ped-bench D5, 12 tốc độ 0,5–6 m/s, đặt tốc độ 0 bằng WalkerControl): nhô = 0,0564 · v, độ lệch chuẩn phần dư 0,006 m → 0,056 s từ v8
     * (ADR-054). Hai lần đo dùng hai cách dừng khác nhau; cần một lần chạy CARLA thật qua web để xác nhận số mới.
     */
    static final double CARLA_WALKER_STOP_LAG_S = 0.056;
    /**
     * Người đi bộ CARLA 0.9.16 tăng tốc dần: đạt 90% tốc độ sau 0,61 s và vào hành lang muộn hơn bộ động học (đạt tốc độ ngay) đúng 0,340 ± 0,003 s
     * ở mọi tốc độ 0,5–6 m/s (carla-ped-bench đợt 3, nhóm D5, 16/11/2026) — như tăng tốc đều trong ~0,68 s. Từ v8 (ADR-054) người đi bộ khởi hành
     * sớm hơn đúng khoảng xe đi trong 0,34 s, để thời điểm người vào hành lang trên CARLA khớp bộ động học. Tham số {@code trigger_distance_m}
     * trong file vẫn là khoảng kích hoạt của biến thể (bộ động học), chỉ {@code DistanceCondition} đổi.
     */
    static final double CARLA_WALKER_START_LEAD_S = 0.34;
    /**
     * Từ v15 (ADR-062) bộ động học 1.4 cũng cho người tăng tốc dần như CARLA, nên bỏ khởi hành sớm: {@code DistanceCondition} = khoảng kích hoạt + nửa xe như
     * trước v8. {@link #CARLA_WALKER_START_LEAD_S} chỉ còn mô tả file v8–v14 đã xuất.
     */
    static final double CURRENT_WALKER_START_LEAD_S = 0.0;

    private XoscExport() {
    }

    /**
     * Phần tử XML tối thiểu, được thiết kế để xuất định dạng ASAM OpenSCENARIO 1.0 chính xác từng byte.
     * Các thuộc tính giữ nguyên thứ tự chèn, hỗ trợ thẻ tự đóng cho phần tử rỗng.
     */
    private static final class El {
        final String tag;
        final Map<String, String> attrs = new LinkedHashMap<>();
        final List<El> children = new ArrayList<>();

        El(String tag) {
            this.tag = tag;
        }
    }

    private static El node(El parent, String tag, String... keyValues) {
        El el = new El(tag);
        for (int i = 0; i < keyValues.length; i += 2) {
            el.attrs.put(keyValues[i], keyValues[i + 1]);
        }
        if (parent != null) {
            parent.children.add(el);
        }
        return el;
    }

    /** {@code repr(float(value))}. */
    private static String number(double value) {
        return Py.reprFloat(value);
    }

    private static void position(El parent, double along, double left) {
        // ScenarioRunner 0.9.16 xoay Orientation trước khi áp offset làn: giữ hệ đường; controller người đi bộ tự quay theo waypoint kế.
        // 0.0 - left (không phải -left): bản Python truyền số nguyên 0 nên offset là 0.0, không phải -0.0.
        node(node(parent, "Position"), "LanePosition", "roadId", ROAD_ID, "laneId", LANE_ID, "s", number(START_S + along), "offset", number(0.0 - left));
    }

    private static void speedAction(El parent, double speed) {
        El action = node(node(node(parent, "PrivateAction"), "LongitudinalAction"), "SpeedAction");
        node(action, "SpeedActionDynamics", "dynamicsShape", "step", "value", "0", "dynamicsDimension", "time");
        node(node(action, "SpeedActionTarget"), "AbsoluteTargetSpeed", "value", number(speed));
    }

    private static void timeTrigger(El parent, String tag, String name, double at) {
        El condition = node(node(node(parent, tag), "ConditionGroup"), "Condition", "name", name, "delay", "0", "conditionEdge", "rising");
        node(node(condition, "ByValueCondition"), "SimulationTimeCondition", "value", number(at), "rule", "greaterThan");
    }

    /** StartTrigger "xe đã vào trong khoảng kích hoạt của điểm băng ngang", trễ {@code delay} giây. */
    private static void relativeGapTrigger(El event, String name, double delay, CrossingCase c, VehicleSpec vehicle) {
        El condition = node(node(node(event, "StartTrigger"), "ConditionGroup"), "Condition", "name", name, "delay",
                delay == 0 ? "0" : number(delay), "conditionEdge", "rising");
        El byEntity = node(condition, "ByEntityCondition");
        node(node(byEntity, "TriggeringEntities", "triggeringEntitiesRule", "any"), "EntityRef", "entityRef", "hero");
        El distance = node(node(byEntity, "EntityCondition"), "DistanceCondition", "value", number(walkerTriggerDistance(c, vehicle)),
                "freespace", "false", "alongRoute", "false", "rule", "lessThan");
        position(distance, c.crossingX(), 0);
    }

    /** Giá trị {@code DistanceCondition} (tâm xe tới điểm băng ngang, m): khoảng kích hoạt + nửa xe + quãng xe đi trong 0,34 s khởi động của người. */
    static double walkerTriggerDistance(CrossingCase c, VehicleSpec vehicle) {
        return c.triggerDistanceM() + vehicle.lengthM() / 2 + c.egoSpeedKmh() / 3.6 * CURRENT_WALKER_START_LEAD_S;
    }

    private static String valueText(Object value) {
        return value instanceof Double d ? number(d) : String.valueOf(value);
    }

    private static String textOrEmpty(Object value) {
        return Bundle.truthy(value) ? String.valueOf(value) : "";
    }

    public static String export(Bundle.RunSpec spec) {
        if (spec.leadCase() != null) {
            return exportLead(spec);
        }
        CrossingCase c = spec.requireCrossing("Bộ xuất .xosc");
        VehicleSpec vehicle = spec.vehicle();
        El root = new El("OpenSCENARIO");
        node(root, "FileHeader", "revMajor", "1", "revMinor", "0", "date", "2026-10-18T00:00:00", "description", "VehicSim CP_CROSSING", "author", "VehicSim");
        El declarations = node(root, "ParameterDeclarations");
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("format", Xosc.FORMAT);
        values.put("fixed_delta_seconds", Xosc.STEP_S);
        values.put("perception_period_s", Xosc.PERCEPTION_PERIOD_S);
        values.put("seed", spec.seed());
        values.put("ego_speed_kmh", c.egoSpeedKmh());
        values.put("trigger_distance_m", c.triggerDistanceM());
        values.put("pedestrian_speed_mps", c.pedestrianSpeedMps());
        values.put("stops_at_curb", String.valueOf(c.stopsAtCurb()));
        values.put("weather", c.weather());
        values.put("time_of_day", c.timeOfDay());
        values.put("friction", c.friction() == null ? "" : c.friction());
        vehicleAndSource(values, spec);
        if (spec.aebOff()) { // chỉ ghi khi AEB tắt: XML của run AEB bật giữ nguyên từng byte
            values.put(com.vsos.core.simulation.AebMode.KEY, com.vsos.core.simulation.AebMode.OFF);
        }

        declare(declarations, values);
        El entities = header(root, values, vehicle);
        El pedestrian = node(node(entities, "ScenarioObject", "name", "pedestrian"), "Pedestrian", "name", "walker.pedestrian.0001",
                "model", "walker.pedestrian.0001", "mass", "75", "pedestrianCategory", "pedestrian");
        node(pedestrian, "ParameterDeclarations");
        El box = node(pedestrian, "BoundingBox");
        node(box, "Center", "x", "0", "y", "0", "z", "0.9");
        node(box, "Dimensions", "width", "0.6", "length", "0.6", "height", "1.8");
        node(node(pedestrian, "Properties"), "Property", "name", "type", "value", "simulation");

        El storyboard = node(root, "Storyboard");
        El actions = initActions(storyboard, c.weather(), c.timeOfDay(), c.roadFriction(), vehicle, c.egoSpeedKmh());
        El pedInit = node(actions, "Private", "entityRef", "pedestrian");
        position(node(node(pedInit, "PrivateAction"), "TeleportAction"), c.crossingX(), Simulator.PEDESTRIAN_START_Y_M);
        speedAction(pedInit, 0);
        return crossingStory(root, storyboard, c, vehicle);
    }

    /** Phần tham số xe / AEB / nguồn — chung cho mọi category, giữ đúng thứ tự cũ để XML người đi bộ không đổi từng byte. */
    private static void vehicleAndSource(Map<String, Object> values, Bundle.RunSpec spec) {
        VehicleSpec vehicle = spec.vehicle();
        values.put("vehicle_length_m", vehicle.lengthM());
        values.put("vehicle_width_m", vehicle.widthM());
        values.put("vehicle_max_brake_decel_mps2", vehicle.maxBrakeDecelMps2());
        values.put("vehicle_name", textOrEmpty(spec.vehicleName()));
        values.put("aeb_label", textOrEmpty(spec.aebLabel()));
        Object blueprint = spec.vehicleCarla().get("blueprint");
        values.put("blueprint", blueprint != null ? blueprint : "vehicle.audi.etron");
        values.put("carla_configured", String.valueOf(!spec.vehicleCarla().isEmpty()));
        values.putAll(spec.params().asCodes());
        for (String key : Xosc.SOURCE_KEYS) {
            if (spec.source().containsKey(key)) {
                values.put(key, spec.source().get(key));
            }
        }
        if (spec.source().containsKey("simulator")) {
            values.put("source_simulator", spec.source().get("simulator"));
        }
        Map<?, ?> physics = spec.vehicleCarla().get("physics") instanceof Map<?, ?> p ? p : Map.of();
        for (String key : List.of("mass", "drag_coefficient")) {
            if (physics.containsKey(key)) {
                values.put("physics_" + key, physics.get(key));
            }
        }
        if (physics.get("center_of_mass") instanceof Map<?, ?> com) {
            for (Map.Entry<?, ?> e : com.entrySet()) {
                values.put("center_of_mass_" + e.getKey(), e.getValue());
            }
        }
        if (spec.vehicleCarla().get("dimensions") instanceof Map<?, ?> dims) {
            for (Map.Entry<?, ?> e : dims.entrySet()) {
                if (e.getValue() != null) {
                    values.put("dimension_" + e.getKey(), e.getValue());
                }
            }
        }
        if (spec.vehicleCarla().get(Bundle.FULL_BRAKE_DECEL) != null) {  // chỉ khi xe đã đo: xe chưa đo giữ nguyên XML cũ từng byte
            values.put(Bundle.FULL_BRAKE_DECEL, spec.vehicleCarla().get(Bundle.FULL_BRAKE_DECEL));
        }
        Object torque = wheelBrakeTorque(physics.get("wheels"));
        if (torque != null) {  // chỉ khi xe đã hiệu chuẩn (ADR-051): xe chưa hiệu chuẩn giữ nguyên XML từng byte trừ vs_format
            values.put(Xosc.WHEEL_BRAKE_TORQUE, torque);
        }
    }

    /**
     * Mô-men phanh mọi bánh từ {@code physics.wheels}. {@code .xosc} chỉ mang được một giá trị chung cho mọi bánh, nên danh sách theo từng bánh hay
     * trường bánh khác bị từ chối thay vì bỏ lặng lẽ (CARLA sẽ chạy xe khác với xe đã yêu cầu).
     */
    static Object wheelBrakeTorque(Object wheels) {
        if (wheels == null) {
            return null;
        }
        if (!(wheels instanceof Map<?, ?> w) || !w.keySet().equals(Set.of("max_brake_torque"))) {
            throw new Bundle.BundleError("Bộ xuất .xosc chỉ mang được physics.wheels = {max_brake_torque} (một giá trị cho mọi bánh)");
        }
        return w.get("max_brake_torque");
    }

    private static void declare(El declarations, Map<String, Object> values) {
        // string giữ nguyên BIGINT/seed, không đi qua float của ParameterRef trong ScenarioRunner.
        for (Map.Entry<String, Object> e : values.entrySet()) {
            node(declarations, "ParameterDeclaration", "name", "vs_" + e.getKey(), "parameterType", "string", "value", valueText(e.getValue()));
        }
        node(declarations, "ParameterDeclaration", "name", "vs_done", "parameterType", "double", "value", "0");
    }

    /** CatalogLocations, RoadNetwork và entity ego "hero"; trả về {@code Entities} để thêm mục tiêu. */
    private static El header(El root, Map<String, Object> values, VehicleSpec vehicle) {
        node(root, "CatalogLocations");
        El network = node(root, "RoadNetwork");
        node(network, "LogicFile", "filepath", "Town04");
        node(network, "SceneGraphFile", "filepath", "");
        El entities = node(root, "Entities");
        El ego = node(node(entities, "ScenarioObject", "name", "hero"), "Vehicle", "name", String.valueOf(values.get("blueprint")), "vehicleCategory", "car");
        node(ego, "ParameterDeclarations");
        El box = node(ego, "BoundingBox");
        node(box, "Center", "x", "0", "y", "0", "z", "0.9");
        node(box, "Dimensions", "width", number(vehicle.widthM()), "length", number(vehicle.lengthM()), "height", "1.8");
        node(ego, "Performance", "maxSpeed", "70", "maxAcceleration", "200", "maxDeceleration", number(vehicle.maxBrakeDecelMps2()));
        El axles = node(ego, "Axles");
        for (String name : List.of("FrontAxle", "RearAxle")) {
            boolean front = name.equals("FrontAxle");
            node(axles, name, "maxSteering", front ? "0.5" : "0", "wheelDiameter", "0.6", "trackWidth", "1.8", "positionX", front ? "3.1" : "0",
                    "positionZ", "0.3");
        }
        node(node(ego, "Properties"), "Property", "name", "type", "value", "ego_vehicle");
        return entities;
    }

    /*
     * Thời tiết theo preset của CARLA 0.9.16 (WeatherParameters.cpp). ScenarioRunner 0.9.16 (openscenario_parser.py:486-502) đọc:
     * sun_altitude = degrees(elevation), cloudiness = 100 − 100·Sun.intensity, precipitation = wetness = 100·Precipitation.intensity;
     * thuộc tính cloudState không được đọc. Trước 11/11/2026 Sun.intensity luôn là 1 (mây = 0) nên CLOUDY hiển thị giống CLEAR.
     * Preset: ClearNoon mây 5, CloudyNoon 60, MidRainyNoon 60 / mưa 60, HardRainNoon 100 / 100; mặt trời Noon 45°, Sunset 15°, Night −90°.
     * CARLA không có preset sương mù: FOG lấy mây như CloudyNoon (chọn của nhóm). Thời tiết chỉ đổi hình ảnh camera, không vào lõi AEB.
     */

    /** {@code Sun.intensity} = 1 − cloudiness/100 của preset ứng với thời tiết. */
    static double sunIntensity(String weather) {
        return switch (weather) {
            case "CLEAR" -> 0.95;
            case "HEAVY_RAIN" -> 0.0;
            default -> 0.4; // CLOUDY, RAIN, FOG
        };
    }

    /** {@code Precipitation.intensity} = precipitation/100 của preset; 0 = khô. */
    static double rainIntensity(String weather) {
        return switch (weather) {
            case "RAIN" -> 0.6;
            case "HEAVY_RAIN" -> 1.0;
            default -> 0.0;
        };
    }

    /** Độ cao mặt trời (rad) của preset Noon / Sunset / Night. */
    static double sunElevationRad(String timeOfDay) {
        return Math.toRadians(switch (timeOfDay) {
            case "DAY" -> 45.0;
            case "DUSK" -> 15.0;
            default -> -90.0;
        });
    }

    /** Init: môi trường + ego (vị trí, controller AEB, tốc độ đầu). Trả về {@code Actions} để thêm Private của mục tiêu. */
    private static El initActions(El storyboard, String weatherName, String timeOfDay, double roadFriction, VehicleSpec vehicle, double egoSpeedKmh) {
        El actions = node(node(storyboard, "Init"), "Actions");
        El environment = node(node(node(actions, "GlobalAction"), "EnvironmentAction"), "Environment", "name", "VehicSim");
        int hour = switch (timeOfDay) {
            case "DAY" -> 12;
            case "DUSK" -> 18;
            default -> 0;
        };
        node(environment, "TimeOfDay", "animation", "false", "dateTime", String.format("2026-10-18T%02d:00:00", hour));
        El weather = node(environment, "Weather", "cloudState", weatherName.equals("CLEAR") ? "free" : "overcast");
        node(weather, "Sun", "intensity", number(sunIntensity(weatherName)), "azimuth", "0", "elevation", number(sunElevationRad(timeOfDay)));
        node(weather, "Fog", "visualRange", weatherName.equals("FOG") ? "30" : "100000");
        double rain = rainIntensity(weatherName);
        node(weather, "Precipitation", "precipitationType", rain == 0 ? "dry" : "rain", "intensity", rain == 0 ? "0" : number(rain));
        node(environment, "RoadCondition", "frictionScaleFactor", number(roadFriction));
        El heroInit = node(actions, "Private", "entityRef", "hero");
        position(node(node(heroInit, "PrivateAction"), "TeleportAction"), -vehicle.lengthM() / 2, 0);
        El controllerAction = node(node(heroInit, "PrivateAction"), "ControllerAction");
        El controller = node(node(controllerAction, "AssignControllerAction"), "Controller", "name", "VehicSimAEB");
        El properties = node(controller, "Properties");
        node(properties, "Property", "name", "module", "value", "vehicsim_aeb_control");
        node(properties, "Property", "name", "xosc_file", "value", "");
        node(properties, "Property", "name", "out_dir", "value", "");
        node(properties, "Property", "name", SPEED_HOLD, "value", SPEED_HOLD_HORIZONTAL);
        El overrides = node(controllerAction, "OverrideControllerValueAction");
        for (String control : List.of("Throttle", "Brake", "Clutch", "ParkingBrake", "SteeringWheel")) {
            node(overrides, control, "value", "0", "active", "false");
        }
        node(overrides, "Gear", "number", "0", "active", "false");
        speedAction(heroInit, egoSpeedKmh / 3.6);
        return actions;
    }

    private static String crossingStory(El root, El storyboard, CrossingCase c, VehicleSpec vehicle) {
        El act = node(node(storyboard, "Story", "name", "PedestrianCrossing"), "Act", "name", "Crossing");
        El group = node(act, "ManeuverGroup", "name", "Pedestrian", "maximumExecutionCount", "1");
        node(node(group, "Actors", "selectTriggeringEntities", "false"), "EntityRef", "entityRef", "pedestrian");
        El maneuver = node(group, "Maneuver", "name", "Cross");
        El event = node(maneuver, "Event", "name", "StartCrossing", "priority", "overwrite");
        speedAction(node(event, "Action", "name", "Walk"), c.pedestrianSpeedMps());
        El routing = node(node(node(event, "Action", "name", "CrossRoad"), "PrivateAction"), "RoutingAction");
        El follow = node(routing, "FollowTrajectoryAction");
        El trajectory = node(follow, "Trajectory", "name", "CrossingPath", "closed", "false");
        El polyline = node(node(trajectory, "Shape"), "Polyline");
        // Dừng ở lề: waypoint cuối đặt quá lề đúng bán kính "đã tới" của PedestrianControl, để action CrossRoad kết thúc khi người đi bộ
        // tới lề (TD-47, xem StopAtCurb bên dưới). Người đi bộ không tới điểm này vì bị đặt tốc độ 0 ngay khi action kết thúc.
        double finishY = c.stopsAtCurb()
                ? Simulator.CURB_STOP_Y_M + SR_WALKER_ARRIVAL_RADIUS_M - c.pedestrianSpeedMps() * CARLA_WALKER_STOP_LAG_S
                : -Simulator.PEDESTRIAN_START_Y_M;
        double[][] vertices = {{0, Simulator.PEDESTRIAN_START_Y_M}, {Math.abs(finishY - Simulator.PEDESTRIAN_START_Y_M) / c.pedestrianSpeedMps(), finishY}};
        for (double[] vertex : vertices) {
            position(node(polyline, "Vertex", "time", number(vertex[0])), c.crossingX(), vertex[1]);
        }
        node(node(follow, "TimeReference"), "None");
        node(follow, "TrajectoryFollowingMode", "followingMode", "position");
        relativeGapTrigger(event, "RelativeGap", 0, c, vehicle);
        if (c.stopsAtCurb()) {
            // TD-47: PedestrianControl của ScenarioRunner 0.9.16 đi tiếp theo hướng cũ sau waypoint cuối, nên người "dừng ở lề" từng
            // bước vào làn ego. Khi action CrossRoad kết thúc (người đi bộ tới lề), đặt tốc độ 0 và giữ tới hết kịch bản. Không dùng
            // delay của Condition: ScenarioRunner tính delay từ lúc bắt đầu kiểm điều kiện, không phải từ lúc điều kiện đúng.
            El stand = node(maneuver, "Event", "name", "StopAtCurb", "priority", "parallel");
            speedAction(node(stand, "Action", "name", "Stand"), 0);
            El reached = node(node(node(stand, "StartTrigger"), "ConditionGroup"), "Condition", "name", "ReachedCurb", "delay", "0",
                    "conditionEdge", "rising");
            node(node(reached, "ByValueCondition"), "StoryboardElementStateCondition", "storyboardElementType", "action",
                    "storyboardElementRef", "CrossRoad", "state", "endTransition");
        }
        return finishStory(root, storyboard, act, maneuver);
    }

    /** Event giữ Act mở tới khi lõi báo đo xong ({@code vs_done}) hoặc hết giờ; rồi ghi XML. */
    private static String finishStory(El root, El storyboard, El act, El maneuver) {
        // Event chưa kết thúc giữ Act mở, không kết thúc scenario ngay khi người đi bộ đi hết route.
        El hold = node(maneuver, "Event", "name", "HoldMeasurement", "priority", "parallel");
        speedAction(node(hold, "Action", "name", "Hold"), 0);
        timeTrigger(hold, "StartTrigger", "HoldUntilEnd", Simulator.MAX_DURATION_S + 1);
        timeTrigger(act, "StartTrigger", "Start", 0);
        timeTrigger(act, "StopTrigger", "End", Simulator.MAX_DURATION_S);
        El stop = act.children.stream().filter(e -> e.tag.equals("StopTrigger")).findFirst().orElseThrow();
        El condition = node(node(stop, "ConditionGroup"), "Condition", "name", "MeasurementComplete", "delay", "0", "conditionEdge", "rising");
        node(node(condition, "ByValueCondition"), "ParameterCondition", "parameterRef", "vs_done", "value", "1", "rule", "equalTo");
        condition = node(node(node(storyboard, "StopTrigger"), "ConditionGroup"), "Condition", "name", "criteria_CollisionTest", "delay", "0",
                "conditionEdge", "rising");
        node(node(condition, "ByValueCondition"), "ParameterCondition", "parameterRef", "", "value", "", "rule", "lessThan");

        StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        serialize(out, root, 0);
        return out.append('\n').toString();
    }

    /**
     * Nhóm xe phía trước CCRs / CCRm / CCRb (ADR-050): xe mục tiêu {@code lead} cùng chiều trên road 40, lệch ngang theo độ chồng lấn. Vận tốc xe mục
     * tiêu do controller {@code vehicsim_lead_control} giữ đúng profile của bộ động học (chạy đều, CCRb phanh đều từ {@code TARGET_BRAKE_START_S});
     * ScenarioRunner chỉ đặt được tốc độ đích, không đặt được mức giảm tốc.
     */
    static String exportLead(Bundle.RunSpec spec) {
        LeadVehicleCase c = spec.leadCase();
        VehicleSpec vehicle = spec.vehicle();
        double targetV = c.targetSpeedKmh() / 3.6;
        double end = START_S + c.initialDistanceM() + LeadVehicleCase.TARGET_LENGTH_M + targetV * Simulator.MAX_DURATION_S;
        if (end > ROAD_LENGTH_M - 5) {
            throw new Bundle.BundleError("Xe phía trước đi ra khỏi đoạn road 40 (dài " + Py.g(ROAD_LENGTH_M) + " m) trong " + Py.g(Simulator.MAX_DURATION_S)
                    + " s: khoảng cách ban đầu + quãng xe trước chạy = " + Py.g(Math.round(end - START_S)) + " m; giảm khoảng cách hoặc tốc độ xe trước");
        }
        El root = new El("OpenSCENARIO");
        node(root, "FileHeader", "revMajor", "1", "revMinor", "0", "date", "2026-11-05T00:00:00", "description", "VehicSim " + c.category(), "author", "VehicSim");
        El declarations = node(root, "ParameterDeclarations");
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("format", Xosc.FORMAT);
        values.put("fixed_delta_seconds", Xosc.STEP_S);
        values.put("perception_period_s", Xosc.PERCEPTION_PERIOD_S);
        values.put("seed", spec.seed());
        values.put("category", c.category());
        values.put("ego_speed_kmh", c.egoSpeedKmh());
        values.put("target_speed_kmh", c.targetSpeedKmh());
        values.put("initial_distance_m", c.initialDistanceM());
        values.put("target_decel_mps2", c.targetDecelMps2() == null ? "" : c.targetDecelMps2());
        values.put("lateral_overlap_pct", c.lateralOverlapPct() == null ? "" : c.lateralOverlapPct());
        values.put("weather", c.weather());
        values.put("time_of_day", c.timeOfDay());
        values.put("friction", c.friction() == null ? "" : c.friction());
        vehicleAndSource(values, spec);
        if (spec.aebOff()) { // chỉ ghi khi AEB tắt: XML của run AEB bật giữ nguyên từng byte
            values.put(com.vsos.core.simulation.AebMode.KEY, com.vsos.core.simulation.AebMode.OFF);
        }
        declare(declarations, values);
        El entities = header(root, values, vehicle);
        El lead = node(node(entities, "ScenarioObject", "name", "lead"), "Vehicle", "name", LEAD_BLUEPRINT, "vehicleCategory", "car");
        node(lead, "ParameterDeclarations");
        El box = node(lead, "BoundingBox");
        node(box, "Center", "x", "0", "y", "0", "z", "0.75");
        node(box, "Dimensions", "width", number(LeadVehicleCase.TARGET_WIDTH_M), "length", number(LeadVehicleCase.TARGET_LENGTH_M), "height", "1.5");
        node(lead, "Performance", "maxSpeed", "70", "maxAcceleration", "200", "maxDeceleration", "20");
        El axles = node(lead, "Axles");
        for (String name : List.of("FrontAxle", "RearAxle")) {
            boolean front = name.equals("FrontAxle");
            node(axles, name, "maxSteering", front ? "0.5" : "0", "wheelDiameter", "0.6", "trackWidth", "1.8", "positionX", front ? "2.8" : "0",
                    "positionZ", "0.3");
        }
        node(node(lead, "Properties"), "Property", "name", "type", "value", "simulation");

        El storyboard = node(root, "Storyboard");
        El actions = initActions(storyboard, c.weather(), c.timeOfDay(), c.roadFriction(), vehicle, c.egoSpeedKmh());
        El leadInit = node(actions, "Private", "entityRef", "lead");
        position(node(node(leadInit, "PrivateAction"), "TeleportAction"), c.initialDistanceM() + LeadVehicleCase.TARGET_LENGTH_M / 2,
                c.lateralOffsetM(vehicle.widthM()));
        El controllerAction = node(node(leadInit, "PrivateAction"), "ControllerAction");
        El controller = node(node(controllerAction, "AssignControllerAction"), "Controller", "name", "VehicSimLead");
        El properties = node(controller, "Properties");
        node(properties, "Property", "name", "module", "value", "vehicsim_lead_control");
        node(properties, "Property", "name", "speed_mps", "value", number(targetV));
        node(properties, "Property", "name", "decel_mps2", "value", number(LeadVehicleCase.CCRB.equals(c.category()) && c.targetDecelMps2() != null
                ? c.targetDecelMps2() : 0.0));
        node(properties, "Property", "name", "brake_start_s", "value", number(LeadVehicleCase.TARGET_BRAKE_START_S));
        node(properties, "Property", "name", SPEED_HOLD, "value", SPEED_HOLD_HORIZONTAL);
        El overrides = node(controllerAction, "OverrideControllerValueAction");
        for (String control : List.of("Throttle", "Brake", "Clutch", "ParkingBrake", "SteeringWheel")) {
            node(overrides, control, "value", "0", "active", "false");
        }
        node(overrides, "Gear", "number", "0", "active", "false");
        speedAction(leadInit, targetV);

        El act = node(node(storyboard, "Story", "name", "LeadVehicle"), "Act", "name", "Approach");
        El group = node(act, "ManeuverGroup", "name", "Lead", "maximumExecutionCount", "1");
        node(node(group, "Actors", "selectTriggeringEntities", "false"), "EntityRef", "entityRef", "lead");
        El maneuver = node(group, "Maneuver", "name", "Drive");
        return finishStory(root, storyboard, act, maneuver);
    }

    /** Như {@code ET.indent(root, space="  ")} rồi {@code ET.tostring(root, encoding="unicode")}. */
    private static void serialize(StringBuilder out, El el, int level) {
        out.append('<').append(el.tag);
        for (Map.Entry<String, String> a : el.attrs.entrySet()) {
            out.append(' ').append(a.getKey()).append("=\"").append(escapeAttribute(a.getValue())).append('"');
        }
        if (el.children.isEmpty()) {
            out.append(" />");
            return;
        }
        out.append('>');
        for (El child : el.children) {
            out.append('\n').append("  ".repeat(level + 1));
            serialize(out, child, level + 1);
        }
        out.append('\n').append("  ".repeat(level)).append("</").append(el.tag).append('>');
    }

    private static String escapeAttribute(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("\r", "&#13;")
                .replace("\n", "&#10;").replace("\t", "&#09;");
    }
}
