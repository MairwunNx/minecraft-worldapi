import { useQuery, useQueryClient } from "@tanstack/react-query";
import { SendHorizontal, Trash2, TriangleAlert } from "lucide-react";
import { useLayoutEffect, useRef, useState } from "react";
import { Trans, useTranslation } from "react-i18next";
import { client, data, type Schema } from "@/api/client";
import { ErrorBox, Loading } from "@/components/common";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { duration, time } from "@/lib/format";
import { errorText } from "@/lib/forms";

interface Run {
  id: number;
  at: string;
  command: string;
  cwd?: string;
  result?: Schema<"ShellResult">;
  error?: string;
}

/** This visit's commands; they stay while the panel is open, so leaving the page keeps them. */
const HISTORY = ["shell", "history"];
let ids = 0;

/**
 * Shell commands on the host, in the server folder (POST /server/shell). host:execute shows the tab; config.yml
 * shell.enabled, which only someone on the host can turn on, decides whether it runs anything.
 */
export const ShellTab = () => {
  const { t } = useTranslation();
  const info = useQuery({ queryKey: ["shell", "info"], queryFn: () => data(client.GET("/server/shell")), staleTime: 30_000 });
  if (info.error) return <ErrorBox error={info.error} />;
  if (!info.data) return <Loading rows={3} />;
  if (!info.data.enabled)
    return (
      <div className="flex flex-col gap-2 rounded-lg border bg-card p-4 text-sm" role="status">
        <p className="font-medium">{t("shell.off")}</p>
        <p className="text-muted-foreground">
          <Trans i18nKey="shell.offText" components={{ code: <code className="rounded bg-muted px-1 py-0.5 font-mono text-xs" /> }} />
        </p>
        <pre className="overflow-x-auto rounded-md bg-muted p-3 font-mono text-xs">{"shell:\n  enabled: true"}</pre>
      </div>
    );
  return <Shell info={info.data} />;
};

const Shell = ({ info }: { info: Schema<"ShellInfo"> }) => {
  const { t } = useTranslation();
  const queryClient = useQueryClient();
  const runs = useQuery<Run[]>({ queryKey: HISTORY, queryFn: () => [], staleTime: Infinity, gcTime: Infinity }).data ?? [];
  const update = (change: (current: Run[]) => Run[]) => queryClient.setQueryData<Run[]>(HISTORY, (current) => change(current ?? []));
  const [command, setCommand] = useState("");
  const [cwd, setCwd] = useState("");
  const [seconds, setSeconds] = useState(String(info.defaultTimeoutSeconds));
  const [busy, setBusy] = useState(false);
  const cursor = useRef(-1);
  const box = useRef<HTMLDivElement>(null);
  const past = [...new Set(runs.map((run) => run.command).reverse())];

  useLayoutEffect(() => {
    if (box.current) box.current.scrollTop = box.current.scrollHeight;
  }, [runs]);

  const timeout = Math.max(1, Math.min(info.maxTimeoutSeconds, Number.parseInt(seconds, 10) || info.defaultTimeoutSeconds));
  const run = async () => {
    const text = command.trim();
    if (!text || busy) return;
    const folder = cwd.trim().replace(/^\/+|\/+$/g, "") || undefined;
    const entry: Run = { id: ids++, at: new Date().toISOString(), command: text, cwd: folder };
    cursor.current = -1;
    setCommand("");
    setBusy(true);
    update((current) => [...current, entry]);
    try {
      const result = await data(client.POST("/server/shell", { body: { command: text, cwd: folder, timeoutSeconds: timeout } }));
      update((current) => current.map((other) => (other.id === entry.id ? { ...entry, result } : other)));
    } catch (error) {
      update((current) => current.map((other) => (other.id === entry.id ? { ...entry, error: errorText(error) } : other)));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="flex flex-col gap-3">
      <p className="flex items-start gap-2 text-sm text-muted-foreground">
        <TriangleAlert className="mt-0.5 size-4 shrink-0 text-warning-text" aria-hidden />
        <span>{t("shell.text", { shell: info.shell })}</span>
      </p>
      <div ref={box} className="h-[50dvh] min-h-64 overflow-auto rounded-lg border bg-card p-2 font-mono text-xs leading-relaxed" role="log" aria-live="polite">
        {!runs.length && <p className="p-2 text-muted-foreground">{t("shell.empty")}</p>}
        {runs.map((run) => (
          <div key={run.id} className="mb-2 rounded border-l-2 border-primary bg-primary/5 px-2 py-1">
            <div className="font-semibold break-all text-primary">
              <span className="font-normal text-muted-foreground select-none">
                {time(run.at)} {run.cwd ? `${run.cwd} ` : ""}${" "}
              </span>
              {run.command}
            </div>
            {run.error ? (
              <div className="break-words whitespace-pre-wrap text-destructive">{run.error}</div>
            ) : !run.result ? (
              <div className="text-muted-foreground">{t("shell.running")}</div>
            ) : (
              <>
                {run.result.output ? (
                  <pre className="break-words whitespace-pre-wrap">{run.result.output}</pre>
                ) : (
                  <div className="text-muted-foreground">{t("shell.noOutput")}</div>
                )}
                <div className="mt-1 flex flex-wrap items-center gap-1.5 font-sans">
                  {run.result.timedOut ? (
                    <Badge variant="destructive">{t("shell.timedOut")}</Badge>
                  ) : (
                    <Badge variant={run.result.exitCode === 0 ? "secondary" : "destructive"}>{t("shell.exit", { code: run.result.exitCode })}</Badge>
                  )}
                  <span className="text-muted-foreground">{duration(run.result.durationMs)}</span>
                  {run.result.truncated && <span className="text-muted-foreground">· {t("shell.truncated")}</span>}
                </div>
              </>
            )}
          </div>
        ))}
      </div>
      <form
        className="flex flex-col gap-2"
        onSubmit={(event) => {
          event.preventDefault();
          void run();
        }}
      >
        <div className="flex gap-2">
          <Input
            className="min-w-0 flex-1 font-mono"
            placeholder={t("shell.command")}
            aria-label={t("shell.command")}
            autoComplete="off"
            spellCheck={false}
            value={command}
            onChange={(event) => setCommand(event.target.value)}
            onKeyDown={(event) => {
              if (event.key !== "ArrowUp" && event.key !== "ArrowDown") return;
              event.preventDefault();
              const next = event.key === "ArrowUp" ? Math.min(past.length - 1, cursor.current + 1) : Math.max(-1, cursor.current - 1);
              cursor.current = next;
              setCommand(next < 0 ? "" : past[next]);
            }}
          />
          <Button type="submit" disabled={busy || !command.trim()}>
            <SendHorizontal className="size-4" aria-hidden />
            <span className="hidden sm:inline">{t("shell.run")}</span>
          </Button>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Input
            className="min-w-0 flex-1 basis-40 font-mono"
            placeholder={t("shell.cwd")}
            aria-label={t("shell.cwd")}
            autoComplete="off"
            spellCheck={false}
            value={cwd}
            onChange={(event) => setCwd(event.target.value)}
          />
          <label className="flex items-center gap-2 text-sm text-muted-foreground">
            {t("shell.timeout")}
            <Input
              className="w-20"
              type="number"
              min={1}
              max={info.maxTimeoutSeconds}
              inputMode="numeric"
              value={seconds}
              onChange={(event) => setSeconds(event.target.value)}
            />
          </label>
          <Button
            type="button"
            variant="outline"
            size="icon"
            disabled={!runs.length || busy}
            onClick={() => queryClient.setQueryData<Run[]>(HISTORY, [])}
            aria-label={t("shell.clear")}
            title={t("shell.clear")}
          >
            <Trash2 className="size-4" />
          </Button>
        </div>
      </form>
    </div>
  );
};

