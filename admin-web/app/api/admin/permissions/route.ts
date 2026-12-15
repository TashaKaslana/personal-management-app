import { NextRequest } from "next/server";
import { backendRequest, requireAdminRole } from "@/lib/backend";

export async function GET() {
  const denied = await requireAdminRole(["SUPER_ADMIN"]);
  if (denied) return denied;
  return backendRequest("/permissions");
}

export async function POST(request: NextRequest) {
  const denied = await requireAdminRole(["SUPER_ADMIN"]);
  if (denied) return denied;
  return backendRequest("/permissions", { method: "POST", body: JSON.stringify(await request.json()) });
}
