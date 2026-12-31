# FemTowns plan

[Back to the README](../README.md) · [Testing](testing.md) · [Architecture](architecture.md)

What FemTowns will do and in what order. When a feature is finished, its details move to its own guide (see [Docs](#docs)) and only a line and a link stay here.

Status: ✅ done · 🔨 being worked on · ⬜ not started

## The short version

1. While exploring new land you smell a campfire.
2. You find a tiny camp: a few tents, a campfire, some villagers and maybe a horse or two.
3. You right-click the camp leader, pay, and the camp is yours and protected.
4. You bring materials and money to grow it: Camp → Homestead → Township → Market Town.
5. New buildings appear, more villagers move in, trades get better, and workers make things while you're away.

## Milestones

One at a time. Each one ends with its [test checklist](testing.md#checklists) passing and a go-ahead before the next starts.

| # | Version | Milestone | Done when | Status |
| --- | --- | --- | --- | --- |
| 0 | 0.1 | Lands proof | All ten checks pass on the Lands version the SMP runs (9.8.1) | ✅ |
| 1 | 0.2 | Groundwork: settings, texts, database, menus with Bedrock forms, CI | Loads cleanly on Paper 26.4.1 and Folia 26.3; a test menu opens on Java and Bedrock | 🔨 built, needs a Bedrock player |
| 2 | 0.3 | Camps | New land has camps in good spots, not too many, and exploring doesn't get slower | 🔨 built, needs trying by hand |
| 3 | 0.4 | Claiming | You can buy a camp, and no crash or double click ever loses money or a town | 🔨 built, needs trying by hand |
| 4 | 0.5 and 0.6 | Upgrades up to Homestead, and upkeep | An upgrade never touches a yard | ⬜ |
| 5 | 0.7 | Residents and trades | No duplicate or missing villagers after restarts and chunk reloads | ⬜ |
| 6 | 0.8 | Workers | Items can't be duplicated or lost | 🔨 built, tests still have to run |
| 7 | 0.9 | Township, Market Town, placeholders | All four stages played through on Java and Bedrock | 🔨 Township and Market Town are built, not tested by hand. The explorer and placeholders are written |
| 8 | 1.0 | Release | Tested with copies of the SMP's settings, performance checked, docs complete | ⬜ |

Bedrock forms are part of milestone 1, before any feature needs a menu, so nothing has to be fixed for Bedrock afterwards.

## Features

### Camps (milestone 2)

Built, see [Camps](camps.md) for how they work. Camps are found by exploring, can't be damaged, and their land can't be claimed with Lands.

- **C8 Server limit.** At most 40 towns. When it's full, camps can't be claimed until a town is given up.
- **C9 The name.** Lands has its own camps, so texts say "travellers" or "traveller camp". Once it's paid for, it's always called a town.

### Claiming (milestone 3)

Built, see [Towns](towns.md).

- **T1 The offer.** Right-click (or tap) the camp leader to see the price and what you get. If there's no room to grow into a town, the leader says so before you pay.
- **T2 Paying.** Everything is checked again, then it's all or nothing. If the server stops halfway, the next start finishes or refunds it.
- **T3 Protection.** All 5 x 5 chunks are claimed at once, as an admin land the player doesn't own in Lands, so it never counts towards their limits. If Lands isn't working, nothing can be claimed.
- **T4 Your town.** `/town` opens the same menu as the mayor. One town per player, after 5 hours of playtime.
- **T5 Helpers.** Up to 3 players who can use the town and build in its yards.
- **T6 Giving it up.** `/town abandon`, confirmed twice, no refund, frees the land. You can claim again after 7 days.
- **T7 The name.** You pick one when you claim, and can change it once a week. Bad words are refused.

### Upgrades (milestones 4 and 7)

| Stage | Name | Looks like | Unlocks | Villagers |
| --- | --- | --- | --- | --- |
| 1 | Founding Camp | Tents, campfire, hitching post | Basic trades | 3 |
| 2 | Homestead | First houses, well, small farm | First specialist, first worker, one yard | 5 |
| 3 | Township | Smithy, stable, market stalls | Smith, horse trader, explorer, second worker, second yard | 8 |
| 4 | Market Town | Town hall, a gate with two small towers, guards | Rare trades, all five workers, cheaper repairs | 12 |

Lands uses Settlement, Hamlet, Village, Town, Borough and City for its own levels, so no stage has one of those names.

- **U1 Handing in materials** a bit at a time, with a progress bar. Money is only taken at the final confirm.
- **U2 Building.** Buildings appear one at a time, spread out so the server doesn't lag.
- **U3 Yards.** 16 x 16 blocks, the only place founders and helpers can build. Upgrades never touch them.
- **U4 Buildings as files.** `.nbt` files made in game with structure blocks, so builders don't need code. They're our own designs, see [Decided](#decided) and [Buildings](buildings.md).

### Residents and trades (milestone 5)

- **R1 Residents** are real villagers with a fixed job, look and name. They never change job, breed or pick things up.
- **R2 Dying.** Monsters can kill them, but they're back at home after 30 minutes. The mayor can't die, and players can't hurt any of them.
- **R3 The innkeeper** is in every town too. A meal fills you up and gives a small effect for a while, once an hour. Built.
- **R4 Horses** are decoration. The ones in the stable of a Township are for sale, see [Towns](towns.md#the-stable).
- **R5 The smith** repairs what you hold, for money, from Township on. Built, see [the settings](configuration.md#configyml). He's in the smithy.
- **R6 The trader** is in every town. He sells building, garden and other odd things for money, with new picks every Monday and a limited stock. He never buys anything. Built, see [Towns](towns.md#the-trader).

### Workers (milestone 6)

Built, see [Workers](workers.md).

- **W1 What they do.** A worker slowly fills a storage and stops when it's full, after three days. Click them to see and take what's there.
- **W2 Counting time.** What a worker made is worked out when you look, from the time since the last visit. Nothing runs in the background and a restart loses nothing.
- **W3 Picking them.** One worker at Homestead, two at Township, all five at Market Town. The founder chooses which, but only one of each kind.
- **W4 `workers.yml`** sets what they make and how much per day. How they look is fixed.
- **W5 They can't die** for now, like everyone else in a town. When monsters can kill residents (R2), a dead worker makes nothing until they're back.
- **W6 Their pay** is the town's weekly upkeep, so they don't need food. If the upkeep isn't paid, they stop.

| Worker | Makes | Per day |
| --- | --- | --- |
| Lumberjack | Oak, birch or spruce logs | 16 |
| Farmer | Wheat, carrots or potatoes | 32 |
| Fisher | Cod or salmon | 8 |
| Mason | Cobblestone | 64 |
| Shepherd | White wool | 16 |

Never ores, enchantments or boss drops.

### Bedrock (every milestone)

- **B1** Every menu is a real Bedrock form (Cumulus) through Floodgate, which FemTowns requires, with the same choices as on Java. No menu is finished without its form. If a form can't be sent, the chest menu opens and the console says so once.
- **B2** Tapping a villager opens its menu, also when the tap arrives as a hit. One tap opens it once and never hurts.
- **B3** Nothing needs a click or hover in chat. The command is always written out.
- **B4** Everything the mayor does also works through `/town`.
- **B5** Names with a `.` or `*` in front, or with spaces, work everywhere.
- **B6** Nothing important relies on glowing or display entities, which Bedrock shows differently or not at all.
- **B7** Anything you type or pick, like a town name or a helper, is a text box or a list in the form. Never an anvil or a sign.
- **B8** Paying and giving up a town ask for a yes or no in their own form. Closing a form always means no, and everything is checked again after the answer, because a form can stay open for a long time.

### Around it

- **P1 Placeholders** `%femtowns_...%` for the scoreboard and tab list, see [Placeholders](placeholders.md). FemTowns never draws its own.
- **P2 Staff commands**, see [below](#staff-commands).
- **P3 New map.** When a world is replaced, its towns are archived. They're never built into the new map.
- **P4 Inactive founders.** After 45 days offline, staff see the town in `/femtowns list` and decide. Nothing is deleted by itself.

### Staff commands

All under `/femtowns`, with the permission `femtowns.admin`, which is off by default. `<town>` is the town's name or its founder.

| Command | What it does | Milestone |
| --- | --- | --- |
| *(nothing)* | Version, and whether Lands, Bedrock forms and the database work | ✅ 1 |
| `reload` | Reads the settings and texts again | ✅ 1 |
| `menu` | The staff menu, with the camps and the towns | ✅ 2 |
| `camps [page]` | Every known camp: number, place, found or not | ✅ 2 |
| `info` | About the camp you're standing in | ✅ 2 |
| `tp <camp>` | Takes you there. Also with a town | ✅ 2 |
| `findcamp` | Takes you to a camp in land nobody has been to | ✅ 2 |
| `testsmith [market]` | Tries the smith, for real money, until there are towns | ✅ 5 |
| `spawncamp` | Puts a camp where you stand, for events and testing | ✅ 2 |
| `removecamp <camp>` | Takes an unclaimed camp off the list and removes its villagers and horses | ✅ 2 |
| `list [page]` | Every town: founder, stage, place, when the founder was last online | ✅ 3 |
| `info <town>` | Founder, helpers, stage, land, payments and handed-in items | ✅ 3 |
| `allow <player>` | Lets someone claim without the playtime or the 7 days | ✅ 3 |
| `transfer <town> <player>` | Gives a town to someone else | ✅ 3 |
| `rename <town> <name>` | Changes a bad name, without the weekly wait | ✅ 3 |
| `helper <town> add\|remove <player>` | Changes the helpers | ✅ 3 |
| `remove <town>` | Deletes a town and frees its land | ✅ 3 |
| `repair <town>` | Gives access again and puts missing villagers back | ✅ 3 |
| `setstage <town> <stage>` | Moves a town up to a stage, without paying | ✅ 4 |

- `/femtowns menu` opens the **staff menu** (camps and towns): pick a camp or town from a list, then go there, look at it or change it. The commands do the same, and the console only has those.
- They work from the console too, except the ones that need a place to stand.
- They work on Bedrock: nothing has to be clicked in chat, and long lists have pages.
- `removecamp`, `remove`, `transfer` and `setstage` first say what will happen, and only do it when repeated with `confirm`. In the menu that's a yes or no question.
- Who changed what is written to the console and the database, so staff can look back.

## Prices

All in the config, and still to be tuned.

| Step | Money | Materials |
| --- | --- | --- |
| Claim a camp | 500 | 16 bread |
| To Homestead | 2,500 | 256 logs, 128 cobblestone |
| To Township | 7,500 | 512 logs, 256 stone bricks, 64 iron |
| To Market Town | 20,000 | 512 stone bricks, 128 iron, 32 diamonds |

Towns take money out of the economy and never pay any. No trade may cost less than the shop pays for the item.

## Decided

- Kotlin, Java 25 and Maven; Paper 26.4 and Folia 26.3 from the same code.
- Protection through Lands, without using the player's slots.
- One town per player; building only in yards; no free `/town home`.
- Residents die to monsters and come back; the mayor can't die.
- Camps generate in the world like other random structures, from a data pack inside the plugin. They stay tiny, about one every 2,000 blocks, and stay until they're claimed.
- At most 40 towns on the server.
- Buildings are our own designs, with the game's villages as an example and a bit more flair, in five kinds of land. Nothing from the game is copied into this repo. The founder picks the town's colour, for banners, beds and carpets.
- Camps may show on the web map. The land has to be explored first, so finding a missed one there is fair game. That's why the map shouldn't be pre-generated before FemTowns is on it.
- It's a "camp" until someone pays, then it's their "town". The commands are `/camps` and `/town`, and the first stage is Founding Camp.
- To claim: 5 hours of playtime, and 7 days since giving up a town. One rename a week, with a filter for bad words.
- Bedrock works from the start.

## Still open

| Question | Needed before | Suggestion |
| --- | --- | --- |
| How does the SMP's villager reroll skip town villagers? | Milestone 5 | A tag it can check |

## Later, not now

More building styles, map markers, a quest line, a page in `/settings`, custom items in trades, raids, visiting towns, a leaderboard, daily town orders.

## Docs

Each finished feature gets its own guide, like in the other Fem plugins.

| Page | Written in milestone |
| --- | --- |
| `docs/configuration.md`: settings, texts, the database | 1 |
| `docs/camps.md`: where camps generate, limits | 2 |
| `docs/towns.md`: claiming, helpers, stages, yards, prices | 3 and 4 |
| `docs/buildings.md`: making and adding buildings | 4 |
| `docs/residents-and-trades.md`: villagers, `trades.yml` | 5 |
| `docs/workers.md`: `workers.yml` | 6 |
| `docs/placeholders.md` | 7 |
| README: install, for players, commands, permissions, files, troubleshooting | From 1, complete in 8 |
