import { useInfiniteQuery } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";
import { ChevronRight, File, FileLock, Folder, FolderOpen } from "lucide-react";
import { useTranslation } from "react-i18next";
import { errorText } from "@/lib/forms";
import { cn } from "@/lib/utils";
import { folderQuery } from "./shared";

/** One folder's entries; the arrow opens a folder in place, its name shows it on the right. */
export const FolderNode = ({ path, depth, open, toggle, selected }: { path: string; depth: number; open: Set<string>; toggle: (path: string) => void; selected?: string }) => {
  const { t } = useTranslation();
  const query = useInfiniteQuery(folderQuery(path));
  const pad = (extra: number) => ({ paddingLeft: depth * 12 + extra });
  if (query.error) return <div className="px-2 py-1 text-xs text-destructive" style={pad(8)}>{errorText(query.error)}</div>;
  if (!query.data)
    return (
      <div className="px-2 py-1 text-xs text-muted-foreground" style={pad(8)}>
        {t("common.loading")}
      </div>
    );
  const entries = query.data.pages.flatMap((page) => page.entries);
  return (
    <ul role={depth ? "group" : "tree"} aria-label={depth ? undefined : t("files.tree")}>
      {entries.map((entry) => {
        const expanded = open.has(entry.path);
        const Icon = entry.directory ? (expanded ? FolderOpen : Folder) : entry.readable ? File : FileLock;
        const row = cn(
          "flex min-w-0 flex-1 items-center gap-1.5 rounded-md py-1 pr-2 text-left text-sm hover:bg-accent",
          selected === entry.path && "bg-accent font-medium",
          !entry.readable && !entry.directory && "text-muted-foreground",
        );
        return (
          <li key={entry.path} role="treeitem" aria-expanded={entry.directory ? expanded : undefined} aria-selected={selected === entry.path}>
            {entry.directory ? (
              <div className="flex min-w-0 items-center" style={pad(0)}>
                <button
                  type="button"
                  className="grid size-6 shrink-0 place-items-center rounded-md text-muted-foreground hover:bg-accent"
                  aria-label={t(expanded ? "files.collapse" : "files.expand", { name: entry.name })}
                  onClick={() => toggle(entry.path)}
                >
                  <ChevronRight className={cn("size-3.5 transition-transform", expanded && "rotate-90")} aria-hidden />
                </button>
                <Link to="/files" search={{ dir: entry.path }} className={row} onClick={() => !expanded && toggle(entry.path)}>
                  <Icon className="size-4 shrink-0 text-chart-4" aria-hidden />
                  <span className="truncate">{entry.name}</span>
                </Link>
              </div>
            ) : (
              <Link to="/files" search={{ file: entry.path }} className={cn(row, "w-full")} style={pad(28)} disabled={!entry.readable} title={entry.readOnlyReason ?? undefined}>
                <Icon className="size-4 shrink-0 text-muted-foreground" aria-hidden />
                <span className="truncate">{entry.name}</span>
              </Link>
            )}
            {entry.directory && expanded && <FolderNode path={entry.path} depth={depth + 1} open={open} toggle={toggle} selected={selected} />}
          </li>
        );
      })}
      {query.hasNextPage && (
        <li style={pad(28)}>
          <button type="button" className="py-1 text-xs text-primary hover:underline" disabled={query.isFetchingNextPage} onClick={() => query.fetchNextPage()}>
            {t("files.moreEntries")}
          </button>
        </li>
      )}
      {!entries.length && (
        <li className="py-1 text-xs text-muted-foreground" style={pad(28)}>
          {t("files.emptyFolder")}
        </li>
      )}
    </ul>
  );
};
