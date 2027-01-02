# FemTowns

FemTowns is a Paper and Folia plugin (Kotlin, Java 25) where small camps of travellers show up in the wild. Find one, pay to become its founder, and grow it into a town.

**Work in progress, for test servers only.** You can find [camps](docs/camps.md) in new land and buy one, and then it's your [town](docs/towns.md). You can grow it to a Homestead, with houses, a yard to build in and a worker. There's a trader and an innkeeper too. A Township gets a smith, horses for sale, an explorer, a second yard and a second worker. A Market Town is the last stage: a town hall, a guard house and a gate, all five workers, and something rare at the trader. Camps stay in the world for good, so try it on a world you don't mind losing.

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
- [Camps](docs/camps.md): where they are, what's protected, changing how often they appear
- [Towns](docs/towns.md): buying a camp, `/town`, growing it, the yards, helpers, and what staff can do
- [Workers](docs/workers.md): what they make, and taking it
- [Placeholders](docs/placeholders.md): someone's town on the scoreboard or tab list
- [Buildings](docs/buildings.md): what a town gets when it grows, and how to make more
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
| [PlaceholderAPI](https://github.com/PlaceholderAPI/PlaceholderAPI) | No, only for [placeholders](docs/placeholders.md) |
| [Lands](https://www.spigotmc.org/resources/53313) | FemTowns starts without it, but then no town can be claimed |
| [VaultUnlocked](https://github.com/TheNewEconomy/VaultUnlocked) and an economy | FemTowns starts without them, but then nobody can pay for anything |
| [Geyser](https://geysermc.org/download/) | For Bedrock players. It can be on the same server or on your proxy |

1. Build the jar with `./mvnw clean verify` (Windows: `.\mvnw.cmd clean verify`). There are no downloads yet.
2. Put `target/femtowns-<version>.jar` in the server's `plugins` folder. Not the one that starts with `original-`.
3. Updating? Delete the old jar first, so there's only one.
4. Restart the server and run `/femtowns`. It tells you whether Lands, Bedrock forms, the database, paying and the camps work.

### Updating with PlugManX

On Paper you can update without a restart: put the new jar in `plugins`, delete the old one, and run `/plugman reload FemTowns`. Open menus close, everything else goes on.

You do need a real restart:

- the first time you install FemTowns, or when you come from a version before 0.3.0. The game only reads the camps while it starts
- when an update changes the camps themselves. The old ones keep generating until then

We haven't tried it on Folia.

## Commands

For everyone:

| Command | What it does |
| --- | --- |
| `/camps` | Opens a menu with the camps that have been found, and roughly where they are |
| `/camps mute` | Turns the messages about newly found camps off or on, for you |
| `/town` | Opens your town, or explains how to get one |
| `/town helper add\|remove <player>`, `/town abandon` | The same as in the menu, see [Towns](docs/towns.md#having-one) |

For staff:

| Command | What it does |
| --- | --- |
| `/femtowns` | Shows the version, and whether Lands, Bedrock forms, the database, paying and the camps work |
| `/femtowns menu` | Opens the staff menu with the camps and towns |
| `/femtowns camps`, `info`, `tp`, `findcamp`, `spawncamp`, `removecamp` | Look at, visit, find, place and remove camps. See [Camps](docs/camps.md#for-staff) |
| `/femtowns list`, `info`, `tp`, `allow`, `transfer`, `rename`, `helper`, `remove`, `repair`, `wait` | Look at and change towns. See [Towns](docs/towns.md#for-staff) |
| `/femtowns reload` | Reads the settings, texts, trades and workers again |
| `/femtowns testmenu` | Opens a test menu, to check that menus work on Java and Bedrock. It doesn't do or cost anything |
| `/femtowns testsmith [market]` | Lets the smith repair what you're holding, without a Township. **It costs real money.** With `market` you get the Market Town discount |
| `/femtowns buildtest <number> <land> [colour]` | Builds all buildings of a town around a camp and checks every block. **Only for test servers**: it isn't undone, and everything that stood on those spots is gone |
| `/femtowns setstage <town> <2-4>` | Moves a town up without anyone paying. It can't go back down |
| `/femtowns skipdays town\|camp ...` | As if days went by, to try the weekly upkeep and clearing a yard. **Only for test servers**. See [Towns](docs/towns.md#for-staff) |
| `/femtowns landtest create\|status\|delete [player]` | Protects 5 x 5 chunks around a player as a test town, shows it, or removes it again. **Only for test servers**, the automatic tests use it. It has nothing to do with real towns |

`reload`, `camps`, `removecamp`, `buildtest`, `landtest` and everything for towns except `tp` also work from the console. The rest needs a player. The commands that are still coming are in the [plan](docs/plan.md#staff-commands).

## Permissions

| Permission | Default | For |
| --- | --- | --- |
| `femtowns.camps` | Everyone | `/camps` |
| `femtowns.use` | Everyone | `/town` |
| `femtowns.admin` | Nobody, not even ops | All `/femtowns` commands, and building in camps and towns in creative |

With LuckPerms: `lp user <name> permission set femtowns.admin true`.

## Files

Everything is in `plugins/FemTowns/`. What's in them is explained in [Settings, texts and the database](docs/configuration.md).

| File | What |
| --- | --- |
| `config.yml` | Settings |
| `messages.yml` | Every text |
| `trades.yml` | What the trader sells |
| `workers.yml` | What workers make |
| `database.mv.db` | Saved data: the camps, the towns, and what staff changed |
| `landtest.yml` | Test towns made with `landtest`. Only there if you used it |

## Troubleshooting

| Problem | What to do |
| --- | --- |
| FemTowns doesn't start, and the console mentions `floodgate` | Install Floodgate on this server, also when Geyser is on the proxy |
| Bedrock players get a chest menu instead of a form | Run `/femtowns` and look at the Bedrock line. Behind a proxy, Floodgate has to be on both, with the same `key.pem` |
| "Lands isn't installed or didn't start" | Without Lands no town can be claimed. Check the console for a Lands error |
| "There's no room for a town here" | Someone has land less than 5 chunks from the campfire |
| "There's something with items in it" when starting to build | Empty the chest at the spot it names. It stands where a house, path or yard comes |
| A town's houses aren't finished, or miss something | `/femtowns repair <town>` |
| A town's land is gone in Lands | It's made again when the founder joins. See [Towns](docs/towns.md#when-something-goes-wrong) |
| The smith says paying doesn't work | Run `/femtowns` and look at the Money line. You need VaultUnlocked and an economy that works with it |
| `/femtowns` is an unknown command, also for ops | Give yourself `femtowns.admin` |
| Every command is red while typing, and the console says `Invalid argument type` | A plugin on the server is too old for this Minecraft version, so the game never gets the command list. LuckPerms before 5.5.98 does this to ops on 26.4 |
| There are no camps | They only appear in new land, made after FemTowns was installed. `/femtowns` says if the data pack didn't load |
| `/femtowns reload` says there's a mistake in a file | Nothing was changed. The console says which line. It's often a missing quote or a wrong number of spaces |
