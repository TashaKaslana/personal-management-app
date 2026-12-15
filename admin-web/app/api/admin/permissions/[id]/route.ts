import { NextRequest } from "next/server";
import { backendRequest, requireAdminRole } from "@/lib/backend";

type Context = { params: Promise<{ id: string }> };

export async function PUT(request: NextRequest, context: Context) {
  const denied = await requireAdminRole(["SUPER_ADMIN"]);
  if (denied) return denied;
  const { id } = await context.params;
  return backendRequest(`/permissions/${encodeURIComponent(id)}`, { method: "PUT", body: JSON.stringify(await request.json()) });
}

export async function DELETE(_request: NextRequest, context: Context) {
  const denied = await requireAdminRole(["SUPER_ADMIN"]);
  if (denied) return denied;
  const { id } = await context.params;
  return backendRequest(`/permissions/${encodeURIComponent(id)}`, { method: "DELETE" });
}
