# FemTowns handoff

Running notes for whoever works on FemTowns next. Newest state first, history at the bottom.

## What it is

Travellers set up camp in the wild, a player pays to become the founder, and the camp grows into a town in four stages. The full plan is in [docs/plan.md](docs/plan.md).

## Where things stand (2026-12-30)

- Version 0.4.0, not released. It's not on any server yet.
- **Milestone 0 (Lands proof)** passes all ten checks on Paper 26.4.1 build 93 and Folia 26.3, with Lands 9.8.1, the version the SMP runs, and with 9.1.1.
- **Milestone 1 (groundwork)** is built: settings, texts, the database, menus with Bedrock forms, and CI. All automatic tests pass on both servers. The menus work for a real Java player, but nobody has tried them on Bedrock yet. CI passes on GitHub, also for 0.3.3.
- **Milestone 2 (camps)** is built: they generate in new land, are protected, can be found, and staff can manage them. See [Camps](docs/camps.md). Nobody has looked at one in game yet, on Java or Bedrock.
- **Milestone 3 (claiming)** is built: the camp leader explains and sells the camp, `/town`, helpers, names, giving it up, and the staff tools. See [Towns](docs/towns.md). A town has one stage and nobody can build in it yet. Nobody has tried it by hand yet, or on Bedrock.
- **The smith** from milestone 5 is built ahead of the rest: menu, prices, paying and repairing. There are no town villagers yet, so staff try him with `/femtowns testsmith`. Nobody has tried him by hand yet, or on Bedrock.

## Next

1. Look at a few camps by hand, on Java and Bedrock, and try `/femtowns testmenu` on Bedrock.
2. Count camps in a large area, and compare how fast new land is made with and without them.
3. Buy a camp by hand, on Java and Bedrock, also with a Bedrock name with a prefix or a space.
4. Milestone 4: yards, upgrades up to Homestead, and upkeep.

## Open

- The SMP's villager reroll has to skip town villagers (before milestone 5).
- A Bedrock player to test with (milestone 1). The test server has VaultUnlocked and FemEconomy now, so buying can be tried there.
- FemEconomy doesn't log what players pay through VaultUnlocked, so its log won't show what towns cost them. FemEconomy may have to change for that.
- Someone else should review the payment code before it goes on the SMP.
- FemEconomy 1.0-013 can lose every balance: when it makes a new H2 database and the server stays on for a few minutes, that first session is gone after a restart, without an error. Seen on Folia 26.3 with only FemEconomy and VaultUnlocked. A database that already existed kept its money. Not tried on MySQL or a newer version. Until it's fixed, restart once right after a wipe, before players join.
- If the server crashes within minutes after staff put a camp down with `spawncamp`, the world may not have saved it yet and the camp is empty. Remove it and put it down again.
- Not checked yet: Lands' weekly upkeep with a real economy, expiry of an old town, and buckets, projectiles and other explosions at a town's edge.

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

- After a crash Lands can still have the founder as a member of the town's land, with all rights and using their own slot. `LandsTowns.releaseAgain` puts that right when they join.
- On Folia `/clear` answers with the number of players, not items. The tests count what's in the player's own inventory.
- Lands puts its first-join items in the first hotbar slots a moment after joining, over what's there.
- Lands asks `ChunkPreClaimEvent` for our own claims too, so `CampClaims` has to know when it's us.
- The game turns a camp at random when it's placed, so its fire can be some blocks away from where you put it.

## History

| Version | What |
| --- | --- |
| 0.4.0 | You can buy a camp and it's your town. The leader explains what you get, `/town` runs it, helpers, names, giving it up, and staff can list, change and repair towns. A crash while buying never costs money for nothing. All live tests pass on Paper 26.4.1 and Folia 26.3, except the PlugManX one, which is Paper only |
| 0.3.3 | The smith: hold something worn, pay, and it's repaired. Better gear costs more, half worn costs half. `/femtowns testsmith` tries him, and `/femtowns` says if paying works. All live tests pass on Paper 26.4.1 and Folia 26.3, except the PlugManX one, which is Paper only |
| 0.3.2 | `/camps` is a menu now, with a button to turn the messages about new camps off. The menus look like the ones in FemItems: a border, a picture of what it's about, and Back and pages in the bottom row. The camps menu shows how far away each camp is |
| 0.3.1 | `/femtowns findcamp` takes you to a camp nobody has seen. `spawncamp` warns you when the ground is uneven. Camps are in taiga too, they were missing there. All live tests pass on Paper 26.4.1 and Folia 26.3, except the PlugManX one, which is Paper only |
| 0.3.0 | Milestone 2: camps in new land, `/camps`, and the staff menu and commands for them. Reloading with PlugManX works on Paper |
| 0.2.2 | The game knows every `/femtowns` command now: it lists them while you type and no longer treats them as plain text. `menu` is called `testmenu` now. The ten Lands checks pass on 9.8.1 |
| 0.2.1 | Floodgate is required now. Geyser stays optional, because on the SMP it only runs on the proxy |
| 0.2.0 | Milestone 1: settings, texts, database, menus that are also Bedrock forms, CI |
| 0.1.0 | Milestone 0: a town's land is created, protected and deleted through Lands without using the founder's slots |
