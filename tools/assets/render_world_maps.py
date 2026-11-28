import argparse
import hashlib
import json
import math
import urllib.request
from pathlib import Path

from PIL import Image, ImageDraw, PngImagePlugin


ROOT = Path(__file__).resolve().parents[2]
ASSET_DIR = Path(__file__).resolve().parent
OUTPUT = ROOT / "common/src/main/resources/assets/earthgps/textures/gui"
SIZE = 2048
SCALE = 2
CANVAS = SIZE * SCALE
MAX_LATITUDE = math.degrees(math.atan(math.sinh(math.pi)))
STYLES = {
    "solo_world.png": {
        "ocean": "#98c7ee",
        "land": [(0, "#ddead2"), (25, "#f5ebd6"), (50, "#eaeddf"), (75, "#f3f6f8")],
        "border": (112, 129, 146, 155),
        "grid": (102, 140, 169, 18),
    },
    "solo_world_dark.png": {
        "ocean": "#121d2c",
        "land": [(0, "#202b2f"), (25, "#292c32"), (50, "#242b34"), (75, "#2a323f")],
        "border": (76, 96, 126, 130),
        "grid": (34, 52, 76, 20),
    },
}


def project(longitude, latitude):
    latitude = max(-MAX_LATITUDE, min(MAX_LATITUDE, latitude))
    radians = math.radians(latitude)
    mercator = math.log(math.tan(math.pi / 4 + radians / 2))
    return ((longitude + 180) / 360 * CANVAS, (1 - mercator / math.pi) / 2 * CANVAS)


def color_at(latitude, stops):
    latitude = abs(latitude)
    for index in range(1, len(stops)):
        end_latitude, end_color = stops[index]
        if latitude <= end_latitude:
            start_latitude, start_color = stops[index - 1]
            factor = (latitude - start_latitude) / (end_latitude - start_latitude)
            start = bytes.fromhex(start_color[1:])
            end = bytes.fromhex(end_color[1:])
            return tuple(round(a + (b - a) * factor) for a, b in zip(start, end))
    return tuple(bytes.fromhex(stops[-1][1][1:]))


def geometry_layers(features):
    land = Image.new("L", (CANVAS, CANVAS))
    borders = Image.new("L", (CANVAS, CANVAS))
    land_draw = ImageDraw.Draw(land)
    border_draw = ImageDraw.Draw(borders)
    for feature in features:
        geometry = feature["geometry"]
        polygons = geometry["coordinates"] if geometry["type"] == "MultiPolygon" else [geometry["coordinates"]]
        for polygon in polygons:
            for index, ring in enumerate(polygon):
                points = [project(*point[:2]) for point in ring]
                land_draw.polygon(points, fill=255 if index == 0 else 0)
                border_draw.line(points, fill=255, width=SCALE, joint="curve")
    return land, borders


def render(style, land, borders):
    image = Image.new("RGB", (CANVAS, CANVAS), style["ocean"])
    gradient = Image.new("RGB", (1, CANVAS))
    gradient.putdata([
        color_at(math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * (y + 0.5) / CANVAS)))), style["land"])
        for y in range(CANVAS)
    ])
    image.paste(gradient.resize(image.size), mask=land)
    rgba = image.convert("RGBA")
    border_layer = Image.new("RGBA", image.size, style["border"][:3] + (0,))
    border_layer.putalpha(borders.point(lambda value: round(value * style["border"][3] / 255)))
    rgba = Image.alpha_composite(rgba, border_layer)
    grid = Image.new("RGBA", image.size)
    draw = ImageDraw.Draw(grid)
    for longitude in range(-150, 180, 30):
        x, _ = project(longitude, 0)
        draw.line([(x, 0), (x, CANVAS)], fill=style["grid"], width=1)
    for latitude in range(-60, 90, 30):
        _, y = project(0, latitude)
        draw.line([(0, y), (CANVAS, y)], fill=style["grid"], width=1)
    return Image.alpha_composite(rgba, grid).convert("RGB").resize((SIZE, SIZE), Image.Resampling.LANCZOS)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--download-source", action="store_true")
    args = parser.parse_args()
    source = json.loads((ASSET_DIR / "natural-earth.json").read_text(encoding="utf-8"))
    if args.download_source:
        upstream = urllib.request.urlopen(source["url"]).read()
        if hashlib.sha256(upstream).hexdigest() != source["upstream_sha256"]:
            raise ValueError("Downloaded Natural Earth source checksum does not match the pinned manifest")
        geometry = {"type": "FeatureCollection", "features": [
            {"type": "Feature", "properties": {"iso2": feature["properties"].get(
                "ISO_A2_EH", feature["properties"].get("ISO_A2"))}, "geometry": feature["geometry"]}
            for feature in json.loads(upstream)["features"]
        ]}
        (ASSET_DIR / source["file"]).write_text(
            json.dumps(geometry, separators=(",", ":")) + "\n", encoding="utf-8", newline="\n")
    source_bytes = (ASSET_DIR / source["file"]).read_bytes()
    digest = hashlib.sha256(source_bytes).hexdigest()
    if digest != source["sha256"]:
        raise ValueError("Natural Earth source checksum does not match the pinned manifest")
    features = json.loads(source_bytes)["features"]
    land, borders = geometry_layers(features)
    for name, style in STYLES.items():
        metadata = PngImagePlugin.PngInfo()
        metadata.add_text("Source", source["url"])
        metadata.add_text("Source-SHA256", source["upstream_sha256"])
        metadata.add_text("Geometry-SHA256", digest)
        metadata.add_text("License", source["license"] + "; " + source["terms"])
        metadata.add_text("Projection", "EPSG:3857; latitude clipped at +/-85.0511287798066 degrees")
        metadata.add_text("Generator", "tools/assets/render_world_maps.py")
        render(style, land, borders).save(OUTPUT / name, pnginfo=metadata, optimize=True)
        print(f"{name}: {hashlib.sha256((OUTPUT / name).read_bytes()).hexdigest()}")


if __name__ == "__main__":
    main()
