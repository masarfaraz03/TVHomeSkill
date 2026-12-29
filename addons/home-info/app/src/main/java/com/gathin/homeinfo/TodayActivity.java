package com.gathin.homeinfo;

import android.app.Activity;
import android.database.Cursor;
import android.os.Bundle;
import android.util.TypedValue;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The Today tile: every headline, the rate and the word of the day on one scrolling page. */
public class TodayActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0B1220);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(48);
        list.setPadding(pad, dp(36), pad, dp(36));
        scroll.addView(list);
        setContentView(scroll);

        list.addView(text("Today", 30, 0xFFFFFFFF, false));
        TextView where = text("Prayer times: " + Place.label(this) + "   ›   change location", 18, 0xFF7FD8D2, true);
        where.setOnClickListener(v -> startActivity(new android.content.Intent(this, LocationActivity.class)));
        list.addView(where);
        try (Cursor c = getContentResolver().query(InfoProvider.ITEMS, null, null, null, null)) {
            while (c != null && c.moveToNext()) {
                boolean news = "news".equals(c.getString(0));
                list.addView(text((news ? "•  " : "") + c.getString(1), news ? 18 : 20,
                        news ? 0xE6FFFFFF : 0xFFE9C46A, news));
            }
        }
    }

    /** News lines take focus one by one, so the remote scrolls the page. */
    private TextView text(String s, int sp, int color, boolean focusable) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setPadding(dp(8), dp(10), dp(8), dp(10));
        t.setFocusable(focusable);
        if (focusable) t.setBackgroundResource(android.R.drawable.list_selector_background);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
