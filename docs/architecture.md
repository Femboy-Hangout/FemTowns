# FemTowns architecture

[Back to the README](../README.md) · [Contributing](../CONTRIBUTING.md) · [How the Fem plugins fit together](https://github.com/Femboy-Hangout/FemItems/blob/main/docs/plugin-ecosystem.md)

A map of the code for developers: what exists, and where new code goes.

## What exists (0.13.3)

Under `src/main/kotlin/dev/femtowns/plugin/`:

| File | What |
| --- | --- |
| `FemTownsPlugin.kt` | Startup, shutdown and reloading. Without a working Lands or database nothing can be claimed, and the console says why |
| `StaffCommand.kt` | `/femtowns`, with the test menu. Every subcommand is a Brigadier node, so the game can list it while typing |
| `Settings.kt`, `Messages.kt`, `MissingKeys.kt` | `config.yml` and `messages.yml`, see [configuration](configuration.md) |
| `camps/CampsBootstrap.kt` | Adds the data pack with the camps before the worlds load |
| `camps/Camp.kt`, `camps/CampRegistry.kt` | What a camp is, and the list of them, in memory and in the database |
| `camps/CampWatcher.kt` | Notes camps in new land, and sees when a player is near one: the smell, finding it, and `CampFolk` |
| `camps/CampSpots.kt` | Keeps camps off steep mountains, before the land is made |
| `camps/CampFolk.kt` | Puts the villagers and horses there, each exactly once |
| `camps/CampGuard.kt` | Nobody can change a camp or touch its villagers and horses |
| `camps/CampsCommand.kt`, `camps/CampStaff.kt` | `/camps`, and what staff can do |
| `lands/CampClaims.kt` | Keeps the land around a camp free in Lands, except for FemTowns itself |
| `towns/Town.kt`, `towns/TownRegistry.kt` | What a town is, which names are allowed, and the list of them |
| `towns/Claiming.kt` | Buying and giving up, and what happens when the server stops halfway |
| `towns/Upgrades.kt` | Handing in, paying to grow, building, the colour, and what happens when the server stops halfway |
| `towns/TownUpkeep.kt` | Looks at the clock every minute: takes the weekly upkeep, pauses towns, tells the founder and staff. Also filling the purse, and what happens when the server stops halfway |
| `towns/Clearing.kt` | Clears the yards of a town that was given up, 3 days later |
| `towns/YardGuard.kt` | Founders and helpers build in their yard and nowhere else, and nothing crosses its edge |
| `towns/Steps.kt` | What buying and growing share: doing something on the player's thread, and the pauses for the crash tests |
| `towns/TownAccess.kt` | Lets founders and helpers into the land on every join |
| `towns/TownActions.kt` | Changes a founder and staff can both make, with all the checks |
| `towns/TownMenu.kt`, `towns/TownCommand.kt` | The Camp Leader, the Mayor and `/town` |
| `towns/TownStaff.kt` | Towns in `/femtowns` and the staff menu |
| `buildings/Layout.kt` | The town map: which spot belongs to which building or yard, and who can build where |
| `buildings/Earthworks.kt` | How high the land of a town gets: flat, with a slope around it |
| `buildings/Ground.kt`, `buildings/Turn.kt`, `buildings/Paths.kt` | What a building digs away and fills up, which way it faces, and the paths to the doors, the corners and the gate |
| `buildings/BuildingPlacer.kt` | Puts buildings and paths in the world, a few blocks per tick, and checks them |
| `buildings/Construction.kt` | Everything a stage puts around a camp, one building after the other |
| `buildings/Builds.kt` | What stands around each camp: the stage, the colour, the kind of land and the height of every building. Saved by camp, because it stays when a town is given up |
| `buildings/BuildingTest.kt` | `/femtowns buildtest` |
| `buildings/HandIn.kt`, `buildings/Upkeep.kt` | Rules for materials and upkeep |
| `buildings/YardMarks.kt` | Where the lantern posts and the sign of a yard go |
| `buildings/YardCopy.kt` | What the ground of a yard was like when it opened, so clearing it can put that back |
| `menus/Screen.kt` | What a menu is: `Choices`, `Confirm` or `TextInput` |
| `menus/Menus.kt` | Shows a screen the right way, and makes sure it's only answered once |
| `menus/ChestMenu.kt`, `menus/TextWindow.kt` | How a screen looks on Java. The chest has the same style as the menus of FemItems |
| `bedrock/BedrockForms.kt` | Who's on Bedrock, and sending them forms |
| `bedrock/Forms.kt`, `bedrock/Bridges.kt` | The only code that names Floodgate, Geyser or form classes |
| `economy/Money.kt` | Taking and giving money, and `buy`: pay, do something small, or get your money back |
| `economy/ServerMoney.kt`, `economy/VaultBridge.kt` | The same through VaultUnlocked. Only the bridge names its classes |
| `residents/Smith.kt`, `residents/RepairPrices.kt` | The smith, and what he asks |
| `residents/Goods.kt` | `trades.yml`, and which goods a town has in a week. That's worked out from the town and the week, so nothing is saved for it |
| `residents/Trader.kt`, `residents/Sales.kt` | Selling them, the stock, and giving what someone was buying when the server crashed |
| `residents/Innkeeper.kt` | Meals |
| `workers/Worker.kt` | What a worker is, what they made in some time, and `workers.yml` |
| `workers/Workers.kt` | Their menus, picking one, and taking what they made |
| `workers/Parcels.kt` | What's on its way from a worker to a player, so a crash never loses or doubles it |
| `storage/Receipts.kt` | What a player got lately, saved in the same file as their inventory |
| `storage/Database.kt` | The H2 database on its own thread, with upgrades |
| `lands/LandsTowns.kt` | The only class that changes anything in Lands: creating, protecting, giving access to and deleting a town's land |
| `lands/LandNames.kt` | Names Lands accepts, also from Bedrock names |
| `lands/TownArea.kt` | Which chunks belong to a town |
| `lands/LandTest.kt` | `/femtowns landtest`, only for `LandsProofIT` |

## Where new code goes

Packages under `dev.femtowns.plugin`, split by feature like FemItems. The class names are a guide, not a promise.

| Package | Milestone | What belongs there |
| --- | --- | --- |
| `residents` | 5 | More villagers with a job |
| `placeholders` | 7 | More in `TownsExpansion`. It only reads memory, because scoreboards ask all the time and from any thread |

Rules like "how much did this worker make?" (`Worker.settled`) take plain values and give an answer, so unit tests can check them without a server.

Files in `src/main/resources/`: `paper-plugin.yml`, `config.yml`, `messages.yml`, `trades.yml`, `workers.yml`, and `femtowns_datapack/` with the camps and buildings.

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
- What a player carries is normally saved every few minutes, but money almost at once. So after a repair, a meal or handing in materials we save the player right away (`Player.saveNow`).
- **A refund comes last.** `refundAfter` first saves that the purchase is off, and only then gives the money back. If that can't be saved there's no refund, because the next start finishes the purchase. The other way round someone could have both.
- FemEconomy doesn't write payments through VaultUnlocked in its transaction log. Its log only has other plugins that write to it themselves.

## Buying a camp

A crash can come at any moment, and FemEconomy can't say afterwards if a payment went through. So `Claiming` saves every step before it does the next one:

1. `CLAIMING` is saved, then the land is made. Nothing is paid.
2. `PAYING` is saved, then the money and the bread are taken in one tick on the player's thread.
3. `ACTIVE` is saved. Only now it's a town.

At the next start, `CLAIMING` is undone and `PAYING` is finished: a free camp is better than paying for nothing. Bread is never given back after a crash, because the player's inventory went back in time too. Giving a town up goes `LEAVING`, delete the land, `GONE`, and is also picked up again. Paying for upgrades should work the same way.

- `TownRegistry.reserve` checks everything that can't be true twice (the camp, the name, one town per player, the most on the server) in one go.
- The database writes to the disk on every commit (`WRITE_DELAY=0`). H2 normally waits up to half a second.
- `-Dfemtowns.pause-at=<step>` makes `Claiming` wait there for 30 seconds. `TownCrashIT` uses it to kill the server at that point. `-Dfemtowns.fail-at=<step>` makes saving fail there. More steps go with a comma, and `call-off` is saving that a purchase is off.
- Lands can lose a land in a crash. `Claiming.remakeLand` makes it again, but needs the founder online, because Lands does.

## Placing buildings

- `BuildingPlacer.build(site)` skips blocks that are right already. After a restart, call it again with the same `Site` and it finishes the job. Crops that grew and soil that got wet count as right.
- Save the `level` of a site before building starts. Afterwards the ground can't tell anymore.
- Blocks are placed without physics, in this order: clear from the top, foundation, solid blocks, what hangs on them, water.
- The chunks stay loaded while it works, also with nobody near. The next step often starts before the last one lets go, so `BuildingPlacer` counts who still needs a chunk. On Folia it waits until one region has them all.
- Players, pets, villagers, boats and armor stands on the spot go to the campfire first.
- Trees that lose their trunk to a building or path are taken away too, and their leaves fall. Wood without natural leaves is never touched: a player may have built it.
- The files are described in [Buildings](buildings.md).

## Growing a town

1. The land and the heights are worked out and saved in `ft_builds`.
2. `PAYING` is saved, then the money is taken.
3. `BUILDING` and the new stage are saved.
4. The land is made flat. Then a copy of the new yard is saved and it opens: a yard with a height in `ft_builds` but without a copy in `ft_yards` is still closed.
5. The buildings go up, and then it's a normal town again.

Making the land flat never touches a building or an open yard. In the camp and on the slope it only changes columns where everything comes from nature, and nowhere one with things in a chest. The slope can go outside the town's own chunks, but only into the two around it that nobody can claim.

A yard from before 0.13.0 can be on a hill. `/femtowns repair`, or the next stage, compares it with its copy. When nobody did anything there it's closed, made flat and opened again.

The town stays `ACTIVE` all the time, so protection and `/town` keep working. `Upgrades.recover` ends what was left halfway: from `PAYING` on it always grows. While a town grows it can't be given up.

Lands can only let someone build in a whole land. So `YardGuard` refuses everything outside the yard, and has to be registered before `TownAccess` gives anyone the right to build.

## Workers

Nothing runs in the background. A worker has `since`, `stored` and what they make, and `Worker.settled` works out the rest when someone looks. Looking saves nothing.

- They're saved with the town, in the same go as every other change to it.
- Every change to a town's upkeep has to go through `Town.with`: it skips the time the town was paused.
- The villagers are `worker1` to `worker5` in `CampFolk`, by place and not by job, so one without a job is there too.

**Giving items** is all or nothing, also in a crash:

1. In one transaction the items leave the storage and a parcel is written down (`ft_parcels`).
2. On the player's thread they get the items and a receipt, and are saved. Inventory and receipt are in the same file.
3. The parcel is crossed out.

When someone joins and still has a parcel, the receipt says if they have it already. The trader does it the same way.

## Someone in a building

`Post` says who has which place: the smith at 6, 9 in the smithy's file, the stablehand and three horses in the stable's, the guard in front of the tower, and the explorer in the middle of the market. `CampFolk` looks after them separately from everyone at the fire, on the building's own region, with the height from `ft_builds`.

- While the builders are at work nobody is made there. Whoever is in the way of a building and belongs to a town is deleted, and comes back when it's done.
- The buildings stay when a town is given up, so `CampFolk` keeps looking there, and takes away who shouldn't be there anymore.

## Selling

`Selling` does the paying for the trader and the stable: save the sale, take the money, give it with a receipt, finish the sale. After a crash `handOver` gives what's still owed. A seller only says what it is and who may have it.

Horses are worked out from the town and the week (`Mount.of`), so only what's sold is saved, in `ft_sales` as `horse:1` to `horse:3`. `horse:0` is a founder's free one, and that row is never deleted. A horse is sold as an item, because items are saved with the player and horses with the land.

## The explorer

`Explorer` asks `StructureSearch` for a place, saves it in `ft_tips` with `Tips`, and only then takes the money. So a crash in between gives a free tip, and never the other way round.

The game's own search freezes the server when there's nothing near. The game puts at most one structure of a set in every square of so many chunks (`spacing`), so `StructureSearch` asks about one square at a time, for at most 2 milliseconds a tick, on the town's region. One look can take longer. There's only one search at a time on the whole server. The console says how long it took. `spacing` is copied from the game's structure sets: when a new version or data pack changes it, squares are missed or looked at twice, but nothing breaks. Whether land has been made is asked from another thread, because Folia waits for that.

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
| PlaceholderAPI | No | [Placeholders](placeholders.md) |

H2 is bundled in the jar, as in FemQuests.
