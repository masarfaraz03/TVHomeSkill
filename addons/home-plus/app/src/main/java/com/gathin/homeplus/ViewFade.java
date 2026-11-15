package com.gathin.homeplus;

import android.view.View;

/**
 * Fades that touch only alpha, with withLayer for a smooth crossfade. A view's own animate() would cancel the slow
 * zoom and pan running on the same view, so the fade uses a separate ObjectAnimator on alpha.
 */
final class ViewFade {
    private ViewFade() {
    }

    static void in(View v, long ms, Runnable end) {
        fade(v, 1f, ms, end);
    }

    static void out(View v, long ms, Runnable end) {
        fade(v, 0f, ms, end);
    }

    private static void fade(View v, float to, long ms, Runnable end) {
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(v, View.ALPHA, v.getAlpha(), to);
        a.setDuration(ms);
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (end != null) end.run();
            }
        });
        a.start();
    }
}
