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

How often and where camps appear isn't a setting, see [Camps](camps.md#changing-how-often-or-where-they-appear).

The `towns` settings are read and checked already, but do nothing until towns can be claimed (milestone 3).

## `messages.yml`

Every text, in [MiniMessage](https://docs.advntr.dev/minimessage/format.html). Words in `<angle brackets>` that aren't colours are filled in by FemTowns. Texts under `admin` are only seen by staff.

On Bedrock, titles and buttons are shown without colours, because the buttons are too light to read them on. The text above the buttons uses the closest of the 16 old colours.

Don't name a text just `yes`, `no`, `on` or `off`: YAML reads those as true and false.

## `database.mv.db`

An H2 database, made on the first start. It has the camps (where they are, who found them) and a log of what staff changed. Don't edit or copy it while the server runs.

When a new FemTowns version changes how things are saved, it first makes a copy, `database-before-version-<number>.zip`. If FemTowns finds a database from a newer version, it leaves it alone and nothing can be claimed until you update.
