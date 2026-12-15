"use client";

import { Activity, Database, FileText, MessageSquare, ShieldAlert, Users, Wrench, Download } from "lucide-react";

export interface StatsData {
  users: {
    totalUsers: number;
    activeUsers: number;
    deletedUsers: number;
    newUsersLast7Days: number;
    newUsersLast30Days: number;
    usersByRole: Record<string, number>;
  };
  notes: { totalNotes: number; activeNotes: number; newNotesLast7Days: number };
  media: { totalMediaAssets: number; totalStorageBytes: number };
  feedbacks: {
    totalCount: number;
    uniqueUsersCount: number;
    last7DaysCount: number;
    last30DaysCount: number;
    countByStatus: Record<string, number>;
    countByType: Record<string, number>;
  };
}

export interface MaintenanceBannerData {
  enabled: boolean;
  message: string | null;
  estimatedEndAt: string | null;
  updatedAt: string | null;
}

function formatBytes(bytes: number) {
  if (!bytes) return "0 B";
  const unit = Math.min(3, Math.floor(Math.log(bytes) / Math.log(1024)));
  return `${(bytes / 1024 ** unit).toFixed(unit ? 1 : 0)} ${["B", "KB", "MB", "GB"][unit]}`;
}

export default function OverviewTab({
  stats,
  maintenance,
}: {
  stats: StatsData | null;
  maintenance: MaintenanceBannerData | null;
}) {
  if (!stats) return <div className="p-8 text-center text-slate-500">Đang tải thống kê…</div>;

  const exportJson = () => {
    const blob = new Blob([JSON.stringify(stats, null, 2)], { type: "application/json" });
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement("a");
    anchor.href = url;
    anchor.download = `admin-overview-${new Date().toISOString().slice(0, 10)}.json`;
    anchor.click();
    URL.revokeObjectURL(url);
  };

  const cards = [
    { label: "Tài khoản", value: stats.users.totalUsers, detail: `${stats.users.activeUsers} hoạt động · ${stats.users.deletedUsers} đã xóa · +${stats.users.newUsersLast7Days} tuần này`, icon: Users, color: "text-blue-600 bg-blue-50" },
    { label: "Ghi chú", value: stats.notes.totalNotes, detail: `${stats.notes.activeNotes} đang hoạt động · +${stats.notes.newNotesLast7Days} tuần này`, icon: FileText, color: "text-indigo-600 bg-indigo-50" },
    { label: "Dung lượng media", value: formatBytes(stats.media.totalStorageBytes), detail: `${stats.media.totalMediaAssets} tệp đang lưu`, icon: Database, color: "text-emerald-600 bg-emerald-50" },
    { label: "Phản hồi", value: stats.feedbacks.totalCount, detail: `${stats.feedbacks.countByStatus.OPEN || 0} đang mở · ${stats.feedbacks.last7DaysCount} tuần này`, icon: MessageSquare, color: "text-amber-600 bg-amber-50" },
  ];

  return (
    <div className="space-y-6">
      {maintenance?.enabled && (
        <div className="flex gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-amber-950">
          <Wrench className="mt-0.5 h-5 w-5 shrink-0" />
          <div><div className="font-semibold">Đang bật chế độ bảo trì</div><p className="mt-1 text-sm">{maintenance.message || "Người dùng thông thường đang bị tạm chặn truy cập."}</p>{maintenance.estimatedEndAt && <p className="mt-1 text-xs">Dự kiến kết thúc: {new Date(maintenance.estimatedEndAt).toLocaleString("vi-VN")}</p>}</div>
        </div>
      )}

      <div className="flex items-start justify-between gap-3">
        <div><h2 className="text-xl font-bold text-slate-800">Tổng quan hệ thống</h2><p className="mt-1 text-sm text-slate-500">Số liệu vận hành được tải trực tiếp từ backend.</p></div>
        <button onClick={exportJson} className="inline-flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50"><Download className="h-4 w-4" />Xuất JSON</button>
      </div>

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {cards.map((card) => {
          const Icon = card.icon;
          return <article key={card.label} className="rounded-xl border border-slate-200 bg-white p-5"><div className="flex items-center justify-between"><span className="text-sm font-medium text-slate-500">{card.label}</span><span className={`rounded-lg p-2 ${card.color}`}><Icon className="h-4 w-4" /></span></div><div className="mt-3 text-2xl font-bold text-slate-900">{card.value.toLocaleString("vi-VN")}</div><div className="mt-1 text-xs text-slate-500">{card.detail}</div></article>;
        })}
      </div>

      <div className="grid gap-4 lg:grid-cols-3">
        <section className="rounded-xl border border-slate-200 bg-white p-5"><h3 className="mb-4 flex items-center gap-2 text-sm font-semibold text-slate-800"><ShieldAlert className="h-4 w-4 text-indigo-600" />Người dùng theo vai trò</h3><div className="space-y-3">{Object.entries(stats.users.usersByRole).map(([role, count]) => <div key={role}><div className="mb-1 flex justify-between text-xs"><span>{role}</span><span className="font-semibold">{count}</span></div><div className="h-2 rounded-full bg-slate-100"><div className="h-full rounded-full bg-indigo-500" style={{ width: `${stats.users.totalUsers ? Math.max(2, count / stats.users.totalUsers * 100) : 0}%` }} /></div></div>)}</div></section>
        <section className="rounded-xl border border-slate-200 bg-white p-5"><h3 className="mb-4 flex items-center gap-2 text-sm font-semibold text-slate-800"><Activity className="h-4 w-4 text-emerald-600" />Trạng thái phản hồi</h3><div className="space-y-2">{Object.entries(stats.feedbacks.countByStatus).map(([status, count]) => <div key={status} className="flex justify-between rounded-lg bg-slate-50 px-3 py-2 text-sm"><span>{status.replaceAll("_", " ")}</span><strong>{count}</strong></div>)}</div></section>
        <section className="rounded-xl border border-slate-200 bg-white p-5"><h3 className="mb-4 text-sm font-semibold text-slate-800">Phản hồi theo loại</h3><div className="space-y-2">{Object.entries(stats.feedbacks.countByType).map(([type, count]) => <div key={type} className="flex justify-between rounded-lg bg-slate-50 px-3 py-2 text-sm"><span>{type.replaceAll("_", " ")}</span><strong>{count}</strong></div>)}</div></section>
      </div>

      <section className="rounded-xl border border-slate-200 bg-white p-5"><h3 className="text-sm font-semibold text-slate-800">Tăng trưởng gần đây</h3><div className="mt-3 grid gap-3 sm:grid-cols-3"><div className="rounded-lg bg-slate-50 p-4"><div className="text-xs text-slate-500">Người dùng mới · 7 ngày</div><div className="mt-1 text-xl font-bold">+{stats.users.newUsersLast7Days}</div></div><div className="rounded-lg bg-slate-50 p-4"><div className="text-xs text-slate-500">Người dùng mới · 30 ngày</div><div className="mt-1 text-xl font-bold">+{stats.users.newUsersLast30Days}</div></div><div className="rounded-lg bg-slate-50 p-4"><div className="text-xs text-slate-500">Ghi chú mới · 7 ngày</div><div className="mt-1 text-xl font-bold">+{stats.notes.newNotesLast7Days}</div></div></div></section>
    </div>
  );
}
