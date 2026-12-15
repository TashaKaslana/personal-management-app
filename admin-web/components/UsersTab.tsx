"use client";

import { useState } from "react";
import { Plus, Search, Lock, Unlock, Pencil, Trash2, X } from "lucide-react";

export interface AdminUser {
  id: string;
  name: string;
  username: string;
  email: string;
  role: string;
  created_at: string;
  updated_at: string;
  deleted_at: string | null;
  noteCount: number;
}

interface UsersTabProps {
  users: AdminUser[];
  onRefresh: () => void;
  canManage: boolean;
  canHardDelete: boolean;
  currentUserId: string;
}

const ROLE_LABELS: Record<string, string> = {
  super_admin: "Chủ sở hữu",
  owner: "Chủ sở hữu",
  admin: "Quản trị viên",
  user: "Thành viên",
};

function getRoleLabel(role: string): string {
  return ROLE_LABELS[role.toLowerCase()] || role;
}

export default function UsersTab({ users, onRefresh, canManage, canHardDelete, currentUserId }: UsersTabProps) {
  const [search, setSearch] = useState("");
  const [roleFilter, setRoleFilter] = useState("all");
  const [statusFilter, setStatusFilter] = useState("all");

  const [modalOpen, setModalOpen] = useState(false);
  const [editingUser, setEditingUser] = useState<AdminUser | null>(null);
  const [formName, setFormName] = useState("");
  const [formUsername, setFormUsername] = useState("");
  const [formEmail, setFormEmail] = useState("");
  const [formPassword, setFormPassword] = useState("");
  const [formRole, setFormRole] = useState("user");
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const filtered = users.filter((u) => {
    const q = search.trim().toLowerCase();
    const matchSearch =
      !q ||
      u.name.toLowerCase().includes(q) ||
      u.username.toLowerCase().includes(q) ||
      u.email.toLowerCase().includes(q);
    const normalizedRole = u.role.toLowerCase() === "owner" ? "super_admin" : u.role.toLowerCase();
    const matchRole = roleFilter === "all" || normalizedRole === roleFilter;
    const isLocked = u.deleted_at !== null;
    const matchStatus =
      statusFilter === "all" ||
      (statusFilter === "active" && !isLocked) ||
      (statusFilter === "locked" && isLocked);
    return matchSearch && matchRole && matchStatus;
  });

  const openCreate = () => {
    setEditingUser(null);
    setFormName("");
    setFormUsername("");
    setFormEmail("");
    setFormPassword("");
    setFormRole("user");
    setErrorMsg(null);
    setModalOpen(true);
  };

  const openEdit = (u: AdminUser) => {
    setEditingUser(u);
    setFormName(u.name);
    setFormUsername(u.username);
    setFormEmail(u.email);
    setFormPassword("");
    setFormRole(u.role.toLowerCase() === "owner" ? "super_admin" : u.role.toLowerCase());
    setErrorMsg(null);
    setModalOpen(true);
  };

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    setErrorMsg(null);
    try {
      const url = editingUser ? `/api/admin/users/${editingUser.id}` : "/api/admin/users";
      const method = editingUser ? "PATCH" : "POST";
      const payload = editingUser
        ? { name: formName, username: formUsername, email: formEmail, role: formRole.toUpperCase() }
        : { name: formName, username: formUsername, email: formEmail, password: formPassword, role: formRole.toUpperCase() };

      const res = await fetch(url, {
        method,
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      const data = await res.json();
      if (!res.ok) {
        setErrorMsg(data.error || "Có lỗi xảy ra.");
      } else {
        setModalOpen(false);
        onRefresh();
      }
    } catch {
      setErrorMsg("Không thể kết nối đến máy chủ.");
    } finally {
      setSaving(false);
    }
  };

  const toggleLock = async (u: AdminUser) => {
    const locked = u.deleted_at === null;
    const response = await fetch(`/api/admin/users/${u.id}`, {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ locked }),
    });
    if (!response.ok) {
      const data = await response.json().catch(() => ({}));
      window.alert(data.error || "Could not update user status.");
      return;
    }
    onRefresh();
  };

  const handleDelete = async (u: AdminUser) => {
    const confirmation = window.prompt(`To permanently delete ${u.email}, enter the email exactly:`);
    if (confirmation !== u.email) return;
    const response = await fetch(`/api/admin/users/${u.id}`, { method: "DELETE" });
    if (!response.ok) {
      const data = await response.json().catch(() => ({}));
      window.alert(data.error || "Could not permanently delete user.");
      return;
    }
    onRefresh();
  };

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-xl font-bold text-slate-800">Quản lý người dùng</h2>
          <p className="text-sm text-slate-500">Thêm, sửa, xóa, khóa/mở khóa và phân quyền tài khoản</p>
        </div>
        {canManage && <button
          onClick={openCreate}
          className="inline-flex items-center gap-2 rounded-lg bg-indigo-600 px-4 py-2 text-sm font-medium text-white hover:bg-indigo-700 transition"
        >
          <Plus className="h-4 w-4" />
          Thêm người dùng
        </button>}
      </div>

      <div className="flex flex-wrap items-center gap-3 rounded-xl border border-slate-200 bg-white p-4">
        <div className="relative flex-1 min-w-[220px]">
          <Search className="absolute left-3 top-2.5 h-4 w-4 text-slate-400" />
          <input
            type="text"
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            placeholder="Tìm theo họ tên hoặc tên đăng nhập..."
            className="w-full rounded-lg border border-slate-200 py-2 pl-9 pr-3 text-sm outline-none focus:border-indigo-500"
          />
        </div>
        <select
          value={roleFilter}
          onChange={(e) => setRoleFilter(e.target.value)}
          className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm text-slate-700 outline-none"
        >
          <option value="all">Tất cả vai trò</option>
          <option value="super_admin">Chủ sở hữu</option>
          <option value="admin">Quản trị viên</option>
          <option value="user">Thành viên</option>
          <option value="moderation">MODERATION</option>
        </select>
        <select
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          className="rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm text-slate-700 outline-none"
        >
          <option value="all">Tất cả trạng thái</option>
          <option value="active">Đang hoạt động</option>
          <option value="locked">Đã khóa</option>
        </select>
      </div>

      <div className="overflow-hidden rounded-xl border border-slate-200 bg-white">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-3">Người dùng</th>
                <th className="px-4 py-3">Vai trò</th>
                <th className="px-4 py-3">Ghi chú</th>
                <th className="px-4 py-3">Trạng thái</th>
                <th className="px-4 py-3 text-right">Thao tác</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {filtered.length === 0 ? (
                <tr>
                  <td colSpan={5} className="px-4 py-8 text-center text-slate-400">
                    Không tìm thấy người dùng nào phù hợp.
                  </td>
                </tr>
              ) : (
                filtered.map((u) => {
                  const isLocked = u.deleted_at !== null;
                  const roleKey = u.role.toLowerCase();
                  return (
                    <tr key={u.id} className="hover:bg-slate-50/70">
                      <td className="px-4 py-3">
                        <div className="font-semibold text-slate-800">{u.name}</div>
                        <div className="text-xs text-slate-400">@{u.username}</div>
                        <div className="text-xs text-slate-400">{u.email}</div>
                      </td>
                      <td className="px-4 py-3">
                        <span
                          className={`inline-block rounded-md px-2.5 py-0.5 text-xs font-medium ${
                            roleKey === "super_admin" || roleKey === "owner"
                              ? "bg-purple-50 text-purple-700"
                              : roleKey === "admin"
                              ? "bg-indigo-50 text-indigo-700"
                              : "bg-slate-100 text-slate-700"
                          }`}
                        >
                          {getRoleLabel(u.role)}
                        </span>
                      </td>
                      <td className="px-4 py-3 font-medium text-slate-700">{u.noteCount}</td>
                      <td className="px-4 py-3">
                        {isLocked ? (
                          <span className="inline-flex items-center gap-1 rounded-full bg-rose-50 px-2.5 py-0.5 text-xs font-medium text-rose-700">
                            Đã khóa
                          </span>
                        ) : (
                          <span className="inline-flex items-center gap-1 rounded-full bg-emerald-50 px-2.5 py-0.5 text-xs font-medium text-emerald-700">
                            Hoạt động
                          </span>
                        )}
                      </td>
                      <td className="px-4 py-3 text-right">
                        <div className="inline-flex items-center gap-1">
                          {canManage && <button
                            onClick={() => openEdit(u)}
                            title="Chỉnh sửa"
                            className="rounded-lg p-1.5 text-slate-500 hover:bg-slate-100 hover:text-indigo-600"
                          >
                            <Pencil className="h-4 w-4" />
                          </button>}
                          {canManage && u.id !== currentUserId && (canHardDelete || !["admin", "super_admin", "owner"].includes(roleKey)) && <button
                            onClick={() => toggleLock(u)}
                            title={isLocked ? "Mở khóa tài khoản" : "Khóa tài khoản"}
                            className="rounded-lg p-1.5 text-slate-500 hover:bg-slate-100 hover:text-amber-600"
                          >
                            {isLocked ? <Unlock className="h-4 w-4" /> : <Lock className="h-4 w-4" />}
                          </button>}
                          {canHardDelete && u.id !== currentUserId && <button
                            onClick={() => handleDelete(u)}
                            title="Xóa vĩnh viễn"
                            className="rounded-lg p-1.5 text-slate-500 hover:bg-rose-50 hover:text-rose-600"
                          >
                            <Trash2 className="h-4 w-4" />
                          </button>}
                        </div>
                      </td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
      </div>

      {modalOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4">
          <div className="w-full max-w-md rounded-2xl bg-white p-6 shadow-xl">
            <div className="flex items-center justify-between mb-4">
              <h3 className="text-lg font-bold text-slate-800">
                {editingUser ? "Chỉnh sửa người dùng" : "Thêm người dùng mới"}
              </h3>
              <button onClick={() => setModalOpen(false)} className="text-slate-400 hover:text-slate-600">
                <X className="h-5 w-5" />
              </button>
            </div>

            {errorMsg && (
              <div className="mb-3 rounded-lg bg-rose-50 px-3 py-2 text-sm text-rose-700">{errorMsg}</div>
            )}

            <form onSubmit={handleSave} className="space-y-3">
              <div>
                <label className="block text-xs font-medium text-slate-600 mb-1">Họ và tên</label>
                <input
                  required
                  value={formName}
                  onChange={(e) => setFormName(e.target.value)}
                  className="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm outline-none focus:border-indigo-500"
                />
              </div>
              <div>
                <label className="block text-xs font-medium text-slate-600 mb-1">Tên đăng nhập</label>
                <input
                  required
                  value={formUsername}
                  onChange={(e) => setFormUsername(e.target.value)}
                  className="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm outline-none focus:border-indigo-500"
                />
              </div>
              <div>
                <label className="mb-1 block text-xs font-medium text-slate-600">Email</label>
                <input required type="email" value={formEmail} onChange={(e) => setFormEmail(e.target.value)} className="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm outline-none focus:border-indigo-500" />
              </div>
              {!editingUser && (
                <div>
                  <label className="block text-xs font-medium text-slate-600 mb-1">Mật khẩu</label>
                  <input
                    required
                    type="password"
                    value={formPassword}
                    onChange={(e) => setFormPassword(e.target.value)}
                    className="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm outline-none focus:border-indigo-500"
                  />
                </div>
              )}
              <div>
                <label className="block text-xs font-medium text-slate-600 mb-1">Vai trò</label>
                <select
                  value={formRole}
                  disabled={Boolean(editingUser && (editingUser.id === currentUserId || editingUser.deleted_at || (!canHardDelete && ["admin", "super_admin", "owner"].includes(editingUser.role.toLowerCase()))))}
                  onChange={(e) => setFormRole(e.target.value)}
                  className="w-full rounded-lg border border-slate-200 bg-white px-3 py-2 text-sm outline-none focus:border-indigo-500"
                >
                  {editingUser && !canHardDelete && ["admin", "super_admin", "owner"].includes(editingUser.role.toLowerCase()) && <option value={editingUser.role}>{editingUser.role.toUpperCase()}</option>}
                  <option value="user">Thành viên</option>
                  <option value="moderation">MODERATION</option>
                  {canHardDelete && <><option value="admin">Admin</option><option value="super_admin">Super admin</option></>}
                </select>
              </div>
              <div className="flex justify-end gap-2 pt-3">
                <button
                  type="button"
                  onClick={() => setModalOpen(false)}
                  className="rounded-lg border border-slate-200 px-4 py-2 text-sm font-medium text-slate-600 hover:bg-slate-50"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={saving}
                  className="rounded-lg bg-indigo-600 px-4 py-2 text-sm font-medium text-white hover:bg-indigo-700 disabled:opacity-60"
                >
                  {saving ? "Đang lưu..." : "Lưu thông tin"}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
