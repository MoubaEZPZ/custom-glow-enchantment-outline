# Custom Glow Enchantment Outline — Minecraft 1.21.1

A client-side Minecraft mod that draws a bright, fully customizable outline around **enchanted held
items** and the **Totem of Undying**, in first and third person.

Press **F7** in game to open the settings screen: thickness, color picker, RGB mode, durability
alert, item whitelist and display mode.

> This branch targets **Minecraft 1.21.1**. Other versions live on their own `mcX/dev` branch.

## Features

- **Custom color and RGB mode**, with separate settings for weapons/tools and the totem
- **2D resource packs**: the outline traces the real pixel silhouette of the texture, and scales
  with the pack's resolution (32x, 64x, 128x, 256x)
- **3D resource packs**: the outline follows the item's own cuboids instead of a flat shape, and
  skips faces the texture leaves empty
- **Whitelist**: choose exactly which items are outlined, add any item by id (modded included), and
  waive the enchantment requirement per item
- **Display mode**: outline every player's gear, or only your own
- Works with **Sodium**, **Iris** (shader packs) and **Punchy!**

## Layout

One folder per mod loader: `fabric/` `forge/` `neoforge/` — each a self-contained Gradle project.

The mod's logic lives in `src/main/java/com/mouba/custom_glow_enchantment_outline/`:

- `client/OutlineSilhouette` — traces the silhouette of a flat 2D texture
- `client/ModelOutline` — traces the cuboids of a 3D model
- `client/Hull` — the single geometry type every producer emits
- `client/OutlineRenderer` — the vertex emitters and color logic
- `client/screen/` — the F7 settings and whitelist screens

## Building

This version builds with **Java 21**. From a loader folder:

```bash
./gradlew build
```

The jar lands in `build/libs/`.

## License

**All rights reserved.** The source is published so the mod can be inspected and its issues
reported; it does not grant permission to reuse, modify or redistribute it.

You may include the mod in **Modrinth or CurseForge modpacks** without asking for permission.
Redistribution of the jar files anywhere else is not allowed.

Created by **Moubarack**.
