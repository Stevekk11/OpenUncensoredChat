# OpenUncensored Chat (Android)

Native Android (Jetpack Compose + Material You) chat client for the [OpenUncensored](https://openuncensored.com) API, inspired by the Gemini app.

## Features

- **Material You Dynamic UI** (Android 12+ dynamic color schemes, edge-to-edge layout)
- **Chat History & Temporary Chat** — persistent conversations with deletion, plus ephemeral chats never saved to disk
- **Model & Reasoning Effort Pickers** — live `/v1/models` list, `Off` / `Low` / `Medium` / `High` thinking effort, and live `/v1/credits` indicator
- **Offline KaTeX Math & Syntax-Highlighted Code** — bundled KaTeX 0.16.21 (all `.woff2` fonts offline) for display/inline LaTeX, plus syntax-highlighted code blocks with copy button
- **Grouped Tool Activity & Abort** — MCP and web search calls collapse into a single chip with a bottom-sheet viewer, plus end-to-end **Abort** (sends `notifications/cancelled` to kill running Termux subprocess groups)
- **Built-in DuckDuckGo Search** — live `duckduckgo_search` and `web_fetch` tools
- **Python MCP Server Support** — connects to Termux (`http://127.0.0.1:8765/mcp`) or remote servers with:
  - Inline `matplotlib` PNG rendering (tap to zoom/pan fullscreen or save to `Pictures/OpenUncensoredChat`)
  - Dedicated `~/.mcp_artifacts` workspace (auto-pruned at 200 MB)
  - One-tap **Clean MCP artifacts** and **Download all artifacts** (`.zip`) in Settings
  - Built-in `termux-python` skill (prefers `pkg` binaries over `pip` compilation and `$TMPDIR` over `/tmp`)
- **Attachments** — modern Android Photo Picker (`PickVisualMedia`, gated by model image support) + document picker (`OpenDocument`)
- **Tappable Links** — any URL the agent writes in a reply is auto-linkified into a tappable, themed link (bare URLs, `[label](url)` links, and links inside KaTeX/math blocks all open in your browser)
- **Git Diff Chips** — when the agent edits files inside a git repo, a native chip row appears under the reply (`MyFile.py +23 -12`); tap any chip to open the unified diff in a bottom sheet (syntax-colored `+`/`-` lines, monospace, copy button). Backed by the bundled `python_mcp_server.py`, which snapshots the touched repo before/after each `run_shell` / `run_python` call and reports `gitChanges` in the MCP result
- **Slash Commands** — `/learn <note>` (persistent skills injected into every chat, `/learn clear` to reset) and `/compact` (summarizes older messages to free context)

## Termux Python MCP Quickstart

```bash
pkg update -y && pkg install -y python python-numpy python-scipy matplotlib
cp python_mcp_server.py ~/python_mcp_server.py
termux-wake-lock
python3 ~/python_mcp_server.py
```

The server listens on `http://127.0.0.1:8765/mcp` by default.

## Building Locally

Requires JDK 17 and Android SDK 35 (`compileSdk = 35`, `minSdk = 26`).

```bash
./gradlew assembleDebug
```

## Releases

Push a tag matching `v*` (for example `v1.0.0`) to trigger the GitHub Actions release pipeline in [`.github/workflows/release.yml`](.github/workflows/release.yml), which builds the APK, generates its SHA-256 checksum, and publishes a GitHub Release.

## License

Licensed under the [GNU General Public License v3.0](LICENSE) (GPL-3.0-or-later).
