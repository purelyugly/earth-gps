# Reproducible map assets

The two bundled world overview textures are rendered from the Natural Earth 1:50m admin-0 country dataset. A geometry-only GeoJSON extract is stored under `data/`; unused multilingual properties are removed. `natural-earth.json` records the immutable upstream URL, commit, both SHA-256 checksums, transformation, and public-domain terms.

Run from the repository root with Python and Pillow available:

```powershell
python tools/assets/render_world_maps.py
```

To re-download and verify the pinned upstream data before rebuilding the extract, add `--download-source`. Normal rendering is offline.

The script verifies the source checksum and replaces only `solo_world.png` and `solo_world_dark.png` under the mod's GUI texture directory. It uses the same square Web Mercator projection as `WebMercatorMap`, with a latitude limit of approximately 85.051129 degrees. Labels remain rendered by the game rather than baked into the images.

The light and dark palettes, latitude-based land shading, subdued geographic grid, and thin borders are defined in the renderer. PNG metadata records the source, license, checksum, projection, and generator. These are procedural renderings of geographic data; no image-generation model is used.

Natural Earth data is public domain: https://www.naturalearthdata.com/about/terms-of-use/.

## Offline time zone boundaries

`common/src/main/resources/assets/earthgps/timezone_polygons.json` is generated from the `timezones-now` GeoJSON release of [timezone-boundary-builder](https://github.com/evansiroky/timezone-boundary-builder) (OpenStreetMap contributors, ODbL-1.0). Regenerate and record upstream/output checksums in `timezone-boundaries.json` with:

```powershell
python tools/assets/build_timezone_polygons.py
```

## Gameplay catalogs

`catalog-manifest.json` records the current gameplay catalog hashes, entry counts, and structural checks. Individual coordinates, article references, and translations have not all been independently verified. Wikipedia text and images retrieved at runtime have their own terms.

## Final logo

The author-supplied `branding/earthgps-logo-pro.aseprite` is the final master logo. Preserve its pixels and layers; regenerate the shared PNG exports with:

```powershell
python tools/assets/export_logo.py --aseprite <path-to-aseprite>
```

The exporter creates `branding/earthgps-logo.png` and the identical `common/src/main/resources/assets/earthgps/icon.png` at 512x512 using integer scaling in Aseprite. README and both loaders use these exports. Source and export hashes are recorded in `branding/logo-provenance.json`.
