# Winter Expansions — Architecture

NeoForge 21.1.263 + Fabric (Loader 0.20.1) for Minecraft 1.21.1, official Mojang mappings, Java (version).
Mod id `winterexpansions`, base package `com.winterexpansions`.

This file says how the code fits together today. Why it is so is in `DECISIONS.md`; cite the D number. Update the
section a change touches in the same commit.

## 1. Layers

Gradle projects (D1): `:core` (plain Java, outside the Stonecutter tree), then per Minecraft version node
`:common:<mc>`, `:fabric:<mc>`, `:neoforge:<mc>` (Architectury Loom). Versions: `versions/<mc>/gradle.properties`.

```
core/      com.winterexpansions.core      Snow and ice maths (SnowMath, IceMath). No net.minecraft imports. JUnit checks
                                          in core/src/test. Bundled into both loader jars.
common/    com.winterexpansions           Everything that touches Minecraft but not a loader: snow and ice updaters,
                                          blocks, saved data, mixins, compat (each optional mod in its own class).
neoforge/  com.winterexpansions.neoforge  @Mod entry, NeoForge events and attachments, NeoForge-only compat (Aeronautics/Sable).
fabric/    com.winterexpansions.fabric    ModInitializer, Fabric API events and attachments.
```

The server decides all snow and ice. Clients only get what LoD adapters need to compute the same answer (D5).

## 2. (Main system)

(The mod's central framework: its main types, who ticks what, the life of one interaction from click to result.)

## 3. Data and saving

(Saved data, data components, attachments; what a world upgrade must keep working.)

## 4. Networking

(Each payload: direction, what it carries, what the receiver checks.)

## 5. Rendering

(Static models baked into chunks; moving parts in block entity renderers; what costs per frame.)

## 6. Asset pipeline (`tools/`)

(What is generated, from which sources in `assets_in/`, by which script. Generated files are never edited by hand.)

## 7. Tests

(Unit tests on `core`, GameTests, scripted client runs, the gate. Which test guards which rule.)

## 8. Dev-only tools

Eyes & Hands (`eyesandhands/`, NeoForge only, D7): the `eyes` source set of `:neoforge`, loaded by the `clientEyes` run alone
(that run's own Loom `mods` list replaces the global one). `verifyNoEyes` on `check` fails if the release jar names it.
