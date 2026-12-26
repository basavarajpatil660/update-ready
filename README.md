<div align="center">

<img src="docs/images/logo.png" alt="Update Ready logo" width="140">

# Update Ready

**Know which plugins will survive a Minecraft update, before you update.**

![Paper](https://img.shields.io/badge/Paper%20%7C%20Purpur-1.20.6%20to%2026.3-2ea44f)
![Java](https://img.shields.io/badge/Java-21%2B-orange)
![Release](https://img.shields.io/github/v/release/basavarajpatil660/update-ready)
![License](https://img.shields.io/badge/license-MIT-blue)

[Download](https://github.com/basavarajpatil660/update-ready/releases) · [Modrinth](https://modrinth.com/plugin/update-ready) · [Discord](https://discord.gg/Gy4KpH9Qq4) · [FAQ](#faq) · [Report a bug](https://github.com/basavarajpatil660/update-ready/issues)

</div>

---

A new Minecraft version drops and you want it. The question is always the same: *which of my plugins will break?* Update Ready answers that from inside your server.

```text
> /ur check 26.4.1
Update Ready · MC 26.4.1
[█████░░░░░] 1 of 2 ready

✓ Ready (1)
  Chunky 1.5.123 [open]
• Waiting (1)
  LuckPerms v5.5.95-bukkit (newest MC: 26.4) [open]
```

## Screenshots

![Upgrade check](docs/images/upgrade-check.png)

<details>
<summary><b>More screenshots</b></summary>

![Help menu](docs/images/help.png)
![Update check](docs/images/check.png)
![Plugin info](docs/images/info.png)
![Plugin search](docs/images/search.png)

</details>

## Commands

| Command | What you get |
|---|---|
| `/ur check` | Updates for every plugin on your current version |
| `/ur check 26.4.1` | Which plugins are ready for that version |
| `/ur check <plugin> [version]` | One plugin only |
| `/ur missing <version>` | Just the plugins holding you back |
| `/ur info <plugin>` | Author, supported versions and links |
| `/ur changelog <plugin>` | What changed in the latest release |
| `/ur find <name>` | Search Modrinth from the game |
| `/ur ignore <plugin>` | Hide a private or custom plugin |
| `/ur unignore <plugin>` | Bring it back |
| `/ur export <version>` | Save the report as a text file |
| `/ur help` | The command list |

`/updateready` works everywhere `/ur` does.

## Reading a report

| Mark | Meaning |
|:---:|---|
| 🟢 ✓ **Ready** | A build is listed for that version |
| 🟡 • **Waiting** | No build for that version yet |
| ⚪ ? **Unknown** | The jar isn't on Modrinth |

## How it works

```mermaid
flowchart LR
  A[Jars in plugins/] --> B[Hash each file]
  B --> C[Match on Modrinth]
  C --> D{Build for that version?}
  D -->|yes| E[Ready]
  D -->|no| F[Waiting]
  C -->|no match| G[Unknown]
```

## Install

1. Grab the jar from [Releases](https://github.com/basavarajpatil660/update-ready/releases).
2. Put it in `plugins/` and restart.
3. Run `/ur check`.

Ignored plugins are kept in the config, and exported reports go to `plugins/UpdateReady/`.

## Good to know

- **Ready means a build is listed**, not that it's bug free. Back up before you upgrade.
- It **never downloads or replaces jars**. It only tells you.
- Your server needs to reach `api.modrinth.com`.
- Commands need op or the `updateready.use` permission.

## FAQ

<details>
<summary><b>Why does my plugin show as Unknown?</b></summary>

The jar doesn't match any file on Modrinth. It may be private, custom, or downloaded from another site. Use `/ur find <name>` to look for it, or `/ur ignore <plugin>` to hide it.

</details>

<details>
<summary><b>Do I need to update Update Ready when Minecraft updates?</b></summary>

Not for new version numbers. The list of Minecraft versions comes from Modrinth.

</details>

<details>
<summary><b>Does it run on Spigot?</b></summary>

No. It uses Paper features, so use Paper or Purpur.

</details>

## Build from source

You need JDK 21 and Gradle.

```bash
gradle build
```

The jar lands in `build/libs/`.

## License

Released under the [MIT License](LICENSE).
