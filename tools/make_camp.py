"""Makes the ground plan of a camp: src/main/resources/femtowns_datapack/data/femtowns/structure/camp/centre.nbt

    python tools/make_camp.py

The fire, the seats and the hitching post are ours. The tents and log piles are the game's own (pillager outpost)
pieces: the jigsaw blocks in here only name a pool, and the game puts them in when a camp generates. A Python file, so a
change can be read in git. Saved in 26.3's format, which 26.4 also reads; the other way round doesn't work.
"""
import gzip
import pathlib
import struct

SIZE, HEIGHT, MIDDLE = 19, 6, 9
DATA_VERSION = 5023  # 26.3


def tag(value):
    """(type, bytes) of a value. Lists take their type from the first entry."""
    if isinstance(value, bool):
        return 1, struct.pack(">b", value)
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


blocks = {}


def put(x, y, z, name, nbt=None, **properties):
    blocks[x, y, z] = (name, tuple(sorted(properties.items())), nbt)


# Clear the space above the ground. Nothing at ground level is touched, except the bare earth around the fire.
for x in range(SIZE):
    for z in range(SIZE):
        for y in range(1, HEIGHT):
            put(x, y, z, "air")
for dx in range(-3, 4):
    for dz in range(-3, 4):
        if dx * dx + dz * dz <= 8 or (dx * 5 + dz * 3) % 7 == 0:
            put(MIDDLE + dx, 0, MIDDLE + dz, "coarse_dirt")

# Hay under a campfire makes the tall smoke column.
put(MIDDLE, 0, MIDDLE, "hay_block", axis="y")
put(MIDDLE, 1, MIDDLE, "campfire", facing="north", lit="true", signal_fire="true", waterlogged="false")
for z in (MIDDLE - 3, MIDDLE + 3):
    put(MIDDLE, 1, z, "dark_oak_log", axis="x")
    put(MIDDLE + 1, 1, z, "dark_oak_log", axis="x")

# The hitching post. The plugin puts the horses next to the hay.
for x in range(13, 18):
    put(x, 1, 13, "dark_oak_fence", east=str(x < 17).lower(), west=str(x > 13).lower(), north="false", south="false", waterlogged="false")
put(17, 1, 16, "hay_block", axis="y")


def piece(x, z, pool):
    put(x, 0, z, "jigsaw", {
        "id": "minecraft:jigsaw", "name": "minecraft:feature", "target": "minecraft:feature", "pool": pool,
        "joint": "aligned", "final_state": "minecraft:structure_void",
    }, orientation="up_south")


# So close to the corners that a tent only fits one way, and never over the fire.
piece(0, 1, "femtowns:camp/tents")
piece(18, 1, "femtowns:camp/tents")
piece(0, 17, "femtowns:camp/extras")

palette = []
entries = []
for (x, y, z), (name, properties, nbt) in sorted(blocks.items(), key=lambda entry: (entry[0][1], entry[0][2], entry[0][0])):
    state = (name, properties)
    if state not in palette:
        palette.append(state)
    entry = {"pos": [x, y, z], "state": palette.index(state)}
    if nbt:
        entry["nbt"] = nbt
    entries.append(entry)


def block_state(name, properties):
    state = {"id": f"minecraft:{name}"}
    if properties:
        state["properties"] = dict(properties)
    return state


root = {
    "size": [SIZE, HEIGHT, SIZE],
    "entities": [],
    "blocks": entries,
    "palette": [block_state(*state) for state in palette],
    "DataVersion": DATA_VERSION,
}
target = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/femtowns_datapack/data/femtowns/structure/camp/centre.nbt"
target.parent.mkdir(parents=True, exist_ok=True)
# mtime=0: the same plan always gives the same file.
target.write_bytes(gzip.compress(b"\x0a\x00\x00" + tag(root)[1], mtime=0))
print(f"{target.name}: {len(entries)} blocks, {target.stat().st_size} bytes")
