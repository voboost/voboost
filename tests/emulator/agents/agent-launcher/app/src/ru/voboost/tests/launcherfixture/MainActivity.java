package ru.voboost.tests.launcherfixture;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import java.util.UUID;

/** Product-test fixture only: one launcher icon and a visibly identifiable activity. */
public final class MainActivity extends Activity {
    private static final String PROCESS = UUID.randomUUID().toString();
    private TextView label;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        label = new TextView(this);
        label.setTextSize(16);
        label.setGravity(android.view.Gravity.CENTER);
        setContentView(label);
        getWindow().getDecorView().addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> render());
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) render();
    }

    private void render() {
        View decor = getWindow().getDecorView();
        if (decor.getWidth() <= 0 || decor.getHeight() <= 0) return;
        Configuration resources = getResources().getConfiguration();
        int[] position = new int[2];
        decor.getLocationOnScreen(position);
        String caption = "Voboost launcher test fixture | process=" + PROCESS
                + " | dpi=" + resources.densityDpi + " | orientation=" + resources.orientation
                + " | locales=" + resources.getLocales().toLanguageTags()
                + " | decor=" + position[0] + "," + position[1] + "," + decor.getWidth() + "," + decor.getHeight();
        if (!caption.contentEquals(label.getText())) label.setText(caption);
    }
}
