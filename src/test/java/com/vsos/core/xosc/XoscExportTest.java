package com.vsos.core.xosc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import com.vsos.core.bridge.Bundle;
import com.vsos.core.simulation.CarlaSession;
import com.vsos.core.simulation.Simulator;

/**
 * XML thực thi, metadata đủ để chạy lại (ADR-042; chuyển từ {@code worker/tests/test_openscenario_export.py}). {@link XoscReadParityTest} đã chứng minh
 * từng byte trùng bản Python; test này giữ ý nghĩa của từng ràng buộc hình học.
 */
class XoscExportTest {

    private static final XPath XPATH = XPathFactory.newInstance().newXPath();

    private static Map<String, Object> ir(Object... overrides) {
        Map<String, Object> m = new LinkedHashMap<>(Map.of("ego_speed_kmh", 40, "trigger_distance_m", 25, "pedestrian_speed_mps", 3, "weather", "RAIN", "time_of_day", "NIGHT"));
        for (int i = 0; i < overrides.length; i += 2) {
            m.put((String) overrides[i], overrides[i + 1]);
        }
        return m;
    }

    private static Document dom(String xml) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }

    private static NodeList nodes(Document doc, String path) throws Exception {
        return (NodeList) XPATH.evaluate(path, doc, XPathConstants.NODESET);
    }

    @ParameterizedTest
    @CsvSource({"10, 5", "130, 80"})
    void extremeParametersStayInsideTheStraightRoad(int speed, int distance) throws Exception {
        Document doc = dom(XoscExport.export(Bundle.readSpec(ir("ego_speed_kmh", speed, "trigger_distance_m", distance))));
        NodeList positions = nodes(doc, "//LanePosition");
        assertThat(positions.getLength()).isPositive();
        for (int i = 0; i < positions.getLength(); i++) {
            Element p = (Element) positions.item(i);
            double s = Double.parseDouble(p.getAttribute("s"));
            assertThat(p.getAttribute("roadId")).isEqualTo("40");
            assertThat(p.getAttribute("laneId")).isEqualTo("-4");
            assertThat(s).isStrictlyBetween(0.0, 228.0);
        }
    }

    @Test
    void xmlMatchesTheSchemaCheckedGolden() throws IOException {
        String golden = Files.readString(Path.of("src/test/resources/golden/cp-crossing.xosc"), StandardCharsets.UTF_8);
        assertThat(XoscExport.export(Bundle.readSpec(ir()))).isEqualTo(golden);
    }

    @Test
    void roundTripPreservesSeedSourceAebVehicleAndEscapedLabels() {
        Map<String, Object> carla = Map.of("blueprint", "vehicle.audi.etron",
                "physics", Map.of("mass", 2490, "drag_coefficient", 0.28, "center_of_mass", Map.of("x", 0.1, "y", 0, "z", -0.2)),
                "dimensions", Map.of("height_m", 1.6, "wheelbase_m", 2.9));
        Map<String, Object> doc = Map.of("variant", ir(), "seed", 9007199254740993L,
                "source", Map.of("run_id", 42L, "scenario_id", 7L, "scenario_version_id", 8L, "aeb_version_id", 9L, "carla_vehicle_model_id", 10L, "simulator", "carla-0.9.16-xosc1"),
                "aeb", Map.of("label", "A & B < \"test\"", "params", Map.of("TTC_THRESHOLD", 1.8000000000000003)),
                "vehicle", Map.of("name", "Xe thử", "length_m", 4.9, "width_m", 1.93, "max_brake_decel_mps2", 8, "carla", carla));
        Bundle.RunSpec spec = Bundle.readSpec(doc);
        String xml = XoscExport.export(spec);
        assertThat(Xosc.read(xml)).isEqualTo(spec);
        assertThat(xml).contains("value=\"9007199254740993\"");
        assertThat(Xosc.read(xml).aebLabel()).isEqualTo("A & B < \"test\"");
    }

    @Test
    void measuredFullBrakeDecelTravelsFromBundleToTheCarlaController() {
        Map<String, Object> measured = Map.of("blueprint", "vehicle.audi.etron", "full_brake_decel_mps2", 5.2);
        Map<String, Object> doc = Map.of("variant", ir(), "vehicle", Map.of("length_m", 4.9, "width_m", 1.93, "max_brake_decel_mps2", 8, "carla", measured));
        Bundle.RunSpec spec = Bundle.readSpec(doc);
        String xml = XoscExport.export(spec);
        assertThat(xml).contains("name=\"vs_full_brake_decel_mps2\" parameterType=\"string\" value=\"5.2\"");
        assertThat(Xosc.read(xml)).isEqualTo(spec);
        assertThat(CarlaSession.fullBrakeDecel(null, Xosc.read(xml).vehicleCarla())).isEqualTo(5.2);
        assertThat(CarlaSession.fullBrakeDecel(4.0, Xosc.read(xml).vehicleCarla())).isEqualTo(4.0);  // thuộc tính controller vẫn ghi đè được

        // Xe chưa đo: không có tham số mới, XML giữ nguyên bản cũ, controller dùng mặc định.
        Bundle.RunSpec unmeasured = Bundle.readSpec(Map.of("variant", ir(), "vehicle", Map.of("length_m", 4.9, "width_m", 1.93, "max_brake_decel_mps2", 8,
                "carla", Map.of("blueprint", "vehicle.audi.etron"))));
        assertThat(XoscExport.export(unmeasured)).doesNotContain("full_brake_decel");
        assertThat(CarlaSession.fullBrakeDecel(null, unmeasured.vehicleCarla())).isEqualTo(CarlaSession.DEFAULT_FULL_BRAKE_DECEL);
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.0, -1.0, 15.5})
    void implausibleFullBrakeDecelIsRejected(double value) {
        Map<String, Object> doc = Map.of("variant", ir(), "vehicle", Map.of("length_m", 4.9, "width_m", 1.93, "max_brake_decel_mps2", 8,
                "carla", Map.of("blueprint", "vehicle.audi.etron", "full_brake_decel_mps2", value)));
        assertThatThrownBy(() -> Bundle.readSpec(doc)).isInstanceOf(Bundle.BundleError.class).hasMessageContaining("full_brake_decel_mps2");
    }

    @Test
    void pedestrianMovementUsesDistanceTriggerAndRealXmlActions() throws Exception {
        Document doc = dom(XoscExport.export(Bundle.readSpec(ir())));
        assertThat(nodes(doc, "/OpenSCENARIO/Entities/ScenarioObject[@name='hero']/Vehicle").getLength()).isEqualTo(1);
        assertThat(nodes(doc, "/OpenSCENARIO/Entities/ScenarioObject[@name='pedestrian']/Pedestrian").getLength()).isEqualTo(1);
        String event = "//Event[@name='StartCrossing']";
        assertThat(nodes(doc, event + "/StartTrigger//DistanceCondition").getLength()).isEqualTo(1);
        // v15 (ADR-062): bỏ khởi hành sớm của v8–v14 vì bộ động học 1.4 cũng cho người tăng tốc dần; 40 km/h, kích hoạt 25 m, xe dài 4,75 m.
        Element distance = (Element) nodes(doc, event + "/StartTrigger//DistanceCondition").item(0);
        assertThat(Double.parseDouble(distance.getAttribute("value"))).isCloseTo(25 + 4.75 / 2, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(XoscExport.CURRENT_WALKER_START_LEAD_S).isZero();
        assertThat(nodes(doc, event + "/StartTrigger//SimulationTimeCondition").getLength()).isZero();
        assertThat(nodes(doc, event + "//FollowTrajectoryAction/Trajectory/Shape/Polyline/Vertex").getLength()).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void pedestrianPathCrossesTheLaneWithoutRotatingItsOffset(boolean stopsAtCurb) throws Exception {
        Document doc = dom(XoscExport.export(Bundle.readSpec(ir("stops_at_curb", stopsAtCurb))));
        Element spawn = (Element) nodes(doc, "/OpenSCENARIO/Storyboard/Init/Actions/Private[@entityRef='pedestrian']//LanePosition").item(0);
        NodeList route = nodes(doc, "//FollowTrajectoryAction/Trajectory/Shape/Polyline/Vertex/Position/LanePosition");
        assertThat(route.getLength()).isEqualTo(2);
        List<Element> positions = List.of(spawn, (Element) route.item(0), (Element) route.item(1));
        // ScenarioRunner 0.9.16 áp Orientation trước offset: hướng 90° sẽ biến offset ngang thành dịch chuyển dọc đường xe.
        for (Element p : positions) {
            assertThat(p.getElementsByTagName("Orientation").getLength()).isZero();
        }
        for (String key : List.of("roadId", "laneId", "s")) {
            assertThat(positions.stream().map(p -> p.getAttribute(key)).distinct()).hasSize(1);
        }
        double start = -Simulator.PEDESTRIAN_START_Y_M;
        assertThat(Double.parseDouble(spawn.getAttribute("offset"))).isEqualTo(start);
        assertThat(Double.parseDouble(positions.get(1).getAttribute("offset"))).isEqualTo(start);
        // Dừng ở lề: waypoint cuối quá lề đúng bán kính "đã tới" của PedestrianControl, trừ quãng trượt sau khi đặt tốc độ 0 (TD-47).
        double finish = stopsAtCurb
                ? Simulator.CURB_STOP_Y_M + XoscExport.SR_WALKER_ARRIVAL_RADIUS_M - 3 * XoscExport.CARLA_WALKER_STOP_LAG_S
                : -Simulator.PEDESTRIAN_START_Y_M;
        assertThat(Double.parseDouble(positions.get(2).getAttribute("offset"))).isCloseTo(-finish, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(Double.parseDouble(positions.get(2).getAttribute("offset"))).isLessThan(Double.parseDouble(positions.get(1).getAttribute("offset")));
    }

    @Test
    void stopAtCurbHoldsThePedestrianWhenTheCrossingRouteEnds() throws Exception {
        Document doc = dom(XoscExport.export(Bundle.readSpec(ir("stops_at_curb", true))));
        Element stand = (Element) nodes(doc, "//Event[@name='StopAtCurb']").item(0);
        assertThat(stand).as("ca dừng ở lề có event StopAtCurb").isNotNull();
        assertThat(stand.getAttribute("priority")).as("song song: không dừng HoldMeasurement đang giữ Act mở").isEqualTo("parallel");
        assertThat(((Element) nodes(doc, "//Event[@name='StopAtCurb']//AbsoluteTargetSpeed").item(0)).getAttribute("value")).isEqualTo("0.0");
        Element state = (Element) nodes(doc, "//Event[@name='StopAtCurb']/StartTrigger//StoryboardElementStateCondition").item(0);
        assertThat(state.getAttribute("storyboardElementType")).isEqualTo("action");
        assertThat(state.getAttribute("storyboardElementRef")).isEqualTo("CrossRoad");
        assertThat(state.getAttribute("state")).isEqualTo("endTransition");
        assertThat(nodes(doc, "//Action[@name='CrossRoad']").getLength()).as("tên action được tham chiếu phải có thật").isEqualTo(1);
    }

    /**
     * Golden {@code cp-crossing.xosc} (ca băng ngang) đổi {@code vs_format} theo định dạng hiện hành; từ v8 thêm giá trị {@code DistanceCondition}
     * khởi hành sớm của người đi bộ (ADR-054).
     */
    @Test
    void crossingCasesHaveNoStopEvent() throws Exception {
        String xml = XoscExport.export(Bundle.readSpec(ir("stops_at_curb", false)));
        assertThat(nodes(dom(xml), "//Event[@name='StopAtCurb']").getLength()).isZero();
    }

    @Test
    void v17ControllersAskTheAdapterToHoldOnlyTheHorizontalSpeed() {
        // ADR-084: xe ego và xe phía trước tiếp đất thay vì lơ lửng với enable_constant_velocity (TD-70)
        String xml = XoscExport.export(Bundle.readSpec(ir()));
        assertThat(xml).contains("vehicsim.xosc/v17")
                .contains("<Property name=\"" + XoscExport.SPEED_HOLD + "\" value=\"" + XoscExport.SPEED_HOLD_HORIZONTAL + "\" />");
    }

    @Test
    void olderFormatsStillReadWithTheirOwnIdentity() {
        Bundle.RunSpec spec = Bundle.readSpec(ir());
        String v16 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V16_FORMAT);
        assertThat(Xosc.profile(v16)).isEqualTo(new Xosc.Profile("-xosc16", 0.01, 0.05));
        assertThat(Xosc.read(v16)).isEqualTo(spec);
        String v15 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V15_FORMAT);
        assertThat(Xosc.profile(v15)).isEqualTo(new Xosc.Profile("-xosc15", 0.01, 0.05));
        assertThat(Xosc.read(v15)).isEqualTo(spec);
        String v14 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V14_FORMAT);
        assertThat(Xosc.profile(v14)).isEqualTo(new Xosc.Profile("-xosc14", 0.01, 0.05));
        assertThat(Xosc.read(v14)).isEqualTo(spec);
        String v13 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V13_FORMAT);
        assertThat(Xosc.profile(v13)).isEqualTo(new Xosc.Profile("-xosc13", 0.01, 0.05));
        assertThat(Xosc.read(v13)).isEqualTo(spec);
        String v12 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V12_FORMAT);
        assertThat(Xosc.profile(v12)).isEqualTo(new Xosc.Profile("-xosc12", 0.01, 0.05));
        assertThat(Xosc.read(v12)).isEqualTo(spec);
        String v11 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V11_FORMAT);
        assertThat(Xosc.profile(v11)).isEqualTo(new Xosc.Profile("-xosc11", 0.01, 0.05));
        assertThat(Xosc.read(v11)).isEqualTo(spec);
        String v10 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V10_FORMAT);
        assertThat(Xosc.profile(v10)).isEqualTo(new Xosc.Profile("-xosc10", 0.01, 0.05));
        assertThat(Xosc.read(v10)).isEqualTo(spec);
        String v9 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V9_FORMAT);
        assertThat(Xosc.profile(v9)).isEqualTo(new Xosc.Profile("-xosc9", 0.01, 0.05));
        assertThat(Xosc.read(v9)).isEqualTo(spec);
        String v8 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V8_FORMAT);
        assertThat(Xosc.profile(v8)).isEqualTo(new Xosc.Profile("-xosc8", 0.01, 0.05));
        assertThat(Xosc.read(v8)).isEqualTo(spec);
        String v7 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V7_FORMAT);
        assertThat(Xosc.profile(v7)).isEqualTo(new Xosc.Profile("-xosc7", 0.01, 0.05));
        assertThat(Xosc.read(v7)).isEqualTo(spec);
        String v6 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V6_FORMAT);
        assertThat(Xosc.profile(v6)).isEqualTo(new Xosc.Profile("-xosc6", 0.01, 0.05));
        assertThat(Xosc.read(v6)).isEqualTo(spec);
        String v5 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V5_FORMAT);
        assertThat(Xosc.profile(v5)).isEqualTo(new Xosc.Profile("-xosc5", 0.01, 0.05));
        assertThat(Xosc.read(v5)).isEqualTo(spec);
        String v4 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V4_FORMAT);
        assertThat(Xosc.profile(v4)).isEqualTo(new Xosc.Profile("-xosc4", 0.01, 0.05));
        assertThat(Xosc.read(v4)).isEqualTo(spec);
        String v3 = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.V3_FORMAT);
        assertThat(Xosc.profile(v3)).isEqualTo(new Xosc.Profile("-xosc3", 0.01, 0.05));
        assertThat(Xosc.read(v3)).isEqualTo(spec);
    }

    /** Bundle một xe CARLA với {@code physics.wheels} cho trước. */
    private static Map<String, Object> withWheels(Object wheels) {
        Map<String, Object> physics = new LinkedHashMap<>(Map.of("mass", 2100.0));
        if (wheels != null) {
            physics.put("wheels", wheels);
        }
        Map<String, Object> carla = Map.of("blueprint", "vehicle.audi.etron", "physics", physics, "full_brake_decel_mps2", 9.5);
        return Map.of("variant", ir(), "vehicle", Map.of("length_m", 4.75, "width_m", 1.93, "max_brake_decel_mps2", 9.5, "carla", carla), "seed", 7);
    }

    /** ADR-051: mô-men phanh đã hiệu chuẩn đi qua .xosc và đọc lại đúng; xe chưa hiệu chuẩn không có tham số này. */
    @Test
    void calibratedBrakeTorqueRoundTripsThroughXosc() {
        Bundle.RunSpec spec = Bundle.readSpec(withWheels(Map.of("max_brake_torque", 2400.0)));
        String xml = XoscExport.export(spec);
        assertThat(xml).contains("name=\"vs_physics_wheel_max_brake_torque\" parameterType=\"string\" value=\"2400.0\"");
        assertThat(Xosc.read(xml)).isEqualTo(spec);
        assertThat(XoscExport.export(Bundle.readSpec(withWheels(null)))).doesNotContain("max_brake_torque");
    }

    @Test
    void perWheelOrOtherWheelFieldsAreRejectedInsteadOfDropped() {
        Map<String, Object> wheel = Map.of("max_brake_torque", 2400.0);
        for (Object wheels : List.of(List.of(wheel, wheel, wheel, wheel), Map.of("max_brake_torque", 2400.0, "tire_friction", 3.5))) {
            Bundle.RunSpec spec = Bundle.readSpec(withWheels(wheels));
            assertThatThrownBy(() -> XoscExport.export(spec)).isInstanceOf(Bundle.BundleError.class).hasMessageContaining("max_brake_torque");
        }
    }

    @Test
    void currentProfileIs100HzWithSensorPeriodPerception() {
        Xosc.Profile p = Xosc.profile(XoscExport.export(Bundle.readSpec(ir())));
        assertThat(p).isEqualTo(new Xosc.Profile("-xosc17", 0.01, 0.05));
    }

    @Test
    void v2FileStillRunsAs20HzWithItsOwnIdentity() {
        Bundle.RunSpec spec = Bundle.readSpec(ir());
        String old = XoscExport.export(spec).replace(Xosc.FORMAT, Xosc.LEGACY_FORMAT);
        assertThat(Xosc.profile(old)).isEqualTo(new Xosc.Profile("-xosc2", 0.05, 0.05));
        assertThat(Xosc.read(old)).isEqualTo(spec);
    }

    @ParameterizedTest
    @CsvSource({"0.05, 0.01", "0.01, 0.025", "0, 0.05", "x, 0.05"})
    void incompatibleTimingMetadataIsRejected(String step, String period) {
        String xml = XoscExport.export(Bundle.readSpec(ir()))
                .replace("name=\"vs_fixed_delta_seconds\" parameterType=\"string\" value=\"0.01\"", "name=\"vs_fixed_delta_seconds\" parameterType=\"string\" value=\"" + step + "\"")
                .replace("name=\"vs_perception_period_s\" parameterType=\"string\" value=\"0.05\"", "name=\"vs_perception_period_s\" parameterType=\"string\" value=\"" + period + "\"");
        assertThatThrownBy(() -> Xosc.profile(xml)).isInstanceOf(Bundle.BundleError.class);
    }

    /**
     * Thời tiết theo preset CARLA 0.9.16 (11/11/2026): áp đúng cách ScenarioRunner 0.9.16 đọc (cloudiness = 100 − 100·Sun.intensity,
     * precipitation = 100·Precipitation.intensity, sun_altitude = degrees(elevation)) thì ra mây / mưa / độ cao mặt trời của preset.
     * Trước đây Sun.intensity luôn là 1 nên CLOUDY hiển thị giống hệt CLEAR.
     */
    @ParameterizedTest
    @CsvSource({
            "CLEAR, DAY, 5, 0, 45", "CLOUDY, DAY, 60, 0, 45", "RAIN, DAY, 60, 60, 45", "HEAVY_RAIN, DAY, 100, 100, 45",
            "FOG, DUSK, 60, 0, 15", "CLEAR, NIGHT, 5, 0, -90"})
    void weatherFollowsTheCarlaPresetsAsScenarioRunnerReadsThem(String weather, String time, double cloudiness, double precipitation,
                                                                double sunAltitudeDeg) throws Exception {
        Document doc = dom(XoscExport.export(Bundle.readSpec(ir("weather", weather, "time_of_day", time))));
        Element sun = (Element) nodes(doc, "//Weather/Sun").item(0);
        Element rain = (Element) nodes(doc, "//Weather/Precipitation").item(0);
        assertThat(100 - 100 * Double.parseDouble(sun.getAttribute("intensity"))).as("cloudiness").isCloseTo(cloudiness, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(Math.toDegrees(Double.parseDouble(sun.getAttribute("elevation")))).as("sun_altitude").isCloseTo(sunAltitudeDeg,
                org.assertj.core.api.Assertions.within(1e-9));
        assertThat(100 * Double.parseDouble(rain.getAttribute("intensity"))).as("precipitation").isCloseTo(precipitation,
                org.assertj.core.api.Assertions.within(1e-9));
        assertThat(rain.getAttribute("precipitationType")).isEqualTo(precipitation > 0 ? "rain" : "dry");
    }

    @Test
    void cloudyNoLongerLooksLikeClear() throws Exception {
        String clear = nodes(dom(XoscExport.export(Bundle.readSpec(ir("weather", "CLEAR", "time_of_day", "DAY")))), "//Weather/Sun").item(0)
                .getAttributes().getNamedItem("intensity").getNodeValue();
        String cloudy = nodes(dom(XoscExport.export(Bundle.readSpec(ir("weather", "CLOUDY", "time_of_day", "DAY")))), "//Weather/Sun").item(0)
                .getAttributes().getNamedItem("intensity").getNodeValue();
        assertThat(cloudy).isNotEqualTo(clear);
    }

    @Test
    void unrelatedOrOldGeometryXoscIsRejectedInsteadOfRunningAsXosc2() {
        assertThatThrownBy(() -> Xosc.read("<OpenSCENARIO><ParameterDeclarations /></OpenSCENARIO>")).isInstanceOf(Bundle.BundleError.class).hasMessageContaining("vs_format");
        String v1 = XoscExport.export(Bundle.readSpec(ir())).replace(Xosc.FORMAT, "vehicsim.xosc/v1");
        assertThatThrownBy(() -> Xosc.read(v1)).isInstanceOf(Bundle.BundleError.class).hasMessageContaining("xuất lại từ web");
    }
}
