package ru.voboost.tests.mediafixture;

import android.app.Activity;
import android.content.ComponentName;
import android.media.AudioAttributes;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Visible evidence that the OEM source row opened the correct package. */
public final class MediaActivity extends Activity {
    private android.media.browse.MediaBrowser browser;
    private MediaController controller;
    private TextView observation;
    private TextView sessionReadback;
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onExtrasChanged(Bundle extras) { refresh(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { refresh(); }
        @Override public void onPlaybackStateChanged(PlaybackState playback) { refresh(); }
        @Override public void onAudioInfoChanged(MediaController.PlaybackInfo info) { refresh(); }
        @Override public void onSessionDestroyed() { unavailable(); }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView title = new TextView(this);
        title.setText(getApplicationInfo().loadLabel(getPackageManager()) + " — playback screen");
        title.setTextSize(28);
        title.setGravity(Gravity.CENTER);
        panel.addView(title);
        addControl(panel, "Play artwork track", MediaBrowser.ARTWORK);
        addControl(panel, "Play plain track", MediaBrowser.PLAIN);
        addControl(panel, "End session", MediaBrowser.END);
        observation = new TextView(this);
        observation.setText("Session connecting");
        panel.addView(observation);
        sessionReadback = new TextView(this);
        panel.addView(sessionReadback);
        setContentView(panel);

        browser = new android.media.browse.MediaBrowser(this, new ComponentName(this, MediaBrowser.class),
                new android.media.browse.MediaBrowser.ConnectionCallback() {
                    @Override public void onConnected() {
                        releaseController();
                        controller = new MediaController(MediaActivity.this, browser.getSessionToken());
                        controller.registerCallback(callback);
                        refresh();
                    }
                    @Override public void onConnectionSuspended() { unavailable(); }
                    @Override public void onConnectionFailed() { unavailable(); }
                }, null);
        browser.connect();
    }

    @Override protected void onDestroy() {
        releaseController();
        browser.disconnect();
        super.onDestroy();
    }

    private void addControl(LinearLayout panel, String label, String command) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setOnClickListener(view -> {
            if (controller != null) controller.sendCommand(command, null, null);
        });
        panel.addView(button);
    }

    private void unavailable() {
        releaseController();
        observation.setText("Session disconnected");
        sessionReadback.setText("");
    }

    private void releaseController() {
        if (controller != null) controller.unregisterCallback(callback);
        controller = null;
    }

    private void refresh() {
        if (controller == null) return;
        MediaMetadata metadata = controller.getMetadata();
        PlaybackState playback = controller.getPlaybackState();
        MediaController.PlaybackInfo audio = controller.getPlaybackInfo();
        AudioAttributes attributes = audio == null ? null : audio.getAudioAttributes();
        if (metadata == null || playback == null || attributes == null) {
            sessionReadback.setText("");
        } else {
            sessionReadback.setText("Session " + controller.getPackageName()
                    + " | " + metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
                    + " | " + metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    + " | usage=" + attributes.getUsage() + " | state=" + playback.getState());
        }
        Bundle extras = controller.getExtras();
        if (metadata == null || playback == null || extras == null) {
            observation.setText("Session observation incomplete");
            return;
        }
        observation.setText("Track " + metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
                + "\nState " + playback.getState()
                + "\nCallback sequence " + extras.getLong(MediaBrowser.SEQUENCE)
                + "\n" + extras.getString(MediaBrowser.JOURNAL));
    }
}
