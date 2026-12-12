import { useEffect, useId, useRef, useState } from "react";
import { Funnel } from "lucide-react";
import { cx } from "@/components/VehicSimUi";

export type VersionFilter = { query: string } | { values: ReadonlySet<string> };

function normalize(value: string) {
  return value.trim().toLowerCase().normalize("NFD").replace(/\p{Diacritic}/gu, "").replace(/đ/g, "d")
    .replace(/(\d),(?=\d)/g, "$1.");
}

export function matchesVersionFilter(value: string, filter: VersionFilter) {
  return "values" in filter ? filter.values.has(value) : normalize(value).includes(normalize(filter.query));
}

export function VersionColumnFilter({ label, choices, filter, onChange }: {
  label: string;
  choices: string[];
  filter?: VersionFilter;
  onChange: (filter?: VersionFilter) => void;
}) {
  const id = useId();
  const button = useRef<HTMLButtonElement>(null);
  const popup = useRef<HTMLFormElement>(null);
  const search = useRef<HTMLInputElement>(null);
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [selected, setSelected] = useState<ReadonlySet<string> | null>(null);
  const visibleChoices = choices.filter((choice) => matchesVersionFilter(choice, { query }));
  const allVisibleSelected = visibleChoices.every((choice) => selected?.has(choice) ?? true);

  useEffect(() => {
    const trigger = button.current;
    const panel = popup.current;
    if (!open || !trigger || !panel) return;

    const header = trigger.closest("th") ?? trigger;
    const position = () => {
      const { left, right } = trigger.getBoundingClientRect();
      const { top, bottom } = header.getBoundingClientRect();
      const { offsetWidth, offsetHeight } = panel;
      const spaceBelow = window.innerHeight - bottom;
      const y = offsetHeight + 6 > spaceBelow && top > spaceBelow ? top - offsetHeight - 6 : bottom + 6;
      panel.style.left = `${Math.max(8, Math.min((left + right - offsetWidth) / 2, window.innerWidth - offsetWidth - 8))}px`;
      panel.style.top = `${Math.max(8, Math.min(y, window.innerHeight - offsetHeight - 8))}px`;
    };

    position();
    search.current?.focus({ preventScroll: true });
    const observer = new ResizeObserver(position);
    observer.observe(panel);
    window.addEventListener("resize", position);
    window.addEventListener("scroll", position, true);
    return () => {
      observer.disconnect();
      window.removeEventListener("resize", position);
      window.removeEventListener("scroll", position, true);
    };
  }, [open]);

  function toggleChoices(values: string[], check: boolean) {
    const next = new Set(selected ?? choices);
    for (const value of values) {
      if (check) next.add(value);
      else next.delete(value);
    }
    setSelected(next);
  }

  return (
    <>
      <button
        ref={button}
        type="button"
        popoverTarget={id}
        aria-label={`Lọc cột ${label}`}
        title={filter ? `Đang lọc cột ${label}` : `Lọc cột ${label}`}
        className={cx(
          "inline-flex size-6 shrink-0 items-center justify-center rounded focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-emerald-300",
          filter ? "bg-emerald-400 text-slate-950 hover:bg-emerald-300" : "text-slate-300 hover:bg-white/15 hover:text-white",
        )}
      >
        <Funnel className="size-3.5" aria-hidden="true" />
      </button>
      <form
        ref={popup}
        id={id}
        popover="auto"
        aria-label={`Lọc cột ${label}`}
        onBeforeToggle={(event) => {
          if (event.newState === "open") {
            setQuery(filter && "query" in filter ? filter.query : "");
            setSelected(filter && "values" in filter ? filter.values : null);
          }
        }}
        onToggle={(event) => setOpen(event.newState === "open")}
        onKeyDown={(event) => {
          if (event.key === "Escape") {
            event.preventDefault();
            popup.current?.hidePopover();
          }
        }}
        onSubmit={(event) => {
          event.preventDefault();
          onChange(selected ? { values: selected } : query.trim() ? { query: query.trim() } : undefined);
          popup.current?.hidePopover();
        }}
        className="fixed inset-auto m-0 max-h-[calc(100dvh-1rem)] w-64 max-w-[calc(100vw-1rem)] overflow-y-auto rounded-lg border border-vehicsim-line bg-vehicsim-surface p-3 text-left text-sm font-normal normal-case tracking-normal whitespace-normal text-vehicsim-ink shadow-xl"
      >
        <p className="mb-2 font-bold">{label}</p>
        <input
          ref={search}
          type="search"
          aria-label="Tìm giá trị"
          placeholder="Tìm giá trị..."
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          className="h-8 w-full rounded-md border border-vehicsim-line px-2 outline-none focus:border-vehicsim-decision"
        />
        {visibleChoices.length > 0 ? (
          <>
            <label className="mt-2 flex cursor-pointer items-center gap-2 border-b border-vehicsim-line px-1 py-1.5 font-semibold">
              <input
                ref={(element) => {
                  if (element) element.indeterminate = !allVisibleSelected && visibleChoices.some((choice) => selected?.has(choice));
                }}
                type="checkbox"
                checked={allVisibleSelected}
                onChange={(event) => toggleChoices(visibleChoices, event.target.checked)}
                className="accent-emerald-600"
              />
              {query.trim() ? "Chọn tất cả kết quả" : "Chọn tất cả"}
            </label>
            <div className="max-h-36 overflow-y-auto py-1">
              {visibleChoices.map((choice) => (
                <label key={choice} className="flex cursor-pointer items-start gap-2 rounded px-1 py-1 hover:bg-vehicsim-soft">
                  <input type="checkbox" checked={selected?.has(choice) ?? true} onChange={(event) => toggleChoices([choice], event.target.checked)} className="mt-0.5 shrink-0 accent-emerald-600" />
                  <span className="min-w-0 wrap-anywhere">{choice}</span>
                </label>
              ))}
            </div>
          </>
        ) : (
          <p className="py-3 text-vehicsim-muted">Không có giá trị phù hợp.</p>
        )}
        <div className="mt-2 flex items-center justify-between gap-2 border-t border-vehicsim-line pt-2">
          <button type="button" onClick={() => { onChange(); popup.current?.hidePopover(); }} className="rounded px-2 py-1 font-semibold text-vehicsim-muted hover:bg-vehicsim-soft">
            Xóa lọc
          </button>
          <button type="submit" className="rounded bg-emerald-600 px-3 py-1 font-semibold text-white hover:bg-emerald-700">
            Áp dụng
          </button>
        </div>
      </form>
    </>
  );
}
