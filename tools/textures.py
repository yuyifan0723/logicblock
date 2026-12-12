"""Regenerates the mod's 16x16 art under src/main/resources/assets/logicblock/textures.

Run from the project root with `python tools/textures.py`. Nothing in the game reads this file: it exists so
the pixel art can be retouched as code rather than by nudging individual pixels in an editor.

Two tiles are deliberately not generated here. The logic wrench keeps the art it shipped with, because the
redrawn one read worse in hand, and the goggles item is Create's own picture rather than ours - a compat item
should look like the mod it came from.
"""

import os

from PIL import Image, ImageDraw

ROOT = os.path.join("src", "main", "resources", "assets", "logicblock", "textures")

# One palette for the whole mod, so a machine reads as part of one system rather than thirty leftovers.
STEEL = (122, 130, 141)
STEEL_DARK = (62, 68, 78)
STEEL_LIGHT = (176, 184, 196)
STONE = (138, 143, 152)
STONE_DARK = (90, 95, 104)
EPOXY = (30, 35, 44)
EPOXY_LIGHT = (58, 66, 80)
PCB = (40, 96, 62)
PCB_DARK = (24, 62, 40)
COPPER = (176, 106, 52)
COPPER_LIGHT = (214, 142, 80)
GOLD = (214, 164, 66)
REDSTONE = (164, 22, 30)
REDSTONE_LIGHT = (222, 78, 84)
GLASS = (16, 22, 28)
GLASS_LIGHT = (28, 38, 48)
LCD = (126, 224, 192)
VIOLET = (124, 92, 214)
VIOLET_LIGHT = (178, 156, 240)
AMBER = (230, 178, 92)
CLEAR = (0, 0, 0, 0)


def plate(colors=(30, 30, 30, 255)):
    image = Image.new("RGBA", (16, 16), colors)
    return image, ImageDraw.Draw(image)


def box(draw, x0, y0, x1, y1, color):
    draw.rectangle([x0, y0, x1, y1], fill=color)


def frame(draw, x0, y0, x1, y1, color):
    draw.rectangle([x0, y0, x1, y1], outline=color)


def speckle(draw, color, spots):
    for x, y in spots:
        draw.point((x, y), fill=color)


def bolts(draw, color, at=((2, 2), (13, 2), (2, 13), (13, 13))):
    for x, y in at:
        draw.point((x, y), fill=color)
        draw.point((x + 1, y), fill=color)
        draw.point((x, y + 1), fill=color)
        draw.point((x + 1, y + 1), fill=color)


def wear(image, salt):
    """Panel wear: a few pixels lifted and a few pressed down.

    Flat 16x16 art reads as a sticker under block lighting, and every plate in this pack is meant to be metal
    or stone that has been handled, so each tile gets a deterministic scatter of the two shades.
    """
    draw = ImageDraw.Draw(image)
    pixels = image.load()
    for index in range(18):
        x = (index * 5 + salt * 3 + 2) % 16
        y = (index * 7 + salt * 5 + 1) % 16
        red, green, blue, alpha = pixels[x, y]
        if alpha == 0:
            continue
        if index % 2:
            draw.point((x, y), fill=(max(0, red - 24), max(0, green - 24), max(0, blue - 24), alpha))
        else:
            draw.point((x, y), fill=(min(255, red + 20), min(255, green + 20), min(255, blue + 20), alpha))
    return image


def save(image, folder, name):
    image = wear(image, (sum(ord(character) for character in name)))
    path = os.path.join(ROOT, folder, name + ".png")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    image.save(path)
    print("wrote", path)


# --------------------------------------------------------------------------------------------- blocks


def cable():
    image, draw = plate((34, 39, 46, 255))
    # A sheathed bar with four lanes under it: dark shoulders, a lit jacket seam, and a rib every few
    # pixels so a long run reads as cable rather than as a wall.
    box(draw, 0, 0, 15, 2, (24, 28, 34, 255))
    box(draw, 0, 13, 15, 15, (24, 28, 34, 255))
    box(draw, 0, 3, 15, 12, STEEL_DARK)
    box(draw, 0, 6, 15, 9, STEEL)
    box(draw, 0, 7, 15, 7, STEEL_LIGHT)
    for x in range(0, 16, 4):
        box(draw, x, 3, x, 12, (48, 54, 62, 255))
        draw.point((x + 2, 4), fill=COPPER)
        draw.point((x + 2, 11), fill=COPPER)
    speckle(draw, (154, 164, 176, 255), [(1, 8), (9, 8), (13, 8)])
    return image


def cable_box():
    image, draw = plate(STEEL)
    box(draw, 3, 3, 12, 12, STEEL_DARK)
    frame(draw, 4, 4, 11, 11, STEEL_LIGHT)
    # The port: a ring with a lit centre pin, so a face reads as a socket from across a room.
    frame(draw, 6, 6, 9, 9, COPPER)
    box(draw, 7, 7, 8, 8, GOLD)
    bolts(draw, STEEL_LIGHT)
    speckle(draw, STEEL_DARK, [(0, 7), (15, 8), (7, 0), (8, 15)])
    return image


def chip_table():
    image, draw = plate(STONE)
    # A drafting surface: graph grid, a ruler strip along the top, corner clamps.
    for x in range(0, 16, 4):
        draw.line([(x, 3), (x, 15)], fill=STONE_DARK)
    for y in range(3, 16, 4):
        draw.line([(0, y), (15, y)], fill=STONE_DARK)
    box(draw, 0, 0, 15, 2, (58, 66, 80, 255))
    for x in range(1, 15, 2):
        draw.point((x, 1), fill=GOLD if x % 4 == 1 else STEEL_LIGHT)
    bolts(draw, STEEL_LIGHT, at=((1, 12), (12, 12)))
    speckle(draw, REDSTONE_LIGHT, [(7, 7), (11, 11)])
    return image


def circuit_block():
    image, draw = plate(EPOXY)
    # Epoxy body with a silkscreen dot, a gate hatch under it, and pin rows down both sides.
    for y in range(0, 16, 2):
        draw.point((0, y), fill=STEEL_LIGHT)
        draw.point((15, y), fill=STEEL_LIGHT)
        draw.point((1, y), fill=(110, 118, 128, 255))
        draw.point((14, y), fill=(110, 118, 128, 255))
    frame(draw, 3, 3, 12, 12, EPOXY_LIGHT)
    box(draw, 4, 4, 5, 5, (207, 216, 227, 255))
    for x in range(5, 12):
        draw.point((x, 8), fill=(96, 108, 124, 255))
        draw.point((x, 10), fill=(74, 85, 96, 255))
        draw.point((x + 1, 9), fill=(120, 132, 148, 255))
    speckle(draw, REDSTONE, [(13, 2), (2, 13)])
    speckle(draw, GOLD, [(8, 13), (9, 13)])
    return image


def disk_rack():
    image, draw = plate(STEEL_DARK)
    # Eight drive bays, each with a rail and a state lamp on the left.
    for row in range(8):
        y = 1 + row * 2
        box(draw, 1, y, 14, y, (16, 19, 24, 255))
        box(draw, 4, y, 14, y, (24, 28, 34, 255))
        draw.point((2, y), fill=LCD if row % 3 else AMBER)
    frame(draw, 0, 0, 15, 15, STEEL)
    return image


def glittering_redstone():
    image, draw = plate((30, 22, 24, 255))
    # A crust of dust with a glowing core: three reds, two ambers and the dark crust under it.
    for x in range(0, 16, 2):
        draw.point((x, 1), fill=(52, 34, 36, 255))
        draw.point((x + 1, 14), fill=(52, 34, 36, 255))
    box(draw, 3, 5, 12, 11, (110, 18, 24, 255))
    box(draw, 4, 6, 11, 10, REDSTONE)
    box(draw, 6, 7, 9, 9, REDSTONE_LIGHT)
    speckle(draw, AMBER, [(2, 4), (13, 3), (7, 2), (10, 13), (1, 11), (14, 8)])
    speckle(draw, (255, 238, 190, 255), [(7, 8), (9, 8), (4, 12), (12, 5)])
    return image


def shared_plate():
    """The shared structural skin: a riveted steel plate every chassis bracket and bezel is cut from."""
    image = Image.new("RGBA", (16, 16), (74, 82, 94, 255))
    draw = ImageDraw.Draw(image)
    frame(draw, 0, 0, 15, 15, STEEL_DARK)
    box(draw, 1, 1, 14, 14, (86, 95, 108, 255))
    draw.line([(1, 8), (14, 8)], fill=STEEL_DARK)
    draw.line([(8, 1), (8, 7)], fill=STEEL_DARK)
    bolts(draw, STEEL_LIGHT, at=((1, 1), (12, 1), (1, 12), (12, 12)))
    speckle(draw, STEEL, [(4, 4), (11, 4), (4, 11), (11, 11)])
    return image


def cable_data():
    """The data bus skin. Not a redstone cable, so it is not red: a dark braid with a copper pair."""
    image, draw = plate((20, 26, 34, 255))
    box(draw, 0, 3, 15, 12, (30, 38, 50, 255))
    for x in range(0, 16, 3):
        draw.line([(x, 3), (x + 2, 12)], fill=(44, 58, 74, 255))
    box(draw, 0, 7, 15, 8, (60, 78, 96, 255))
    speckle(draw, COPPER_LIGHT, [(1, 5), (5, 10), (9, 4), (13, 9)])
    speckle(draw, LCD, [(3, 8), (11, 8)])
    return image


def controller(arrow_in):
    image, draw = plate(PCB)
    frame(draw, 1, 1, 14, 14, PCB_DARK)
    # The socket the bus plugs into, plus the trace that says which way data moves.
    frame(draw, 2, 5, 7, 10, (16, 40, 26, 255))
    speckle(draw, GOLD, [(3, 6), (3, 9), (6, 6), (6, 9)])
    if arrow_in:
        line = [(9, 4), (9, 5), (10, 6), (10, 7), (11, 8), (11, 9), (10, 10), (10, 11), (9, 12)]
    else:
        line = [(11, 4), (11, 5), (10, 6), (10, 7), (9, 8), (9, 9), (10, 10), (10, 11), (11, 12)]
    for x, y in line:
        draw.point((x, y), fill=(207, 216, 227, 255))
    draw.point((13, 8), fill=LCD if arrow_in else AMBER)
    return image


def keyboard():
    image, draw = plate((28, 32, 38, 255))
    # A key field: three rows of four caps, a wider bar at the bottom, keys lighter than the plate.
    for row in range(3):
        for column in range(4):
            x = 1 + column * 4
            y = 1 + row * 4
            box(draw, x, y, x + 2, y + 2, STEEL)
            draw.point((x, y), fill=STEEL_LIGHT)
    box(draw, 1, 13, 14, 14, STEEL)
    draw.point((7, 13), fill=STEEL_LIGHT)
    return image


def memory_bank():
    image, draw = plate(STEEL_DARK)
    # Four vertical DIMM slots with gold contacts, and a bus strip along the bottom.
    for slot in range(4):
        x = 1 + slot * 4
        box(draw, x, 1, x + 2, 11, (16, 19, 24, 255))
        frame(draw, x, 1, x + 2, 11, STEEL)
        draw.point((x + 1, 10), fill=GOLD)
    box(draw, 0, 13, 15, 14, PCB)
    speckle(draw, GOLD, [(1, 14), (5, 14), (9, 14), (13, 14)])
    return image


def mouse():
    image, draw = plate((28, 32, 38, 255))
    # A small body with the two buttons split down the middle and a wheel between them.
    box(draw, 4, 2, 11, 13, STEEL_DARK)
    box(draw, 5, 3, 10, 12, STEEL)
    draw.line([(8, 3), (8, 7)], fill=(28, 32, 38, 255))
    box(draw, 7, 4, 8, 6, LCD)
    speckle(draw, STEEL_LIGHT, [(5, 3), (10, 3), (5, 12), (10, 12)])
    return image


def oscillator_side():
    image, draw = plate((44, 50, 60, 255))
    # A metal can: body bands, a bright seam and two mounting lugs.
    box(draw, 1, 4, 14, 12, STEEL)
    box(draw, 1, 6, 14, 7, STEEL_DARK)
    box(draw, 1, 10, 14, 10, STEEL_LIGHT)
    box(draw, 0, 12, 3, 14, COPPER)
    box(draw, 12, 12, 15, 14, COPPER)
    speckle(draw, VIOLET_LIGHT, [(4, 5), (11, 5)])
    return image


def oscillator_top():
    image, draw = plate(STEEL_DARK)
    frame(draw, 3, 3, 12, 12, STEEL)
    box(draw, 5, 5, 10, 10, (44, 50, 60, 255))
    speckle(draw, VIOLET, [(7, 7), (8, 8)])
    bolts(draw, COPPER_LIGHT, at=((1, 1), (13, 1), (1, 13), (13, 13)))
    return image


def repeater_base():
    image, draw = plate(STONE)
    frame(draw, 1, 1, 14, 14, STONE_DARK)
    box(draw, 2, 7, 13, 8, STONE_DARK)
    speckle(draw, STEEL_LIGHT, [(3, 4), (12, 11)])
    return image


def repeater_top():
    image, draw = plate(STONE)
    # Two torch sockets and the crystal between them, which is the shape a player reads as a repeater.
    for x in (4, 11):
        frame(draw, x - 1, 6, x + 1, 8, STONE_DARK)
        box(draw, x, 7, x, 7, REDSTONE)
    box(draw, 7, 7, 8, 8, VIOLET_LIGHT)
    speckle(draw, REDSTONE_LIGHT, [(4, 7), (11, 7)])
    return image


def screen():
    image, draw = plate((28, 32, 38, 255))
    # A bezel around a dark field, with faint scanlines so a wall of them reads as one display.
    frame(draw, 0, 0, 15, 15, STEEL_DARK)
    box(draw, 2, 2, 13, 13, GLASS)
    for y in range(3, 13, 2):
        draw.line([(2, y), (13, y)], fill=GLASS_LIGHT)
    speckle(draw, LCD, [(3, 3), (12, 12)])
    bolts(draw, STEEL, at=((0, 0), (14, 0), (0, 14), (14, 14)))
    return image


def shift_register():
    image, draw = plate(EPOXY)
    # DIP package: pin columns down both sides, a notch at one end and a silkscreen stripe.
    for x in range(1, 15, 2):
        draw.point((x, 1), fill=STEEL_LIGHT)
        draw.point((x, 14), fill=STEEL_LIGHT)
    box(draw, 2, 4, 13, 11, EPOXY_LIGHT)
    frame(draw, 2, 4, 13, 11, EPOXY)
    draw.pieslice([3, 3, 7, 7], 90, 270, fill=EPOXY)
    speckle(draw, (207, 216, 227, 255), [(9, 7), (10, 7), (11, 7)])
    return image


def terminal():
    image, draw = plate((44, 50, 60, 255))
    # A CRT half over a keyboard half: text lines in the glass, keys on the deck.
    box(draw, 1, 1, 14, 9, GLASS)
    frame(draw, 1, 1, 14, 9, STEEL_DARK)
    for y in (3, 5, 7):
        draw.line([(3, y), (3 + (10 - y), y)], fill=LCD)
    box(draw, 1, 11, 14, 14, STEEL_DARK)
    for x in range(2, 15, 2):
        draw.point((x, 12), fill=STEEL)
        draw.point((x, 13), fill=STEEL)
    return image


# --------------------------------------------------------------------------------------------- items


def item():
    image = Image.new("RGBA", (16, 16), CLEAR)
    return image, ImageDraw.Draw(image)


def ceramic_capacitor():
    image, draw = item()
    # A ceramic bodied capacitor: a rounded block with two copper leads and a dark band.
    box(draw, 4, 3, 11, 12, (196, 154, 116, 255))
    frame(draw, 4, 3, 11, 12, (146, 110, 80, 255))
    box(draw, 4, 6, 11, 8, (110, 82, 60, 255))
    box(draw, 2, 13, 5, 14, COPPER)
    box(draw, 10, 13, 13, 14, COPPER)
    speckle(draw, (232, 200, 168, 255), [(5, 4), (6, 4), (5, 5)])
    return image


def crystal_blank():
    image, draw = item()
    # A tuning fork blank: the quartz sits inside a U of metal with two legs under it, which is the shape a
    # real crystal blank has and the reason the item is called a blank rather than a shard.
    draw.polygon([(6, 3), (9, 1), (10, 4), (10, 9), (5, 10), (5, 5)], fill=(96, 70, 176, 255),
                 outline=VIOLET)
    speckle(draw, VIOLET_LIGHT, [(7, 4), (8, 5), (7, 7), (8, 8)])
    speckle(draw, (232, 224, 255, 255), [(6, 3), (7, 3)])
    # the U: two arms and a bridge, drawn as metal with a darker inner edge
    box(draw, 3, 2, 5, 12, (150, 158, 170, 255))
    box(draw, 10, 2, 12, 12, (150, 158, 170, 255))
    box(draw, 3, 12, 12, 14, (150, 158, 170, 255))
    frame(draw, 3, 2, 12, 14, STEEL_DARK)
    box(draw, 4, 3, 4, 11, STEEL_LIGHT)
    box(draw, 11, 3, 11, 11, STEEL_LIGHT)
    # two legs under the bridge, which is how it sits in the holder
    box(draw, 4, 14, 5, 15, COPPER)
    box(draw, 10, 14, 11, 15, COPPER)
    return image


def flash_cell():
    image, draw = item()
    box(draw, 2, 4, 13, 11, EPOXY)
    frame(draw, 2, 4, 13, 11, EPOXY_LIGHT)
    for x in range(3, 13, 2):
        draw.point((x, 3), fill=GOLD)
        draw.point((x, 12), fill=GOLD)
    speckle(draw, (207, 216, 227, 255), [(4, 7), (5, 7), (6, 7)])
    return image


def glass_cutter():
    image, draw = item()
    # A diamond tip on a steel shaft in a wooden handle.
    draw.line([(3, 13), (10, 6)], fill=(126, 92, 52, 255))
    draw.line([(4, 13), (11, 6)], fill=(158, 118, 70, 255))
    box(draw, 10, 4, 12, 6, STEEL)
    draw.polygon([(12, 2), (15, 4), (12, 6), (11, 4)], fill=(196, 226, 240, 255))
    speckle(draw, (240, 250, 255, 255), [(13, 3), (12, 4)])
    return image


def liquid_crystal_bottle():
    image, draw = item()
    box(draw, 6, 1, 9, 3, (120, 140, 150, 255))
    box(draw, 4, 4, 11, 14, (70, 90, 100, 255))
    frame(draw, 4, 4, 11, 14, (120, 140, 150, 255))
    box(draw, 5, 7, 10, 13, AMBER)
    speckle(draw, (255, 226, 160, 255), [(6, 8), (9, 11)])
    return image


def logic_circuit():
    image, draw = item()
    box(draw, 2, 2, 13, 13, PCB)
    frame(draw, 2, 2, 13, 13, PCB_DARK)
    draw.line([(4, 4), (4, 11), (11, 11)], fill=GOLD)
    draw.line([(7, 4), (7, 8), (11, 8)], fill=GOLD)
    box(draw, 9, 5, 12, 7, EPOXY)
    speckle(draw, LCD, [(5, 12), (12, 4)])
    return image


def memory_die():
    image, draw = item()
    box(draw, 3, 3, 12, 12, EPOXY)
    frame(draw, 3, 3, 12, 12, EPOXY_LIGHT)
    for x in range(4, 12):
        draw.point((x, 2), fill=GOLD)
        draw.point((x, 13), fill=GOLD)
    for y in (5, 7, 9):
        draw.line([(5, y), (10, y)], fill=(74, 85, 96, 255))
    return image


def memory_stick():
    image, draw = item()
    box(draw, 1, 4, 14, 11, PCB)
    frame(draw, 1, 4, 14, 11, PCB_DARK)
    box(draw, 1, 12, 14, 12, GOLD)
    draw.point((7, 12), fill=PCB_DARK)
    for x in (3, 7, 11):
        box(draw, x, 6, x + 2, 9, EPOXY)
    speckle(draw, STEEL_LIGHT, [(2, 5), (13, 5)])
    return image


def microscope():
    image, draw = item()
    # A brass tube with an eyepiece and a lens bell, drawn diagonally.
    draw.line([(4, 12), (11, 4)], fill=(150, 120, 70, 255), width=3)
    draw.line([(5, 12), (12, 4)], fill=(196, 164, 104, 255), width=2)
    box(draw, 2, 11, 5, 14, STEEL_DARK)
    draw.ellipse([10, 1, 15, 5], outline=GOLD)
    box(draw, 12, 2, 13, 3, (196, 226, 240, 255))
    return image


def microscope_goggles():
    image, draw = item()
    # A leather band with two amber lenses.
    box(draw, 1, 6, 14, 9, (86, 62, 44, 255))
    draw.ellipse([1, 4, 7, 11], outline=(150, 120, 70, 255))
    draw.ellipse([9, 4, 15, 11], outline=(150, 120, 70, 255))
    box(draw, 2, 6, 5, 9, AMBER)
    box(draw, 10, 6, 13, 9, AMBER)
    speckle(draw, (255, 236, 190, 255), [(3, 7), (11, 7)])
    return image


def solid_state_disk():
    image, draw = item()
    box(draw, 2, 3, 13, 12, STEEL_DARK)
    frame(draw, 2, 3, 13, 12, STEEL)
    box(draw, 4, 5, 11, 8, (207, 216, 227, 255))
    speckle(draw, STEEL_DARK, [(5, 6), (7, 6), (9, 7)])
    box(draw, 12, 9, 13, 11, GOLD)
    return image


def storage_unit():
    image, draw = item()
    # Three stacked cells with a gold strap, which is what the recipe consumes.
    for row in range(3):
        y = 3 + row * 4
        box(draw, 3, y, 12, y + 3, EPOXY)
        frame(draw, 3, y, 12, y + 3, EPOXY_LIGHT)
        draw.point((5, y + 1), fill=GOLD)
        draw.point((10, y + 1), fill=LCD)
    return image


# --------------------------------------------------------------------------------- armor layer


def armor_layer():
    """The head half of a 64x32 humanoid armour sheet.

    A helmet is drawn from the first 32x16 block of layer_1, laid out as top, bottom, then right, front,
    left and back across the second row. Filling anything outside that leaves the chest bare, which is what
    made the worn microscope look like a smudge: the old sheet painted a rectangle into the body region.
    """
    image = Image.new("RGBA", (64, 32), CLEAR)
    draw = ImageDraw.Draw(image)
    leather = (62, 52, 42, 255)
    rim = (150, 120, 70, 255)
    lens = (230, 178, 92, 255)

    def plate(x0, y0, x1, y1):
        box(draw, x0, y0, x1, y1, leather)
        frame(draw, x0, y0, x1, y1, rim)

    # head: top and bottom on the first row, then the four sides on the second
    plate(8, 0, 15, 7)
    plate(16, 0, 23, 7)
    plate(0, 8, 7, 15)
    plate(16, 8, 23, 15)
    plate(24, 8, 31, 15)
    # the face: a strap across the brow and two brass rings where the lenses sit
    front = (8, 8, 15, 15)
    plate(*front)
    box(draw, 8, 9, 15, 10, rim)
    draw.ellipse([9, 11, 11, 14], outline=rim)
    draw.ellipse([12, 11, 14, 14], outline=rim)
    box(draw, 9, 12, 10, 13, lens)
    box(draw, 12, 12, 13, 13, lens)
    # the back of the head carries the strap buckle, so the profile is not a plain box
    box(draw, 26, 10, 29, 12, rim)
    return image


def armor_layer_2():
    """Legs sheet: nothing is worn below the head, so this stays empty rather than smearing leather."""
    return Image.new("RGBA", (64, 32), CLEAR)


BLOCKS = {
    "plate": shared_plate,
    "cable_data": cable_data,
    "cable": cable,
    "cable_box": cable_box,
    "chip_table": chip_table,
    "circuit_block": circuit_block,
    "disk_rack": disk_rack,
    "glittering_redstone": glittering_redstone,
    "input_controller": lambda: controller(True),
    "output_controller": lambda: controller(False),
    "keyboard": keyboard,
    "memory_bank": memory_bank,
    "mouse": mouse,
    "oscillator": oscillator_side,
    "oscillator_top": oscillator_top,
    "signal_repeater": repeater_base,
    "signal_repeater_top": repeater_top,
    "screen": screen,
    "shift_register": shift_register,
    "terminal": terminal,
}

ITEMS = {
    "ceramic_capacitor": ceramic_capacitor,
    "crystal_blank": crystal_blank,
    "flash_cell": flash_cell,
    "glass_cutter": glass_cutter,
    "liquid_crystal_bottle": liquid_crystal_bottle,
    "logic_circuit": logic_circuit,
    "memory_die": memory_die,
    "memory_stick": memory_stick,
    "microscope": microscope,
    "microscope_goggles": microscope_goggles,
    "solid_state_disk": solid_state_disk,
    "storage_unit": storage_unit,
}


def main():
    for name, build in BLOCKS.items():
        save(build().convert("RGBA"), "block", name)
    for name, build in ITEMS.items():
        save(build().convert("RGBA"), "item", name)
    # The worn model reads these, under textures/models/armor rather than textures/block.
    save(armor_layer().convert("RGBA"), os.path.join("models", "armor"), "microscope_layer_1")
    save(armor_layer_2().convert("RGBA"), os.path.join("models", "armor"), "microscope_layer_2")


if __name__ == "__main__":
    main()
