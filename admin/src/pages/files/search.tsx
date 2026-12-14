import { useQuery } from "@tanstack/react-query";
import { Link, useNavigate } from "@tanstack/react-router";
import { File, Search, X } from "lucide-react";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { client, data } from "@/api/client";
import { Empty, ErrorBox, Loading } from "@/components/common";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { bytes, dateTime, number } from "@/lib/format";
import { cn } from "@/lib/utils";

/** The search box: names by default (a glob, or any part of a name), or text inside files. */
export const SearchForm = ({ dir, q, text }: { dir: string; q?: string; text?: boolean }) => {
  const { t } = useTranslation();
  const navigate = useNavigate({ from: "/files" });
  const [input, setInput] = useState(q ?? "");
  const [byText, setByText] = useState(!!text);
  useEffect(() => setInput(q ?? ""), [q]);
  const go = (value: string, inText: boolean) => navigate({ search: { dir: dir || undefined, q: value || undefined, text: value && inText ? true : undefined } });
  return (
    <form
      role="search"
      className="flex min-w-0 flex-wrap gap-2"
      onSubmit={(event) => {
        event.preventDefault();
        go(input.trim(), byText);
      }}
    >
      <div className="relative min-w-0 flex-1 basis-48">
        <Search className="pointer-events-none absolute top-2.5 left-2.5 size-4 text-muted-foreground" aria-hidden />
        <Input
          className="pl-8"
          value={input}
          onChange={(event) => setInput(event.target.value)}
          placeholder={t(byText ? "files.search.textPlaceholder" : "files.search.namePlaceholder")}
          aria-label={t("files.search.label")}
        />
      </div>
      <div className="flex rounded-md border p-0.5" role="group" aria-label={t("files.search.mode")}>
        {[false, true].map((mode) => (
          <button
            key={String(mode)}
            type="button"
            aria-pressed={byText === mode}
            className={cn("rounded px-2.5 text-sm", byText === mode ? "bg-secondary font-medium" : "text-muted-foreground hover:text-foreground")}
            onClick={() => {
              setByText(mode);
              if (q) go(q, mode);
            }}
          >
            {t(mode ? "files.search.text" : "files.search.names")}
          </button>
        ))}
      </div>
      {q && (
        <Button type="button" variant="ghost" size="icon" aria-label={t("files.search.clear")} title={t("files.search.clear")} onClick={() => go("", byText)}>
          <X className="size-4" />
        </Button>
      )}
    </form>
  );
};

/** A plain word finds names containing it; a glob goes to WorldAPI as it is. */
const toGlob = (q: string) => (/[*?[{/]/.test(q) ? q : `*${q}*`);

/** Files under `dir` by name, or the lines that hold the text, each linking to its line. */
export const SearchResults = ({ dir, q, text }: { dir: string; q: string; text?: boolean }) => {
  const { t } = useTranslation();
  const query = useQuery({
    queryKey: ["files", "search", dir, q, !!text],
    queryFn: () =>
      data(
        client.GET("/files/search", {
          params: { query: text ? { path: dir || undefined, grep: q, context: 1, limit: 300 } : { path: dir || undefined, name: toGlob(q), limit: 300 } },
        }),
      ),
  });
  if (query.error) return <ErrorBox error={query.error} />;
  if (!query.data) return <Loading rows={6} />;
  const result = query.data;
  return (
    <div className="flex min-w-0 flex-col gap-3">
      <p className="text-xs text-muted-foreground">
        {t("files.search.found", { count: result.files.length, scanned: number(result.scanned) })}
        {result.truncated && <span className="text-warning-text"> {result.hint ?? t("files.search.truncated")}</span>}
      </p>
      {!result.files.length && <Empty>{t("files.search.nothing")}</Empty>}
      {text
        ? result.files.map((found) => (
            <section key={found.path} className="min-w-0 overflow-hidden rounded-lg border bg-card">
              <Link to="/files" search={{ file: found.path }} className="flex min-w-0 items-center gap-2 border-b bg-muted/40 px-3 py-1.5 text-sm font-medium hover:underline">
                <File className="size-4 shrink-0 text-muted-foreground" aria-hidden />
                <span className="truncate">{found.path}</span>
                {found.matches != null && <span className="ml-auto shrink-0 text-xs font-normal text-muted-foreground">{t("files.matches", { count: found.matches })}</span>}
              </Link>
              <div className="overflow-x-auto font-mono text-xs leading-relaxed">
                {found.lines?.map((line, index) => (
                  <Link
                    key={`${line.line}-${index}`}
                    to="/files"
                    search={{ file: found.path, line: line.line }}
                    className={cn("flex min-w-0 gap-3 px-3 hover:bg-accent", line.match ? "bg-warning/15" : "text-muted-foreground")}
                  >
                    <span className="tabular w-10 shrink-0 text-right select-none">{line.line}</span>
                    <span className="min-w-0 break-all whitespace-pre-wrap">{line.text || " "}</span>
                  </Link>
                ))}
              </div>
            </section>
          ))
        : result.files.length > 0 && (
            <ul className="overflow-hidden rounded-lg border bg-card">
              {result.files.map((found) => (
                <li key={found.path} className="border-b last:border-0">
                  <Link to="/files" search={{ file: found.path }} className="flex min-w-0 items-center gap-2 px-3 py-2 text-sm hover:bg-accent">
                    <File className="size-4 shrink-0 text-muted-foreground" aria-hidden />
                    <span className="min-w-0 flex-1 truncate">{found.path}</span>
                    <span className="tabular shrink-0 text-xs text-muted-foreground">{bytes(found.size)}</span>
                    <span className="hidden shrink-0 text-xs text-muted-foreground sm:inline">{dateTime(found.modified)}</span>
                  </Link>
                </li>
              ))}
            </ul>
          )}
    </div>
  );
};
