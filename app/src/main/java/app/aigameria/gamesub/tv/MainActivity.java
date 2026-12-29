package app.aigameria.gamesub.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The separate Google TV app: it shows Game Sub subtitles on the TV.
 *
 * The phone translates the game; this app joins the same six-character code on
 * the AIGAMERIA relay and draws every line the phone sends, full screen or over
 * another app. Nothing is read or translated here: the TV is the display.
 *
 * Navigated with a remote: the arrows move the focus ring, the centre button
 * activates, Back leaves the subtitles for the pairing screen and then exits.
 */
public class MainActivity extends Activity {

  private TvPrefs look;
  private RelayClient client;
  private TextToSpeech tts;
  private boolean ttsReady;
  private boolean overlayPending;
  private String currentCode = "";
  private final List<LineRenderer.Line> items = new ArrayList<>();

  private FrameLayout root;
  private LinearLayout pairPanel;
  private LinearLayout showPanel;
  private LinearLayout recentRow;
  private LinearLayout linesBox;
  private EditText codeInput;
  private TextView pairStatus;
  private TextView statusPill;
  private TextView sizeUp;
  private TextView sizeDown;
  private TextView colourButton;
  private TextView bgButton;
  private TextView linesButton;
  private TextView speakButton;

  @Override
  protected void onCreate(Bundle saved) {
    super.onCreate(saved);
    look = TvPrefs.load(this);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    setContentView(buildUi());
    if (Build.VERSION.SDK_INT >= 33) {
      requestPermissions(new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, 7);
    }
    tts = new TextToSpeech(this, status -> ttsReady = status == TextToSpeech.SUCCESS);
    showPair();
  }

  /* ---------- the two screens ---------- */

  private View buildUi() {
    root = new FrameLayout(this);
    root.setBackgroundColor(0xFF040405);

    pairPanel = new LinearLayout(this);
    pairPanel.setOrientation(LinearLayout.VERTICAL);
    pairPanel.setGravity(Gravity.CENTER);
    pairPanel.setPadding(dp(48), dp(28), dp(48), dp(28));

    TextView brand = new TextView(this);
    brand.setText(R.string.brand);
    brand.setTextColor(0xFFE9E6DF);
    brand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f);
    brand.setTypeface(Typeface.SANS_SERIF, Typeface.BOLD);
    brand.setLetterSpacing(0.16f);
    brand.setGravity(Gravity.CENTER);
    pairPanel.addView(brand);

    TextView hint = new TextView(this);
    hint.setText(R.string.pair_hint);
    hint.setTextColor(0xFF9A9890);
    hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
    hint.setGravity(Gravity.CENTER);
    hint.setPadding(0, dp(12), 0, dp(22));
    pairPanel.addView(hint);

    codeInput = new EditText(this);
    codeInput.setHint(R.string.code_hint);
    codeInput.setHintTextColor(0x669A9890);
    codeInput.setTextColor(0xFFFFFFFF);
    codeInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f);
    codeInput.setTypeface(Typeface.MONOSPACE);
    codeInput.setLetterSpacing(0.28f);
    codeInput.setGravity(Gravity.CENTER);
    codeInput.setSingleLine(true);
    codeInput.setInputType(InputType.TYPE_CLASS_TEXT
        | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    codeInput.setFilters(new InputFilter[] {new InputFilter.AllCaps(), new InputFilter.LengthFilter(6)});
    codeInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    codeInput.setOnEditorActionListener((view, action, event) -> {
      connect(codeInput.getText());
      return true;
    });
    LinearLayout.LayoutParams inputParams =
        new LinearLayout.LayoutParams(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT);
    inputParams.bottomMargin = dp(18);
    pairPanel.addView(codeInput, inputParams);

    TextView connect = button(getString(R.string.connect), true, () -> connect(codeInput.getText()));
    pairPanel.addView(connect);

    TextView recentTitle = new TextView(this);
    recentTitle.setText(R.string.recent_title);
    recentTitle.setTextColor(0xFF9A9890);
    recentTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
    recentTitle.setGravity(Gravity.CENTER);
    recentTitle.setPadding(0, dp(22), 0, dp(8));
    pairPanel.addView(recentTitle);

    recentRow = new LinearLayout(this);
    recentRow.setOrientation(LinearLayout.HORIZONTAL);
    recentRow.setGravity(Gravity.CENTER);
    pairPanel.addView(recentRow);

    pairStatus = new TextView(this);
    pairStatus.setText(R.string.status_idle);
    pairStatus.setTextColor(0xFF9A9890);
    pairStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
    pairStatus.setGravity(Gravity.CENTER);
    pairStatus.setPadding(0, dp(16), 0, 0);
    pairPanel.addView(pairStatus);

    root.addView(pairPanel, new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

    showPanel = new LinearLayout(this);
    showPanel.setOrientation(LinearLayout.VERTICAL);
    showPanel.setPadding(dp(36), dp(18), dp(36), dp(14));

    LinearLayout topRow = new LinearLayout(this);
    topRow.setOrientation(LinearLayout.HORIZONTAL);
    topRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView smallBrand = new TextView(this);
    smallBrand.setText(R.string.brand);
    smallBrand.setTextColor(0x669A9890);
    smallBrand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
    smallBrand.setLetterSpacing(0.16f);
    topRow.addView(smallBrand, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    statusPill = new TextView(this);
    statusPill.setText(R.string.status_connecting);
    statusPill.setTextColor(0xFFFFB86B);
    statusPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
    statusPill.setPadding(dp(12), dp(4), dp(12), dp(4));
    GradientDrawable pill = new GradientDrawable();
    pill.setCornerRadius(dp(999));
    pill.setColor(0x22000000);
    pill.setStroke(dp(1), 0x33E9E6DF);
    statusPill.setBackground(pill);
    topRow.addView(statusPill);
    showPanel.addView(topRow);

    linesBox = new LinearLayout(this);
    linesBox.setOrientation(LinearLayout.VERTICAL);
    linesBox.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    LinearLayout.LayoutParams linesParams =
        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
    linesParams.topMargin = dp(10);
    linesParams.bottomMargin = dp(10);
    showPanel.addView(linesBox, linesParams);

    LinearLayout controls = new LinearLayout(this);
    controls.setOrientation(LinearLayout.HORIZONTAL);
    controls.setGravity(Gravity.CENTER);
    sizeDown = button(getString(R.string.size_down), false, () -> changeSize(-1));
    controls.addView(sizeDown);
    sizeUp = button(getString(R.string.size_up), false, () -> changeSize(1));
    controls.addView(sizeUp);
    colourButton = button(getString(R.string.colour), false, this::cycleColour);
    controls.addView(colourButton);
    bgButton = button(getString(R.string.background), false, this::cycleBackground);
    controls.addView(bgButton);
    linesButton = button(getString(R.string.lines), false, this::cycleLines);
    controls.addView(linesButton);
    speakButton = button(getString(R.string.speak_on), false, this::toggleSpeak);
    controls.addView(speakButton);
    controls.addView(button(getString(R.string.overlay), false, this::switchToOverlay));
    controls.addView(button(getString(R.string.new_code), false, this::showPair));
    showPanel.addView(controls);

    root.addView(showPanel, new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    return root;
  }

  private void showPair() {
    stopRelay();
    showPanel.setVisibility(View.GONE);
    pairPanel.setVisibility(View.VISIBLE);
    fillRecents();
    if (look.code != null && !look.code.isEmpty()) {
      codeInput.setText(look.code);
      codeInput.setSelection(codeInput.getText().length());
    }
    pairStatus.setText(R.string.status_idle);
    pairStatus.setTextColor(0xFF9A9890);
    codeInput.requestFocus();
    if (codeInput.getText().length() == 6) codeInput.post(this::openKeyboardIfTouchless);
  }

  private void openKeyboardIfTouchless() {
    // On a TV a focused EditText waits for the centre button to open its keyboard;
    // showing it straight away saves one press on the remote.
    try {
      InputMethodManager keyboard = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
      if (keyboard != null) keyboard.showSoftInput(codeInput, InputMethodManager.SHOW_IMPLICIT);
    } catch (Exception ignored) {
      /* a remote without a keyboard still types digits and letters */
    }
  }

  private void fillRecents() {
    recentRow.removeAllViews();
    List<String> recents = TvPrefs.recents(this);
    if (recents.isEmpty()) {
      recentRow.setVisibility(View.GONE);
      return;
    }
    recentRow.setVisibility(View.VISIBLE);
    for (String code : recents) {
      TextView chip = button(code, false, () -> {
        codeInput.setText(code);
        codeInput.setSelection(codeInput.getText().length());
        connect(code);
      });
      LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      params.leftMargin = dp(4);
      params.rightMargin = dp(4);
      recentRow.addView(chip, params);
    }
  }

  /* ---------- joining a session ---------- */

  private void connect(CharSequence raw) {
    String code = TvPrefs.normalizeCode(raw);
    if (code.length() != 6) {
      pairStatus.setText(R.string.bad_code);
      pairStatus.setTextColor(0xFFD9232D);
      return;
    }
    try {
      InputMethodManager keyboard = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
      if (keyboard != null) keyboard.hideSoftInputFromWindow(codeInput.getWindowToken(), 0);
    } catch (Exception ignored) {
      /* the keyboard is already gone */
    }
    currentCode = code;
    look.code = code;
    look.save(this);
    TvPrefs.remember(this, code);
    items.clear();
    LineRenderer.render(this, linesBox, items, look);
    openShow();
    startRelay(code);
  }

  private void openShow() {
    pairPanel.setVisibility(View.GONE);
    showPanel.setVisibility(View.VISIBLE);
    refreshControls();
    statusPill.setText(R.string.status_connecting);
    statusPill.setTextColor(0xFFFFB86B);
    sizeDown.requestFocus();
  }

  private void startRelay(String code) {
    stopRelay();
    client = new RelayClient(code, new RelayClient.Listener() {
      @Override
      public void onStatus(String status) {
        if (status.equals("on")) {
          statusPill.setText(items.isEmpty() ? R.string.status_waiting : R.string.status_on);
          statusPill.setTextColor(0xFF7CFFB2);
        } else if (status.equals("retry")) {
          statusPill.setText(R.string.status_retry);
          statusPill.setTextColor(0xFFFFB86B);
        } else if (status.equals("connecting")) {
          statusPill.setText(R.string.status_connecting);
          statusPill.setTextColor(0xFFFFB86B);
        } else {
          statusPill.setText(R.string.status_off);
          statusPill.setTextColor(0xFF9A9890);
        }
      }

      @Override
      public void onLine(String source, String target, String lang) {
        LineRenderer.add(items, source, target, lang);
        LineRenderer.render(MainActivity.this, linesBox, items, look);
        statusPill.setText(R.string.status_on);
        statusPill.setTextColor(0xFF7CFFB2);
        speak(target, lang);
      }
    });
    client.start();
  }

  private void stopRelay() {
    if (client != null) {
      client.stop();
      client = null;
    }
  }

  /* ---------- the look and the voice ---------- */

  private void changeSize(int step) {
    look.scale = Math.min(10, Math.max(1, look.scale + step));
    look.save(this);
    refreshControls();
    LineRenderer.render(this, linesBox, items, look);
  }

  private void cycleColour() {
    look.color = (look.color + 1) % TvPrefs.COLORS.length;
    look.save(this);
    refreshControls();
    LineRenderer.render(this, linesBox, items, look);
  }

  private void cycleBackground() {
    look.bg = (look.bg + 1) % TvPrefs.BG_KEYS.length;
    look.save(this);
    refreshControls();
    LineRenderer.render(this, linesBox, items, look);
  }

  private void cycleLines() {
    look.lines = (look.lines % 3) + 1;
    look.save(this);
    refreshControls();
    LineRenderer.render(this, linesBox, items, look);
  }

  private void toggleSpeak() {
    look.speak = !look.speak;
    look.save(this);
    refreshControls();
  }

  private void refreshControls() {
    colourButton.setText(getString(R.string.colour) + " " + (look.color + 1) + "/" + TvPrefs.COLORS.length);
    colourButton.setTextColor(look.colorInt());
    bgButton.setText(getString(R.string.background) + ": " + TvPrefs.bgLabel(this, look.bg));
    linesButton.setText(getString(R.string.lines) + ": " + look.lines);
    speakButton.setText(look.speak ? R.string.speak_on : R.string.speak_off);
  }

  private void speak(String text, String lang) {
    if (!look.speak || !ttsReady || text == null || text.trim().isEmpty()) return;
    try {
      Locale locale = Locale.forLanguageTag(String.valueOf(lang));
      int available = tts.setLanguage(locale);
      if (available == TextToSpeech.LANG_MISSING_DATA || available == TextToSpeech.LANG_NOT_SUPPORTED) return;
      tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "gamesub-tv");
    } catch (Exception ignored) {
      /* a TV with no voice still shows the line */
    }
  }

  /* ---------- subtitles over the game ---------- */

  private void switchToOverlay() {
    if (currentCode == null || currentCode.isEmpty()) return;
    if (!Settings.canDrawOverlays(this)) {
      overlayPending = true;
      try {
        startActivity(new Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:" + getPackageName())));
      } catch (Exception error) {
        pairStatus.setText(R.string.overlay_note);
      }
      return;
    }
    Intent service = new Intent(this, OverlayService.class).putExtra(OverlayService.EXTRA_CODE, currentCode);
    if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
    else startService(service);
    finish();
  }

  @Override
  protected void onResume() {
    super.onResume();
    if (overlayPending) {
      overlayPending = false;
      if (Settings.canDrawOverlays(this) && currentCode != null && !currentCode.isEmpty()) switchToOverlay();
    }
  }

  @Override
  public void onBackPressed() {
    if (showPanel.getVisibility() == View.VISIBLE) {
      showPair();
      return;
    }
    super.onBackPressed();
  }

  @Override
  protected void onDestroy() {
    stopRelay();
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

  /* ---------- small view helpers ---------- */

  private TextView button(String label, boolean primary, Runnable action) {
    TextView view = new TextView(this);
    view.setText(label);
    view.setTextColor(0xFFFFFFFF);
    view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
    view.setGravity(Gravity.CENTER);
    view.setPadding(dp(18), dp(12), dp(18), dp(12));
    view.setFocusable(true);
    view.setClickable(true);
    GradientDrawable normal = new GradientDrawable();
    normal.setCornerRadius(dp(16));
    normal.setColor(primary ? 0xFFD9232D : 0x1FE9E6DF);
    if (!primary) normal.setStroke(dp(1), 0x33E9E6DF);
    GradientDrawable focused = new GradientDrawable();
    focused.setCornerRadius(dp(16));
    focused.setColor(primary ? 0xFFFF3340 : 0x44E9E6DF);
    focused.setStroke(dp(2), 0xFFFFE066);
    view.setBackground(normal);
    view.setOnFocusChangeListener((v, hasFocus) -> v.setBackground(hasFocus ? focused : normal));
    view.setOnClickListener(v -> action.run());
    return view;
  }

  private int dp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }
}
