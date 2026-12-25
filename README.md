# Update Ready

Update Ready is a small, read-only Paper plugin that checks which `.jar` files in your server's `plugins/` folder have a build listed on Modrinth for a target Minecraft version.

It never downloads files and never replaces or updates any plugin jar. Its only saved state is `plugins/UpdateReady/config.yml` (for the ignore list) and timestamped `.txt` files created by `/updateready export <version>`.

## Compatibility

Tested on Paper `26.3` build `278` (running on JDK 26). The jar is compiled against `paper-api:1.21-R0.1-SNAPSHOT` with `api-version: '1.21'` and Java 21 bytecode, so it targets Paper `1.21+` and `26.x`.

## Install

1. Download `update-ready-1.2.0.jar` from the `update-ready-jar` artifact in this repository's GitHub Actions build.
2. Put the jar directly inside your server's `plugins/` folder.
3. Restart the server.

## Commands

Only ops can run these commands (checked with `sender.isOp()`, and `updateready.use` defaults to `op`). Subcommands and installed plugin names tab-complete, and plugin names with spaces and any letter case are supported.

| Command | Description |
| --- | --- |
| `/updateready <version>` | Full compatibility report for a target MC version |
| `/updateready check <plugin> [version]` | One plugin: installed version, newest version, download link, and optional MC version support check |
| `/updateready updates` | Installed plugins with a newer Modrinth version for the current server MC version |
| `/updateready missing <version>` | Only plugins blocking an upgrade (waiting or unknown) |
| `/updateready info <plugin>` | Description, author(s), supported MC versions, loaders, and clickable links |
| `/updateready changelog <plugin>` | Short latest changelog (max 8 chat lines) and link |
| `/updateready find <name>` | Search Modrinth for Paper/Purpur/Spigot/Bukkit plugins (top 5 clickable results) |
| `/updateready ignore <plugin>` | Hide a plugin from reports (saved across restarts) |
| `/updateready unignore <plugin>` | Show a hidden plugin again |
| `/updateready export <version>` | Save a plain-text report to `plugins/UpdateReady/report-YYYYMMDD-HHmmss.txt` |
| `/updateready help` | List every command with clickable Modrinth and GitHub links |

Legacy syntax (`/updateready <version> missing` and `/updateready <version> export`) is still accepted.

Examples: `/updateready 26.3`, `/updateready check Chunky 26.4`, `/updateready find luckperms`.

## Output & Statuses

Every status uses both a symbol/word and a soft colour:

| Status | Meaning |
| --- | --- |
| `✓ Ready` (`#6FCF7C`) | Modrinth knows the jar and returned a build for the target version. |
| `• Waiting` (`#E3B35A`) | Modrinth knows the jar, but returned no build for the target version (or an update is available). |
| `? Unknown` (`#AAAAAA`) | Modrinth did not recognize the jar's SHA-512 hash. |

Links use `#6CC8D6` and point to the matching Modrinth version page whenever a specific version is matched. Update Ready skips its own jar when scanning `plugins/`.

## Network & Limits

- All SHA-512 hashing and Modrinth API requests run asynchronously with a 20s timeout and a `User-Agent` header.
- Network errors (including HTTP 429 rate limits) print a clear error message and are never reported as "not found" or "not ready".
- Only one async check runs at a time.
- Checks Modrinth only and only `.jar` files directly inside `plugins/`.
- `"Ready"` only means Modrinth lists a build for that version and one of the checked loaders (`paper`, `purpur`, `spigot`, `bukkit`), not that it is bug free.

## Note

This project was written with AI assistance.

## License

MIT. See [LICENSE](LICENSE).
