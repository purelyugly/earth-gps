import hashlib
import io
import json
import math
import pathlib
import sys
import urllib.request
import zipfile

UPSTREAM_RELEASE = "2026f"
UPSTREAM_URL = (
    f"https://github.com/evansiroky/timezone-boundary-builder/releases/download/"
    f"{UPSTREAM_RELEASE}/timezones-now.geojson.zip"
)
# Ramer-Douglas-Peucker epsilon in 0.01-degree units (5 = 0.05 deg, ~5.5 km max deviation)
RDP_EPSILON = 5.0
MIN_RING_AREA = 8.0  # in 0.01-deg^2 units; skip degenerate rings

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT_PATH = REPO_ROOT / "common" / "src" / "main" / "resources" / "assets" / "earthgps" / "timezone_polygons.json"
MANIFEST_PATH = REPO_ROOT / "tools" / "assets" / "timezone-boundaries.json"


def _perp_dist_sq(p, a, b):
    dx = b[0] - a[0]
    dy = b[1] - a[1]
    if dx == 0 and dy == 0:
        return (p[0] - a[0]) ** 2 + (p[1] - a[1]) ** 2
    t = ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / (dx * dx + dy * dy)
    t = max(0.0, min(1.0, t))
    cx = a[0] + t * dx - p[0]
    cy = a[1] + t * dy - p[1]
    return cx * cx + cy * cy


def rdp_simplify(pts, eps):
    if len(pts) <= 3:
        return pts
    eps_sq = eps * eps
    keep = [False] * len(pts)
    keep[0] = True
    keep[-1] = True
    stack = [(0, len(pts) - 1)]
    while stack:
        lo, hi = stack.pop()
        if hi - lo <= 1:
            continue
        a = pts[lo]
        b = pts[hi]
        max_d = -1.0
        max_i = -1
        for i in range(lo + 1, hi):
            d = _perp_dist_sq(pts[i], a, b)
            if d > max_d:
                max_d = d
                max_i = i
        if max_d > eps_sq and max_i != -1:
            keep[max_i] = True
            stack.append((lo, max_i))
            stack.append((max_i, hi))
    return [p for p, k in zip(pts, keep) if k]


def ring_area(pts):
    n = len(pts)
    if n < 3:
        return 0.0
    area2 = 0
    for i in range(n):
        x1, y1 = pts[i]
        x2, y2 = pts[(i + 1) % n]
        area2 += x1 * y2 - x2 * y1
    return abs(area2) * 0.5


def encode_ring(coords, is_hole=False):
    pts = []
    for lon, lat in coords:
        x = int(round(lon * 100.0))
        y = int(round(lat * 100.0))
        if not pts or pts[-1] != (x, y):
            pts.append((x, y))
    if len(pts) >= 2 and pts[0] == pts[-1]:
        pts.pop()
    if len(pts) < 3:
        return None
    # Split closed ring at farthest vertex from index 0 so RDP preserves both sides cleanly
    far_i = max(range(1, len(pts)), key=lambda i: (pts[i][0] - pts[0][0]) ** 2 + (pts[i][1] - pts[0][1]) ** 2)
    part1 = rdp_simplify(pts[: far_i + 1], RDP_EPSILON)
    part2 = rdp_simplify(pts[far_i:] + [pts[0]], RDP_EPSILON)
    simp = part1[:-1] + part2[:-1]
    # Remove consecutive duplicates
    dedup = []
    for p in simp:
        if not dedup or dedup[-1] != p:
            dedup.append(p)
    if len(dedup) >= 2 and dedup[0] == dedup[-1]:
        dedup.pop()
    if len(dedup) < 3:
        return None
    if is_hole and ring_area(dedup) < MIN_RING_AREA:
        return None
    flat = []
    for x, y in dedup:
        flat.append(x)
        flat.append(y)
    return flat


def main():
    print(f"Downloading {UPSTREAM_URL} ...")
    req = urllib.request.Request(
        UPSTREAM_URL,
        headers={"User-Agent": "EarthGPS-AssetBuilder (+https://github.com/purelyugly/earth-gps)"},
    )
    zip_bytes = urllib.request.urlopen(req, timeout=60).read()
    zip_sha256 = hashlib.sha256(zip_bytes).hexdigest()
    print(f"Downloaded {len(zip_bytes):,} bytes (sha256: {zip_sha256})")

    with zipfile.ZipFile(io.BytesIO(zip_bytes)) as zf:
        json_names = [n for n in zf.namelist() if n.endswith(".json")]
        if not json_names:
            raise RuntimeError("No .json file found inside zip")
        raw_geojson = zf.read(json_names[0])

    data = json.loads(raw_geojson.decode("utf-8"))
    features = data["features"]
    result = {}
    poly_count = 0
    hole_count = 0
    vertex_count = 0

    for feat in features:
        tzid = feat["properties"]["tzid"]
        geom = feat["geometry"]
        gtype = geom["type"]
        raw_polys = [geom["coordinates"]] if gtype == "Polygon" else geom["coordinates"]
        out_polys = result.setdefault(tzid, [])
        for raw_poly in raw_polys:
            if not raw_poly:
                continue
            outer = encode_ring(raw_poly[0], is_hole=False)
            if outer is None:
                continue
            holes = []
            for h in raw_poly[1:]:
                eh = encode_ring(h, is_hole=True)
                if eh is not None:
                    holes.append(eh)
                    hole_count += 1
                    vertex_count += len(eh) // 2
            poly_count += 1
            vertex_count += len(outer) // 2
            # Compact format: if no holes, store flat int array directly; if holes exist, store [outer, hole1, ...]
            if holes:
                out_polys.append([outer] + holes)
            else:
                out_polys.append(outer)

    result = {k: result[k] for k in sorted(result) if result[k]}
    serialized = json.dumps(result, separators=(",", ":"), ensure_ascii=True)
    OUT_PATH.parent.mkdir(parents=True, exist_ok=True)
    OUT_PATH.write_text(serialized + "\n", encoding="utf-8")
    out_sha256 = hashlib.sha256((serialized + "\n").encode("utf-8")).hexdigest()

    manifest = {
        "dataset": "timezone-boundary-builder (timezones-now)",
        "repository": "https://github.com/evansiroky/timezone-boundary-builder",
        "release": UPSTREAM_RELEASE,
        "url": UPSTREAM_URL,
        "upstream_zip_sha256": zip_sha256,
        "output_file": "common/src/main/resources/assets/earthgps/timezone_polygons.json",
        "output_sha256": out_sha256,
        "timezone_count": len(result),
        "polygon_count": poly_count,
        "hole_count": hole_count,
        "rdp_epsilon_centideg": RDP_EPSILON,
        "license": "ODbL-1.0",
        "license_url": "https://opendatacommons.org/licenses/odbl/1-0/",
        "attribution": "OpenStreetMap contributors via evansiroky/timezone-boundary-builder",
    }
    MANIFEST_PATH.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")

    print(
        f"Wrote {OUT_PATH.name}: {len(serialized):,} bytes | "
        f"{len(result)} timezones, {poly_count} polygons, {hole_count} holes, {vertex_count} vertices"
    )
    print(f"Wrote manifest: {MANIFEST_PATH}")


if __name__ == "__main__":
    main()
