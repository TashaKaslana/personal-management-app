import { NextRequest } from "next/server";
import { backendRequest, requireAdminRole } from "@/lib/backend";

type NoteDto = {
  id: string;
  version: number;
  title?: string | null;
  content?: string | null;
  pinned?: boolean;
  archivedAt?: string | null;
  deletedAt?: string | null;
  createdAt?: string;
  updatedAt?: string;
  createdBy?: string | null;
  collaboratorCount?: number;
  tags?: unknown[];
};

function previewOf(content?: string | null) {
  if (!content) return "";
  try {
    const root: unknown = JSON.parse(content);
    const pieces: string[] = [];
    const walk = (value: unknown) => {
      if (!value || typeof value !== "object") return;
      if (Array.isArray(value)) return value.forEach(walk);
      const item = value as Record<string, unknown>;
      for (const key of ["text", "label"]) {
        if (typeof item[key] === "string" && item[key]) pieces.push(item[key] as string);
      }
      for (const key of ["blocks", "children"]) walk(item[key]);
    };
    walk(root);
    return pieces.join(" ").slice(0, 180);
  } catch {
    return content.replace(/\s+/g, " ").slice(0, 180);
  }
}

function toAdminNote(note: NoteDto) {
  return {
    id: note.id,
    version: note.version,
    title: note.title?.trim() || "(Không có tiêu đề)",
    preview: previewOf(note.content),
    pinned: Boolean(note.pinned),
    archivedAt: note.archivedAt ?? null,
    deletedAt: note.deletedAt ?? null,
    createdAt: note.createdAt ?? "",
    updatedAt: note.updatedAt ?? "",
    creatorId: note.createdBy ?? null,
    creatorName: null,
    creatorUsername: null,
    tagCount: note.tags?.length ?? 0,
    collaboratorCount: note.collaboratorCount ?? 0,
  };
}

export async function GET() {
  const denied = await requireAdminRole();
  if (denied) return denied;
  const response = await backendRequest("/admin/notes");
  if (!response.ok) return response;
  const notes = (await response.json()) as NoteDto[];
  return Response.json({ notes: notes.map(toAdminNote) });
}

export async function PATCH(request: NextRequest) {
  const denied = await requireAdminRole(["SUPER_ADMIN", "ADMIN"]);
  if (denied) return denied;
  const { id, action, version, pinned } = await request.json();
  if (!id || !action) return Response.json({ error: "Thiếu mã ghi chú hoặc thao tác." }, { status: 400 });

  if (action === "toggle_pin") {
    return backendRequest(`/admin/notes/${encodeURIComponent(id)}/pin`, {
      method: "PATCH",
      body: JSON.stringify({ pinned: Boolean(pinned), version }),
    });
  }
  if (action === "archive" || action === "unarchive") {
    return backendRequest(`/admin/notes/${encodeURIComponent(id)}/archive`, {
      method: "PATCH",
      body: JSON.stringify({ archived: action === "archive", version }),
    });
  }
  if (action === "soft_delete") {
    return backendRequest(`/admin/notes/${encodeURIComponent(id)}`, { method: "DELETE" });
  }
  if (action === "restore") {
    return backendRequest(`/admin/notes/${encodeURIComponent(id)}/restore`, { method: "POST" });
  }
  return Response.json({ error: "Thao tác ghi chú không hợp lệ." }, { status: 400 });
}

export async function DELETE(request: NextRequest) {
  const denied = await requireAdminRole(["SUPER_ADMIN", "ADMIN"]);
  if (denied) return denied;
  const id = request.nextUrl.searchParams.get("id");
  if (!id) return Response.json({ error: "Thiếu mã ghi chú." }, { status: 400 });
  return backendRequest(`/admin/notes/${encodeURIComponent(id)}/permanent`, { method: "DELETE" });
}
