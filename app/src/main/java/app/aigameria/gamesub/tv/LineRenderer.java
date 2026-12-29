package app.aigameria.gamesub.tv;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the lines the phone sent: the newest at the bottom, each with its
 * original above it, up to as many lines as the player chose on the TV.
 */
final class LineRenderer {

  static final class Line {
    final String source;
    final String target;
    final String lang;

    Line(String source, String target, String lang) {
      this.source = source == null ? "" : source;
      this.target = target == null ? "" : target;
      this.lang = lang == null || lang.isEmpty() ? "fa" : lang;
    }
  }

  private LineRenderer() {
  }

  static void add(List<Line> lines, String source, String target, String lang) {
    lines.add(new Line(source, target, lang));
    while (lines.size() > 3) lines.remove(0);
  }

  /** Rebuilds the box with the newest lines in the chosen look. */
  static void render(Context context, LinearLayout box, List<Line> lines, TvPrefs look) {
    if (box == null) return;
    box.removeAllViews();
    int show = Math.max(1, Math.min(3, look.lines));
    List<Line> visible = new ArrayList<>(lines);
    while (visible.size() > show) visible.remove(0);
    float density = context.getResources().getDisplayMetrics().density;
    for (int i = 0; i < visible.size(); i += 1) {
      Line line = visible.get(i);
      boolean newest = i == visible.size() - 1;

      if (line.source.trim().length() > 0 && look.bg != 0) {
        TextView source = new TextView(context);
        look.style(context, source, true);
        source.setText(line.source);
        source.setTextDirection(TvPrefs.isRtl(line.lang) ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        source.setAlpha(newest ? 0.85f : 0.55f);
        source.setPadding(0, 0, 0, (int) (2 * density));
        box.addView(source, matchWrap());
      }

      TextView target = new TextView(context);
      look.style(context, target, false);
      target.setText(line.target);
      target.setTextDirection(TvPrefs.isRtl(line.lang) ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
      target.setAlpha(newest ? 1f : 0.72f);
      target.setMaxLines(3);
      LinearLayout.LayoutParams params = matchWrap();
      params.topMargin = (int) (4 * density);
      box.addView(target, params);
    }
  }

  private static LinearLayout.LayoutParams matchWrap() {
    return new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
  }
}
