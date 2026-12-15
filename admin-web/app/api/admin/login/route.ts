import { NextRequest } from "next/server";
import { API_BASE_URL, setAccessToken } from "@/lib/backend";

export async function GET() {
  try {
    const response = await fetch(`${API_BASE_URL}/system/maintenance`, { cache: "no-store" });
    const result = await response.json().catch(() => null);
    if (!response.ok) return Response.json({ enabled: false }, { status: response.status });
    return Response.json(result?.data ?? { enabled: false });
  } catch {
    return Response.json({ enabled: false });
  }
}

export async function POST(request: NextRequest) {
  const { email, password } = await request.json();
  if (!email?.trim() || !password) return Response.json({ error: "Nhập email và mật khẩu." }, { status: 400 });

  try {
    const response = await fetch(`${API_BASE_URL}/auth/login`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email: email.trim(), password }),
      cache: "no-store",
    });
    const result = await response.json().catch(() => null);
    if (!response.ok || !result?.data?.token) {
      return Response.json({ error: result?.message || "Email hoặc mật khẩu không đúng." }, { status: response.status || 401 });
    }

    const user = result.data.user;
    const role = String(user?.role?.name || user?.role || "").toUpperCase();
    if (!["SUPER_ADMIN", "ADMIN", "MODERATION"].includes(role)) {
      return Response.json({ error: "Tài khoản không có quyền truy cập khu vực quản trị." }, { status: 403 });
    }

    await setAccessToken(result.data.token);
    return Response.json({ user: { id: user.id, name: user.name, email: user.email, role } });
  } catch {
    return Response.json({ error: "Không thể kết nối backend. Kiểm tra BACKEND_API_URL." }, { status: 502 });
  }
}
