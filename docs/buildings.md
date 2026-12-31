# Buildings

[Back to the README](../README.md) · [Towns](towns.md) · [Architecture](architecture.md) · [Plan](plan.md)

What a town gets when it [grows](towns.md#growing-to-a-homestead). Staff can look at every kind with `/femtowns buildtest`.

## What there is

A Homestead has a house, a smaller house, a well and a farm. A Township adds a smithy, a stable, a market and another house. A Market Town adds a town hall, a guard house and a gate. There are paths from the campfire to every door and through the gate. Each one comes in five looks: plains, taiga, desert, savanna and snowy. A town gets the one that fits the land its campfire is in.

## Looking at them

1. Stand in a camp that nobody owns, on a **test server**. `/femtowns info` shows its number.
2. `/femtowns buildtest <number> <land> [colour]`, for example `/femtowns buildtest 3 taiga red`. It takes one or two minutes.
3. It says `problems=0` when every block is right.

In a town it only checks what's there, and builds nothing.

It isn't undone, and everything that stood on those spots is gone.

## The files

They're in `src/main/resources/buildings/<land>/<building>.nbt`, made by `python tools/make_buildings.py`. That script holds the designs, so change them there and run it again. Rules for a design:

- The front, with the door, faces north. The plugin turns the building so it looks at the camp.
- The bottom layer takes the place of the ground. The door stands on the layer above it.
- Buildings next to the camp are 12 wide and 15 deep, with the door in the seventh column. The ones in the corners are 16 x 16, with the door in the eighth. The gate is 11 wide and only 2 deep, because the houses reach up to it.
- Everything light blue becomes the town's colour.
- Someone who works in a building stands on a fixed spot in it, see `Post.kt`. Keep that free, and the way to it.
- The designs are our own. Look at the game's villages for ideas, but don't copy their files.
