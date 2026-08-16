package com.mouba.custom_glow_enchantment_outline.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelProjectionTest {

    private static final float T = 0.5f;

    /** Un item vanilla "generated" : tout tient dans la tranche Z 7.5 - 8.5 (espace modele). */
    @Test
    void flatPaperDollIsDetectedAsFlat() {
        assertTrue(ModelOutline.isFlatSlab(7.5f, 8.5f));
    }

    @Test
    void slabWithFloatingPointNoiseIsStillFlat() {
        assertTrue(ModelOutline.isFlatSlab(7.4999f, 8.5001f));
    }

    /** Un vrai modele 3D deborde de la tranche, d'un cote ou de l'autre. */
    @Test
    void deepModelIsDetectedAs3D() {
        assertFalse(ModelOutline.isFlatSlab(0.0f, 16.0f));
        assertFalse(ModelOutline.isFlatSlab(7.0f, 8.5f));
        assertFalse(ModelOutline.isFlatSlab(7.5f, 9.0f));
    }

    /** Face axis-aligned dans le plan XY, a z = 4, couvrant x 0..2 et y 0..3.
     *  La coque doit deborder de T sur les quatre cotes ET de T de part et d'autre en Z. */
    @Test
    void axisAlignedFaceGrowsOnEverySide() {
        float[] face = {0, 0, 4, 2, 0, 4, 2, 3, 4, 0, 3, 4};
        float[] c = ModelOutline.shellCorners(face, T);
        assertEquals(24, c.length);
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            minX = Math.min(minX, c[i * 3]);
            maxX = Math.max(maxX, c[i * 3]);
            minY = Math.min(minY, c[i * 3 + 1]);
            maxY = Math.max(maxY, c[i * 3 + 1]);
            minZ = Math.min(minZ, c[i * 3 + 2]);
            maxZ = Math.max(maxZ, c[i * 3 + 2]);
        }
        assertEquals(-T, minX, 1e-5f);
        assertEquals(2 + T, maxX, 1e-5f);
        assertEquals(-T, minY, 1e-5f);
        assertEquals(3 + T, maxY, 1e-5f);
        assertEquals(4 - T, minZ, 1e-5f);
        assertEquals(4 + T, maxZ, 1e-5f);
    }

    /** Face tournee a 45 degres autour de Z : la coque doit suivre la ROTATION, donc grandir de T
     *  le long des axes propres de la face -- pas se contenter d'une boite alignee sur les axes. */
    @Test
    void rotatedFaceGrowsAlongItsOwnAxes() {
        float d = (float) (Math.sqrt(2) / 2);
        // carre de cote 2, tourne a 45 deg, centre en (0,0,0), dans le plan XY
        float[] face = {
                -2 * d, 0, 0,
                0, -2 * d, 0,
                2 * d, 0, 0,
                0, 2 * d, 0};
        float[] c = ModelOutline.shellCorners(face, T);
        // Chaque coin s'ecarte du centre le long des diagonales : la demi-diagonale passe de
        // 2d a 2d + 2 * T * d (T sur chacun des deux axes propres, projete sur X).
        float expected = 2 * d + 2 * T * d;
        float maxX = -Float.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            maxX = Math.max(maxX, c[i * 3]);
        }
        assertEquals(expected, maxX, 1e-4f);
    }

    /** L'epaisseur s'applique bien de part et d'autre du plan de la face. */
    @Test
    void shellStraddlesTheFacePlane() {
        float[] face = {0, 0, 8, 4, 0, 8, 4, 4, 8, 0, 4, 8};
        float[] c = ModelOutline.shellCorners(face, T);
        int below = 0;
        int above = 0;
        for (int i = 0; i < 8; i++) {
            if (c[i * 3 + 2] < 8) {
                below++;
            } else {
                above++;
            }
        }
        assertEquals(4, below);
        assertEquals(4, above);
    }

    /** Une face degeneree (aire nulle) n'a pas de plan : elle est ignoree, pas transformee en
     *  coque invisible ou en NaN. */
    @Test
    void degenerateFaceIsSkipped() {
        float[] face = {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1};
        assertNull(ModelOutline.shellCorners(face, T));
    }

    /** La taille de grille se mesure en DISTANCE 2D dans l'espace texel. Un pack qui tourne les
     *  UV d'une face de 90 degres fait varier V le long de la premiere arete au lieu de U : lire
     *  seulement la difference de U effondrait la grille a un seul echantillon, et ce pixel unique
     *  decidait du sort de toute la face. */
    @Test
    void rotatedUvStillSamplesTheWholeFace() {
        assertEquals(8, ModelOutline.texelCount(8.0f));       // UV normaux
        assertEquals(8, ModelOutline.texelCount((float) Math.sqrt(8 * 8)));  // tournes a 90 deg
        assertEquals(6, ModelOutline.texelCount(5.4f));       // arrondi vers le HAUT
    }

    /** Une face plus petite qu'un texel garde un echantillon, jamais zero. */
    @Test
    void subTexelFaceKeepsOneSample() {
        assertEquals(1, ModelOutline.texelCount(0.4f));
        assertEquals(1, ModelOutline.texelCount(0.0f));
    }

    /** Les tranches invisibles ne sont pas entourees : une plaque de 0.05 d'epaisseur (le cas
     *  mushroom_axe de Tactical3D, 1892 faces concernees dans ce seul pack) a quatre aretes en
     *  fil de fer qui recevaient chacune un lisere autour de rien. */
    @Test
    void hairlineFacesAreSkipped() {
        assertTrue(ModelOutline.isSliver(11.05f, 0.05f));
        assertTrue(ModelOutline.isSliver(0.05f, 9.05f));
        assertTrue(ModelOutline.isSliver(0.099f, 16f));
    }

    /** Mais les faces fines LEGITIMES restent tracees : 3D Tools en a 1268 entre 0.10 et 0.5. */
    @Test
    void thinButRealFacesAreKept() {
        assertFalse(ModelOutline.isSliver(0.10f, 16f));
        assertFalse(ModelOutline.isSliver(0.5f, 0.5f));
        assertFalse(ModelOutline.isSliver(16f, 16f));
    }

    /** Les coins 0..3 et 4..7 sont apparies : le coin i et le coin i+4 sont les deux faces
     *  opposees du meme sommet, ce que la convention de Hull exige. */
    @Test
    void cornerPairsShareTheirInPlanePosition() {
        float[] face = {0, 0, 4, 2, 0, 4, 2, 3, 4, 0, 3, 4};
        float[] c = ModelOutline.shellCorners(face, T);
        for (int i = 0; i < 4; i++) {
            assertEquals(c[i * 3], c[(i + 4) * 3], 1e-5f);
            assertEquals(c[i * 3 + 1], c[(i + 4) * 3 + 1], 1e-5f);
        }
    }
}
