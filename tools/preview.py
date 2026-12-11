"""Renders isometric previews of the mod's block models into one contact sheet.

Run from the project root with `python tools/preview.py`. For each model under models/block it projects the
three faces an isometric camera can see - up, south and east - and stamps every texel of those faces as a small
parallelogram. So the silhouettes, the proportions and the art are real, while lighting is not: there is no
ambient occlusion, no neighbour culling and no state rotation, and each block is drawn with its default state
and a fixed bus tint. It is a look at the shape before booting the game, not a substitute for booting the game.

Output: build/preview/blocks.png plus a per-block sheet of item icons at build/preview/items.png.
"""

import json
import os

from PIL import Image, ImageDraw

ASSETS = os.path.join("src", "main", "resources", "assets", "logicblock")
OUT = os.path.join("build", "preview")
SCALE = 6
COSINE = 0.866
SINE = 0.5

# Which model axes each visible face spans, how deep the face sits, and how strongly to shade it.
FACES = {
    "up": ((0, 2, 1), 1.00),
    "south": ((0, 1, 2), 0.76),
    "east": ((2, 1, 0), 0.58),
}

# CircuitColors.HEX, the twelve hues the wrench paints with.
PALETTE = [
    (0xC2, 0x00, 0x00), (0xC2, 0x52, 0x00), (0xC2, 0xA5, 0x00), (0x9E, 0xC2, 0x00),
    (0x4B, 0xC2, 0x00), (0x00, 0xC2, 0x18), (0x00, 0xC2, 0x76), (0x00, 0xA5, 0xC2),
    (0x00, 0x52, 0xC2), (0x24, 0x00, 0xC2), (0x7B, 0x00, 0xC2), (0xC2, 0x00, 0x6F),
]

_cache = {}


def project(x, y, z):
    """Isometric projection of a point in model space, y up and 0..16."""
    return ((x - z) * COSINE * SCALE, ((x + z) * SINE - y) * SCALE)


def texture(reference, tint):
    key = (reference, tint)
    if key not in _cache:
        image = Image.open(os.path.join(ASSETS, "textures", reference + ".png")).convert("RGBA")
        if tint is not None:
            tinted = Image.new("RGBA", image.size, (0, 0, 0, 0))
            for x in range(image.width):
                for y in range(image.height):
                    red, green, blue, alpha = image.getpixel((x, y))
                    if alpha == 0:
                        continue
                    tinted.putpixel((x, y), (red * tint[0] // 255, green * tint[1] // 255,
                                             blue * tint[2] // 255, alpha))
            image = tinted
        _cache[key] = image
    return _cache[key]


def resolve(model, reference):
    """Follow a face's texture string through the model's own alias map down to a texture id."""
    if reference.startswith("#"):
        key = reference[1:]
        textures = model.get("textures", {})
        if key in textures:
            return resolve(model, textures[key])
        return key if ":" in key else None
    return reference if ":" in reference else None


def visible_quads(model, path, tint):
    """Every texel that the camera sees, as (depth, four corners, colour)."""
    quads = []
    for element in model.get("elements", []):
        low, high = element["from"], element["to"]
        # Painter order per element: the three visible faces of one box never overlap each other, so only the
        # order between boxes matters, and that is their centre depth.
        element_depth = sum((low[axis] + high[axis]) / 2.0 for axis in range(3))
        faces = element.get("faces", {})
        for name, ((u_axis, v_axis, fixed_axis), shade) in FACES.items():
            entry = faces.get(name)
            if entry is None:
                continue
            reference = resolve(model, entry["texture"])
            if reference is None or not reference.startswith("logicblock:"):
                continue
            image = texture(reference.split(":", 1)[1],
                            PALETTE[tint] if entry.get("tintindex") == 0 else None)
            u0, u1 = low[u_axis], high[u_axis]
            v0, v1 = low[v_axis], high[v_axis]
            # A visible face is always the far side along its axis, which is also the near side to us.
            depth = high[fixed_axis]
            for u in range(int(u0), int(u1)):
                for v in range(int(v0), int(v1)):
                    # Model space has y up; the texture's row 0 is at the top of the face.
                    pixel = image.getpixel((u % image.width, (15 - v) % image.height))
                    points = []
                    # Ring order, not (du, dv) nesting: a crossed quad fills as a bow tie.
                    for du, dv in ((0, 0), (1, 0), (1, 1), (0, 1)):
                        coordinate = [0.0, 0.0, 0.0]
                        coordinate[u_axis] = u + du
                        coordinate[v_axis] = v + dv
                        coordinate[fixed_axis] = depth
                        points.append(project(*coordinate))
                    colour = tuple(max(0, int(channel * shade)) if index < 3 else channel
                                   for index, channel in enumerate(pixel))
                    centroid = [0.0, 0.0, 0.0]
                    centroid[u_axis] = u + 0.5
                    centroid[v_axis] = v + 0.5
                    centroid[fixed_axis] = depth
                    quads.append((element_depth, points, colour))
    return quads


def render_model(sheet, origin, model, tint):
    draw = ImageDraw.Draw(sheet)
    for _, points, colour in sorted(visible_quads(model, None, tint)):
        if colour[3] < 40:
            continue
        # project() already returns screen-down positive, so the origin is added, not subtracted.
        draw.polygon([(origin[0] + x, origin[1] + y) for x, y in points], fill=colour[:3])


def load(name):
    with open(os.path.join(ASSETS, "models", "block", name + ".json"), encoding="utf-8") as handle:
        return json.load(handle)


def blocks_sheet():
    names = sorted(name[:-5] for name in os.listdir(os.path.join(ASSETS, "models", "block"))
                   if name.endswith(".json"))
    columns = 4
    # A 16 cube projects to about 166 wide and 192 tall at this scale, so the cells have to hold that.
    cell = (int(32 * COSINE * SCALE + 26), int(32 * SCALE + 34))
    sheet = Image.new("RGBA", (cell[0] * columns, cell[1] * ((len(names) + columns - 1) // columns)),
                      (26, 26, 30, 255))
    draw = ImageDraw.Draw(sheet)
    for index, name in enumerate(names):
        column = index % columns
        row = index // columns
        origin = (int(column * cell[0] + cell[0] / 2), int(row * cell[1] + cell[1] / 2 + 16))
        try:
            render_model(sheet, origin, load(name), index % len(PALETTE))
        except OSError as error:
            draw.text((column * cell[0] + 8, row * cell[1] + 8), "missing " + str(error)[:22])
        draw.text((column * cell[0] + 10, row * cell[1] + 4), name, fill=(210, 210, 216, 255))
    os.makedirs(OUT, exist_ok=True)
    sheet.save(os.path.join(OUT, "blocks.png"))
    print("wrote", os.path.join(OUT, "blocks.png"), sheet.size, len(names), "models")


def items_sheet():
    folder = os.path.join(ASSETS, "textures", "item")
    icons = [(name, Image.open(os.path.join(folder, name)).convert("RGBA"))
             for name in sorted(os.listdir(folder)) if name.endswith(".png")]
    size = 16 * 5
    columns = 7
    sheet = Image.new("RGBA", (columns * (size + 12), ((len(icons) + columns - 1) // columns) * (size + 26)),
                      (26, 26, 30, 255))
    draw = ImageDraw.Draw(sheet)
    for index, (name, icon) in enumerate(icons):
        column = index % columns
        row = index // columns
        x = column * (size + 12) + 6
        y = row * (size + 26) + 6
        tile = icon.resize((size, size), Image.NEAREST)
        sheet.paste(tile, (x, y), tile)
        draw.text((x, y + size + 4), name[:-4], fill=(210, 210, 216, 255))
    os.makedirs(OUT, exist_ok=True)
    sheet.save(os.path.join(OUT, "items.png"))
    print("wrote", os.path.join(OUT, "items.png"), sheet.size, len(icons), "icons")


if __name__ == "__main__":
    blocks_sheet()
    items_sheet()
