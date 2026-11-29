package com.vsos.backend.security;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.vsos.backend.entity.user.User;
import com.vsos.backend.entity.user.Role;
import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.repository.common.Row;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;

class ExportAuditFilterTest {
    final Logger audit = (Logger) LoggerFactory.getLogger("audit");
    final ListAppender<ILoggingEvent> events = new ListAppender<>();

    @AfterEach void cleanup() { audit.detachAppender(events); events.stop(); SecurityContextHolder.clearContext(); }

    @Test void exportUsesVerifiedMetadataAndNeverLogsInputOrToken() throws Exception {
        events.start(); audit.addAppender(events);
        var user = new CustomUserDetails(User.builder().id(77L).email("private@example.invalid").passwordHash("hash").build());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, java.util.List.of()));
        var request = request("GET", "/api/v1/vehicsim/runs/42/carla-video-url");
        request.setQueryString("token=secret&download=true");
        request.addHeader("Authorization", "Bearer secret");
        request.addHeader("X-VehicSim-Project", "999");
        var response = new MockHttpServletResponse();
        new ExportAuditFilter().doFilter(request, response, (req, res) -> {
            req.setAttribute(ExportAuditFilter.VERIFIED_PROJECT, 5L);
            ((MockHttpServletResponse) res).setStatus(200);
        });
        assertThat(events.list).hasSize(1);
        String line = events.list.getFirst().getFormattedMessage();
        assertThat(line).contains("event=data.export", "outcome=response", "user_id=77", "project_id=5", "kind=video_url", "requested_id=42", "status=200")
                .doesNotContain("secret", "private@example.invalid", "999");
    }

    @Test void unrelatedRequestsAreNotExportEventsAndDeniedExportIsNotSuccess() throws Exception {
        events.start(); audit.addAppender(events);
        var user = new CustomUserDetails(User.builder().id(2L).email("a@example.invalid").passwordHash("hash").build());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, java.util.List.of()));
        var filter = new ExportAuditFilter();
        filter.doFilter(request("GET", "/api/v1/vehicsim/runs/42"), new MockHttpServletResponse(), (req, res) -> {});
        filter.doFilter(request("POST", "/api/v1/vehicsim/runs/42/bundle"), new MockHttpServletResponse(), (req, res) -> {});
        assertThat(events.list).isEmpty();
        var denied = new MockHttpServletResponse();
        filter.doFilter(request("GET", "/api/v1/vehicsim/regression/4/export.csv"), denied,
                (req, res) -> ((MockHttpServletResponse) res).setStatus(403));
        assertThat(events.list).hasSize(1);
        assertThat(events.list.getFirst().getFormattedMessage()).contains("kind=regression_export", "status=403").doesNotContain("outcome=success");
    }

    @Test void knownExportRoutesDoNotMatchSimilarNonExportRoutes() {
        for (String path : java.util.List.of("/runs/1/bundle", "/runs/1/xosc", "/families/2/xosc.zip", "/variants/3/collection",
                "/runs/1/carla-files/frames.csv", "/runs/1/carla-video", "/runs/1/carla-video-url", "/regression/2/export.json",
                "/regression/2/export.csv", "/failures.csv", "/analysis/v3/sources/abcd-1234/download",
                "/analysis/v3/reports/abcd-1234", "/analysis/v3/handoffs/abcd-1234/download"))
            assertThat(ExportAuditFilter.kind(request("GET", "/api/v1/vehicsim" + path))).as(path).isNotNull();
        for (String path : java.util.List.of("/runs/1", "/runs/1/carla-data", "/analysis/v3/sources", "/analysis/v3/reports/abcd-1234/other", "/failures.csv/extra"))
            assertThat(ExportAuditFilter.kind(request("GET", "/api/v1/vehicsim" + path))).as(path).isNull();
        assertThat(ExportAuditFilter.kind(request("POST", "/api/v1/vehicsim/scenarios/xosc"))).isEqualTo("scenario_xosc");
        assertThat(ExportAuditFilter.kind(request("GET", "/api/v1/vehicsim/runs/%34%32/bundle"))).isEqualTo("run_bundle");
    }

    @Test void projectMetadataComesFromResolvedScopeNotRequestHeader() {
        var user = new CustomUserDetails(User.builder().id(77L).email("a@example.invalid").passwordHash("hash")
                .role(Role.builder().code(RoleCode.REVIEWER).name("Reviewer").build()).build());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, java.util.List.of()));
        var req = request("GET", "/api/v1/vehicsim/runs/42/bundle");
        req.addHeader("X-VehicSim-Project", "999");
        var reviewer = org.mockito.Mockito.mock(ReviewerScope.class);
        org.mockito.Mockito.when(reviewer.project(77L, 999L)).thenReturn(new Row(java.util.Map.of("id", 5L)));
        var access = new ProjectAccess(req, org.mockito.Mockito.mock(ProjectScope.class), reviewer);
        assertThat(access.currentProject().lng("id")).isEqualTo(5L);
        assertThat(req.getAttribute(ExportAuditFilter.VERIFIED_PROJECT)).isEqualTo(5L);
    }

    @Test void advisoryReceivesOnlyVerifiedProjectAndResponseStatus() throws Exception {
        var user = new CustomUserDetails(User.builder().id(77L).email("a@example.invalid").passwordHash("hash").build());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, java.util.List.of()));
        var alerts = org.mockito.Mockito.mock(ExportAlertService.class);
        var req = request("GET", "/api/v1/vehicsim/runs/42/bundle");
        req.addHeader("X-VehicSim-Project", "999");
        new ExportAuditFilter(alerts).doFilter(req, new MockHttpServletResponse(), (r, response) -> r.setAttribute(ExportAuditFilter.VERIFIED_PROJECT, 5L));
        org.mockito.Mockito.verify(alerts).observe(77L, 5L, "run_bundle", "42", 200);
    }

    private static MockHttpServletRequest request(String method, String path) {
        var req = new MockHttpServletRequest(method, path); req.setServletPath(path); return req;
    }
}
