"use client";

import { useState } from "react";
import { Plus, ShieldCheck, Trash2, Pencil } from "lucide-react";

export interface RoleItem {
  id: string;
  name: string;
  description: string | null;
}

export interface PermissionItem {
  id: string;
  name: string;
  description: string | null;
  feature?: string;
  action?: string;
}

export interface RolePermissionItem {
  id?: string;
  role_id: string;
  permission_id: string;
}

interface RolesTabProps {
  roles: RoleItem[];
  permissions: PermissionItem[];
  rolePermissions: RolePermissionItem[];
  onTogglePermission: (roleId: string, permissionId: string, enabled: boolean) => void;
  onRefresh: () => void;
}

const ROLE_LABELS: Record<string, string> = {
  OWNER: "Chủ sở hữu",
  SUPER_ADMIN: "Chủ sở hữu",
  ADMIN: "Quản trị viên",
  USER: "Thành viên",
};

function formatRoleName(name: string): string {
  return ROLE_LABELS[name.toUpperCase()] || name;
}

export default function RolesTab({
  roles,
  permissions,
  rolePermissions,
  onTogglePermission,
  onRefresh,
}: RolesTabProps) {
  const [roleName, setRoleName] = useState("MODERATION");
  const [roleDescription, setRoleDescription] = useState("");
  const [feature, setFeature] = useState("");
  const [action, setAction] = useState("");
  const [permissionDescription, setPermissionDescription] = useState("");
  const [error, setError] = useState("");

  const submit = async (url: string, method: string, body: object) => {
    const response = await fetch(url, { method, headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
    const data = await response.json().catch(() => ({}));
    if (!response.ok) { setError(data.error || "Không thể lưu cấu hình RBAC."); return false; }
    setError("");
    onRefresh();
    return true;
  };

  const editRole = async (role: RoleItem) => {
    const description = window.prompt(`Mô tả vai trò ${role.name}:`, role.description || "");
    if (description !== null) await submit(`/api/admin/roles/${role.id}`, "PUT", { name: role.name, description });
  };

  const editPermission = async (permission: PermissionItem) => {
    const featureName = window.prompt("Feature:", permission.feature || "");
    if (featureName === null) return;
    const actionName = window.prompt("Action:", permission.action || "");
    if (actionName === null) return;
    const description = window.prompt("Mô tả quyền:", permission.description || "");
    if (description !== null) await submit(`/api/admin/permissions/${permission.id}`, "PUT", { feature: featureName.toUpperCase(), action: actionName.toUpperCase(), description });
  };

  const deleteRole = async (role: RoleItem) => {
    if (window.prompt(`Nhập ${role.name} để xác nhận xóa vai trò:`) !== role.name) return;
    await submit(`/api/admin/roles/${role.id}`, "DELETE", {});
  };

  const deletePermission = async (permission: PermissionItem) => {
    if (!window.confirm(`Xóa quyền ${permission.name}?`)) return;
    await submit(`/api/admin/permissions/${permission.id}`, "DELETE", {});
  };
  const hasPermission = (roleId: string, permissionId: string) =>
    rolePermissions.some((rp) => rp.role_id === roleId && rp.permission_id === permissionId);

  return (
    <div className="space-y-5">
      <div>
        <h2 className="text-xl font-bold text-slate-800">Phân quyền & Cấu hình</h2>
        <p className="text-sm text-slate-500">
          Thiết lập ma trận quyền hạn truy cập và thao tác cho từng nhóm vai trò trên hệ thống
        </p>
      </div>

      {error && <div role="alert" className="rounded-lg bg-rose-50 px-3 py-2 text-sm text-rose-700">{error}</div>}

      <div className="grid gap-4 lg:grid-cols-2">
        <form onSubmit={async (event) => { event.preventDefault(); if (await submit("/api/admin/roles", "POST", { name: roleName, description: roleDescription })) setRoleDescription(""); }} className="space-y-3 rounded-xl border border-slate-200 bg-white p-4">
          <h3 className="text-sm font-semibold">Tạo vai trò</h3>
          <select value={roleName} onChange={(event) => setRoleName(event.target.value)} className="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm">{["SUPER_ADMIN", "ADMIN", "MODERATION", "USER"].map((name) => <option key={name}>{name}</option>)}</select>
          <input value={roleDescription} onChange={(event) => setRoleDescription(event.target.value)} placeholder="Mô tả vai trò" className="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm" />
          <button className="inline-flex items-center gap-1.5 rounded-lg bg-indigo-600 px-3 py-2 text-sm font-medium text-white"><Plus className="h-4 w-4" />Thêm vai trò</button>
        </form>
        <form onSubmit={async (event) => { event.preventDefault(); if (await submit("/api/admin/permissions", "POST", { feature, action, description: permissionDescription })) { setFeature(""); setAction(""); setPermissionDescription(""); } }} className="space-y-3 rounded-xl border border-slate-200 bg-white p-4">
          <h3 className="text-sm font-semibold">Tạo quyền</h3>
          <div className="grid grid-cols-2 gap-2"><input required value={feature} onChange={(event) => setFeature(event.target.value.toUpperCase())} placeholder="Feature (vd. NOTE)" className="rounded-lg border border-slate-200 px-3 py-2 text-sm" /><input required value={action} onChange={(event) => setAction(event.target.value.toUpperCase())} placeholder="Action (vd. READ)" className="rounded-lg border border-slate-200 px-3 py-2 text-sm" /></div>
          <input value={permissionDescription} onChange={(event) => setPermissionDescription(event.target.value)} placeholder="Mô tả quyền" className="w-full rounded-lg border border-slate-200 px-3 py-2 text-sm" />
          <button className="inline-flex items-center gap-1.5 rounded-lg bg-indigo-600 px-3 py-2 text-sm font-medium text-white"><Plus className="h-4 w-4" />Thêm quyền</button>
        </form>
      </div>

      <div className="overflow-hidden rounded-xl border border-slate-200 bg-white">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-3">Danh mục quyền hạn</th>
                {roles.map((r) => (
                  <th key={r.id} className="px-4 py-3 text-center">
                    <div className="inline-flex items-center gap-1.5 font-semibold text-slate-700">
                      <ShieldCheck className="h-4 w-4 text-indigo-600" />
                      {formatRoleName(r.name)}
                      <button type="button" onClick={() => void editRole(r)} title="Sửa vai trò" className="ml-1 text-slate-400 hover:text-indigo-600"><Pencil className="h-3.5 w-3.5" /></button>
                      <button type="button" onClick={() => void deleteRole(r)} title="Xóa vai trò" className="text-slate-400 hover:text-rose-600"><Trash2 className="h-3.5 w-3.5" /></button>
                    </div>
                  </th>
                ))}
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {permissions.length === 0 ? (
                <tr>
                  <td colSpan={roles.length + 1} className="px-4 py-8 text-center text-slate-400">
                    Chưa có danh mục quyền hạn nào được thiết lập.
                  </td>
                </tr>
              ) : (
                permissions.map((p) => (
                  <tr key={p.id} className="hover:bg-slate-50/70">
                    <td className="px-4 py-3">
                      <div className="flex items-center justify-between gap-3"><div className="font-medium text-slate-800">{p.name}</div><div className="flex gap-2"><button type="button" onClick={() => void editPermission(p)} title="Sửa quyền" className="text-slate-400 hover:text-indigo-600"><Pencil className="h-3.5 w-3.5" /></button><button type="button" onClick={() => void deletePermission(p)} title="Xóa quyền" className="text-slate-400 hover:text-rose-600"><Trash2 className="h-3.5 w-3.5" /></button></div></div>
                      {p.description && (
                        <div className="text-xs text-slate-400">{p.description}</div>
                      )}
                    </td>
                    {roles.map((r) => {
                      const checked = hasPermission(r.id, p.id);
                      return (
                        <td key={r.id} className="px-4 py-3 text-center">
                          <input
                            type="checkbox"
                            checked={checked}
                            onChange={(e) => onTogglePermission(r.id, p.id, e.target.checked)}
                            className="h-4 w-4 cursor-pointer rounded border-slate-300 text-indigo-600 focus:ring-indigo-500"
                          />
                        </td>
                      );
                    })}
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
