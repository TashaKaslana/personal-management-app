import { NextRequest } from "next/server";
import { backendRequest, requireAdminRole } from "@/lib/backend";

type Role = { id: string; name: string; description: string | null };
type Permission = { id: string; feature: string; action: string; description: string | null };

export async function GET() {
  const denied = await requireAdminRole(["SUPER_ADMIN"]);
  if (denied) return denied;

  const [rolesResponse, permissionsResponse] = await Promise.all([
    backendRequest("/roles"),
    backendRequest("/permissions"),
  ]);
  if (!rolesResponse.ok) return rolesResponse;
  if (!permissionsResponse.ok) return permissionsResponse;
  const roles = (await rolesResponse.json()) as Role[];
  const permissions = (await permissionsResponse.json()) as Permission[];
  const assignments = await Promise.all(roles.map(async (role) => {
    const response = await backendRequest(`/role-permissions/role/${encodeURIComponent(role.id)}/permissions`);
    if (!response.ok) throw new Error("Could not load role permissions");
    const assigned = (await response.json()) as Permission[];
    return assigned.map((permission) => ({ role_id: role.id, permission_id: permission.id }));
  }));

  return Response.json({
    roles,
    permissions: permissions.map((permission) => ({
      id: permission.id,
      name: `${permission.feature} — ${permission.action}`,
      description: permission.description,
      feature: permission.feature,
      action: permission.action,
    })),
    rolePermissions: assignments.flat(),
  });
}

export async function POST(request: NextRequest) {
  const denied = await requireAdminRole(["SUPER_ADMIN"]);
  if (denied) return denied;
  const payload = await request.json();
  const { roleId, permissionId, enabled } = payload;
  if (!roleId && !permissionId) {
    return backendRequest("/roles", { method: "POST", body: JSON.stringify(payload) });
  }
  if (!roleId || !permissionId || typeof enabled !== "boolean") {
    return Response.json({ error: "Dữ liệu phân quyền không hợp lệ." }, { status: 400 });
  }

  const query = `roleId=${encodeURIComponent(roleId)}&permissionId=${encodeURIComponent(permissionId)}`;
  const result = enabled
    ? await backendRequest(`/role-permissions/assign?${query}`, { method: "POST" })
    : await backendRequest(`/role-permissions/remove?${query}`, { method: "DELETE" });
  if (!result.ok) return result;
  const updated = await GET();
  if (!updated.ok) return updated;
  const data = await updated.json();
  return Response.json({ rolePermissions: data.rolePermissions });
}
