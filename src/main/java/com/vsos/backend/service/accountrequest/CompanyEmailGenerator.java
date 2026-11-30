package com.vsos.backend.service.accountrequest;

import com.vsos.backend.common.Vs.InvalidRequestException;
import java.text.Normalizer;
import java.util.Locale;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;

/** Stable Vietnamese name transliteration; allocation is rechecked while holding the creation lock. */
@Component
public class CompanyEmailGenerator {
    private static String ascii(String value) {
        if (value == null) return "";
        return Normalizer.normalize(value.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
    public String base(String first, String last, String middle) {
        String given = ascii(first), family = ascii(last);
        if (given.isEmpty() || family.isEmpty())
            throw new InvalidRequestException("Không thể tạo email từ họ tên; hãy kiểm tra lại file");
        StringBuilder result = new StringBuilder(given).append(family.charAt(0));
        if (middle != null) for (String part : middle.strip().split("(?U)\\s+")) {
            String normalized = ascii(part);
            if (!normalized.isEmpty()) result.append(normalized.charAt(0));
        }
        return result.toString();
    }
    public String allocate(String first, String last, String middle, Predicate<String> unavailable) {
        String base = base(first, last, middle);
        for (int n = 1; n <= 100000; n++) {
            String suffix = n == 1 ? "" : Integer.toString(n);
            String candidate = base.substring(0, Math.min(base.length(), 64 - suffix.length())) + suffix + "@vehicsim.com";
            if (!unavailable.test(candidate)) return candidate;
        }
        throw new InvalidRequestException("Không thể cấp email công ty cho họ tên này");
    }
}
