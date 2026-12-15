import { NextRequest } from "next/server";
import { backendRequest, requireAdminRole } from "@/lib/backend";

type Context = { params: Promise<{ id: string }> };

export async function PATCH(request: NextRequest, context: Context) {
  const denied = await requireAdminRole();
  if (denied) return denied;
  const { id } = await context.params;
  const body = await request.json();
  return backendRequest(`/feedbacks/${encodeURIComponent(id)}/status`, {
    method: "PATCH",
    body: JSON.stringify({ status: body.status, adminNote: body.adminNote }),
  });
}
