"use client";

import { createContext, useCallback, useContext, useEffect, useState } from "react";
import { EN } from "@/components/i18nEn";

export type Lang = "vi" | "en";
export type Theme = "light" | "dark";

const LANG_KEY = "vehicsim_lang";
const THEME_KEY = "vehicsim_theme";

/**
 * Chạy trong <head> trước khi vẽ trang: đặt `data-theme` và `lang` theo lựa chọn đã lưu để không nháy màu sáng khi đang dùng
 * chế độ tối. Giữ khớp tên khoá với {@link PreferencesProvider}.
 */
export const preferencesBootScript = `(function(){try{
var t=localStorage.getItem("${THEME_KEY}");if(t==="dark"||t==="light")document.documentElement.setAttribute("data-theme",t);
var l=localStorage.getItem("${LANG_KEY}");if(l==="en"||l==="vi")document.documentElement.setAttribute("lang",l);
}catch(e){}})()`;

type Prefs = { lang: Lang; theme: Theme; setLang: (lang: Lang) => void; setTheme: (theme: Theme) => void };

const PreferencesCtx = createContext<Prefs>({ lang: "vi", theme: "light", setLang: () => undefined, setTheme: () => undefined });

function read<T extends string>(key: string, allowed: readonly T[], fallback: T): T {
  try {
    const value = localStorage.getItem(key) as T | null;
    return value && allowed.includes(value) ? value : fallback;
  } catch {
    return fallback;
  }
}

function save(key: string, value: string) {
  try { localStorage.setItem(key, value); } catch { /* chế độ riêng tư: vẫn áp dụng trong phiên */ }
}

/** Ngôn ngữ và giao diện sáng / tối của người dùng, lưu trong trình duyệt (mỗi máy một lựa chọn). */
export function PreferencesProvider({ children }: { children: React.ReactNode }) {
  const [lang, setLangState] = useState<Lang>("vi");
  const [theme, setThemeState] = useState<Theme>("light");

  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- đọc lựa chọn đã lưu sau khi hydrate (server luôn render mặc định)
    setLangState(read(LANG_KEY, ["vi", "en"] as const, "vi"));
    setThemeState(read(THEME_KEY, ["light", "dark"] as const, "light"));
  }, []);

  useEffect(() => {
    document.documentElement.setAttribute("data-theme", theme);
  }, [theme]);

  useEffect(() => {
    document.documentElement.setAttribute("lang", lang);
  }, [lang]);

  const setLang = useCallback((next: Lang) => { setLangState(next); save(LANG_KEY, next); }, []);
  const setTheme = useCallback((next: Theme) => { setThemeState(next); save(THEME_KEY, next); }, []);

  return <PreferencesCtx.Provider value={{ lang, theme, setLang, setTheme }}>{children}</PreferencesCtx.Provider>;
}

export function usePreferences(): Prefs {
  return useContext(PreferencesCtx);
}

/**
 * Dịch một chuỗi tiếng Việt của giao diện sang tiếng Anh khi người dùng chọn English. Chuỗi chưa có trong từ điển giữ nguyên
 * tiếng Việt (nội dung từng trang đang dịch dần).
 */
export function useT(): (vi: string) => string {
  const { lang } = usePreferences();
  return useCallback((vi: string) => (lang === "en" ? EN[vi] ?? vi : vi), [lang]);
}
