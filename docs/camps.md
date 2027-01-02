# Camps

[Back to the README](../README.md) · [Settings](configuration.md) · [Plan](plan.md)

Small traveller camps that appear in new land, like villages do. Buy one and it's your [town](towns.md).

## What players see

- A campfire with a tall smoke column, two or three tents, sometimes a pile of logs, a hitching post, three villagers and up to two horses.
- Within 150 blocks, a line above the hotbar: "You smell a campfire to the west". It stops once you've been to that camp.
- The first player to reach a camp gets a message, and everyone else hears who found one and roughly where.
- `/camps` opens a menu with the ones that have been found, with a direction and a rounded distance. Press one to get that in chat. The bell turns the messages about new ones off, for you, and so does `/camps mute`.
- The Camp Leader sells the camp when you click, tap or hit them. The others only talk.
- Once it's bought it's a town, so it's not in `/camps` anymore and you don't smell it.

## Where they are

- **Only in land that's made after FemTowns is installed.** Land that already exists doesn't get any.
- In the overworld, in every biome where villages can be: plains, desert, savanna, snowy plains, taiga and the like. Biomes from other packs count too, if the pack lets villages generate there.
- Not on steep mountains. A town is flat, so it would end at a cliff there. When more than a quarter of the land is over 12 blocks higher or lower than the campfire, there's no camp, and the console says so. Hills are fine.
- Not within 10 chunks of a spot where a village could be. Other structures aren't checked.
- The aim is one about every 2,000 blocks. How often you really find one depends on how much ocean and mountain there is.

**Don't pre-generate the map before FemTowns is on the server**, or that land never gets camps. And once a camp is in the world, removing the plugin leaves its tents behind.

## Protection

The camp and three blocks around it can't be changed by anyone: no breaking, placing, buckets, fire, pistons, explosions or water from outside. The villagers and horses can't be hurt, fed, led away or put in a boat. Staff with `femtowns.admin` can build there in creative.

With Lands, the 9 x 9 chunks around a camp can't be claimed either: a town needs 5 x 5, and some room around it. Building there is still possible, but on the 5 x 5 you get a warning, because whoever buys the camp gets everything on it.

## For staff

| Command | What it does |
| --- | --- |
| `/femtowns menu` | The camps, nearest first. Pick one to go there or remove it, find a new one, or put one where you stand |
| `/femtowns camps [page]` | Every known camp: number, place, found or not |
| `/femtowns info` | Which camp you're standing in |
| `/femtowns tp <number>` | Takes you there |
| `/femtowns findcamp` | Takes you to a camp in land nobody has been to. Do it again for the next one. It makes the land around that camp, so the world gets a bit bigger |
| `/femtowns spawncamp` | Puts a camp where you stand. Pick flat ground: unlike in new land, the ground isn't smoothed. On uneven ground it warns you first, and `spawncamp anyway` does it regardless |
| `/femtowns removecamp <number>` | Takes it off the list, sends its villagers and horses away and ends its protection. The tents stay. Asks for `confirm` first. For a camp that's a town, use `/femtowns remove` |

A camp is known from the moment its land is made, so staff also see the ones nobody has found.

## Changing how often or where they appear

That's in the data pack inside the jar, `src/main/resources/femtowns_datapack/`, because the game reads it before plugins start. It needs a new build and a **full restart**, also if you normally [reload with PlugManX](../README.md#updating-with-plugmanx). `/femtowns` says so when the camps didn't load at all, but it can't tell that they changed.

| What | File |
| --- | --- |
| How often (`spacing` and `separation`, in chunks) | `worldgen/structure_set/camps.json` |
| Which biomes | `tags/worldgen/biome/has_structure/camp.json` |
| Which tents and extras | `worldgen/template_pool/camp/` |
| The fire, seats and hitching post | `tools/make_camp.py`, which makes `structure/camp/centre.nbt` |

The tents and log piles are the game's own, from pillager outposts. The data pack only names them, so nothing of Mojang's is copied into this repo.
