# Minecraft 1.26.60 / 1.26.65 (protocol 2225) data

These files describe the content a 1.26.60 or 1.26.65 client knows (both speak protocol 2225). The server
runs 1.26.70 content and translates block, item, entity and biome ids to them for sessions on protocol 2225;
see `org.powernukkitx.network.protocol.legacy`.

Source: the PowerNukkitX gamedata artifact `org.powernukkitx:gamedata:r-26_u6-SNAPSHOT` (built 2026-11-08,
the one the server ran on for 1.26.60), directory `gamedata/kaooot/`. The files are copied unchanged.

| File                     | Bytes   | SHA-256                                                            |
|--------------------------|---------|--------------------------------------------------------------------|
| `block_palette.nbt`      | 268551  | `98990428b6388cd30b572409584fd0d3f700c3eda0c1a1f02741836c3985846f` |
| `item_palette.json`      | 260123  | `010b8cf93bc2d0c3adbf49b33e3eb41b90450740543adc406990d13f4feca829` |
| `entity_identifiers.nbt` | 1597    | `f20aeffa3ec5669c6d9d96ea6b443f6219e601644d2c0cbe692a4cc505a88005` |
| `biomes.json`            | 3048    | `c13a13d0b5efb007f9a91fbeeaee3040207d1548a73df8beff296360d156b000` |

`LegacyTablesTest` checks these checksums, so a changed file fails the build instead of shipping silently.
Everything else a 1.26.60 client needs (creative items, recipes, biome definitions, item components) is
derived from the native 1.26.70 data by dropping what 1.26.60 does not know.
