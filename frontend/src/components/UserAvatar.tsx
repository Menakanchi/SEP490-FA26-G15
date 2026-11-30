"use client";

import React, { useState } from "react";
import { resolveAvatarUrl, userAvatarUrl } from "@/services/api";

/**
 * Ảnh đại diện đọc từ máy chủ. `src` (đã kèm `?v=` đổi khi ảnh đổi) dùng cho chính mình; người khác đọc theo id.
 * Tài khoản chưa có ảnh (404) hoặc lỗi tải thì hiện `fallback` (chữ cái đầu).
 */
export function UserAvatar({ userId, src, className, fallback }: {
  userId: number | string;
  src?: string | null;
  className?: string;
  fallback: React.ReactNode;
}) {
  const url = resolveAvatarUrl(src) ?? userAvatarUrl(userId);
  const [failed, setFailed] = useState<string | null>(null);
  if (failed === url) return <>{fallback}</>;
  // eslint-disable-next-line @next/next/no-img-element -- ảnh đại diện từ máy chủ API, không qua trình tối ưu ảnh của Next
  return <img src={url} alt="" className={className} onError={() => setFailed(url)} />;
}
