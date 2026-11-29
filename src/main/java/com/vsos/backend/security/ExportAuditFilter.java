package com.vsos.backend.security;

import com.vsos.backend.common.audit.AuditLog;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.util.Map;
import java.util.regex.Pattern;

/** Metadata only; records an HTTP result, not proof that the client received all bytes. */
public final class ExportAuditFilter extends OncePerRequestFilter {
    private final ExportAlertService alerts;
    public ExportAuditFilter() { this(null); }
    public ExportAuditFilter(ExportAlertService alerts) { this.alerts = alerts; }
    static final String VERIFIED_PROJECT = ExportAuditFilter.class.getName() + ".project";
    private static final String ROOT = "/api/v1/vehicsim";
    private static final Pattern RESOURCE = Pattern.compile("/api/v1/vehicsim/(?:runs|families|variants|regression)/([0-9]+)/.*|/api/v1/vehicsim/analysis/v3/(?:sources|reports|handoffs)/([0-9a-fA-F-]{1,64})(?:/download)?");
    private static final Map<String, Pattern> GET_EXPORTS = Map.ofEntries(
            Map.entry("run_bundle", Pattern.compile("/runs/[0-9]+/bundle")),
            Map.entry("run_xosc", Pattern.compile("/runs/[0-9]+/xosc")),
            Map.entry("family_xosc", Pattern.compile("/families/[0-9]+/xosc\\.zip")),
            Map.entry("variant_collection", Pattern.compile("/variants/[0-9]+/collection")),
            Map.entry("sensor_file", Pattern.compile("/runs/[0-9]+/carla-files/[^/]+")),
            Map.entry("video", Pattern.compile("/runs/[0-9]+/carla-video")),
            Map.entry("video_url", Pattern.compile("/runs/[0-9]+/carla-video-url")),
            Map.entry("regression_export", Pattern.compile("/regression/[0-9]+/export\\.(json|csv)")),
            Map.entry("failures_csv", Pattern.compile("/failures\\.csv")),
            Map.entry("analysis_source", Pattern.compile("/analysis/v3/sources/[0-9a-fA-F-]+/download")),
            Map.entry("analysis_report_download", Pattern.compile("/analysis/v3/reports/[0-9a-fA-F-]+/download")),
            Map.entry("analysis_handoff", Pattern.compile("/analysis/v3/handoffs/[0-9a-fA-F-]+/download")),
            Map.entry("analysis_report", Pattern.compile("/analysis/v3/reports/[0-9a-fA-F-]+"))
    );

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String kind = kind(request);
        var auth = SecurityContextHolder.getContext().getAuthentication();
        CustomUserDetails user = auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof CustomUserDetails u ? u : null;
        boolean completed = false;
        try {
            chain.doFilter(request, response);
            completed = true;
        } finally {
            if (kind != null && user != null) {
                Object project = request.getAttribute(VERIFIED_PROJECT);
                AuditLog.event("data.export", completed ? "response" : "exception", "user_id", user.getUser().getId(),
                        "project_id", project instanceof Long ? project : null, "kind", kind, "requested_id", resourceId(request),
                        "status", completed ? response.getStatus() : null);
                if (alerts != null && completed) alerts.observe(user.getUser().getId(), project instanceof Long p ? p : null,
                        kind, resourceId(request), response.getStatus());
            }
        }
    }

    static String kind(HttpServletRequest request) {
        String path = path(request);
        if (path == null || !path.startsWith(ROOT + "/")) return null;
        String relative = path.substring(ROOT.length());
        if ("POST".equals(request.getMethod()) && "/scenarios/xosc".equals(relative)) return "scenario_xosc";
        if (!"GET".equals(request.getMethod())) return null;
        return GET_EXPORTS.entrySet().stream().filter(e -> e.getValue().matcher(relative).matches())
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    private static String resourceId(HttpServletRequest request) {
        var match = RESOURCE.matcher(path(request));
        return match.matches() ? (match.group(1) != null ? match.group(1) : match.group(2)) : null;
    }

    private static String path(HttpServletRequest request) {
        return UrlPathHelper.defaultInstance.getPathWithinApplication(request);
    }
}
