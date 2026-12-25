# Changelog

## [1.0.1]

- Properly bundled dependencies.
- Fixed what java version the mod is compiled with.

## [1.0.0]

A ground-up rewrite of Panda's Falling Trees featuring real-time rigid-body tree physics, explosion interactions, a new tree analysis pipeline, and support for Minecraft 26.2.

### Highlights

- **Rigid-body falling physics**: Replaced the scripted fall/bounce animation with a 3D physics simulation. Trees tip from the stump hinge, drop onto support if cut above the ground, collide with terrain using configurable gravity, bounciness, and friction, and settle naturally before dropping their items where they land.
- **Explosion reactions**: Explosions that sever a tree from the ground now detach and launch it away from the blast. Falling trees caught in an explosion lose blasted blocks, shed disconnected pieces as item drops, and are thrown with spin.
- **Falling tree impact damage**: Falling trees now damage and knock back living entities in their path, scaling with trunk size and impact speed.

### Tree Detection & Mechanics

- **New tree analysis pipeline**: Rebuilt tree scanning around a modular analysis pipeline and `TreeRegistry` with built-in support for standard trees, mangrove trees (including roots and propagules), giant mushrooms, nether fungi (crimson/warped stems, hyphae, wart blocks, shroomlights, weeping vines), cactus (with cactus flowers), bamboo, and chorus plants (disabled by default).
- **Build & structure protection**: Automatically detects and preserves player-built structures (3×3 log walls/floors, placed logs, connected foreign blocks, and trees decorated with item frames, paintings, or armor stands).
- **Neighboring tree separation**: Splits touching trunks by root so felling one tree does not pull down adjacent trees.
- **Ground separation**: Configurable full ground separation (`requireFullGroundSeparation`); when enabled, the mined origin block breaks and drops in place while the rest of the tree falls away.
- **Decoration support**: Collects attached decorations including vines, cocoa, bee nests, shroomlights, moss carpets, pale moss, pale hanging moss, creaking hearts, mangrove propagules, cactus flowers, and weeping vines.
- **Tool preservation**: Added `preserveToolBeforeBreak` (enabled by default) to prevent tree felling from breaking the held tool, capping felled blocks to remaining durability.
- **Mining sessions & scan caching**: Caches tree scans while mining and locks crouch/tool state per mining session.
- **Dynamic mining speed**: Refined size-based mining speed scaling with configurable penalty, exponent, and max multiplier.

### Rendering & Visuals

- **Dynamic falling tree lighting**: Falling blocks now sample sky and block light from their current world position as the tree moves, instead of keeping the lighting from where the tree originally stood.
- **Smooth interpolation**: Quaternion rotation and position interpolation for smoother falling motion on clients.
- **Debug collider view**: Renders falling tree collider boxes when entity hitboxes (`F3+B`) are enabled.

### Configuration

- **Unified config with automatic migration**: Merged `fallingtrees-common.json` and `fallingtrees-client.json` into a single `falling-trees.json` powered by PandaLib's `ConfigEngine`, with automatic migration from v0 configs.
- **New config options**:
  - Physics: `treeGravity`, `treeBounciness`, `treeFriction`
  - Explosions: `treesReactToExplosions`, `explosionLaunchScale`
  - Impact damage: `enableFallingTreeDamage`, `baseFallingTreeDamage`, `damagePerTrunkBlock`, `maxFallingTreeDamage`
  - Detection & rules: `requireFullGroundSeparation`, `treeSeparation`, `maxScanRadius`, `maxForeignBlocks`, `maxLeafBlocks`, `minLeavesRequired`, `breakLeavesInstantly`, `extraGroundBlocks`
  - Controls & costs: `reverseCrouchMining`, `preserveToolBeforeBreak`, `exhaustionPerBlock`, `miningSpeedPenaltyPerBlock`, `miningSpeedExponent`
- **Removed legacy client options**: Removed `AnimationConfig` and `SoundSettingsConfig` (replaced by physics-driven motion and impact-scaled sound volume).

### Technical & Platform Updates

- Updated to **Minecraft 26.2** (Java 25).
- Updated dependencies:
  - Fabric Loader `0.18.4` → `0.19.3`
  - Fabric API `0.140.2+1.21.11` → `0.155.2+26.2`
  - NeoForge `21.11.20-beta` → `26.2.0.59`
  - PandaLib `0.6.0` → `1.0.0`
- Replaced all mod mixins with PandaLib events (`ServerPlayerEvents`, `PlayerMiningEvents`, `ExplosionEvents`).
- Replaced Architectury with a multi-loader Gradle setup (`common`, `fabric`, `neoforge`) using `buildSrc` convention plugins and a version catalog.
- Added unit tests for tree physics (`TreePhysicsTest`) and tree analysis (`TreeAnalyzerTest`).
