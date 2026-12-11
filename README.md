# Oroborus Gem — MYTHIC (Paper 1.21.11)

A standalone companion plugin for Minecraft Java servers running **Paper 1.21.11** with **Java 21**. It adds the **Oroborus Gem**, a one-of-a-kind emerald item with a green beveled gem icon, a two-tone green name, and a gold **MYTHIC** rarity label.

> **Bliss compatibility:** This is a companion plugin, not an edit of Bliss SMP's private gem registry. It can run alongside other Paper plugins, but it will not automatically appear in another plugin's private gem picker unless that plugin exposes an integration API.

## Latest update — v1.4.0

Venom Cloud applies **Poison III** and **Slowness II**, each for **30 seconds** after the target's most recent exposure. Ouroboros Coil now empowers the player's melee hits for **5 seconds**, applying **Poison I for 5 seconds** to each target struck. Existing configs are upgraded automatically; custom Venom Cloud settings are preserved.

## Abilities

### Serpent's Grace — passive
Keep the Oroborus Gem in your **offhand** to receive **Speed I**. While it remains there, the plugin cleanses Poison once per second. The gem does not need to be held in the main hand for this passive.

### Venom Cloud — active
Hold the gem in your **main hand** and **right-click** (not sneaking). The gem releases a thick, expanding cloud of dark smoke and emerald-green mist. The cloud lingers for **5 seconds** and spreads to a **6-block radius**. Living targets caught inside repeatedly receive **Poison III for 30 seconds** and **Slowness II for 30 seconds** after their most recent exposure. While a target remains marked by the cloud and poisoned, **any damage they take** (including the poison damage) heals the caster for **50% of that damage**. Cooldown: **14 seconds**.

The lifesteal ends when the cloud's poison mark expires, and it cannot heal the caster beyond their normal maximum health.

### Ouroboros Coil — active
Hold the gem in your **main hand**, **sneak + right-click**. Green energy coils around you; you gain **Regeneration II for 5 seconds**, **Absorption I for 8 seconds**, **Resistance I for 5 seconds**, and heal **2 hearts**. Nearby living targets are knocked away. For the first **5 seconds** after activation, your direct melee hits also inflict **Poison I for 5 seconds** on the target (the poison duration and empowerment window are configurable). Default radius: **4.5 blocks**. Cooldown: **26 seconds**.

Both active abilities affect players by default as well as mobs. Set `affect-players: false` in the config to protect other players from the two active abilities. The target radius is spherical, and armor stands are ignored.

## Commands

- `/oroborus give <player> [amount]` — give a player the Mythic Oroborus Gem (1–64).
- `/oroborus reload` — reload the plugin configuration.
- `/oroborus help` — show controls and commands.

Permission: `oroborus.admin` (OP by default).

## Configuration

The file `plugins/OroborusGem/config.yml` is generated on first startup.

```yaml
config-version: 3
venom-cloud-radius: 6.0
venom-cloud-duration-seconds: 5
venom-cloud-poison-seconds: 30
venom-cloud-poison-level: 3
venom-cloud-slowness-seconds: 30
venom-cloud-slowness-level: 2
venom-cloud-lifesteal-percent: 50.0
venom-cloud-cooldown-seconds: 14
ouroboros-coil-radius: 4.5
ouroboros-coil-cooldown-seconds: 26
ouroboros-coil-empowerment-seconds: 5
ouroboros-coil-poison-seconds: 5
ouroboros-coil-poison-level: 1
affect-players: true
```

## Build the plugin JAR

The source project targets the Paper API `1.21.11-R0.1-SNAPSHOT` and Java 21. The included GitHub Actions workflow builds it automatically:

1. Create a GitHub repository and upload the contents of this project folder.
2. Open the repository's **Actions** tab.
3. Select **Build Oroborus Gem** and run the workflow (or push a commit to start it automatically).
4. Open the completed run and download the `OroborusGem-Paper-1.21.11` artifact. The plugin JAR is inside.

The build requires internet access so Gradle can download Paper API from PaperMC's Maven repository. This environment could not reach external Maven or Gradle hosts, so the updated source has **not** been compiled into a JAR here.

## Install

1. Put `OroborusGem-Paper-1.21.11-1.4.0.jar` in the server's `plugins/` folder.
2. Restart the Paper 1.21.11 server.
3. Install the included resource pack on clients. Keep `pack.mcmeta` at the root of the resource-pack ZIP. Without the pack, the item still works but looks like a normal emerald.
4. Give the gem with `/oroborus give <player>`.

For a public server, host the resource-pack ZIP at a direct HTTPS download URL and configure `resource-pack=` in `server.properties` so players are prompted to install it.

## Files

- `src/` — plugin source and configuration.
- `resource-pack/` — 1.21.11 item model and custom green gem texture (without a snake emblem in the center).
- `.github/workflows/build.yml` — cloud build workflow.

This is a fan-made companion project and is not an official Bliss SMP product.
