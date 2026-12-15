"use client";

import { useCallback, useEffect, useState } from "react";
import {
  LayoutDashboard,
  Users,
  FileText,
  ShieldCheck,
  MessageSquare,
  Settings,
  RefreshCw,
  Shield,
  LogOut,
} from "lucide-react";
import OverviewTab, { StatsData } from "@/components/OverviewTab";
import UsersTab, { AdminUser } from "@/components/UsersTab";
import NotesTab, { AdminNote } from "@/components/NotesTab";
import RolesTab, { PermissionItem, RoleItem, RolePermissionItem } from "@/components/RolesTab";
import FeedbacksTab, { FeedbackItem } from "@/components/FeedbacksTab";
import SystemSettingsTab, { SystemData } from "@/components/SystemSettingsTab";

type TabKey = "overview" | "users" | "notes" | "roles" | "feedbacks" | "system";
type AdminSession = { id: string; name: string; email: string; role: string };

export default function AdminDashboardPage() {
  const [activeTab, setActiveTab] = useState<TabKey>("overview");
  const [stats, setStats] = useState<StatsData | null>(null);
  const [users, setUsers] = useState<AdminUser[]>([]);
  const [notes, setNotes] = useState<AdminNote[]>([]);
  const [roles, setRoles] = useState<RoleItem[]>([]);
  const [permissions, setPermissions] = useState<PermissionItem[]>([]);
  const [rolePermissions, setRolePermissions] = useState<RolePermissionItem[]>([]);
  const [feedbacks, setFeedbacks] = useState<FeedbackItem[]>([]);
  const [systemData, setSystemData] = useState<SystemData | null>(null);
  const [loading, setLoading] = useState(false);
  const [session, setSession] = useState<AdminSession | null>(null);
  const [sessionChecked, setSessionChecked] = useState(false);
  const [loginEmail, setLoginEmail] = useState("");
  const [loginPassword, setLoginPassword] = useState("");
  const [loginError, setLoginError] = useState("");
  const [loginLoading, setLoginLoading] = useState(false);
  const [loginMaintenance, setLoginMaintenance] = useState<SystemData | null>(null);

  const loadAll = useCallback(async () => {
    setLoading(true);
    try {
      const [statsRes, usersRes, notesRes, rolesRes, fbRes, sysRes] = await Promise.all([
        fetch("/api/admin/stats"),
        fetch("/api/admin/users"),
        fetch("/api/admin/notes"),
        fetch("/api/admin/roles"),
        fetch("/api/admin/feedbacks"),
        fetch("/api/admin/system"),
      ]);
      if (usersRes.status === 401 || notesRes.status === 401) {
        setSession(null);
        return;
      }
      if (statsRes.ok) setStats(await statsRes.json());
      const usersData = usersRes.ok ? (await usersRes.json()).users || [] : [];
      if (notesRes.ok) {
        const notesData = (await notesRes.json()).notes || [];
        const noteCounts = new Map<string, number>();
        notesData.forEach((note: AdminNote) => {
          if (note.creatorId) noteCounts.set(note.creatorId, (noteCounts.get(note.creatorId) || 0) + 1);
        });
        if (usersRes.ok) setUsers(usersData.map((user: AdminUser) => ({ ...user, noteCount: noteCounts.get(user.id) || 0 })));
        setNotes(notesData.map((note: AdminNote) => {
          const owner = usersData.find((user: AdminUser) => user.id === note.creatorId);
          return { ...note, creatorName: owner?.name ?? null, creatorUsername: owner?.username ?? null };
        }));
      } else if (usersRes.ok) setUsers(usersData);
      if (rolesRes.ok) {
        const rData = await rolesRes.json();
        setRoles(rData.roles || []);
        setPermissions(rData.permissions || []);
        setRolePermissions(rData.rolePermissions || []);
      }
      if (fbRes.ok) {
        const feedbackData = await fbRes.json();
        const feedbackItems = Array.isArray(feedbackData) ? feedbackData : feedbackData.feedbacks || [];
        setFeedbacks(feedbackItems.map((feedback: FeedbackItem) => {
          const owner = usersData.find((user: AdminUser) => user.id === feedback.userId);
          return { ...feedback, userName: owner?.name ?? null, userUsername: owner?.username ?? null };
        }));
      }
      if (sysRes.ok) setSystemData(await sysRes.json());
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    fetch("/api/admin/session")
      .then(async (response) => {
        if (response.ok) {
          setSession(await response.json());
          await loadAll();
        } else {
          const maintenanceResponse = await fetch("/api/admin/login");
          if (maintenanceResponse.ok) setLoginMaintenance(await maintenanceResponse.json());
        }
      })
      .finally(() => setSessionChecked(true));
  }, [loadAll]);

  const handleLogin = async (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setLoginLoading(true);
    setLoginError("");
    try {
      const response = await fetch("/api/admin/login", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ email: loginEmail, password: loginPassword }),
      });
      const result = await response.json();
      if (!response.ok) {
        setLoginError(result.error || "Không thể đăng nhập.");
        return;
      }
      setSession(result.user);
      setLoginPassword("");
      await loadAll();
    } catch {
      setLoginError("Không thể kết nối máy chủ quản trị.");
    } finally {
      setLoginLoading(false);
    }
  };

  const handleLogout = async () => {
    await fetch("/api/admin/session", { method: "DELETE" });
    setSession(null);
    setUsers([]);
    setNotes([]);
  };

  if (!sessionChecked) {
    return <div className="grid min-h-screen place-items-center bg-slate-50 text-sm text-slate-500">Đang kiểm tra phiên quản trị…</div>;
  }

  if (!session) {
    return (
      <main className="grid min-h-screen place-items-center bg-slate-50 p-5 text-slate-900">
        <form onSubmit={handleLogin} className="w-full max-w-md space-y-5 rounded-2xl border border-slate-200 bg-white p-8 shadow-sm">
          <div className="flex items-center gap-3">
            <div className="grid h-11 w-11 place-items-center rounded-xl bg-indigo-600 text-white"><Shield className="h-5 w-5" /></div>
            <div><h1 className="text-xl font-bold">Notes Admin</h1><p className="text-sm text-slate-500">Đăng nhập bằng tài khoản quản trị</p></div>
          </div>
          {loginMaintenance?.enabled && <div className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-900">Hệ thống đang bảo trì. Nhân viên vẫn có thể đăng nhập quản trị.</div>}
          {loginError && <p role="alert" className="rounded-lg bg-rose-50 px-3 py-2 text-sm text-rose-700">{loginError}</p>}
          <label className="block space-y-1.5 text-sm font-medium">Email<input required type="email" autoComplete="username" value={loginEmail} onChange={(event) => setLoginEmail(event.target.value)} className="w-full rounded-lg border border-slate-300 px-3 py-2.5 font-normal outline-none focus:border-indigo-500" /></label>
          <label className="block space-y-1.5 text-sm font-medium">Mật khẩu<input required type="password" autoComplete="current-password" value={loginPassword} onChange={(event) => setLoginPassword(event.target.value)} className="w-full rounded-lg border border-slate-300 px-3 py-2.5 font-normal outline-none focus:border-indigo-500" /></label>
          <button disabled={loginLoading} className="w-full rounded-lg bg-indigo-600 px-4 py-2.5 text-sm font-semibold text-white hover:bg-indigo-700 disabled:opacity-60">{loginLoading ? "Đang đăng nhập…" : "Đăng nhập"}</button>
        </form>
      </main>
    );
  }

  const handleTogglePermission = async (roleId: string, permissionId: string, enabled: boolean) => {
    const res = await fetch("/api/admin/roles", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ roleId, permissionId, enabled }),
    });
    if (res.ok) {
      const data = await res.json();
      setRolePermissions(data.rolePermissions || []);
    } else {
      const data = await res.json().catch(() => ({}));
      window.alert(data.error || "Không thể cập nhật phân quyền.");
    }
  };

  const handleDeleteFeedback = async (id: string) => {
    const response = await fetch(`/api/admin/feedbacks?id=${encodeURIComponent(id)}`, { method: "DELETE" });
    if (!response.ok) {
      const result = await response.json().catch(() => ({}));
      window.alert(result.error || "Không thể xóa phản hồi.");
      return;
    }
    await loadAll();
  };

  const navItems: { key: TabKey; label: string; icon: typeof LayoutDashboard }[] = [
    { key: "overview", label: "Báo cáo thống kê", icon: LayoutDashboard },
    { key: "users", label: "Quản lý người dùng", icon: Users },
    { key: "notes", label: "Quản lý ghi chú", icon: FileText },
    { key: "roles", label: "Phân quyền vai trò", icon: ShieldCheck },
    { key: "feedbacks", label: "Phản hồi người dùng", icon: MessageSquare },
    { key: "system", label: "Cấu hình hệ thống", icon: Settings },
  ];

  return (
    <div className="flex min-h-screen bg-slate-50 text-slate-900">
      <aside className="w-64 shrink-0 border-r border-slate-200 bg-white flex flex-col">
        <div className="border-b border-slate-200 px-5 py-5">
          <div className="flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-indigo-600 text-white">
              <Shield className="h-5 w-5" />
            </div>
            <div>
              <div className="text-sm font-bold text-slate-900">Notes Admin</div>
              <div className="text-xs text-slate-400">Hệ thống quản trị</div>
            </div>
          </div>
        </div>

        <nav className="flex-1 space-y-1 p-3">
          {navItems.filter((item) => session.role === "SUPER_ADMIN" || item.key !== "roles").map((item) => {
            const Icon = item.icon;
            const active = activeTab === item.key;
            return (
              <button
                key={item.key}
                onClick={() => setActiveTab(item.key)}
                className={`flex w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-sm font-medium transition ${
                  active
                    ? "bg-indigo-50 text-indigo-700"
                    : "text-slate-600 hover:bg-slate-100 hover:text-slate-900"
                }`}
              >
                <Icon className="h-4 w-4" />
                {item.label}
              </button>
            );
          })}
        </nav>

        <div className="border-t border-slate-200 p-4">
          <div className="mb-3 truncate text-xs text-slate-500">{session.name} · {session.role}</div>
          <button onClick={handleLogout} className="mb-3 flex w-full items-center justify-center gap-2 rounded-lg border border-slate-200 py-2 text-xs font-medium text-slate-600 hover:bg-slate-50">
            <LogOut className="h-3.5 w-3.5" /> Đăng xuất
          </button>
          <button
            onClick={loadAll}
            disabled={loading}
            className="flex w-full items-center justify-center gap-2 rounded-lg border border-slate-200 py-2 text-xs font-medium text-slate-600 hover:bg-slate-50"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
            Cập nhật dữ liệu
          </button>
        </div>
      </aside>

      <main className="flex-1 p-6 lg:p-8 overflow-y-auto">
        <div className="mx-auto max-w-6xl">
          {activeTab === "overview" && <OverviewTab stats={stats} maintenance={systemData} />}
          {activeTab === "users" && (
            <UsersTab
              users={users}
              onRefresh={loadAll}
              canManage={session.role !== "MODERATION"}
              canHardDelete={session.role === "SUPER_ADMIN"}
              currentUserId={session.id}
            />
          )}
          {activeTab === "notes" && (
            <NotesTab notes={notes} onRefresh={loadAll} canManage={session.role !== "MODERATION"} />
          )}
          {activeTab === "roles" && (
            <RolesTab
              roles={roles}
              permissions={permissions}
              rolePermissions={rolePermissions}
              onTogglePermission={handleTogglePermission}
              onRefresh={loadAll}
            />
          )}
          {activeTab === "feedbacks" && (
            <FeedbacksTab
              feedbacks={feedbacks}
              onDelete={handleDeleteFeedback}
              onRefresh={loadAll}
              canManage={true}
              stats={stats?.feedbacks}
            />
          )}
          {activeTab === "system" && (
            <SystemSettingsTab systemData={systemData} onRefresh={loadAll} canManage={session.role === "SUPER_ADMIN"} />
          )}
        </div>
      </main>
    </div>
  );
}
