# Settings, texts and the database

[Back to the README](../README.md) · [Plan](plan.md) · [Architecture](architecture.md)

Everything is in `plugins/FemTowns/`. After editing, run `/femtowns reload`.

If a file has a mistake in it, nothing is reloaded and FemTowns keeps using what it had. It never rewrites your files: settings that are missing or make no sense use their default, and the console names them.

## `config.yml`

| Setting | Default | What it does |
| --- | --- | --- |
| `bedrock-forms` | `true` | Real Bedrock forms for Bedrock players. `false` gives everyone chest menus |
| `camps.smell-distance` | `150` | How many blocks away players smell a camp. `0` turns it off |
| `camps.announce-found` | `true` | Tell everyone when a camp is found for the first time |
| `towns.most-on-server` | `40` | Once there are this many towns, no camp can be claimed |
| `towns.new-per-day` | `3` | New towns a day, for the whole server together. A day starts at midnight on the server's clock, and a town that's given up still counts for that day. `0` = no limit |
| `towns.per-player` | `1` | Towns one player can have |
| `towns.days-until-next-claim` | `7` | Days before someone can claim again after giving up their town |
| `towns.playtime-hours` | `5` | Hours someone has to have played before their first claim. `0` turns it off |
| `towns.helpers` | `3` | Helpers a founder can add |
| `towns.days-between-renames` | `7` | Days between two name changes of a town |
| `towns.bad-words` | A short list | Names with one of these in them are refused. Capitals, spaces and digits used as letters don't matter |
| `claim.money` | `500` | What a camp costs |
| `claim.bread` | `16` | Bread it costs on top of that |
| `homestead.money` | `2500` | What growing to a Homestead costs |
| `homestead.logs` | `256` | Logs of any wood it takes. `0` = none |
| `homestead.cobblestone` | `128` | Cobblestone it takes. `0` = none |
| `township.money` | `7500` | What growing to a Township costs |
| `township.logs` | `512` | Logs of any wood it takes. `0` = none |
| `township.stone-bricks` | `256` | Stone bricks it takes. `0` = none |
| `township.iron` | `64` | Iron ingots it takes. `0` = none |
| `market-town.money` | `20000` | What growing to a Market Town costs |
| `market-town.stone-bricks` | `512` | Stone bricks it takes. `0` = none |
| `market-town.iron` | `128` | Iron ingots it takes. `0` = none |
| `market-town.diamonds` | `32` | Diamonds it takes. `0` = none |
| `upkeep.homestead` | `150` | What a Homestead pays a week from its purse. `0` = free, also for the two below |
| `upkeep.township` | `300` | The same for a Township |
| `upkeep.market-town` | `600` | The same for a Market Town |
| `inn.price` | `25` | What a meal from the innkeeper costs |
| `inn.minutes` | `10` | How long it works. The hearty pie works twice as long, and in a Market Town everything does |
| `inn.wait-minutes` | `60` | Minutes until someone can eat again |
| `smith.simple` | `25` | What the smith asks for repairing iron and simpler gear, bows, shields and fishing rods |
| `smith.diamond` | `100` | Diamond gear, elytras, tridents and maces, and custom gear from FemItems that isn't rare |
| `smith.netherite` | `250` | Netherite gear |
| `smith.rare` | `400` | Custom gear with its own repair item (`repair-with` in FemItems), like boss gear and platinum |
| `smith.market-town-discount` | `20` | Percent off in a Market Town |
| `stable.simple`, `stable.good`, `stable.best` | `250`, `500`, `1000` | What the three horses in a stable cost |
| `explorer.near` | `100` | What the explorer asks for a place a Township knows |
| `explorer.far` | `500` | The same for the bigger places of a Market Town |
| `explorer.blocks` | `5000` | How far away such a place can be, 500 to 10,000 |
| `explorer.hours` | `24` | Hours until someone can ask again. `0` = no waiting |

The smith's prices are for something that's completely worn out. Half worn costs half, rounded up. Custom gear made of netherite without its own repair item costs the netherite price.

How often and where camps appear isn't a setting, see [Camps](camps.md#changing-how-often-or-where-they-appear).

## `trades.yml`

What the trader sells. `goods-in-a-camp` is how many different things he has in a camp, `stock` how many of each a week, and `per-player` how many of the same one player can buy. Under `goods` and `rare` is everything he can have:

```yaml
packed-ice: { item: packed_ice, amount: 16, price: 60 }
```

`item` can be a list, then he has one of those that week. Something that's written wrong is left out, and the console says why. Changing this file can change what he has this week.

Only add things nobody can sell again for more, also not after crafting or smelting them.

## `workers.yml`

What the [workers](workers.md) of a town make.

| Setting | Default | What it does |
| --- | --- | --- |
| `storage-days` | `3` | A worker stops when the storage has this many days of work in it |
| `days-between-changes` | `7` | Days between swapping a worker for another one. The first swap can be right away |
| `workers.<worker>.makes` | See the file | What the founder can choose from, 7 items at most |
| `workers.<worker>.a-day` | See the file | How many of them a day |

There are always these five workers, and how they look is fixed. If you take away an item, whoever was making it makes the first one in the list instead. What's in storage already stays there.

Don't add things people get rich from. Workers are paid by the town's upkeep, so what they make in a week shouldn't sell for much more than that.

## `messages.yml`

Every text, in [MiniMessage](https://docs.advntr.dev/minimessage/format.html). Words in `<angle brackets>` that aren't colours are filled in by FemTowns. Texts under `admin` are only seen by staff.

On Bedrock, titles and buttons are shown without colours, because the buttons are too light to read them on. The text above the buttons uses the closest of the 16 old colours.

Don't name a text just `yes`, `no`, `on` or `off`: YAML reads those as true and false.

## `database.mv.db`

An H2 database, made on the first start. It has the camps (where they are, who found them), the towns with their founders and helpers, and a log of what staff changed. It also has what's in the workers' storage, and a copy of the ground of every yard, from before anyone built there. When someone buys a camp or grows a town it also notes their playtime, their balance and how old the town is, without saying who it was, to help set the prices later. Don't edit or copy it while the server runs.

When a new FemTowns version changes how things are saved, it first makes a copy, `database-before-version-<number>.zip`. If FemTowns finds a database from a newer version, it leaves it alone and nothing can be claimed until you update.
