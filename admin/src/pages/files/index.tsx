import { useNavigate, useSearch } from "@tanstack/react-router";
import { ArrowLeft } from "lucide-react";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { Empty, PageHeader } from "@/components/common";
import { Button } from "@/components/ui/button";
import { useCan } from "@/lib/session";
import { ApplyHints } from "./apply";
import { Editor } from "./editor";
import { Crumbs, FolderView } from "./folder";
import { SearchForm, SearchResults } from "./search";
import { ancestors, parentOf } from "./shared";
import { FolderNode } from "./tree";
import { Viewer } from "./viewer";

/**
 * The server folder as a file manager: the tree on the left on wide screens, and on the right a folder, a file,
 * or search results. Everything sits in the address (`dir`, `file`, `line`, `q`), so the browser's back button works.
 */
export const FilesPage = () => {
  const { t } = useTranslation();
  const can = useCan();
  const { dir = "", file, line, edit, q, text } = useSearch({ from: "/app/files" });
  const navigate = useNavigate({ from: "/files" });
  const shown = file ?? dir;
  const [open, setOpen] = useState<Set<string>>(() => new Set([...ancestors(shown), ...(file ? [] : [dir])].filter(Boolean)));
  const [editing, setEditing] = useState(!!edit);
  useEffect(() => {
    setEditing(!!edit);
    setOpen((current) => new Set([...current, ...ancestors(shown), ...(file ? [] : [dir])].filter(Boolean)));
  }, [file, dir, edit, shown]);
  const toggle = (path: string) =>
    setOpen((current) => {
      const next = new Set(current);
      if (next.has(path)) next.delete(path);
      else next.add(path);
      return next;
    });
  // FileContent.writable already counts files:write; the edit button shows only where it's true.
  const writable = can("files:write");
  if (!can("files:read") && !can("logs:read")) return <Empty>{t("files.noAccess")}</Empty>;
  return (
    <div>
      <PageHeader title={t("files.title")} description={can("files:read") ? t("files.text") : t("files.logsOnly")} />
      <ApplyHints />
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-[18rem_minmax(0,1fr)]">
        <aside className="hidden min-w-0 rounded-lg border bg-card p-1.5 lg:sticky lg:top-6 lg:block lg:max-h-[calc(100dvh-8rem)] lg:overflow-auto">
          <FolderNode path="" depth={0} open={open} toggle={toggle} selected={shown} />
        </aside>
        <section className="flex min-w-0 flex-col gap-4">
          {!file && <SearchForm dir={dir} q={q} text={text} />}
          {file ? (
            <div className="flex flex-col gap-3">
              <div className="flex min-w-0 items-center gap-2">
                <Button variant="ghost" size="icon" aria-label={t("files.backToFolder")} title={t("files.backToFolder")} onClick={() => navigate({ search: { dir: parentOf(file) || undefined } })}>
                  <ArrowLeft className="size-4" />
                </Button>
                <h2 className="sr-only">{file}</h2>
                <Crumbs path={file} />
              </div>
              {editing ? (
                <Editor key={file} path={file} line={line} onClose={() => (edit ? navigate({ search: { file, line } }) : setEditing(false))} />
              ) : (
                <Viewer key={`${file}:${line ?? ""}`} path={file} line={line} onEdit={writable ? () => setEditing(true) : undefined} />
              )}
            </div>
          ) : q ? (
            <SearchResults dir={dir} q={q} text={text} />
          ) : (
            <FolderView dir={dir} />
          )}
        </section>
      </div>
    </div>
  );
};
