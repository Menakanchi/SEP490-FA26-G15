package com.vsos.backend.service.simulation;

import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.common.Vs.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.task.TaskExecutor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import com.vsos.backend.common.Json;
import com.vsos.backend.config.VehicSimProperties;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Queries;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.service.scenario.FamilyService;
import com.vsos.core.aeb.AebParams;

/**
 * ``POST /runs/{id}/carla-result`` không được làm hỏng dữ liệu: không ghi số CARLA vào run động học (luật cứng 9), không
 * ghi đè run đã có kết quả (nhân đôi ca lỗi), không sửa run của regression đã chốt, và kiểm ``result.json`` như run chạy
 * trong backend. Logic thật, {@link Db} giả.
 */
class CarlaResultSubmissionTest {

    private static final long PROJECT = 1L;
    private static final long RUN = 42L;
    private static final long USER = 5L;
    private static final String CARLA = "carla-0.9.16";

    private Db db;
    private ApplicationEventPublisher events;
    private PlatformTransactionManager transactions;
    private RunService service;
    private Map<String, Object> run;
    private com.vsos.backend.service.analysis.FailureAnalysisService resultStore;

    @BeforeEach
    void setUp() {
        db = mock(Db.class);
        events = mock(ApplicationEventPublisher.class);
        transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        Queries queries = mock(Queries.class);
        when(queries.aebValues(9L)).thenReturn(AebParams.DEFAULT.asCodes());
        resultStore=mock(com.vsos.backend.service.analysis.FailureAnalysisService.class);
        service = new RunService(db, queries, mock(VehicSimProperties.class), mock(TaskExecutor.class), events,
                new TransactionTemplate(transactions), mock(FamilyService.class), resultStore);
        run = new HashMap<>(Map.of("id", RUN, "project_id", PROJECT, "status", "FAILED", "simulator_version", CARLA,
                "fixed_delta_seconds", 0.05, "random_seed", 48042L, "scenario_id", 7L,
                "scenario_version_id", 8L, "aeb_version_id", 9L, "carla_vehicle_model_id", 10L));
        run.put("regression_test_id", null);
        when(db.first(startsWith("SELECT * FROM simulation_runs"), any(Object[].class))).thenAnswer(i -> new Row(run));
        when(db.scalar(startsWith("SELECT COUNT(*) FROM regression_tests"), any(Object[].class))).thenReturn(0L);
    }

    private static Map<String, Object> result(String simulator) {
        Map<String, Object> outcome = new LinkedHashMap<>();
        outcome.put("frames", List.of());
        outcome.put("events", List.of());
        outcome.put("metrics", Map.of("collision", false));
        outcome.put("end_reason", "STOPPED");
        outcome.put("duration_s", 6.0);
        outcome.put("params", AebParams.DEFAULT.asDict());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("format", RunService.RESULT_FORMAT);
        result.put("simulator", simulator);
        result.put("seed", 48042L);
        result.put("source", Map.of("run_id", RUN, "scenario_id", 7L, "scenario_version_id", 8L,
                "aeb_version_id", 9L, "carla_vehicle_model_id", 10L));
        result.put("outcome", outcome);
        result.put("evaluation", Map.of("chain", List.of(), "aeb_result", Map.of()));
        result.put("artifacts", Map.of("video", "C:/Windows/System32/config/SAM"));
        return result;
    }

    private void assertNothingWritten() {
        verify(db, never()).update(anyString(), any(Object[].class));
        verify(db, never()).insert(anyString(), any(Object[].class));
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void acceptsResultForFailedCarlaRunAndIgnoresClientArtifactPaths() {
        Map<String, Object> reply = service.submitCarlaResult(PROJECT, RUN, USER, result(CARLA));

        assertThat(reply).containsEntry("status", "COMPLETED");
        verify(db).update(startsWith("DELETE FROM failures"), any(Object[].class));
        verify(db).update(startsWith("UPDATE simulation_runs SET status = ?"), any(Object[].class));
        verify(db, never()).insert(startsWith("INSERT INTO simulation_artifacts"), any(Object[].class));
        verify(events).publishEvent(new RunService.RunFinished(RUN));
    }

    @Test
    void archivedProjectCannotImportCarlaResult() {
        when(db.first(startsWith("SELECT p.status"), any(Object[].class))).thenReturn(
                new Row(Json.obj("status", "ARCHIVED", "workspace_id", 3L, "workspace_status", "ACTIVE", "user_role", "ENGINEER", "member_id", USER)));
        assertThatThrownBy(() -> service.submitCarlaResultFromUi(PROJECT, RUN, USER, result(CARLA)))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertNothingWritten();
    }

    @Test
    void neverWritesCarlaNumbersIntoAKinematicRun() {
        run.put("simulator_version", "vehicsim-kinematic-1.1");
        assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, result(CARLA)))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("động học");
        assertNothingWritten();
    }

    @Test
    void completedOrRunningRunsAreNotOverwritten() {
        for (String status : List.of("COMPLETED", "RUNNING")) {
            run.put("status", status);
            assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, result(CARLA)))
                    .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        }
        assertNothingWritten();
    }

    @Test
    void runOfAFinishedRegressionTestIsLocked() {
        run.put("regression_test_id", 30L);
        when(db.scalar(startsWith("SELECT COUNT(*) FROM regression_tests"), any(Object[].class))).thenReturn(1L);
        assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, result(CARLA)))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        assertNothingWritten();
    }

    @Test
    void resultMustMatchTheRunsSimulatorAndFormat() {
        assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, result("carla-0.9.15")))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("carla-0.9.16");
        Map<String, Object> noEvaluation = result(CARLA);
        noEvaluation.remove("evaluation");
        assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, noEvaluation))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("evaluation");
        assertNothingWritten();
    }

    @Test
    void resultModeMustMatchRunBeforeWriting() {
        for (String mode : List.of("ON", "OFF")) {
            run.put("aeb_mode", mode);
            Map<String, Object> payload = result(CARLA);
            Json.asMap(payload.get("outcome")).put("case", Map.of("aeb_mode", mode.equals("ON") ? "OFF" : "ON"));
            assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, payload))
                    .isInstanceOf(InvalidRequestException.class).hasMessageContaining("aeb_mode");
        }
        run.put("aeb_mode", "OFF");
        assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, result(CARLA)))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("aeb_mode");
        assertNothingWritten();
    }

    @Test
    void rejectsMalformedResultModeBeforeWriting() {
        for (Object mode : new Object[]{null, "off", 1, true, List.of("OFF")}) {
            Map<String, Object> payload = result(CARLA);
            Map<String, Object> caseFields = new HashMap<>();
            caseFields.put("aeb_mode", mode);
            Json.asMap(payload.get("outcome")).put("case", caseFields);
            assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, payload))
                    .isInstanceOf(InvalidRequestException.class).hasMessageContaining("aeb_mode");
        }
        Map<String, Object> payload = result(CARLA);
        Json.asMap(payload.get("outcome")).put("case", "OFF");
        assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, payload))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("outcome.case");
        assertNothingWritten();
    }

    @Test
    void acceptsMatchingExplicitOffMode() {
        run.put("aeb_mode", "OFF");
        Map<String, Object> payload = result(CARLA);
        Json.asMap(payload.get("outcome")).put("case", Map.of("aeb_mode", "OFF"));
        assertThat(service.submitCarlaResult(PROJECT, RUN, USER, payload)).containsEntry("status", "COMPLETED");
    }

    @Test
    void acceptsMatchingExplicitOnMode() {
        run.put("aeb_mode", "ON");
        Map<String, Object> payload = result(CARLA);
        Json.asMap(payload.get("outcome")).put("case", Map.of("aeb_mode", "ON"));
        assertThat(service.submitCarlaResult(PROJECT, RUN, USER, payload)).containsEntry("status", "COMPLETED");
    }

    @Test
    void matchingIdsCannotHideMissingOrDifferentActualAebParameters() {
        for (String code : AebParams.CODES) {
            String key = code.toLowerCase(java.util.Locale.ROOT);
            for (Object wrong : new Object[]{null, 99.0, "1.5", Double.NaN, Double.POSITIVE_INFINITY}) {
                Map<String, Object> payload = result(CARLA);
                Json.asMap(Json.asMap(payload.get("outcome")).get("params")).put(key, wrong);
                assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, payload))
                        .isInstanceOf(InvalidRequestException.class).hasMessageContaining("outcome.params." + key);
            }
        }
        Map<String, Object> missing = result(CARLA);
        Json.asMap(missing.get("outcome")).remove("params");
        assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, missing))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("outcome.params");
        assertNothingWritten();
    }

    @Test
    void rejectsMissingWrongOrNonIntegerSeedBeforeWriting() {
        for (Object seed : new Object[]{null, 999L, 48042.5, "48042"}) {
            Map<String, Object> payload = result(CARLA);
            payload.put("seed", seed);
            assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, payload))
                    .isInstanceOf(InvalidRequestException.class).hasMessageContaining("seed");
        }
        assertNothingWritten();
    }

    @Test
    void everySourceIdentifierMustMatchTheRunBeforeWriting() {
        for (String key : List.of("run_id", "scenario_id", "scenario_version_id", "aeb_version_id", "carla_vehicle_model_id")) {
            for (Object wrong : new Object[]{null, 999L, 999.5, "42"}) {
                Map<String, Object> payload = result(CARLA);
                Map<String, Object> source = new LinkedHashMap<>(Json.asMap(payload.get("source")));
                source.put(key, wrong);
                payload.put("source", source);
                assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, payload))
                        .isInstanceOf(InvalidRequestException.class).hasMessageContaining("source." + key);
            }
        }
        Map<String, Object> noSource = result(CARLA);
        noSource.remove("source");
        assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, noSource))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("source");
        assertNothingWritten();
    }

    @Test
    void regressionIsNotifiedOnlyAfterTheResultCommits() {
        service.submitCarlaResult(PROJECT, RUN, USER, result(CARLA));

        var order = inOrder(transactions, events);
        order.verify(transactions).commit(any());
        order.verify(events).publishEvent(new RunService.RunFinished(RUN));
    }

    @Test void fullProducerDocumentIsPersistedBeforeCompletionAndCommit()throws Exception {
        var payload=result(CARLA);
        payload.put("producer_extension",Map.of("unprojected_evidence","giữ nguyên dữ liệu bổ sung"));
        service.submitCarlaResult(PROJECT,RUN,USER,payload);
        var original=org.mockito.ArgumentCaptor.forClass(byte[].class);
        var order=inOrder(resultStore,db,transactions,events);
        order.verify(resultStore).persistProducerResultForRun(any(Row.class),original.capture());
        assertThat(new String(original.getValue(),java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(Json.write(payload));
        order.verify(db).update(startsWith("UPDATE simulation_runs SET status"),any(Object[].class));
        order.verify(transactions).commit(any());
        order.verify(events).publishEvent(new RunService.RunFinished(RUN));
    }

    @Test void failedOfficialPersistenceCannotCompleteOrNotifyDownstream()throws Exception {
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("isolated storage failure"))
                .when(resultStore).persistProducerResultForRun(any(Row.class),any(byte[].class));
        assertThatThrownBy(()->service.submitCarlaResult(PROJECT,RUN,USER,result(CARLA)))
                .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
        verify(transactions).rollback(any());
        verify(transactions,never()).commit(any());
        verify(db,never()).update(startsWith("UPDATE simulation_runs SET status"),any(Object[].class));
        verifyNoInteractions(events);
    }

    @Test void externalResultRetainsExactBytesWithoutFollowingArtifactPaths()throws Exception {
        when(db.first(startsWith("SELECT p.status"),any(Object[].class))).thenReturn(new Row(Json.obj(
                "status","ACTIVE","workspace_id",3L,"workspace_status","ACTIVE","user_role","ENGINEER","member_id",USER)));
        byte[] bytes=(" \n"+Json.write(result(CARLA))+"\n ").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        service.submitCarlaResultBytesFromUi(PROJECT,RUN,USER,bytes);
        var captured=org.mockito.ArgumentCaptor.forClass(byte[].class);
        verify(resultStore).persistProducerResultForRun(any(Row.class),captured.capture());
        assertThat(captured.getValue()).isEqualTo(bytes);
        verify(db,never()).insert(startsWith("INSERT INTO simulation_artifacts"),any(Object[].class));
    }

    @Test
    void springListenerStartsAFreshTransactionAfterUploadCompletes() {
        // Lifecycle transaction/proxy thật; Db giả nên không cần MySQL hoặc ghi dữ liệu demo.
        var manager = new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() { return new Object(); }

            @Override
            protected boolean isExistingTransaction(Object transaction) {
                return TransactionSynchronizationManager.isActualTransactionActive();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) { }

            @Override
            protected void doCommit(DefaultTransactionStatus status) { }

            @Override
            protected void doRollback(DefaultTransactionStatus status) { }
        };
        var template = new TransactionTemplate(manager);
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(TransactionSynchronizationManager.isSynchronizationActive()).isFalse();
            template.executeWithoutResult(status -> assertThat(status.isNewTransaction()).isTrue());
            return null;
        }).when(events).publishEvent(any(Object.class));
        Queries queries = mock(Queries.class);
        when(queries.aebValues(9L)).thenReturn(AebParams.DEFAULT.asCodes());
        var target = new RunService(db, queries, mock(VehicSimProperties.class), mock(TaskExecutor.class),
                events, template, mock(FamilyService.class), mock(com.vsos.backend.service.analysis.FailureAnalysisService.class));
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));

        ((RunService) proxy.getProxy()).submitCarlaResult(PROJECT, RUN, USER, result(CARLA));

        verify(events).publishEvent(new RunService.RunFinished(RUN));
    }

    @Test
    void persistenceFailureRollsBackWithoutNotifyingRegression() {
        when(db.update(startsWith("UPDATE simulation_runs SET status = ?"), any(Object[].class)))
                .thenThrow(new IllegalStateException("write failed"));

        assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, result(CARLA)))
                .isInstanceOf(IllegalStateException.class).hasMessage("write failed");
        verify(transactions).rollback(any());
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void retriesWholeResultTransactionAfterLockConflictAndNotifiesOnce() throws Exception {
        doThrow(new CannotAcquireLockException("deadlock")).doNothing()
                .when(resultStore).persistProducerResultForRun(any(Row.class), any(byte[].class));

        assertThat(service.submitCarlaResult(PROJECT, RUN, USER, result(CARLA)))
                .containsEntry("status", "COMPLETED");
        verify(transactions, times(2)).getTransaction(any());
        verify(transactions).rollback(any());
        verify(transactions).commit(any());
        verify(resultStore, times(2)).persistProducerResultForRun(any(Row.class), any(byte[].class));
        verify(events).publishEvent(new RunService.RunFinished(RUN));
    }

    @Test
    void repeatedLockConflictsStopWithoutNotifyingRegression() throws Exception {
        doThrow(new CannotAcquireLockException("deadlock"))
                .when(resultStore).persistProducerResultForRun(any(Row.class), any(byte[].class));

        assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, result(CARLA)))
                .isInstanceOf(CannotAcquireLockException.class);
        verify(transactions, times(4)).rollback(any());
        verify(transactions, never()).commit(any());
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void failedCommitDoesNotNotifyRegression() {
        doThrow(new TransactionSystemException("commit failed")).when(transactions).commit(any());

        assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, result(CARLA)))
                .isInstanceOf(TransactionSystemException.class);
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void runOutsideTheProjectIsNotFound() {
        when(db.first(startsWith("SELECT * FROM simulation_runs"), any(Object[].class))).thenReturn(null);
        assertThatThrownBy(() -> service.submitCarlaResult(PROJECT, RUN, USER, result(CARLA))).isInstanceOf(NotFoundException.class);
        assertNothingWritten();
    }
}
