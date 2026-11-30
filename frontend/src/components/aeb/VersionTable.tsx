"use client";

import { useMemo, useState } from "react";
import Link from "next/link";
import { Search } from "lucide-react";
import { Pagination, Tag, cx, fmt, paramValue } from "@/components/VehicSimUi";
import type { AebVersion, ParameterDef } from "@/types/vehicsim";
import { KEY_PARAMS, PARAM_NAMES, STATUS_LABEL, STATUS_TONE, changedNote } from "./aebTypes";
import { matchesVersionFilter, VersionColumnFilter, type VersionFilter } from "./VersionColumnFilter";

const BASELINE_MARK = "Bản cơ sở mốc";
const COMPARE_ACTION = "So với Baseline";
const REGRESSION_ACTION = "Kiểm thử hồi quy";

type Column = {
  key: string;
  label: string;
  className: string;
  value: (version: AebVersion, index: number) => string;
};

function displayNotes(notes: string | null | undefined) {
  if (!notes) return "—";
  const generated = /^Trial (\d+) \((INITIAL_DESIGN|SOBOL_INIT|ACQUISITION)\)$/.exec(notes);
  if (!generated) return notes;
  return `Lượt thử ${generated[1]} (${generated[2] === "ACQUISITION" ? "Bayesian GP" : "Khởi tạo ban đầu"})`;
}

export function VersionTable({
  versions,
  catalog,
  baseline,
  canWrite,
}: {
  versions: AebVersion[] | null;
  catalog: Map<string, ParameterDef>;
  baseline: AebVersion | null;
  canWrite: boolean;
}) {
  const [filterStatus, setFilterStatus] = useState<string>("ALL");
  const [query, setQuery] = useState("");
  const [columnFilters, setColumnFilters] = useState<Partial<Record<string, VersionFilter>>>({});
  const [versionPage, setVersionPage] = useState(1);

  const columns: Column[] = [
    { key: "number", label: "STT", className: "w-12 px-3", value: (_, i) => String(i + 1) },
    { key: "label", label: "Phiên bản", className: "min-w-[140px] px-4", value: (v) => `AEB ${v.label} ${changedNote(v, baseline)}` },
    { key: "status", label: "Trạng thái", className: "min-w-[110px] px-3", value: (v) => STATUS_LABEL[v.status] },
    ...KEY_PARAMS.map((code) => ({
      key: code,
      label: PARAM_NAMES[code] ?? catalog.get(code)?.name ?? code,
      className: "min-w-[145px] px-3.5 whitespace-normal",
      value: (v: AebVersion) => paramValue(v.parameters[code], catalog.get(code)?.unit ?? ""),
    })),
    { key: "notes", label: "Ghi chú", className: "min-w-[160px] px-4", value: (v) => displayNotes(v.notes) },
    { key: "date", label: "Ngày tạo", className: "min-w-[95px] px-3 whitespace-nowrap", value: (v) => fmt.date(v.created_at) },
    {
      key: "actions", label: "Thao tác", className: "min-w-[270px] px-4 whitespace-nowrap",
      value: (v) => {
        if (v.status === "BASELINE") return BASELINE_MARK;
        if (v.status !== "CANDIDATE") return "—";
        return [baseline && COMPARE_ACTION, canWrite && REGRESSION_ACTION].filter(Boolean).join(" · ") || "—";
      },
    },
  ];

  const allCount = versions?.length ?? 0;
  const candidateCount = useMemo(
    () => versions?.filter((v) => v.status === "CANDIDATE").length ?? 0,
    [versions],
  );
  const baselineCount = useMemo(
    () => versions?.filter((v) => v.status === "BASELINE").length ?? 0,
    [versions],
  );
  const otherCount = allCount - candidateCount - baselineCount;

  const versionsForTab = useMemo(() => {
    if (!versions) return [];
    return versions.filter((v) => {
      if (filterStatus === "OTHER" ? ["CANDIDATE", "BASELINE"].includes(v.status) : filterStatus !== "ALL" && v.status !== filterStatus) return false;
      if (query.trim()) {
        const q = query.trim().toLowerCase();
        const matchLabel = v.label.toLowerCase().includes(q);
        const matchNotes = (v.notes ?? "").toLowerCase().includes(q);
        const matchId = String(v.id) === q || `#${v.id}` === q;
        if (!matchLabel && !matchNotes && !matchId) return false;
      }
      return true;
    });
  }, [versions, filterStatus, query]);

  // Compute row numbers before applying column filters so filtering STT preserves the selected numbers.
  const rows = versionsForTab.map((version, index) => ({
    version,
    cells: Object.fromEntries(columns.map((column) => [column.key, column.value(version, index)])),
  }));
  const activeFilters = Object.entries(columnFilters);
  const filteredRows = rows.filter(({ cells }) =>
    activeFilters.every(([key, filter]) => !filter || matchesVersionFilter(cells[key], filter)),
  );
  const vTotal = filteredRows.length;
  const vPageSize = 8;
  const vPages = Math.max(1, Math.ceil(vTotal / vPageSize));
  const vCurrent = Math.min(versionPage, vPages);
  const vOffset = (vCurrent - 1) * vPageSize;
  const shownRows = filteredRows.slice(vOffset, vOffset + vPageSize);

  return (
    <section className="overflow-hidden rounded-xl border border-solid border-vehicsim-line bg-vehicsim-surface shadow-sm">
      {/* THANH BỘ LỌC VÀ TÌM KIẾM */}
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-solid border-vehicsim-line bg-vehicsim-surface px-5 py-3.5">
        <div className="flex flex-wrap items-center gap-2">
          {[
            { key: "ALL", label: `Tất cả (${allCount})` },
            { key: "CANDIDATE", label: `Ứng viên (${candidateCount})` },
            { key: "BASELINE", label: `Bản cơ sở (${baselineCount})` },
            { key: "OTHER", label: `Phiên bản khác (${otherCount})` },
          ].map((tab) => {
            const active = filterStatus === tab.key;
            return (
              <button
                key={tab.key}
                type="button"
                onClick={() => {
                  setFilterStatus(tab.key);
                  setVersionPage(1);
                }}
                className={cx(
                  "rounded-lg px-3.5 py-1.5 text-[12.5px] font-bold transition-all duration-150 border border-solid",
                  active
                    ? "bg-emerald-600 border-emerald-600 text-white shadow-xs"
                    : "bg-white border-slate-200 text-slate-600 hover:bg-emerald-50 hover:text-emerald-800 hover:border-emerald-300",
                )}
              >
                {tab.label}
              </button>
            );
          })}
        </div>

        <div className="flex items-center gap-2.5">
          <div className="relative">
            <Search className="pointer-events-none absolute left-3 top-1/2 size-3.5 -translate-y-1/2 text-vehicsim-faint" />
            <input
              type="search"
              value={query}
              onChange={(e) => {
                setQuery(e.target.value);
                setVersionPage(1);
              }}
              placeholder="Tìm theo tên/ghi chú..."
              className="h-9 w-48 rounded-lg border border-solid border-vehicsim-line bg-vehicsim-surface pl-8 pr-3 text-[12.5px] text-vehicsim-ink placeholder:text-vehicsim-faint focus:border-vehicsim-decision focus:outline-none sm:w-60"
            />
          </div>
          <Link
            href="/aeb/compare"
            className="hidden sm:inline-flex h-9 items-center rounded-lg border border-solid border-vehicsim-line px-3 text-[12px] font-bold text-vehicsim-decision hover:bg-vehicsim-soft transition"
          >
            Đối chiếu thông số →
          </Link>
        </div>
      </div>

      <div className="overflow-x-auto">
        <table className="w-full min-w-[1180px] border-collapse text-left text-[13px]">
          <thead className="border-b border-solid border-slate-700 bg-slate-800 text-[12px] font-black uppercase tracking-wider text-white">
            <tr className="min-h-[50px]">
              {columns.map(({ key, label, className }) => (
                <th key={key} scope="col" className={cx("py-3.5 leading-snug", className)}>
                  <div className={cx("flex items-center gap-1.5", (key === "number" || key === "actions") && "justify-center")}>
                    <span>{label}</span>
                    <VersionColumnFilter
                      label={label}
                      choices={[...new Set(rows.map(({ cells }) => cells[key]))].sort((a, b) => a.localeCompare(b, "vi", { numeric: true }))}
                      filter={columnFilters[key]}
                      onChange={(filter) => {
                        setColumnFilters((previous) => {
                          const next = { ...previous };
                          if (filter) next[key] = filter;
                          else delete next[key];
                          return next;
                        });
                        setVersionPage(1);
                      }}
                    />
                  </div>
                </th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-solid divide-vehicsim-line bg-vehicsim-surface">
            {shownRows.length === 0 ? (
              <tr>
                <td colSpan={columns.length} className="p-8 text-center text-[13px] text-vehicsim-muted">
                  Không tìm thấy phiên bản nào phù hợp với bộ lọc.
                </td>
              </tr>
            ) : (
              shownRows.map(({ version: v, cells }) => (
                <tr
                  key={v.id}
                  className={cx(
                    "hover:bg-vehicsim-row transition-colors",
                    v.status === "BASELINE" && "bg-vehicsim-row/60 font-semibold",
                  )}
                >
                  <td className="px-3 py-3.5 text-center text-[12px] font-bold text-vehicsim-faint tabular-nums">
                    {cells.number}
                  </td>
                  <td className="px-4 py-3.5">
                    <div className="flex flex-col">
                      <span className="text-[13px] font-bold text-vehicsim-ink">AEB {v.label}</span>
                      <span className="text-[11px] text-vehicsim-faint">{changedNote(v, baseline)}</span>
                    </div>
                  </td>
                  <td className="px-3 py-3.5">
                    <Tag withIcon tone={STATUS_TONE[v.status]}>{cells.status}</Tag>
                  </td>
                  {KEY_PARAMS.map((code) => {
                    const differs = baseline && v.id !== baseline.id && v.parameters[code] !== baseline.parameters[code];
                    return (
                      <td
                        key={code}
                        className={cx("px-3.5 py-3.5 text-[13px]", differs ? "font-bold text-vehicsim-decision" : "text-vehicsim-ink")}
                      >
                        {cells[code]}
                      </td>
                    );
                  })}
                  <td className="px-4 py-3.5 text-[12px] text-vehicsim-muted max-w-[200px] truncate" title={cells.notes}>
                    {cells.notes}
                  </td>
                  <td className="px-3 py-3.5 text-[12px] text-vehicsim-faint whitespace-nowrap">
                    {cells.date}
                  </td>
                  <td className="px-4 py-3.5 text-center" onClick={(e) => e.stopPropagation()}>
                    <div className="flex items-center justify-center gap-2">
                      {v.status === "CANDIDATE" && (
                        <>
                          {baseline && (
                            <Link
                              href={`/aeb/compare?a=${baseline.id}&b=${v.id}`}
                              className="inline-flex h-8 min-w-[120px] items-center justify-center rounded-lg border border-solid border-vehicsim-line bg-vehicsim-surface px-3 text-[12px] font-bold text-vehicsim-ink hover:bg-vehicsim-soft transition whitespace-nowrap shadow-xs"
                            >
                              {COMPARE_ACTION}
                            </Link>
                          )}
                          {canWrite && (
                            <Link
                              href={`/validation/regression/new?candidate=${v.id}`}
                              className="inline-flex h-8 min-w-[120px] items-center justify-center rounded-lg bg-vehicsim-primary px-3 text-[12px] font-bold text-white hover:bg-vehicsim-primary-hover transition shadow-xs whitespace-nowrap"
                            >
                              {REGRESSION_ACTION}
                            </Link>
                          )}
                        </>
                      )}
                      {v.status === "BASELINE" && (
                        <span className="inline-flex h-8 items-center justify-center rounded-lg bg-emerald-50 border border-emerald-200 px-3 text-[12px] font-bold text-emerald-900 whitespace-nowrap">
                          {BASELINE_MARK}
                        </span>
                      )}
                    </div>
                  </td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>

      {vTotal > 0 && (
        <div className="flex flex-wrap items-center justify-between gap-3 border-t border-solid border-vehicsim-line px-5 py-4">
          <span className="text-[12px] text-vehicsim-muted">
            Hiển thị {vOffset + 1}–{Math.min(vOffset + vPageSize, vTotal)} trên {vTotal} phiên bản {filterStatus !== "ALL" || activeFilters.length > 0 ? "(đã lọc)" : ""}
          </span>
          {vPages > 1 && <Pagination page={vCurrent} pages={vPages} onPage={setVersionPage} />}
        </div>
      )}
    </section>
  );
}
