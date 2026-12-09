"use client";

/**
 * Thành phần giao diện VehicSim dùng chung.
 * Màu lấy từ token `--color-vehicsim-*` trong globals.css.
 */

import React from "react";
import Link from "next/link";
import {
  AlertCircle, AlertTriangle, ArrowLeft, BarChart3, CheckCircle2, Download, Eye, FileText, FlaskConical, Info, KeyRound,
  Lock, MinusCircle, Pencil, Play, Plus, Save, Search, Send, Settings, ShieldCheck, Trash2, Upload, Users, X,
  type LucideIcon,
} from "lucide-react";
import type { FailureClass, Outcome, OutcomeKey, RecommendationStatus, RegressionStatus } from "@/types/vehicsim";
import { useVehicSimContext } from "@/components/VehicSimContext";
import { VehicSimSelect, type SelectOption } from "./VehicSimSelect";

export function cx(...parts: (string | false | null | undefined)[]): string {
  return parts.filter(Boolean).join(" ");
}

// ---------------------------------------------------------------------------
// Khối & thẻ
// ---------------------------------------------------------------------------

/** Quy tắc chọn icon theo chữ đầu của nhãn nút / tiêu đề mục; không khớp thì không vẽ icon. */
const LABEL_ICON_RULES: [RegExp, LucideIcon][] = [
  [/^(về |quay lại)/i, ArrowLeft],
  [/^(hủy|huỷ|đóng)/i, X],
  [/^(xóa|xoá|gỡ)/i, Trash2],
  [/^(tạo|thêm|bắt đầu)/i, Plus],
  [/^(chạy|chạy lại|mở module|mở mobo)/i, Play],
  [/^(lưu|cập nhật)/i, Save],
  [/^(sửa|chỉnh|nhập tay|đổi tên)/i, Pencil],
  [/^(tải lên|nhập file|chọn file)/i, Upload],
  [/^(tải|xuất)/i, Download],
  [/^(nộp|gửi)/i, Send],
  [/^(tìm|tra cứu)/i, Search],
  [/^(xem|mở|chi tiết)/i, Eye],
  [/^(đăng nhập|đổi mật khẩu|mật khẩu)/i, Lock],
  [/^(xác thực|mã khôi phục|tạo lại mã)/i, KeyRound],
  [/^(quản lý|thành viên|workspace|task)/i, Users],
  [/^(kiểm thử|kiểm chứng|hồi quy|quy tắc duyệt)/i, ShieldCheck],
  [/^(phân tích|so với|3 mục tiêu|chuỗi)/i, BarChart3],
  [/^(thông tin|báo cáo|danh sách)/i, FileText],
  [/^(vật lý|phanh|kích thước|cài đặt)/i, Settings],
  [/^(minh họa|thử nghiệm)/i, FlaskConical],
];

export function iconForLabel(label: React.ReactNode): LucideIcon | null {
  if (typeof label !== "string") return null;
  const text = label.trim();
  return LABEL_ICON_RULES.find(([re]) => re.test(text))?.[1] ?? null;
}

function LabelIcon({ icon: Icon, className }: { icon: LucideIcon; className?: string }) {
  return <Icon aria-hidden className={cx("size-4 shrink-0", className)} />;
}

export function Card({ className, children }: { className?: string; children: React.ReactNode }) {
  return (
    <section className={cx("rounded-xl border border-vehicsim-line bg-vehicsim-surface", className)}>
      {children}
    </section>
  );
}

export function CardTitle({ children, aside, icon }: { children: React.ReactNode; aside?: React.ReactNode; icon?: LucideIcon | null }) {
  const Icon = icon === undefined ? iconForLabel(children) : icon;
  return (
    <div className="flex items-center justify-between gap-3">
      <h2 className="flex min-w-0 items-center gap-2 text-[17px] font-bold text-vehicsim-ink">
        {Icon && <LabelIcon icon={Icon} className="size-[18px] text-vehicsim-primary" />}
        <span className="min-w-0">{children}</span>
      </h2>
      {aside}
    </div>
  );
}

export function TableScroll({ label, minWidth, children }: { label: string; minWidth: number; children: React.ReactNode }) {
  return (
    <div role="region" aria-label={label} tabIndex={0} className="min-w-0 overflow-x-auto focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-vehicsim-primary">
      <div style={{ minWidth }}>{children}</div>
    </div>
  );
}

export function StatCard({
  label,
  value,
  note,
  tone = "neutral",
  valueClass,
}: {
  label: string;
  value: React.ReactNode;
  note?: React.ReactNode;
  tone?: "danger" | "warn" | "ok" | "neutral" | "info";
  valueClass?: string;
}) {
  return (
    <div className="flex min-w-0 flex-1 flex-col gap-1.5 self-stretch rounded-xl border border-vehicsim-line bg-vehicsim-surface p-4">
      <span className="text-[13px] font-bold text-vehicsim-ink">{label}</span>
      <span className={cx("text-[28px] font-bold leading-tight tabular-nums text-vehicsim-ink", valueClass)}>{value}</span>
      {note !== undefined && note !== null && (
        <span className={cx("text-xs", tone === "danger" ? "text-vehicsim-danger" : tone === "warn" ? "text-vehicsim-warn" : "text-vehicsim-muted")}>
          {note}
        </span>
      )}
    </div>
  );
}

const TONES = {
  danger: "bg-vehicsim-danger-bg text-vehicsim-danger",
  warn: "bg-vehicsim-warn-bg text-vehicsim-warn",
  ok: "bg-vehicsim-ok-bg text-vehicsim-ok",
  info: "bg-vehicsim-decision-bg text-vehicsim-decision",
  neutral: "bg-vehicsim-soft text-vehicsim-muted",
  dark: "bg-vehicsim-primary text-white",
} as const;

/** Icon theo màu badge: đỏ = cảnh báo, vàng = cần xem, xanh = đạt, xanh dương = thông tin, xám = chưa có / không áp dụng. */
export function ToneIcon({ tone }: { tone: keyof typeof TONES }) {
  const cls = "size-3.5 shrink-0";
  if (tone === "danger") return <AlertTriangle aria-hidden className={cls} />;
  if (tone === "warn") return <AlertCircle aria-hidden className={cls} />;
  if (tone === "ok") return <CheckCircle2 aria-hidden className={cls} />;
  if (tone === "info") return <Info aria-hidden className={cls} />;
  if (tone === "neutral") return <MinusCircle aria-hidden className={cls} />;
  return null;
}

export function Tag({
  tone = "neutral",
  children,
  className,
  withIcon = false,
}: {
  tone?: keyof typeof TONES;
  children: React.ReactNode;
  className?: string;
  /** Thêm icon theo màu để đọc nhanh trạng thái mà không cần đọc chữ. */
  withIcon?: boolean;
}) {
  return (
    <span
      className={cx(
        "inline-flex w-fit items-center gap-[6px] whitespace-nowrap rounded-full px-[10px] py-[5px] text-[11px] font-semibold",
        TONES[tone],
        className,
      )}
    >
      {withIcon && <ToneIcon tone={tone} />}
      {children}
    </span>
  );
}

// ---------------------------------------------------------------------------
// Badge kết quả / nhóm lỗi / trạng thái
// ---------------------------------------------------------------------------

const OUTCOME_STYLE: Record<Outcome, { label: string; cls: string; dot: string }> = {
  COLLISION: { label: "Va chạm", cls: "bg-vehicsim-danger-bg text-vehicsim-danger", dot: "/vehicsim/dot-collision.svg" },
  NEAR_MISS: { label: "Suýt va chạm", cls: "bg-vehicsim-warn-bg text-vehicsim-warn", dot: "/vehicsim/dot-nearmiss.svg" },
  FALSE_BRAKING: { label: "Phanh oan", cls: "bg-vehicsim-control-bg text-vehicsim-control", dot: "/vehicsim/dot-control.svg" },
  SAFE: { label: "An toàn", cls: "bg-vehicsim-ok-bg text-vehicsim-ok", dot: "" },
};

export function OutcomeBadge({ outcome, size = "md" }: { outcome: Outcome | OutcomeKey; size?: "sm" | "md" }) {
  const s = OUTCOME_STYLE[outcome];
  return (
    <span
      className={cx(
        "inline-flex w-fit items-center gap-[6px] whitespace-nowrap rounded-full px-[10px] py-[5px] font-semibold",
        size === "sm" ? "text-[11px]" : "text-[12px]",
        s.cls,
      )}
    >
      {s.dot ? (
        // eslint-disable-next-line @next/next/no-img-element -- chấm màu SVG từ Figma
        <img alt="" src={s.dot} width={6} height={6} className="size-[6px]" />
      ) : (
        <span className="size-[6px] rounded-full bg-current" />
      )}
      {s.label}
    </span>
  );
}

export const CLASS_STYLE: Record<FailureClass, { label: string; cls: string; bar: string; dot: string }> = {
  PERCEPTION: { label: "Nhận thức", cls: "bg-vehicsim-perception-bg text-vehicsim-perception", bar: "bg-vehicsim-perception", dot: "/vehicsim/dot-perception.svg" },
  DECISION: { label: "Quyết định", cls: "bg-vehicsim-decision-bg text-vehicsim-decision", bar: "bg-vehicsim-decision", dot: "/vehicsim/dot-decision.svg" },
  CONTROL: { label: "Điều khiển", cls: "bg-vehicsim-control-bg text-vehicsim-control", bar: "bg-vehicsim-control", dot: "/vehicsim/dot-control.svg" },
  VEHICLE_DYNAMICS: { label: "Động lực học", cls: "bg-vehicsim-dynamics-bg text-vehicsim-dynamics", bar: "bg-vehicsim-dynamics", dot: "/vehicsim/dot-dynamics.svg" },
};

export function ClassBadge({ value }: { value: FailureClass | null }) {
  if (!value) return <Tag>Biên an toàn</Tag>;
  const s = CLASS_STYLE[value];
  return (
    <span className={cx("inline-flex w-fit items-center whitespace-nowrap rounded-full px-[10px] py-[5px] text-[12px] font-semibold", s.cls)}>
      {s.label}
    </span>
  );
}

export const REGRESSION_STATUS: Record<RegressionStatus, { label: string; cls: string }> = {
  PENDING: { label: "Chờ chạy", cls: "bg-vehicsim-soft text-vehicsim-muted" },
  RUNNING: { label: "Đang chạy", cls: "bg-vehicsim-decision-bg text-vehicsim-decision" },
  PASSED: { label: "Đạt", cls: "bg-vehicsim-ok-bg text-vehicsim-ok" },
  FAILED: { label: "Không đạt", cls: "bg-vehicsim-danger-bg text-vehicsim-danger" },
  ERROR: { label: "Lỗi", cls: "bg-vehicsim-warn-bg text-vehicsim-warn" },
  CANCELLED: { label: "Đã hủy", cls: "bg-vehicsim-soft text-vehicsim-muted" },
};

export function StatusBadge({ status, suffix }: { status: RegressionStatus; suffix?: string }) {
  const s = REGRESSION_STATUS[status];
  return (
    <span className={cx("inline-flex w-fit items-center gap-[6px] whitespace-nowrap rounded-full px-[10px] py-[5px] text-[12px] font-semibold", s.cls)}>
      <span className="size-[6px] rounded-full bg-current" />
      {s.label}
      {suffix}
    </span>
  );
}

export const RECOMMENDATION_STATUS: Record<RecommendationStatus, { label: string; cls: string }> = {
  PENDING: { label: "Chờ duyệt", cls: "bg-vehicsim-warn-bg text-vehicsim-warn" },
  ACCEPT: { label: "Đã chấp nhận", cls: "bg-vehicsim-ok-bg text-vehicsim-ok" },
  REJECT: { label: "Đã từ chối", cls: "bg-vehicsim-soft text-vehicsim-muted" },
  REQUEST_MORE_TESTS: { label: "Yêu cầu thêm kiểm thử", cls: "bg-vehicsim-decision-bg text-vehicsim-decision" },
  BLOCKED: { label: "Bị chặn", cls: "bg-vehicsim-danger-bg text-vehicsim-danger" },
  SUPERSEDED: { label: "Hết hiệu lực", cls: "bg-vehicsim-soft text-vehicsim-muted" },
  BASELINE_CHANGED: { label: "Bản cơ sở đã đổi", cls: "bg-vehicsim-soft text-vehicsim-muted" },
};

export function RecommendationBadge({ status, className }: { status: RecommendationStatus; className?: string }) {
  const s = RECOMMENDATION_STATUS[status];
  return (
    <span className={cx("inline-flex w-fit items-center gap-[6px] whitespace-nowrap rounded-full px-[10px] py-[5px] text-[12px] font-semibold", s.cls, className)}>
      <span className="size-[6px] rounded-full bg-current" />
      {s.label}
    </span>
  );
}

// ---------------------------------------------------------------------------
// Nút & ô nhập
// ---------------------------------------------------------------------------

/** Nút phụ gọn cho thao tác trong bảng, thanh công cụ hoặc thông báo. */
export const compactActionClass = "inline-flex min-h-8 items-center justify-center gap-1.5 rounded-md border border-solid border-vehicsim-line-strong bg-vehicsim-surface px-2.5 py-1 text-[12px] font-semibold text-vehicsim-ink transition-colors hover:bg-vehicsim-soft focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-vehicsim-primary disabled:cursor-not-allowed disabled:opacity-50";

type ButtonProps = {
  variant?: "dark" | "light";
  href?: string;
  children: React.ReactNode;
  className?: string;
  /** Icon đầu nút; bỏ trống thì suy theo nhãn, `null` để tắt. */
  icon?: LucideIcon | null;
} & React.ButtonHTMLAttributes<HTMLButtonElement>;

export function PillButton({ variant = "light", href, children, className, icon, ...rest }: ButtonProps) {
  const Icon = icon === undefined ? iconForLabel(children) : icon;
  const content = Icon ? <><LabelIcon icon={Icon} />{children}</> : children;
  const cls = cx(
    "inline-flex min-h-11 items-center justify-center gap-2 rounded-lg px-4 py-2.5 text-center text-[13px] font-semibold transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-vehicsim-primary disabled:cursor-not-allowed disabled:opacity-50",
    variant === "dark"
      ? "bg-vehicsim-primary text-white hover:bg-vehicsim-primary-hover"
      : "border border-vehicsim-line-strong bg-vehicsim-surface text-vehicsim-ink hover:bg-vehicsim-soft",
    className,
  );
  if (href) {
    return (
      <Link href={href} className={cls} aria-label={rest["aria-label"]}>
        {content}
      </Link>
    );
  }
  return (
    <button type="button" className={cls} {...rest}>
      {content}
    </button>
  );
}

export function FilterSelect<T extends string>({
  label,
  value,
  options,
  onChange,
}: {
  label: string;
  value: T | "";
  options: { value: T; label: string }[];
  onChange: (value: T | "") => void;
}) {
  const allOptions: SelectOption<T | "">[] = [
    { value: "", label: `${label}: Tất cả` },
    ...options.map((o) => ({ value: o.value, label: `${label}: ${o.label}` })),
  ];

  return (
    <VehicSimSelect
      aria-label={label}
      value={value}
      onChange={(v) => onChange(v as T | "")}
      options={allOptions}
      buttonClassName="h-8.5 rounded-full border border-solid border-slate-300 bg-white px-3.5 text-[12.5px] font-semibold text-slate-700 hover:border-slate-400 hover:bg-slate-50 hover:text-slate-950 shadow-2xs transition-colors"
      className="w-auto min-w-[145px]"
    />
  );
}

export function Checkbox({ checked, onChange, label, disabled }: { checked: boolean; onChange: (v: boolean) => void; label?: string; disabled?: boolean }) {
  return (
    <button
      type="button"
      role="checkbox"
      aria-checked={checked}
      aria-label={label}
      disabled={disabled}
      onClick={() => onChange(!checked)}
      className={cx(
        "flex size-4 shrink-0 items-center justify-center rounded-[4px] text-[10px] font-bold text-white disabled:cursor-not-allowed disabled:opacity-45",
        checked ? "bg-vehicsim-primary" : "border border-solid border-vehicsim-check bg-vehicsim-surface",
      )}
    >
      {checked ? "✓" : ""}
    </button>
  );
}

export function Toggle({ on, onChange, disabled, label }: { on: boolean; onChange: (v: boolean) => void; disabled?: boolean; label: string }) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={on}
      aria-label={label}
      disabled={disabled}
      onClick={() => onChange(!on)}
      className={cx(
        "relative h-[22px] w-[38px] shrink-0 rounded-full transition disabled:cursor-not-allowed disabled:opacity-45",
        on ? "bg-vehicsim-primary" : "bg-vehicsim-line-strong",
      )}
    >
      <span className={cx("absolute top-[3px] size-4 rounded-full bg-vehicsim-surface transition-all", on ? "left-[19px]" : "left-[3px]")} />
    </button>
  );
}

export function EmptyState({ title, children, action }: { title: string; children?: React.ReactNode; action?: React.ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-3 px-6 py-14 text-center">
      <p className="text-[15px] font-bold text-vehicsim-ink">{title}</p>
      {children && <div className="max-w-[460px] text-[13px] leading-[1.5] text-vehicsim-muted">{children}</div>}
      {action && <div className="mt-1 flex flex-wrap items-center justify-center gap-2">{action}</div>}
    </div>
  );
}

export function ErrorNote({ message }: { message: string | null }) {
  const { error, noProjectInScope } = useVehicSimContext();
  if (!message || (noProjectInScope && message === error)) return null;
  return (
    <div role="alert" className="rounded-[16px] border border-solid border-vehicsim-danger/30 bg-vehicsim-danger-bg px-4 py-3 text-[13px] text-vehicsim-danger">
      {message}
    </div>
  );
}

/** Phân trang dạng viên tròn như Figma: ‹ 1 2 3 … 9 ›. */
export function Pagination({ page, pages, onPage }: { page: number; pages: number; onPage: (p: number) => void }) {
  const nums = new Set<number>([1, pages, page - 1, page, page + 1].filter((n) => n >= 1 && n <= pages));
  const sorted = [...nums].sort((a, b) => a - b);
  const btn = "flex size-8 items-center justify-center rounded-[16px] text-[12px] font-semibold";
  const idle = "border border-solid border-vehicsim-line bg-vehicsim-surface text-vehicsim-ink hover:bg-vehicsim-soft disabled:cursor-not-allowed disabled:opacity-40 disabled:hover:bg-vehicsim-surface";
  return (
    <nav aria-label="Phân trang" className="flex items-center gap-[6px]">
      <button type="button" aria-label="Trang trước" disabled={page <= 1} onClick={() => onPage(page - 1)} className={cx(btn, idle)}>
        <span aria-hidden>‹</span>
      </button>
      {sorted.map((n, i) => (
        <React.Fragment key={n}>
          {i > 0 && n - sorted[i - 1] > 1 && (
            <span aria-hidden className={cx(btn, "text-vehicsim-muted")}>
              …
            </span>
          )}
          <button
            type="button"
            aria-label={`Trang ${n}`}
            aria-current={n === page ? "page" : undefined}
            onClick={() => onPage(n)}
            className={cx(btn, "tabular-nums", n === page ? "bg-vehicsim-primary text-white" : idle)}
          >
            {n}
          </button>
        </React.Fragment>
      ))}
      <button type="button" aria-label="Trang sau" disabled={page >= pages} onClick={() => onPage(page + 1)} className={cx(btn, idle)}>
        <span aria-hidden>›</span>
      </button>
    </nav>
  );
}

// ---------------------------------------------------------------------------
// Định dạng số
// ---------------------------------------------------------------------------

export const fmt = {
  s: (v: number | null | undefined, digits = 1) => (v === null || v === undefined ? "—" : `${v.toFixed(digits)} s`),
  kmh: (v: number | null | undefined) => (v === null || v === undefined ? "—" : `${v.toFixed(1)} km/h`),
  m: (v: number | null | undefined, digits = 1) => (v === null || v === undefined ? "—" : `${v.toFixed(digits)} m`),
  pct: (v: number | null | undefined, digits = 1) => (v === null || v === undefined ? "—" : `${v.toFixed(digits)}%`),
  num: (v: number | null | undefined, digits = 2) => (v === null || v === undefined ? "—" : v.toFixed(digits).replace(/\.?0+$/, "")),
  date: (iso: string | null | undefined) =>
    iso ? new Date(iso + (iso.endsWith("Z") ? "" : "Z")).toLocaleDateString("vi-VN", { day: "2-digit", month: "2-digit", year: "numeric" }) : "—",
  signed: (v: number | null | undefined, digits = 1, unit = "") =>
    v === null || v === undefined ? "—" : `${v > 0 ? "+" : ""}${v.toFixed(digits)}${unit}`,
};

export const ROLE_LABELS: Record<string, string> = {
  admin: "Quản trị viên",
  manager: "Quản lý workspace",
  engineer: "Kỹ sư",
  reviewer: "Người duyệt",
  experience: "Người trải nghiệm (EXP)",
};

export function initials(name: string): string {
  const parts = name.trim().split(/\s+/);
  return ((parts[0]?.[0] ?? "") + (parts.length > 1 ? parts[parts.length - 1][0] : "")).toUpperCase() || "U";
}

/** Định danh bộ mô phỏng → nhãn cho người dùng; luôn kèm định danh gốc để đối chiếu với run đã lưu. */
export function simulatorLabel(simulator: string | null | undefined): string {
  if (!simulator) return "—";
  if (simulator.startsWith("vehicsim-kinematic")) return `Bộ động học (${simulator})`;
  const carla = simulator.match(/^carla-(\d+\.\d+\.\d+)(-xosc\d+)?$/);
  if (carla) return `CARLA ${carla[1]}${carla[2] ? " · OpenSCENARIO" : " · runner cũ"} (${simulator})`;
  return simulator;
}

/** Mã run hiển thị như Figma: #1023. */
export function runCode(id: number): string {
  return `#${String(id).padStart(4, "0")}`;
}

/** Nhãn đơn vị chỉ dùng để hiển thị; giá trị lưu và API không thay đổi. */
export function displayUnit(unit?: string | null): string {
  if (!unit || unit === "ratio") return "";
  return unit.replace(/m\/s2\b/g, "m/s²").replace(/m\/s3\b/g, "m/s³");
}

/** Hiển thị giá trị tham số AEB theo đơn vị. */
export function paramValue(value: number | undefined, unit: string): string {
  if (value === undefined) return "—";
  const label = displayUnit(unit);
  const u = label ? ` ${label}` : "";
  return `${fmt.num(value)}${u}`;
}

export { VehicSimSelect } from "./VehicSimSelect";
export type { SelectOption } from "./VehicSimSelect";

/** Công tắc ON/OFF chỉ đọc cho chế độ AEB của một lượt chạy; chữ "Bật"/"Tắt" vẫn có cho trình đọc màn hình và tìm kiếm. */
export function AebSwitch({ on }: { on: boolean }) {
  return (
    <span
      role="img"
      aria-label={on ? "AEB bật" : "AEB tắt"}
      title={on ? "AEB bật" : "AEB tắt"}
      className={cx(
        "relative inline-flex h-[22px] w-[52px] shrink-0 items-center rounded-full border text-[10px] font-black tracking-wide",
        on ? "border-emerald-500 bg-emerald-500 text-white" : "border-vehicsim-line-strong bg-vehicsim-soft text-vehicsim-muted",
      )}
    >
      <span aria-hidden className={cx("absolute", on ? "left-[7px]" : "right-[6px]")}>{on ? "ON" : "OFF"}</span>
      <span aria-hidden className={cx("absolute size-4 rounded-full bg-white shadow-sm", on ? "right-[2px]" : "left-[2px] ring-1 ring-vehicsim-line-strong")} />
      <span className="sr-only">{on ? "Bật" : "Tắt"}</span>
    </span>
  );
}
