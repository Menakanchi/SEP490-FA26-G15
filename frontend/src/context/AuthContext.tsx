"use client";

import React, { createContext, useCallback, useContext, useEffect, useState } from "react";
import type { ApiUser, AuthContextType, Role, SessionResponse, User } from "@/types/auth";
import {
  ApiError,
  onSessionExpired,
  changeMyPassword,
  getMe,
  getStoredToken,
  postLogin,
  postLogout,
  postRegister,
  setSelectedProjectId,
  storeToken,
  updateMyProfile,
  verifyRegistration,
  type RegisterPayload,
} from "@/services/api";

/**
 * Phiên đăng nhập = JWT do backend ký. Frontend KHÔNG tự dựng user hay role:
 * mọi thứ hiển thị đều lấy từ `/auth/login`, `/auth/register/verify` hoặc
 * `/auth/me`. Backend từ chối token (401) thì phiên bị xoá — không có nhánh
 * "đăng nhập giả khi backend lỗi" như bản Forge cũ.
 */

/** Khoá localStorage của bản Forge cũ (user/token giả) — dọn một lần khi tải trang. */
const LEGACY_STORAGE_KEYS = ["auth_user", "forge_token", "forge_pending_users"];

/** Bảng users MySQL chưa có cột ảnh: ảnh đại diện chỉ lưu ở trình duyệt, theo user. */
const avatarKey = (userId: number | string) => `vehicsim_avatar_${userId}`;

function readAvatar(userId: number | string): string | undefined {
  try {
    return localStorage.getItem(avatarKey(userId)) || undefined;
  } catch {
    return undefined;
  }
}

function writeAvatar(userId: number | string, dataUrl: string | undefined): void {
  try {
    if (dataUrl) localStorage.setItem(avatarKey(userId), dataUrl);
    else localStorage.removeItem(avatarKey(userId));
  } catch {
    throw new Error("Thông tin đã được lưu, nhưng không lưu được ảnh trên trình duyệt. Hãy thử ảnh nhỏ hơn.");
  }
}

const ROLE_BY_CODE: Record<string, Role> = {
  ADMIN: "admin",
  MANAGER: "manager",
  ENGINEER: "engineer",
  REVIEWER: "reviewer",
  EXPERIENCER: "experience",
};

/** Mỗi user đúng một role hệ thống (ADR-035). */
export function toRole(code: string): Role {
  return ROLE_BY_CODE[code] ?? "guest";
}

function toUser(api: ApiUser): User {
  return {
    id: String(api.id),
    name: api.full_name,
    full_name: api.full_name,
    email: api.email,
    username: api.email,
    account_name: api.username ?? null,
    roleCode: api.role,
    role: toRole(api.role),
    avatar_url: readAvatar(api.id),
  };
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = useState<User | null>(null);
  const [token, setToken] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState<boolean>(true);

  const applySession = useCallback((session: SessionResponse, preserveProject = false): User => {
    storeToken(session.access_token, preserveProject);
    const nextUser = toUser(session.user);
    setToken(session.access_token);
    setUser(nextUser);
    return nextUser;
  }, []);

  const clearSession = useCallback(() => {
    storeToken(null);
    setSelectedProjectId(null);
    setToken(null);
    setUser(null);
  }, []);

  const logout = useCallback(async () => {
    const originalToken = getStoredToken();
    try {
      await postLogout();
    } catch (err) {
      if (!(err instanceof ApiError && err.status === 401)) throw err;
    }
    if (getStoredToken() === originalToken || !getStoredToken()) clearSession();
  }, [clearSession]);

  // Khôi phục phiên: có token thì hỏi backend nó còn hợp lệ không.
  useEffect(() => {
    try {
      LEGACY_STORAGE_KEYS.forEach((key) => localStorage.removeItem(key));
    } catch {
      // ignore
    }

    const saved = getStoredToken();
    if (!saved) {
      queueMicrotask(() => setIsLoading(false));
      return;
    }

    getMe()
      .then((apiUser) => {
        setToken(saved);
        setUser(toUser(apiUser));
      })
      .catch((err: unknown) => {
        // 401 = token hết hạn / bị thu hồi (vd. đã đổi mật khẩu ở máy khác).
        // Lỗi mạng thì giữ token để lần tải sau thử lại, nhưng chưa coi là đã đăng nhập.
        if (err instanceof ApiError && err.status === 401) storeToken(null);
      })
      .finally(() => setIsLoading(false));
  }, []);

  // Backend từ chối token giữa phiên (hết hạn, đã đổi mật khẩu ở máy khác): bỏ phiên, shell tự chuyển về /login.
  useEffect(() => onSessionExpired(clearSession), [clearSession]);

  const startSession = useCallback(
    (session: Parameters<typeof applySession>[0]) => {
      setSelectedProjectId(null);
      return applySession(session);
    },
    [applySession],
  );

  const login = useCallback(
    async (email: string, password: string, mfaCode?: string) => startSession(await postLogin(email.trim(), password, mfaCode)),
    [startSession],
  );

  const register = useCallback(
    async (payload: RegisterPayload) => startSession(await postRegister({ ...payload, email: payload.email.trim() })),
    [startSession],
  );

  const registerWithCode = useCallback(
    async (payload: { email: string; code: string; full_name: string; password: string }) =>
      startSession(await verifyRegistration({ ...payload, email: payload.email.trim() })),
    [startSession],
  );

  const changePassword = useCallback(
    async (oldPassword: string, newPassword: string) => {
      applySession(await changeMyPassword(oldPassword, newPassword), true);
    },
    [applySession],
  );

  const updateProfile = useCallback(async (fullName: string, avatarUrl?: string, accountName?: string) => {
    const apiUser = await updateMyProfile(fullName.trim(), accountName);
    writeAvatar(apiUser.id, avatarUrl);
    const nextUser = toUser(apiUser);
    setUser(nextUser);
    return nextUser;
  }, []);

  return (
    <AuthContext.Provider
      value={{
        user,
        token,
        role: user?.role ?? null,
        isAuthenticated: !!user && !!token,
        isLoading,
        login,
        acceptSecuritySession: (session) => { applySession(session, true); },
        register,
        registerWithCode,
        changePassword,
        updateProfile,
        logout,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextType {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error("useAuth phải được sử dụng bên trong AuthProvider");
  }
  return context;
}

/** Trang đích sau khi đăng nhập, theo role. */
export function homeFor(role: Role): string {
  // MANAGER làm việc trong workspace; ADMIN vào màn quản trị hệ thống.
  if (role === "experience") return "/projects";
  if (role === "admin") return "/admin/users";
  if (role === "manager") return "/workspace";
  return "/";
}
