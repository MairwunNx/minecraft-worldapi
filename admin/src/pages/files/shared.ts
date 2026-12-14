import { infiniteQueryOptions, type QueryClient } from "@tanstack/react-query";
import { API_BASE, client, data, type Schema } from "@/api/client";

export type Entry = Schema<"FileEntry">;
export type ApplyChange = Schema<"ApplyChange">;

/** "a/b/c" → ["a", "a/b"]: the folders a path lies in, outermost first. */
export const ancestors = (path: string) => path.split("/").slice(0, -1).map((_, index, parts) => parts.slice(0, index + 1).join("/"));

export const parentOf = (path: string) => path.split("/").slice(0, -1).join("/");

export const nameOf = (path: string) => path.split("/").pop() ?? path;

export const join = (folder: string, name: string) => [folder.replace(/\/+$/, ""), name.replace(/^\/+/, "")].filter(Boolean).join("/");

/** What WorldAPI counts as a program: writing, moving, or deleting one needs host:execute on top of files:write. */
const PROGRAMS = new Set(["jar", "class", "sh", "bat", "cmd", "ps1", "exe", "so", "dll", "dylib"]);

export const isProgram = (path: string) => PROGRAMS.has(nameOf(path).split(".").pop()?.toLowerCase() ?? "");

export const isZip = (name: string) => name.toLowerCase().endsWith(".zip");

/** Files that never read as lines, so the panel offers the download without asking /files/read first. */
const BINARIES = new Set([...PROGRAMS, "zip", "7z", "rar", "tar", "png", "jpg", "jpeg", "gif", "webp", "ico", "mca", "mcc", "db", "sqlite", "bin", "ogg", "mp3", "wav", "ttf", "otf", "woff", "woff2"]);

export const isBinary = (path: string) => BINARIES.has(nameOf(path).split(".").pop()?.toLowerCase() ?? "");

/** GET /files/download as a link, so the browser streams it to disk with the session cookie: one file as it is, the rest as a zip. */
export const downloadUrl = (paths: string[]) => {
  const query = new URLSearchParams();
  for (const path of paths) query.append("path", path);
  return `${API_BASE}/files/download?${query}`;
};

/** A folder in pages of 500 entries, folders first, as WorldAPI sends them. */
export const folderQuery = (path: string, depth = 1, pattern = "") =>
  infiniteQueryOptions({
    queryKey: ["files", "list", path, depth, pattern],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) =>
      data(client.GET("/files", { params: { query: { path: path || undefined, depth, pattern: pattern || undefined, limit: 500, cursor: pageParam } } })),
    getNextPageParam: (page) => page.nextCursor ?? undefined,
    staleTime: 10_000,
  });

/** After any write: lists, reads, and searches may all have changed. */
export const refreshFiles = (queryClient: QueryClient) => queryClient.invalidateQueries({ queryKey: ["files"] });
