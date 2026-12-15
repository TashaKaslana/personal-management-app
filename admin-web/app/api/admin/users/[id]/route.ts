import { NextRequest } from "next/server";
import { backendRequest, requireAdminRole } from "@/lib/backend";

type Context = { params: Promise<{ id: string }> };

export async function PATCH(request: NextRequest, context: Context) {
  const denied = await requireAdminRole(["SUPER_ADMIN", "ADMIN"]);
  if (denied) return denied;
  const { id } = await context.params;
  const body = await request.json();

  if (typeof body.locked === "boolean") {
    return body.locked
      ? backendRequest(`/users/${encodeURIComponent(id)}`, { method: "DELETE" })
      : backendRequest(`/users/${encodeURIComponent(id)}/restore`, { method: "PUT" });
  }

  const { name, username, email, role } = body;
  if (["ADMIN", "SUPER_ADMIN"].includes(String(role || "").toUpperCase())) {
    const ownerOnly = await requireAdminRole(["SUPER_ADMIN"]);
    if (ownerOnly) return ownerOnly;
  }
  const profileResponse = await backendRequest(`/users/${encodeURIComponent(id)}`, {
    method: "PUT",
    body: JSON.stringify({ name, username, email }),
  });
  if (!profileResponse.ok) return profileResponse;

  if (role) {
    const roleResponse = await backendRequest(
      `/users/${encodeURIComponent(id)}/roles/${encodeURIComponent(String(role).toUpperCase())}`,
      { method: "PUT" },
    );
    if (!roleResponse.ok) return roleResponse;
    return roleResponse;
  }
  return profileResponse;
}

export async function DELETE(_request: NextRequest, context: Context) {
  const denied = await requireAdminRole(["SUPER_ADMIN"]);
  if (denied) return denied;
  const { id } = await context.params;
  return backendRequest(`/users/${encodeURIComponent(id)}/hard`, { method: "DELETE" });
}
