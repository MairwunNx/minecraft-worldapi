import { useQuery, useQueryClient } from "@tanstack/react-query";
import { Play, RotateCcw, X } from "lucide-react";
import { useTranslation } from "react-i18next";
import { toast } from "sonner";
import { client, data } from "@/api/client";
import { Confirm } from "@/components/common";
import { Button } from "@/components/ui/button";
import { showError } from "@/lib/forms";
import { useCan } from "@/lib/session";
import type { ApplyChange } from "./shared";

/** A change waiting for a command or a restart, with the files that need it. */
interface Pending {
  how: "command" | "restart";
  command?: string | null;
  reason: string;
  paths: string[];
}

/** Outside the "files" key, so refreshing the lists keeps what's still to apply. */
const KEY = ["fileApply"];

/** Remembers what written files need, one entry per command or restart; "none" needs nothing and isn't kept. */
export const useNoteApply = () => {
  const queryClient = useQueryClient();
  return (changes: Array<{ path: string; apply?: ApplyChange | null }>) => {
    const pending = [...(queryClient.getQueryData<Pending[]>(KEY) ?? [])];
    for (const { path, apply } of changes) {
      if (!apply || apply.how === "none") continue;
      const same = pending.findIndex((item) => item.how === apply.how && (item.command ?? null) === (apply.command ?? null));
      if (same < 0) pending.push({ how: apply.how, command: apply.command, reason: apply.reason, paths: [path] });
      else if (!pending[same].paths.includes(path)) pending[same] = { ...pending[same], paths: [...pending[same].paths, path] };
    }
    queryClient.setQueryData(KEY, pending);
  };
};

/**
 * What the last writes need to take effect, as WorldAPI's `apply` tells: a command to run or a restart. WorldAPI runs
 * neither by itself, so the buttons ask first, and they show only with server:console or server:control.
 */
export const ApplyHints = () => {
  const { t } = useTranslation();
  const can = useCan();
  const queryClient = useQueryClient();
  const pending = useQuery<Pending[]>({ queryKey: KEY, queryFn: () => [], staleTime: Infinity, gcTime: Infinity }).data ?? [];
  if (!pending.length) return null;
  const drop = (item: Pending) => queryClient.setQueryData<Pending[]>(KEY, (current) => current?.filter((other) => other !== item));
  const run = async (item: Pending) => {
    try {
      const result = await data(client.POST("/server/commands", { body: { command: item.command! } }));
      const output = result.output.join("\n").trim();
      if (result.success) toast.success(t("files.apply.ran", { command: item.command }), { description: output || undefined });
      else toast.error(t("files.apply.failed", { command: item.command }), { description: output || undefined });
      drop(item);
    } catch (error) {
      showError(error);
      throw error;
    }
  };
  const restart = async (item: Pending) => {
    try {
      const status = await data(client.POST("/server/restart", { body: { countdownSeconds: 60 } }));
      queryClient.setQueryData(["restart"], { ...status, kind: status.kind ?? "restart" });
      toast.success(t("control.restartScheduled", { seconds: 60 }));
      drop(item);
    } catch (error) {
      showError(error);
      throw error;
    }
  };
  return (
    <div className="mb-4 flex flex-col gap-2" role="status">
      {pending.map((item) => (
        <div key={`${item.how}:${item.command ?? ""}`} className="flex flex-col gap-2 rounded-lg border border-warning/50 bg-warning/10 p-3 text-sm sm:flex-row sm:items-center">
          <div className="min-w-0 flex-1">
            <p className="font-medium">
              {item.how === "restart" ? t("files.apply.restart") : t("files.apply.command")}
              {item.how === "command" && <code className="ml-1.5 rounded bg-muted px-1 py-0.5 font-mono text-xs break-all">{item.command}</code>}
            </p>
            <p className="text-xs break-words text-muted-foreground">
              {item.reason} {t("files.apply.files", { count: item.paths.length, paths: item.paths.slice(0, 3).join(", ") })}
            </p>
          </div>
          <div className="flex shrink-0 flex-wrap gap-2">
            {item.how === "command" && can("server:console") && (
              <Confirm
                label={
                  <>
                    <Play className="size-4" aria-hidden />
                    {t("files.apply.run")}
                  </>
                }
                title={t("files.apply.runTitle")}
                text={t("files.apply.runText", { command: item.command })}
                action={t("files.apply.run")}
                onConfirm={() => run(item)}
              />
            )}
            {item.how === "restart" && can("server:control") && (
              <Confirm
                label={
                  <>
                    <RotateCcw className="size-4" aria-hidden />
                    {t("control.restart")}
                  </>
                }
                title={t("control.restartTitle")}
                text={t("control.restartText", { seconds: 60 })}
                action={t("control.restart")}
                onConfirm={() => restart(item)}
              />
            )}
            <Button variant="ghost" size="icon" className="size-8" aria-label={t("files.apply.dismiss")} title={t("files.apply.dismiss")} onClick={() => drop(item)}>
              <X className="size-4" />
            </Button>
          </div>
        </div>
      ))}
    </div>
  );
};
