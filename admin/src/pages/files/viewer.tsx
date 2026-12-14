import { useInfiniteQuery } from "@tanstack/react-query";
import { Download, FileQuestion, Pencil, RefreshCw, Search, X } from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import { useTranslation } from "react-i18next";
import { ApiError, client, data } from "@/api/client";
import { Empty, ErrorBox, Loading } from "@/components/common";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { bytes, dateTime } from "@/lib/format";
import { highlightLines } from "@/lib/highlight";
import { cn } from "@/lib/utils";
import { downloadUrl, folderQuery, isBinary, nameOf, parentOf } from "./shared";

export interface Line {
  number: number | null;
  text: string;
}

/** WorldAPI numbers lines as `12\ttext`, and marks skipped stretches between grep matches with `--`. */
export const parseLines = (content: string): Line[] =>
  content
    ? content.replace(/\n$/, "").split("\n").map((line) => {
        if (line === "--") return { number: null, text: "" };
        const tab = line.indexOf("\t");
        return { number: Number(line.slice(0, tab)), text: line.slice(tab + 1) };
      })
    : [];

const Lines = ({ path, lines, grep, mark }: { path: string; lines: Line[]; grep?: string; mark?: number }) => {
  const needle = grep?.toLowerCase();
  const shown = useMemo(() => highlightLines(path, lines.map((line) => line.text)), [path, lines]);
  const marked = useRef<HTMLTableRowElement>(null);
  const hasMark = mark !== undefined && lines.some((line) => line.number === mark);
  useEffect(() => {
    if (hasMark) marked.current?.scrollIntoView({ block: "center" });
  }, [hasMark, mark]);
  return (
    <div className="overflow-auto rounded-lg border bg-card font-mono text-xs leading-relaxed">
      <table className="w-full border-collapse">
        <tbody>
          {lines.map((line, index) =>
            line.number === null ? (
              <tr key={`gap-${index}`}>
                <td colSpan={2} className="border-y border-dashed bg-muted/50 py-0.5 text-center text-muted-foreground select-none">
                  ⋯
                </td>
              </tr>
            ) : (
              <tr
                key={line.number}
                ref={line.number === mark ? marked : undefined}
                className={cn(needle && line.text.toLowerCase().includes(needle) && "bg-warning/15", line.number === mark && "bg-primary/15")}
              >
                <td className="tabular w-px border-r bg-muted/40 px-2 text-right align-top whitespace-nowrap text-muted-foreground select-none">{line.number}</td>
                <td className="px-3 break-all whitespace-pre-wrap">{line.text ? shown[index] : " "}</td>
              </tr>
            ),
          )}
        </tbody>
      </table>
    </div>
  );
};

/** A file that doesn't read as lines: its size, and the button that downloads it. */
const BinaryCard = ({ path }: { path: string }) => {
  const { t } = useTranslation();
  const folder = useInfiniteQuery(folderQuery(parentOf(path)));
  const entry = folder.data?.pages.flatMap((page) => page.entries).find((item) => item.path === path);
  return (
    <div className="flex flex-col items-start gap-3 rounded-lg border bg-card p-4">
      <div className="flex items-center gap-3">
        <FileQuestion className="size-8 shrink-0 text-muted-foreground" aria-hidden />
        <div className="min-w-0">
          <p className="font-medium break-all">{nameOf(path)}</p>
          <p className="text-sm text-muted-foreground">
            {entry?.size != null ? t("files.binary", { size: bytes(entry.size), when: dateTime(entry.modified) }) : t("files.binaryUnknown")}
          </p>
        </div>
      </div>
      <Button asChild size="sm">
        <a href={downloadUrl([path])} download={nameOf(path)}>
          <Download className="size-4" aria-hidden />
          {t("files.download")}
        </a>
      </Button>
    </div>
  );
};

/** Pages of 500 numbered lines from the top or around `line`, or matching lines with two around each, or the last 500 lines. */
export const Viewer = ({ path, line, onEdit }: { path: string; line?: number; onEdit?: () => void }) =>
  isBinary(path) ? <BinaryCard path={path} /> : <TextViewer path={path} line={line} onEdit={onEdit} />;

const TextViewer = ({ path, line, onEdit }: { path: string; line?: number; onEdit?: () => void }) => {
  const { t } = useTranslation();
  const [grepInput, setGrepInput] = useState("");
  const [grep, setGrep] = useState("");
  const [tail, setTail] = useState(!line && path.startsWith("logs/"));
  const [start, setStart] = useState(line ? Math.max(1, line - 50) : 1);
  const query = useInfiniteQuery({
    queryKey: ["files", "read", path, grep, tail, start],
    initialPageParam: start,
    queryFn: ({ pageParam }) =>
      data(
        client.GET("/files/read", {
          params: { query: grep ? { path, grep, context: 2, limit: 200, offset: pageParam } : tail ? { path, tail: 500 } : { path, offset: pageParam, limit: 500 } },
        }),
      ),
    getNextPageParam: (page) => (tail && !grep ? undefined : (page.nextOffset ?? undefined)),
    retry: (count, error) => !(error instanceof ApiError && error.status < 500) && count < 2,
  });
  const first = query.data?.pages[0];
  const lines = useMemo(() => query.data?.pages.flatMap((page) => parseLines(page.content)) ?? [], [query.data]);
  const cut = query.data?.pages.reduce((sum, page) => sum + (page.cutLines ?? 0), 0) ?? 0;
  if (query.error instanceof ApiError && query.error.code === "binary_file") return <BinaryCard path={path} />;
  return (
    <div className="flex min-w-0 flex-col gap-3">
      <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
        {first && (
          <>
            <span>{t("files.lines", { count: first.totalLines })}</span>
            <span>·</span>
            <span>{bytes(first.size)}</span>
            <span>·</span>
            <span>{t("files.modified", { when: dateTime(first.modified) })}</span>
          </>
        )}
        {first?.format === "snbt" && (
          <Badge variant="secondary" className="font-normal" title={t("files.snbtHint")}>
            {t("files.snbt")}
          </Badge>
        )}
        {first && !first.writable && (
          <Badge variant="outline" className="max-w-full font-normal whitespace-normal" title={first.readOnlyReason ?? undefined}>
            {first.readOnlyReason ? t("files.readOnlyBecause", { reason: first.readOnlyReason }) : t("files.readOnly")}
          </Badge>
        )}
      </div>
      <div className="flex flex-wrap gap-2">
        <form
          className="flex min-w-0 flex-1 basis-56 gap-2"
          onSubmit={(event) => {
            event.preventDefault();
            setGrep(grepInput.trim());
          }}
        >
          <div className="relative min-w-0 flex-1">
            <Search className="pointer-events-none absolute top-2.5 left-2.5 size-4 text-muted-foreground" aria-hidden />
            <Input className="pl-8" placeholder={t("files.grep")} aria-label={t("files.grep")} value={grepInput} onChange={(event) => setGrepInput(event.target.value)} />
          </div>
          {grep && (
            <Button
              type="button"
              variant="ghost"
              size="icon"
              aria-label={t("files.clearGrep")}
              onClick={() => {
                setGrep("");
                setGrepInput("");
              }}
            >
              <X className="size-4" />
            </Button>
          )}
        </form>
        <Button variant={tail ? "secondary" : "outline"} size="sm" aria-pressed={tail} onClick={() => setTail(!tail)} disabled={!!grep}>
          {t("files.tail")}
        </Button>
        <Button variant="outline" size="icon" aria-label={t("files.reload")} title={t("files.reload")} onClick={() => query.refetch()}>
          <RefreshCw className="size-4" />
        </Button>
        <Button asChild variant="outline" size="icon" aria-label={t("files.download")} title={t("files.download")}>
          <a href={downloadUrl([path])} download={nameOf(path)}>
            <Download className="size-4" />
          </a>
        </Button>
        {onEdit && first?.writable && first.sha256 && (
          <Button size="sm" onClick={onEdit}>
            <Pencil className="size-4" aria-hidden />
            {t("files.edit")}
          </Button>
        )}
      </div>
      {grep && first?.matches != null && <p className="text-xs text-muted-foreground">{t("files.matches", { count: first.matches })}</p>}
      {cut > 0 && <p className="text-xs text-warning-text">{t("files.cut", { count: cut })}</p>}
      {start > 1 && !grep && !tail && (
        <Button variant="outline" size="sm" className="self-start" onClick={() => setStart(1)}>
          {t("files.fromTop", { line: start })}
        </Button>
      )}
      {query.error ? (
        <ErrorBox error={query.error} />
      ) : query.isPending ? (
        <Loading rows={10} />
      ) : lines.length ? (
        <Lines path={path} lines={lines} grep={grep} mark={grep || tail ? undefined : line} />
      ) : (
        <Empty>{grep ? t("files.noMatches") : t("files.emptyFile")}</Empty>
      )}
      {query.hasNextPage && (
        <Button variant="outline" size="sm" className="self-center" disabled={query.isFetchingNextPage} onClick={() => query.fetchNextPage()}>
          {t("files.more")}
        </Button>
      )}
    </div>
  );
};
