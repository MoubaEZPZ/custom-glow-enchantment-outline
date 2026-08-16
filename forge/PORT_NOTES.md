# Portage 1.19.2 Forge — deltas vs 1.20.1 (déjà Forge)

Build : `JAVA_HOME=<jdk17>` obligatoire. `./gradlew build -Dorg.gradle.java.home=<jdk17>`.
Jar : `build/libs/custom-glow-enchantment-outline-forge-1.19.2-1.0.0.jar`.
Instance test : `curseforge/.../Instances/Forge 1.19.2/mods` (Oculus 1.6.9a + Embeddium + Rubidium).

## Scaffold
- VRAI ForgeGradle : `net.minecraftforge:forge:1.19.2-43.5.2` (pas la variante neoforged). Java 17,
  mappings official 1.19.2. pack_format = **9**. Mixin + AT = même setup que 1.20.1 (mixingradle
  0.7 + AP 0.8.5 + refmap + accesstransformer.cfg + mods.toml [[mixins]]/[[accessTransformers]]).

## Deltas de code SUPPLÉMENTAIRES (au-dessus du port 1.20.1)
- **`ItemDisplayContext` → `ItemTransforms.TransformType`** partout (import
  `net.minecraft.client.renderer.block.model.ItemTransforms`). `context.firstPerson()` OK,
  `.THIRD_PERSON_LEFT/RIGHT_HAND`, `.GUI` etc. Descripteurs mixin :
  `Lnet/minecraft/client/renderer/block/model/ItemTransforms$TransformType;` (attention : sed sur
  `ItemDisplayContext` casse les chaînes de descripteur → corriger à la main avec `$TransformType`).
- **`org.joml.Matrix4f` → `com.mojang.math.Matrix4f`** (MC avant migration JOML de 1.19.3+). Copie :
  `new com.mojang.math.Matrix4f(pose)` (constructeur de copie existe) — pas besoin de .copy().
  Descripteur renderChunkLayer/resetProjectionMatrix : `Lcom/mojang/math/Matrix4f;`.
- **`SpriteContents` n'existe pas** (1.19.3+) → `TextureAtlasSprite` directement. `sprite.contents()`
  supprimé, `.width()/.height()` → `.getWidth()/.getHeight()`, `.isTransparent(f,x,y)` OK.
  ItemRendererMixin : `OutlineSilhouette.build(sprite, ...)` (plus de .contents()).
- **`RenderType.end(BufferBuilder, int camX, int camY, int camZ)`** (pas de VertexSorting avant
  1.19.4) → `.end(builder, 0, 0, 0)`. Pas de `RenderSystem.getVertexSorting()`.
- **GUI = PoseStack, pas GuiGraphics** (GuiGraphics = 1.20+) :
  - `render(PoseStack,...)`, `renderBackground(PoseStack)`.
  - `Screen` étend `GuiComponent` → `fill(ps,x1,y1,x2,y2,c)`, `drawCenteredString(ps,font,comp,x,y,c)`,
    `drawString(ps,font,comp,x,y,c)` (statiques hérités).
  - **`Button.builder` n'existe pas** (1.19.4+) → `new Button(x,y,w,h,msg,onPress)`.
  - **`GuiGraphics.renderOutline` absent** → cadre dessiné à la main (4 `fill`).
  - **`GameRenderer.getMainCamera`** non touché. EditBox = `renderButton(PoseStack,...)`.
  - HexEditBox : rendu custom (GuiGraphics) RETIRÉ → EditBox vanilla rend le champ (curseur
    marginalement décentré sur 8px, fonctionnel) ; presse-papier/keyPressed conservés.
- 1.19.2 Screen.render() n'appelle PAS renderBackground → appel explicite au début (comme 1.20.1).

## Mixin — cibles 1.19.2 (refmap validé, toutes résolues)
- `render(ItemStack, ItemTransforms$TransformType, boolean, PoseStack, MultiBufferSource, int, int, BakedModel)`.
- `renderChunkLayer(RenderType, PoseStack, ddd, com.mojang.math.Matrix4f)` — ordinaux translucent 3/5 (identiques 1.20.1).
- `renderHandsWithItems(float, PoseStack, MultiBufferSource$BufferSource, LocalPlayer, int)` — pri 500.
- `resetProjectionMatrix(com.mojang.math.Matrix4f)` — par nom, pas de descripteur.

## PIÈGE RUNTIME corrigé : "Duplicate delegates" (crash au rendu d'un bouclier/trident enchanté)
`VertexMultiConsumer.create(a, b)` crashe si a==b. En 1.19.2 `getFoilBufferDirect(noEntity=true)`
utilise `RenderType.glintDirect()` (pas glint() comme 1.20.1/1.21.1), et 1.19.2 a PLUS de types de
glint (glint, glintDirect, glintTranslucent, entityGlint, entityGlintDirect, armorGlint,
armorEntityGlint). Si un type glint manque du map fixe du replayBuffer, il retombe sur le buffer
PARTAGÉ = le même que le type de l'item → duplicate → crash. FIX : mettre les 7 types glint dans le
map fixe. (1.20.1/1.21.1 OK car ils utilisent glint() qui y est déjà — mais vérifier par version.)
NOTE instance : Forge 1.19.2 avait un doublon Rubidium+Embeddium (même modid 'rubidium') → embeddium
désactivé (.disabled) pour débloquer.

## À TESTER en jeu (Forge 1.19.2 + Oculus + Rubidium)
Tout comme 1.20.1. Vérifier surtout le cadre des champs couleur (fills manuels) et le style Thick par défaut.
