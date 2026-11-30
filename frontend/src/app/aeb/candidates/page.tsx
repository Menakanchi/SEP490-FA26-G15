"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import { EmptyState, ErrorNote, Pagination, PillButton, Tag, fmt, paramValue } from "@/components/VehicSimUi";
import { VehicSimPage } from "@/components/VehicSimPage";
import { useVehicSimContext } from "@/components/VehicSimContext";
import { vehicsimApi } from "@/services/vehicsim";
import type { AebVersion } from "@/types/vehicsim";
import { KEY_PARAMS, PARAM_NAMES } from "@/components/aeb/aebTypes";
import { matchesVersionFilter, VersionColumnFilter, type VersionFilter } from "@/components/aeb/VersionColumnFilter";

export default function AebCandidatesPage() {
  const { ctx, canWrite } = useVehicSimContext();
  const [versions, setVersions] = useState<AebVersion[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    vehicsimApi
      .aebVersions()
      .then(setVersions)
      .catch((err) => setError(err instanceof Error ? err.message : "Không tải được danh sách ứng viên AEB"));
  }, []);

  const baseline = versions?.find((v) => v.status === "BASELINE") ?? null;
  const candidates = versions?.filter((v) => v.status === "CANDIDATE") ?? [];
  const catalog = new Map((ctx?.parameters ?? []).map((p) => [p.code, p]));

  const [page, setPage] = useState(1);
  const [filters, setFilters] = useState<Record<string, VersionFilter>>({});
  const columns = [
    { key: "number", label: "STT", value: (_: AebVersion, index: number) => String(index + 1) },
    { key: "candidate", label: "Ứng viên", value: (candidate: AebVersion) => `AEB ${candidate.label} ${candidate.notes ?? "Không có ghi chú"}` },
    { key: "source", label: "Nguồn gốc", value: (candidate: AebVersion) => candidate.source === "OPTIMIZATION" ? "Sinh từ MOBO" : "Chỉnh tay thủ công" },
    { key: "parameters", label: "Tham số", value: (candidate: AebVersion) => KEY_PARAMS.map(code => `${PARAM_NAMES[code]} ${paramValue(candidate.parameters[code], catalog.get(code)?.unit ?? "")}`).join(" · ") },
    { key: "date", label: "Ngày tạo", value: (candidate: AebVersion) => fmt.date(candidate.created_at) },
    { key: "actions", label: "Thao tác", value: () => [baseline && "So với Baseline", canWrite && "Kiểm thử hồi quy"].filter(Boolean).join(" · ") || "—" },
  ];
  const rows = candidates.map((candidate, index) => ({
    candidate,
    cells: Object.fromEntries(columns.map(column => [column.key, column.value(candidate, index)])),
  }));
  const filteredRows = rows.filter(({ cells }) => Object.entries(filters).every(([key, filter]) => matchesVersionFilter(cells[key], filter)));
  const PAGE_SIZE = 8;
  const pages = Math.max(1, Math.ceil(filteredRows.length / PAGE_SIZE));
  const currentPage = Math.min(page, pages);
  const pagedRows = filteredRows.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE);

  function filterControl(column: typeof columns[number]) {
    return <VersionColumnFilter
      label={column.label}
      choices={[...new Set(rows.map(row => row.cells[column.key]))].sort((a, b) => a.localeCompare(b, "vi", { numeric: true }))}
      filter={filters[column.key]}
      onChange={filter => {
        setFilters(previous => {
          const next = { ...previous };
          if (filter) next[column.key] = filter;
          else delete next[column.key];
          return next;
        });
        setPage(1);
      }}
    />;
  }

  return (
    <VehicSimPage
      step={4}
      crumbs={[{ label: "Cải tiến AEB", href: "/aeb" }, { label: "Ứng viên chờ duyệt" }]}
      actions={
        canWrite && <div className="flex flex-wrap items-center gap-2">
          <PillButton href="/aeb/mobo/new" variant="light">
            + Tối ưu MOBO mới
          </PillButton>
          <PillButton href="/aeb/manual" variant="dark">
            + Chỉnh tay tham số
          </PillButton>
        </div>
      }
    >
      <ErrorNote message={error} />

      <section className="overflow-hidden rounded-xl border border-solid border-vehicsim-line bg-vehicsim-surface shadow-sm">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-solid border-vehicsim-line px-5 py-4">
          <div className="flex flex-wrap items-center gap-3">
            <h2 className="text-[16px] font-bold text-vehicsim-ink">
              Tất cả ứng viên{versions ? ` (${candidates.length})` : ""}
            </h2>
            <Tag tone="info">Ứng viên</Tag>
          </div>
          <Link href="/aeb/versions" className="text-[12px] font-bold text-vehicsim-decision hover:underline">
            Xem toàn bộ phiên bản AEB →
          </Link>
        </div>

        {!versions ? (!error && <p role="status" className="p-5 text-[13px] text-vehicsim-muted">Đang tải danh sách ứng viên…</p>) : candidates.length === 0 ? (
          <div className="p-10">
            <EmptyState title="Chưa có ứng viên AEB nào đang chờ">
              Hãy khởi chạy tối ưu hoá MOBO hoặc tự hiệu chỉnh thủ công để tạo ứng viên AEB mới.
            </EmptyState>
          </div>
        ) : (
          <>
          <div className="flex flex-wrap gap-2 border-b border-vehicsim-line bg-slate-800 p-3 sm:hidden">
            {columns.map(column => <div key={column.key} className="flex items-center gap-1 text-xs font-semibold text-white">{column.label}{filterControl(column)}</div>)}
          </div>
          {filteredRows.length === 0 && <p className="p-8 text-center text-sm text-vehicsim-muted">Không tìm thấy ứng viên phù hợp với bộ lọc.</p>}
          <div className="divide-y divide-vehicsim-line sm:hidden">
            {pagedRows.map(({ candidate: cand }) => <article key={cand.id} className="space-y-3 p-4">
              <div className="flex flex-wrap items-center justify-between gap-2"><h3 className="font-bold">AEB {cand.label}</h3><Tag tone={cand.source === "OPTIMIZATION" ? "ok" : "neutral"}>{cand.source === "OPTIMIZATION" ? "Sinh từ MOBO" : "Chỉnh tay thủ công"}</Tag></div>
              {cand.notes && <p className="break-words text-sm text-vehicsim-muted">{cand.notes}</p>}
              <p className="text-xs text-vehicsim-muted">Ngày tạo: {fmt.date(cand.created_at)}</p>
              <details><summary className="min-h-11 cursor-pointer py-3 text-sm font-semibold text-vehicsim-decision">Xem 4 tham số</summary>
                <dl className="grid grid-cols-2 gap-3">{KEY_PARAMS.map(code => { const def = catalog.get(code); const differs = baseline && cand.parameters[code] !== baseline.parameters[code]; return <div key={code} className="min-w-0"><dt className="text-xs text-vehicsim-muted">{PARAM_NAMES[code] ?? def?.name ?? code}</dt><dd className={differs ? "font-bold text-vehicsim-decision" : "text-vehicsim-ink"}>{paramValue(cand.parameters[code], def?.unit ?? "")}</dd></div>; })}</dl>
              </details>
              <div className="flex flex-wrap gap-2">{baseline && <PillButton href={`/aeb/compare?a=${baseline.id}&b=${cand.id}`}>So với Baseline</PillButton>}{canWrite && <PillButton variant="dark" href={`/validation/regression/new?candidate=${cand.id}`}>Kiểm thử hồi quy</PillButton>}</div>
            </article>)}
          </div>
          <div className="hidden overflow-x-auto sm:block">
            <table className="w-full min-w-[680px] text-left text-[13px]">
              <thead className="border-b border-solid border-slate-700 bg-slate-800 text-[12.5px] font-black uppercase tracking-wider text-white">
                <tr className="h-12">
                  {columns.map(column => <th key={column.key} scope="col" className="px-5 py-3.5"><span className="flex items-center gap-1.5">{column.label}{filterControl(column)}</span></th>)}
                </tr>
              </thead>
              <tbody className="divide-y divide-solid divide-vehicsim-line bg-vehicsim-surface">
                {pagedRows.map(({ candidate: cand, cells }) => (
                  <tr key={cand.id} className="hover:bg-vehicsim-row transition-colors">
                    <td className="w-12 px-3 py-4 text-center font-mono text-[12px] font-bold text-vehicsim-faint tabular-nums">
                      {cells.number}
                    </td>
                    <td className="px-5 py-4 font-bold text-vehicsim-ink">
                      <div className="flex flex-col">
                        <span className="text-[14px]">AEB {cand.label}</span>
                        <span className="text-[11px] text-vehicsim-faint">
                          {cand.notes ? cand.notes : "Không có ghi chú"}
                        </span>
                      </div>
                    </td>
                    <td className="px-5 py-4">
                      <Tag tone={cand.source === "OPTIMIZATION" ? "ok" : "neutral"}>
                        {cand.source === "OPTIMIZATION" ? "Sinh từ MOBO" : "Chỉnh tay thủ công"}
                      </Tag>
                    </td>
                    <td className="px-5 py-4">
                      <details>
                        <summary className="cursor-pointer font-semibold text-vehicsim-decision">Xem 4 tham số</summary>
                        <dl className="mt-2 grid gap-2">
                          {KEY_PARAMS.map((code) => {
                            const def = catalog.get(code);
                            const differs = baseline && cand.parameters[code] !== baseline.parameters[code];
                            return <div key={code}>
                              <dt className="text-xs text-vehicsim-muted">{PARAM_NAMES[code] ?? def?.name ?? code}</dt>
                              <dd className={differs ? "font-bold text-vehicsim-decision" : "text-vehicsim-ink"}>{paramValue(cand.parameters[code], def?.unit ?? "")}</dd>
                            </div>;
                          })}
                        </dl>
                      </details>
                    </td>
                    <td className="px-5 py-4 text-[12px] text-vehicsim-muted">
                      {fmt.date(cand.created_at)}
                    </td>
                    <td className="px-5 py-4 text-right">
                      <div className="flex items-center justify-end gap-2">
                        {baseline && <PillButton
                          variant="light"
                          href={`/aeb/compare?a=${baseline?.id}&b=${cand.id}`}
                          className="text-[12px] py-1.5"
                        >
                          So với Baseline
                        </PillButton>}
                        {canWrite && (
                          <PillButton
                            variant="dark"
                            href={`/validation/regression/new?candidate=${cand.id}`}
                            className="text-[12px] py-1.5"
                          >
                            Kiểm thử hồi quy
                          </PillButton>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          </>
        )}
        {pages > 1 && (
          <div className="flex flex-wrap items-center justify-between gap-3 border-t border-solid border-vehicsim-line px-5 py-3.5">
            <span className="text-[12px] font-medium text-vehicsim-muted">
              Hiển thị {(currentPage - 1) * PAGE_SIZE + 1}–{Math.min(currentPage * PAGE_SIZE, filteredRows.length)} trên {filteredRows.length} ứng viên
            </span>
            <Pagination page={currentPage} pages={pages} onPage={setPage} />
          </div>
        )}
      </section>
    </VehicSimPage>
  );
}
