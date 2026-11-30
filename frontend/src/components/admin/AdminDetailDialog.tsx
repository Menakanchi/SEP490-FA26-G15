"use client";

import type { ReactNode } from "react";
import { X } from "lucide-react";
import { useAdminDialog } from "./useAdminDialog";
import styles from "./AdminEditor.module.css";

export type DetailItem = { label: string; value: ReactNode; wide?: boolean };
export type DetailSection = { title: string; items: DetailItem[] };

/** Ô giá trị trống hiện "—"; chuỗi URL thì là link mở tab mới để bấm đi luôn. */
export function detailValue(value: unknown): ReactNode {
  if (value == null || value === "") return "—";
  return String(value);
}

export function detailLink(href: unknown, label?: unknown): ReactNode {
  const raw = typeof href === "string" ? href.trim() : "";
  if (!raw) return "—";
  let url: URL;
  try { url = new URL(raw); } catch { return raw; }
  if (!["http:", "https:"].includes(url.protocol)) return raw;
  return <a href={url.toString()} target="_blank" rel="noopener noreferrer" className={styles.link}>{label ? String(label) : raw}</a>;
}

/**
 * Hộp thoại xem chi tiết một bản ghi quản trị (chỉ đọc). Thao tác sửa / xoá / lưu trữ đặt trong footer của hộp thoại,
 * không hiện ở từng dòng của bảng.
 */
export function AdminDetailDialog({ eyebrow, title, subtitle, sections, actions, returnFocusTo, onClose, labelId }: {
  eyebrow: string; title: string; subtitle?: string; sections: DetailSection[]; actions?: ReactNode;
  returnFocusTo?: HTMLElement | null; onClose: () => void; labelId: string;
}) {
  const dialog = useAdminDialog({ returnFocusTo, onEscape: onClose });
  return <dialog {...dialog} className={styles.dialog} aria-modal="true" aria-labelledby={labelId}>
    <div className={styles.shell}>
      <header className={styles.header}>
        <div><p className={styles.eyebrow}>{eyebrow}</p><h2 id={labelId}>{title}</h2>{subtitle && <p>{subtitle}</p>}</div>
        <button type="button" className={styles.close} aria-label="Đóng chi tiết" onClick={onClose}><X size={19} aria-hidden="true" /></button>
      </header>
      <div className={styles.body}>
        {sections.map(section => <section key={section.title} className={styles.fieldset}>
          <h3>{section.title}</h3>
          <dl className={styles.detailList}>
            {section.items.map(item => <div key={item.label} className={item.wide ? styles.wide : undefined}><dt>{item.label}</dt><dd>{item.value}</dd></div>)}
          </dl>
        </section>)}
      </div>
      <footer className={styles.footer}><button type="button" className={styles.button} onClick={onClose}>Đóng</button>{actions}</footer>
    </div>
  </dialog>;
}
