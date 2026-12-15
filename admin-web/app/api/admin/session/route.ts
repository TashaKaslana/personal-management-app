import { backendRequest, clearAccessToken } from "@/lib/backend";

export async function GET() {
  const response = await backendRequest("/users/me");
  if (!response.ok) {
    if (response.status === 401) await clearAccessToken();
    return response;
  }
  const user = await response.json();
  const role = String(user?.role?.name || user?.role || "").toUpperCase();
  if (!["SUPER_ADMIN", "ADMIN", "MODERATION"].includes(role)) {
    await clearAccessToken();
    return Response.json({ error: "Tài khoản không có quyền quản trị." }, { status: 403 });
  }
  return Response.json({ id: user.id, name: user.name, email: user.email, role });
}

export async function DELETE() {
  await clearAccessToken();
  return Response.json({ success: true });
}
