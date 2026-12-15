import { NextRequest } from "next/server";
import { backendRequest, requireAdminRole } from "@/lib/backend";

export async function GET(request: NextRequest) {
  const denied = await requireAdminRole();
  if (denied) return denied;
  const query = new URLSearchParams({ page: "0", size: "200", sort: "createdAt,desc" });
  for (const key of ["status", "feedbackType"] as const) {
    const value = request.nextUrl.searchParams.get(key);
    if (value) query.set(key, value);
  }
  return backendRequest(`/feedbacks?${query.toString()}`);
}

export async function DELETE(request: NextRequest) {
  const denied = await requireAdminRole();
  if (denied) return denied;
  const id = request.nextUrl.searchParams.get("id");
  if (!id) return Response.json({ error: "Thiếu mã phản hồi." }, { status: 400 });
  return backendRequest(`/feedbacks/${encodeURIComponent(id)}`, { method: "DELETE" });
}
