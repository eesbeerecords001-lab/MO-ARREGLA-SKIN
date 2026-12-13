# Premium Skin Fix

Server-side Forge mod for **Minecraft 1.20.1** that lets premium players keep their real skin on an
offline-mode (cracked) server. Players do not need to install anything.

## The problem

With `online-mode=false` the server makes up a UUID from the player name. Clients ask Mojang for the skin of
that made-up UUID, find nothing, and show the default Steve/Alex skin.

## How the mod works

1. A player logs in.
2. Before the server announces the player to anyone, the mod asks Mojang for the premium account with that
   name and gets its **signed** skin.
3. The skin is attached to the player's profile. The player keeps the offline UUID, so inventories, worlds and
   permissions do not change.
4. Every client receives the skin together with the player list.

Names that are not premium accounts are left alone. Results are cached in
`config/premiumskinfix-cache.json`, so Mojang is only asked once per name per day.

## Build it with GitHub

1. Create a new GitHub repository and upload everything in this folder (keep the `.github` folder).
2. Open the **Actions** tab and wait for **Build mod** to finish (the first run takes a few minutes).
3. Open the finished run and download the **premiumskinfix-jar** artifact. Unzip it.
4. Put `premiumskinfix-1.0.0.jar` in the server's `mods` folder and restart the server.

You can also run **Build mod** by hand with the **Run workflow** button.

## Config

`config/premiumskinfix-common.toml` (created on first start):

| Option | Default | Meaning |
| --- | --- | --- |
| `enabled` | `true` | Turns the fix on or off. |
| `lookupTimeoutMs` | `3000` | How long a join waits for Mojang when the name is not cached yet. |
| `cacheHours` | `24` | How long a found skin stays cached. |
| `negativeCacheMinutes` | `30` | How long a non-premium name stays cached. |
| `blockedNames` | `notch, jeb_, dinnerbone, grumm` | Names that never get a premium skin, to stop impersonation. |

## Things to know

- **First join:** if Mojang is slower than `lookupTimeoutMs`, the player joins with the default skin and the
  skin appears the next time they join. After that it is cached.
- **Impersonation:** anyone who joins with a premium name will show that account's skin. Use `blockedNames`
  for staff and famous accounts.
- **Launchers:** it should work for any client that accepts the skin sent by the server. Some cracked
  launchers use their own skin system and may ignore it. Test with your players' launcher.
- The server needs internet access to `api.mojang.com` and `sessionserver.mojang.com`.
- To force a refresh of a skin, delete its entry (or the whole file) in `config/premiumskinfix-cache.json`
  while the server is stopped.
