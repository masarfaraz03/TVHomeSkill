package com.gathin.homeplus;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/**
 * The futuristic layer between the pictures and the cards: a faint cyan grid. Drawn once
 * (nothing here animates, so it costs nothing after the first frame); the sweeping scan line is a separate view.
 */
public class HudView extends View {
    private final Paint grid = new Paint(), bracket = new Paint(), glow = new Paint();
    private final float d;

    public HudView(Context c, AttributeSet a) {
        super(c, a);
        d = getResources().getDisplayMetrics().density;
        grid.setColor(0x0D22D3EE);
        grid.setStrokeWidth(1);
        bracket.setColor(0xB322D3EE);
        bracket.setStrokeWidth(2 * d);
        bracket.setStrokeCap(Paint.Cap.ROUND);
        glow.setColor(0x3322D3EE);
        glow.setStrokeWidth(6 * d);
        glow.setStrokeCap(Paint.Cap.ROUND);
        setWillNotDraw(false);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float step = 48 * d;
        for (float x = step; x < w; x += step) c.drawLine(x, 0, x, h, grid);
        for (float y = step; y < h; y += step) c.drawLine(0, y, w, y, grid);
    }
}
