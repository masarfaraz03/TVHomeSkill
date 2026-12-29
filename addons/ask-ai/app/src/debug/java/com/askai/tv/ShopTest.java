package com.askai.tv;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;

/** Test builds only: pretend buttons for trying Press on (never in the app on the TV). */
public class ShopTest extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setGravity(17);
        for (String s : new String[] {"Watch · $3.99", "Trailer"}) {
            Button x = new Button(this);
            x.setText(s);
            x.setOnClickListener(v -> x.setText("PRESSED"));
            l.addView(x);
        }
        setContentView(l);
    }
}
