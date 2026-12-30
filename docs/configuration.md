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
| `towns.per-player` | `1` | Towns one player can have |
| `towns.days-until-next-claim` | `7` | Days before someone can claim again after giving up their town |
| `towns.playtime-hours` | `5` | Hours someone has to have played before their first claim. `0` turns it off |
| `towns.helpers` | `3` | Helpers a founder can add |
| `towns.days-between-renames` | `7` | Days between two name changes of a town |
| `towns.bad-words` | A short list | Names with one of these in them are refused. Capitals, spaces and digits used as letters don't matter |
| `claim.money` | `500` | What a camp costs |
| `claim.bread` | `16` | Bread it costs on top of that |
| `smith.simple` | `25` | What the smith asks for repairing iron and simpler gear, bows, shields and fishing rods |
| `smith.diamond` | `100` | Diamond gear, elytras, tridents and maces, and custom gear from FemItems that isn't rare |
| `smith.netherite` | `250` | Netherite gear |
| `smith.rare` | `400` | Custom gear with its own repair item (`repair-with` in FemItems), like boss gear and platinum |
| `smith.market-town-discount` | `20` | Percent off in a Market Town |

The smith's prices are for something that's completely worn out. Half worn costs half, rounded up. Custom gear made of netherite without its own repair item costs the netherite price.

How often and where camps appear isn't a setting, see [Camps](camps.md#changing-how-often-or-where-they-appear).

The smith can only be tried with `/femtowns testsmith` until towns have one.

The prices of the later stages, which the menus show already, become settings when those stages are built.

## `messages.yml`

Every text, in [MiniMessage](https://docs.advntr.dev/minimessage/format.html). Words in `<angle brackets>` that aren't colours are filled in by FemTowns. Texts under `admin` are only seen by staff.

On Bedrock, titles and buttons are shown without colours, because the buttons are too light to read them on. The text above the buttons uses the closest of the 16 old colours.

Don't name a text just `yes`, `no`, `on` or `off`: YAML reads those as true and false.

## `database.mv.db`

An H2 database, made on the first start. It has the camps (where they are, who found them), the towns with their founders and helpers, and a log of what staff changed. When someone buys a camp it also notes their playtime and balance, without saying who it was, to help set the prices later. Don't edit or copy it while the server runs.

When a new FemTowns version changes how things are saved, it first makes a copy, `database-before-version-<number>.zip`. If FemTowns finds a database from a newer version, it leaves it alone and nothing can be claimed until you update.
