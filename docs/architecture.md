# FemTowns architecture

[Back to the README](../README.md) · [Contributing](../CONTRIBUTING.md) · [How the Fem plugins fit together](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md)

A map of the code for developers: what exists, and where new code goes.

## What exists (0.4.0)

Under `src/main/kotlin/dev/femtowns/plugin/`:

| File | What |
| --- | --- |
| `FemTownsPlugin.kt` | Startup, shutdown and reloading. Without a working Lands or database nothing can be claimed, and the console says why |
| `StaffCommand.kt` | `/femtowns`, with the test menu. Every subcommand is a Brigadier node, so the game can list it while typing |
| `Settings.kt`, `Messages.kt`, `MissingKeys.kt` | `config.yml` and `messages.yml`, see [configuration](configuration.md) |
| `camps/CampsBootstrap.kt` | Adds the data pack with the camps before the worlds load |
| `camps/Camp.kt`, `camps/CampRegistry.kt` | What a camp is, and the list of them, in memory and in the database |
| `camps/CampWatcher.kt` | Notes camps in new land, and sees when a player is near one: the smell, finding it, and `CampFolk` |
| `camps/CampFolk.kt` | Puts the villagers and horses there, each exactly once |
| `camps/CampGuard.kt` | Nobody can change a camp or touch its villagers and horses |
| `camps/CampsCommand.kt`, `camps/CampStaff.kt` | `/camps`, and what staff can do |
| `lands/CampClaims.kt` | Keeps the land around a camp free in Lands, except for FemTowns itself |
| `towns/Town.kt`, `towns/TownRegistry.kt` | What a town is, which names are allowed, and the list of them |
| `towns/Claiming.kt` | Buying and giving up, and what happens when the server stops halfway |
| `towns/TownAccess.kt` | Lets founders and helpers into the land on every join |
| `towns/TownActions.kt` | Changes a founder and staff can both make, with all the checks |
| `towns/TownMenu.kt`, `towns/TownCommand.kt` | The Camp Leader, the Mayor and `/town` |
| `towns/TownStaff.kt` | Towns in `/femtowns` and the staff menu |
| `menus/Screen.kt` | What a menu is: `Choices`, `Confirm` or `TextInput` |
| `menus/Menus.kt` | Shows a screen the right way, and makes sure it's only answered once |
| `menus/ChestMenu.kt`, `menus/TextWindow.kt` | How a screen looks on Java. The chest has the same style as the menus of FemItems |
| `bedrock/BedrockForms.kt` | Who's on Bedrock, and sending them forms |
| `bedrock/Forms.kt`, `bedrock/Bridges.kt` | The only code that names Floodgate, Geyser or form classes |
| `economy/Money.kt` | Taking and giving money, and `buy`: pay, do something small, or get your money back |
| `economy/ServerMoney.kt`, `economy/VaultBridge.kt` | The same through VaultUnlocked. Only the bridge names its classes |
| `residents/Smith.kt`, `residents/RepairPrices.kt` | The smith, and what he asks |
| `storage/Database.kt` | The H2 database on its own thread, with upgrades |
| `lands/LandsTowns.kt` | The only class that changes anything in Lands: creating, protecting, giving access to and deleting a town's land |
| `lands/LandNames.kt` | Names Lands accepts, also from Bedrock names |
| `lands/TownArea.kt` | Which chunks belong to a town |
| `lands/LandTest.kt` | `/femtowns landtest`, only for `LandsProofIT` |

## Where new code goes

Packages under `dev.femtowns.plugin`, split by feature like FemItems. The class names are a guide, not a promise.

| Package | Milestone | What belongs there |
| --- | --- | --- |
| `buildings` | 4 | `Layout`, `BuildingPlacer`, `YardGuard`, `Upgrades` |
| `residents` | 5 | `Residents`, `ResidentGuard`, `ResidentClicks`, `Trades` |
| `workers` | 6 | `Worker`, `WorkerStorage`, `WorkerMenu` |
| `placeholders` | 7 | `TownsExpansion` |

Rules like "how much did this worker make?" (`WorkerStorage`) take plain values and give an answer, so unit tests can check them without a server.

Files in `src/main/resources/`: `paper-plugin.yml`, `config.yml`, `messages.yml`, and later `trades.yml`, `workers.yml`, `layouts/<style>.yml`, and `femtowns_datapack/` with the camps and buildings.

## Camps

- The camp in `femtowns_datapack/` is a normal jigsaw structure. `tools/make_camp.py` makes its ground plan. The tents only fit in one place each, because the anchors sit right in the corners.
- `centre.nbt` is saved in 26.3's format. 26.4 reads that, but not the other way round.
- `AsyncStructureGenerateEvent` runs on the threads that make land, and its box is the chunk's, not the camp's. So `CampWatcher` only remembers the chunk, and asks for the real box when it loads.
- `/place structure` doesn't tell the world there's a structure. `spawncamp` looks for the campfire instead.
- The villagers aren't in the structure file. `CampFolk` only acts when all chunks of the camp and their entities are loaded, or it would make doubles.
- The game doesn't send a damage event for villagers that can't be hurt. `PrePlayerAttackEntityEvent` catches the hit that a tap on Bedrock can turn into.

## Reloading

Staff update with PlugManX, so a new copy has to be able to take over while players are online (`ReloadIT`). Close what's open in `onDisable`, start things for the players who are already there in `onEnable`, and don't do anything in a menu's answer once the plugin is off. The data pack is only read when the server starts.

## Lands

A town is an admin land. That alone isn't enough, as the first tests showed:

- Lands won't create a land without a creator, and makes the creator its owner, which uses up the player's only slot.
- So right after creating it, `LandsTowns` hands the land to a fixed "nobody" id, takes the founder out of it, and puts back the land they were editing in Lands.
- The founder gets in through Lands' system flags. Those only work for players who are **not** trusted in the land.
- **System flags aren't saved.** They're given again on every join and after Lands loads. Lands only knows a player a moment after they join, so FemTowns keeps trying for 30 seconds.
- Save the land's ULID, never its name.
- Never change the "nobody" id. It owns every existing town.

Lands can answer on another thread. Go to the right region or entity scheduler before touching the world or a player.

## Bedrock

A menu is described once as a `Screen` and opened with `Menus.open`, so a feature can't have a chest menu and forget the form.

- What a button does runs on the player's own thread, at most once. Still check everything again in there: a form can stay open for a long time.
- A menu that opens from another one replaces it. Don't close the old one first, that moves the player's mouse back to the middle.
- If no form can be sent, the normal menu opens and the console says so once.
- Only touch `Forms` and the bridges after checking the plugin is enabled. Floodgate can fail to start, and Geyser often isn't there.
- In Cumulus 1.1.2 (the form library), `closedOrInvalidResultHandler` with a plain `Runnable` skips answers it can't read. Use the kind with a parameter.

## Money

- Everything goes through `Money`. The economy is looked up every time, because it can start after FemTowns or be reloaded.
- `Money.buy` remembers nothing. If the server crashes right in the middle, a repair or its price can get lost. That's fine for a repair, not for buying a camp, see below.
- FemEconomy doesn't write payments through VaultUnlocked in its transaction log. Its log only has other plugins that write to it themselves.

## Buying a camp

A crash can come at any moment, and FemEconomy can't say afterwards if a payment went through. So `Claiming` saves every step before it does the next one:

1. `CLAIMING` is saved, then the land is made. Nothing is paid.
2. `PAYING` is saved, then the money and the bread are taken in one tick on the player's thread.
3. `ACTIVE` is saved. Only now it's a town.

At the next start, `CLAIMING` is undone and `PAYING` is finished: a free camp is better than paying for nothing. Bread is never given back after a crash, because the player's inventory went back in time too. Giving a town up goes `LEAVING`, delete the land, `GONE`, and is also picked up again. Paying for upgrades should work the same way.

- `TownRegistry.reserve` checks everything that can't be true twice (the camp, the name, one town per player, the most on the server) in one go.
- The database writes to the disk on every commit (`WRITE_DELAY=0`). H2 normally waits up to half a second.
- `-Dfemtowns.pause-at=<step>` makes `Claiming` wait there for 30 seconds. `TownCrashIT` uses it to kill the server at that point.
- Lands can lose a land in a crash. `Claiming.remakeLand` makes it again, but needs the founder online, because Lands does.

## The smith

- `Smith.open(player, discount)` is all a villager has to call. Who may use him, and if the town is open, has to be checked before that.
- He checks that you still hold exactly the same item when you say yes. If anything about it changed, you pay nothing.
- Custom gear is recognised by FemItems' `femitems:item` mark. FemItems takes the `repairable` component off gear with its own repair item, and that's how the smith knows it's rare. An item with only a skin has another mark, so it costs what it always did.
- Only the damage changes. Don't rebuild the item, or it loses things.

## Dependencies

| Plugin | Needed? | For |
| --- | --- | --- |
| Lands | Yes, to claim towns | Protection. Built against the 9.8.0 API, never bundled |
| VaultUnlocked and an economy | Yes, for the smith and to claim towns (milestone 3) | Payments. Its plugin name is `Vault`. Never bundled |
| Floodgate | **Yes, FemTowns doesn't load without it** | Bedrock forms (Cumulus) |
| Geyser-Spigot | No | A second way to send forms, if it's on the same server. Never make it required: on the SMP it only runs on the proxy |
| PlaceholderAPI | No | Placeholders (milestone 7) |

H2 is bundled in the jar, as in FemQuests.
