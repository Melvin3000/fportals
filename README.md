# Fportals

A custom fabric mod providing the portals as seen on the [simpvp.net](http://simpvp.net/) server.

This is rewrite of the original [Portals](https://github.com/simpvp/Portals) bukkit plugin,
ported to Minecraft 26.3 on the Fabric loader.

Usage is described on the [server wiki](https://simplicitypvp.net/w/Portals).

Configuration
-----

A configuration file is generated at `config/fportals/config.yml` on first start:

- `Worlds`: dimension ids where portals can be created (defaults to
  `minecraft:overworld`, `minecraft:the_nether`, `minecraft:the_end`)
- `EnabledEntities`: entity ids that are teleported along with the player
- `DisabledEntitiesAutomatic`: regenerated on every start with all entity ids
  that are NOT in `EnabledEntities`, for easy copying over

Portal data is stored in `config/fportals/Portals.sqlite`.

Compiling
-----

Compile using gradle:
```
./gradlew build
```
and the mod will be put into `build/libs/`.

License
-----

Like the original plugin, this mod is available under the CC0 license (see LICENSE).
