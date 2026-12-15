"use client";

import { useMemo, useState } from "react";
import { Smartphone, Trash2 } from "lucide-react";

export interface FeedbackItem {
  id: string;
  userId: string;
  userName: string | null;
  userUsername: string | null;
  feedbackType: string;
  content: string;
  deviceInfo: string | null;
  status: string;
  adminNote: string | null;
  createdAt: string;
  updatedAt: string;
}

const STATUSES = ["OPEN", "IN_REVIEW", "RESOLVED", "CLOSED"];
const TYPES = ["BUG_REPORT", "FEATURE_REQUEST", "UI_SUGGESTION", "OTHER"];

type FeedbackStats = { countByStatus: Record<string, number> };

export default function FeedbacksTab({
  feedbacks,
  onDelete,
  onRefresh,
  canManage,
  stats,
}: {
  feedbacks: FeedbackItem[];
  onDelete: (id: string) => void;
  onRefresh: () => void;
  canManage: boolean;
  stats?: FeedbackStats | null;
}) {
  const [statusFilter, setStatusFilter] = useState("ALL");
  const [typeFilter, setTypeFilter] = useState("ALL");
  const [savingId, setSavingId] = useState<string | null>(null);
  const counts = useMemo(() => stats?.countByStatus ?? Object.fromEntries(STATUSES.map((status) => [status, feedbacks.filter((f) => f.status === status).length])), [feedbacks, stats]);
  const visible = feedbacks.filter((feedback) => (statusFilter === "ALL" || feedback.status === statusFilter) && (typeFilter === "ALL" || feedback.feedbackType === typeFilter));

  const updateFeedback = async (feedback: FeedbackItem, status: string, adminNote: string) => {
    setSavingId(feedback.id);
    try {
      const response = await fetch(`/api/admin/feedbacks/${feedback.id}`, {
        method: "PATCH",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ status, adminNote }),
      });
      const result = await response.json().catch(() => ({}));
      if (!response.ok) window.alert(result.error || "Không thể cập nhật phản hồi.");
      else onRefresh();
    } finally {
      setSavingId(null);
    }
  };

  return (
    <div className="space-y-5">
      <header><h2 className="text-xl font-bold text-slate-800">Điều phối phản hồi</h2><p className="mt-1 text-sm text-slate-500">Theo dõi báo lỗi, đề xuất và trạng thái xử lý. Người gửi sẽ được thông báo khi trạng thái thay đổi.</p></header>

      <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">{STATUSES.map((status) => <button key={status} onClick={() => setStatusFilter(statusFilter === status ? "ALL" : status)} className={`rounded-xl border p-3 text-left ${statusFilter === status ? "border-indigo-300 bg-indigo-50" : "border-slate-200 bg-white"}`}><div className="text-xs text-slate-500">{status.replaceAll("_", " ")}</div><div className="mt-1 text-xl font-bold">{counts[status] || 0}</div></button>)}</div>

      <div className="flex flex-wrap gap-3 rounded-xl border border-slate-200 bg-white p-3">
        <select value={statusFilter} onChange={(event) => setStatusFilter(event.target.value)} className="rounded-lg border border-slate-200 px-3 py-2 text-sm"><option value="ALL">Tất cả trạng thái</option>{STATUSES.map((status) => <option key={status} value={status}>{status.replaceAll("_", " ")}</option>)}</select>
        <select value={typeFilter} onChange={(event) => setTypeFilter(event.target.value)} className="rounded-lg border border-slate-200 px-3 py-2 text-sm"><option value="ALL">Tất cả loại</option>{TYPES.map((type) => <option key={type} value={type}>{type.replaceAll("_", " ")}</option>)}</select>
        <span className="self-center text-xs text-slate-500">{visible.length} phản hồi</span>
      </div>

      {visible.length === 0 ? <div className="rounded-xl border border-slate-200 bg-white p-10 text-center text-slate-400">Không có phản hồi phù hợp bộ lọc.</div> : <div className="space-y-3">{visible.map((feedback) => <FeedbackCard key={feedback.id} feedback={feedback} canManage={canManage} saving={savingId === feedback.id} onUpdate={updateFeedback} onDelete={onDelete} />)}</div>}
    </div>
  );
}

function FeedbackCard({ feedback, canManage, saving, onUpdate, onDelete }: {
  feedback: FeedbackItem;
  canManage: boolean;
  saving: boolean;
  onUpdate: (feedback: FeedbackItem, status: string, adminNote: string) => void;
  onDelete: (id: string) => void;
}) {
  const [status, setStatus] = useState(feedback.status);
  const [adminNote, setAdminNote] = useState(feedback.adminNote || "");

  return <article className="rounded-xl border border-slate-200 bg-white p-5">
    <div className="flex flex-wrap items-start justify-between gap-4">
      <div className="min-w-0 flex-1 space-y-2">
        <div className="flex flex-wrap items-center gap-2"><span className="rounded-md bg-indigo-50 px-2 py-0.5 text-xs font-semibold text-indigo-700">{feedback.feedbackType.replaceAll("_", " ")}</span><span className="text-sm font-semibold text-slate-800">{feedback.userName || feedback.userId || "Người dùng"}</span>{feedback.userUsername && <span className="text-xs text-slate-400">@{feedback.userUsername}</span>}<time className="text-xs text-slate-400">{new Date(feedback.createdAt).toLocaleString("vi-VN")}</time></div>
        <p className="whitespace-pre-wrap break-words text-sm text-slate-700">{feedback.content}</p>
        {feedback.deviceInfo && <div className="inline-flex items-center gap-1.5 rounded-lg bg-slate-50 px-2.5 py-1 text-xs text-slate-500"><Smartphone className="h-3.5 w-3.5" />{feedback.deviceInfo}</div>}
      </div>
      {canManage && <button onClick={() => onDelete(feedback.id)} title="Xóa phản hồi" className="rounded-lg p-1.5 text-slate-400 hover:bg-rose-50 hover:text-rose-600"><Trash2 className="h-4 w-4" /></button>}
    </div>

    {canManage && <div className="mt-4 grid gap-3 border-t border-slate-100 pt-4 md:grid-cols-[180px_1fr_auto]">
      <select value={status} onChange={(event) => setStatus(event.target.value)} className="rounded-lg border border-slate-200 px-3 py-2 text-sm">{STATUSES.map((option) => <option key={option}>{option}</option>)}</select>
      <input maxLength={5000} value={adminNote} onChange={(event) => setAdminNote(event.target.value)} placeholder="Ghi chú xử lý (không bắt buộc)" className="rounded-lg border border-slate-200 px-3 py-2 text-sm" />
      <button disabled={saving || (status === feedback.status && adminNote === (feedback.adminNote || ""))} onClick={() => onUpdate(feedback, status, adminNote)} className="rounded-lg bg-indigo-600 px-3 py-2 text-sm font-medium text-white disabled:opacity-50">{saving ? "Đang lưu…" : "Cập nhật"}</button>
    </div>}
    {feedback.adminNote && <details className="mt-3 text-sm"><summary className="cursor-pointer text-xs text-slate-500">Ghi chú quản trị</summary><p className="mt-2 whitespace-pre-wrap text-slate-700">{feedback.adminNote}</p></details>}
  </article>;
}
