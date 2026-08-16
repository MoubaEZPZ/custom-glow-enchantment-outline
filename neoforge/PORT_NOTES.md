# Portage NeoForge 1.21.11 — RÉÉCRITURE (pas un bump)

## DÉCOUVERTE DE PORTÉE (2026-07-18)
MC 1.21.11 (NeoForge 21.11.42, parchment 2025.12.20) est BIEN plus tardif que 1.21.1 et utilise
la **nouvelle architecture de rendu submit-node** (celle que la mémoire attribuait à 26.2). Les
3 versions NeoForge restantes (1.21.11, 26.1.2, 26.2) partagent cette architecture → le travail
ici se réutilisera. Ce n'est PAS un portage mécanique : le cœur (`OutlineLatePass`) doit être
réécrit.

### Ce qui a changé vs 1.21.1
- `ItemRenderer.render(ItemStack, ItemDisplayContext, boolean, PoseStack, MultiBufferSource, int, int, BakedModel)`
  N'EXISTE PLUS. Rendu d'items = `ItemStackRenderState` (préparé par `ItemModelResolver
  .updateForTopItem(...)`) puis `ItemStackRenderState.submit(PoseStack, SubmitNodeCollector, light, overlay, outlineColor)`.
- Rendu d'items utilise **`SubmitNodeCollector`**, pas `MultiBufferSource` (qui existe encore pour
  terrain/chunks). Soumettre de la géométrie custom :
  `collector.submitCustomGeometry(PoseStack, RenderType, (PoseStack.Pose pose, VertexConsumer c) -> {...})`.
  `.order(int)` pour l'ordre de dessin.
- Sprite pour la silhouette : `ItemStackRenderState.pickParticleIcon(RandomSource)` → TextureAtlasSprite
  (remplace `BakedModel.getQuads()[0].getSprite()`).
- `ItemStackRenderState` porte `displayContext` mais PAS l'ItemStack directement → hooker plutôt
  un point qui a le stack.

### Points de hook identifiés
- **1ère personne** : `ItemInHandRenderer.renderItem(LivingEntity, ItemStack, ItemDisplayContext,
  PoseStack, SubmitNodeCollector, int light)` — a stack + contexte + poseStack + collector.
- **Phase main** : `ItemInHandRenderer.renderHandsWithItems(float, PoseStack, SubmitNodeCollector,
  LocalPlayer, int)`.
- **3ème personne** : item tenu par les entités via leur layer (à localiser :
  HumanoidArmorLayer/ItemInHandLayer équivalent qui appelle renderItem/ItemStackRenderState.submit).
- `outlineColor` param de submit() = mécanisme d'outline vanilla (glowing screen-space) — PAS ce
  qu'on veut (l'user a rejeté le style glowing distance-indépendant).

## PLAN DE RÉÉCRITURE (à faire, itératif comme l'original)
1. **OutlineRenderer** : `submitOutline(collector, poseStack, stack, quads)` →
   `collector.submitCustomGeometry(poseStack, hullRenderType(), (pose, consumer) -> drawBoxes(consumer, pose, ...))`.
   hullRenderType = RenderType.create POSITION_COLOR (existe encore). Vertex API : addVertex().setColor() (1.21 style, existe).
2. **Hook item** : mixin sur `ItemInHandRenderer.renderItem` (1ère pers) + le layer 3ème pers.
   Récupérer le sprite via une ItemStackRenderState reconstruite ou `pickParticleIcon`.
3. **OutlineLatePass** : la mécanique de replay différé (MeshData/RenderType.draw/MultiBufferSource
   .immediate) doit passer à submitCustomGeometry + l'ordre de collecte submit-node. Le flush se fait
   via SubmitNodeStorage (à étudier : quand/où, pour caler le fix eau/nuages + entités). PROBABLEMENT
   commencer SIMPLE (juste l'outline via submitCustomGeometry, item devant via .order()) puis itérer
   sur entités/eau/shader/Punchy comme l'original 1.21.1 (~20 itérations).
4. Config/screen/keybind/util/silhouette/trident/shield : portables quasi verbatim (GuiGraphics +
   MultiBufferSource existent encore, EnchantmentHelper.hasAnyEnchantments existe).

## CONCLUSION DE DESIGN (pose vérifiée — règle d'or respectée)
- `LayerRenderState.submit(poseStack, collector, light, overlay, outlineColor)` fait
  `poseStack.pushPose(); this.transform.apply(displayContext.leftHand(), poseStack.last());` PUIS
  soit `specialRenderer.submit(...)` (trident/bouclier) soit `collector.submitItem(poseStack, ...,
  quads, renderType, foilType)`, puis `popPose()`.
- **`ItemTransform.apply()` fait le `translate(-0.5)` EN INTERNE** (branche NO_TRANSFORM) + le
  transform d'affichage. Donc à `submitItem`/après `transform.apply`, la pose est en espace MODÈLE
  final (quads baked 0..1). → pour dessiner la silhouette 0..16 : appliquer **`scale(1/16)`**
  seulement (PAS de -0.5, déjà fait). C'est le delta vs l'ancien ItemRendererMixin (qui faisait
  handleCameraTransforms + translate(-0.5) + scale(1/16) explicitement).
- **Hook retenu** : mixin sur `ItemStackRenderState$LayerRenderState.submit` au TAIL (avant popPose).
  Là : `this.particleIcon` = sprite (silhouette), outer `ItemStackRenderState.this.displayContext` +
  stack stashé (via mixin sur `ItemModelResolver.updateForTopItem` TAIL qui pose un champ duck sur
  la renderState). Soumettre l'outline : `collector.submitCustomGeometry(poseStack (après
  scale 1/16), hullRenderType(), (pose, consumer) -> drawBoxes(consumer, pose, ...))`. Item devant
  via `collector.order(idx)` (ordre de collecte) OU depth. Trident/bouclier = branche
  specialRenderer (hook séparé, cf. BEWLR équivalent).
- OutlineLatePass (replay différé) : à REPENSER dans le monde submit-node (le collector flushe via
  SubmitNodeStorage). Commencer SIMPLE (outline + ordre), itérer entités/eau/shader/Punchy en jeu.

## RENDER TYPE en 1.21.11 (RenderPipeline — confirme "RenderPipeline remplace shaders JSON")
- `RenderType` a bougé dans package `net.minecraft.client.renderer.rendertype`. Création :
  `RenderType.create(String name, RenderType.RenderSetup.builder(pipeline).build())`.
- `RenderPipeline` custom via builder :
  ```
  RenderPipeline HULL = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
      .withLocation("pipeline/custom_glow_hull")
      .withVertexShader("core/position_color").withFragmentShader("core/position_color")
      .withVertexFormat(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS)
      .withBlend(BlendFunction.TRANSLUCENT).withCull(false)
      .withColorWrite(true).withDepthWrite(false).build();
  ```
  depthOnly = pareil mais withColorWrite(false)+withDepthWrite(true). Shaders `core/position_color`
  existent (RenderPipelines l'utilise). **PIÈGE à vérifier au build** : un RenderPipeline custom doit
  probablement être ENREGISTRÉ (NeoForge `RegisterRenderPipelinesEvent` ou équivalent) pour que ses
  shaders compilent — sinon crash au 1er usage.
- **`RenderType.draw(MeshData)` EXISTE ENCORE** → le depth stamp / dessin direct de l'ancien
  OutlineLatePass peut se réutiliser (Tesselator.begin → addVertex → build → renderType.draw(mesh)).
  Le vertex API 1.21 (`addVertex(PoseStack.Pose, x,y,z).setColor(int)`) est identique.

## ÉTAT : DESIGN 100% RÉSOLU (toutes les API mappées), IMPLÉMENTATION = prochaine phase
Toutes les inconnues d'API sont levées (hooks, pose -0.5, submitCustomGeometry, RenderPipeline,
RenderType.create/draw, vertex, enchant). Reste à ÉCRIRE (chantier itératif, sert aussi 26.x) :
1. `client/HullPipelines` : les 2 RenderPipeline + RenderType (+ enregistrement event si requis).
2. Duck interface + `ItemModelResolverMixin` (stash stack) + `ItemStackRenderStateMixin` (bracket
   submit → ThreadLocal) + `SubmitNodeCollectionMixin` (hook submitItem → submitCustomGeometry outline,
   scale 1/16, sprite via quads.get(0).getSprite()).
3. Trident/bouclier : branche specialRenderer (hook séparé).
4. OutlineRenderer : submitOutline via submitCustomGeometry OU renderType.draw. OutlineLatePass :
   commencer SIMPLE (outline + ordre), itérer entités/eau/shader.
5. Supprimer les 4 anciens mixins (ItemRenderer/LevelRenderer/ItemInHandRenderer/GameRenderer) +
   OutlineLatePass ancien. Config/screen/util/silhouette/trident/shield ≈ verbatim (GuiGraphics +
   hasAnyEnchantments existent).

## ✅ PREMIER JET IMPLÉMENTÉ + COMPILE + DÉPLOYÉ (2026-07-18) — À TESTER (shaders OFF d'abord)
Version BASIQUE (valider l'archi submit-node). Fichiers écrits :
- `client/HullRenderTypes` : 2 RenderPipeline (`core/position_color`) + RenderType (createRenderSetup).
- `duck/StackHolder` + `mixin/ItemModelResolverMixin` (stash stack) + `mixin/ItemStackRenderStateMixin`
  (implémente StackHolder + bracket submit → `client/CurrentItem` ThreadLocal) +
  `mixin/SubmitNodeCollectionMixin` (hook submitItem → `OutlineRenderer.submitOutline` via
  `submitCustomGeometry`, sprite = `quads.get(0).sprite()`, scale 1/16).
- `OutlineRenderer.submitOutline(SubmitNodeCollector, poseStack, stack, quads)` réécrit.
- Anciens supprimés : OutlineLatePass, IrisCompat, 4 anciens mixins.

Fixes d'API 1.21.11 trouvés au build : `RenderSetup.builder(p).createRenderSetup()` (pas .build()),
`BakedQuad.sprite()` (record, pas getSprite()), `keyPressed(KeyEvent)` + `event.isPaste/isCopy`,
`net.minecraft.util.Util` (déplacé), `FastColor`→`net.minecraft.util.ARGB`, `guiGraphics.fill(...)`
sans RenderType / `fill(RenderPipelines.GUI_TEXT_HIGHLIGHT,...)`, `KeyMapping.Category` (record +
`event.registerCategory`). Build = JDK 21, NeoGradle (mixins sans refmap, runtime déobfusqué).

### LIMITES du premier jet (à itérer en jeu, comme l'original)
- PAS de trident/bouclier (branche specialRenderer non hookée).
- PAS de late pass : pas de couverture entités, pas de fix eau/nuages, pas de compat Iris/Punchy.
- Item-devant : dépend de l'ordre de collecte submit-node (à vérifier ; sinon `.order()`).
- RISQUE : un RenderPipeline custom pourrait devoir être enregistré (crash au 1er rendu) — à voir au test.
À TESTER : outline sur arme/outil/totem enchanté, alignement (scale 1/16), item devant, menu F7. SHADERS OFF.

## Scaffold
NeoGradle userdev 7.1.38 (comme 1.21.1). Runtime DÉOBFUSQUÉ (official) → mixins SANS refmap, AT en
noms officiels. neoforge.mods.toml (pas mods.toml). Instance test : `Neoforge 1.21.11`.
