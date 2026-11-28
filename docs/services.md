# Services and data

## Online services

Each provider receives the IP address of the client or server that made the request, along with the data below.

| Feature | Service and request data |
| --- | --- |
| Address search and street names | Nominatim-compatible service (configurable): search text and coordinates. Automatic street labels use cached addresses by default. |
| Nearby places and location clues | OpenStreetMap Overpass: geographic areas and place queries. |
| Routes | OSRM service (configurable): start and destination coordinates. The default uses the FOSSGIS pedestrian dataset. Routes can differ from Minecraft terrain. |
| Place information | Wikipedia: coordinates and article queries. Wikimedia Commons: image-license metadata and eligible thumbnails. |
| Real weather and elevation | MET Norway Locationforecast 2.0: rounded coordinates (4 decimals). Local time zones and sunrise/sunset are computed offline. |
| Detailed answer map | OpenStreetMap tile servers: visible tile coordinates. |

Server-side features send requests from the host or server. Each client downloads its own detailed map tiles and Wikimedia thumbnails. Arnis makes its own requests during generation; see its documentation.

Results depend on service availability and map coverage.

## Settings

`<minecraft>/config/earthgps/services.json` is created automatically and reloaded when edited. The host or server controls address search and routing; each client controls its map tile provider.

| Setting | Purpose |
| --- | --- |
| `geocoderUrl` | Base URL of a Nominatim-compatible provider. Defaults to the public OSM service, for moderate, user-triggered queries. |
| `automaticAddressQueries` | Default `false`: automatic street and weather labels use cached addresses. Enable only with a provider that permits automatic reverse geocoding. Network updates stay disabled for the public OSM Nominatim host. |
| `routingUrl` | OSRM route prefix ending in `/route/v1/<profile>/`. Default: `https://routing.openstreetmap.de/routed-foot/route/v1/driving/` (this endpoint selects the pedestrian dataset). |
| `routingAttribution`, `routingAttributionUrl` | Routing provider credit and source/terms link. |
| `tileUrl` | Raster tile URL containing `{z}`, `{x}`, and `{y}`. |
| `tileAttribution`, `tileAttributionUrl` | Required visible credit and source/license link. |

Remote URLs must use HTTPS. Local services may use HTTP on localhost.

## Limits and provider terms

Address and route requests are rate-limited within the running process, and repeated route geometry is cached for ten minutes. This cannot enforce a quota across separate installations. If you run a hosted or monetized server, choose providers and get permissions that fit your audience and workload. See the [Nominatim policy](https://operations.osmfoundation.org/policies/nominatim/), [routing service terms](https://routing.openstreetmap.de/about.html), and [third-party notices](../THIRD_PARTY_NOTICES.md).

## Attribution

**Sources** in place cards and round results shows article and image credits, license links, and image transformations. Photos appear only when the author, credit, source page, and a supported reuse license can be established. Excerpts may be shortened. Map and address data are credited to OpenStreetMap contributors; the navigation tab links to the source and to map issue reporting.

## Local data

- Overview maps, country boundaries, and time zone boundaries are bundled. Detailed tiles are downloaded as needed and cached.
- Search and place results: `<minecraft>/config/earthgps_cache.json`.
- Career statistics: `<minecraft>/config/earthgps/player_profile.json`. When you join an EarthGPS server, a summary (identifier, display name, gameplay statistics) is sent to it for lobby displays.
- Remote terrain generation transfers job settings and world data through the server.
- EarthGPS launches the Arnis executable you configure and writes terrain into world files. Setup can open folders, show file dialogs, and open the Arnis release page in your browser.
