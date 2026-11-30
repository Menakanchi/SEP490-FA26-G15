package com.vsos.backend.service.workspace;

import com.vsos.backend.common.Vs.NotFoundException;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.repository.workspace.WorkspaceReportRepository;
import org.springframework.stereotype.Service;

@Service
public class ReportAttachmentService {
    private final WorkspaceReportService reports;
    private final WorkspaceReportRepository repository;

    public ReportAttachmentService(WorkspaceReportService reports, WorkspaceReportRepository repository) {
        this.reports = reports;
        this.repository = repository;
    }

    public Row download(long userId, long reportId) {
        reports.getReport(userId, reportId);
        Row attachment = repository.attachment(reportId);
        if (attachment == null) throw new NotFoundException("file đính kèm");
        return attachment;
    }
}
