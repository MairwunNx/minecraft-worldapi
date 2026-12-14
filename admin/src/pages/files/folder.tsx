import { useInfiniteQuery, useQueryClient } from "@tanstack/react-query";
import { Link, useNavigate } from "@tanstack/react-router";
import { ChevronRight, Copy, Download, File, FileLock, FilePlus, Folder, FolderInput, FolderPlus, Globe, Pencil, Plus, RefreshCw, Trash2, Upload } from "lucide-react";
import { type DragEvent, useEffect, useRef, useState } from "react";
import { type TFunction } from "i18next";
import { useTranslation } from "react-i18next";
import { toast } from "sonner";
import { ApiError, client, data, type Schema } from "@/api/client";
import { Empty, ErrorBox, Loading } from "@/components/common";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { bytes, dateTime, number } from "@/lib/format";
import { showError } from "@/lib/forms";
import { useCan } from "@/lib/session";
import { cn } from "@/lib/utils";
import { useNoteApply } from "./apply";
import { type Entry, ancestors, downloadUrl, folderQuery, isProgram, join, nameOf, parentOf, refreshFiles } from "./shared";
import { FetchDialog, UploadDialog } from "./upload";

type Operation = Schema<"FileOperation">;
type Done = Schema<"FileOperationDone">;

/** The server folder, then each folder down to this one, every part a link. */
export const Crumbs = ({ path, last }: { path: string; last?: boolean }) => {
  const { t } = useTranslation();
  const parts = path ? [...ancestors(path), path] : [];
  return (
    <nav aria-label={t("files.crumbs")} className="flex min-w-0 flex-wrap items-center gap-0.5 text-sm">
      <Link to="/files" search={{}} className="rounded px-1 text-muted-foreground hover:text-foreground">
        {t("files.root")}
      </Link>
      {parts.map((part, index) => (
        <span key={part} className="flex min-w-0 items-center gap-0.5">
          <ChevronRight className="size-3.5 shrink-0 text-muted-foreground" aria-hidden />
          {index === parts.length - 1 && last !== false ? (
            <span className="truncate rounded px-1 font-medium" aria-current="page">
              {nameOf(part)}
            </span>
          ) : (
            <Link to="/files" search={{ dir: part }} className="truncate rounded px-1 text-muted-foreground hover:text-foreground">
              {nameOf(part)}
            </Link>
          )}
        </span>
      ))}
    </nav>
  );
};

/** A closed subfolder's summary from WorldAPI: what it holds, counted within a time limit. */
const summary = (entry: Entry, t: TFunction) => {
  const folded = entry.collapsed;
  if (!folded) return null;
  const kinds = folded.extensions
    .slice(0, 3)
    .map((item) => `.${item.extension}`)
    .join(", ");
  return t("files.collapsedSummary", { files: number(folded.files), folders: number(folded.folders), size: (folded.sizeAtLeast ? "≥ " : "") + bytes(folded.size), kinds });
};

interface NameAsk {
  kind: "mkdir" | "newFile" | "rename" | "move" | "copy";
  value: string;
}

/**
 * A folder as a file manager shows it: entries with checkboxes, and what can be done with the chosen ones. Writes go
 * through POST /files/operations, which stops at the first failure; a file in the way asks before it's replaced.
 */
export const FolderView = ({ dir }: { dir: string }) => {
  const { t } = useTranslation();
  const can = useCan();
  const navigate = useNavigate({ from: "/files" });
  const queryClient = useQueryClient();
  const noteApply = useNoteApply();
  const [depth, setDepth] = useState(1);
  const [patternInput, setPatternInput] = useState("");
  const [pattern, setPattern] = useState("");
  const query = useInfiniteQuery(folderQuery(dir, pattern ? Math.max(depth, 5) : depth, pattern));
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [ask, setAsk] = useState<NameAsk | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [conflict, setConflict] = useState<{ path: string; remaining: Operation[] } | null>(null);
  const [busy, setBusy] = useState(false);
  const [uploads, setUploads] = useState<File[]>([]);
  const [fetching, setFetching] = useState(false);
  const [dropping, setDropping] = useState(false);
  const picker = useRef<HTMLInputElement>(null);
  useEffect(() => {
    setSelected(new Set());
    setDepth(1);
    setPattern("");
    setPatternInput("");
  }, [dir]);
  const writable = can("files:write");
  const host = can("host:execute");
  const entries = query.data?.pages.flatMap((page) => page.entries) ?? [];
  const byPath = new Map(entries.map((entry) => [entry.path, entry]));
  const chosen = [...selected].filter((path) => byPath.has(path));
  // Programs need host:execute to be moved, copied, renamed, or deleted; WorldAPI checks again either way.
  const touchesPrograms = !host && chosen.some(isProgram);
  const toggle = (path: string) =>
    setSelected((current) => {
      const next = new Set(current);
      if (next.has(path)) next.delete(path);
      else next.add(path);
      return next;
    });
  const all = entries.length > 0 && chosen.length === entries.length;

  /** Runs operations; a file in the way stops them and asks before the rest run again with overwrite. */
  const run = async (operations: Operation[], success: (done: Done[]) => string) => {
    setBusy(true);
    try {
      const result = await data(client.POST("/files/operations", { body: { operations } }));
      noteApply(result.ran.map((done) => ({ path: done.to ?? done.path, apply: done.apply })));
      if (result.failed) {
        const remaining = operations.slice(result.ran.length);
        if (result.failed.error.code === "file_exists" && !remaining[0]?.overwrite) setConflict({ path: result.failed.to ?? result.failed.path, remaining });
        else toast.error(result.failed.error.message, { description: t("files.ops.partly", { count: result.ran.length }) });
      } else {
        toast.success(success(result.ran), { description: [...new Set(result.ran.map((done) => done.note))].join(" ") || undefined });
        setSelected(new Set());
      }
      await refreshFiles(queryClient);
      return true;
    } catch (error) {
      if (error instanceof ApiError && error.code === "file_exists" && !operations[0]?.overwrite) setConflict({ path: operations[0].to ?? operations[0].path, remaining: operations });
      else showError(error);
      return false;
    } finally {
      setBusy(false);
    }
  };

  const submitName = async () => {
    if (!ask) return;
    const value = ask.value.trim().replace(/^\/+|\/+$/g, "");
    if (!value) return;
    let ok = false;
    if (ask.kind === "mkdir") ok = await run([{ op: "mkdir", path: join(dir, value) }], () => t("files.ops.made", { path: join(dir, value) }));
    else if (ask.kind === "newFile") {
      setBusy(true);
      try {
        // An empty expectedSha256 says the file mustn't exist yet, so a name already taken never loses its text.
        const result = await data(client.PUT("/files/write", { body: { path: join(dir, value), content: "", expectedSha256: "", createFolders: true } }));
        await refreshFiles(queryClient);
        ok = true;
        navigate({ search: { file: result.path, edit: true } });
      } catch (error) {
        if (error instanceof ApiError && error.code === "file_changed") toast.error(t("files.ops.fileThere", { path: join(dir, value) }));
        else showError(error);
      } finally {
        setBusy(false);
      }
    } else if (ask.kind === "rename") {
      const from = chosen[0];
      ok = await run([{ op: "move", path: from, to: join(parentOf(from), value) }], () => t("files.ops.renamed", { name: value }));
    } else {
      const folder = value === "." ? "" : value;
      const op = ask.kind;
      const operations: Operation[] = chosen.map((path) => ({ op, path, to: join(folder, nameOf(path)) }));
      // "to" is the new path itself, and its folder must exist: a mkdir first makes it, or finds it there.
      if (folder) operations.unshift({ op: "mkdir", path: folder });
      ok = await run(operations, (done) => t(op === "move" ? "files.ops.moved" : "files.ops.copied", { count: done.filter((item) => item.op === op).length, folder: folder || t("files.root") }));
    }
    if (ok) setAsk(null);
  };

  const remove = async () => {
    const ok = await run(
      chosen.map((path) => ({ op: "delete", path, recursive: byPath.get(path)?.directory || undefined })),
      (done) => t("files.ops.deleted", { count: done.length }),
    );
    if (ok) setDeleting(false);
  };

  const onDrop = (event: DragEvent) => {
    event.preventDefault();
    setDropping(false);
    if (!writable) return;
    const items = [...event.dataTransfer.items];
    // A dropped folder arrives as an empty File; only files go up, so a folder goes as a zip.
    const folders = items.filter((item) => item.webkitGetAsEntry?.()?.isDirectory).length;
    const files = items
      .filter((item) => item.kind === "file" && !item.webkitGetAsEntry?.()?.isDirectory)
      .map((item) => item.getAsFile())
      .filter((file): file is globalThis.File => !!file);
    if (folders) toast.error(t("files.upload.noFolders"));
    if (files.length) setUploads(files);
  };

  const askTitle = ask ? t(`files.ask.${ask.kind}.title`, { count: chosen.length }) : "";
  return (
    <div
      className={cn("relative flex min-w-0 flex-col gap-3 rounded-lg", dropping && "outline-2 outline-offset-4 outline-primary outline-dashed")}
      onDragOver={(event) => {
        if (!writable || !event.dataTransfer.types.includes("Files")) return;
        event.preventDefault();
        setDropping(true);
      }}
      onDragLeave={(event) => {
        if (!event.currentTarget.contains(event.relatedTarget as Node | null)) setDropping(false);
      }}
      onDrop={onDrop}
    >
      <div className="flex min-w-0 flex-wrap items-center gap-2">
        <Crumbs path={dir} />
        <div className="ml-auto flex flex-wrap items-center gap-2">
          <Button variant="outline" size="icon" aria-label={t("files.reload")} title={t("files.reload")} onClick={() => query.refetch()}>
            <RefreshCw className="size-4" />
          </Button>
          {writable && (
            <DropdownMenu>
              <DropdownMenuTrigger asChild>
                <Button size="sm">
                  <Plus className="size-4" aria-hidden />
                  {t("files.add")}
                </Button>
              </DropdownMenuTrigger>
              <DropdownMenuContent align="end">
                <DropdownMenuItem onSelect={() => setAsk({ kind: "mkdir", value: "" })}>
                  <FolderPlus className="size-4" aria-hidden />
                  {t("files.newFolder")}
                </DropdownMenuItem>
                <DropdownMenuItem onSelect={() => setAsk({ kind: "newFile", value: "" })}>
                  <FilePlus className="size-4" aria-hidden />
                  {t("files.newFile")}
                </DropdownMenuItem>
                <DropdownMenuItem onSelect={() => picker.current?.click()}>
                  <Upload className="size-4" aria-hidden />
                  {t("files.upload.button")}
                </DropdownMenuItem>
                <DropdownMenuItem onSelect={() => setFetching(true)}>
                  <Globe className="size-4" aria-hidden />
                  {t("files.fetch.button")}
                </DropdownMenuItem>
              </DropdownMenuContent>
            </DropdownMenu>
          )}
        </div>
      </div>
      <input
        ref={picker}
        type="file"
        multiple
        className="hidden"
        aria-hidden
        tabIndex={-1}
        onChange={(event) => {
          setUploads([...(event.target.files ?? [])]);
          event.target.value = "";
        }}
      />
      <div className="flex min-w-0 flex-wrap items-center gap-2">
        <form
          className="min-w-0 flex-1 basis-40"
          onSubmit={(event) => {
            event.preventDefault();
            setPattern(patternInput.trim());
          }}
        >
          <Input value={patternInput} onChange={(event) => setPatternInput(event.target.value)} onBlur={() => setPattern(patternInput.trim())} placeholder={t("files.pattern")} aria-label={t("files.pattern")} />
        </form>
        <Select value={String(depth)} onValueChange={(value) => setDepth(Number(value))} disabled={!!pattern}>
          <SelectTrigger className="w-auto" aria-label={t("files.depth")}>
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            {[1, 2, 3, 4, 5].map((level) => (
              <SelectItem key={level} value={String(level)}>
                {t("files.levels", { count: level })}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      </div>
      {chosen.length > 0 && (
        <div className="flex flex-wrap items-center gap-2 rounded-lg border bg-muted/40 p-2 text-sm" role="toolbar" aria-label={t("files.selection")}>
          <span className="px-1 font-medium">{t("files.chosen", { count: chosen.length })}</span>
          <Button asChild size="sm" variant="outline">
            <a href={downloadUrl(chosen)} download>
              <Download className="size-4" aria-hidden />
              {t("files.download")}
            </a>
          </Button>
          {writable && (
            <>
              {chosen.length === 1 && (
                <Button size="sm" variant="outline" disabled={touchesPrograms} onClick={() => setAsk({ kind: "rename", value: nameOf(chosen[0]) })}>
                  <Pencil className="size-4" aria-hidden />
                  {t("files.rename")}
                </Button>
              )}
              <Button size="sm" variant="outline" disabled={touchesPrograms} onClick={() => setAsk({ kind: "move", value: dir })}>
                <FolderInput className="size-4" aria-hidden />
                {t("files.move")}
              </Button>
              <Button size="sm" variant="outline" disabled={touchesPrograms} onClick={() => setAsk({ kind: "copy", value: dir })}>
                <Copy className="size-4" aria-hidden />
                {t("files.copy")}
              </Button>
              <Button size="sm" variant="destructive" disabled={touchesPrograms} onClick={() => setDeleting(true)}>
                <Trash2 className="size-4" aria-hidden />
                {t("files.delete")}
              </Button>
            </>
          )}
          {writable && touchesPrograms && <span className="text-xs text-muted-foreground">{t("files.needsHost")}</span>}
        </div>
      )}
      {query.error ? (
        <ErrorBox error={query.error} />
      ) : query.isPending ? (
        <Loading rows={8} />
      ) : !entries.length ? (
        <Empty>{pattern ? t("files.noPattern") : writable ? t("files.emptyDrop") : t("files.emptyFolder")}</Empty>
      ) : (
        <div className="overflow-hidden rounded-lg border bg-card">
          <table className="w-full table-fixed border-collapse text-sm">
            <thead className="border-b bg-muted/40 text-xs text-muted-foreground">
              <tr>
                <th className="w-9 py-2 pl-3 text-left font-normal">
                  <Checkbox
                    checked={all ? true : chosen.length ? "indeterminate" : false}
                    aria-label={t("files.selectAll")}
                    onCheckedChange={() => setSelected(all ? new Set() : new Set(entries.map((entry) => entry.path)))}
                  />
                </th>
                <th className="px-2 py-2 text-left font-normal">{t("files.name")}</th>
                <th className="w-20 px-2 py-2 text-right font-normal">{t("files.size")}</th>
                <th className="hidden w-40 px-3 py-2 text-right font-normal md:table-cell">{t("files.changed")}</th>
              </tr>
            </thead>
            <tbody>
              {entries.map((entry) => {
                const Icon = entry.directory ? Folder : entry.readable ? File : FileLock;
                const indent = ((entry.depth ?? 1) - 1) * 16;
                const folded = summary(entry, t);
                return (
                  <tr key={entry.path} className={cn("border-b last:border-0 hover:bg-accent/50", selected.has(entry.path) && "bg-accent/60")}>
                    <td className="py-1.5 pl-3 align-top">
                      <Checkbox checked={selected.has(entry.path)} aria-label={t("files.select", { name: entry.name })} onCheckedChange={() => toggle(entry.path)} />
                    </td>
                    <td className="min-w-0 px-2 py-1.5" style={{ paddingLeft: indent + 8 }}>
                      <Link
                        to="/files"
                        search={entry.directory ? { dir: entry.path } : { file: entry.path }}
                        disabled={!entry.directory && !entry.readable}
                        title={entry.readOnlyReason ?? entry.path}
                        className={cn("flex min-w-0 items-center gap-2 hover:underline", !entry.readable && !entry.directory && "text-muted-foreground no-underline")}
                      >
                        <Icon className={cn("size-4 shrink-0", entry.directory ? "text-chart-4" : "text-muted-foreground")} aria-hidden />
                        <span className="truncate">{entry.name}</span>
                      </Link>
                      {folded && <p className="truncate pl-6 text-xs text-muted-foreground">{folded}</p>}
                    </td>
                    <td className="tabular px-2 py-1.5 text-right align-top text-xs whitespace-nowrap text-muted-foreground">{entry.directory ? "" : bytes(entry.size ?? 0)}</td>
                    <td className="tabular hidden px-3 py-1.5 text-right align-top text-xs whitespace-nowrap text-muted-foreground md:table-cell">{dateTime(entry.modified)}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
      {query.hasNextPage && (
        <Button variant="outline" size="sm" className="self-center" disabled={query.isFetchingNextPage} onClick={() => query.fetchNextPage()}>
          {t("files.moreEntries")}
        </Button>
      )}
      {writable && entries.length > 0 && <p className="text-xs text-muted-foreground">{t("files.dropHint")}</p>}

      <Dialog open={!!ask} onOpenChange={(open) => !open && !busy && setAsk(null)}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>{askTitle}</DialogTitle>
            <DialogDescription className="break-all">
              {ask && t(`files.ask.${ask.kind}.text`, { folder: dir || t("files.root"), name: chosen[0] ? nameOf(chosen[0]) : "" })}
            </DialogDescription>
          </DialogHeader>
          <form
            id="name-form"
            onSubmit={(event) => {
              event.preventDefault();
              submitName();
            }}
          >
            <Label htmlFor="name-input" className="sr-only">
              {askTitle}
            </Label>
            <Input
              id="name-input"
              autoFocus
              value={ask?.value ?? ""}
              placeholder={ask && (ask.kind === "move" || ask.kind === "copy") ? t("files.ask.folderPlaceholder") : t("files.ask.namePlaceholder")}
              onChange={(event) => setAsk((current) => current && { ...current, value: event.target.value })}
            />
          </form>
          <DialogFooter>
            <Button variant="outline" onClick={() => setAsk(null)} disabled={busy}>
              {t("common.cancel")}
            </Button>
            <Button type="submit" form="name-form" disabled={busy || (!ask?.value.trim() && ask?.kind !== "move" && ask?.kind !== "copy")}>
              {ask && t(`files.ask.${ask.kind}.action`)}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <AlertDialog open={deleting} onOpenChange={(open) => !busy && setDeleting(open)}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>{t("files.deleteTitle", { count: chosen.length })}</AlertDialogTitle>
            <AlertDialogDescription>{t(chosen.some((path) => byPath.get(path)?.directory) ? "files.deleteFolders" : "files.deleteText")}</AlertDialogDescription>
          </AlertDialogHeader>
          <ul className="max-h-40 overflow-y-auto rounded-md border p-2 font-mono text-xs">
            {chosen.map((path) => (
              <li key={path} className="truncate">
                {path}
                {byPath.get(path)?.directory ? "/" : ""}
              </li>
            ))}
          </ul>
          <AlertDialogFooter>
            <AlertDialogCancel disabled={busy}>{t("common.cancel")}</AlertDialogCancel>
            <AlertDialogAction
              disabled={busy}
              variant="destructive"
              onClick={(event) => {
                event.preventDefault();
                remove();
              }}
            >
              {t("files.delete")}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>

      <AlertDialog open={!!conflict} onOpenChange={(open) => !open && !busy && setConflict(null)}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>{t("files.replaceTitle")}</AlertDialogTitle>
            <AlertDialogDescription className="break-words">
              {t("files.replaceText", { path: conflict?.path })}
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel disabled={busy}>{t("common.cancel")}</AlertDialogCancel>
            <AlertDialogAction
              disabled={busy}
              variant="destructive"
              onClick={async (event) => {
                event.preventDefault();
                if (!conflict) return;
                const remaining = conflict.remaining.map((operation) => (operation.op === "move" || operation.op === "copy" ? { ...operation, overwrite: true } : operation));
                setConflict(null);
                if (await run(remaining, (done) => t("files.ops.replaced", { count: done.filter((item) => item.op !== "mkdir").length }))) setAsk(null);
              }}
            >
              {t("files.replace")}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>

      <UploadDialog
        dir={dir}
        files={uploads}
        taken={new Set(entries.filter((entry) => !entry.directory && parentOf(entry.path) === dir).map((entry) => entry.name.toLowerCase()))}
        onClose={() => setUploads([])}
      />
      <FetchDialog dir={dir} open={fetching} onClose={() => setFetching(false)} />
    </div>
  );
};
