"""Regenerates the mod's block models under src/main/resources/assets/logicblock/models/block.

Run from the project root with `python tools/models.py`. The point is to get every machine off the flat
`cube_all` cube and onto a chassis: an inset body, corner brackets, and the handful of parts that say what the
block is - sockets on a junction box, slots on a bank, torches on a repeater. Nothing here is directional
except the oscillator, the can and the repeater base, because only the oscillator and the repeater actually
carry a facing property, and a model that pretends otherwise looks wrong from three quarters of the room.

Each model is written with every face spelled out, since Minecraft renders only the faces a element lists.
"""

import collections
import json
import os

ROOT = os.path.join("src", "main", "resources", "assets", "logicblock", "models", "block")

FACES = ("down", "up", "north", "south", "west", "east")


def element(x0, y0, z0, x1, y1, z1, texture, tint=None, cull=None):
    faces = {}
    for face in FACES:
        entry = {"texture": texture}
        if tint is not None:
            entry["tintindex"] = tint
        if cull is not None:
            entry["cullface"] = cull
        faces[face] = entry
    return {"from": [x0, y0, z0], "to": [x1, y1, z1], "faces": faces}


def chassis(body, plate="logicblock:block/plate", inset=2, bracket=3):
    """An inset body with eight corner brackets, which is the frame every machine shares."""
    elements = [element(inset, inset, inset, 16 - inset, 16 - inset, 16 - inset, "#" + body)]
    low = 16 - bracket
    for x in (0, low):
        for y in (0, low):
            for z in (0, low):
                elements.append(element(x, y, z, x + bracket, y + bracket, z + bracket, "#" + plate))
    return elements


def sockets(size=4, depth=1):
    """A socket prism on all six faces, so a junction box shows a port wherever a cable lands."""
    low = (16 - size) // 2
    high = low + size
    middle = 16 - depth
    plate = "logicblock:block/plate"
    return [
        element(low, low, 0, high, high, depth, "#" + plate, cull="north"),
        element(low, low, middle, high, high, 16, "#" + plate, cull="south"),
        element(low, 0, low, high, depth, high, "#" + plate, cull="down"),
        element(low, middle, low, high, 16, high, "#" + plate, cull="up"),
        element(0, low, low, depth, high, high, "#" + plate, cull="west"),
        element(middle, low, low, 16, high, high, "#" + plate, cull="east"),
    ]


def fins(count=4, height=1):
    """Short fins standing on the top face, which is what a rack of slots reads as from above."""
    plate = "logicblock:block/plate"
    step = 12 // count
    out = []
    for index in range(count):
        low = 2 + index * step
        out.append(element(low, 16 - height, 3, low + max(1, step - 1), 16, 13, "#" + plate))
    return out


MODELS = {}

# A junction box is a plate with a socket on every face: the face is the thing the operator configures.
MODELS["cable_box"] = {"elements": chassis("logicblock:block/cable_box", inset=1, bracket=4) + sockets()}

# The packaging table is a table: four legs, an apron and a top slab the editor is drawn on.
MODELS["chip_table"] = {"elements": [
    element(1, 0, 1, 4, 11, 4, "#" + "logicblock:block/plate"),
    element(12, 0, 1, 15, 11, 4, "#logicblock:block/plate"),
    element(1, 0, 12, 4, 11, 15, "#logicblock:block/plate"),
    element(12, 0, 12, 15, 11, 15, "#logicblock:block/plate"),
    element(1, 9, 1, 15, 11, 15, "#logicblock:block/plate"),
    element(0, 11, 0, 16, 16, 16, "#logicblock:block/chip_table"),
]}

MODELS["disk_rack"] = {"elements": chassis("logicblock:block/disk_rack", inset=1) + fins(4, 2)}
MODELS["memory_bank"] = {"elements": chassis("logicblock:block/memory_bank", inset=1) + fins(4, 2)}

# The controllers are boxes with a bus socket on the four sides and a lamp plate over the top.
MODELS["input_controller"] = {"elements": chassis("logicblock:block/input_controller") + sockets(6, 2)}
MODELS["output_controller"] = {"elements": chassis("logicblock:block/output_controller") + sockets(6, 2)}

# A keyboard lies flat: one pixel of plate, one of deck, one of caps, so it reads as something on a desk
# rather than a crate, and its collision shape is the same three pixels.
MODELS["keyboard"] = {"elements": [
    element(1, 0, 1, 15, 1, 15, "#logicblock:block/plate"),
    element(1, 1, 1, 15, 2, 15, "#logicblock:block/keyboard"),
] + [element(2 + column * 4, 2, 3 + row * 3, 5 + column * 4, 3, 5 + row * 3,
             "#logicblock:block/keyboard") for row in range(3) for column in range(3)]}

MODELS["mouse"] = {"elements": [
    element(4, 0, 3, 12, 2, 13, "#logicblock:block/plate"),
    element(4, 2, 3, 12, 8, 13, "#logicblock:block/mouse"),
    element(6, 8, 4, 10, 9, 8, "#logicblock:block/mouse"),
]}

# The oscillator is a can on a base: side, cap and legs are three different textures.
MODELS["oscillator"] = {"elements": [
    element(2, 0, 2, 14, 2, 14, "#logicblock:block/plate"),
    element(3, 2, 3, 13, 13, 13, "#logicblock:block/oscillator"),
    element(4, 13, 4, 12, 16, 12, "#logicblock:block/oscillator_top"),
]}

# A screen is a panel two pixels thick against the north face, which is the side a model looks out of before
# the blockstate turns it: the facing lives in the state now, so the plate and the picture always agree.
MODELS["screen"] = {"elements": [
    element(0, 0, 0, 16, 16, 2, "#logicblock:block/plate", cull="north"),
    element(1, 1, 2, 15, 15, 3, "#logicblock:block/screen"),
]}

# The register is a chip body with a pin rail along two sides and a notch plate on top.
MODELS["shift_register"] = {"elements": chassis("logicblock:block/shift_register") + [
    element(0, 4, 3, 2, 6, 13, "#logicblock:block/plate"),
    element(14, 4, 3, 16, 6, 13, "#logicblock:block/plate"),
    element(4, 14, 4, 12, 15, 12, "#logicblock:block/plate"),
]}

# The repeater is a base slab with two torch sockets and a crystal between them.
MODELS["signal_repeater"] = {"elements": [
    element(1, 0, 1, 15, 3, 15, "#logicblock:block/signal_repeater"),
    element(3, 3, 6, 6, 7, 10, "#logicblock:block/plate"),
    element(10, 3, 6, 13, 7, 10, "#logicblock:block/plate"),
    element(3, 7, 6, 6, 9, 10, "#logicblock:block/signal_repeater_top"),
    element(10, 7, 6, 13, 9, 10, "#logicblock:block/signal_repeater_top"),
    element(7, 3, 7, 9, 6, 9, "#logicblock:block/signal_repeater_top"),
]}

MODELS["terminal"] = {"elements": [
    element(1, 0, 1, 15, 8, 15, "#logicblock:block/plate"),
    element(1, 8, 1, 15, 16, 15, "#logicblock:block/terminal"),
]}


def main():
    os.makedirs(ROOT, exist_ok=True)
    for name, model in MODELS.items():
        bounds = [point for element in model["elements"] for point in (element["from"] + element["to"])]
        if min(bounds) < 0 or max(bounds) > 16:
            raise SystemExit("%s leaves the block: %s" % (name, bounds))
        # A face may only name a texture as "#alias", and the alias has to be declared in the model's own
        # textures map or in a parent's. Writing a full id into a face fails to resolve, and the block draws
        # the missing-texture cube, so the ids the recipes above use are folded into a map here.
        textures = {}
        for element in model["elements"]:
            for face in element["faces"].values():
                reference = face["texture"]
                if not reference.startswith("#logicblock:"):
                    continue
                alias = reference.rsplit("/", 1)[-1]
                textures[alias] = reference[1:]
                face["texture"] = "#" + alias
        if not textures:
            raise SystemExit("%s uses no textures of ours, which cannot be right" % name)
        textures["particle"] = sorted(textures.values())[0]
        # block/block is where the display transforms come from: the 30/225 degree turn that makes an
        # inventory icon read as a solid cube, and the reduced scale that keeps a held model from filling
        # the screen. Without this parent a model renders flat in the inventory and oversized in hand.
        body = collections.OrderedDict([("parent", "minecraft:block/block")])
        body["textures"] = textures
        body["elements"] = model["elements"]
        path = os.path.join(ROOT, name + ".json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump(body, handle, indent=2)
            handle.write("\n")
        print("wrote", path, len(model["elements"]), "elements")


if __name__ == "__main__":
    main()
