"use client";

import { useCallback, useSyncExternalStore } from "react";

/** Trạng thái thu gọn sidebar trên desktop (chỉ hiện icon); nhớ theo trình duyệt qua localStorage. */
const KEY = "vehicsim.sidebar.collapsed";
const EVENT = "vehicsim-sidebar-collapsed";

function read(): boolean {
  try {
    return window.localStorage.getItem(KEY) === "1";
  } catch {
    return false;
  }
}

function subscribe(onChange: () => void) {
  const onStorage = (event: StorageEvent) => {
    if (event.key === KEY) onChange();
  };
  window.addEventListener(EVENT, onChange);
  window.addEventListener("storage", onStorage);
  return () => {
    window.removeEventListener(EVENT, onChange);
    window.removeEventListener("storage", onStorage);
  };
}

const DESKTOP = "(min-width: 1024px)"; // khớp breakpoint lg của Tailwind, nơi sidebar luôn hiện

function subscribeDesktop(onChange: () => void) {
  const query = window.matchMedia(DESKTOP);
  query.addEventListener("change", onChange);
  return () => query.removeEventListener("change", onChange);
}

/** Chỉ thu gọn trên desktop; trên mobile menu mở ra luôn đầy đủ chữ. */
export function useSidebarCompact(): { compact: boolean; collapsed: boolean; toggle: () => void } {
  const [collapsed, toggle] = useSidebarCollapsed();
  const desktop = useSyncExternalStore(subscribeDesktop, () => window.matchMedia(DESKTOP).matches, () => false);
  return { compact: collapsed && desktop, collapsed, toggle };
}

export function useSidebarCollapsed(): [boolean, () => void] {
  // Server render và lần hydrate đầu luôn là "mở rộng" để không lệch HTML; sau đó đọc localStorage.
  const collapsed = useSyncExternalStore(subscribe, read, () => false);
  const toggle = useCallback(() => {
    try {
      window.localStorage.setItem(KEY, read() ? "0" : "1");
    } catch {
      // Không ghi được (chế độ riêng tư): chỉ không nhớ trạng thái.
    }
    window.dispatchEvent(new Event(EVENT));
  }, []);
  return [collapsed, toggle];
}
