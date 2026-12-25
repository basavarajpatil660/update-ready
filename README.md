# Update Ready

Update Ready is a small, read-only Paper plugin that checks which `.jar` files in your server's `plugins/` folder have a build listed on Modrinth for a target Minecraft version.

It does not have a config file, does not download files, and does not update plugins.

## Compatibility

Tested on Paper `26.3` build `278` only (running on JDK 26). The jar is compiled against `paper-api:1.21-R0.1-SNAPSHOT` with `api-version: '1.21'` and Java 21 bytecode, so it is built to target Paper `1.21+` and `26.x`, though other versions have not been tested yet.

## Install

1. Download `update-ready-1.0.0.jar` from the `update-ready-jar` artifact in this repository's GitHub Actions build.
2. Put the jar directly inside your server's `plugins/` folder.
3. Restart the server.

## Command

```text
/updateready <version>
```

Examples: `/updateready 26.3` or `/updateready 1.21.4`.

- Only ops can run the command (checked with `sender.isOp()`, and `updateready.use` defaults to `op`).
- The version must match `X.Y` or `X.Y.Z` (digits only, such as `26.4` or `1.21.4`).
- File hashing (SHA-512) and Modrinth API calls run asynchronously off the main thread.
- Only one check can run at a time. A second call while one is in progress prints `Check already running`.
- If Modrinth returns a non-2xx status (including HTTP 429 rate limiting) or the request fails, the plugin prints an error message instead of reporting plugins as having no build.

## How results are grouped

Every `.jar` directly inside `plugins/` is hashed with SHA-512 and checked against two bulk Modrinth API calls (`POST /v2/version_files` and, if at least one jar is known, `POST /v2/version_files/update` filtered to loaders `paper`, `purpur`, `spigot`, and `bukkit`).

| Result | Meaning |
| --- | --- |
| `Ready` | Modrinth knows the jar and returned a build for the target version. |
| `No build listed` | Modrinth knows the jar, but returned no build for the target version. |
| `Unidentified` | Modrinth did not recognize the jar's SHA-512 hash. |

If `Ready` is empty, the report adds: `Check that the version number is correct.`
Every report ends with: `Ready means a build is listed, not that it is bug free.`

<details>
<summary>Sample console output (Paper 26.3 build 278)</summary>

```text
Checking plugins for 26.3...
Update Ready report for 26.3:
Ready (2): Chunky-Paper-1.5.123.jar, LuckPerms-Bukkit-5.5.95.jar
No build listed (0): none
Unidentified (1): update-ready-1.0.0.jar
Ready means a build is listed, not that it is bug free.
```

```text
Checking plugins for 99.9...
Update Ready report for 99.9:
Ready (0): none
No build listed (2): Chunky-Paper-1.5.123.jar, LuckPerms-Bukkit-5.5.95.jar
Unidentified (1): update-ready-1.0.0.jar
Check that the version number is correct.
Ready means a build is listed, not that it is bug free.
```

</details>

## Limits

- Checks Modrinth only. Plugins hosted elsewhere (or built locally) show up as `Unidentified`.
- Checks only `.jar` files directly inside `plugins/`, not subfolders.
- `"Ready"` only means Modrinth lists a build for that version and one of the checked loaders (`paper`, `purpur`, `spigot`, `bukkit`). It does not mean the build is bug free or compatible with your server setup.
- Does not include a config file, automatic downloads, or updates.

## Note

This project was written with AI assistance.

## License

MIT. See [LICENSE](LICENSE).
