# ENDMC Token Premium 2.0 - Source Project

A rebuild of the ENDMC Token plugin using the uploaded 1.0.0 JAR's resource layout and balance storage path.

## Build

Requirements: Java 25 and Gradle 8.14+ (or a compatible newer Gradle).

```bash
gradle clean build
```

Output: `build/libs/ENDMC-Token-Premium-2.0.0.jar`

The Paper API dependency is set to `26.3.build.+` to target the Paper 26.3 server stated for this project. PlaceholderAPI and Vault are compile-only/soft dependencies.

## Install

1. Back up the existing plugin folder before replacing anything.
2. Keep the old `playerdata.yml`; the rebuilt plugin uses the same `players.<uuid>.tokens` path.
3. Install the AmethystTools 2.0 plugin if you want to sell its special tools.
4. Put the built JAR in `plugins/` and start the server.
5. Configure `plugins/ENDMC-Token-Premium/shop.yml`, then run `/token admin reload`.

## Commands

- `/token balance`
- `/token balance <player>` (admin)
- `/token shop`
- `/token exchange`
- `/token top`
- `/token pay <player> <amount>`
- `/token help`
- `/token admin give <player> <amount>`
- `/token admin take <player> <amount>`
- `/token admin set <player> <amount>`
- `/token admin reload`

TAB completion is provided for the command tree and online player arguments.

## Shop configuration

`shop.yml` has `categories` and `items`. Add a normal item using `material`, `amount`, `price`, `name`, optional `lore`, and optional `enchants`. To grant an item from another plugin, set `give-command`; `%player%` is replaced with the buyer's name and the command is dispatched as console. Only use commands from plugins you trust.

The AmethystTools 2.0 command tree was inspected in the supplied JAR: `/amethysttools give <wooden|stone|iron|copper|golden|diamond|netherite> <pickaxe|shovel|axe> <player>`. The shop file contains all 21 tier/tool combinations. Copper tools require a Minecraft version where that material tier exists.

## Important notes

- This is a fresh Java source implementation, not recovered original source code.
- The data layout is compatible with the uploaded JAR's `playerdata.yml` balance key (`players.<uuid>.tokens`). Back up data before testing.
- This environment did not have Gradle installed, so the project is provided as source and has not been locally compiled here. Build it with Java 25 and Gradle, then test on a staging server before replacing a live JAR.
