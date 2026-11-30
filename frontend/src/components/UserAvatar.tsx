"use client";

import React, { useEffect, useState } from "react";
import { loadAvatar, resolveAvatarUrl, userAvatarUrl } from "@/services/api";

/**
 * Ảnh đại diện đọc từ máy chủ kèm token: chỉ chính chủ, ADMIN và người cùng workspace xem được.
 * `src` (đã kèm `?v=` đổi khi ảnh đổi) dùng cho chính mình; người khác đọc theo id.
 * Chưa có ảnh, không đủ quyền xem hoặc đang tải thì hiện `fallback` (chữ cái đầu).
 */
export function UserAvatar({ userId, src, className, fallback }: {
  userId: number | string;
  src?: string | null;
  className?: string;
  fallback: React.ReactNode;
}) {
  const url = resolveAvatarUrl(src) ?? userAvatarUrl(userId);
  const [loaded, setLoaded] = useState<{ url: string; blob: string | null } | null>(null);

  useEffect(() => {
    let live = true;
    void loadAvatar(url).then((blob) => { if (live) setLoaded({ url, blob }); });
    return () => { live = false; };
  }, [url]);

  if (loaded?.url !== url || !loaded.blob) return <>{fallback}</>;
  // eslint-disable-next-line @next/next/no-img-element -- blob URL từ API có xác thực, không qua trình tối ưu ảnh của Next
  return <img src={loaded.blob} alt="" className={className} />;
}
