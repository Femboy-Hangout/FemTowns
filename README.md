# FemTowns

FemTowns is a Paper and Folia plugin (Kotlin, Java 25) where small camps of travellers show up in the wild. Find one, pay to become its founder, and grow it into a town.

**Work in progress, for test servers only.** There are no camps or towns yet. What works so far is the groundwork: protecting a town through Lands without using up a player's own land slots, settings, texts, a database, and menus that open as forms on Bedrock.

What it will cover:

- **Camps**: tiny traveller camps generate in new land, like villages do.
- **Towns**: claim a camp and upgrade it in four stages, from a few tents to a market town.
- **Residents**: villagers with fixed trades that get better as the town grows.
- **Workers**: residents who slowly make things, like a lumberjack who chops logs for you.
- **Protection** through [Lands](https://www.spigotmc.org/resources/53313), without using up your own land.
- **Bedrock players** get Cumulus forms for every menu, and can tap villagers like Java players click them.

## Contents

- [Install](#install)
- [Commands](#commands) and [permissions](#permissions)
- [Files](#files)
- [Troubleshooting](#troubleshooting)
- [Plan](docs/plan.md): every feature, the milestones, what's decided and what isn't
- [Settings, texts and the database](docs/configuration.md)
- For developers:
  - [Contributing](CONTRIBUTING.md): setup, rules and workflow
  - [Architecture](docs/architecture.md): where things are in the code, and where new things go
  - [Testing](docs/testing.md): how it's tested, and the checklist for each milestone
  - [Handoff](handoff.md): where things stand right now
  - [How the Fem plugins fit together](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md): hooks, deploying

## Install

You need:

| What | Needed? |
| --- | --- |
| Paper 26.4.1 or Folia 26.3, with Java 25 | Yes |
| [Floodgate](https://geysermc.org/download/?project=floodgate) | Yes, FemTowns doesn't start without it. It sends the forms to Bedrock players |
| [Lands](https://www.spigotmc.org/resources/53313) | FemTowns starts without it, but then no town can be claimed |
| [Geyser](https://geysermc.org/download/) | For Bedrock players. It can be on the same server or on your proxy |

1. Build the jar with `./mvnw clean verify` (Windows: `.\mvnw.cmd clean verify`). There are no downloads yet.
2. Put `target/femtowns-<version>.jar` in the server's `plugins` folder. Not the one that starts with `original-`.
3. Updating? Delete the old jar first, so there's only one.
4. Restart the server and run `/femtowns`. It tells you whether Lands, Bedrock forms and the database work.

## Commands

All of these are for staff.

| Command | What it does |
| --- | --- |
| `/femtowns` | Shows the version, and whether Lands, Bedrock forms and the database work |
| `/femtowns reload` | Reads the settings and texts again |
| `/femtowns menu` | Opens a test menu, to check that menus work on Java and Bedrock. It doesn't do or cost anything |
| `/femtowns landtest create\|status\|delete [player]` | Protects 5 x 5 chunks around a player as a test town, shows it, or removes it again. **Only for test servers.** Goes away once towns can be claimed |

Everything except `menu` also works from the console. The commands that are still coming are in the [plan](docs/plan.md#staff-commands).

## Permissions

| Permission | Default | For |
| --- | --- | --- |
| `femtowns.admin` | Nobody, not even ops | All `/femtowns` commands |

With LuckPerms: `lp user <name> permission set femtowns.admin true`.

## Files

Everything is in `plugins/FemTowns/`. What's in them is explained in [Settings, texts and the database](docs/configuration.md).

| File | What |
| --- | --- |
| `config.yml` | Settings |
| `messages.yml` | Every text |
| `database.mv.db` | Saved data. Nothing in it yet |
| `landtest.yml` | Test towns made with `landtest`. Only there if you used it |

## Troubleshooting

| Problem | What to do |
| --- | --- |
| FemTowns doesn't start, and the console mentions `floodgate` | Install Floodgate on this server, also when Geyser is on the proxy |
| Bedrock players get a chest menu instead of a form | Run `/femtowns` and look at the Bedrock line. Behind a proxy, Floodgate has to be on both, with the same `key.pem` |
| "Lands isn't installed or didn't start" | Without Lands no town can be claimed. Check the console for a Lands error |
| `/femtowns` is an unknown command, also for ops | Give yourself `femtowns.admin` |
| `/femtowns reload` says there's a mistake in a file | Nothing was changed. The console says which line. It's often a missing quote or a wrong number of spaces |
