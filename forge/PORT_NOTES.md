# Portage 1.20.1 Forge — deltas d'API vs 1.21.1 NeoForge (réf. pour 1.19.2 / 1.18.2)

Build : `JAVA_HOME=<jdk17>` OBLIGATOIRE (Gradle 8.1.1 / ForgeGradle 6 ne tourne pas sous Java 21+).
Commande : `./gradlew build -Dorg.gradle.java.home=<jdk17>`.
Jar : `build/libs/custom-glow-enchantment-outline-forge-1.20.1-1.0.0.jar` (reobf SRG inclus).

## Scaffold
- `net.neoforged:forge:1.20.1-47.1.106` sur ForgeGradle 6 (charge sur Forge 1.20.1 — APIs net.minecraftforge pures), Java 17, mappings `official`.
- Mixins : `buildscript` classpath `org.spongepowered:mixingradle:0.7.+` + `apply plugin 'org.spongepowered.mixin'` + bloc `mixin { add sourceSets.main, "<id>.refmap.json"; config "<id>.mixins.json" }` + `annotationProcessor 'org.spongepowered:mixin:0.8.5:processor'`. Config mixin déclarée dans mods.toml `[[mixins]]` ET manifest `MixinConfigs`. Le refmap official→SRG se génère et se vérifie au compileJava (toutes cibles résolues = OK).
- mods.toml (pas neoforge.mods.toml), pack_format 15, compatibilityLevel mixin JAVA_17.

## Deltas de code (NeoForge 1.21.1 → Forge 1.20.1)
- Namespace `net.neoforged.neoforge.*` → `net.minecraftforge.*` (ForgeHooksClient, IClientItemExtensions, RenderLevelStageEvent, RegisterKeyMappingsEvent, KeyConflictContext, MinecraftForge.EVENT_BUS).
- `@Mod(ctor(IEventBus,ModContainer,Dist))` → `@Mod` + ctor vide + `DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ...init(FMLJavaModLoadingContext.get().getModEventBus()))`.
- Tick : `ClientTickEvent.Post` (NeoForge bus) → `TickEvent.ClientTickEvent` (+ check `phase == END`) sur MinecraftForge.EVENT_BUS.
- `EnchantmentHelper.hasAnyEnchantments(stack)` → `stack.isEnchanted()`.
- Vertex API : `builder.addVertex(pose, x,y,z).setColor(argb)` → `builder.vertex(matrix, x,y,z).color(argb).endVertex()` (pose.pose() pour PoseStack.Pose → Matrix4f). `VertexConsumer.color(int)` et `vertex(Matrix4f,...)` existent.
- Buffer : `MeshData`/`RenderType.draw(MeshData)` → `RenderType.end(BufferBuilder, RenderSystem.getVertexSorting())` (gardé par `if(building())`, sûr ; garde perso : ne pas `begin()` si 0 quad). `Tesselator.getInstance().begin(...)` → `getBuilder()` puis `.begin(...)`.
- Immediate privé : `immediateWithBuffers(SequencedMap<RT,ByteBufferBuilder>, ByteBufferBuilder)` → `immediateWithBuffers(Map<RT,BufferBuilder>, BufferBuilder)` ; `new ByteBufferBuilder(n)` → `new BufferBuilder(n)`.
- `poseStack.mulPose(Matrix4f)` (1.20.2+) → `poseStack.mulPoseMatrix(Matrix4f)`.
- Compass foil replay : `getCompassFoilBuffer` → `getCompassFoilBufferDirect` (nom 1.20.1).
- **RenderType.create + constantes RenderStateShard package-private/protected en 1.20.1** → classe accessoire `net.minecraft.client.renderer.CglowRenderTypes` (même package) qui construit hull() + depthOnly(). Évite l'AT (naming SRG/official pénible). REVIENDRA pour 1.19.2/1.18.2.
- Screen : override `renderBackground(GuiGraphics,int,int,float)` + `renderTransparentBackground` → `renderBackground(GuiGraphics)` + `super.renderBackground(g)`.

## Mixin — cibles re-dérivées du décompilé 1.20.1
- `ItemRenderer.render(...)` : signature IDENTIQUE à 1.21.1 (ItemDisplayContext existe). renderByItem idem.
- `LevelRenderer` : méthode chunk = `renderChunkLayer(RenderType, PoseStack, double,double,double, Matrix4f)` (PAS renderSectionLayer). Ordinaux translucent = 3 (fabulous) et 5 (normal) sur 7 appels — même position relative qu'en 1.21.1, flush translucentCullBlockSheet juste avant.
- `ItemInHandRenderer.renderHandsWithItems(float, PoseStack, MultiBufferSource$BufferSource, LocalPlayer, int)` — identique. Priority 500.
- `GameRenderer.resetProjectionMatrix(Matrix4f)` — identique.

## PIÈGES RUNTIME (crash au lancement / rendu) — corrigés, à reporter sur 1.19.2/1.18.2
- **JAMAIS de classe mod dans un package `net.minecraft.*`** (ni com.mojang, net.minecraftforge). Ça
  COMPILE mais ModLauncher rejette au scan de classes → le client se ferme SILENCIEUSEMENT juste
  après la découverte des mods (log s'arrête à "Found mod file ... GAMELIBRARY", pas de crash-report).
  → pour accéder à `RenderType.create` (package-private) + constantes `RenderStateShard` (protected) :
  **Access Transformer** `src/main/resources/META-INF/accesstransformer.cfg` (noms OFFICIELS avec
  mappings official, wildcards `public net.minecraft.client.renderer.RenderType *()` +
  `public net.minecraft.client.renderer.RenderStateShard *`), déclaré dans build.gradle
  `minecraft { accessTransformer = file(...) }` ET mods.toml `[[accessTransformers]] file="..."`.
  NE PAS mettre `MixinConfigs` dans le manifest (redondant avec mods.toml [[mixins]]).
- **`Screen.render()` n'appelle PAS `renderBackground` en 1.20.1** (et versions plus vieilles) —
  contrairement à 1.21.1. Donc appeler `this.renderBackground(graphics)` explicitement au début de
  `render()`, sinon le cadre des champs texte (fill+renderOutline) ne s'affiche jamais.
- Défaut `outlineStyle`/`totemOutlineStyle` = **STYLE_THICK** (pas large) — demandé par l'user.

## ✅ CONFIRMÉ FONCTIONNEL par l'user (2026-07-18) — 1.20.1 Forge + Oculus + Embeddium + Punchy.

## À TESTER en jeu (1.20.1 Forge, +Oculus si possible)
Tout : outline armes/tools/totem/trident/bouclier, 1ère+3ème pers, alerte durabilité, RGB, menu F7,
eau/nuages, Sodium/Rubidium + Oculus. IrisCompat marche sur Oculus (même API net.irisshaders.iris.api.v0).
