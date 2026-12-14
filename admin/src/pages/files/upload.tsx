import { useQueryClient } from "@tanstack/react-query";
import { Check, CircleAlert, Loader2 } from "lucide-react";
import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { toast } from "sonner";
import { ApiError, client, data, type Schema } from "@/api/client";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { bytes } from "@/lib/format";
import { errorText, showError } from "@/lib/forms";
import { useCan } from "@/lib/session";
import { useNoteApply } from "./apply";
import { isProgram, isZip, join, refreshFiles } from "./shared";

type Uploaded = Schema<"FileUploaded">;

interface Item {
  file: File;
  extract: boolean;
  state: "waiting" | "sending" | "done" | "exists" | "failed";
  message?: string;
}

/** Where an item goes: the file under its name, or a zip's folder named after it. */
const target = (dir: string, item: Item) => join(dir, item.extract ? item.file.name.replace(/\.zip$/i, "") : item.file.name);

/** The bytes go as they are; WorldAPI reads the body as a stream, so large jars and zips never sit in memory there. */
const send = (path: string, file: File, extract: boolean, overwrite: boolean) =>
  data(
    client.PUT("/files/upload", {
      params: { query: { path, extract: extract || undefined, overwrite: overwrite || undefined, createFolders: true } },
      body: file as unknown as string,
      bodySerializer: (body: unknown) => body as BodyInit,
      headers: { "Content-Type": "application/octet-stream" },
    }),
  );

/**
 * Files dropped on a folder or picked with the button, sent one by one. A file that's there stays until you say to
 * replace it; a zip unpacks into a folder of its name when you leave “Unpack” on.
 */
export const UploadDialog = ({ dir, files, taken, onClose }: { dir: string; files: File[]; taken: Set<string>; onClose: () => void }) => {
  const { t } = useTranslation();
  const can = useCan();
  const queryClient = useQueryClient();
  const noteApply = useNoteApply();
  const [items, setItems] = useState<Item[]>([]);
  const [busy, setBusy] = useState(false);
  useEffect(() => setItems(files.map((file) => ({ file, extract: isZip(file.name), state: "waiting" }))), [files]);
  const update = (index: number, change: Partial<Item>) => setItems((current) => current.map((item, i) => (i === index ? { ...item, ...change } : item)));
  const run = async (which: Item["state"], overwrite: boolean) => {
    setBusy(true);
    const applied: Array<{ path: string; apply?: Uploaded["apply"] }> = [];
    let sent = 0;
    for (const [index, item] of items.entries()) {
      if (item.state !== which) continue;
      const path = target(dir, item);
      if (!item.extract && isProgram(path) && !can("host:execute")) {
        update(index, { state: "failed", message: t("files.upload.needsHost") });
        continue;
      }
      // A name the folder already lists asks first, without a request WorldAPI would refuse with 409.
      if (!overwrite && !item.extract && taken.has(item.file.name.toLowerCase())) {
        update(index, { state: "exists" });
        continue;
      }
      update(index, { state: "sending", message: undefined });
      try {
        const result = await send(path, item.file, item.extract, overwrite);
        sent++;
        applied.push({ path: result.path, apply: result.apply });
        update(index, {
          state: "done",
          message: result.extracted ? t("files.upload.extracted", { count: result.extracted.files, path: result.path }) : result.created ? undefined : t("files.upload.replaced"),
        });
      } catch (error) {
        if (error instanceof ApiError && error.code === "file_exists" && !overwrite) update(index, { state: "exists" });
        else update(index, { state: "failed", message: errorText(error) });
      }
    }
    noteApply(applied);
    if (sent) {
      toast.success(t("files.upload.done", { count: sent }));
      await refreshFiles(queryClient);
    }
    setBusy(false);
  };
  const existing = items.filter((item) => item.state === "exists").length;
  const waiting = items.filter((item) => item.state === "waiting").length;
  return (
    <Dialog open={files.length > 0} onOpenChange={(open) => !open && !busy && onClose()}>
      <DialogContent className="sm:max-w-xl">
        <DialogHeader>
          <DialogTitle>{t("files.upload.title")}</DialogTitle>
          <DialogDescription className="break-all">{t("files.upload.into", { folder: dir || t("files.root") })}</DialogDescription>
        </DialogHeader>
        <ul className="flex max-h-[50dvh] flex-col gap-2 overflow-y-auto">
          {items.map((item, index) => (
            <li key={`${item.file.name}-${index}`} className="flex min-w-0 flex-col gap-1 rounded-md border p-2 text-sm">
              <div className="flex min-w-0 items-center gap-2">
                {item.state === "sending" ? (
                  <Loader2 className="size-4 shrink-0 animate-spin text-muted-foreground" aria-hidden />
                ) : item.state === "done" ? (
                  <Check className="size-4 shrink-0 text-success" aria-hidden />
                ) : item.state === "failed" || item.state === "exists" ? (
                  <CircleAlert className="size-4 shrink-0 text-destructive" aria-hidden />
                ) : null}
                <span className="min-w-0 flex-1 truncate font-medium">{item.file.name}</span>
                <span className="tabular shrink-0 text-xs text-muted-foreground">{bytes(item.file.size)}</span>
              </div>
              {isZip(item.file.name) && item.state === "waiting" && (
                <Label className="flex items-center gap-2 text-xs font-normal">
                  <Checkbox checked={item.extract} onCheckedChange={(checked) => update(index, { extract: checked === true })} />
                  {t("files.upload.extract", { folder: item.file.name.replace(/\.zip$/i, "") })}
                </Label>
              )}
              {item.state === "exists" && <p className="text-xs text-muted-foreground">{t("files.upload.isThere")}</p>}
              {item.message && <p className={item.state === "done" ? "text-xs text-muted-foreground" : "text-xs break-words text-destructive"}>{item.message}</p>}
            </li>
          ))}
        </ul>
        {existing > 0 && !busy && (
          <div role="alert" className="flex flex-col gap-2 rounded-md border border-warning/50 bg-warning/10 p-3 text-sm sm:flex-row sm:items-center">
            <p className="min-w-0 flex-1">{t("files.upload.exists", { count: existing })}</p>
            <Button size="sm" variant="destructive" onClick={() => run("exists", true)}>
              {t("files.replace")}
            </Button>
          </div>
        )}
        <DialogFooter>
          <Button variant="outline" onClick={onClose} disabled={busy}>
            {waiting ? t("common.cancel") : t("common.done")}
          </Button>
          {waiting > 0 && (
            <Button onClick={() => run("waiting", false)} disabled={busy}>
              {t("files.upload.send", { count: waiting })}
            </Button>
          )}
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
};

const nameFromUrl = (url: string) => {
  try {
    return decodeURIComponent(new URL(url).pathname.split("/").filter(Boolean).pop() ?? "");
  } catch {
    return "";
  }
};

/** WorldAPI downloads a URL into the folder itself: a plugin's jar, a data pack, a zip to unpack. */
export const FetchDialog = ({ dir, open, onClose }: { dir: string; open: boolean; onClose: () => void }) => {
  const { t } = useTranslation();
  const can = useCan();
  const queryClient = useQueryClient();
  const noteApply = useNoteApply();
  const [url, setUrl] = useState("");
  const [name, setName] = useState("");
  const [named, setNamed] = useState(false);
  const [extract, setExtract] = useState(false);
  const [exists, setExists] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    if (!open) {
      setUrl("");
      setName("");
      setNamed(false);
      setExtract(false);
      setExists(null);
    }
  }, [open]);
  const shown = named ? name : nameFromUrl(url);
  const path = join(dir, extract ? shown.replace(/\.zip$/i, "") : shown);
  const blocked = !extract && isProgram(path) && !can("host:execute");
  const submit = async (overwrite: boolean) => {
    setBusy(true);
    try {
      const result = await data(client.POST("/files/fetch", { body: { url: url.trim(), path, overwrite, extract, createFolders: true } }));
      toast.success(t("files.fetch.done", { path: result.path, size: bytes(result.size) }));
      noteApply([{ path: result.path, apply: result.apply }]);
      await refreshFiles(queryClient);
      onClose();
    } catch (error) {
      if (error instanceof ApiError && error.code === "file_exists" && !overwrite) setExists(t("files.fetch.exists", { path }));
      else showError(error);
    } finally {
      setBusy(false);
    }
  };
  return (
    <Dialog open={open} onOpenChange={(next) => !next && !busy && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{t("files.fetch.title")}</DialogTitle>
          <DialogDescription>{t("files.fetch.text")}</DialogDescription>
        </DialogHeader>
        <form
          id="fetch-form"
          className="flex flex-col gap-3"
          onSubmit={(event) => {
            event.preventDefault();
            submit(false);
          }}
        >
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="fetch-url">{t("files.fetch.url")}</Label>
            <Input id="fetch-url" type="url" required value={url} placeholder="https://" onChange={(event) => setUrl(event.target.value)} />
          </div>
          <div className="flex flex-col gap-1.5">
            <Label htmlFor="fetch-name">{t("files.fetch.name")}</Label>
            <Input
              id="fetch-name"
              required
              value={shown}
              onChange={(event) => {
                setNamed(true);
                setName(event.target.value);
              }}
            />
            <p className="text-xs break-all text-muted-foreground">{t("files.fetch.goesTo", { path: path || "…" })}</p>
          </div>
          {isZip(shown) && (
            <Label className="flex items-center gap-2 font-normal">
              <Checkbox checked={extract} onCheckedChange={(checked) => setExtract(checked === true)} />
              {t("files.upload.extract", { folder: shown.replace(/\.zip$/i, "") })}
            </Label>
          )}
          {blocked && <p className="text-sm text-destructive">{t("files.upload.needsHost")}</p>}
          {exists && (
            <div role="alert" className="flex flex-col gap-2 rounded-md border border-warning/50 bg-warning/10 p-3 text-sm">
              <p className="break-words">{exists}</p>
              <Button type="button" size="sm" variant="destructive" className="self-start" disabled={busy} onClick={() => submit(true)}>
                {t("files.replace")}
              </Button>
            </div>
          )}
        </form>
        <DialogFooter>
          <Button variant="outline" onClick={onClose} disabled={busy}>
            {t("common.cancel")}
          </Button>
          <Button type="submit" form="fetch-form" disabled={busy || blocked || !url.trim() || !shown.trim()}>
            {busy && <Loader2 className="size-4 animate-spin" aria-hidden />}
            {t("files.fetch.start")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
};
