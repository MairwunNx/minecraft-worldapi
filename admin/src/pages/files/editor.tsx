import { useQuery, useQueryClient } from "@tanstack/react-query";
import { structuredPatch } from "diff";
import { AlertTriangle, CornerDownRight } from "lucide-react";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { toast } from "sonner";
import { ApiError, client, data, type Schema } from "@/api/client";
import { CodeEditor, type EditorTarget } from "@/components/code-editor";
import { Empty, ErrorBox, Loading } from "@/components/common";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { number } from "@/lib/format";
import { errorText, showError } from "@/lib/forms";
import { cn } from "@/lib/utils";
import { useNoteApply } from "./apply";
import { refreshFiles } from "./shared";
import { parseLines } from "./viewer";

/** Requests carry old and new text, so the panel edits files up to about this size. */
const MAX_EDIT = 400_000;

/** The whole file as text, read in pages of 2000 lines; refuses files with cut lines or too large to send back. */
const loadText = async (path: string) => {
  const lines: string[] = [];
  let offset: number | undefined = 1;
  let sha: string | undefined;
  while (offset !== undefined) {
    const page: Schema<"FileContent"> = await data(client.GET("/files/read", { params: { query: { path, offset, limit: 2000 } } }));
    if (page.size > MAX_EDIT) throw new Error("too_large");
    if (page.cutLines) throw new Error("cut");
    if (sha && page.sha256 !== sha) throw new Error("changed");
    sha = page.sha256 ?? undefined;
    lines.push(...parseLines(page.content).map((line) => line.text));
    offset = page.nextOffset ?? undefined;
  }
  return { text: lines.join("\n"), sha: sha ?? "" };
};

const Diff = ({ path, before, after }: { path: string; before: string; after: string }) => {
  const { t } = useTranslation();
  // Both end with a line break here, so a line added at the end doesn't show the old last line as changed.
  const patch = structuredPatch(path, path, `${before}\n`, `${after}\n`, undefined, undefined, { context: 3 });
  if (!patch.hunks.length) return <Empty>{t("files.noChanges")}</Empty>;
  return (
    <div className="max-h-[50dvh] overflow-auto rounded-lg border bg-card font-mono text-xs leading-relaxed">
      {patch.hunks.map((hunk) => {
        let old = hunk.oldStart;
        let next = hunk.newStart;
        return (
          <table key={`${hunk.oldStart}-${hunk.newStart}`} className="w-full border-collapse">
            <tbody>
              <tr>
                <td colSpan={3} className="bg-muted/60 px-2 py-0.5 text-muted-foreground">
                  @@ −{hunk.oldStart},{hunk.oldLines} +{hunk.newStart},{hunk.newLines} @@
                </td>
              </tr>
              {hunk.lines
                .filter((line) => !line.startsWith("\\"))
                .map((line, index) => {
                  const sign = line[0];
                  const numbers = sign === "-" ? [old++, ""] : sign === "+" ? ["", next++] : [old++, next++];
                  return (
                    <tr key={index} className={cn(sign === "-" && "bg-destructive/10", sign === "+" && "bg-success/15")}>
                      <td className="tabular w-px px-1.5 text-right whitespace-nowrap text-muted-foreground select-none">{numbers[0]}</td>
                      <td className="tabular w-px border-r px-1.5 text-right whitespace-nowrap text-muted-foreground select-none">{numbers[1]}</td>
                      <td className="px-2 break-all whitespace-pre-wrap">
                        <span className="select-none" aria-hidden>
                          {sign === " " ? " " : sign}{" "}
                        </span>
                        <span className="sr-only">{sign === "-" ? t("files.removed") : sign === "+" ? t("files.added") : ""}</span>
                        {line.slice(1) || " "}
                      </td>
                    </tr>
                  );
                })}
            </tbody>
          </table>
        );
      })}
    </div>
  );
};

type Written = Schema<"FileWritten">;
type Syntax = Schema<"SyntaxError">;

/** Where WorldAPI's parser stopped: the message, the lines around it, and a way to the line. */
const SyntaxProblem = ({ syntax, onGo, onForce, busy }: { syntax: Syntax; onGo: () => void; onForce: () => void; busy: boolean }) => {
  const { t } = useTranslation();
  return (
    <div role="alert" className="flex flex-col gap-2 rounded-lg border border-destructive/30 bg-destructive/5 p-3 text-sm">
      <p className="flex items-start gap-2">
        <AlertTriangle className="mt-0.5 size-4 shrink-0 text-destructive" aria-hidden />
        <span className="min-w-0 break-words">
          {t(syntax.column ? "files.syntax.at" : "files.syntax.atLine", { format: syntax.format.toUpperCase(), line: syntax.line, column: syntax.column })} {syntax.message}
        </span>
      </p>
      <pre className="overflow-x-auto rounded-md border bg-card p-2 font-mono text-xs">{syntax.context}</pre>
      <div className="flex flex-wrap gap-2">
        <Button size="sm" variant="outline" onClick={onGo}>
          <CornerDownRight className="size-4" aria-hidden />
          {t("files.syntax.go", { line: syntax.line })}
        </Button>
        <Button size="sm" variant="ghost" onClick={onForce} disabled={busy}>
          {t("files.syntax.force")}
        </Button>
      </div>
    </div>
  );
};

/** What the save would do, from the dry run: what the file was checked as, warnings, and how it takes effect. */
const CheckSummary = ({ result }: { result: Written }) => {
  const { t } = useTranslation();
  const apply = result.apply;
  return (
    <div className="flex flex-col gap-1 text-xs text-muted-foreground">
      {result.checkedAs && <p>{t("files.checkedAs", { format: result.checkedAs.toUpperCase() })}</p>}
      {result.warnings?.map((warning) => (
        <p key={warning} className="text-warning-text">
          {warning}
        </p>
      ))}
      {apply && (
        <p>
          {apply.how === "none" ? t("files.apply.now") : apply.how === "restart" ? t("files.apply.afterRestart") : t("files.apply.afterCommand", { command: apply.command })}{" "}
          {apply.reason}
        </p>
      )}
    </div>
  );
};

/**
 * Edits the whole text. Before saving, WorldAPI checks the change without writing it (`dryRun`): the syntax by the
 * file's extension, the permissions, and whether the file changed. The save then replaces the old text with the new
 * through POST /files/edit, so the file keeps its last line break, and sends the sha256 it read: if someone changed
 * the file meanwhile, WorldAPI answers 409 and nothing is lost.
 */
export const Editor = ({ path, line, onClose }: { path: string; line?: number; onClose: () => void }) => {
  const { t } = useTranslation();
  const queryClient = useQueryClient();
  const noteApply = useNoteApply();
  const loaded = useQuery({ queryKey: ["files", "edit", path], queryFn: () => loadText(path), staleTime: Infinity, gcTime: 0, retry: false });
  const [text, setText] = useState<string | null>(null);
  const [goto, setGoto] = useState<EditorTarget | undefined>(line ? { line, at: Date.now() } : undefined);
  const [syntax, setSyntax] = useState<Syntax | null>(null);
  const [review, setReview] = useState<{ result: Written; force: boolean } | null>(null);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    if (loaded.data) setText(loaded.data.text);
  }, [loaded.data]);
  if (loaded.error) {
    const reason = loaded.error instanceof ApiError ? errorText(loaded.error) : t(`files.cannotEdit.${loaded.error.message}`, { defaultValue: errorText(loaded.error) });
    return (
      <div className="flex flex-col gap-3">
        <ErrorBox error={new ApiError(0, "edit", reason)} />
        <Button variant="outline" className="self-start" onClick={onClose}>
          {t("common.back")}
        </Button>
      </div>
    );
  }
  if (!loaded.data || text === null) return <Loading rows={10} />;
  const original = loaded.data;
  const send = (dryRun: boolean, force: boolean) =>
    original.text
      ? data(client.POST("/files/edit", { body: { path, edits: [{ oldText: original.text, newText: text }], expectedSha256: original.sha, dryRun, force } }))
      : data(client.PUT("/files/write", { body: { path, content: text, expectedSha256: original.sha, dryRun, force } }));
  const failed = (error: unknown) => {
    if (error instanceof ApiError && error.code === "invalid_syntax" && error.detail?.syntax) {
      const found = error.detail.syntax;
      setSyntax(found);
      setGoto({ line: found.line, column: found.column, at: Date.now() });
    } else if (error instanceof ApiError && error.status === 409) toast.error(t("files.conflict"));
    else showError(error);
  };
  const check = async (force: boolean) => {
    setBusy(true);
    try {
      const result = await send(true, force);
      setSyntax(null);
      setReview({ result, force });
    } catch (error) {
      failed(error);
    } finally {
      setBusy(false);
    }
  };
  const save = async () => {
    setBusy(true);
    try {
      const result = await send(false, review?.force ?? false);
      toast.success(t("files.saved", { added: number(result.added), removed: number(result.removed) }), { description: result.apply ? undefined : result.note });
      noteApply([{ path, apply: result.apply }]);
      await refreshFiles(queryClient);
      onClose();
    } catch (error) {
      setReview(null);
      failed(error);
    } finally {
      setBusy(false);
    }
  };
  return (
    <div className="flex flex-col gap-3">
      {syntax && <SyntaxProblem syntax={syntax} busy={busy} onGo={() => setGoto({ line: syntax.line, column: syntax.column, at: Date.now() })} onForce={() => check(true)} />}
      <CodeEditor path={path} value={original.text} onChange={setText} label={t("files.editorLabel", { path })} goto={goto} />
      <div className="flex flex-wrap justify-end gap-2">
        <Button variant="outline" onClick={onClose}>
          {t("common.cancel")}
        </Button>
        <Button onClick={() => check(false)} disabled={text === original.text || busy}>
          {t("files.review")}
        </Button>
      </div>
      <Dialog open={!!review} onOpenChange={(open) => !open && setReview(null)}>
        <DialogContent className="sm:max-w-3xl">
          <DialogHeader>
            <DialogTitle>{t("files.reviewTitle")}</DialogTitle>
            <DialogDescription className="break-all">{path}</DialogDescription>
          </DialogHeader>
          <Diff path={path} before={original.text} after={text} />
          {review && <CheckSummary result={review.result} />}
          <DialogFooter>
            <Button variant="outline" onClick={() => setReview(null)} disabled={busy}>
              {t("files.keepEditing")}
            </Button>
            <Button onClick={save} disabled={busy}>
              {review?.force ? t("files.saveAnyway") : t("files.save")}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
};
