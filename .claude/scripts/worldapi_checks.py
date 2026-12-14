#!/usr/bin/env python3
"""
WorldAPI's own checks for the smoke scripts, which call it with --check:

  prepare <server folder>   before the server starts: writes WorldAPI's config.yml with a known token,
                            a free port, and shell.enabled, so the checks reach every endpoint
  check <server folder>     once the server is up: calls the endpoints and exits 1 on the first failure

SMOKE_PLATFORM (paper, fabric, or neoforge) says where the config goes. Standard library only.
"""
import hashlib
import io
import json
import os
import secrets
import socket
import sys
import urllib.error
import urllib.parse
import urllib.request
import zipfile

FOLDER = "smoke-check"


def config_path(server):
    platform = os.environ.get("SMOKE_PLATFORM", "paper")
    inner = ("plugins", "WorldAPI") if platform == "paper" else ("config", "worldapi")
    return os.path.join(server, *inner, "config.yml")


def free_port():
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        return probe.getsockname()[1]


def prepare(server):
    path = config_path(server)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    token = "smoke-" + secrets.token_hex(16)
    port = free_port()
    with open(path, "w") as file:
        file.write("http:\n  host: 127.0.0.1\n  port: %d\n" % port)
        file.write("auth:\n  tokens:\n    - name: smoke\n      token: \"%s\"\n      scopes: [owner]\n" % token)
        file.write("shell:\n  enabled: true\nmetrics: false\n")
    with open(os.path.join(server, "worldapi-smoke.json"), "w") as file:
        json.dump({"port": port, "token": token}, file)


class Api:
    def __init__(self, server):
        with open(os.path.join(server, "worldapi-smoke.json")) as file:
            settings = json.load(file)
        self.base = "http://127.0.0.1:%d/api/v1" % settings["port"]
        self.token = settings["token"]

    def call(self, method, path, query=None, body=None, raw=None, expect=200):
        url = self.base + path + ("?" + urllib.parse.urlencode(query) if query else "")
        headers = {"Authorization": "Bearer " + self.token}
        data = None
        if body is not None:
            data, headers["Content-Type"] = json.dumps(body).encode(), "application/json"
        elif raw is not None:
            data, headers["Content-Type"] = raw, "application/octet-stream"
        request = urllib.request.Request(url, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                status, payload, kind = response.status, response.read(), response.headers.get("Content-Type", "")
        except urllib.error.HTTPError as error:
            status, payload, kind = error.code, error.read(), error.headers.get("Content-Type", "")
        if status != expect:
            fail("%s %s answered %d, not %d: %s" % (method, path, status, expect, payload[:500].decode("utf-8", "replace")))
        return json.loads(payload) if "json" in kind else payload


def fail(message):
    print("  FAILED: " + message)
    sys.exit(1)


def ok(message):
    print("  ok: " + message)


def check(server):
    api = Api(server)

    info = api.call("GET", "/server")
    if info.get("phase") != "running" or not info.get("bootId"):
        fail("GET /server: phase %r, bootId %r" % (info.get("phase"), info.get("bootId")))
    ok("GET /server: phase running, bootId %s" % info["bootId"])
    startup = api.call("GET", "/server/startup")
    if startup.get("bootId") != info["bootId"] or startup.get("loadSeconds") is None:
        fail("GET /server/startup: %s" % json.dumps(startup)[:300])
    ok("GET /server/startup: loaded in %s s, %d errors" % (startup["loadSeconds"], startup.get("errors", 0)))

    api.call("POST", "/files/operations", body={"operations": [{"op": "mkdir", "path": FOLDER + "/a/b"}]})
    config = FOLDER + "/a/b/hello.yml"
    written = api.call("PUT", "/files/write", body={"path": config, "content": "greeting: hello\n"})
    if not written.get("created"):
        fail("PUT /files/write didn't create %s: %s" % (config, written))
    dry = api.call("PUT", "/files/write", body={"path": config, "content": "greeting: hi\n", "dryRun": True})
    if not dry.get("dryRun") or "+greeting: hi" not in (dry.get("diff") or ""):
        fail("PUT /files/write with dryRun: %s" % dry)
    read = api.call("GET", "/files/read", query={"path": config})
    if "hello" not in json.dumps(read):
        fail("dryRun changed the file: %s" % read)
    broken = api.call("PUT", "/files/write", body={"path": config, "content": "greeting: [hi\n", "dryRun": True}, expect=400)
    if broken.get("error", {}).get("code") != "invalid_syntax":
        fail("broken YAML answered %s" % broken)
    ok("PUT /files/write: created, dryRun shows the diff and writes nothing, broken YAML answers invalid_syntax")

    tree = api.call("GET", "/files", query={"path": FOLDER, "depth": 3})
    if config not in [entry.get("path") for entry in tree.get("entries", [])]:
        fail("GET /files with depth=3 misses %s: %s" % (config, tree))
    ok("GET /files lists %d entries three levels deep" % len(tree["entries"]))
    found = api.call("GET", "/files/search", query={"path": FOLDER, "grep": "greeting"})
    if [f.get("path") for f in found.get("files", [])] != [config]:
        fail("GET /files/search: %s" % found)
    ok("GET /files/search finds the text at line %d" % found["files"][0]["lines"][0]["line"])

    text = b"uploaded as it is\n"
    uploaded = api.call("PUT", "/files/upload", query={"path": FOLDER + "/uploaded.txt"}, raw=text)
    if uploaded.get("sha256") != hashlib.sha256(text).hexdigest():
        fail("PUT /files/upload: %s" % uploaded)
    archive = io.BytesIO()
    with zipfile.ZipFile(archive, "w") as packed:
        packed.writestr("pack/data.txt", "from a zip\n")
    unpacked = api.call("PUT", "/files/upload", query={"path": FOLDER + "/unzipped", "extract": "true"}, raw=archive.getvalue())
    api.call("GET", "/files/read", query={"path": FOLDER + "/unzipped/pack/data.txt"})
    ok("PUT /files/upload: a file with its sha256, and a zip unpacked (%s)" % json.dumps(unpacked.get("extracted"))[:80])

    done = api.call("POST", "/files/operations", body={"operations": [
        {"op": "copy", "path": config, "to": FOLDER + "/copy.yml"},
        {"op": "move", "path": FOLDER + "/copy.yml", "to": FOLDER + "/moved.yml"},
        {"op": "delete", "path": FOLDER + "/moved.yml"},
    ]})
    if len(done.get("ran", [])) != 3 or done.get("failed"):
        fail("POST /files/operations: %s" % done)
    ok("POST /files/operations: copy, move, delete")

    zipped = api.call("GET", "/files/download", query={"path": FOLDER})
    with zipfile.ZipFile(io.BytesIO(zipped)) as folder:
        names = folder.namelist()
    if not any(name.endswith("a/b/hello.yml") for name in names):
        fail("GET /files/download zip holds %s" % names)
    ok("GET /files/download: a zip of %d entries" % len(names))

    shell = api.call("GET", "/server/shell")
    if not shell.get("enabled"):
        fail("GET /server/shell: %s" % shell)
    command = "echo smoke-%d" % 42 if os.name == "nt" else "echo smoke-$((40 + 2)) && pwd"
    ran = api.call("POST", "/server/shell", body={"command": command, "cwd": FOLDER})
    if ran.get("exitCode") != 0 or "smoke-42" not in ran.get("output", "") or (os.name != "nt" and FOLDER not in ran["output"]):
        fail("POST /server/shell: %s" % ran)
    ok("POST /server/shell: exit 0 in %s ms" % ran.get("durationMs"))

    api.call("POST", "/files/operations", body={"operations": [{"op": "delete", "path": FOLDER, "recursive": True}]})
    ok("cleaned up")


if __name__ == "__main__":
    if len(sys.argv) != 3 or sys.argv[1] not in ("prepare", "check"):
        sys.exit(__doc__)
    (prepare if sys.argv[1] == "prepare" else check)(sys.argv[2])
