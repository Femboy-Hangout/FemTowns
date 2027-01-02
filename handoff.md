# FemTowns handoff

Running notes for whoever works on FemTowns next. Newest state first, history at the bottom.

## What it is

Travellers set up camp in the wild, a player pays to become the founder, and the camp grows into a town in four stages. The full plan is in [docs/plan.md](docs/plan.md).

## Where things stand (2027-01-02)

- **Version 0.13.3 only changes a test.** `BuildingsIT` failed by chance on GitHub when grass left a seed. A few are fine now, but not at the farm (`Drops`). `/femtowns buildtest` also says how many things lie on the ground and where.
- **Version 0.13.2 fixes what the payment review found.** A refund came before it was saved that the purchase was off. If that save failed too, or the server crashed in between, the next start still finished it, and the player had both. Now the refund comes last (`refundAfter`). Players are also saved right after a repair, a meal and handing in, so a crash can't undo that while the payment stays.
- **Version 0.13.1 fixes `/femtowns repair` in a flat world.** It stopped with an error when a yard was less than 8 blocks above the bottom of the world. A chest someone fills in a new yard while the land is being made flat should stay now too, but no test covers that moment.
- **Version 0.13.0 makes the land of a town flat.** Every building used to pick its own height, so a town on a hill had steps everywhere and its yard could be a hill. Now everything stands as high as the campfire, and a soft slope at the edge goes up or down to the land around it. Nobody has looked at one in game yet.
- **Camps don't come on steep mountains anymore** (also 0.13.0). In two of seven test towns the flat land ended at a cliff of 20 to 30 blocks. Camps are a bit further apart because of it. `CampSpots` asks the server itself how high the land will be, because Bukkit can't. Check it with every new Minecraft version: it writes a warning when it doesn't work.
- **Version 0.12.2 has a limit of 3 new towns a day** for the whole server, so they aren't all gone in the first weekend (`towns.new-per-day`). It counts what's already in `ft_towns`, so the database stays the same.
- **Version 0.12.1 marks the yards.** In 0.12.0 a yard was just bare ground with sparks for 20 seconds, and nobody could find it. Now every yard has lantern posts on its corners and a sign, also in towns that are there already. The texts have its coordinates, and the sparks last a minute and show from further away.
- **Version 0.12.0 has everything in the plan up to milestone 7**: Homestead, upkeep, the trader and the innkeeper, workers, Township with the smith and the stable, Market Town, the explorer, and placeholders. 0.5.0 to 0.11.0 were never released on their own, the [history](#history) says what each one added.
- All unit tests pass, and all live tests pass on Paper 26.4.1. On Folia 26.3 the newest parts pass too, see [Tests for 0.12.0](#tests-for-0120).
- **Trying it by hand has started** on Java, up to a Township. Nobody has tried it on Bedrock. The automatic tests only use Java players.
- **Milestone 0 (Lands proof)** passes all ten checks on Paper 26.4.1 build 93 and Folia 26.3, with Lands 9.8.1, the version the SMP runs, and with 9.1.1.
- **Milestone 1 (groundwork)** is built: settings, texts, the database, menus with Bedrock forms, and CI. All automatic tests pass on both servers. The menus work for a real Java player, but nobody has tried them on Bedrock yet. CI passes on GitHub, also for 0.4.0.
- **Milestone 2 (camps)** is built: they generate in new land, are protected, can be found, and staff can manage them. See [Camps](docs/camps.md). Nobody has looked at one in game yet, on Java or Bedrock.
- **Milestone 3 (claiming)** is built: the camp leader explains and sells the camp, `/town`, helpers, names, giving it up, and the staff tools. See [Towns](docs/towns.md). A real Java player bought a camp. The rest hasn't been tried by hand, and nothing on Bedrock.
- **Milestones 4 to 7 (growing, residents, workers, all stages)** are built.

## Next

- Look at a town on a hill by hand: does the flat land look good, and the slope around it?
- Houses from before 0.13.0 keep their height, so an older town can still have a step at a door.
- Tests with Lands on Paper, 0.13.0: `DailyLimitIT`, `TownshipIT` and `YardEdgeIT` passed. `UpdateIT` found the repair error above, and `UpkeepIT` still expected a full chest to stay in a new yard. Both have to run again with 0.13.1, and so do `UpgradesIT`, `UpgradeCrashIT`, `MarketTownIT`, `UpkeepCrashIT`, `TroubleIT` and `PlaceholdersIT`.

1. The checks a person has to do, on Java and Bedrock: do the camps and buildings look good, is it clear how to buy a camp and grow a town, does tapping the camp leader open the menu once, typing a name, handing in, every villager's menu, and are the yards easy to find.
2. Before the SMP: does FemEconomy keep every balance after a restart on MySQL? See [Open](#open). Also ask if its withdraw and deposit are safe from any thread (some refunds run on the database's), and if a withdraw that failed never took money.
3. The older live tests once more on Folia with this version, before it goes on a Folia server.

## Tests for 0.13.2

- On Paper 26.4.1 with Lands 9.6.0, FemEconomy 1.0-014 and VaultUnlocked 2.21.1. Passed: all unit tests, two tests of `TroubleIT` (the new one where both saves fail, and the one where one fails), `UpkeepCrashIT`, `UpgradeCrashIT`, `TraderIT`, `TownCrashIT` and `UpgradesIT`.
- `TownsIT` fails after its restart, because FemEconomy forgot every balance on H2, see [Open](#open). 0.13.1 fails in the same way with these jars.
- `SmithIT` passed up to the real FemItems gear, which wasn't on that computer.
- CI on GitHub: seven of the eight jobs passed. On Paper, the towns further away failed once on wheat seeds lying in a house. That's not about payments, and the same test passed with 0.13.1.
- Not run: Folia with Lands, and the other live tests. No test covers handing over a sale that fails (`Selling`) on a server.

## Tests for 0.12.1

- CI on GitHub runs everything that works without Lands, on Paper and Folia. Since 0.13.0 that's three jobs next to each other for each, and the results show how high the land of every test town was before and after. `BuildingsIT` is one of those now, it gets LuckPerms from Modrinth. New work goes to the `test` branch first, and to `main` once it passes there.
- CI passed on Paper and Folia, first try: the quick tests, `BuildingsIT` with the hills, and `GroundworkIT` without Lands. The rest is skipped there.
- On Paper with Lands: `UpdateIT` (towns from 0.4.0 and 0.12.0) and `TownshipIT` pass with the stairs in it. `UpkeepIT` and `YardEdgeIT` passed just before the stairs, and weren't run again.
- `TownshipIT` failed once on a sold horse that still seemed to be in its stall, and passed twice after that. Probably a wild horse or one of the camp that walked by: it counted every horse there, and now only the ones for sale.
- New in CI: `ReloadIT` updates 0.12.0 to the new version with PlugManX and checks that the new code runs. Before, it only swapped in the same code.
- Still to do with Lands before a release: the posts on Folia. Nobody has tried them on Bedrock yet.

## Tests for 0.12.0

| Live test | Paper 26.4.1 | Folia 26.3 |
| --- | --- | --- |
| `MarketTownIT`, `ExplorerIT`, `TraderIT`, `PlaceholdersIT` | ✅ | ✅ |
| `TownshipIT`, `WorkersIT`, `UpkeepIT`, `UpkeepCrashIT` | ✅ | ✅ with the version that added them |
| `UpgradesIT`, `UpgradeCrashIT`, `YardEdgeIT`, `ChaosIT`, `FolkIT`, `CampsIT`, `GroundworkIT`, `SmithIT` | ✅ | ✅ with 0.5.0 |
| `TroubleIT` | ✅ | ✅ with 0.5.0, without the reload while building, which is Paper only |
| `BuildingsIT` | ✅ | ✅ with 0.5.0, so only the Homestead buildings. `MarketTownIT` checks every block of the rest |
| `TownsIT`, `TownCrashIT`, `LandsProofIT`, `UpdateIT`, `ManyTownsIT` | ✅ | ⬜ not with the last versions of these tests |
| `ReloadIT`, `NewLandIT` | ✅ | Paper only |

- The last change was in the check behind `/femtowns buildtest`: it called a block wrong when only a detail had changed, like a fence that reaches for a hill. `BuildingsIT` (without the flat towns), `MarketTownIT`, `UpdateIT` and `ReloadIT` ran again on Paper after that.
- After a change in `src/main`, run at least the tests around it again on both.
- Skipped isn't passed. A test without its jars is skipped without an error.
- One test server at a time on a computer with 16 GB, two use up the memory. The server's logs are kept in `target/server-logs`.

## Open

- The SMP's villager reroll has to skip town villagers (before milestone 5).
- A Bedrock player to test with (milestone 1). The test server has VaultUnlocked and FemEconomy now, so buying can be tried there.
- FemEconomy doesn't log what players pay through VaultUnlocked, so its log won't show what towns cost them. FemEconomy may have to change for that.
- The payment code is reviewed (0.13.2). `Explorer` has no refund, and doesn't need one: the tip is saved before it's paid, and nothing can fail after that.
- FemEconomy 1.0-013 can lose every balance: when it makes a new H2 database and the server stays on for a few minutes, that first session is gone after a restart, without an error. Seen on Folia 26.3 with only FemEconomy and VaultUnlocked. A database that already existed kept its money. Version 1.0-014 still does it on H2, on Paper 26.4.1, and there it was the second session, so one restart isn't always enough. Not tried on MySQL, which the SMP uses. Until it's fixed, restart once right after a wipe, before players join.
- If the server crashes within minutes after staff put a camp down with `spawncamp`, the world may not have saved it yet and the camp is empty. Remove it and put it down again.
- When the world is replaced but Lands keeps its data, the land of old towns still blocks camps in the same spots: Lands goes by the world's name. FemTowns doesn't clean that up. Clear Lands' data too, or staff need a tool for it.
- Not checked yet: Lands' weekly upkeep with a real economy, expiry of an old town, projectiles at a town's edge, and Lands refusing a chunk halfway.

## Build

- Maven wrapper, Kotlin 2.4.21, Java 25. Built against Paper API `26.4.1.build.93-beta`. It also builds against `26.3.build.255-stable`, which is how it's tested on Folia. `api-version` is 26.3, so don't use anything that's new in 26.4.
- The Lands API (9.8.0) comes from the author's own Maven repo. The Lands plugin itself is paid and never goes in the repo.
- MCProtocolLib for 26.4.1 is still a snapshot, pinned to one build (`-47`), because a later one asks for a library that was never published. It renamed some player actions. `FakePlayerClient.action` handles both names.
- CI builds and tests on Paper 26.4.1 and Folia 26.3, without Lands.

## Found out the hard way

- Lands makes the creator of an admin land its owner, which uses their only land slot, and refuses to create one without a creator. `LandsTowns.release` hands it over right after creating it. See [Lands](docs/architecture.md#lands).
- With the SMP's limits, someone who owns a land can't be trusted in another one. That's Lands on its own, not FemTowns.
- Lands gives new players tools on their first join, and holding one seems to swallow right-clicks. The tests clear the inventory first.
- Folia ignored `permissions.yml` and doesn't print the results of console commands. The tests use LuckPerms, and `/femtowns landtest block` to look at a block.

- LuckPerms before 5.5.98 breaks the command list for ops on 26.4: every command is red and nothing autocompletes. The console says `Invalid argument type` on every join. Not a FemTowns bug.
- `yes`, `no`, `on` and `off` as names in a YAML file turn into true and false, so texts can't be named that.
- The form library skips unreadable answers with one of its close handlers. See [Bedrock](docs/architecture.md#bedrock).

- Folia has no `/item` command. The tests use `clear` and `give`.
- Don't use plain dirt in a live test: grass grows over it, and that looks like a broken block.

- One plugin has only one ticket per chunk. The next building step started before the last one let go, so the land it needed was let go too and unloaded ten seconds later, and building stopped without an error when nobody was near. `BuildingPlacer` counts now who still needs a chunk.
- A future on which nobody waits swallows its error. `onLand` passes every error on.
- FemEconomy pays 25 for a player's first stone. `TownScenes.join` gives that advancement first, or every balance is 25 off.
- In a brand-new world a camp can take up to a minute to load, and leaves that fall leave saplings behind.
- Grass under a wall, a stair or a slab turns into dirt. The placer uses dirt there right away.
- After a crash Lands can still have the founder as a member of the town's land, with all rights and using their own slot. `LandsTowns.releaseAgain` puts that right when they join.
- On Folia `/clear` answers with the number of players, not items. The tests count what's in the player's own inventory.
- Lands puts its first-join items in the first hotbar slots a moment after joining, over what's there.
- Lands asks `ChunkPreClaimEvent` for our own claims too, so `CampClaims` has to know when it's us.
- The game turns a camp at random when it's placed, so its fire can be some blocks away from where you put it.

## History

| Version | What |
| --- | --- |
| 0.13.3 | Nothing changes for players. `/femtowns buildtest` says how many things lie on the ground and where |
| 0.13.2 | Nobody can get a refund and keep what they paid for anymore, when the database breaks or the server crashes at the wrong moment. A crash soon after a repair, a meal or handing in materials doesn't undo it anymore |
| 0.13.1 | `/femtowns repair` works in a flat world too. A chest someone fills in a new yard while the land is made flat stays where it is, and the text about a full chest in the way also fits yards now |
| 0.13.0 | The land of a town gets flat when it grows to a Homestead: houses, yards and paths are all as high as the campfire, without steps. Around it there's a slope of up to 14 blocks, a bit uneven, that only changes what nature made. Yards are ready to build on. `/femtowns repair` does the same for a town from before, but its houses keep their height, and so does a yard someone did something in. Camps don't come on steep mountains anymore |
| 0.12.2 | At most 3 new towns a day for the whole server. When it's full, the camp leader's menu says how many hours to wait. Giving a town up doesn't make room that day, and it's in `config.yml` |
| 0.12.1 | You can find your yard now: lantern posts on its corners, a sign at the one closest to the campfire, and its coordinates in `/town`. The posts are placed once, and never over something you built. Paths through a camp on a hill have stairs now, and no more blocks in the way. A town from before gets those with `/femtowns repair` |
| 0.12.0 | The first release after 0.4.0, with everything below it. Placeholders for the scoreboard and tab list, and staff can move a town up with `/femtowns setstage`. Growing a town is in the anonymous stats now, not only buying one |
| 0.11.0 | Only released as part of 0.12.0. A Township has an explorer on the market. For money they tell you where something is that nobody has seen yet, once a day |
| 0.10.0 | Only released as part of 0.12.0. A Township can grow to a Market Town, the last stage: a town hall, a guard house with a guard, and a gate. It has all five workers, something rare at the trader, cheaper repairs and longer meals |
| 0.9.0 | Only released as part of 0.12.0. A Homestead can grow to a Township: a smithy, a stable, a market, a third house, a second yard and a second worker. The smith lives in the smithy and repairs your gear. In the stable you can buy one of three horses a week, and every founder gets one for free |
| 0.8.0 | Only released as part of 0.12.0. A Homestead has a worker. The founder picks a lumberjack, farmer, fisher, mason or shepherd, and they fill a storage that holds three days. Founder and helpers can empty it. What they make is in the new `workers.yml`. The trader can't give something twice anymore when the server crashes at the wrong moment |
| 0.7.0 | Only released as part of 0.12.0. Every town has a trader and an innkeeper: the two travellers next to the fire get a job once the camp is a town. The trader's goods are in the new `trades.yml` |
| 0.6.0 | Only released as part of 0.12.0. A Homestead pays 150 a week from its own purse. Is it empty, then the town pauses, the founder is warned every week, and after 4 weeks staff get a message and decide. When you give up a town you can have its yard cleared after 3 days, and stop that until then. `/femtowns wait` and `/femtowns skipdays` are new |
| 0.5.0 | Only released as part of 0.12.0. A town can grow to a Homestead: hand in materials, pick a colour, pay, and the houses, a well, a farm and paths go up. Founders and helpers can build in a yard of 16 x 16. The houses stay when a town is given up, and the next founder pays for them. Pets, villagers and boats are moved out of the way, and half trees are taken away. `/femtowns buildtest` puts the buildings around a camp on a test server and checks every block. Clicking a stage in the menu shows a readable page |
| 0.4.0 | You can buy a camp and it's your town. The leader explains what you get, `/town` runs it, helpers, names, giving it up, and staff can list, change and repair towns. A crash while buying never costs money for nothing. All live tests pass on Paper 26.4.1 and Folia 26.3, except the PlugManX one, which is Paper only |
| 0.3.3 | The smith: hold something worn, pay, and it's repaired. Better gear costs more, half worn costs half. `/femtowns testsmith` tries him, and `/femtowns` says if paying works. All live tests pass on Paper 26.4.1 and Folia 26.3, except the PlugManX one, which is Paper only |
| 0.3.2 | `/camps` is a menu now, with a button to turn the messages about new camps off. The menus look like the ones in FemItems: a border, a picture of what it's about, and Back and pages in the bottom row. The camps menu shows how far away each camp is |
| 0.3.1 | `/femtowns findcamp` takes you to a camp nobody has seen. `spawncamp` warns you when the ground is uneven. Camps are in taiga too, they were missing there. All live tests pass on Paper 26.4.1 and Folia 26.3, except the PlugManX one, which is Paper only |
| 0.3.0 | Milestone 2: camps in new land, `/camps`, and the staff menu and commands for them. Reloading with PlugManX works on Paper |
| 0.2.2 | The game knows every `/femtowns` command now: it lists them while you type and no longer treats them as plain text. `menu` is called `testmenu` now. The ten Lands checks pass on 9.8.1 |
| 0.2.1 | Floodgate is required now. Geyser stays optional, because on the SMP it only runs on the proxy |
| 0.2.0 | Milestone 1: settings, texts, database, menus that are also Bedrock forms, CI |
| 0.1.0 | Milestone 0: a town's land is created, protected and deleted through Lands without using the founder's slots |
