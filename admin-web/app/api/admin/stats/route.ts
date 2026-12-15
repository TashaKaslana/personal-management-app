import { backendRequest, requireAdminRole } from "@/lib/backend";

export async function GET() {
  const denied = await requireAdminRole();
  if (denied) return denied;
  return backendRequest("/admin/stats/overview");
}
