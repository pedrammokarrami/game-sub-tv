package app.aigameria.gamesub.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * What the TV remembers: the last code, the recent codes and the subtitle look.
 *
 * The same six colours, three backgrounds and 1..10 size as the phone's Game Sub
 * page, so a line shaped on the phone reads the same way on the TV.
 */
final class TvPrefs {

  static final String[] COLORS = {"#FFFFFF", "#FFE066", "#7CFFB2", "#7EE3FF", "#FFB3D9", "#FFB86B"};
  static final String[] BG_KEYS = {"none", "shade", "box"};
  private static final String STORE = "gamesub-tv";
  private static final String KEY_CODE = "code";
  private static final String KEY_RECENT = "recent";
  private static final String KEY_SCALE = "scale";
  private static final String KEY_COLOR = "color";
  private static final String KEY_BG = "bg";
  private static final String KEY_LINES = "lines";
  private static final String KEY_SPEAK = "speak";
  /** The subtitle's base size on a TV at size 5; the scale moves around it. */
  private static final float BASE_SP = 46f;

  String code = "";
  int scale = 5;
  int color = 0;
  int bg = 1;
  int lines = 2;
  boolean speak = true;

  private static SharedPreferences store(Context context) {
    return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
  }

  static TvPrefs load(Context context) {
    SharedPreferences prefs = store(context);
    TvPrefs look = new TvPrefs();
    look.code = prefs.getString(KEY_CODE, "");
    look.scale = clamp(prefs.getInt(KEY_SCALE, 5), 1, 10);
    look.color = clamp(prefs.getInt(KEY_COLOR, 0), 0, COLORS.length - 1);
    look.bg = clamp(prefs.getInt(KEY_BG, 1), 0, BG_KEYS.length - 1);
    look.lines = clamp(prefs.getInt(KEY_LINES, 2), 1, 3);
    look.speak = prefs.getBoolean(KEY_SPEAK, true);
    return look;
  }

  void save(Context context) {
    store(context)
        .edit()
        .putString(KEY_CODE, code)
        .putInt(KEY_SCALE, scale)
        .putInt(KEY_COLOR, color)
        .putInt(KEY_BG, bg)
        .putInt(KEY_LINES, lines)
        .putBoolean(KEY_SPEAK, speak)
        .apply();
  }

  static List<String> recents(Context context) {
    String raw = store(context).getString(KEY_RECENT, "");
    List<String> list = new ArrayList<>();
    if (raw != null) {
      for (String one : raw.split(",")) {
        if (!one.trim().isEmpty() && !list.contains(one.trim())) list.add(one.trim());
      }
    }
    return list;
  }

  static void remember(Context context, String code) {
    if (code == null || code.isEmpty()) return;
    List<String> list = recents(context);
    list.remove(code);
    list.add(0, code);
    while (list.size() > 4) list.remove(list.size() - 1);
    store(context).edit().putString(KEY_RECENT, join(list)).apply();
  }

  private static String join(List<String> list) {
    StringBuilder builder = new StringBuilder();
    for (String one : list) {
      if (builder.length() > 0) builder.append(',');
      builder.append(one);
    }
    return builder.toString();
  }

  /** The six-character alphabet of the phone page: no 0/O or 1/I. */
  static String normalizeCode(CharSequence raw) {
    StringBuilder builder = new StringBuilder();
    String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    String text = String.valueOf(raw == null ? "" : raw).toUpperCase(Locale.ROOT);
    for (int i = 0; i < text.length() && builder.length() < 6; i += 1) {
      char c = text.charAt(i);
      if (alphabet.indexOf(c) >= 0) builder.append(c);
    }
    return builder.toString();
  }

  static boolean isValidCode(CharSequence raw) {
    return normalizeCode(raw).length() == 6;
  }

  float factor() {
    return 0.6f + (clamp(scale, 1, 10) - 1) * 0.0944f;
  }

  float fontSizeSp() {
    return BASE_SP * factor();
  }

  int colorInt() {
    return Color.parseColor(COLORS[clamp(color, 0, COLORS.length - 1)]);
  }

  /** The background behind the line: none, a dark shade or a solid box. */
  GradientDrawable background(Context context) {
    float density = context.getResources().getDisplayMetrics().density;
    GradientDrawable drawable = new GradientDrawable();
    drawable.setCornerRadius(10f * density);
    if (bg == 1) drawable.setColor(0xCC040405);
    else if (bg == 2) drawable.setColor(0xEE000000);
    else drawable.setColor(Color.TRANSPARENT);
    return drawable;
  }

  /** Applies the look to one subtitle view; `small` renders the source line. */
  void style(Context context, TextView view, boolean small) {
    view.setTextColor(small ? 0x99E9E6DF : colorInt());
    view.setTextSize(TypedValue.COMPLEX_UNIT_SP, small ? 16f : fontSizeSp());
    view.setTypeface(small ? Typeface.SANS_SERIF : Typeface.SERIF);
    view.setGravity(Gravity.CENTER);
    view.setShadowLayer(small ? 0f : 6f, 0f, 2f, 0xAA000000);
    if (small) {
      view.setBackground(null);
    } else {
      view.setBackground(background(context));
      if (bg == 0) view.setPadding(10, 4, 10, 4);
      else view.setPadding((int) (18 * context.getResources().getDisplayMetrics().density), 8,
          (int) (18 * context.getResources().getDisplayMetrics().density), 8);
    }
  }

  /** Right-to-left scripts get their own direction on the line itself. */
  static boolean isRtl(String lang) {
    return Arrays.asList("fa", "ar", "he", "ur", "ps", "sd", "yi", "dv", "ku")
        .contains(String.valueOf(lang).toLowerCase(Locale.ROOT));
  }

  static String bgLabel(Context context, int index) {
    if (index == 0) return context.getString(R.string.bg_none);
    if (index == 2) return context.getString(R.string.bg_box);
    return context.getString(R.string.bg_shade);
  }

  private static int clamp(int value, int min, int max) {
    return Math.min(max, Math.max(min, value));
  }
}
