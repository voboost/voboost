package ru.voboost.tests.mediafixture;

import android.content.Intent;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser.MediaItem;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.ResultReceiver;
import android.service.media.MediaBrowserService;
import android.view.KeyEvent;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.List;

/** Framework Media1 source for the OEM browser, with locally generated metadata. */
public final class MediaBrowser extends MediaBrowserService {
    private static final String ROOT = "fixture-catalog";
    static final String ARTWORK = "fixture.play.artwork";
    static final String PLAIN = "fixture.play.plain";
    static final String END = "fixture.end";
    static final String JOURNAL = "fixture.callbacks";
    static final String SEQUENCE = "fixture.callback.sequence";
    private final ArrayDeque<String> callbacks = new ArrayDeque<>();
    private MediaSession session;
    private long sequence;

    @Override public void onCreate() {
        super.onCreate();
        session = new MediaSession(this, "VoboostMediaFixture");
        session.setPlaybackToLocal(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { record("transport:play"); state(PlaybackState.STATE_PLAYING); }
            @Override public void onPause() { record("transport:pause"); state(PlaybackState.STATE_PAUSED); }
            @Override public void onStop() { record("transport:stop"); state(PlaybackState.STATE_STOPPED); }
            @Override public void onSkipToNext() { record("transport:next"); }
            @Override public void onSkipToPrevious() { record("transport:previous"); }
            @Override public void onPlayFromMediaId(String id, Bundle extras) {
                if (!getPackageName().equals(id)) return;
                record("transport:play-from-id");
                state(PlaybackState.STATE_PLAYING);
            }
            @Override public boolean onMediaButtonEvent(Intent intent) {
                KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (key != null) record("media-key:" + key.getKeyCode() + ":" + key.getAction());
                return super.onMediaButtonEvent(intent);
            }
            @Override public void onCommand(String command, Bundle extras, ResultReceiver reply) {
                if (!getPackageName().equals(session.getCurrentControllerInfo().getPackageName())) return;
                switch (command) {
                    case ARTWORK:
                    case PLAIN:
                        play(command.equals(ARTWORK));
                        break;
                    case END:
                        state(PlaybackState.STATE_STOPPED);
                        session.setActive(false);
                        break;
                    default:
                        break;
                }
            }
        });
        metadata(false);
        publishJournal();
        state(PlaybackState.STATE_PAUSED);
        setSessionToken(session.getSessionToken());
        session.setActive(true);
    }

    @Override public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle hints) {
        return new BrowserRoot(ROOT, null);
    }

    @Override public void onLoadChildren(String parentId, Result<List<MediaItem>> result) {
        if (!ROOT.equals(parentId)) {
            result.sendResult(Collections.emptyList());
            return;
        }
        MediaDescription description = new MediaDescription.Builder()
                .setMediaId(getPackageName()).setTitle(title(false)).build();
        result.sendResult(Collections.singletonList(new MediaItem(description, MediaItem.FLAG_PLAYABLE)));
    }

    @Override public void onDestroy() {
        session.release();
        super.onDestroy();
    }

    private String title(boolean artwork) {
        return getApplicationInfo().loadLabel(getPackageManager()) + (artwork ? " — artwork track" : " — plain track");
    }

    private void play(boolean artwork) {
        metadata(artwork);
        state(PlaybackState.STATE_PLAYING);
        session.setActive(true);
    }

    private void metadata(boolean artwork) {
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, getPackageName() + (artwork ? ".artwork" : ".plain"))
                .putString(MediaMetadata.METADATA_KEY_TITLE, title(artwork))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Voboost Fixture");
        if (artwork) {
            int[] pixels = new int[64 * 64];
            for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
                pixels[y * 64 + x] = (x < 32) == (y < 32) ? 0xff13eb88 : 0xffbc21d7;
            }
            metadata.putBitmap(MediaMetadata.METADATA_KEY_ART,
                    Bitmap.createBitmap(pixels, 64, 64, Bitmap.Config.ARGB_8888));
        }
        session.setMetadata(metadata.build());
    }

    private void record(String callback) {
        if (callbacks.size() == 12) callbacks.removeFirst();
        callbacks.addLast(++sequence + " " + callback);
        publishJournal();
    }

    private void publishJournal() {
        Bundle extras = new Bundle();
        extras.putLong(SEQUENCE, sequence);
        extras.putString(JOURNAL, String.join("\n", callbacks));
        session.setExtras(extras);
    }

    private void state(int value) {
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP
                        | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(value, 0, value == PlaybackState.STATE_PLAYING ? 1f : 0f).build());
    }
}
