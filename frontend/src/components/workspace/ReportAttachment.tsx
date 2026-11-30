"use client";

import { useState } from "react";
import { vehicsimApi } from "@/services/vehicsim";
import type { WorkspaceReport } from "@/types/vehicsim";

export const REPORT_ATTACHMENT_MAX_BYTES = 5 * 1024 * 1024;

export function ReportFileInput({ onChange, disabled }: { onChange: (file: File | null) => void; disabled: boolean }) {
  return (
    <label className="flex flex-col gap-1">
      <span className="text-[12px] font-semibold text-vehicsim-muted">Tệp đính kèm (không bắt buộc, tối đa 5 MiB)</span>
      <input
        type="file"
        accept=".png,.jpg,.jpeg,.gif,.webp,.pdf,.txt,.csv,.docx,.xlsx,.pptx,.zip"
        disabled={disabled}
        onChange={(e) => onChange(e.target.files?.[0] ?? null)}
        className="w-full rounded-[12px] border border-solid border-vehicsim-line bg-vehicsim-surface px-3 py-2 text-[13px] text-vehicsim-ink disabled:opacity-60"
      />
      <span className="text-[12px] text-vehicsim-faint">Hỗ trợ ảnh, PDF, TXT, CSV, DOCX, XLSX, PPTX và ZIP.</span>
    </label>
  );
}

export function ReportFileDownload({ report }: { report: WorkspaceReport }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const attachment = report.attachment;
  if (!attachment) return null;
  const download = async () => {
    setBusy(true);
    setError(null);
    try {
      await vehicsimApi.downloadReportAttachment(report.id, attachment.file_name);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không tải được tệp đính kèm");
    } finally {
      setBusy(false);
    }
  };
  return (
    <div className="text-[12px] text-vehicsim-muted">
      <button type="button" disabled={busy} onClick={download} className="break-all text-left font-semibold text-vehicsim-decision underline disabled:opacity-60">
        {busy ? "Đang tải…" : `Tải tệp: ${attachment.file_name}`}
      </button>
      {error && <p role="alert" className="text-vehicsim-danger">{error}</p>}
    </div>
  );
}
