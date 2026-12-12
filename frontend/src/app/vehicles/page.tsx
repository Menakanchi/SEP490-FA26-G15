"use client";

import React, { useEffect, useState } from "react";
import Link from "next/link";
import { VehicSimPage } from "@/components/VehicSimPage";
import { DataRow, DataTable, DataTableHead, EmptyState, ErrorNote, Pagination, StatCard, Tag, Td, Th, cx } from "@/components/VehicSimUi";
import { decel, dimensions, withUnit } from "@/components/vehicleFormat";
import { vehicsimApi } from "@/services/vehicsim";
import { useAuth } from "@/context/AuthContext";
import type { VehicleSummary } from "@/types/vehicsim";

const PAGE_SIZE = 8;

/**
 * Cột chỉ hiện từ xl (1280 px): dưới đó ẩn "Số bánh", "Lượt chạy" và "Trạng thái" (nhãn chuyển xuống dưới tên xe) để bảng vừa màn 1024 px.
 * Bấm tên xe để mở chi tiết (đã bỏ cột "Chi tiết" riêng).
 */
const WIDE = "hidden xl:table-cell";

function VehicleTags({ v, className, catalogOnly = false }: { v: VehicleSummary; className?: string; catalogOnly?: boolean }) {
  if ((!v.in_use || catalogOnly) && v.is_supported) return null;
  return (
    <span className={cx("flex flex-wrap gap-1", className)}>
      {v.in_use && !catalogOnly && <Tag tone="info">Project dùng</Tag>}
      {!v.is_supported && <Tag tone="neutral">Chỉ xem</Tag>}
    </span>
  );
}

export default function VehiclesPage() {
  const { user } = useAuth();
  const catalogOnly = user?.roleCode === "MANAGER";
  const [items, setItems] = useState<VehicleSummary[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [page, setPage] = useState(1);

  useEffect(() => {
    vehicsimApi
      .vehicles()
      .then(setItems)
      .catch((err) => setError(err instanceof Error ? err.message : "Không tải được danh sách phương tiện"));
  }, []);

  const inUse = items?.find((v) => v.in_use);
  const supported = items?.filter((v) => v.is_supported).length;

  const total = items?.length ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const current = Math.min(page, pages);
  const offset = (current - 1) * PAGE_SIZE;
  const shown = items?.slice(offset, offset + PAGE_SIZE) ?? [];

  return (
    <VehicSimPage
      crumbs={[{ label: "Phương tiện" }]}
    >
      <ErrorNote message={error} />

      <div className={cx("grid w-full grid-cols-1 gap-3", catalogOnly ? "md:grid-cols-2" : "md:grid-cols-3")}>
        <StatCard label="Mẫu xe" value={items?.length ?? "…"} note="blueprint CARLA 0.9.16" />
        <StatCard label="Hỗ trợ mô phỏng" value={supported ?? "…"} tone="ok" valueClass="text-vehicsim-ok" note="còn lại chỉ để xem" />
        {!catalogOnly && <StatCard
          label="Project đang dùng"
          value={<span className="text-[24px]">{inUse?.name ?? (items ? "—" : "…")}</span>}
          tone="info"
          note={inUse ? `${inUse.run_count} lượt chạy` : "chưa chọn xe"}
        />}
      </div>

      <section className="overflow-hidden rounded-xl border border-solid border-vehicsim-line bg-vehicsim-surface">
        <div className="flex items-center justify-between px-5 py-4">
          <span className="text-[15px] font-bold text-vehicsim-ink">{items ? `${items.length} mẫu xe` : "…"}</span>
        </div>


        {items && items.length === 0 && <EmptyState title="Chưa có mẫu xe nào">Danh mục xe được thêm bằng migration của database.</EmptyState>}

        {shown.length > 0 && (
          <DataTable label="Bảng phương tiện">
            <DataTableHead>
              <Th kind="index">STT</Th>
              <Th kind="main" minWidth={180}>Mẫu xe & Blueprint</Th>
              <Th>Dài × rộng × cao</Th>
              <Th className={WIDE}>Số bánh</Th>
              <Th>Khối lượng</Th>
              <Th title="Giới hạn phanh bộ động học dùng">Phanh ĐH</Th>
              <Th title="Giảm tốc khi phanh 100% đo trên CARLA">Phanh CARLA</Th>
              {!catalogOnly && <Th className={WIDE}>Lượt chạy</Th>}
              <Th className={WIDE}>Trạng thái</Th>
            </DataTableHead>
            <tbody>
              {shown.map((v, idx) => (
                <DataRow key={v.id} className={cx("h-[60px] text-[12.5px]", !catalogOnly && v.in_use && "bg-vehicsim-row")}>
                  <Td kind="index" className="text-[12px] font-bold text-vehicsim-faint">{offset + idx + 1}</Td>
                  <Td kind="main">
                    <Link href={`/vehicles/${v.id}`} className="block truncate text-[13.5px] font-bold text-vehicsim-decision underline-offset-2 hover:underline" title={`Xem chi tiết ${v.name}`}>
                      {v.name}
                    </Link>
                    <span className="block truncate font-mono text-[11.5px] text-vehicsim-faint" title={v.carla_blueprint_id}>{v.carla_blueprint_id}</span>
                    <VehicleTags v={v} catalogOnly={catalogOnly} className="mt-1 xl:hidden" />
                  </Td>
                  <Td>{dimensions(v)}</Td>
                  <Td className={WIDE}>{v.num_wheels}</Td>
                  <Td>{withUnit(v.mass_kg, 0, "kg")}</Td>
                  <Td>{decel(v.max_brake_decel_mps2)}</Td>
                  <Td>{decel(v.carla_full_brake_decel_mps2)}</Td>
                  {!catalogOnly && <Td className={WIDE}>{v.run_count}</Td>}
                  <Td className={WIDE}>
                    <VehicleTags v={v} catalogOnly={catalogOnly} />
                  </Td>
                </DataRow>
              ))}
            </tbody>
          </DataTable>
        )}
        {total > 0 && (
          <div className="flex flex-wrap items-center justify-between gap-3 px-5 py-3">
            <span className="text-[12px] text-vehicsim-muted">
              Hiển thị {offset + 1}–{Math.min(offset + PAGE_SIZE, total)} trên {total} mẫu xe
            </span>
            {pages > 1 && <Pagination page={current} pages={pages} onPage={setPage} />}
          </div>
        )}
      </section>
    </VehicSimPage>
  );
}
