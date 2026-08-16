package com.mouba.custom_glow_enchantment_outline.client;

import com.mojang.blaze3d.vertex.PoseStack;

/** Guards the extra first-person item submit from re-entering the outline capture mixins. */
public final class HandReplay {

    private static boolean replaying;

    private HandReplay() {
    }

    public static boolean isReplaying() {
        return replaying;
    }

    public static void run(Runnable action) {
        boolean previous = replaying;
        replaying = true;
        try {
            action.run();
        } finally {
            replaying = previous;
        }
    }

    /** Copies the exact submitted model pose for the final foreground repaint. */
    public static PoseStack repaintPose(PoseStack source) {
        PoseStack result = new PoseStack();
        result.last().pose().set(source.last().pose());
        result.last().normal().set(source.last().normal());
        return result;
    }
}
