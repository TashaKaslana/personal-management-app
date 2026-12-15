import { cookies } from "next/headers";

const API_BASE_URL = (process.env.BACKEND_API_URL || "http://localhost:8080").replace(/\/$/, "");
const TOKEN_COOKIE = "admin_access_token";

export async function getAccessToken() {
  return (await cookies()).get(TOKEN_COOKIE)?.value ?? null;
}

export async function setAccessToken(token: string) {
  (await cookies()).set(TOKEN_COOKIE, token, {
    httpOnly: true,
    sameSite: "lax",
    secure: process.env.NODE_ENV === "production",
    path: "/",
    maxAge: 60 * 60 * 24,
  });
}

export async function clearAccessToken() {
  (await cookies()).delete(TOKEN_COOKIE);
}

export async function backendRequest(path: string, init: RequestInit = {}) {
  const token = await getAccessToken();
  if (!token) return Response.json({ error: "Phiên đăng nhập đã hết hạn." }, { status: 401 });

  const headers = new Headers(init.headers);
  headers.set("Authorization", `Bearer ${token}`);
  if (init.body && !headers.has("Content-Type")) headers.set("Content-Type", "application/json");

  try {
    const response = await fetch(`${API_BASE_URL}${path}`, {
      ...init,
      headers,
      cache: "no-store",
    });
    const body = await response.json().catch(() => null);
    if (!response.ok) {
      return Response.json(
        { error: body?.message || body?.error?.message || `Backend trả về lỗi ${response.status}.` },
        { status: response.status },
      );
    }
    return Response.json(body?.data ?? null, { status: response.status });
  } catch {
    return Response.json({ error: "Không thể kết nối backend. Kiểm tra BACKEND_API_URL." }, { status: 502 });
  }
}

export async function requireAdminRole(allowed: string[] = ["SUPER_ADMIN", "ADMIN", "MODERATION"]) {
  const response = await backendRequest("/users/me");
  if (!response.ok) return response;
  const user = await response.json();
  const role = String(user?.role?.name || user?.role || "").toUpperCase();
  if (!allowed.includes(role)) {
    return Response.json({ error: "Bạn không có quyền thực hiện thao tác này." }, { status: 403 });
  }
  return null;
}

export { API_BASE_URL, TOKEN_COOKIE };
