# LayerFence

[![Build](https://github.com/dykyi-roman/layerfence/actions/workflows/build.yml/badge.svg)](https://github.com/dykyi-roman/layerfence/actions/workflows/build.yml)

See [Deptrac](https://github.com/deptrac/deptrac) violations in PhpStorm as soon as the code changes, not after the CI job fails.

<p><picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/editor-dark.png">
  <img src="docs/images/editor-light.png" alt="In the Domain layer the class name CardTerminal is marked, and the tooltip says: Domain must not depend on Infrastructure. The panel below lists three violations grouped by layers, and this one is in bold and marked as new">
</picture></p>

- Marks the class name that breaks a layer rule and says which layer must not depend on which
- Lists all violations of the project in one panel, grouped by layers, with navigation to the code
- Tells you about a new violation when its code is not on the screen, for example after `git pull`
- Runs when you open the project, when PHP files change in PhpStorm or in another program, and when you ask for it
- Works with Deptrac installed locally, in a Docker container or inside WSL
- Supports several Deptrac config files in one project

![A line that breaks a rule is typed and saved, and the check starts by itself. Then git changes another file, and the panel shows the second violation. A double click opens its line. After both changes are undone, the panel says: No violations](docs/images/demo.gif)

## Requirements

- PhpStorm 2026.1 or newer on macOS, Windows or Linux
- Deptrac installed in your project. Tested with 2.0 and 4.7

## Install

In PhpStorm open **Settings | Plugins | Marketplace**, find **LayerFence** and press **Install**. Here is its page on [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/37745-layerfence).

Or install the ZIP:

1. Download `LayerFence-<version>.zip` from the [latest release](https://github.com/dykyi-roman/layerfence/releases/latest)
2. In PhpStorm open **Settings | Plugins**, press the gear icon, choose **Install Plugin from Disk…** and select the ZIP

## Set up

Open **Settings | PHP | Quality Tools | LayerFence**, fill in the command and press **Test**. The answer says what works and what does not.

If PhpStorm already has a PHP interpreter for the project, the page offers a ready command for it: Docker Compose, a Docker image or PHP on this computer.

<p><picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/settings-dark.png">
  <img src="docs/images/settings-light.png" width="720" alt="The settings page with a command for a Docker container, one config file, one path mapping, and the answer: Deptrac works">
</picture></p>

### Deptrac on this computer

| Field | Value |
|---|---|
| Command | `php vendor/bin/deptrac` |
| Working directory | the folder with `vendor`, empty for the project root |

### Deptrac in a container

| Field | Value |
|---|---|
| Command | `docker exec my-php php vendor/bin/deptrac` |
| Path mappings | `/var/www/html` in the container is the project folder on this computer |

`docker compose exec php php vendor/bin/deptrac` works too. The container has to be running. Leave out `-it`: there is no terminal when the plugin runs the command.

If the mapping is missing or wrong, **Test** suggests one.

### Project inside WSL

The command runs inside WSL, so `php vendor/bin/deptrac` needs no path mapping. A container needs one, as above. If a program works in the WSL terminal but not here, enter its full path.

### Good to know

- The command runs without a shell, so `|`, `&&` and variables do not work.
- The plugin adds `analyse`, the report format and `--config-file` itself.
- Without config files in the list Deptrac looks for `deptrac.yaml` in the working directory. Newer versions look for `deptrac.php` first.
- Every file in the list is a separate run, and the results are shown together.
- The settings are personal and are kept in `.idea/workspace.xml`. They never get into files you share with the team.
- Nothing runs in a project you have not marked as trusted.
- Clear **Run analysis when files change** if Deptrac should start only on request. Then it does not run when you open the project either.
- PhpStorm notices changes made by other programs when you return to its window, and about every 15 seconds while the window is inactive. So the analysis can also run in the background. To avoid that, clear **Periodically when the IDE is inactive** in **Settings | Appearance & Behavior | System Settings**.
- Deptrac keeps a cache in `.deptrac.cache` in the working directory. Add the file to `.gitignore`, or put `--no-cache` at the end of the command.

## Use

- **In the editor.** A violation is a warning on the class name. Change its severity in **Settings | Editor | Inspections | PHP | Quality tools**, or silence one place with `/** @noinspection LayerFenceViolation */`.
- **In the LayerFence panel.** Double-click a violation to open the code. The panel also names the files Deptrac could not read.
- **New violations.** The first complete check after you open the project is the starting point: a violation that appears later is marked `new` in the panel. If its code is not on the screen, a message names the file, and **Show** selects the violation in the panel. **Mark All as Seen** in the panel removes the marks, and from then on only later violations are new. To turn the message off, open **Settings | Appearance & Behavior | Notifications** and find **LayerFence: new violations**.
- **After an edit.** Marks follow their line while you type. When the plugin is not sure any more, it hides the mark until the next report.

## If something goes wrong

| Message | What to do |
|---|---|
| The command could not be started | Check the first program of the command, or enter its full path |
| The container is not running | Start the container, or correct its name |
| The command needs a terminal | Remove `-it` |
| Deptrac was not found | Check the path to Deptrac, and that the dependencies are installed where the command runs |
| The Deptrac config was not found | Config paths are relative to the working directory |
| Deptrac works, but its files are not on this computer | Add a path mapping; **Test** suggests one |
| Files Deptrac could not read | If the code is valid, your Deptrac may be older than the PHP syntax in it. Upgrade Deptrac |

## Known limits

- When you stop a run, or it takes too long, `docker exec` ends, but Deptrac inside the container finishes on its own.
- **Inspect Code** shows the violations of the last report and runs nothing itself. Without a report it stays silent, so run the analysis first.
- Files outside the project get no marks in the editor. Their violations are in the panel.
- After you rename a class or move it to another namespace, its old violations are marked `new`.
- There are no quick fixes and no diagram of the layers.

## Build

You need JDK 21 or newer.

```
./gradlew test buildPlugin
```

## License

[MIT](LICENSE)

LayerFence collects no data. It is an independent project and is not affiliated with Deptrac or JetBrains.
