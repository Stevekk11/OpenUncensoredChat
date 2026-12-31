#!/usr/bin/env python3
"""
Zero-dependency Python 3 MCP Server (Streamable HTTP JSON-RPC) for Termux or remote Linux/Windows.
Run in Termux:
    python3 python_mcp_server.py
Default endpoint:
    http://127.0.0.1:8765/mcp
Optional env vars:
    MCP_HOST=127.0.0.1  MCP_PORT=8765  MCP_TOKEN=your-secret
"""
import base64
import glob
import io
import json
import os
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import threading
import time
import traceback
import zipfile
from contextlib import redirect_stderr, redirect_stdout
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

os.environ.setdefault("MPLBACKEND", "Agg")

ARTIFACTS_DIR = os.path.expanduser(os.environ.get("MCP_ARTIFACTS_DIR", "~/.mcp_artifacts"))
MAX_ARTIFACTS_BYTES = int(os.environ.get("MCP_MAX_ARTIFACTS_MB", "200")) * 1024 * 1024
os.makedirs(ARTIFACTS_DIR, exist_ok=True)

_PY_LOCK = threading.Lock()
_PROC_LOCK = threading.Lock()
_ACTIVE_PROCS: set[subprocess.Popen] = set()


def _artifact_stats() -> tuple[int, int]:
    count = 0
    total = 0
    if not os.path.isdir(ARTIFACTS_DIR):
        return 0, 0
    for root, _, files in os.walk(ARTIFACTS_DIR):
        for fn in files:
            p = os.path.join(root, fn)
            try:
                total += os.path.getsize(p)
                count += 1
            except OSError:
                pass
    return count, total


def _auto_prune_artifacts() -> None:
    if not os.path.isdir(ARTIFACTS_DIR):
        return
    entries: list[tuple[float, int, str]] = []
    total = 0
    for root, _, files in os.walk(ARTIFACTS_DIR):
        for fn in files:
            p = os.path.join(root, fn)
            try:
                st = os.stat(p)
                entries.append((st.st_mtime, st.st_size, p))
                total += st.st_size
            except OSError:
                pass
    if total <= MAX_ARTIFACTS_BYTES:
        return
    entries.sort(key=lambda x: x[0])  # oldest first
    for _, sz, p in entries:
        if total <= MAX_ARTIFACTS_BYTES:
            break
        try:
            os.remove(p)
            total -= sz
        except OSError:
            pass


def clean_artifacts() -> tuple[int, int]:
    removed = 0
    freed = 0
    if os.path.isdir(ARTIFACTS_DIR):
        for name in os.listdir(ARTIFACTS_DIR):
            p = os.path.join(ARTIFACTS_DIR, name)
            try:
                if os.path.isdir(p) and not os.path.islink(p):
                    for r, _, fs in os.walk(p):
                        for fn in fs:
                            fp = os.path.join(r, fn)
                            try:
                                freed += os.path.getsize(fp)
                                removed += 1
                            except OSError:
                                pass
                    shutil.rmtree(p, ignore_errors=True)
                else:
                    freed += os.path.getsize(p)
                    os.remove(p)
                    removed += 1
            except OSError:
                pass
    # Also clean stale pip build temp directories in $TMPDIR
    tmp_dir = tempfile.gettempdir()
    for pat in ("pip-build-env-*", "pip-unpack-*", "pip-req-build-*", "pip-install-*"):
        for match in glob.glob(os.path.join(tmp_dir, pat)):
            try:
                if os.path.isdir(match):
                    shutil.rmtree(match, ignore_errors=True)
                else:
                    os.remove(match)
            except OSError:
                pass
    # Best-effort Termux apt cache clean
    try:
        subprocess.run("apt clean", shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=15)
    except Exception:
        pass
    return removed, freed


def build_artifacts_zip() -> tuple[bytes, int]:
    buf = io.BytesIO()
    count = 0
    with zipfile.ZipFile(buf, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        if os.path.isdir(ARTIFACTS_DIR):
            for root, _, files in os.walk(ARTIFACTS_DIR):
                for fn in files:
                    full = os.path.join(root, fn)
                    rel = os.path.relpath(full, ARTIFACTS_DIR)
                    try:
                        zf.write(full, arcname=rel)
                        count += 1
                    except OSError:
                        pass
    return buf.getvalue(), count


def cancel_active_processes() -> int:
    killed = 0
    with _PROC_LOCK:
        procs = list(_ACTIVE_PROCS)
    for proc in procs:
        try:
            os.killpg(proc.pid, signal.SIGKILL)
            killed += 1
        except Exception:
            try:
                proc.kill()
                killed += 1
            except Exception:
                pass
    return killed

HOST = os.environ.get("MCP_HOST", "127.0.0.1")
PORT = int(os.environ.get("MCP_PORT", "8765"))
TOKEN = os.environ.get("MCP_TOKEN", "").strip()

TOOLS = [
    {
        "name": "run_python",
        "description": "Execute Python 3 code and return stdout, stderr, and expression output.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "code": {"type": "string", "description": "Python 3 source code to run."}
            },
            "required": ["code"],
        },
    },
    {
        "name": "run_shell",
        "description": "Run a shell command in Termux / host environment and return stdout/stderr.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "command": {"type": "string", "description": "Shell command to execute."},
                "timeout_sec": {"type": "integer", "description": "Timeout in seconds (default 300, max 900)."},
            },
            "required": ["command"],
        },
    },
    {
        "name": "run_js",
        "description": (
            "Run JavaScript/TypeScript, npm, npx, or JS framework CLIs (Vite, React, Next.js, tsc, Vitest, etc.) "
            "via Node.js in Termux with non-interactive env defaults and abort support."
        ),
        "inputSchema": {
            "type": "object",
            "properties": {
                "mode": {
                    "type": "string",
                    "enum": ["eval", "npm", "npx", "command"],
                    "description": "eval = run inline JS with node (default); npm = run `npm <command>`; npx = run `npx --yes <command>`; command = run any JS/framework shell command.",
                },
                "code": {
                    "type": "string",
                    "description": "Inline JavaScript code to execute when mode is 'eval'.",
                },
                "command": {
                    "type": "string",
                    "description": "Arguments for npm/npx (e.g. 'install lodash', 'tsx app.ts') or shell command when mode is 'command'.",
                },
                "cwd": {
                    "type": "string",
                    "description": "Working directory (supports ~, defaults to ~/.mcp_artifacts).",
                },
                "esm": {
                    "type": "boolean",
                    "description": "When mode is 'eval', run Node with --input-type=module for ES imports.",
                },
                "timeout_sec": {
                    "type": "integer",
                    "description": "Timeout in seconds (default 300, max 900).",
                },
            },
        },
    },
    {
        "name": "read_file",
        "description": "Read UTF-8 text from a file path (up to 32 KB).",
        "inputSchema": {
            "type": "object",
            "properties": {
                "path": {"type": "string", "description": "File path to read."}
            },
            "required": ["path"],
        },
    },
]




_GIT_TL = threading.local()


def _git_changes() -> list:
    return getattr(_GIT_TL, "git_changes", []) or []


def _repo_root(path: str) -> str | None:
    """Walk up from path looking for a .git entry; return repo root or None."""
    try:
        cur = os.path.abspath(os.path.expanduser(path))
        if not os.path.exists(cur):
            cur = os.path.dirname(cur)
        for _ in range(10):
            if os.path.isdir(os.path.join(cur, ".git")) or os.path.isfile(os.path.join(cur, ".git")):
                return cur
            parent = os.path.dirname(cur)
            if parent == cur:
                break
            cur = parent
    except Exception:
        pass
    return None


_PATH_RE = re.compile(r"[\s'\"(=,:](?:~|\./|/)[^\s'\"();|&<>\\]*")


def _find_repos(command: str) -> list[str]:
    """Best-effort discovery of git repositories referenced by a tool call."""
    repos: list[str] = []
    seen = set()

    def add(candidate: str) -> None:
        root = _repo_root(candidate)
        if root and root not in seen:
            seen.add(root)
            repos.append(root)

    add(ARTIFACTS_DIR)
    try:
        add(os.getcwd())
    except Exception:
        pass
    for m in _PATH_RE.finditer(command or ""):
        token = m.group(0)[1:].strip().strip(".,")[:240]
        if not token:
            continue
        cand = token if os.path.isabs(os.path.expanduser(token)) else os.path.join(ARTIFACTS_DIR, token)
        if os.path.exists(os.path.expanduser(cand)):
            add(cand)
    for m in re.finditer(r"\bcd\s+(\S+)", command or ""):
        add(os.path.expanduser(m.group(1).strip("'\"")[:240]))
    return repos


def _git_snapshot(repo: str) -> dict:
    """Map relative path -> (added, deleted, status) for all dirty files in repo."""
    snap: dict[str, tuple[int, int, str]] = {}

    def run(args: list[str]) -> str | None:
        try:
            r = subprocess.run(["git", "-C", repo] + args, capture_output=True, text=True, timeout=25)
            return r.stdout if r.returncode == 0 else None
        except Exception:
            return None

    numstat = run(["diff", "--numstat", "HEAD"])
    if numstat is None:
        numstat = (run(["diff", "--numstat"]) or "") + (run(["diff", "--cached", "--numstat"]) or "")

    status_map: dict[str, str] = {}
    for line in (run(["status", "--porcelain"]) or "").splitlines():
        if len(line) < 4:
            continue
        code, rel = line[:2].strip(), line[3:].strip()
        if " -> " in rel:
            rel = rel.split(" -> ", 1)[1]
        status_map[rel.strip('"')] = code

    for line in numstat.splitlines():
        parts = line.split("\t")
        if len(parts) < 3:
            continue
        a, d, rel = parts[0], parts[1], parts[2]
        rel = rel.strip('"')
        added = int(a) if a.isdigit() else 0
        deleted = int(d) if d.isdigit() else 0
        code = status_map.get(rel, "M")
        if code.startswith("D") or code == "D":
            status = "D"
        elif code in ("??", "A") or code.startswith("A"):
            status = "A"
        elif code.startswith("R"):
            status = "R"
        else:
            status = "M"
        snap[rel] = (added, deleted, status)

    for rel in (run(["ls-files", "--others", "--exclude-standard"]) or "").splitlines():
        rel = rel.strip().strip('"')
        if not rel or rel in snap:
            continue
        full = os.path.join(repo, rel)
        added = 0
        try:
            if os.path.getsize(full) <= 2_000_000:
                with open(full, "rb") as f:
                    added = f.read().count(b"\n") + 1
        except Exception:
            pass
        snap[rel] = (added, 0, "A")
    return snap


def _git_delta(before: dict, after: dict) -> list[dict]:
    out = []
    for rel, (added, deleted, status) in after.items():
        prev = before.get(rel)
        if prev == (added, deleted, status):
            continue
        out.append({
            "path": rel,
            "added": added,
            "deleted": deleted,
            "status": status,
        })
    return out


def _git_head(repo: str) -> str:
    try:
        r = subprocess.run(
            ["git", "-C", repo, "rev-parse", "HEAD"],
            capture_output=True, text=True, timeout=10,
        )
        return r.stdout.strip() if r.returncode == 0 else ""
    except Exception:
        return ""


def _git_commit_range_changes(repo: str, before_head: str, after_head: str) -> list[dict]:
    if not before_head or not after_head or before_head == after_head:
        return []
    out: list[dict] = []
    try:
        r = subprocess.run(
            ["git", "-C", repo, "diff", "--numstat", before_head, after_head],
            capture_output=True, text=True, timeout=20,
        )
        if r.returncode != 0:
            return []
        for line in r.stdout.splitlines():
            parts = line.split("\t")
            if len(parts) < 3:
                continue
            a, d, rel = parts[0], parts[1], parts[2].strip('"')
            out.append({
                "path": rel,
                "added": int(a) if a.isdigit() else 0,
                "deleted": int(d) if d.isdigit() else 0,
                "status": "M",
            })
    except Exception:
        pass
    return out


def git_file_diff(repo: str, path: str, before_head: str = "", after_head: str = "") -> str:
    """Unified diff for one file across working tree, commit range, untracked file, or latest commit."""
    repo = os.path.abspath(os.path.expanduser(repo))
    rel = path.lstrip("/").replace("\\", "/")
    full = os.path.abspath(os.path.join(repo, rel))
    if full != repo and not full.startswith(repo + os.sep):
        return ""
    try:
        r = subprocess.run(
            ["git", "-C", repo, "diff", "--no-color", "--unified=3", "HEAD", "--", rel],
            capture_output=True, text=True, timeout=30,
        )
        text = r.stdout
        if not text.strip() and before_head and after_head and before_head != after_head:
            r_rng = subprocess.run(
                ["git", "-C", repo, "diff", "--no-color", "--unified=3", before_head, after_head, "--", rel],
                capture_output=True, text=True, timeout=30,
            )
            text = r_rng.stdout
        if not text.strip():
            # Only fall back to --no-index if the file is genuinely untracked.
            tracked = subprocess.run(
                ["git", "-C", repo, "ls-files", "--error-unmatch", "--", rel],
                capture_output=True, text=True, timeout=15,
            )
            if tracked.returncode != 0 and os.path.isfile(full):
                r2 = subprocess.run(
                    ["git", "diff", "--no-color", "--unified=3", "--no-index", "/dev/null", rel],
                    capture_output=True, text=True, timeout=30, cwd=repo,
                )
                text = r2.stdout
            else:
                # Tracked and clean: show the most recent commit that touched this file.
                r_log = subprocess.run(
                    ["git", "-C", repo, "log", "-n", "1", "--no-color", "--unified=3", "-p", "--", rel],
                    capture_output=True, text=True, timeout=30,
                )
                text = r_log.stdout
        return text[:200_000]
    except Exception:
        return ""


def _wrap_git(name: str, args: dict, blocks: list, is_error: bool) -> list:
    """After a mutating tool call, report files changed (and snapshot inline diffs) in any touched git repo."""
    _GIT_TL.git_changes = []
    if name not in ("run_shell", "run_python", "run_js"):
        return blocks
    text = " ".join(str(args.get(k, "")) for k in ("command", "code", "cwd"))
    repos = _find_repos(text)
    if not repos:
        return blocks
    before_heads = getattr(_GIT_TL, "before_heads", {})
    changes: list[dict] = []
    seen: set[tuple[str, str]] = set()
    for repo in repos:
        after = _git_snapshot(repo)
        before = getattr(_GIT_TL, "before", {}).get(repo, {})
        b_head = before_heads.get(repo, "")
        a_head = _git_head(repo)
        raw_changes = list(_git_delta(before, after))
        for committed in _git_commit_range_changes(repo, b_head, a_head):
            if all(c["path"] != committed["path"] for c in raw_changes):
                raw_changes.append(committed)
        for ch in raw_changes:
            key = (repo, ch["path"])
            if key in seen:
                continue
            seen.add(key)
            ch["repo"] = repo
            if b_head:
                ch["beforeHead"] = b_head
            if a_head:
                ch["afterHead"] = a_head
            if len(changes) < 20:
                diff_text = git_file_diff(repo, ch["path"], b_head, a_head)
                if diff_text:
                    ch["diff"] = diff_text[:50_000]
            changes.append(ch)
    _GIT_TL.git_changes = changes[:40]
    return blocks


def call_tool(name: str, args: dict) -> tuple[list[dict], bool]:
    if name == "run_python":
        code = str(args.get("code", ""))
        stdout_buf, stderr_buf = io.StringIO(), io.StringIO()
        ns = {"__name__": "__main__"}
        blocks: list[dict] = []
        try:
            with _PY_LOCK:
                prev_cwd = os.getcwd()
                os.makedirs(ARTIFACTS_DIR, exist_ok=True)
                os.chdir(ARTIFACTS_DIR)
                try:
                    with redirect_stdout(stdout_buf), redirect_stderr(stderr_buf):
                        exec(compile(code, "<mcp_python>", "exec"), ns, ns)
                finally:
                    os.chdir(prev_cwd)
            out = stdout_buf.getvalue()
            err = stderr_buf.getvalue()
            text = (out + ("\nSTDERR:\n" + err if err else "")).strip()
            # Auto-capture any open matplotlib figures as inline PNG image blocks.
            if "matplotlib.pyplot" in sys.modules:
                plt = sys.modules["matplotlib.pyplot"]
                for fig_num in list(plt.get_fignums()):
                    fig = plt.figure(fig_num)
                    img_buf = io.BytesIO()
                    fig.savefig(img_buf, format="png", dpi=150, bbox_inches="tight")
                    blocks.append({
                        "type": "image",
                        "mimeType": "image/png",
                        "data": base64.b64encode(img_buf.getvalue()).decode("ascii"),
                    })
                plt.close("all")
            _auto_prune_artifacts()
            if text or not blocks:
                blocks.insert(0, {"type": "text", "text": (text or "(no output)")[:16000]})
            return blocks, False
        except Exception:
            return [{"type": "text", "text": traceback.format_exc()[:8000]}], True

    if name == "run_shell":
        cmd = str(args.get("command", ""))
        timeout = max(1, min(900, int(args.get("timeout_sec", 300))))
        proc = None
        try:
            os.makedirs(ARTIFACTS_DIR, exist_ok=True)
            proc = subprocess.Popen(
                cmd,
                shell=True,
                cwd=ARTIFACTS_DIR,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
                start_new_session=True,
            )
            with _PROC_LOCK:
                _ACTIVE_PROCS.add(proc)
            stdout, stderr = proc.communicate(timeout=timeout)
            text = f"exit={proc.returncode}\n{stdout}"
            if stderr:
                text += f"\nSTDERR:\n{stderr}"
            return [{"type": "text", "text": text.strip()[:16000]}], proc.returncode != 0
        except subprocess.TimeoutExpired:
            if proc is not None:
                try:
                    os.killpg(proc.pid, signal.SIGKILL)
                except Exception:
                    proc.kill()
                proc.communicate()
            return [{"type": "text", "text": f"Error: Command timed out after {timeout}s"}], True
        except Exception as exc:
            return [{"type": "text", "text": f"Error: {exc}"}], True
        finally:
            if proc is not None:
                with _PROC_LOCK:
                    _ACTIVE_PROCS.discard(proc)

    if name == "run_js":
        mode = str(args.get("mode", "")).strip().lower()
        code = str(args.get("code", ""))
        cmd_arg = str(args.get("command", "")).strip()
        if not mode:
            mode = "eval" if code.strip() else "command"
        esm = bool(args.get("esm", False))
        timeout = max(1, min(900, int(args.get("timeout_sec", 300))))
        raw_cwd = str(args.get("cwd", "")).strip()
        work_dir = os.path.abspath(os.path.expanduser(raw_cwd)) if raw_cwd else ARTIFACTS_DIR
        if not os.path.isdir(work_dir):
            if raw_cwd:
                return [{"type": "text", "text": f"Error: cwd does not exist: {work_dir}"}], True
            os.makedirs(work_dir, exist_ok=True)

        required_bin = "npm" if mode == "npm" else ("npx" if mode == "npx" else "node")
        if shutil.which(required_bin) is None:
            return [{
                "type": "text",
                "text": (
                    f"Error: `{required_bin}` is not installed in Termux. "
                    "Install Node.js first via `mcp_run_shell` with: `pkg install -y nodejs-lts`"
                ),
            }], True

        env = os.environ.copy()
        env.setdefault("CI", "true")
        env.setdefault("npm_config_yes", "true")
        env.setdefault("npm_config_fund", "false")
        env.setdefault("npm_config_audit", "false")
        env.setdefault("NO_COLOR", "1")
        env.setdefault("FORCE_COLOR", "0")

        proc = None
        try:
            if mode == "eval":
                if not code.strip():
                    return [{"type": "text", "text": "Error: 'code' is required when mode='eval'."}], True
                argv = ["node"]
                if esm:
                    argv.append("--input-type=module")
                argv.extend(["-e", code])
                proc = subprocess.Popen(
                    argv,
                    cwd=work_dir,
                    env=env,
                    stdout=subprocess.PIPE,
                    stderr=subprocess.PIPE,
                    text=True,
                    start_new_session=True,
                )
            else:
                if not cmd_arg:
                    return [{"type": "text", "text": f"Error: 'command' is required when mode='{mode}'."}], True
                if mode == "npm":
                    shell_cmd = f"npm {cmd_arg}"
                elif mode == "npx":
                    shell_cmd = f"npx --yes {cmd_arg}"
                else:
                    shell_cmd = cmd_arg
                proc = subprocess.Popen(
                    shell_cmd,
                    shell=True,
                    cwd=work_dir,
                    env=env,
                    stdout=subprocess.PIPE,
                    stderr=subprocess.PIPE,
                    text=True,
                    start_new_session=True,
                )
            with _PROC_LOCK:
                _ACTIVE_PROCS.add(proc)
            stdout, stderr = proc.communicate(timeout=timeout)
            text = f"exit={proc.returncode}\n{stdout}"
            if stderr:
                text += f"\nSTDERR:\n{stderr}"
            return [{"type": "text", "text": text.strip()[:16000]}], proc.returncode != 0
        except subprocess.TimeoutExpired:
            if proc is not None:
                try:
                    os.killpg(proc.pid, signal.SIGKILL)
                except Exception:
                    proc.kill()
                proc.communicate()
            return [{"type": "text", "text": f"Error: JS command timed out after {timeout}s"}], True
        except Exception as exc:
            return [{"type": "text", "text": f"Error: {exc}"}], True
        finally:
            if proc is not None:
                with _PROC_LOCK:
                    _ACTIVE_PROCS.discard(proc)

    if name == "read_file":
        target = os.path.expanduser(str(args.get("path", "")))
        try:
            with open(target, "r", encoding="utf-8", errors="replace") as f:
                return [{"type": "text", "text": f.read(32768)}], False
        except Exception as exc:
            return [{"type": "text", "text": f"Error: {exc}"}], True

    return [{"type": "text", "text": f"Unknown tool: {name}"}], True


class McpHandler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        sys.stderr.write(f"[python-mcp] {fmt % args}\n")

    def _send_json(self, status: int, payload: dict):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _check_auth(self) -> bool:
        if not TOKEN:
            return True
        auth = self.headers.get("Authorization", "")
        if auth != f"Bearer {TOKEN}":
            self._send_json(401, {"error": "unauthorized"})
            return False
        return True

    def do_GET(self):
        if self.path.rstrip("/") == "/artifacts/download":
            if not self._check_auth():
                return
            zip_bytes, count = build_artifacts_zip()
            if count == 0:
                self._send_json(404, {"error": "No MCP artifacts found to download."})
                return
            fname = f"mcp_artifacts_{int(time.time())}.zip"
            self.send_response(200)
            self.send_header("Content-Type", "application/zip")
            self.send_header("Content-Disposition", f'attachment; filename="{fname}"')
            self.send_header("Content-Length", str(len(zip_bytes)))
            self.end_headers()
            self.wfile.write(zip_bytes)
            return

        count, total = _artifact_stats()
        self._send_json(200, {
            "status": "ok",
            "server": "python-mcp",
            "tools": [t["name"] for t in TOOLS],
            "artifacts_dir": ARTIFACTS_DIR,
            "artifact_count": count,
            "artifact_bytes": total,
        })

    def do_POST(self):
        if not self._check_auth():
            return
        if self.path.rstrip("/") == "/git/diff":
            try:
                body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", "0"))) or b"{}")
            except Exception:
                body = {}
            repo = str(body.get("repo", ""))
            path = str(body.get("path", ""))
            before_head = str(body.get("beforeHead", ""))
            after_head = str(body.get("afterHead", ""))
            if not repo or not path:
                self._send_json(400, {"error": "repo and path are required"})
                return
            self._send_json(
                200,
                {"repo": repo, "path": path, "diff": git_file_diff(repo, path, before_head, after_head)},
            )
            return

        if self.path.rstrip("/") == "/artifacts/clean":
            removed, freed = clean_artifacts()
            self._send_json(200, {"cleaned": True, "removed_files": removed, "freed_bytes": freed})
            return
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(length).decode("utf-8", errors="replace")
        try:
            req = json.loads(raw)
        except Exception:
            self._send_json(400, {"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": "Parse error"}})
            return

        req_id = req.get("id")
        method = req.get("method", "")
        params = req.get("params") or {}

        if method == "initialize":
            self._send_json(200, {
                "jsonrpc": "2.0",
                "id": req_id,
                "result": {
                    "protocolVersion": "2024-11-05",
                    "capabilities": {"tools": {}},
                    "serverInfo": {"name": "python-mcp", "version": "1.0.0"},
                },
            })
            return

        if method == "notifications/initialized":
            self._send_json(200, {"jsonrpc": "2.0", "id": req_id, "result": {}})
            return

        if method == "notifications/cancelled":
            killed = cancel_active_processes()
            self._send_json(200, {"jsonrpc": "2.0", "id": req_id, "result": {"cancelled": True, "killed": killed}})
            return

        if method == "tools/list":
            self._send_json(200, {"jsonrpc": "2.0", "id": req_id, "result": {"tools": TOOLS}})
            return

        if method == "tools/call":
            name = str(params.get("name", ""))
            args = params.get("arguments") or {}
            _GIT_TL.git_changes = []
            _GIT_TL.before = {}
            _GIT_TL.before_heads = {}
            if name in ("run_shell", "run_python", "run_js"):
                probe = " ".join(str(args.get(k, "")) for k in ("command", "code", "cwd"))
                try:
                    found = _find_repos(probe)
                    _GIT_TL.before = {repo: _git_snapshot(repo) for repo in found}
                    _GIT_TL.before_heads = {repo: _git_head(repo) for repo in found}
                except Exception:
                    _GIT_TL.before = {}
                    _GIT_TL.before_heads = {}
            content_blocks, is_error = call_tool(name, args)
            try:
                _wrap_git(name, args, content_blocks, is_error)
            except Exception:
                _GIT_TL.git_changes = []
            result_payload = {
                "content": content_blocks,
                "isError": is_error,
            }
            if _git_changes():
                result_payload["gitChanges"] = _git_changes()
            self._send_json(200, {
                "jsonrpc": "2.0",
                "id": req_id,
                "result": result_payload,
            })
            return

        self._send_json(200, {
            "jsonrpc": "2.0",
            "id": req_id,
            "error": {"code": -32601, "message": f"Method not found: {method}"},
        })


if __name__ == "__main__":
    print(f"Python MCP Server listening on http://{HOST}:{PORT}/mcp")
    ThreadingHTTPServer((HOST, PORT), McpHandler).serve_forever()
