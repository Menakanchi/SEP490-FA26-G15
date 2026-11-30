"use client";

import React, { useEffect, useMemo, useState } from "react";
import { ListChecks } from "lucide-react";
import { vehicsimApi } from "@/services/vehicsim";
import type { FamilyVariant } from "@/types/vehicsim";
import { vi } from "@/components/vehicsimI18n";

/**
 * Chọn các biến thể của một họ để chạy thử (thay vì cả họ). `onChange(null)` = chạy cả họ;
 * `onChange([...ids])` = chỉ các biến thể đó (id = `scenario_version_id`, đúng thứ gửi `variant_ids` cho API chạy họ).
 */
export function VariantPicker({ scenarioId, onChange, disabled }: {
  scenarioId: number;
  onChange: (ids: number[] | null) => void;
  disabled?: boolean;
}) {
  const [variants, setVariants] = useState<FamilyVariant[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [some, setSome] = useState(false);
  const [selected, setSelected] = useState<Set<number>>(new Set());
  const [count, setCount] = useState("");

  useEffect(() => {
    let live = true;
    // Đổi họ: bỏ lựa chọn cũ để không gửi nhầm id của họ khác.
    /* eslint-disable react-hooks/set-state-in-effect -- đặt lại trạng thái khi đổi họ */
    setVariants(null); setError(null); setSome(false); setSelected(new Set()); setCount("");
    /* eslint-enable react-hooks/set-state-in-effect */
    onChange(null);
    vehicsimApi.familyVariants(scenarioId)
      .then((list) => { if (live) setVariants(list.variants); })
      .catch((e) => { if (live) setError(e instanceof Error ? vi(e.message) : "Không tải được biến thể"); });
    return () => { live = false; };
    // onChange do cha truyền mới mỗi lần render; chỉ chạy lại khi đổi họ.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [scenarioId]);

  const total = variants?.length ?? 0;
  const apply = (ids: Set<number>, nextSome = some) => {
    setSelected(ids);
    onChange(nextSome ? [...ids] : null);
  };
  const setMode = (value: boolean) => {
    setSome(value);
    onChange(value ? [...selected] : null);
  };
  const toggle = (id: number) => {
    const next = new Set(selected);
    if (next.has(id)) next.delete(id); else next.add(id);
    apply(next);
  };
  const firstN = (raw: string) => {
    setCount(raw);
    const n = Math.floor(Number(raw));
    if (!variants || !Number.isFinite(n) || n < 1) return;
    apply(new Set(variants.slice(0, Math.min(n, total)).map((v) => v.scenario_version_id)));
  };
  const summary = useMemo(() => (some ? `${selected.size}/${total} biến thể` : `Cả họ (${total} biến thể)`), [some, selected, total]);

  if (error) return <p role="alert" className="text-[12px] text-vehicsim-danger">{error}</p>;
  if (!variants || total < 2) return null;

  return (
    <fieldset className="flex min-w-0 flex-col gap-3 rounded-lg border border-vehicsim-line p-3" disabled={disabled}>
      <legend className="flex items-center gap-1.5 px-1 text-[13px] font-semibold text-vehicsim-ink">
        <ListChecks aria-hidden className="size-4 text-vehicsim-primary" />Biến thể cần chạy · <span className="font-normal text-vehicsim-muted">{summary}</span>
      </legend>
      <div className="flex flex-wrap gap-4 text-[13px] text-vehicsim-ink">
        <label className="flex cursor-pointer items-center gap-2">
          <input type="radio" name={`variant-mode-${scenarioId}`} checked={!some} onChange={() => setMode(false)} className="size-4 accent-vehicsim-primary" />
          Cả họ
        </label>
        <label className="flex cursor-pointer items-center gap-2">
          <input type="radio" name={`variant-mode-${scenarioId}`} checked={some} onChange={() => setMode(true)} className="size-4 accent-vehicsim-primary" />
          Chọn một số biến thể
        </label>
      </div>
      {some && (
        <>
          <div className="flex flex-wrap items-center gap-2 text-[13px]">
            <label className="flex items-center gap-2 text-vehicsim-ink">
              Lấy
              <input
                type="number" min={1} max={total} inputMode="numeric" value={count} onChange={(e) => firstN(e.target.value)}
                aria-label="Số biến thể đầu danh sách cần chạy"
                className="h-9 w-20 rounded-lg border border-vehicsim-line-strong px-2 text-[13px] focus-visible:outline-2 focus-visible:outline-vehicsim-primary"
              />
              biến thể đầu
            </label>
            <button type="button" className="min-h-9 rounded-lg border border-vehicsim-line-strong px-3 font-semibold hover:bg-vehicsim-soft"
              onClick={() => { setCount(""); apply(new Set(variants.map((v) => v.scenario_version_id))); }}>Chọn tất cả</button>
            <button type="button" className="min-h-9 rounded-lg border border-vehicsim-line-strong px-3 font-semibold hover:bg-vehicsim-soft"
              onClick={() => { setCount(""); apply(new Set()); }}>Bỏ chọn</button>
          </div>
          <ul className="flex max-h-64 flex-col gap-0.5 overflow-y-auto rounded-lg border border-vehicsim-line bg-vehicsim-row p-1">
            {variants.map((v) => (
              <li key={v.scenario_version_id}>
                <label className="flex cursor-pointer items-start gap-2.5 rounded-md px-2 py-1.5 text-[12.5px] text-vehicsim-ink hover:bg-vehicsim-soft">
                  <input type="checkbox" checked={selected.has(v.scenario_version_id)} onChange={() => toggle(v.scenario_version_id)} className="mt-0.5 size-4 shrink-0 accent-vehicsim-primary" />
                  <span className="min-w-0 flex-1 break-words"><b>#{v.version_no}</b> · {v.summary}</span>
                </label>
              </li>
            ))}
          </ul>
          {selected.size === 0 && <p className="text-[12px] text-vehicsim-warn">Chọn ít nhất một biến thể để chạy.</p>}
        </>
      )}
    </fieldset>
  );
}
