package com.vsos.backend.service.optimization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vsos.backend.common.Json;
import com.vsos.backend.config.MoboProperties;
import com.vsos.backend.config.VehicSimProperties;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Queries;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.service.aeb.AebService;
import com.vsos.backend.service.analysis.AnalysisService;
import com.vsos.backend.service.regression.RegressionService;
import com.vsos.backend.service.scenario.FamilyService;
import com.vsos.backend.service.simulation.RunService;
import com.vsos.core.mobo.MoboProposal;
import com.vsos.core.mobo.MoboTrial;
import com.vsos.core.mobo.ParameterBounds;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.task.SyncTaskExecutor;

class PythonMoboClientTest {

    @Test
    void boundsRejectNonFiniteValuesAndRoundTripNormalize() {
        ParameterBounds bounds = ParameterBounds.defaults();
        Map<String, Double> params = new LinkedHashMap<>();
        for (String key : ParameterBounds.PARAM_KEYS) {
            params.put(key, bounds.lower(key));
        }
        assertThat(bounds.isValid(params)).isTrue();
        for (String key : ParameterBounds.PARAM_KEYS) {
            for (double bad : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                params.put(key, bad);
                assertThat(bounds.isValid(params)).as("%s = %s", key, bad).isFalse();
            }
            params.put(key, bounds.lower(key));
        }

        Map<String, Double> ok = Map.of(
                "TTC_THRESHOLD", 1.8,
                "BRAKE_ACTIVATION_DELAY", 0.2,
                "BRAKE_BUILDUP_RATE", 15.0,
                "MAX_DECELERATION", 8.0);
        double[] unit = bounds.normalize(ok);
        for (double u : unit) {
            assertThat(u).isBetween(0.0, 1.0);
        }
        assertThat(bounds.denormalize(unit).get("TTC_THRESHOLD")).isCloseTo(1.8, within(0.01));
    }

    @ParameterizedTest
    @ValueSource(strings = {"TTC_THRESHOLD", "BRAKE_ACTIVATION_DELAY", "BRAKE_BUILDUP_RATE", "MAX_DECELERATION"})
    void boundsRejectInvertedMinMax(String key) {
        Map<String, double[]> ranges = new LinkedHashMap<>(ParameterBounds.DEFAULT);
        double[] original = ranges.get(key);
        ranges.put(key, new double[] {original[1], original[0]});
        assertThatThrownBy(() -> new ParameterBounds(ranges))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("bound min cannot exceed max: " + key);
    }

    @Test
    void optimizationServiceDelegatesExclusivelyToPythonMoboClient() {
        PythonMoboClient client = mock(PythonMoboClient.class);
        Map<String, Double> proposed = new LinkedHashMap<>(Map.of(
                "TTC_THRESHOLD", 2.125,
                "BRAKE_ACTIVATION_DELAY", 0.145,
                "BRAKE_BUILDUP_RATE", 13.5,
                "MAX_DECELERATION", 8.2));
        when(client.propose(any(), any(), anyInt(), anyLong()))
                .thenReturn(new MoboProposal(proposed, MoboProposal.ACQUISITION, 0.234567, List.of(1, 3)));

        OptimizationService service = new OptimizationService(
                mock(Db.class), mock(Queries.class), mock(RunService.class), mock(AebService.class),
                mock(RegressionService.class), mock(FamilyService.class), mock(VehicSimProperties.class),
                new SyncTaskExecutor(), mock(AnalysisService.class), null, client);

        Row optRun = new Row(Map.of("search_space_json", "{}"));
        Map<String, Object> result = service.proposeCandidate(optRun, List.of(), 5);

        verify(client).propose(any(), any(), anyInt(), anyLong());
        assertThat(result).containsEntry("sampling_source", MoboProposal.ACQUISITION);
        assertThat(result).containsEntry("acquisition_value", 0.234567);
        assertThat(result).containsEntry("pareto_trial_numbers", List.of(1, 3));
        assertThat(Json.asMap(result.get("proposed_params"))).containsEntry("TTC_THRESHOLD", 2.125);
    }

    @Test
    void optimizationServiceFailsFastWhenBoTorchClientMissing() {
        OptimizationService service = new OptimizationService(
                mock(Db.class), mock(Queries.class), mock(RunService.class), mock(AebService.class),
                mock(RegressionService.class), mock(FamilyService.class), mock(VehicSimProperties.class),
                new SyncTaskExecutor(), mock(AnalysisService.class), null, null);
        Row optRun = new Row(Map.of("search_space_json", "{}"));
        assertThatThrownBy(() -> service.proposeCandidate(optRun, List.of(), 5))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PythonMoboClient");
    }

    @Test
    void endToEndJavaToBoTorchBridgeProposesInitialAndAcquisitionCandidates() {
        Path unixVenv = Path.of("mobo/.venv/bin/python");
        Path winVenv = Path.of("mobo/.venv/Scripts/python.exe");
        assumeTrue(Files.isExecutable(unixVenv) || Files.isRegularFile(winVenv),
                "Skipping live BoTorch bridge test because mobo/.venv is not installed");

        PythonMoboClient client = new PythonMoboClient(new MoboProperties("", "mobo/bridge.py", 60));
        try {
            Map<String, Object> pong = client.ping();
            assertThat(pong).containsEntry("ok", true).containsEntry("engine", "botorch");

            ParameterBounds bounds = ParameterBounds.defaults();
            List<MoboTrial> trials = new ArrayList<>();
            for (int n = 1; n <= 5; n++) {
                MoboProposal proposal = client.propose(bounds, trials, 3, 42L);
                assertThat(bounds.isValid(proposal.params())).isTrue();
                assertThat(proposal.samplingSource())
                        .isEqualTo(n <= 3 ? MoboProposal.INITIAL_DESIGN : MoboProposal.ACQUISITION);
                if (n > 3) {
                    assertThat(proposal.acquisitionValue()).isNotNull().isGreaterThanOrEqualTo(0.0);
                }
                double ttc = proposal.params().get("TTC_THRESHOLD");
                double delay = proposal.params().get("BRAKE_ACTIVATION_DELAY");
                double buildup = proposal.params().get("BRAKE_BUILDUP_RATE");
                double decel = proposal.params().get("MAX_DECELERATION");
                trials.add(new MoboTrial(
                        n,
                        proposal.params(),
                        0.25 * buildup + 0.3 * decel + 0.5 / (delay + 0.05),
                        Math.max(0.0, 18.0 - ((ttc - delay) * 8.5 + decel * 0.8)),
                        Math.max(8.0, 10.0 + ttc * 4.0 - decel * 0.9),
                        false));
            }
        } finally {
            client.close();
        }
    }
}
