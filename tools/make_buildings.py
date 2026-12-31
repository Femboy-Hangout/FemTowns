"""Designs the buildings of a town. Our own, with the game's village houses as the example.

    python tools/make_buildings.py [folder]

Makes src/main/resources/buildings/<land>/<building>.nbt, one for every kind of land with camps. With a folder it also writes
a .json of each one there, to draw it with. Everything light blue is in the town's own colour once it's placed.

Rules for every building:
- It fits its plot, with everything that sticks out: 12 wide and 15 deep for a side plot, 16 x 16 for a corner.
- The front is at z = 0 and faces north, towards the camp.
- Layer 0 takes the place of the ground. The door stands on layer 1.
- Everything up to a Township stays low, like the game's own houses. High roofs are for the Market Town.
- Materials have a name for what they're for, so the same house also works in a taiga or a desert.
"""
import gzip
import json
import pathlib
import struct
import sys

DATA_VERSION = 5023  # 26.3, which 26.4 also reads
TARGET = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/buildings"

PLAINS = {
    "base": "cobblestone", "log": "oak_log", "wall": "calcite", "gable": "oak_planks", "floor": "oak_planks", "wood": "oak",
    "roof": "spruce", "edge": "dark_oak", "chimney": "bricks", "chimney_steps": "brick_stairs", "leaves": "oak_leaves",
}
TAIGA = {
    **PLAINS, "base": "mossy_cobblestone", "log": "spruce_log", "gable": "spruce_planks", "floor": "spruce_planks", "wood": "spruce",
    "roof": "dark_oak", "edge": "spruce", "chimney": "stone_bricks", "chimney_steps": "stone_brick_stairs", "leaves": "spruce_leaves",
    "flowers": ["fern", "poppy", "lily_of_the_valley", "fern", "blue_orchid", "oxeye_daisy"],
}
DESERT = {
    **PLAINS, "base": "cut_sandstone", "log": "stripped_jungle_log", "wall": "smooth_sandstone", "gable": "smooth_sandstone",
    "floor": "jungle_planks", "wood": "jungle", "stone": "cut_sandstone", "roof": "jungle", "edge": "acacia", "chimney": "red_sandstone",
    "chimney_steps": "red_sandstone_stairs", "leaves": "acacia_leaves", "ground": "sand", "paving": "cut_red_sandstone", "path": "packed_mud",
    "flowers": ["orange_tulip", "dead_bush", "dandelion", "red_tulip", "dead_bush", "allium"],
}
SAVANNA = {
    **PLAINS, "log": "acacia_log", "wall": "white_terracotta", "gable": "acacia_planks", "floor": "acacia_planks", "wood": "acacia",
    "roof": "acacia", "chimney": "mud_bricks", "chimney_steps": "mud_brick_stairs", "leaves": "acacia_leaves",
    "flowers": ["orange_tulip", "dandelion", "red_tulip", "oxeye_daisy", "orange_tulip", "poppy"],
}
# Water in the open freezes here, so the ditch on the farm gets a cover.
SNOWY = {
    **TAIGA, "base": "stone_bricks", "log": "stripped_spruce_log", "edge": "pale_oak", "freezes": True,
    "flowers": ["white_tulip", "blue_orchid", "lily_of_the_valley", "cornflower", "white_tulip", "azure_bluet"],
}
LOOKS = {"plains": PLAINS, "taiga": TAIGA, "desert": DESERT, "savanna": SAVANNA, "snowy": SNOWY}
FLOWERS = ["poppy", "cornflower", "oxeye_daisy", "dandelion", "azure_bluet", "pink_tulip"]
CROPS = ["wheat", "carrots", "potatoes", "beetroots"]
SIDES = {"north": (0, -1), "south": (0, 1), "west": (-1, 0), "east": (1, 0)}


class Building:
    def __init__(self, width, depth, look, colour):
        self.width, self.depth, self.look, self.colour, self.blocks = width, depth, look, colour, {}

    def put(self, x, y, z, name, **properties):
        if name in FLOWERS:
            name = self.look.get("flowers", FLOWERS)[FLOWERS.index(name)]
            # Only dead bushes grow in sand.
            if self.blocks[x, y - 1, z][0] == "sand":
                name = "dead_bush"
        elif name == "grass_block" and "ground" in self.look:
            name, properties = self.look["ground"], {}
        elif name == "dirt_path":
            name = self.look.get("path", name)
        assert 0 <= x < self.width and 0 <= z < self.depth and y >= 0, f"{name} at {x} {y} {z} sticks out of the plot"
        self.blocks[x, y, z] = (name, {key: str(value).lower() for key, value in properties.items()})

    def fill(self, xs, ys, zs, name, **properties):
        for x in xs:
            for y in ys:
                for z in zs:
                    self.put(x, y, z, name, **properties)

    def stairs(self, x, y, z, wood, facing, half="bottom"):
        self.put(x, y, z, f"{wood}_stairs", facing=facing, half=half, shape="straight", waterlogged=False)

    def shutter(self, x, y, z, facing, wood):
        """An open trapdoor, flat against the block behind it. Looks out to [facing]."""
        self.put(x, y, z, f"{wood}_trapdoor", facing=facing, half="bottom", open=True, powered=False, waterlogged=False)

    def lantern(self, x, y, z, hanging):
        self.put(x, y, z, "lantern", hanging=hanging, waterlogged=False)

    def connect(self):
        """Fences and window panes only join up by themselves when a player places them."""
        for (x, y, z), (name, properties) in list(self.blocks.items()):
            if not name.endswith(("_fence", "glass_pane")):
                continue
            for side, (dx, dz) in SIDES.items():
                other = self.blocks.get((x + dx, y, z + dz), ("air", {}))[0]
                solid = other.endswith(("_planks", "_log", "calcite", "terracotta", "sandstone", "cobblestone", "bricks"))
                properties[side] = str(other == name or solid or (other.endswith("_fence_gate") and name.endswith("_fence"))).lower()
            properties["waterlogged"] = "false"

    def check(self):
        def at(x, y, z):
            return self.blocks.get((x, y, z), ("air", {}))
        for (x, y, z), (name, properties) in self.blocks.items():
            if name in self.look.get("flowers", FLOWERS):
                assert at(x, y - 1, z)[0] in ("grass_block", "dirt", *(["sand"] if name == "dead_bush" else [])), f"no soil under {name} at {x} {y} {z}"
            if name in CROPS:
                assert at(x, y - 1, z)[0] == "farmland", f"no farmland under {name} at {x} {y} {z}"
            if name == "water":
                around = ([at(x, y - 1, z)] if y else []) + [at(x + dx, y, z + dz) for dx, dz in SIDES.values()]
                assert all(other[0] != "air" for other in around), f"water runs away at {x} {y} {z}"
            if name == "lantern":
                assert at(x, y + (1 if properties["hanging"] == "true" else -1), z)[0] != "air", f"loose lantern at {x} {y} {z}"
            if name.endswith("_door"):
                assert at(x, y + (1 if properties["half"] == "lower" else -1), z)[0] == name, "half a door"
            if name.endswith("_bed"):
                step = 1 if properties["part"] == "foot" else -1
                dx, dz = SIDES[properties["facing"]]
                assert at(x + dx * step, y, z + dz * step)[0] == name, "half a bed"

    def check_walk(self, steps):
        """Somebody can walk from the garden to the beds."""
        for x, z in steps:
            for y in (1, 2):
                name = self.blocks.get((x, y, z), ("air",))[0]
                assert name == "air" or name.endswith("_carpet"), f"{name} is in the way at {x} {y} {z}"


def house(look, colour):
    """A cottage with its garden. The walls are x 2..10 and z 5..13, the ridge runs away from the camp at x 6."""
    b = Building(12, 15, look, colour)
    wood, roof, edge = look["wood"], look["roof"], look["edge"]
    # Garden and path.
    b.fill(range(12), [0], range(15), "grass_block", snowy=False)
    b.fill([6], [0], range(0, 5), "dirt_path")
    for x, z in ((5, 1), (7, 2)):
        b.put(x, 0, z, "dirt_path")
    b.fill([*range(1, 6), *range(7, 12)], [1], [0], f"{wood}_fence")
    for x in (1, 11):
        b.fill([x], [1], [1, 2], f"{wood}_fence")
    for x in (5, 7):
        b.lantern(x, 2, 0, hanging=False)
    for i, (x, z) in enumerate(((2, 1), (3, 2), (4, 1), (8, 1), (9, 1), (10, 2), (2, 2), (9, 2))):
        b.put(x, 1, z, FLOWERS[i % 6])
    b.put(10, 1, 1, look["leaves"], distance=1, persistent=True, waterlogged=False)

    # Floor, stone base, walls between log corners.
    b.fill(range(2, 11), [0], range(5, 14), look["base"])
    b.fill(range(3, 10), [0], range(6, 13), look["floor"])
    for x in range(2, 11):
        for z in range(5, 14):
            if x in (2, 10) or z in (5, 13):
                corner = x in (2, 10) and z in (5, 13)
                b.put(x, 1, z, look["base"])
                for y in (2, 3, 4):
                    if corner:
                        b.put(x, y, z, look["log"], axis="y")
                    elif y == 4:
                        b.put(x, y, z, look["log"], axis="z" if x in (2, 10) else "x")
                    else:
                        b.put(x, y, z, look["wall"])
    # The roof is steep at the sides and nearly flat on top, so the house stays low.
    top = {1: 4, 2: 5, 3: 6, 4: 7, 5: 7, 6: 7}
    for z in (5, 13):
        for x in range(3, 10):
            b.fill([x], range(5, top[min(x, 12 - x)]), [z], look["gable"])
    for z in range(4, 15):
        end = z in (4, 14)
        tiles = edge if end else roof
        for i in (1, 2, 3):
            for x, inner, facing, back in ((i, i + 1, "east", "west"), (12 - i, 11 - i, "west", "east")):
                b.stairs(x, top[i], z, tiles, facing)
                if end:
                    b.stairs(inner, top[i], z, edge, back, half="top")
        for x in (4, 8):
            b.put(x, 7, z, f"{tiles}_slab", type="bottom", waterlogged=False)
        for x in (5, 6, 7):
            b.put(x, 7, z, f"{edge if x == 6 else tiles}_slab", type="double", waterlogged=False)

    # Door, with a small porch.
    for y, half in ((1, "lower"), (2, "upper")):
        b.put(6, y, 5, f"{roof}_door", facing="south", half=half, hinge="left", open=False, powered=False)
    for x in (5, 7):
        b.fill([x], [1, 2, 3], [3], f"{wood}_fence")
    b.fill([5, 6, 7], [4], [3, 4], f"{edge}_slab", type="bottom", waterlogged=False)
    b.lantern(6, 3, 3, hanging=True)

    # Windows with shutters and flower boxes.
    for x in (3, 4, 8, 9):
        b.fill([x], [2, 3], [5], "glass_pane")
        b.put(x, 1, 4, "dirt")
        b.put(x, 2, 4, FLOWERS[x % 6])
        b.shutter(x, 1, 3, "north", roof)
    for x in (2, 10):
        b.shutter(x, 1, 4, "west" if x == 2 else "east", roof)
    for x in (5, 7):
        for y in (2, 3):
            b.shutter(x, y, 4, "north", roof)
    for z in (8, 9, 10):
        b.fill([10], [2, 3], [z], "glass_pane")
    for z in (7, 11):
        for y in (2, 3):
            b.shutter(11, y, z, "east", roof)
    for z in (8, 9, 10):
        b.put(11, 1, z, "dirt")
        b.put(11, 2, z, FLOWERS[(z + 1) % 6])
    b.shutter(11, 1, 7, "north", roof)
    b.shutter(11, 1, 11, "south", roof)
    b.fill([5, 7], [2, 3], [13], "glass_pane")
    for x in (4, 6, 8):
        for y in (2, 3):
            b.shutter(x, y, 14, "south", roof)
    for x in (3, 5, 7, 9):
        b.put(x, 1, 14, FLOWERS[x % 6])
    for x in (4, 8):
        b.put(x, 1, 14, look["leaves"], distance=1, persistent=True, waterlogged=False)
    # The attic window, between two banners in the town's colour.
    b.put(6, 6, 5, "glass_pane")
    b.put(6, 6, 13, "glass_pane")
    for x in (5, 7):
        b.put(x, 6, 4, f"{colour}_wall_banner", facing="north")

    # Chimney. The campfire is only there for its smoke.
    b.fill([1], range(0, 3), [8, 9, 10], look["chimney"])
    b.fill([1], range(3, 8), [9], look["chimney"])
    for z, facing in ((8, "south"), (10, "north")):
        b.put(1, 3, z, look["chimney_steps"], facing=facing, half="bottom", shape="straight", waterlogged=False)
    b.put(1, 8, 9, "campfire", facing="north", lit=True, signal_fire=False, waterlogged=False)
    for side, (dx, dz) in SIDES.items():
        b.shutter(1 + dx, 8, 9 + dz, side, roof)

    # Inside.
    b.put(2, 1, 9, "furnace", facing="east", lit=False)
    for x in (3, 9):
        for z, part in ((11, "foot"), (12, "head")):
            b.put(x, 1, z, f"{colour}_bed", facing="south", part=part, occupied=False)
    b.fill([5, 6, 7], [1], [8, 9, 10], f"{colour}_carpet")
    b.put(9, 1, 6, f"{wood}_fence")
    b.put(9, 2, 6, f"{wood}_pressure_plate", powered=False)
    b.stairs(8, 1, 6, wood, "west")
    b.fill(range(3, 10), [5], [9], look["log"], axis="x")
    b.lantern(6, 4, 9, hanging=True)
    b.connect()
    b.check()
    b.check_walk([(6, z) for z in (*range(0, 5), *range(6, 11))] + [(x, 10) for x in range(4, 9)])
    return b


def small_house(look, colour):
    """Smaller, lower and turned: the walls are x 3..9 and z 6..12, and the ridge runs along the front at z 9."""
    b = Building(12, 15, look, colour)
    wood, roof, edge = look["wood"], look["roof"], look["edge"]
    # A path, a vegetable patch, a bench and some bushes.
    b.fill(range(12), [0], range(15), "grass_block", snowy=False)
    b.fill([6], [0], range(0, 6), "dirt_path")
    b.put(5, 0, 2, "dirt_path")
    b.fill([8, 9, 10], [0], [1, 2], "farmland", moisture=7)
    b.fill([8, 9, 10], [1], [1], "carrots", age=7)
    b.fill([8, 9, 10], [1], [2], "potatoes", age=7)
    b.fill(range(7, 12), [1], [0], f"{wood}_fence")
    b.fill([11], [1], [1, 2, 3], f"{wood}_fence")
    b.lantern(7, 2, 0, hanging=False)
    b.stairs(2, 1, 2, roof, "west")
    b.stairs(2, 1, 3, roof, "west")
    for x, z in ((1, 1), (1, 4), (4, 0), (2, 13), (9, 14)):
        b.put(x, 1, z, look["leaves"], distance=1, persistent=True, waterlogged=False)
    for i, (x, z) in enumerate(((2, 0), (3, 1), (5, 1), (1, 7), (3, 13), (8, 13), (10, 13))):
        b.put(x, 1, z, FLOWERS[i % 6])

    b.fill(range(3, 10), [0], range(6, 13), look["base"])
    b.fill(range(4, 9), [0], range(7, 12), look["floor"])
    for x in range(3, 10):
        for z in range(6, 13):
            if x in (3, 9) or z in (6, 12):
                b.put(x, 1, z, look["base"])
                if x in (3, 9) and z in (6, 12):
                    b.fill([x], [2, 3], [z], look["log"], axis="y")
                else:
                    b.put(x, 2, z, look["wall"])
                    b.put(x, 3, z, look["log"], axis="z" if x in (3, 9) else "x")

    top = {5: 3, 6: 4, 7: 5, 8: 6, 9: 6}
    for x in (3, 9):
        for z in range(7, 12):
            b.fill([x], range(4, top[min(z, 18 - z)]), [z], look["gable"])
    for x in range(2, 11):
        end = x in (2, 10)
        tiles = edge if end else roof
        for i in (5, 6, 7):
            for z, inner, facing, back in ((i, i + 1, "south", "north"), (18 - i, 17 - i, "north", "south")):
                b.stairs(x, top[i], z, tiles, facing)
                if end:
                    b.stairs(x, top[i], inner, edge, back, half="top")
        for z in (8, 10):
            b.put(x, 6, z, f"{tiles}_slab", type="bottom", waterlogged=False)
        b.put(x, 6, 9, f"{edge}_slab", type="double", waterlogged=False)

    for y, half in ((1, "lower"), (2, "upper")):
        b.put(6, y, 6, f"{roof}_door", facing="south", half=half, hinge="left", open=False, powered=False)
    for x in (4, 8):
        b.put(x, 2, 6, "glass_pane")
        b.put(x, 1, 5, "dirt")
        b.put(x, 2, 5, FLOWERS[x // 4])
        b.shutter(x, 1, 4, "north", roof)
        b.shutter(x - 1, 1, 5, "west", roof)
        b.shutter(x + 1, 1, 5, "east", roof)
    for z in (8, 10):
        b.put(3, 2, z, "glass_pane")
    b.put(6, 2, 12, "glass_pane")
    for x in (5, 7):
        b.shutter(x, 2, 13, "south", roof)
    b.put(2, 5, 9, f"{colour}_wall_banner", facing="west")

    b.fill([10], [0, 1], [8, 9, 10], look["chimney"])
    b.fill([10], range(2, 7), [9], look["chimney"])
    b.put(10, 7, 9, "campfire", facing="north", lit=True, signal_fire=False, waterlogged=False)
    for side, (dx, dz) in SIDES.items():
        b.shutter(10 + dx, 7, 9 + dz, side, roof)

    b.put(9, 1, 9, "furnace", facing="west", lit=False)
    for z, part in ((10, "foot"), (11, "head")):
        b.put(4, 1, z, f"{colour}_bed", facing="south", part=part, occupied=False)
    b.fill([5, 6, 7], [1], [8, 9], f"{colour}_carpet")
    b.put(8, 1, 11, f"{wood}_fence")
    b.put(8, 2, 11, f"{wood}_pressure_plate", powered=False)
    b.stairs(7, 1, 11, wood, "west")
    b.fill([6], [4], range(7, 12), look["log"], axis="z")
    b.lantern(6, 3, 9, hanging=True)
    b.connect()
    b.check()
    b.check_walk([(6, z) for z in (*range(0, 6), *range(7, 11))] + [(5, 10)])
    return b


def well(look, colour):
    """A little square: the well in the middle under its own roof, with benches and flowers around it."""
    b = Building(12, 15, look, colour)
    wood, roof, edge = look["wood"], look["roof"], look["edge"]
    b.fill(range(12), [0], range(15), "grass_block", snowy=False)
    b.fill([5, 6, 7], [0], [0, 1], "dirt_path")
    # Paving, with the corners cut off and some gravel in it.
    for x in range(1, 12):
        for z in range(2, 13):
            if abs(x - 6) + abs(z - 7) <= 7:
                b.put(x, 0, z, "gravel" if (x * 5 + z * 3) % 7 == 0 else look.get("paving", look["base"]))
    # The well is 5 x 5 with 3 x 3 water.
    b.fill(range(4, 9), [1], range(5, 10), look["base"])
    b.fill([5, 6, 7], [1], [6, 7, 8], "water", level=0)
    for x in (4, 8):
        for z in (5, 9):
            b.fill([x], [2, 3], [z], f"{wood}_fence")
        b.fill([x], [4], range(5, 10), look["log"], axis="z")
    for z in (5, 9):
        b.fill([5, 6, 7], [4], [z], look["log"], axis="x")
    for z in range(4, 11):
        tiles = edge if z in (4, 10) else roof
        b.stairs(3, 4, z, tiles, "east")
        b.stairs(9, 4, z, tiles, "west")
        b.fill([4, 8], [5], [z], f"{tiles}_slab", type="bottom", waterlogged=False)
        b.fill([5, 7], [5], [z], f"{tiles}_slab", type="double", waterlogged=False)
        b.put(6, 5, z, f"{tiles}_planks")
        b.put(6, 6, z, f"{edge}_slab", type="bottom", waterlogged=False)
    b.lantern(6, 4, 7, hanging=True)
    b.put(6, 4, 4, f"{colour}_wall_banner", facing="north")
    # Lamp posts at the entrance, benches at the sides, flowers in the corners.
    for x in (3, 9):
        b.fill([x], [1, 2], [1], f"{wood}_fence")
        b.lantern(x, 3, 1, hanging=False)
    for x, facing in ((1, "west"), (11, "east")):
        b.fill([x], [0], [6, 7, 8], look["base"])
        for z in (6, 7, 8):
            b.stairs(x, 1, z, roof, facing)
    for x, z in ((1, 3), (11, 3), (1, 12), (11, 12)):
        b.put(x, 0, z, "grass_block", snowy=False)
        b.put(x, 1, z, look["leaves"], distance=1, persistent=True, waterlogged=False)
    for i, (x, z) in enumerate(((1, 2), (2, 2), (10, 2), (11, 2), (1, 13), (2, 13), (3, 13), (5, 13), (7, 13), (9, 13), (10, 13), (11, 13))):
        b.put(x, 0, z, "grass_block", snowy=False)
        b.put(x, 1, z, FLOWERS[i % 6])
    b.connect()
    b.check()
    b.check_walk([(6, z) for z in range(0, 5)])
    return b


def farm(look, colour):
    """A fenced field with four crops, a scarecrow, and a small shelter for the hay."""
    b = Building(12, 15, look, colour)
    wood, roof, edge = look["wood"], look["roof"], look["edge"]
    b.fill(range(12), [0], range(15), "grass_block", snowy=False)
    for x in range(12):
        for z in range(15):
            if x in (0, 11) or z in (0, 14):
                b.put(x, 1, z, f"{wood}_fence")
    for x, z in ((0, 0), (5, 0), (7, 0), (11, 0), (0, 14), (11, 14)):
        b.put(x, 1, z, look["log"], axis="y")
        b.lantern(x, 2, z, hanging=False)
    b.put(6, 1, 0, f"{wood}_fence_gate", facing="south", open=False, in_wall=False, powered=False)
    b.put(6, 0, 0, "dirt_path")
    b.fill(range(1, 11), [0], [1, 2], "dirt_path")
    # Water down the middle reaches every bed.
    b.fill([6], [0], range(4, 12), "water", level=0)
    if look.get("freezes"):
        b.fill([6], [1], range(4, 12), f"{roof}_trapdoor", facing="north", half="bottom", open=False, powered=False, waterlogged=False)
    for x in (*range(1, 6), *range(7, 11)):
        for z in range(3, 12):
            crop = CROPS[(0 if x < 6 else 2) + (z > 7)]
            b.put(x, 0, z, "farmland", moisture=7)
            b.put(x, 1, z, crop, age=3 if crop == "beetroots" else 7)
    # The scarecrow wears the town's colour.
    b.put(3, 0, 7, "dirt")
    b.put(3, 1, 7, f"{wood}_fence")
    b.put(3, 2, 7, f"{colour}_wool")
    b.put(3, 3, 7, "carved_pumpkin", facing="north")
    for x, facing in ((2, "west"), (4, "east")):
        b.put(x, 2, 7, "lever", face="wall", facing=facing, powered=False)
    # The shelter.
    for x in (7, 10):
        for z in (12, 13):
            b.fill([x], [1, 2], [z], f"{wood}_fence")
    for x in range(6, 12):
        b.put(x, 3, 14, f"{edge}_slab", type="bottom", waterlogged=False)
        for z in (12, 13):
            b.put(x, 3, z, f"{edge if x in (6, 11) else roof}_slab", type="bottom", waterlogged=False)
    b.fill([8, 9], [1], [13], "hay_block", axis="x")
    b.put(9, 2, 13, "hay_block", axis="z")
    b.fill([1, 2], [1], [13], "hay_block", axis="z")
    b.put(1, 2, 13, "hay_block", axis="x")
    b.put(4, 1, 13, "composter", level=0)
    b.put(3, 1, 13, "poppy")
    b.connect()
    b.check()
    b.check_walk([(6, z) for z in (1, 2)] + [(x, 1) for x in range(1, 11)])
    return b


def low_roof(b, xs, front, gables, top):
    """A roof like the small house's: 9 deep from z [front], its ridge along the front. [top] is the height of its eaves."""
    roof, edge = b.look["roof"], b.look["edge"]
    heights = {i: top + i for i in range(4)}
    for x in gables:
        for i in range(1, 8):
            b.fill([x], range(top + 1, top + min(i, 8 - i, 3)), [front + i], b.look["gable"])
    for x in xs:
        end = x in (xs[0], xs[-1])
        tiles = edge if end else roof
        for i in range(3):
            for z, inner, facing, back in ((i, i + 1, "south", "north"), (8 - i, 7 - i, "north", "south")):
                b.stairs(x, heights[i], front + z, tiles, facing)
                if end:
                    b.stairs(x, heights[i], front + inner, edge, back, half="top")
        for z in (3, 5):
            b.put(x, heights[3], front + z, f"{tiles}_slab", type="bottom", waterlogged=False)
        b.put(x, heights[3], front + 4, f"{edge}_slab", type="double", waterlogged=False)


def smithy(look, colour):
    """A forge that's open at the front, so you see the smith from the path. The walls are x 2..10 and z 6..12."""
    b = Building(12, 15, look, colour)
    wood, roof = look["wood"], look["roof"]
    paving = look.get("paving", look["base"])
    b.fill(range(12), [0], range(15), "grass_block", snowy=False)
    b.fill([6], [0], range(0, 4), "dirt_path")
    b.fill(range(3, 10), [0], [4, 5], paving)
    b.fill([5, 7], [0], [3], paving)
    for i, (x, z) in enumerate(((1, 1), (3, 0), (4, 2), (8, 1), (10, 0), (11, 3), (3, 13), (6, 13), (9, 13))):
        b.put(x, 1, z, FLOWERS[i % 6])
    for x, z in ((0, 4), (11, 13), (0, 13), (10, 2)):
        b.put(x, 1, z, look["leaves"], distance=1, persistent=True, waterlogged=False)
    for x in (4, 8):
        b.put(x, 1, 0, f"{wood}_fence")
        b.lantern(x, 2, 0, hanging=False)
    # Wood for the fire.
    for x, y in ((0, 1), (1, 1), (0, 2)):
        b.put(x, y, 6, look["log"], axis="z")
        b.put(x, y, 7, look["log"], axis="z")

    b.fill(range(2, 11), [0], range(6, 13), look["base"])
    b.fill(range(3, 10), [0], range(7, 12), paving)
    for x in range(2, 11):
        for z in range(6, 13):
            if x in (2, 10) or z == 12:
                b.put(x, 1, z, look["base"])
                b.fill([x], [2, 3], [z], look["wall"])
    for x in (2, 10):
        for z in (6, 12):
            b.fill([x], [1, 2, 3], [z], look["log"], axis="y")
        b.fill([x], [4], range(6, 13), look["log"], axis="z")
    for x in (4, 8):
        b.fill([x], [1, 2, 3], [6], look["log"], axis="y")
    b.fill(range(3, 10), [4], [6, 12], look["log"], axis="x")
    # Low walls next to the entrance.
    b.fill([3, 9], [1], [6], look["base"])
    low_roof(b, range(1, 12), 5, (2, 10), 4)
    b.fill([6], [4], range(7, 12), look["log"], axis="z")
    b.lantern(6, 3, 10, hanging=True)
    for x in (4, 8):
        b.put(x, 3, 5, f"{colour}_wall_banner", facing="north")

    # Windows.
    for x in (4, 8):
        b.put(x, 2, 12, "glass_pane")
        for side in (-1, 1):
            b.shutter(x + side, 2, 13, "south", roof)
    b.fill([10], [2], [8, 9, 10], "glass_pane")

    # The forge, with a big chimney.
    b.fill([1], range(0, 3), [8, 9, 10], look["chimney"])
    b.fill([1], range(3, 9), [9], look["chimney"])
    for z, facing in ((8, "south"), (10, "north")):
        b.put(1, 3, z, look["chimney_steps"], facing=facing, half="bottom", shape="straight", waterlogged=False)
    b.put(1, 9, 9, "campfire", facing="north", lit=True, signal_fire=False, waterlogged=False)
    for side, (dx, dz) in SIDES.items():
        b.shutter(1 + dx, 9, 9 + dz, side, roof)
    b.fill([2], [1, 2, 3], [8, 10], look["chimney"])
    b.put(2, 1, 9, "blast_furnace", facing="east", lit=True)
    b.put(2, 2, 9, "furnace", facing="east", lit=True)
    # What the smith works with. They stand at 6, 9.
    b.put(5, 1, 8, "anvil", facing="east")
    b.put(8, 1, 8, "smithing_table")
    b.put(9, 1, 11, "water_cauldron", level=3)
    b.put(8, 1, 11, "grindstone", face="floor", facing="north")
    b.put(3, 1, 11, "cobblestone")
    b.put(4, 1, 11, f"{wood}_slab", type="top", waterlogged=False)
    b.connect()
    b.check()
    b.check_walk([(6, z) for z in range(0, 10)])
    return b


def stable(look, colour):
    """Three stalls at the back of an open barn. The walls are x 1..10 and z 6..12."""
    b = Building(12, 15, look, colour)
    wood = look["wood"]
    b.fill(range(12), [0], range(15), "grass_block", snowy=False)
    b.fill([6], [0], range(0, 6), "dirt_path")
    for x, z in ((5, 2), (7, 4), (5, 5), (7, 5)):
        b.put(x, 0, z, "dirt_path")
    # A paddock fence, a trough and some hay outside.
    b.fill([*range(0, 5), *range(8, 12)], [1], [0], f"{wood}_fence")
    for x in (0, 11):
        b.fill([x], [1], range(1, 5), f"{wood}_fence")
    for x in (4, 8):
        b.lantern(x, 2, 0, hanging=False)
    b.fill([9, 10], [1], [3], "water_cauldron", level=3)
    b.fill([1, 2], [1], [3], "hay_block", axis="x")
    b.put(1, 2, 3, "hay_block", axis="z")
    b.put(1, 1, 4, "hay_block", axis="z")
    for i, (x, z) in enumerate(((2, 1), (3, 2), (9, 1), (10, 2), (2, 13), (5, 13), (8, 13))):
        b.put(x, 1, z, FLOWERS[i % 6])

    b.fill(range(1, 11), [0], range(6, 13), look["base"])
    b.fill(range(2, 10), [0], [7, 8, 9], look["floor"])
    b.fill([2, 3, 5, 6, 8, 9], [0], [10, 11], "packed_mud")
    for x in range(1, 11):
        for z in range(6, 13):
            if x in (1, 10) or z == 12:
                b.put(x, 1, z, look["base"])
                b.fill([x], [2, 3], [z], look["gable"])
    for x in (1, 10):
        for z in (6, 12):
            b.fill([x], [1, 2, 3], [z], look["log"], axis="y")
        b.fill([x], [4], range(6, 13), look["log"], axis="z")
    for x in (4, 7):
        b.fill([x], [1, 2, 3], [12], look["log"], axis="y")
    b.fill([4, 8], [1, 2, 3], [6], look["log"], axis="y")
    b.fill(range(2, 10), [4], [6, 12], look["log"], axis="x")
    low_roof(b, range(0, 12), 5, (1, 10), 4)

    # The stalls, each with its own gate.
    for x in (4, 7):
        b.fill([x], [1], [9, 10, 11], f"{wood}_fence")
        b.fill([x], [2, 3], [9], f"{wood}_fence")
        b.fill([x], [4], range(7, 12), look["log"], axis="z")
    for x in (2, 5, 8):
        b.put(x, 1, 9, f"{wood}_fence_gate", facing="south", open=False, in_wall=False, powered=False)
        b.put(x + 1, 1, 9, f"{wood}_fence")
        b.put(x, 2, 12, "glass_pane")
    b.put(9, 1, 7, "hay_block", axis="y")
    b.put(2, 1, 7, "hay_block", axis="y")
    for x in (4, 7):
        b.lantern(x, 3, 8, hanging=True)
    for x in (4, 8):
        b.put(x, 3, 5, f"{colour}_wall_banner", facing="north")
    b.connect()
    b.check()
    b.check_walk([(6, z) for z in range(0, 9)] + [(x, 8) for x in range(2, 10)])
    return b


def market(look, colour):
    """A paved square with five stalls under striped roofs, and a lamp in the middle."""
    b = Building(12, 15, look, colour)
    wood, roof = look["wood"], look["roof"]
    b.fill(range(12), [0], range(15), "grass_block", snowy=False)
    for x in range(1, 12):
        for z in range(2, 14):
            if (x, z) not in ((1, 2), (11, 2), (1, 13), (11, 13)):
                b.put(x, 0, z, "gravel" if (x * 5 + z * 3) % 7 == 0 else look.get("paving", look["base"]))
    b.fill([5, 6, 7], [0], [0, 1], "dirt_path")
    goods = ["melon", "pumpkin", "hay_block", "melon", "pumpkin"]

    def stall(xs, zs, counter, number):
        """[counter] is the row of blocks people stand in front of."""
        for x in (xs[0], xs[-1]):
            for z in (zs[0], zs[-1]):
                b.fill([x], [1, 2, 3], [z], f"{wood}_fence")
        for x, z in counter:
            b.put(x, 1, z, f"{wood}_slab", type="top", waterlogged=False)
        for x in xs:
            for z in zs:
                b.put(x, 4, z, f"{colour}_wool" if (z if len(zs) > 2 else x) % 2 else "white_wool")
        x, z = (xs[1], zs[1]) if len(zs) > 2 else (xs[1], zs[-1])
        b.lantern(x, 3, z, hanging=True)
        b.put(x, 1, z, goods[number], **({"axis": "y"} if goods[number] == "hay_block" else {}))

    for i, z in enumerate((3, 8)):
        stall([1, 2, 3], [z, z + 1, z + 2], [(3, z + 1)], i * 2)
        stall([9, 10, 11], [z, z + 1, z + 2], [(9, z + 1)], i * 2 + 1)
    stall([5, 6, 7], [12, 13], [(6, 12)], 4)
    b.put(6, 1, 7, look["base"])
    b.put(6, 2, 7, f"{wood}_fence")
    b.lantern(6, 3, 7, hanging=False)
    for x in (3, 9):
        b.fill([x], [1, 2], [1], f"{wood}_fence")
        b.lantern(x, 3, 1, hanging=False)
    for i, (x, z) in enumerate(((1, 1), (2, 1), (10, 1), (11, 1), (1, 14), (2, 14), (3, 14), (9, 14), (10, 14), (11, 14))):
        b.put(x, 1, z, FLOWERS[i % 6])
    for x, z in ((1, 2), (11, 2), (1, 13), (11, 13)):
        b.put(x, 1, z, look["leaves"], distance=1, persistent=True, waterlogged=False)
    b.connect()
    b.check()
    b.check_walk([(6, z) for z in range(0, 7)] + [(5, z) for z in range(6, 12)] + [(7, z) for z in range(6, 12)] + [(x, 6) for x in range(4, 9)])
    return b


def town_hall(look, colour):
    """The biggest building: one high hall with a steep roof and a bell tower on it. The walls are x 2..12 and z 4..13."""
    b = Building(16, 16, look, colour)
    wood, roof, edge = look["wood"], look["roof"], look["edge"]
    paving = look.get("paving", look["base"])
    b.fill(range(16), [0], range(16), "grass_block", snowy=False)
    b.fill([6, 7, 8], [0], range(0, 4), paving)
    for x in (3, 11):
        b.fill([x], [1, 2], [0], f"{wood}_fence")
        b.lantern(x, 3, 0, hanging=False)
    for i, (x, z) in enumerate(((1, 1), (2, 2), (4, 1), (5, 2), (9, 2), (10, 1), (12, 2), (13, 1), (15, 4), (15, 9), (0, 6), (0, 11))):
        b.put(x, 1, z, FLOWERS[i % 6])
    for x, z in ((0, 2), (14, 2), (15, 6), (15, 12), (0, 9), (0, 14), (14, 15)):
        b.put(x, 1, z, look["leaves"], distance=1, persistent=True, waterlogged=False)

    b.fill(range(2, 13), [0], range(4, 14), look["base"])
    b.fill(range(3, 12), [0], range(5, 13), look["floor"])
    for x in range(2, 13):
        for z in range(4, 14):
            if x not in (2, 12) and z not in (4, 13):
                continue
            post = (x in (2, 5, 9, 12) and z in (4, 13)) or (x in (2, 12) and z in (4, 7, 10, 13))
            b.put(x, 1, z, look["log"] if post else look["base"], **({"axis": "y"} if post else {}))
            for y in (2, 3, 4):
                b.put(x, y, z, look["log"] if post else look["wall"], **({"axis": "y"} if post else {}))
            b.put(x, 5, z, look["log"], axis="z" if x in (2, 12) else "x")
    # Gables and roof. The ridge runs away from the front at x 7.
    top = {i: 4 + i for i in range(1, 7)}
    for z in (4, 13):
        for x in range(3, 12):
            b.fill([x], range(6, top[min(x, 14 - x, 6)]), [z], look["gable"])
    for z in range(3, 15):
        end = z in (3, 14)
        tiles = edge if end else roof
        for i in range(1, 7):
            for x, inner, facing, back in ((i, i + 1, "east", "west"), (14 - i, 13 - i, "west", "east")):
                b.stairs(x, top[i], z, tiles, facing)
                if end and i < 6:
                    b.stairs(inner, top[i], z, edge, back, half="top")
        b.put(7, 10, z, f"{edge}_planks")
        b.put(7, 11, z, f"{edge}_slab", type="bottom", waterlogged=False)
    # The bell tower.
    b.fill(range(6, 9), [10, 11], range(5, 8), look["gable"])
    for x in (6, 8):
        for z in (5, 7):
            b.fill([x], [12, 13], [z], f"{wood}_fence")
    b.fill(range(5, 10), [14], range(4, 9), f"{edge}_slab", type="bottom", waterlogged=False)
    b.fill(range(6, 9), [14], range(5, 8), f"{roof}_planks")
    b.fill(range(6, 9), [15], range(5, 8), f"{roof}_slab", type="bottom", waterlogged=False)
    b.put(7, 15, 6, f"{roof}_planks")
    b.put(7, 16, 6, f"{edge}_fence")
    b.put(7, 13, 6, "bell", attachment="ceiling", facing="north", powered=False)

    # Door and porch.
    for y, half in ((1, "lower"), (2, "upper")):
        b.put(7, y, 4, f"{roof}_door", facing="south", half=half, hinge="left", open=False, powered=False)
    for x in (5, 9):
        b.fill([x], [1, 2, 3], [2], f"{wood}_fence")
    b.fill(range(5, 10), [4], [2], f"{edge}_slab", type="bottom", waterlogged=False)
    b.fill(range(5, 10), [4], [3], f"{edge}_slab", type="bottom", waterlogged=False)
    b.lantern(7, 3, 2, hanging=True)
    # Windows.
    for x in (3, 4, 10, 11):
        for z in (4, 13):
            b.fill([x], [2, 3], [z], "glass_pane")
    b.fill([6, 7, 8], [2, 3], [13], "glass_pane")
    for x in (2, 12):
        for z in (5, 6, 8, 9, 11, 12):
            b.fill([x], [2, 3], [z], "glass_pane")
    b.fill([7], [7, 8], [4], "glass_pane")
    b.fill([7], [7, 8], [13], "glass_pane")
    for x in (6, 8):
        b.put(x, 8, 3, f"{colour}_wall_banner", facing="north")

    # Inside: a long table, a lectern at the end and banners along the walls.
    b.fill([7], [1], range(5, 11), f"{colour}_carpet")
    b.put(7, 1, 11, "lectern", facing="north", has_book=False, powered=False)
    for x in (4, 10):
        b.fill([x], [1], [7, 8, 9], f"{wood}_slab", type="top", waterlogged=False)
        for z in (7, 8, 9):
            b.stairs(x + (1 if x == 4 else -1), 1, z, wood, "east" if x == 4 else "west")
    for x in (3, 11):
        b.put(x, 1, 12, "bookshelf")
        b.put(x, 2, 12, "bookshelf")
    b.fill([5, 9], [1, 2], [12], "bookshelf")
    for z in (6, 10):
        b.fill(range(3, 12), [5], [z], look["log"], axis="x")
        for x in (5, 9):
            b.lantern(x, 4, z, hanging=True)
    b.connect()
    b.check()
    b.check_walk([(7, z) for z in (0, 1, 2, 3, *range(5, 11))] + [(x, 5) for x in range(3, 12)])
    return b


def guard_house(look, colour):
    """A stone watchtower you can climb, with a place to train in front of it. The tower is x 4..10 and z 7..13."""
    b = Building(16, 16, look, colour)
    wood, roof = look["wood"], look["roof"]
    stone = look.get("stone", "stone_bricks")
    b.fill(range(16), [0], range(16), "grass_block", snowy=False)
    b.fill([6, 7, 8], [0], range(0, 7), "dirt_path")
    b.fill([*range(0, 6), *range(9, 16)], [1], [0], f"{wood}_fence")
    for x in (0, 15):
        b.fill([x], [1], range(1, 16), f"{wood}_fence")
    b.fill(range(1, 15), [1], [15], f"{wood}_fence")
    for x in (5, 9):
        b.lantern(x, 2, 0, hanging=False)
    # Straw dolls, and something to shoot at.
    for x, z in ((2, 3), (4, 3)):
        b.put(x, 1, z, f"{wood}_fence")
        b.put(x, 2, z, "hay_block", axis="y")
        b.put(x, 3, z, "carved_pumpkin", facing="north")
    b.fill([11, 12, 13], [1], [5], "hay_block", axis="x")
    b.put(11, 2, 5, "hay_block", axis="x")
    b.put(13, 2, 5, "hay_block", axis="x")
    b.put(12, 2, 5, "target", power=0)
    b.put(2, 1, 6, "grindstone", face="floor", facing="north")
    for i, (x, z) in enumerate(((1, 9), (2, 12), (12, 9), (13, 11), (12, 13), (3, 14))):
        b.put(x, 1, z, FLOWERS[i % 6])
    for x, z in ((1, 14), (14, 14), (14, 8)):
        b.put(x, 1, z, look["leaves"], distance=1, persistent=True, waterlogged=False)

    b.fill(range(4, 11), [0], range(7, 14), look["base"])
    for x in range(4, 11):
        for z in range(7, 14):
            if x in (4, 10) or z in (7, 13):
                corner = x in (4, 10) and z in (7, 13)
                for y in range(1, 10):
                    b.put(x, y, z, look["log"] if corner else (look["base"] if y < 3 else stone), **({"axis": "y"} if corner else {}))
    # The floors, with a hole for the ladder at the back.
    b.fill(range(5, 10), [5], range(8, 13), look["floor"])
    b.fill(range(3, 12), [10], range(6, 15), look["floor"])
    for y in range(1, 11):
        b.put(9, y, 12, "ladder", facing="north", waterlogged=False)
    # The top sticks out, with gaps to look through.
    for x in range(3, 12):
        for z in range(6, 15):
            if x in (3, 11) or z in (6, 14):
                b.put(x, 11, z, stone)
                if (x + z) % 2:
                    b.put(x, 12, z, stone)
    for x in (4, 10):
        for z in (7, 13):
            b.fill([x], [11, 12, 13], [z], f"{wood}_fence")
    b.fill(range(3, 12), [14], range(6, 15), f"{roof}_slab", type="bottom", waterlogged=False)
    b.fill(range(5, 10), [14], range(8, 13), f"{roof}_planks")
    b.fill(range(5, 10), [15], range(8, 13), f"{roof}_slab", type="bottom", waterlogged=False)
    b.put(7, 15, 10, f"{roof}_planks")
    b.put(7, 16, 10, f"{look['edge']}_fence")
    b.lantern(7, 13, 10, hanging=True)

    for y, half in ((1, "lower"), (2, "upper")):
        b.put(7, y, 7, f"{roof}_door", facing="south", half=half, hinge="left", open=False, powered=False)
    for x in (5, 9):
        b.put(x, 4, 6, f"{colour}_wall_banner", facing="north")
    for y in (3, 7):
        b.fill([4, 10], [y], [10], "glass_pane")
    b.fill([7], [7, 8], [7], "glass_pane")
    b.fill([7], [7], [13], "glass_pane")
    # Two beds upstairs, a table and a map corner below.
    for x in (5, 7):
        for z, part in ((9, "foot"), (8, "head")):
            b.put(x, 6, z, f"{colour}_bed", facing="north", part=part, occupied=False)
    b.lantern(7, 4, 10, hanging=True)
    b.lantern(7, 9, 10, hanging=True)
    b.put(5, 1, 12, "cartography_table")
    b.put(6, 1, 12, "fletching_table")
    b.put(5, 1, 8, "smithing_table")
    b.connect()
    b.check()
    b.check_walk([(7, z) for z in (*range(0, 7), *range(8, 12))] + [(8, 11), (9, 11)])
    return b


def gate(look, colour):
    """Two small towers with a bridge between them, only two blocks deep: that's all the room there is at the edge."""
    b = Building(11, 2, look, colour)
    wood, roof, edge = look["wood"], look["roof"], look["edge"]
    stone = look.get("stone", "stone_bricks")
    b.fill(range(11), [0], [0, 1], look["base"])
    b.fill([4, 5, 6], [0], [0, 1], look.get("paving", "gravel"))
    for x in (0, 10):
        b.fill([x], [1], [0, 1], look["base"])
        b.lantern(x, 2, 0, hanging=False)
    for left in (1, 7):
        for x in range(left, left + 3):
            for z in (0, 1):
                for y in range(1, 8):
                    b.put(x, y, z, look["base"] if y < 3 else stone)
                b.put(x, 8, z, f"{roof}_planks")
                b.put(x, 9, z, f"{edge if x != left + 1 else roof}_slab", type="bottom" if x != left + 1 else "double", waterlogged=False)
            b.put(x, 10, 0, f"{edge}_slab", type="bottom", waterlogged=False) if x == left + 1 else None
            b.put(x, 10, 1, f"{edge}_slab", type="bottom", waterlogged=False) if x == left + 1 else None
        # A window, and a banner on each side.
        for z in (0, 1):
            b.put(left + 1, 7, z, "glass_pane")
        del b.blocks[left + 1, 6, 0], b.blocks[left + 1, 5, 0], b.blocks[left + 1, 4, 1], b.blocks[left + 1, 3, 1]
        b.put(left + 1, 6, 0, f"{colour}_wall_banner", facing="north")
        b.put(left + 1, 4, 1, f"{colour}_wall_banner", facing="south")
    b.fill([4, 5, 6], [4], [0, 1], look["log"], axis="x")
    b.fill([4, 5, 6], [5], [0, 1], f"{wood}_fence")
    b.lantern(5, 3, 0, hanging=True)
    b.connect()
    b.check()
    b.check_walk([(x, z) for x in (4, 5, 6) for z in (0, 1)])
    return b


def tag(value):
    """The same as in make_camp.py: (type, bytes) of a value."""
    if isinstance(value, int):
        return 3, struct.pack(">i", value)
    if isinstance(value, str):
        text = value.encode()
        return 8, struct.pack(">H", len(text)) + text
    if isinstance(value, list):
        parts = [tag(entry) for entry in value]
        return 9, struct.pack(">bi", parts[0][0] if parts else 0, len(parts)) + b"".join(part for _, part in parts)
    out = b""
    for name, entry in value.items():
        kind, part = tag(entry)
        out += struct.pack(">bH", kind, len(name)) + name.encode() + part
    return 10, out + b"\0"


def save(building, path):
    palette, blocks = [], []
    for (x, y, z), (name, properties) in sorted(building.blocks.items(), key=lambda entry: (entry[0][1], entry[0][2], entry[0][0])):
        state = {"id": f"minecraft:{name}"} | ({"properties": dict(sorted(properties.items()))} if properties else {})
        if state not in palette:
            palette.append(state)
        blocks.append({"pos": [x, y, z], "state": palette.index(state)})
    height = max(y for _, y, _ in building.blocks) + 1
    root = {"size": [building.width, height, building.depth], "entities": [], "blocks": blocks, "palette": palette, "DataVersion": DATA_VERSION}
    path.parent.mkdir(parents=True, exist_ok=True)
    # mtime=0: the same design always gives the same file.
    path.write_bytes(gzip.compress(b"\x0a\x00\x00" + tag(root)[1], mtime=0))


if __name__ == "__main__":
    for look, materials in LOOKS.items():
        for building in (house, small_house, well, farm, smithy, stable, market, town_hall, guard_house, gate):
            made = building(materials, "light_blue")
            save(made, TARGET / look / f"{building.__name__}.nbt")
            if len(sys.argv) > 1:
                with open(f"{sys.argv[1]}/{look}-{building.__name__}.json", "w") as file:
                    json.dump([[*place, *block] for place, block in made.blocks.items()], file)
            if look == "plains":
                print(building.__name__, len(made.blocks), "blocks,", max(y for _, y, _ in made.blocks), "above the ground")
