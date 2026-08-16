package com.mouba.custom_glow_enchantment_outline.client;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OutlineTracerTest {

    /** Une seule cellule pleine : 4 barres droites + 4 carres de coin convexes. */
    @Test
    void singleCellEmitsFourBarsAndFourCorners() {
        List<OutlineSilhouette.Quad> quads = OutlineTracer.trace(
                1, 1, (col, row) -> true,
                0f, 0f, 1f, 1f,
                0.5f, 0.02f, 7.55f, 8.45f);
        assertEquals(8, quads.size());
    }

    /** Deux cellules voisines : la frontiere interne ne produit aucune barre. */
    @Test
    void adjacentCellsShareNoInnerBar() {
        List<OutlineSilhouette.Quad> quads = OutlineTracer.trace(
                2, 1, (col, row) -> true,
                0f, 0f, 1f, 1f,
                0.5f, 0.02f, 7.55f, 8.45f);
        // 1 barre haute (span fusionne) + 1 barre basse + 1 gauche + 1 droite + 4 coins = 8
        assertEquals(8, quads.size());
    }

    /** Le lisere deborde de `thickness` vers l'exterieur et mord de `inset` vers l'interieur. */
    @Test
    void barGeometryMatchesThicknessAndInset() {
        List<OutlineSilhouette.Quad> quads = OutlineTracer.trace(
                1, 1, (col, row) -> true,
                0f, 0f, 1f, 1f,
                0.5f, 0.02f, 7.55f, 8.45f);
        // La barre du bas : y va de -0.5 (dehors) a +0.02 (dedans), sur toute la largeur.
        assertTrue(quads.stream().anyMatch(q ->
                Math.abs(q.y1() + 0.5f) < 1e-5
                        && Math.abs(q.y2() - 0.02f) < 1e-5
                        && Math.abs(q.x1()) < 1e-5
                        && Math.abs(q.x2() - 1f) < 1e-5));
    }

    /** Les bornes Z sont propagees telles quelles sur chaque quad. */
    @Test
    void zBoundsArePropagated() {
        List<OutlineSilhouette.Quad> quads = OutlineTracer.trace(
                1, 1, (col, row) -> true,
                0f, 0f, 1f, 1f,
                0.5f, 0.02f, -3f, 4f);
        assertTrue(quads.stream().allMatch(q -> q.z1() == -3f && q.z2() == 4f));
    }

    /** Les spans ne fusionnent que sur des cellules CONTIGUES : deux cellules separees par un
     *  trou donnent deux barres distinctes, jamais une barre qui traverse le trou. */
    @Test
    void spansDoNotBridgeGaps() {
        List<OutlineSilhouette.Quad> quads = OutlineTracer.trace(
                3, 1, (col, row) -> col != 1,
                0f, 0f, 1f, 1f,
                0.5f, 0.02f, 7.55f, 8.45f);
        // Aucune barre horizontale ne doit couvrir la cellule du milieu (x de 1 a 2).
        assertTrue(quads.stream().noneMatch(q -> q.x1() < 1.4f && q.x2() > 1.6f));
    }
}
