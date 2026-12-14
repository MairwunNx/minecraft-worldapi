import { useQuery, useQueryClient } from "@tanstack/react-query";
import { Check, CircleAlert, Loader2 } from "lucide-react";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { toast } from "sonner";
import { ApiError, client, data, type Schema } from "@/api/client";
import { ErrorBox, Loading } from "@/components/common";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { duration, number } from "@/lib/format";
import { useCan } from "@/lib/session";
import { cn } from "@/lib/utils";

type RestartStatus = Schema<"RestartStatus">;
type Stage = "stopping" | "down" | "starting" | "running";
const STAGES: Stage[] = ["stopping", "down", "starting", "running"];

/** What the panel follows: the process that was told to restart or stop, and when its countdown ends. */
interface Watch {
  kind: "restart" | "stop";
  bootId: string;
  at: number;
}

/** GET /server, or null while nothing answers. A 401 still throws, so a session lost on the way leads to sign-in. */
const probe = async () => {
  try {
    return await data(client.GET("/server"));
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) throw error;
    return null;
  }
};

/**
 * Follows a restart or stop the panel scheduled, once its countdown ends: the old process stops, nothing answers, a
 * new bootId starts and then runs. GET /server tells each step by phase and bootId, so the panel waits out a restart
 * on its own, then shows how the new run loaded (GET /server/startup). Lives in the layout, so it follows from any page.
 */
export const RestartWatch = () => {
  const { t } = useTranslation();
  const can = useCan();
  const queryClient = useQueryClient();
  const pending = useQuery<RestartStatus | null>({ queryKey: ["restart"], queryFn: () => null, staleTime: Infinity, gcTime: Infinity }).data;
  const [watch, setWatch] = useState<Watch | null>(null);
  const [stage, setStage] = useState<Stage | null>(null);
  const [downSince, setDownSince] = useState<number | null>(null);
  const [hidden, setHidden] = useState(false);
  const [now, setNow] = useState(Date.now());

  // A newly scheduled restart replaces what was followed; calling it off before its end forgets it.
  useEffect(() => {
    if (pending?.scheduled && pending.bootId && pending.at) {
      const next: Watch = { kind: pending.kind === "stop" ? "stop" : "restart", bootId: pending.bootId, at: Date.parse(pending.at) };
      setWatch((current) => (current?.bootId === next.bootId && current.at === next.at && current.kind === next.kind ? current : next));
      setStage(null);
      setDownSince(null);
      setHidden(false);
    } else if (!pending) setWatch((current) => (current && Date.now() < current.at ? null : current));
  }, [pending]);

  useEffect(() => {
    if (!watch || stage === "running") return;
    const timer = window.setInterval(() => setNow(Date.now()), 1_000);
    return () => window.clearInterval(timer);
  }, [watch, stage]);

  const following = !!watch && now >= watch.at && can("server:read");
  const done = stage === "running";
  const server = useQuery({
    queryKey: ["restart", "probe", watch?.bootId],
    queryFn: probe,
    enabled: following && !done,
    refetchInterval: 1_000,
    retry: false,
    gcTime: 0,
  });

  useEffect(() => {
    if (!following || !server.isFetched || done) return;
    const answer = server.data;
    const next: Stage | null = !answer
      ? "down"
      : answer.bootId === watch.bootId
        ? answer.phase === "stopping"
          ? "stopping"
          : null
        : answer.phase === "running"
          ? "running"
          : answer.phase === "starting"
            ? "starting"
            : null;
    if (!next) return;
    setStage((current) => (current && STAGES.indexOf(current) >= STAGES.indexOf(next) ? current : next));
    if (next === "down") setDownSince((since) => since ?? Date.now());
    // The countdown is over: the banner on the overview has nothing left to count.
    if (next !== "stopping") queryClient.setQueryData(["restart"], null);
  }, [server.data, server.dataUpdatedAt, server.isFetched, following, done, watch, queryClient]);

  // The new process holds new data: every page asks again.
  useEffect(() => {
    if (!done) return;
    void queryClient.invalidateQueries({ predicate: (query) => !["auth", "restart"].includes(String(query.queryKey[0])) });
    if (hidden) {
      toast.success(t("restartWatch.backToast"));
      setWatch(null);
    }
  }, [done, hidden, queryClient, t]);

  const report = useQuery({
    queryKey: ["restart", "startup", server.data?.bootId],
    queryFn: () => data(client.GET("/server/startup")),
    enabled: done && !hidden,
    gcTime: 0,
  });

  if (!watch || !following) return null;
  const close = () => {
    if (done) setWatch(null);
    else setHidden(true);
  };
  const at = stage ? STAGES.indexOf(stage) : -1;
  const slow = stage === "down" && downSince !== null && now - downSince > 90_000;

  return (
    <Dialog open={!hidden} onOpenChange={(open) => !open && close()}>
      <DialogContent className="max-h-[90dvh] overflow-y-auto sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>{t(done ? "restartWatch.doneTitle" : watch.kind === "stop" ? "restartWatch.stopTitle" : "restartWatch.title")}</DialogTitle>
          <DialogDescription>{t(done ? "restartWatch.doneText" : "restartWatch.text")}</DialogDescription>
        </DialogHeader>
        <ol className="flex flex-col gap-2 text-sm" aria-label={t("restartWatch.stages")}>
          {STAGES.map((name, index) => {
            const passed = index < at || (index === at && done);
            const current = !done && (index === at || (at < 0 && index === 0));
            return (
              <li key={name} className={cn("flex items-center gap-2", !passed && !current && "text-muted-foreground")} aria-current={current ? "step" : undefined}>
                {passed ? (
                  <Check className="size-4 shrink-0 text-success" aria-hidden />
                ) : current ? (
                  <Loader2 className="size-4 shrink-0 animate-spin" aria-hidden />
                ) : (
                  <span className="size-4 shrink-0 rounded-full border" aria-hidden />
                )}
                <span className={cn(current && "font-medium")}>{t(`restartWatch.stage.${name}`)}</span>
                {name === "down" && current && downSince !== null && <span className="text-muted-foreground">{duration(Math.max(0, now - downSince))}</span>}
              </li>
            );
          })}
        </ol>
        {stage === "down" && watch.kind === "stop" && <p className="text-sm text-muted-foreground">{t("restartWatch.stopped")}</p>}
        {slow && watch.kind === "restart" && (
          <p className="flex items-start gap-2 text-sm text-warning-text">
            <CircleAlert className="mt-0.5 size-4 shrink-0" aria-hidden />
            {t("restartWatch.slow")}
          </p>
        )}
        {done && (report.error ? <ErrorBox error={report.error} /> : !report.data ? <Loading rows={2} /> : <StartupReport report={report.data} />)}
        <DialogFooter>
          <Button variant={done ? "default" : "outline"} onClick={close}>
            {t(done ? "restartWatch.close" : "restartWatch.hide")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
};

/** How the new run loaded: its time, the plugins or mods that didn't enable, and warnings and errors by source. */
const StartupReport = ({ report }: { report: Schema<"StartupReport"> }) => {
  const { t } = useTranslation();
  const sources = [...report.sources].sort((a, b) => b.errors - a.errors || b.warnings - a.warnings);
  return (
    <section className="flex min-w-0 flex-col gap-3 text-sm" aria-label={t("restartWatch.report")}>
      <p>
        {report.loadSeconds != null ? t("restartWatch.loaded", { seconds: number(report.loadSeconds, 1) }) : t("restartWatch.loadedUnknown")}
        {report.previous?.loadSeconds != null && <span className="text-muted-foreground"> {t("restartWatch.previous", { seconds: number(report.previous.loadSeconds, 1) })}</span>}
      </p>
      {report.notEnabled.length > 0 ? (
        <div className="flex flex-col gap-1.5 rounded-md border border-destructive/30 bg-destructive/5 p-3" role="alert">
          <p className="font-medium text-destructive">{t("restartWatch.notEnabled", { count: report.notEnabled.length })}</p>
          <div className="flex flex-wrap gap-1.5">
            {report.notEnabled.map((name) => (
              <Badge key={name} variant="outline">
                {name}
              </Badge>
            ))}
          </div>
        </div>
      ) : (
        <p className="text-muted-foreground">{t("restartWatch.allEnabled")}</p>
      )}
      <p>{t("restartWatch.counts", { errors: report.errors, warnings: report.warnings })}</p>
      {sources.length > 0 && (
        <ul className="flex max-h-72 flex-col divide-y overflow-y-auto rounded-md border">
          {sources.map((source) => {
            const lines = [...(source.firstErrors ?? []).map((line) => ({ ...line, error: true })), ...(source.firstWarnings ?? []).map((line) => ({ ...line, error: false }))];
            const head = (
              <span className="flex min-w-0 flex-1 items-center gap-2">
                <span className="min-w-0 flex-1 truncate font-medium">{source.source}</span>
                {source.errors > 0 && <Badge variant="destructive">{t("restartWatch.errors", { count: source.errors })}</Badge>}
                {source.warnings > 0 && <Badge variant="secondary">{t("restartWatch.warnings", { count: source.warnings })}</Badge>}
              </span>
            );
            return (
              <li key={source.source} className="px-3 py-2">
                {lines.length ? (
                  <details>
                    <summary className="flex cursor-pointer items-center gap-2">{head}</summary>
                    <ul className="mt-2 flex flex-col gap-1 font-mono text-xs">
                      {lines.map((line, index) => (
                        <li key={index} className={cn("break-words whitespace-pre-wrap", line.error ? "text-destructive" : "text-warning-text")}>
                          <span className="text-muted-foreground select-none">{line.at} </span>
                          {line.message}
                        </li>
                      ))}
                    </ul>
                  </details>
                ) : (
                  head
                )}
              </li>
            );
          })}
        </ul>
      )}
      {!report.logRead && sources.length > 0 && <p className="text-xs text-muted-foreground">{t("restartWatch.noLines")}</p>}
    </section>
  );
};
