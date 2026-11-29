package com.vsos.backend.security;

import com.vsos.backend.common.audit.AuditLog;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/** Optional advisory signal, not a determination that data was leaked. */
@Service
public class ExportAlertService {
    private static final Logger LOG = LoggerFactory.getLogger(ExportAlertService.class);
    private static final Set<String> KINDS = Set.of("run_bundle", "run_xosc", "family_xosc", "variant_collection",
            "regression_export", "analysis_source", "analysis_report", "analysis_report_download", "analysis_handoff");
    private static final DefaultRedisScript<Long> COUNT = new DefaultRedisScript<>("""
            local t = redis.call('TIME')
            local now = tonumber(t[1])
            local window = tonumber(ARGV[1])
            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now - window)
            redis.call('ZADD', KEYS[1], now, ARGV[3])
            redis.call('EXPIRE', KEYS[1], window)
            local threshold = tonumber(ARGV[2])
            local count = redis.call('ZCARD', KEYS[1])
            if count > threshold then redis.call('ZREMRANGEBYRANK', KEYS[1], 0, count - threshold - 1) end
            if count >= threshold then
                if redis.call('SET', KEYS[2], '1', 'EX', window, 'NX') then return 1 end
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final boolean enabled;
    private final int threshold;
    private final int window;

    public ExportAlertService(StringRedisTemplate redis,
            @Value("${app.dlp.export-alert.enabled:false}") boolean enabled,
            @Value("${app.dlp.export-alert.threshold:20}") int threshold,
            @Value("${app.dlp.export-alert.window-seconds:300}") int window) {
        this.redis = redis; this.enabled = enabled; this.threshold = threshold; this.window = window;
    }

    @PostConstruct void validate() {
        if (enabled && (threshold < 2 || threshold > 1000 || window < 10 || window > 86400))
            throw new IllegalStateException("Invalid DLP alert threshold/window");
    }

    void observe(long userId, Long projectId, String kind, String resourceId, int status) {
        if (!enabled || projectId == null || resourceId == null || status != 200 || !KINDS.contains(kind)) return;
        String normalizedKind = kind.equals("analysis_report_download") ? "analysis_report" : kind;
        String key = "dlp:export:{" + userId + ":" + projectId + "}";
        try {
            Long triggered = redis.execute(COUNT, List.of(key, key + ":alert"), Integer.toString(window),
                    Integer.toString(threshold), normalizedKind + ":" + resourceId);
            if (Long.valueOf(1L).equals(triggered)) AuditLog.event("data.export_alert", "review",
                    "user_id", userId, "project_id", projectId, "threshold", threshold, "window_s", window);
            else if (triggered == null) LOG.warn("DLP export signal unavailable");
        } catch (RuntimeException e) {
            // Advisory only: storage outages must not deny or modify an authorized export.
            LOG.warn("DLP export signal unavailable");
        }
    }
}
