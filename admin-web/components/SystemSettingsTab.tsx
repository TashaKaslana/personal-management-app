"use client";

import { useEffect, useState } from "react";
import { CheckCircle2, Clock3, ShieldAlert, Wrench } from "lucide-react";

export interface SystemData {
  enabled: boolean;
  message: string | null;
  estimatedEndAt: string | null;
  updatedAt: string | null;
  updatedBy: string | null;
}

export default function SystemSettingsTab({
  systemData,
  onRefresh,
  canManage,
}: {
  systemData: SystemData | null;
  onRefresh: () => void;
  canManage: boolean;
}) {
  const [enabled, setEnabled] = useState(false);
  const [message, setMessage] = useState("");
  const [estimatedEndAt, setEstimatedEndAt] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [saved, setSaved] = useState(false);

  useEffect(() => {
    setEnabled(systemData?.enabled ?? false);
    setMessage(systemData?.message ?? "");
    setEstimatedEndAt(systemData?.estimatedEndAt ? new Date(systemData.estimatedEndAt).toISOString().slice(0, 16) : "");
  }, [systemData]);

  const save = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!canManage) return;
    if (enabled && !systemData?.enabled && !window.confirm("Bật bảo trì sẽ tạm chặn người dùng thường truy cập. Tiếp tục?")) return;
    setSaving(true);
    setSaved(false);
    setError("");
    try {
      const response = await fetch("/api/admin/system", {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ enabled, message: message || null, estimatedEndAt: estimatedEndAt ? new Date(estimatedEndAt).toISOString() : null }),
      });
      const result = await response.json().catch(() => ({}));
      if (!response.ok) setError(result.error || "Không lưu được trạng thái bảo trì.");
      else { setSaved(true); onRefresh(); }
    } catch {
      setError("Không thể kết nối backend.");
    } finally {
      setSaving(false);
    }
  };

  return <div className="space-y-5">
    <header><h2 className="text-xl font-bold text-slate-800">Bảo trì hệ thống</h2><p className="mt-1 text-sm text-slate-500">Theo dõi và điều khiển trạng thái bảo trì toàn hệ thống.</p></header>
    <section className={`rounded-2xl border p-6 ${systemData?.enabled ? "border-amber-200 bg-amber-50" : "border-emerald-200 bg-emerald-50"}`}>
      <div className="flex items-start gap-4"><div className={`rounded-xl p-3 ${systemData?.enabled ? "bg-amber-100 text-amber-700" : "bg-emerald-100 text-emerald-700"}`}>{systemData?.enabled ? <Wrench className="h-6 w-6" /> : <CheckCircle2 className="h-6 w-6" />}</div><div><div className="text-lg font-bold">{systemData?.enabled ? "Đang bảo trì" : "Hệ thống đang hoạt động"}</div><p className="mt-1 text-sm text-slate-600">{systemData?.message || "Không có thông báo bảo trì."}</p>{systemData?.estimatedEndAt && <p className="mt-2 flex items-center gap-1.5 text-xs text-slate-500"><Clock3 className="h-3.5 w-3.5" />Dự kiến kết thúc {new Date(systemData.estimatedEndAt).toLocaleString("vi-VN")}</p>}</div></div>
    </section>

    <form onSubmit={save} className="space-y-5 rounded-xl border border-slate-200 bg-white p-6">
      <div className="flex items-start justify-between gap-4"><div><label htmlFor="maintenance-enabled" className="text-sm font-semibold text-slate-800">Bật chế độ bảo trì</label><p className="mt-1 text-xs text-slate-500">Tài khoản nhân viên vẫn truy cập được; người dùng thông thường sẽ thấy thông báo tạm ngưng.</p></div><input id="maintenance-enabled" type="checkbox" checked={enabled} disabled={!canManage} onChange={(event) => setEnabled(event.target.checked)} className="mt-1 h-5 w-5 accent-indigo-600 disabled:opacity-50" /></div>
      <label className="block space-y-1.5 text-sm font-medium text-slate-700">Thông báo<textarea rows={4} maxLength={2000} value={message} disabled={!canManage} onChange={(event) => setMessage(event.target.value)} className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm font-normal outline-none focus:border-indigo-500 disabled:bg-slate-50" placeholder="Thông báo hiển thị cho người dùng khi bảo trì…" /></label>
      <label className="block space-y-1.5 text-sm font-medium text-slate-700">Thời gian dự kiến kết thúc<input type="datetime-local" value={estimatedEndAt} disabled={!canManage} onChange={(event) => setEstimatedEndAt(event.target.value)} className="block rounded-lg border border-slate-300 px-3 py-2 text-sm font-normal outline-none focus:border-indigo-500 disabled:bg-slate-50" /></label>
      {systemData?.updatedAt && <p className="text-xs text-slate-500">Cập nhật lần cuối: {new Date(systemData.updatedAt).toLocaleString("vi-VN")}{systemData.updatedBy ? ` · ${systemData.updatedBy}` : ""}</p>}
      {error && <p role="alert" className="rounded-lg bg-rose-50 px-3 py-2 text-sm text-rose-700">{error}</p>}
      <div className="flex items-center justify-end gap-3">{saved && <span className="text-sm text-emerald-700">Đã lưu</span>}{!canManage && <span className="inline-flex items-center gap-1.5 text-xs text-slate-500"><ShieldAlert className="h-4 w-4" />Chỉ SUPER_ADMIN được thay đổi</span>}{canManage && <button disabled={saving} className="rounded-lg bg-indigo-600 px-4 py-2 text-sm font-semibold text-white hover:bg-indigo-700 disabled:opacity-60">{saving ? "Đang lưu…" : "Lưu trạng thái"}</button>}</div>
    </form>
  </div>;
}
