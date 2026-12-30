# Testing

[Back to the README](../README.md) · [Plan](plan.md) · [Contributing](../CONTRIBUTING.md)

## Four kinds of tests

| Kind | Checks | Where |
| --- | --- | --- |
| **Unit** | Rules and sums, without a server | `src/test/kotlin/dev/femtowns/plugin/<package>/<Class>Test.kt` |
| **Live** | A real server with fake Java players doing the real actions | `src/test/kotlin/dev/femtowns/plugin/live/<Feature>IT.kt` |
| **By hand, Java** | How it looks and feels | The checklists below, on the test server |
| **By hand, Bedrock** | Forms and tapping villagers | The same, with Floodgate and a real Bedrock player |

Fake players are Java only. A green run says nothing about Bedrock, so a milestone with a menu or a villager isn't done until someone has tried it on Bedrock.

Each feature gets its own live test class, so it can be run alone while working on it.

## Running them

| Command | What runs |
| --- | --- |
| `.\mvnw.cmd -B clean verify` | Build and unit tests |
| `.\mvnw.cmd -B clean verify -P live-test` | Also the live tests on Paper 26.4.1 |
| `.\mvnw.cmd -B clean verify -P live-test "-Dpaper.api.version=26.3.build.255-stable" "-Dmcprotocollib.version=26.3-3" "-Dlive.platform=folia" "-Dlive.mcVersion=26.3"` | Built against 26.3 and tested on Folia 26.3 |

Lands is a paid plugin, so **its jar never goes in the repo or in CI**. The live tests use the one in the team's test server folder next to this repo, or `"-Dlands.jar=<path>"`, and are skipped without it. LuckPerms has to be in the same folder as Lands: it gives the fake players `lands.command.*`.

`CampsIT` makes a new, normal world each time and needs LuckPerms in the test server's `plugins` folder. It's skipped without it, so CI doesn't run it.

`ReloadIT` needs PlugManX there too.

`TownsIT` and `TownCrashIT` need Lands, LuckPerms, VaultUnlocked and FemEconomy from there. They restart once before they begin: FemEconomy 1.0-013 can forget every balance of the session in which it made its database. `TownCrashIT` kills the server five times on purpose, so it takes a while.

`SmithIT` needs VaultUnlocked and FemEconomy in the test server's `extra-plugins`, and FemItems with its items and LuckPerms in `plugins`. It's skipped without them.

CI runs the unit tests and `GroundworkIT` on Paper 26.4.1 and Folia 26.3, on a server without Lands. The tests with Lands are run by hand before every release.

There's no Folia 26.4 yet, so FemTowns can't be called tested on it.

### Trying it on the test server

The team's test server copies the newest `target/femtowns-*.jar` on every start and removes the old one, so build first, then start it. Give yourself `femtowns.admin`, and join with Java at `localhost`, or with Bedrock at the computer's address and port 19132.

`GroundworkIT` downloads Floodgate by itself. Its second test needs `Geyser-Spigot.jar` in the test server's `extra-plugins`, and is skipped without it.

## Rules

1. Test what players do: walk up, click, pay, log out. The console is only for setup.
2. Also test what must **not** happen, with an ordinary player: no op, no admin permissions.
3. Check the setup before the result. A chest nobody can open also "passes" a test that strangers can't open it.
4. For money and items, always test a double click, two players at once, logging out, a full inventory and a server stop halfway.
5. Every fixed bug gets a test that fails without the fix.
6. Run the live tests on Paper and Folia before calling a milestone done.
7. Say what wasn't tested, in the commit and in `handoff.md`.

## Every menu on Bedrock

Done by a real Bedrock player, on a phone if possible, for every menu in the milestone:

1. It opens as a form, from the villager and from the command.
2. Every button does the same as on Java, and the text is readable on a small screen.
3. Closing it changes nothing and costs nothing.
4. Leaving it open while the camp gets claimed or the money runs out, then pressing yes, gives a clear message and costs nothing.
5. Tapping fast opens it once and pays once.

## Checklists

### 0: Lands proof

`LandsProofIT`, run on Paper 26.4.1 and Folia 26.3 with the same results.

| # | Check | Lands 9.1.1 | Lands 9.8.1 |
| --- | --- | --- | --- |
| 1 | Owns a land already: the town still works | ✅ | ✅ |
| 2 | Land, trust and claim counts don't change | ✅ | ✅ |
| 3 | Trusted in a friend's land, then gets a town | ✅ | ✅ |
| 4 | Has a town, then gets trusted by a friend | ✅ | ✅ |
| 5 | The founder can open chests and break blocks | ✅ | ✅ |
| 6 | A stranger, TNT, lava and pistons can't do damage | ✅ | ✅ |
| 7 | Access is back after a restart | ✅ | ✅ |
| 8 | Upkeep is 0 and expiry leaves the town alone | ✅ new town only | ✅ new town only |
| 9 | The founder can't change the town in Lands | ✅ | ✅ |
| 10 | Deleting it frees every chunk | ✅ | ✅ |

Still to try: buckets, projectiles and other explosions, and check 8 with a real economy and an old town.

### 1: Groundwork

- **Unit:** settings fall back to defaults; missing settings are reported; every message key in the code exists; an older database is upgraded; a menu offers the same choices as a chest and as a form.
- **Live:** starts and stops cleanly; `/femtowns reload` keeps the old settings when the file is broken; without Lands it loads and says why claims are off; only staff can use `/femtowns`.
- **By hand:** the test menu on Java and Bedrock; when a form can't be sent, the chest menu opens.

| Done | How |
| --- | --- |
| ✅ | All unit and live checks, on Paper 26.4.1 and Folia 26.3 |
| ✅ | Answers from a Bedrock client, against the real form library (`FormsTest`) |
| ✅ | FemTowns reaches Floodgate 2.2.5 and Geyser 2.13.0 on both servers |
| ✅ | `/femtowns testmenu` tried by a real Java player |
| ⬜ | `/femtowns testmenu` tried by a real Bedrock player, with the list in [Every menu on Bedrock](#every-menu-on-bedrock) |

### 2: Camps

- **Unit:** direction words; the structure files are complete and name each other correctly; the server limit.
- **Live:** camps generate in new land on Paper and Folia, with their villagers and horses; how many there are in a large area; every one is remembered, also after a restart; one split over several chunks or Folia regions is counted once; nobody can damage a camp, take its horses or claim it with Lands; making new land with and without the data pack takes about the same time; the staff commands for camps, from the game and the console, and not for ordinary players.
- **By hand:** does it look good on hills, in forests and near water? Does it fit with the SMP's other structure packs? Can you find one, on Java and Bedrock? 

| Done | How |
| --- | --- |
| ✅ | A camp in a new, normal world, on Paper 26.4.1 and Folia 26.3 (`CampsIT`): its fire, tents, villagers and horses, being found, the smell, protection, a restart, and the staff commands |
| ✅ | Its land can't be claimed with Lands 9.8.1 (`LandsProofIT`) |
| ✅ | `/plugman reload` with PlugManX 3.2.1 on Paper, also with a renamed jar (`ReloadIT`) |
| ⬜ | How many there are in a large area, and if making new land gets slower |
| ⬜ | By hand, on Java and Bedrock |
| ⬜ | Next to the SMP's other structure packs |

### 3: Claiming

- **Unit:** a payment stopped at any step ends finished or refunded.
- **Live:** enough and too little money; two players at once; double click; logging out in the menu; Lands failing halfway costs nothing; a second town is refused; helpers get and lose access; abandoning frees the land; every staff command for towns, also for a founder who's offline; nothing is removed or given away without `confirm`; the staff menu does the same as the commands, and ordinary players can't open it.
- **By hand:** claim and abandon on Java and Bedrock, also with a Bedrock name that has a prefix or a space.

| Done | How |
| --- | --- |
| ✅ | Buying and running a town, on Paper 26.4.1 and Folia 26.3 (`TownsIT`): too little money, a double click, two buyers at once, leaving halfway, protection, helpers, names, the staff tools, a restart, and giving it up |
| ✅ | Killing the server at five points of buying and giving up (`TownCrashIT`), on both: never paid for nothing. Afterwards access is given without an error, and the town uses none of the founder's own land slots |
| ⬜ | Really opening a chest after a crash, Lands refusing a chunk halfway, land that has to be made again, a refund into a full inventory, `/plugman reload` with towns, and a replaced world |
| ⬜ | By hand, on Java and Bedrock |

### 4: Upgrades

- **Unit:** plots never overlap; yards never touch a building plot; nobody can hand in more than needed.
- **Live:** fill a yard, upgrade, and it's untouched; nothing can be placed outside yards, also not by helpers or with buckets and pistons; a restart halfway finishes the building; chests never lose items.
- **By hand:** hand in materials and watch an upgrade on Java and Bedrock.

### 5: Residents and trades

- **Unit:** no trade in `trades.yml` can be sold to the shop for a profit; stock and refills.
- **Live:** no duplicate or missing villagers after 10 restarts and chunk reloads; hits do nothing; after a monster kills one it comes back on time; no job changes, breeding, boats or leads.
- **By hand:** tap every villager on Bedrock (the menu opens once, nobody gets hurt); trade on Bedrock; the SMP's reroll and enchant plugins leave the trades alone.

The smith is built already, without his villager:

| Done | How |
| --- | --- |
| ✅ | Prices, rounding, and money back when it goes wrong (`RepairPricesTest`, `MoneyTest`) |
| ✅ | With FemEconomy and FemItems, on Paper 26.4.1 and Folia 26.3 (`SmithIT`): paying once with a double click, too little money, another item in your hand, closing it, and everything on the item staying. Real boss gear only on Paper |
| ⬜ | `/femtowns testsmith` by hand, on Java and Bedrock |

### 6: Workers

- **Unit:** the right amount for any time gap; stops when full; a clock that goes back makes nothing.
- **Live:** take with room, too little room and a full inventory; double click; founder and helper at once; server stop while taking; a dead worker makes nothing.
- **By hand:** pick, check and empty a worker on Java and Bedrock.

### 7: All stages

- **Live:** from camp to Market Town in one go; placeholders for players with and without a town.
- **By hand:** a full playthrough on Java and on Bedrock; every price and text read by a person.

### 8: Release

- Everything above again, with copies of the SMP's settings and its exact Paper and Lands versions.
- 20 towns with players around, without a noticeable drop in tick speed.
- A replaced world archives its towns.
- The money and item code reviewed by a second developer.
- The README and guides followed step by step by someone who hasn't used the plugin.
