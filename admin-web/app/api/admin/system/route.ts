import { NextRequest } from "next/server";
import { backendRequest, requireAdminRole } from "@/lib/backend";

export async function GET() {
  const denied = await requireAdminRole();
  if (denied) return denied;
  return backendRequest("/system/maintenance");
}

export async function PUT(request: NextRequest) {
  const denied = await requireAdminRole(["SUPER_ADMIN"]);
  if (denied) return denied;
  return backendRequest("/admin/maintenance", {
    method: "PUT",
    body: JSON.stringify(await request.json()),
  });
}
