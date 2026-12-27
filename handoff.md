# FemTowns handoff

Running notes for whoever works on FemTowns next. Newest state first, history at the bottom.

## What it is

Travellers set up camp in the wild, a player pays to become the founder, and the camp grows into a town in four stages. The full plan is in [docs/plan.md](docs/plan.md).

## Where things stand (2026-12-27)

- Version 0.2.1, not released. It runs on the test server only, next to the other Fem plugins.
- **Milestone 0 (Lands proof)** passes all ten checks on Paper 26.4.1 build 93 and Folia 26.3, with Lands 9.1.1. The SMP runs 9.8.1, so it has to pass there too before anything can be released.
- **Milestone 1 (groundwork)** is built: settings, texts, the database, menus with Bedrock forms, and CI. All automatic tests pass on both servers. No real Java or Bedrock player has tried the menus yet, and CI hasn't run on GitHub yet.
- There are no camps or towns yet. Staff have `/femtowns`, `/femtowns reload`, `/femtowns menu` (a test menu) and `/femtowns landtest create|status|delete [player]`.
- **Changed plan:** camps generate in the world like other random structures. They're no longer put down and taken away by the plugin. See [Camps](docs/plan.md#camps-milestone-2).

## Next

1. Try `/femtowns menu` on Java and on Bedrock.
2. Run the ten checks on Lands 9.8.1.
3. Milestone 2: camps, with their [staff commands](docs/plan.md#staff-commands).

## Open

- How workers stay fair for the economy (before milestone 6).
- The SMP's villager reroll has to skip town villagers (before milestone 5).
- A Bedrock player to test with (milestone 1), and a test server with VaultUnlocked and an economy (milestone 3).
- Not checked yet: Lands' weekly upkeep with a real economy, expiry of an old town, and buckets, projectiles and other explosions at a town's edge.

## Build

- Maven wrapper, Kotlin 2.4.21, Java 25. Built against Paper API `26.4.1.build.93-beta`. It also builds against `26.3.build.255-stable`, which is how it's tested on Folia. `api-version` is 26.3, so don't use anything that's new in 26.4.
- The Lands API (9.8.0) comes from the author's own Maven repo. The Lands plugin itself is paid and never goes in the repo.
- MCProtocolLib for 26.4.1 is still a snapshot, and it renamed some player actions. `FakePlayerClient.action` handles both names.
- CI builds and tests on Paper 26.4.1 and Folia 26.3, without Lands.

## Found out the hard way

- Lands makes the creator of an admin land its owner, which uses their only land slot, and refuses to create one without a creator. `LandsTowns.release` hands it over right after creating it. See [Lands](docs/architecture.md#lands).
- With the SMP's limits, someone who owns a land can't be trusted in another one. That's Lands on its own, not FemTowns.
- Lands gives new players tools on their first join, and holding one seems to swallow right-clicks. The tests clear the inventory first.
- Folia ignored `permissions.yml` and doesn't print the results of console commands. The tests use LuckPerms, and `/femtowns landtest block` to look at a block.

- `yes`, `no`, `on` and `off` as names in a YAML file turn into true and false, so texts can't be named that.
- The form library skips unreadable answers with one of its close handlers. See [Bedrock](docs/architecture.md#bedrock).

## History

| Version | What |
| --- | --- |
| 0.2.1 | Floodgate is required now. Geyser stays optional, because on the SMP it only runs on the proxy |
| 0.2.0 | Milestone 1: settings, texts, database, menus that are also Bedrock forms, CI |
| 0.1.0 | Milestone 0: a town's land is created, protected and deleted through Lands without using the founder's slots |
