# ArcaneBoard (Paper 1.21.11)

## Build the jar
Requires JDK 21 + Maven:

    mvn clean package

The jar is created at `target/ArcaneBoard.jar` -> drop it in your server's `plugins/` folder.

## Logo in the title
Scoreboard titles can only hold text, so the logo image is shown through a custom font glyph:
1. Zip the *contents* of `resourcepack/` (pack.mcmeta must be at the zip root) and host it as the server resource pack
   (server.properties `resource-pack=` + `resource-pack-sha1=`).
2. In `plugins/ArcaneBoard/config.yml` set:
       title: "<font:arcane:logo>\uE000</font>"
3. `/arcaneboard reload`
If `pack_format` in pack.mcmeta doesn't match your client version, adjust it.
Logo size is controlled by `height`/`ascent` in assets/arcane/font/logo.json.
Without a pack, the default gradient "ARCANE" text title is used.

## Commands
- /arcaneboard reload | toggle
- /shards, /shards give|take|set <player> <amount>  (perm: arcane.admin)

## Data sources
Rank: permission `arcane.rank.<key>` (see config) or a PlaceholderAPI placeholder (e.g. LuckPerms)
Bal: Vault economy (needs Vault + an economy plugin)
Kills / Deaths / Playtime: vanilla statistics
Shards: built-in (shards.yml) or PlaceholderAPI placeholder
Players: online/max, Ping: player ping

## Build without installing anything (GitHub Actions)
1. Create a free GitHub repo and upload ALL files from this folder (including the hidden .github folder).
2. Open the repo's "Actions" tab -> wait for "Build ArcaneBoard" to finish (green check).
3. Click the run -> download the "ArcaneBoard-jar" artifact -> unzip -> ArcaneBoard.jar.
