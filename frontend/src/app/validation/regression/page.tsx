"use client";

import React, { useCallback, useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { VehicSimPage } from "@/components/VehicSimPage";
import { useVehicSimContext } from "@/components/VehicSimContext";
import {
  DataRow, DataTable, DataTableHead, EmptyState, ErrorNote, FilterSelect, Pagination, PillButton, REGRESSION_STATUS, StatCard, StatusBadge, Td, Th, cx, fmt,
} from "@/components/VehicSimUi";
import { vehicsimApi } from "@/services/vehicsim";
import { vi } from "@/components/vehicsimI18n";
import type { RegressionList, RegressionStatus } from "@/types/vehicsim";

const POLL_MS = 3000;
const PAGE_SIZE = 10;

export default function RegressionListPage() {
  const { canWrite, canRunRegression, ctx, isExperiencer } = useVehicSimContext();
  const createCandidateHref = isExperiencer && ctx ? `/projects/${ctx.project.id}/improve` : "/aeb";
  const conclusion = (testId: number) => (isExperiencer && ctx ? `/projects/${ctx.project.id}/rounds/${testId}` : `/validation/recommendations/${testId}`);
  const [data, setData] = useState<RegressionList | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [status, setStatus] = useState<RegressionStatus | "">("");
  const [baseline, setBaseline] = useState("");
  const [author, setAuthor] = useState("");
  const [page, setPage] = useState(1);

  const load = useCallback(() => {
    vehicsimApi.regressions()
      .then((d) => {
        setData(d);
        setError(null);
      })
      .catch((err) => setError(err instanceof Error ? err.message : "Không tải được danh sách kiểm thử hồi quy"));
  }, []);

  useEffect(load, [load]);

  const running = data?.kpis.running ?? 0;
  useEffect(() => {
    if (!running) return;
    const id = setInterval(load, POLL_MS);
    return () => clearInterval(id);
  }, [running, load]);

  const items = useMemo(
    () =>
      (data?.items ?? []).filter(
        (i) => (!status || i.status === status) && (!baseline || i.baseline === baseline) && (!author || i.created_by === author),
      ),
    [data, status, baseline, author],
  );
  const pages = Math.max(1, Math.ceil(items.length / PAGE_SIZE));
  const current = Math.min(page, pages);
  const offset = (current - 1) * PAGE_SIZE;
  const shown = items.slice(offset, offset + PAGE_SIZE);
  const filtered = <T,>(set: (v: T) => void) => (v: T) => {
    set(v);
    setPage(1);
  };
  const uniq = (xs: (string | null)[]) => [...new Set(xs.filter((x): x is string => !!x))].map((x) => ({ value: x, label: x }));
  const passedRegressions = (data?.items ?? []).filter((i) => i.status === "PASSED").reduce((n, i) => n + (i.regressed ?? 0), 0);
  const rp = data?.kpis.running_progress;

  return (
    <VehicSimPage
      step={6}
      crumbs={[{ label: "Kiểm chứng" }, { label: "Kiểm thử hồi quy" }]}
      actions={
        <PillButton
          variant="dark"
          href={canRunRegression ? "/validation/regression/new" : undefined}
          disabled={!canRunRegression}
          title={canRunRegression ? undefined : "Project hiện tại không cho phép chạy kiểm thử hồi quy"}
        >
          + Tạo kiểm thử hồi quy
        </PillButton>
      }
    >
      <ErrorNote message={error} />
      {error && <div className="flex flex-wrap items-center gap-3"><PillButton onClick={() => { setError(null); load(); }}>Thử tải lại</PillButton>{data && <span className="text-sm text-vehicsim-muted">Dữ liệu bên dưới từ lần tải gần nhất.</span>}</div>}
      {!data && !error && <p role="status" className="text-sm text-vehicsim-muted">Đang tải danh sách kiểm thử hồi quy…</p>}

      <div className="grid w-full grid-cols-2 gap-3 xl:grid-cols-4">
        <StatCard
          label="Tổng số"
          value={data?.kpis.total ?? "…"}
          note={data ? <span className="font-medium">{data.kpis.since ? `từ ${fmt.date(data.kpis.since)}` : "chưa có kiểm thử"}</span> : undefined}
        />
        <StatCard
          label="Đạt"
          value={data?.kpis.passed ?? "…"}
          valueClass="text-vehicsim-ok"
          tone="ok"
          note={data ? `${passedRegressions} ca xấu đi` : undefined}
        />
        <StatCard label="Không đạt" value={data?.kpis.failed ?? "…"} valueClass="text-vehicsim-danger" tone="danger" note={isExperiencer ? "không dùng làm baseline được" : "ứng viên bị chặn"} />
        <StatCard
          label="Đang chạy"
          value={data?.kpis.running ?? "…"}
          valueClass="text-vehicsim-decision"
          tone="info"
          note={data ? (rp ? `${rp.code} · ${rp.done} / ${rp.total}` : "không có") : undefined}
        />
      </div>

      <section className="overflow-hidden rounded-xl border border-solid border-vehicsim-line bg-vehicsim-surface">
        <div className="flex flex-wrap items-center gap-2 px-5 py-4">
          <span className="mr-2 shrink-0 whitespace-nowrap text-[15px] font-bold text-vehicsim-ink">{data ? `${items.length} kiểm thử` : "…"}</span>
          <div className="w-full sm:w-[220px]"><FilterSelect<RegressionStatus>
            label="Trạng thái"
            value={status}
            options={(Object.keys(REGRESSION_STATUS) as RegressionStatus[]).map((s) => ({ value: s, label: REGRESSION_STATUS[s].label }))}
            onChange={filtered(setStatus)}
          /></div>
          <details className="w-full sm:w-auto">
            <summary className="flex min-h-11 cursor-pointer items-center text-sm font-semibold text-vehicsim-decision">Bộ lọc khác{baseline || author ? " · đang áp dụng" : ""}</summary>
            <div className="flex flex-wrap gap-2 pt-2">
              <div className="w-full sm:w-[220px]"><FilterSelect<string> label={isExperiencer ? "Baseline" : "Bản cơ sở"} value={baseline} options={uniq((data?.items ?? []).map((i) => i.baseline))} onChange={filtered(setBaseline)} /></div>
              {!isExperiencer && (
                <div className="w-full sm:w-[220px]"><FilterSelect<string> label="Người tạo" value={author} options={uniq((data?.items ?? []).map((i) => i.created_by))} onChange={filtered(setAuthor)} /></div>
              )}
            </div>
          </details>
        </div>


        {data && items.length === 0 && (
          data.items.length ? (
            <EmptyState
              title="Không có kiểm thử nào khớp bộ lọc"
              action={
                <PillButton onClick={() => [setStatus, setBaseline, setAuthor].forEach((set) => set(""))}>Xoá bộ lọc</PillButton>
              }
            />
          ) : (
            <EmptyState
              title="Chưa có kiểm thử hồi quy"
              action={canWrite && <PillButton href={createCandidateHref}>Tạo ứng viên</PillButton>}
            >
              Tạo một cấu hình AEB ứng viên, rồi chạy kiểm thử hồi quy để so với bản cơ sở trên cùng bộ biến thể và cùng seed.
            </EmptyState>
          )
        )}

        {shown.length > 0 && (
          <>
          <div className="divide-y divide-vehicsim-line sm:hidden">
            {shown.map(i => <article key={i.id} className="space-y-3 p-4">
              <div className="flex flex-wrap items-center justify-between gap-2"><Link className="font-bold text-vehicsim-decision" href={`/validation/regression/${i.id}`}>{i.code}</Link><StatusBadge status={i.status} /></div>
              <p className="break-words text-sm text-vehicsim-muted">{vi(i.name)}</p>
              <p className="break-words text-sm font-semibold">{i.baseline} → {i.candidate}</p>
              <p className="text-sm text-vehicsim-muted">Kịch bản: {i.status === "RUNNING" || i.status === "PENDING" ? `${i.progress.done}/${i.progress.total}` : i.scenarios ?? i.progress.total} · Sửa / xấu đi: {i.fixed ?? "—"} / {i.regressed ?? "—"}</p>
              <details><summary className="min-h-11 cursor-pointer py-3 text-sm font-semibold text-vehicsim-decision">Xem thêm</summary><p className="text-sm text-vehicsim-muted">{!isExperiencer && <>Người tạo: {i.created_by ?? "—"} · </>}Ngày: {fmt.date(i.created_at)}</p></details>
              <div className="flex flex-wrap gap-2"><PillButton href={`/validation/regression/${i.id}`}>Chi tiết</PillButton>{(i.status === "PASSED" || i.status === "FAILED") && <PillButton variant="dark" href={conclusion(i.id)}>{isExperiencer ? "Kết luận" : "Khuyến nghị"}</PillButton>}</div>
            </article>)}
          </div>
          <div className="hidden sm:block"><DataTable label="Bảng kiểm thử hồi quy">
            <DataTableHead>
              <Th kind="index">STT</Th>
              <Th kind="main">Kiểm thử</Th>
              <Th>Phiên bản</Th>
              <Th>Kịch bản</Th>
              <Th>Trạng thái</Th>
              <Th>Sửa / Xấu đi</Th>
              {!isExperiencer && <Th>Người tạo</Th>}
              <Th>Ngày</Th>
              <Th kind="actions">Thao tác</Th>
            </DataTableHead>
            <tbody>
            {shown.map((i, idx) => {
              const running = i.status === "RUNNING" || i.status === "PENDING";
              return (
                <DataRow key={i.id} className={cx("h-[60px] text-[12.5px]", running && "bg-vehicsim-row")}>
                  <Td kind="index" className="text-[12px] font-bold text-vehicsim-faint">{offset + idx + 1}</Td>
                  <Td kind="main">
                    {/* Bấm mã kiểm thử để xem chi tiết (thay cho link "Chi tiết" riêng). */}
                    <Link href={`/validation/regression/${i.id}`} className="block w-fit max-w-full truncate text-[13px] font-bold text-vehicsim-decision underline-offset-2 hover:underline">{i.code}</Link>
                    <span className="block truncate text-[11.5px] text-vehicsim-faint" title={vi(i.name)}>{vi(i.name)}</span>
                  </Td>
                  <Td className="font-semibold">
                    <span className="block max-w-[240px] truncate" title={`${i.baseline} → ${i.candidate}`}>{i.baseline} → {i.candidate}</span>
                  </Td>
                  <Td className="tabular-nums">{running ? `${i.progress.done}/${i.progress.total}` : i.scenarios ?? i.progress.total}</Td>
                  <Td><StatusBadge status={i.status} /></Td>
                  <Td>
                    {i.fixed === null ? (
                      <span className="text-vehicsim-faint">—</span>
                    ) : (
                      <span className="inline-flex items-center gap-[6px]">
                        <span className="rounded-full bg-vehicsim-ok-bg px-2 py-[2px] text-[10.5px] font-semibold text-vehicsim-ok">+{i.fixed}</span>
                        <span
                          className={cx(
                            "rounded-full px-2 py-[2px] text-[10.5px] font-semibold",
                            i.regressed ? "bg-vehicsim-danger-bg text-vehicsim-danger" : "bg-vehicsim-soft text-vehicsim-muted",
                          )}
                        >
                          {i.regressed ? `−${i.regressed}` : "0"}
                        </span>
                      </span>
                    )}
                  </Td>
                  {!isExperiencer && <Td><span className="block max-w-[160px] truncate" title={i.created_by ?? undefined}>{i.created_by ?? "—"}</span></Td>}
                  <Td className="text-[12px] text-vehicsim-faint">{fmt.date(i.created_at)}</Td>
                  <Td kind="actions">
                    {(i.status === "PASSED" || i.status === "FAILED") && (
                      <Link
                        href={conclusion(i.id)}
                        className="inline-flex min-h-7 items-center justify-center px-2.5 text-[11.5px] font-bold text-vehicsim-decision underline-offset-2 hover:underline"
                      >
                        {isExperiencer ? "Kết luận" : "Khuyến nghị"}
                      </Link>
                    )}
                  </Td>
                </DataRow>
              );
            })}
            </tbody>
          </DataTable></div>
          </>
        )}
        {data && <div className="flex flex-wrap items-center justify-between gap-3 px-5 py-4">
          <p className="text-[12px] text-vehicsim-muted">
            <span className="tabular-nums">
              {items.length ? `${offset + 1}–${offset + shown.length}` : "0"} trong {items.length} kiểm thử
              {data && items.length !== data.items.length && ` (lọc từ ${data.items.length})`}
            </span>
          </p>
          {pages > 1 && <Pagination page={current} pages={pages} onPage={setPage} />}
        </div>}
      </section>
    </VehicSimPage>
  );
}
