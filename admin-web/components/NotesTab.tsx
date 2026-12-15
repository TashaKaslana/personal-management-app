"use client";

import { useState } from "react";
import { Search, Pin, Archive, Trash2, RotateCcw, Users, Tag } from "lucide-react";

export interface AdminNote {
  id: string;
  version: number;
  title: string;
  preview: string;
  pinned: boolean;
  archivedAt: string | null;
  deletedAt: string | null;
  createdAt: string;
  updatedAt: string;
  creatorName: string | null;
  creatorUsername: string | null;
  creatorId?: string | null;
  tagCount: number;
  collaboratorCount: number;
}

export default function NotesTab({
  notes,
  onRefresh,
  canManage,
}: {
  notes: AdminNote[];
  onRefresh: () => void;
  canManage: boolean;
}) {
  const [search, setSearch] = useState("");
  const [statusFilter, setStatusFilter] = useState("all");

  const filtered = notes.filter((n) => {
    const q = search.trim().toLowerCase();
    const matchSearch =
      !q ||
      n.title.toLowerCase().includes(q) ||
      n.preview.toLowerCase().includes(q) ||
      (n.creatorName || "").toLowerCase().includes(q) ||
      (n.creatorUsername || "").toLowerCase().includes(q);

    const isTrashed = n.deletedAt !== null;
    const isArchived = !isTrashed && n.archivedAt !== null;
    const isActive = !isTrashed && !isArchived;

    const matchStatus =
      statusFilter === "all" ||
      (statusFilter === "active" && isActive) ||
      (statusFilter === "pinned" && isActive && n.pinned) ||
      (statusFilter === "archived" && isArchived) ||
      (statusFilter === "trashed" && isTrashed);

    return matchSearch && matchStatus;
  });

  const handleAction = async (note: AdminNote, action: string) => {
    const response = await fetch("/api/admin/notes", {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ id: note.id, action, version: note.version, pinned: !note.pinned }),
    });
    if (!response.ok) {
      const result = await response.json().catch(() => ({}));
      window.alert(result.error || "Không thể cập nhật ghi chú.");
      return;
    }
    onRefresh();
  };

  const handlePermanentDelete = async (note: AdminNote) => {
    if (!confirm(`Xóa vĩnh viễn ghi chú "${note.title}"? Hành động này không thể hoàn tác.`)) return;
    const response = await fetch(`/api/admin/notes?id=${encodeURIComponent(note.id)}`, { method: "DELETE" });
    if (!response.ok) {
      const result = await response.json().catch(() => ({}));
      window.alert(result.error || "Không thể xóa ghi chú.");
      return;
    }
    onRefresh();
  };

  return (
    <div className="space-y-5">
      <div>
        <h2 className="text-xl font-bold text-slate-800">Quản lý ghi chú</h2>
        <p className="text-sm text-slate-500">
          Theo dõi, tìm kiếm và điều phối trạng thái ghi chú trên toàn hệ thống
        </p>
      </div>

      <div className="flex flex-wrap items-center gap-3 rounded-xl border border-slate-200 bg-white p-4">
        <div className="relative flex-1 min-w-[240px]">
          <Search className="absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Tìm theo tiêu đề, nội dung hoặc tác giả..."
            className="w-full rounded-lg border border-slate-200 py-2 pl-9 pr-3 text-sm outline-none focus:border-indigo-500"
          />
        </div>
        <select
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm text-slate-700 outline-none"
        >
          <option value="all">Tất cả trạng thái</option>
          <option value="active">Đang hoạt động</option>
          <option value="pinned">Đã ghim</option>
          <option value="archived">Kho lưu trữ</option>
          <option value="trashed">Thùng rác</option>
        </select>
      </div>

      <div className="overflow-hidden rounded-xl border border-slate-200 bg-white">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-3">Ghi chú</th>
                <th className="px-4 py-3">Tác giả</th>
                <th className="px-4 py-3">Liên kết</th>
                <th className="px-4 py-3">Trạng thái</th>
                <th className="px-4 py-3">Cập nhật</th>
                <th className="px-4 py-3 text-right">Thao tác</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {filtered.length === 0 ? (
                <tr>
                  <td colSpan={6} className="px-4 py-8 text-center text-slate-400">
                    Không có ghi chú nào phù hợp với bộ lọc hiện tại.
                  </td>
                </tr>
              ) : (
                filtered.map((n) => {
                  const isTrashed = n.deletedAt !== null;
                  const isArchived = !isTrashed && n.archivedAt !== null;
                  return (
                    <tr key={n.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3 max-w-xs">
                        <div className="flex items-center gap-1.5 font-semibold text-slate-800 truncate">
                          {n.pinned && <Pin className="h-3.5 w-3.5 shrink-0 text-indigo-600" />}
                          <span className="truncate">{n.title}</span>
                        </div>
                        {n.preview && (
                          <div className="text-xs text-slate-400 truncate mt-0.5">{n.preview}</div>
                        )}
                      </td>
                      <td className="px-4 py-3">
                        <div className="font-medium text-slate-700">{n.creatorName || "Không rõ"}</div>
                        {n.creatorUsername && (
                          <div className="text-xs text-slate-400">@{n.creatorUsername}</div>
                        )}
                      </td>
                      <td className="px-4 py-3">
                        <div className="flex items-center gap-3 text-xs text-slate-500">
                          <span className="inline-flex items-center gap-1" title="Số nhãn gắn kèm">
                            <Tag className="h-3.5 w-3.5" /> {n.tagCount}
                          </span>
                          <span className="inline-flex items-center gap-1" title="Số người cộng tác">
                            <Users className="h-3.5 w-3.5" /> {n.collaboratorCount}
                          </span>
                        </div>
                      </td>
                      <td className="px-4 py-3">
                        {isTrashed ? (
                          <span className="rounded-full bg-rose-50 px-2.5 py-0.5 text-xs font-medium text-rose-700">
                            Thùng rác
                          </span>
                        ) : isArchived ? (
                          <span className="rounded-full bg-amber-50 px-2.5 py-0.5 text-xs font-medium text-amber-700">
                            Lưu trữ
                          </span>
                        ) : (
                          <span className="rounded-full bg-emerald-50 px-2.5 py-0.5 text-xs font-medium text-emerald-700">
                            Hoạt động
                          </span>
                        )}
                      </td>
                      <td className="px-4 py-3 text-xs text-slate-500">
                        {new Date(n.updatedAt).toLocaleString("vi-VN")}
                      </td>
                      <td className="px-4 py-3 text-right">
                        {canManage && <div className="inline-flex items-center gap-1">
                          {!isTrashed && (
                            <>
                              <button
                                onClick={() => handleAction(n, "toggle_pin")}
                                title={n.pinned ? "Bỏ ghim" : "Ghim ghi chú"}
                                className={`rounded-lg p-1.5 hover:bg-slate-100 ${
                                  n.pinned ? "text-indigo-600" : "text-slate-500"
                                }`}
                              >
                                <Pin className="h-4 w-4" />
                              </button>
                              <button
                                onClick={() => handleAction(n, isArchived ? "unarchive" : "archive")}
                                title={isArchived ? "Khôi phục khỏi lưu trữ" : "Chuyển vào lưu trữ"}
                                className="rounded-lg p-1.5 text-slate-500 hover:bg-slate-100 hover:text-amber-600"
                              >
                                <Archive className="h-4 w-4" />
                              </button>
                              <button
                                onClick={() => handleAction(n, "soft_delete")}
                                title="Chuyển vào thùng rác"
                                className="rounded-lg p-1.5 text-slate-500 hover:bg-rose-50 hover:text-rose-600"
                              >
                                <Trash2 className="h-4 w-4" />
                              </button>
                            </>
                          )}
                          {isTrashed && (
                            <>
                              <button
                                onClick={() => handleAction(n, "restore")}
                                title="Khôi phục ghi chú"
                                className="rounded-lg p-1.5 text-slate-500 hover:bg-emerald-50 hover:text-emerald-600"
                              >
                                <RotateCcw className="h-4 w-4" />
                              </button>
                              <button
                                onClick={() => handlePermanentDelete(n)}
                                title="Xóa vĩnh viễn"
                                className="rounded-lg p-1.5 text-rose-500 hover:bg-rose-50"
                              >
                                <Trash2 className="h-4 w-4" />
                              </button>
                            </>
                          )}
                        </div>}
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
