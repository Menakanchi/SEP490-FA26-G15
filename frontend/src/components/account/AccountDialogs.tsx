"use client";

import { useRef, useState, type ChangeEvent, type FormEvent } from "react";
import { CheckCircle2, ImagePlus, Trash2 } from "lucide-react";
import { Modal } from "@/components/project/ProjectUi";
import { AvatarCropModal } from "@/components/AvatarCropModal";
import { UserAvatar } from "@/components/UserAvatar";
import { ErrorNote, PillButton, initials } from "@/components/VehicSimUi";
import { inputClass, labelClass, PasswordToggle } from "@/components/auth/AuthCard";
import { MfaSettings } from "@/components/auth/MfaSettings";
import { useT } from "@/components/Preferences";
import { useAuth } from "@/context/AuthContext";

/** Ba thao tác tài khoản mở thành popup riêng, dùng chung cho menu tài khoản và trang hồ sơ. */
export type AccountDialogKind = "avatar" | "password" | "mfa";

export function AccountDialog({ kind, onClose, onMfaStatus }: {
  kind: AccountDialogKind | null;
  onClose: () => void;
  /** Trang hồ sơ nhận trạng thái mới của xác thực hai bước để cập nhật nhãn. */
  onMfaStatus?: (enabled: boolean) => void;
}) {
  const t = useT();
  if (kind === "avatar") return <AvatarDialog onClose={onClose} />;
  if (kind === "password") return <PasswordDialog onClose={onClose} />;
  if (kind === "mfa") return <Modal title={t("Xác thực hai bước")} onClose={onClose}><MfaSettings bare onStatus={onMfaStatus} /></Modal>;
  return null;
}

/** Ảnh hiện tại cỡ lớn, nút chọn ảnh mới (mở khung cắt) và nút xóa ảnh. */
function AvatarDialog({ onClose }: { onClose: () => void }) {
  const t = useT();
  const { user, updateAvatar } = useAuth();
  const fileInput = useRef<HTMLInputElement>(null);
  const [crop, setCrop] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState<string | null>(null);
  if (!user) return null;
  const name = user.full_name || user.name || "";

  function pick(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;
    if (!file.type.startsWith("image/")) { setError("Vui lòng chọn tệp hình ảnh hợp lệ (PNG, JPG, WebP)."); return; }
    if (file.size > 5 * 1024 * 1024) { setError("Dung lượng ảnh tối đa là 5 MB. Vui lòng chọn ảnh nhỏ hơn."); return; }
    setError(null); setDone(null);
    const reader = new FileReader();
    reader.onload = () => { if (typeof reader.result === "string") setCrop(reader.result); };
    reader.onerror = () => setError("Không đọc được ảnh. Hãy thử chọn ảnh khác.");
    reader.readAsDataURL(file);
  }

  async function save(avatar: string | null) {
    setBusy(true); setError(null); setDone(null);
    try {
      await updateAvatar(avatar);
      setDone(avatar ? "Đã cập nhật ảnh đại diện." : "Đã xóa ảnh đại diện.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không lưu được ảnh đại diện. Hãy thử lại.");
    } finally { setBusy(false); }
  }

  // Khung cắt thay chỗ popup này (không chồng hai lớp popup); cắt xong quay lại để xem kết quả.
  if (crop) return <AvatarCropModal imageSrc={crop} onClose={() => setCrop(null)} onCropConfirm={(cropped) => { void save(cropped); }} />;

  const fallback = <span aria-hidden className="grid size-28 place-items-center rounded-full bg-vehicsim-primary-bg text-3xl font-bold text-vehicsim-primary">{initials(name)}</span>;
  return (
    <Modal title={t("Đổi ảnh đại diện")} onClose={onClose} busy={busy}>
      <div className="flex flex-col items-center gap-3 py-2 text-center">
        <UserAvatar userId={user.id ?? ""} src={user.avatar_url} fallback={fallback} className="size-28 rounded-full object-cover ring-4 ring-vehicsim-line" />
        <p className="text-[15px] font-bold">{name}</p>
        <p className="max-w-[340px] text-[13px] leading-relaxed text-vehicsim-muted">
          Ảnh PNG, JPG hoặc WebP, tối đa 5 MB. Ảnh lưu trên máy chủ nên mọi người trong nhóm và mọi thiết bị của bạn đều thấy cùng một ảnh.
        </p>
      </div>
      <input ref={fileInput} type="file" accept="image/*" className="hidden" aria-label="Chọn ảnh đại diện" onChange={pick} />
      {done && <p role="status" className="flex items-center gap-2 rounded-lg bg-vehicsim-ok-bg px-3 py-2.5 text-sm text-vehicsim-ok"><CheckCircle2 aria-hidden className="size-4" />{done}</p>}
      <ErrorNote message={error} />
      <div className="flex flex-wrap justify-between gap-2 border-t border-vehicsim-line pt-4">
        {user.avatar_url
          ? <PillButton icon={null} disabled={busy} onClick={() => void save(null)} className="text-vehicsim-danger hover:bg-vehicsim-danger-bg"><Trash2 aria-hidden className="size-4" /> Xóa ảnh</PillButton>
          : <span />}
        <div className="flex flex-wrap gap-2">
          <PillButton icon={null} disabled={busy} onClick={onClose}>Đóng</PillButton>
          <PillButton icon={null} variant="dark" disabled={busy} onClick={() => fileInput.current?.click()}>
            <ImagePlus aria-hidden className="size-4" /> {busy ? "Đang lưu…" : user.avatar_url ? "Chọn ảnh khác" : "Chọn ảnh"}
          </PillButton>
        </div>
      </div>
    </Modal>
  );
}

const MIN_PASSWORD_LENGTH = 8;

/** Đổi mật khẩu: ba ô có nút con mắt, kiểm tra trước khi gửi, báo thành công ngay trong popup. */
function PasswordDialog({ onClose }: { onClose: () => void }) {
  const t = useT();
  const { changePassword } = useAuth();
  const [values, setValues] = useState({ current: "", next: "", confirm: "" });
  const [shown, setShown] = useState({ current: false, next: false, confirm: false });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const problem = !values.current ? "Vui lòng nhập mật khẩu hiện tại."
      : values.next.length < MIN_PASSWORD_LENGTH ? `Mật khẩu mới phải có ít nhất ${MIN_PASSWORD_LENGTH} ký tự.`
      : new TextEncoder().encode(values.next).length > 72 ? "Mật khẩu mới không được vượt quá 72 byte."
      : values.next === values.current ? "Mật khẩu mới phải khác mật khẩu hiện tại."
      : values.next !== values.confirm ? "Mật khẩu xác nhận không khớp với mật khẩu mới." : null;
    if (problem) { setError(problem); return; }
    setBusy(true); setError(null);
    try {
      await changePassword(values.current, values.next);
      setDone(true);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Không đổi được mật khẩu.");
    } finally { setBusy(false); }
  }

  if (done) {
    return (
      <Modal title={t("Đổi mật khẩu")} onClose={onClose}>
        <div className="flex flex-col items-center gap-3 py-4 text-center">
          <CheckCircle2 aria-hidden className="size-12 text-vehicsim-ok" />
          <p className="text-[15px] font-bold">Đã đổi mật khẩu</p>
          <p className="max-w-[340px] text-[13px] leading-relaxed text-vehicsim-muted">Các phiên đăng nhập khác đã bị đăng xuất. Lần sau hãy đăng nhập bằng mật khẩu mới.</p>
        </div>
        <div className="flex justify-end border-t border-vehicsim-line pt-4"><PillButton icon={null} variant="dark" onClick={onClose}>Xong</PillButton></div>
      </Modal>
    );
  }

  const field = (key: keyof typeof values, label: string, autoComplete: string, hint?: string) => (
    <div>
      <label htmlFor={`account-password-${key}`} className={labelClass}>{label}</label>
      <div className="relative">
        <input id={`account-password-${key}`} type={shown[key] ? "text" : "password"} autoComplete={autoComplete} maxLength={key === "current" ? 128 : 72}
          className={`${inputClass} pr-11`} value={values[key]} onChange={(e) => { setValues((v) => ({ ...v, [key]: e.target.value })); setError(null); }} />
        <PasswordToggle shown={shown[key]} onToggle={() => setShown((s) => ({ ...s, [key]: !s[key] }))} />
      </div>
      {hint && <p className="mt-1.5 text-xs text-vehicsim-muted">{hint}</p>}
    </div>
  );

  return (
    <Modal title={t("Đổi mật khẩu")} onClose={onClose} busy={busy}>
      <form onSubmit={submit} className="flex flex-col gap-4" noValidate>
        {field("current", "Mật khẩu hiện tại", "current-password")}
        {field("next", "Mật khẩu mới", "new-password", `Ít nhất ${MIN_PASSWORD_LENGTH} ký tự.`)}
        {field("confirm", "Nhập lại mật khẩu mới", "new-password")}
        <p className="rounded-lg bg-vehicsim-soft px-3 py-2.5 text-xs leading-relaxed text-vehicsim-muted">Sau khi đổi, các phiên đăng nhập trên thiết bị khác sẽ bị đăng xuất.</p>
        <ErrorNote message={error} />
        <div className="flex flex-wrap justify-end gap-2 border-t border-vehicsim-line pt-4">
          <PillButton icon={null} disabled={busy} onClick={onClose}>Hủy</PillButton>
          <PillButton icon={null} type="submit" variant="dark" disabled={busy}>{busy ? "Đang cập nhật…" : "Đổi mật khẩu"}</PillButton>
        </div>
      </form>
    </Modal>
  );
}
