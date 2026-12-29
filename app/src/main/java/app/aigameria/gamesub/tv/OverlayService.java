package app.aigameria.gamesub.tv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Draws the Game Sub subtitle lines over whatever is on the TV.
 *
 * The phone translates the game; this foreground service keeps the relay open
 * and puts the same lines in a small window over the top of the screen, so the
 * player can open the game app (or leave the TV on the console input) and still
 * read the subtitles. The notification's Stop action closes it.
 */
public class OverlayService extends Service {

  public static final String ACTION_STOP = "app.aigameria.gamesub.tv.action.STOP";
  public static final String EXTRA_CODE = "code";

  private static final String CHANNEL = "gamesub-tv-overlay";
  private static final int NOTIFY_ID = 11;

  private RelayClient client;
  private WindowManager windows;
  private LinearLayout box;
  private TvPrefs look;
  private TextToSpeech tts;
  private boolean ttsReady;
  private final List<LineRenderer.Line> items = new ArrayList<>();

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    if (intent != null && ACTION_STOP.equals(intent.getAction())) {
      stopSelf();
      return START_NOT_STICKY;
    }
    String code = intent != null ? intent.getStringExtra(EXTRA_CODE) : null;
    if (code == null || !TvPrefs.isValidCode(code)) code = TvPrefs.load(this).code;
    if (code == null || !TvPrefs.isValidCode(code)) {
      stopSelf();
      return START_NOT_STICKY;
    }
    final String session = TvPrefs.normalizeCode(code);
    look = TvPrefs.load(this);
    startForegroundNow(session);

    if (!Settings.canDrawOverlays(this)) {
      stopSelf();
      return START_NOT_STICKY;
    }

    if (tts == null) {
      tts = new TextToSpeech(this, status -> ttsReady = status == TextToSpeech.SUCCESS);
    }
    buildOverlay();
    items.clear();
    if (client != null) client.stop();
    client = new RelayClient(session, new RelayClient.Listener() {
      @Override
      public void onStatus(String status) {
        updateNotice(session, status);
      }

      @Override
      public void onLine(String source, String target, String lang) {
        look = TvPrefs.load(OverlayService.this);
        LineRenderer.add(items, source, target, lang);
        LineRenderer.render(OverlayService.this, box, items, look);
        speak(target, lang);
      }
    });
    client.start();
    return START_STICKY;
  }

  private void buildOverlay() {
    if (box != null) return;
    windows = (WindowManager) getSystemService(WINDOW_SERVICE);
    if (windows == null) return;
    DisplayMetrics metrics = new DisplayMetrics();
    windows.getDefaultDisplay().getRealMetrics(metrics);

    box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);

    WindowManager.LayoutParams params = new WindowManager.LayoutParams(
        (int) (metrics.widthPixels * 0.92),
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT);
    params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
    params.y = (int) (metrics.heightPixels * 0.07);
    try {
      windows.addView(box, params);
    } catch (Exception error) {
      box = null;
    }
  }

  private void startForegroundNow(String code) {
    NotificationManager manager = getSystemService(NotificationManager.class);
    if (manager != null) {
      manager.createNotificationChannel(
          new NotificationChannel(CHANNEL, getString(R.string.overlay_channel), NotificationManager.IMPORTANCE_LOW));
    }
    Intent stop = new Intent(this, OverlayService.class).setAction(ACTION_STOP);
    PendingIntent stopIntent =
        PendingIntent.getService(this, 2, stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    PendingIntent openIntent =
        PendingIntent.getActivity(this, 3, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    Notification notification =
        new Notification.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.overlay_notice, code))
            .setSmallIcon(R.drawable.ic_tv_icon)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(new Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_tv_icon),
                getString(R.string.overlay_stop),
                stopIntent).build())
            .build();
    if (Build.VERSION.SDK_INT >= 34) {
      startForeground(NOTIFY_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
    } else {
      startForeground(NOTIFY_ID, notification);
    }
  }

  private void updateNotice(String code, String status) {
    NotificationManager manager = getSystemService(NotificationManager.class);
    if (manager == null) return;
    String line = status.equals("on") ? "connected" : status.equals("retry") ? "reconnecting" : status;
    Notification.Builder builder = new Notification.Builder(this, CHANNEL)
        .setContentTitle(getString(R.string.app_name))
        .setContentText(getString(R.string.overlay_notice, code) + " · " + line)
        .setSmallIcon(R.drawable.ic_tv_icon)
        .setOngoing(true);
    manager.notify(NOTIFY_ID, builder.build());
  }

  private void speak(String text, String lang) {
    if (look == null || !look.speak || !ttsReady || text == null || text.trim().isEmpty()) return;
    try {
      int available = tts.setLanguage(Locale.forLanguageTag(String.valueOf(lang)));
      if (available == TextToSpeech.LANG_MISSING_DATA || available == TextToSpeech.LANG_NOT_SUPPORTED) return;
      tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "gamesub-tv-overlay");
    } catch (Exception ignored) {
      /* no voice: the line still shows */
    }
  }

  @Override
  public void onDestroy() {
    if (client != null) {
      client.stop();
      client = null;
    }
    if (windows != null && box != null) {
      try {
        windows.removeView(box);
      } catch (Exception ignored) {
        /* already gone */
      }
    }
    box = null;
    if (tts != null) {
      try {
        tts.stop();
        tts.shutdown();
      } catch (Exception ignored) {
        /* already gone */
      }
      tts = null;
    }
    super.onDestroy();
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }
}
