# TrialKeyLock

A Paper **1.21.11** plugin that binds one enchanted Trial Key to one chest (or double chest) and grants access only to the player who locked it.

## Features

- A custom **Locking** enchantment datapack definition for the enchanting table.
- Lock by **sneaking and double-right-clicking** a chest while holding a Trial Key enchanted with Locking.
- One key UUID can bind to only one chest.
- The owner can open the chest normally; other players are denied and hear the configured locked sound.
- Locks survive restarts in `plugins/TrialKeyLock/locks.yml`.
- Protects locked chests from player breaking, explosions, and piston movement.
- Double chests are handled as a single lock.
- Configurable sound, volume, pitch, click window, and messages.

## Install

1. Run a Paper 1.21.11 server on Java 21.
2. Download the JAR from the latest successful **Build Paper Plugin** workflow artifact and place it in `plugins/`.
3. Copy the `datapack` folder from this repository into your server world's `datapacks/TrialKeyLock` folder.
4. Run `/minecraft:reload` once (or restart the server), then check `/datapack list`.
5. Restart the server after the datapack is enabled so the plugin can resolve the custom enchantment cleanly.

## Give a key

`/tkl key <player>` (operator permission: `trialkeylock.admin`).

The command creates an enchantable Trial Key. Use an enchanting table to apply **Locking I**. The datapack must be enabled first.

## Lock a chest

1. Hold a Trial Key with **Locking I**.
2. Sneak.
3. Right-click the same chest twice within the configured click window (default 450 ms).
4. The key is permanently bound to that chest. The owner can open it; everyone else is blocked.

A key is not consumed. It remains bound to its chest and cannot lock another one. The lock is not removed when the owner opens it. The owner can break their own chest to remove the lock.

## Commands and permissions

- `/tkl key <player>` — give a key; `trialkeylock.admin`.
- `/tkl reload` — reload config; `trialkeylock.admin`.
- `trialkeylock.use` — use locking interaction (default true).

## Configuration

Edit `plugins/TrialKeyLock/config.yml`:
- `denied-sound`, `denied-volume`, `denied-pitch`
- `double-click-window-ms`
- `protect-from-world-events`
- `messages.*`

## Notes

- The enchantment is a Minecraft datapack registry entry, not a Bukkit-registered enchantment. Keep the datapack enabled for the enchantment to remain available in the enchanting table.
- Back up the world and `plugins/TrialKeyLock/locks.yml` before removing the plugin or datapack.
