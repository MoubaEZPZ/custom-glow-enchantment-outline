package com.mouba.custom_glow_enchantment_outline.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DensityTest {

    @Test
    void vanillaResolutionIsNeutral() {
        assertEquals(1.0f, OutlineSilhouette.densityFactor(16), 1e-6f);
    }

    @Test
    void factorFollowsResolution() {
        assertEquals(2.0f, OutlineSilhouette.densityFactor(32), 1e-6f);
        assertEquals(4.0f, OutlineSilhouette.densityFactor(64), 1e-6f);
        assertEquals(8.0f, OutlineSilhouette.densityFactor(128), 1e-6f);
        assertEquals(16.0f, OutlineSilhouette.densityFactor(256), 1e-6f);
    }

    @Test
    void factorIsCappedAtSixteen() {
        assertEquals(16.0f, OutlineSilhouette.densityFactor(512), 1e-6f);
        assertEquals(16.0f, OutlineSilhouette.densityFactor(1024), 1e-6f);
    }

    /** Pas de borne basse : borner a 1 rendrait le lisere DEUX FOIS trop epais en 8x, puisque le
     *  facteur est ensuite multiplie par unitX = 16 / largeur. */
    @Test
    void lowResolutionIsNotClamped() {
        assertEquals(0.5f, OutlineSilhouette.densityFactor(8), 1e-6f);
    }

    /** Effet net recherche : l'epaisseur finale, en unites de modele, est constante jusqu'a 256x. */
    @Test
    void effectiveThicknessIsConstantAcrossResolutions() {
        float tier = 0.5f;
        for (int width : new int[]{8, 16, 32, 64, 128, 256}) {
            float unitX = 16.0f / width;
            assertEquals(tier, tier * OutlineSilhouette.densityFactor(width) * unitX, 1e-5f,
                    "largeur " + width);
        }
    }

    /** Au-dela de 256x le plafond reprend la main : le lisere redevient plus fin, c'est assume. */
    @Test
    void beyondTheCapTheRimThinsOutAgain() {
        float tier = 0.5f;
        float unitX = 16.0f / 512;
        assertEquals(tier / 2f, tier * OutlineSilhouette.densityFactor(512) * unitX, 1e-5f);
    }
}
