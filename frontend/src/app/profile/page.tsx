"use client";

import { useEffect, useState, type FormEvent, type ReactNode } from "react";
import { useRouter } from "next/navigation";
import { ArrowLeft, Camera, CheckCircle2, KeyRound, Mail, ShieldCheck, UserRound } from "lucide-react";
import { UserAvatar } from "@/components/UserAvatar";
import { inputClass, labelClass } from "@/components/auth/AuthCard";
import { VehicSimPage } from "@/components/VehicSimPage";
import { Card, CardTitle, ErrorNote, PillButton, ROLE_LABELS, Tag, initials } from "@/components/VehicSimUi";
import { useAuth } from "@/context/AuthContext";
import { nameError } from "@/components/auth/nameRule";
import { AccountDialog, type AccountDialogKind } from "@/components/account/AccountDialogs";
import { mfaStatus } from "@/services/api";

/** Một dòng trong thẻ Bảo mật: icon, tên, mô tả, trạng thái và nút mở popup tương ứng. */
function SecurityRow({ icon, title, description, status, action }: {
  icon: ReactNode; title: string; description: string; status?: ReactNode; action: ReactNode;
}) {
  return (
    <div className="flex flex-wrap items-center gap-4 border-b border-vehicsim-line py-4 last:border-b-0 last:pb-0 first:pt-0">
      <span aria-hidden className="grid size-10 shrink-0 place-items-center rounded-xl bg-vehicsim-primary-bg text-vehicsim-primary">{icon}</span>
      <div className="flex min-w-0 flex-1 basis-[220px] flex-col gap-1">
        <span className="flex flex-wrap items-center gap-2 text-[14px] font-bold text-vehicsim-ink">{title}{status}</span>
        <span className="text-[13px] leading-relaxed text-vehicsim-muted">{description}</span>
      </div>
      {action}
    </div>
  );
}

export default function ProfilePage() {
  const router = useRouter();
  const { user, updateProfile } = useAuth();
  const [fullName, setFullName] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [dialog, setDialog] = useState<AccountDialogKind | null>(null);
  const [mfaEnabled, setMfaEnabled] = useState<boolean | null>(null);

  const currentName = user?.full_name || user?.name || "";
  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- nạp họ tên hiện tại vào ô sửa
    setFullName(currentName);
  }, [currentName]);

  useEffect(() => {
    let active = true;
    mfaStatus().then((result) => { if (active) setMfaEnabled(result.enabled); }).catch(() => { if (active) setMfaEnabled(null); });
    return () => { active = false; };
  }, []);

  if (!user) return null;
  const roleLabel = ROLE_LABELS[user.role] ?? user.role;
  const changed = fullName.trim() !== currentName.trim();

  async function saveName(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSaved(false);
    const problem = !fullName.trim() ? "Họ và tên không được để trống." : nameError(fullName);
    if (problem) { setError(problem); return; }
    setSaving(true); setError(null);
    try {
      // Giữ nguyên ảnh đại diện đang có: chỉ đổi họ tên.
      await updateProfile(fullName, user?.avatar_url || undefined);
      setSaved(true);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không lưu được thông tin cá nhân.");
    } finally { setSaving(false); }
  }

  const avatarFallback = (
    <span aria-hidden className="grid size-24 place-items-center rounded-full bg-vehicsim-primary-bg text-3xl font-bold text-vehicsim-primary">{initials(currentName || user.username)}</span>
  );

  return (
    <VehicSimPage
      crumbs={[{ label: "Hồ sơ cá nhân" }]}
      showContext={false}
      actions={<PillButton icon={null} onClick={() => router.back()}><ArrowLeft aria-hidden className="size-4" /> Quay lại</PillButton>}
    >
      <div className="mx-auto flex w-full max-w-[880px] flex-col gap-5">
        <Card className="flex flex-col items-center gap-5 p-6 text-center sm:flex-row sm:text-left">
          <button type="button" onClick={() => setDialog("avatar")} aria-label="Đổi ảnh đại diện" title="Đổi ảnh đại diện"
            className="group relative shrink-0 rounded-full focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-vehicsim-primary">
            <UserAvatar userId={user.id ?? ""} src={user.avatar_url} fallback={avatarFallback} className="size-24 rounded-full object-cover ring-4 ring-vehicsim-line" />
            <span aria-hidden className="absolute bottom-0 right-0 grid size-9 place-items-center rounded-full border-2 border-vehicsim-surface bg-vehicsim-primary text-white shadow transition-transform group-hover:scale-105">
              <Camera className="size-4" />
            </span>
          </button>
          <div className="flex min-w-0 flex-col items-center gap-1.5 sm:items-start">
            <h1 className="break-words text-[22px] font-bold leading-tight text-vehicsim-ink [overflow-wrap:anywhere]">{currentName || user.email}</h1>
            <span className="flex items-center gap-1.5 text-[13.5px] text-vehicsim-muted"><Mail aria-hidden className="size-4" />{user.email}</span>
            <Tag tone="info">{roleLabel}</Tag>
          </div>
        </Card>

        <Card className="flex flex-col gap-5 p-5 sm:p-6">
          <CardTitle icon={UserRound}>Thông tin cá nhân</CardTitle>
          <form onSubmit={saveName} className="flex flex-col gap-4" noValidate>
            <div>
              <label htmlFor="profile-name" className={labelClass}>Họ và tên</label>
              <input id="profile-name" type="text" autoComplete="name" maxLength={150} value={fullName}
                onChange={(e) => { setFullName(e.target.value); setError(null); setSaved(false); }} className={inputClass} />
              <p className="mt-1.5 text-xs text-vehicsim-muted">Chỉ gồm chữ cái, không có số hoặc ký tự đặc biệt.</p>
            </div>
            <dl className="grid gap-3 rounded-lg bg-vehicsim-soft p-4 text-[13.5px] sm:grid-cols-2">
              <div className="flex min-w-0 flex-col gap-0.5"><dt className="font-bold text-vehicsim-ink">Email đăng nhập</dt><dd className="break-all text-vehicsim-muted">{user.email}</dd></div>
              <div className="flex flex-col gap-0.5"><dt className="font-bold text-vehicsim-ink">Vai trò</dt><dd className="text-vehicsim-muted">{roleLabel}</dd></div>
            </dl>
            {saved && <p role="status" className="flex items-center gap-2 rounded-lg bg-vehicsim-ok-bg px-3 py-2.5 text-sm text-vehicsim-ok"><CheckCircle2 aria-hidden className="size-4" />Đã lưu thông tin cá nhân.</p>}
            <ErrorNote message={error} />
            <div className="flex justify-end gap-2">
              {changed && <PillButton icon={null} disabled={saving} onClick={() => { setFullName(currentName); setError(null); }}>Hủy</PillButton>}
              <PillButton type="submit" variant="dark" disabled={saving || !changed}>{saving ? "Đang lưu…" : "Lưu thay đổi"}</PillButton>
            </div>
          </form>
        </Card>

        <Card className="flex flex-col gap-4 p-5 sm:p-6">
          <CardTitle icon={ShieldCheck}>Bảo mật</CardTitle>
          <div className="flex flex-col">
            <SecurityRow icon={<KeyRound className="size-5" />} title="Mật khẩu"
              description="Đổi mật khẩu đăng nhập. Các phiên đăng nhập trên thiết bị khác sẽ bị đăng xuất."
              action={<PillButton icon={null} onClick={() => setDialog("password")}>Đổi mật khẩu</PillButton>} />
            <SecurityRow icon={<ShieldCheck className="size-5" />} title="Xác thực hai bước"
              status={mfaEnabled === null ? undefined : <Tag tone={mfaEnabled ? "ok" : "neutral"} withIcon>{mfaEnabled ? "Đã bật" : "Chưa bật"}</Tag>}
              description="Dùng ứng dụng xác thực (Google Authenticator, Microsoft Authenticator…) để nhập thêm mã 6 số khi đăng nhập."
              action={<PillButton icon={null} variant={mfaEnabled ? "light" : "dark"} onClick={() => setDialog("mfa")}>{mfaEnabled ? "Quản lý" : "Thiết lập"}</PillButton>} />
          </div>
        </Card>
      </div>
      <AccountDialog kind={dialog} onClose={() => setDialog(null)} onMfaStatus={setMfaEnabled} />
    </VehicSimPage>
  );
}
