# Placeholders

[Back to the README](../README.md) · [Towns](towns.md) · [Configuration](configuration.md)

With [PlaceholderAPI](https://github.com/PlaceholderAPI/PlaceholderAPI) on the server you can show someone's town on the scoreboard, in the tab list or in chat. FemTowns never draws those itself. Restart the server after adding PlaceholderAPI.

## Someone's own town

The one they founded, or else the first one they help in. Without a town these are empty.

| Placeholder | Gives |
| --- | --- |
| `%femtowns_town%` | The town's name |
| `%femtowns_founder%` | Who founded it |
| `%femtowns_stage%` | `Founding Camp`, `Homestead`, `Township` or `Market Town`, as it's called in `messages.yml` |
| `%femtowns_stage_number%` | `1` to `4` |
| `%femtowns_helpers%` | How many helpers it has |
| `%femtowns_paused%` | `true` when its upkeep isn't paid |
| `%femtowns_role%` | `founder` or `helper` |
| `%femtowns_has_town%` | `true` or `false`, never empty |

## The town they're standing in

`%femtowns_here%` is its name, and empty in the wild. The first six above work here too, like `%femtowns_here_founder%` and `%femtowns_here_stage%`.

## The whole server

`%femtowns_total%` is how many towns there are.

They have no colours, so you pick those yourself. Try one with `/papi parse me %femtowns_town%`.
