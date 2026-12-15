import { NextRequest } from "next/server";
import { backendRequest, requireAdminRole } from "@/lib/backend";

type UserDto = {
  id: string;
  name: string;
  username: string | null;
  email: string | null;
  role?: { name?: string } | string | null;
  createdAt?: string;
  updatedAt?: string;
  deletedAt?: string | null;
};

function roleName(role: UserDto["role"]) {
  return (typeof role === "string" ? role : role?.name || "USER").toLowerCase();
}

function toAdminUser(user: UserDto) {
  return {
    id: user.id,
    name: user.name,
    username: user.username ?? "",
    email: user.email ?? "",
    role: roleName(user.role),
    created_at: user.createdAt ?? "",
    updated_at: user.updatedAt ?? "",
    deleted_at: user.deletedAt ?? null,
    noteCount: 0,
  };
}

export async function GET() {
  const denied = await requireAdminRole();
  if (denied) return denied;
  const [activeResponse, deletedResponse] = await Promise.all([
    backendRequest("/users"),
    backendRequest("/users/deleted"),
  ]);
  if (!activeResponse.ok) return activeResponse;
  if (!deletedResponse.ok && deletedResponse.status !== 403) return deletedResponse;

  const active = (await activeResponse.json()) as UserDto[];
  const deleted = deletedResponse.ok ? ((await deletedResponse.json()) as UserDto[]) : [];
  const users = new Map([...active, ...deleted].map((user) => [user.id, toAdminUser(user)]));
  return Response.json({ users: [...users.values()] });
}

export async function POST(request: NextRequest) {
  const denied = await requireAdminRole(["SUPER_ADMIN", "ADMIN"]);
  if (denied) return denied;
  const { name, username, email, password, role } = await request.json();
  if (!name?.trim() || !email?.trim() || !password?.trim()) {
    return Response.json({ error: "Vui lòng nhập họ tên, email và mật khẩu." }, { status: 400 });
  }
  const requestedRole = String(role || "USER").toUpperCase();
  if (!["USER", "MODERATION", "ADMIN", "SUPER_ADMIN"].includes(requestedRole)) {
    return Response.json({ error: "Vai trò không hợp lệ." }, { status: 400 });
  }
  if (["ADMIN", "SUPER_ADMIN"].includes(requestedRole)) {
    const ownerOnly = await requireAdminRole(["SUPER_ADMIN"]);
    if (ownerOnly) return ownerOnly;
  }
  const result = await backendRequest("/users", {
    method: "POST",
    body: JSON.stringify({
      name: name.trim(),
      username: username?.trim() || undefined,
      email: email.trim(),
      password,
      roleName: requestedRole,
    }),
  });
  if (!result.ok) return result;
  const user = (await result.json()) as UserDto;
  return Response.json({ user: toAdminUser(user) }, { status: 201 });
}
