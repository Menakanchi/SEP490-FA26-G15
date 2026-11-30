package com.vsos.backend.service.aeb;

import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.common.Vs.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import com.vsos.backend.common.Vs;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Queries;
import com.vsos.backend.repository.common.Row;

/**
 * AEB versions (FE-11, bản tối thiểu cho vòng MVP): tạo cấu hình ứng viên. Port của ``aeb.py``.
 * <p>
 * Ứng viên luôn sinh từ một version cha, chép đủ 4 tham số chỉnh được rồi ghi đè các giá trị được đổi — nên mọi version
 * luôn có đủ bộ tham số, và mọi giá trị phải nằm trong [min_value, max_value] của ``aeb_parameters``.
 */
@Service
public class AebService {

    private final Db db;
    private final Queries queries;

    public AebService(Db db, Queries queries) {
        this.db = db;
        this.queries = queries;
    }

    @Transactional
    public long createCandidate(long projectId, long userId, long parentVersionId, Map<String, Double> values, String label, String notes) {
        return createCandidate(projectId, userId, parentVersionId, values, label, notes, "MANUAL");
    }

    @Transactional
    public long createCandidate(long projectId, long userId, long parentVersionId, Map<String, Double> values, String label, String notes, String source) {
        Row parent = db.first("SELECT * FROM aeb_versions WHERE id = ? AND project_id = ?", parentVersionId, projectId);
        if (parent == null) {
            throw new NotFoundException("parent AEB version");
        }
        Map<String, Double> parentValues = queries.aebValues(parent.lng("id"));
        if (parentValues == null) {
            throw new InvalidRequestException("parent AEB version missing parameter values");
        }
        Map<String, Row> catalog = new LinkedHashMap<>();
        for (Row p : db.list("SELECT * FROM aeb_parameters")) {
            catalog.put(p.str("code"), p);
        }
        List<String> unknown = new ArrayList<>(new TreeSet<>(values.keySet()));
        unknown.removeIf(catalog::containsKey);
        if (!unknown.isEmpty()) {
            throw new InvalidRequestException("tham số không tồn tại: " + unknown);
        }
        for (Map.Entry<String, Double> e : values.entrySet()) {
            Row p = catalog.get(e.getKey());
            // DEF-AEB-01 / DEF-AEB-02: null từng ném NullPointerException, NaN lọt qua phép so khoảng (mọi phép so với NaN đều false) và được lưu.
            if (e.getValue() == null) {
                throw new InvalidRequestException(e.getKey() + " thiếu giá trị");
            }
            if (e.getValue().isNaN()) {
                throw new InvalidRequestException(e.getKey() + " = NaN không phải là số");
            }
            double lo = p.dbl("min_value");
            double hi = p.dbl("max_value");
            if (e.getValue() < lo || e.getValue() > hi) {
                throw new InvalidRequestException(e.getKey() + " = " + e.getValue() + " ngoài khoảng [" + lo + ", " + hi + "] " + p.str("unit"));
            }
        }

        Map<String, Double> merged = new LinkedHashMap<>(parentValues);
        merged.putAll(values);
        if (merged.equals(parentValues)) {
            throw new InvalidRequestException("ứng viên phải khác version cha ít nhất một tham số");
        }

        Object max = db.scalar("SELECT MAX(version_no) FROM aeb_versions WHERE project_id = ?", projectId);
        long nextNumber = (max == null ? 0 : ((Number) max).longValue()) + 1;
        String cleanLabel = label == null ? "" : label.strip();
        String cleanNotes = notes == null ? "" : notes.strip();
        String actualSource = (source == null || source.isBlank()) ? "MANUAL" : source.strip().toUpperCase();
        long versionId = db.insert(
                "INSERT INTO aeb_versions (project_id, version_no, label, source, status, parent_version_id, notes, created_by_user_id, created_date) "
                        + "VALUES (?,?,?,?,?,?,?,?,?)",
                projectId, nextNumber, cleanLabel.isEmpty() ? "v" + nextNumber : cleanLabel, actualSource,
                "OPTIMIZATION".equals(actualSource) ? "DRAFT" : "CANDIDATE", parent.lng("id"),
                cleanNotes.isEmpty() ? null : cleanNotes, userId, Vs.now());
        List<Object[]> rows = new ArrayList<>();
        for (Map.Entry<String, Double> e : merged.entrySet()) {
            rows.add(new Object[]{versionId, catalog.get(e.getKey()).lng("id"), e.getValue()});
        }
        db.batchInsert("INSERT INTO aeb_parameter_values (aeb_version_id, parameter_id, param_value) VALUES (?,?,?)", rows);
        return versionId;
    }
}
