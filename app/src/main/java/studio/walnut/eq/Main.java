package studio.walnut.eq;
import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.media.audiofx.AudioEffect;
import android.net.Uri;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import static studio.walnut.eq.Tone.*;

public class Main extends Activity {
    static final int BG = 0xff101112, CARD = 0xff1a1c1e, SUB = 0xff292b2e, WHITE = 0xfff8f3eb,
                     MUTED = 0xffb1b2b4, GOLD = 0xffefba86, MINT = 0xff81dfc7;
    static final int W = -2, FULL = -1;
    SharedPreferences prefs;
    LinearLayout column, source, seekrow, actions, depthRow;
    final TextView[] models = new TextView[3];
    TextView headphone, variantInfo, compare;
    Dialog comparison;
    TextView title, detail, power, action, alt, adapt, manual, depthLabel, profile, profileSub, foam, badge,
            legend, readout, time, reset, route, summary, stop;
    SeekBar depth, seek;
    Bank bank;
    boolean seeking;
    int panel;
    String pkg;
    Handler h = new Handler(Looper.getMainLooper());
    static final String[] ROUTES = {"Авто", "Сеанс плеера", "Общий выход"};
    static String format(float v) {
        return Math.abs(v) < .05 ? "0.0" : String.format(Locale.US, "%+.1f", v).replace('-', '−');
    }
    int d(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
    LinearLayout box(boolean horizontal) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(horizontal ? 0 : 1);
        b.setGravity(Gravity.CENTER_VERTICAL);
        return b;
    }
    <T extends View> T put(LinearLayout b, T v, int width, int height, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width == 0 ? 0
                        : width < 0                                             ? width
                                                                                : d(width),
                height < 0 ? height : d(height), width == 0 ? 1 : 0);
        if (b.getOrientation() == 0)
            lp.setMarginStart(d(gap));
        else
            lp.topMargin = d(gap);
        b.addView(v, lp);
        return v;
    }
    LinearLayout row(LinearLayout b, int gap) {
        return put(b, box(true), FULL, W, gap);
    }
    void pad(View v, int x, int y) {
        v.setPadding(d(x), d(y), d(x), d(y));
    }
    GradientDrawable bg(int color, int r) {
        GradientDrawable a = new GradientDrawable();
        a.setColor(color);
        a.setCornerRadius(d(r));
        return a;
    }
    void skin(TextView v, int fg, int color, int r) {
        v.setTextColor(fg);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x35cccccc), bg(color, r), bg(WHITE, r)));
    }
    LinearLayout card() {
        LinearLayout b = put(column, box(false), FULL, W, 12);
        b.setBackground(bg(CARD, 22));
        pad(b, 16, 15);
        return b;
    }
    TextView label(String t, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", 0));
        v.setIncludeFontPadding(false);
        return v;
    }
    TextView button(LinearLayout b, String t, int width, int gap, View.OnClickListener l) {
        TextView v = put(b, label(t, 14, WHITE, true), width, W, gap);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(d(42));
        pad(v, 10, 7);
        skin(v, WHITE, SUB, 13);
        v.setOnClickListener(l);
        return v;
    }
    void select(TextView v, boolean yes) {
        skin(v, yes ? BG : MUTED, yes ? GOLD : SUB, 13);
        v.setSelected(yes);
    }
    int preset() {
        return Engine.options.tuning.preset;
    }
    String field(String key) {
        return Engine.options.key(key);
    }
    String key(int i) {
        return field("trim" + preset() + "." + i);
    }
    void headphones(int i) {
        if (i == Engine.options.model)
            return;
        boolean wasStatic = Engine.options.strength == 0;
        save(prefs.edit().putInt("headphones", i));
        if (wasStatic && Engine.state.mode == 1 && Engine.options.on && Engine.options.strength > 0
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0)
            start();
    }
    void save(SharedPreferences.Editor editor) {
        editor.apply();
        Engine.refresh(this);
        refresh();
    }
    void adjust(int i, float value) {
        int delta = Math.round(10 * (value - Engine.options.base[i]));
        if (delta != 0)
            save(prefs.edit().putInt(key(i), prefs.getInt(key(i), 0) + delta));
    }
    void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
    void send(String what, int value, Uri uri) {
        Intent i = new Intent(this, Engine.class).setAction(what).putExtra("ms", value);
        if (uri != null)
            i.setData(uri);
        if (Engine.START.equals(what) && panel > 0) {
            i.putExtra("session", panel).putExtra("pkg", pkg);
            panel = 0;
        }
        try {
            if (what.equals(Engine.FILE) || what.equals(Engine.START))
                startForegroundService(i);
            else
                startService(i);
        } catch (RuntimeException e) {
            toast("Не удалось запустить обработку");
        }
    }
    void start() {
        if (!Engine.options.on)
            save(prefs.edit().putBoolean("on", true));
        ArrayList<String> permissions = new ArrayList<>();
        if (Engine.options.strength > 0 && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0)
            permissions.add(android.Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != 0
                && !prefs.getBoolean("asked", false))
            permissions.add(android.Manifest.permission.POST_NOTIFICATIONS);
        if (permissions.isEmpty()) {
            send(Engine.START, 0, null);
            return;
        }
        Runnable ask = () -> {
            prefs.edit().putBoolean("asked", true).apply();
            requestPermissions(permissions.toArray(new String[0]), 41);
        };
        if (permissions.contains(android.Manifest.permission.RECORD_AUDIO)) {
            new AlertDialog.Builder(this)
                    .setTitle("Анализ музыки")
                    .setMessage("Для анализа звука Android запрашивает доступ к микрофону. 99 Studio "
                                + "получает только данные воспроизведения через Visualizer. Приложение не "
                                + "записывает звук и не подключается к сети.\n\nБез разрешения останется "
                                + "обычный EQ. Уведомление позволяет остановить обработку.")
                    .setPositiveButton("Продолжить", (a, b) -> ask.run())
                    .setNegativeButton("Без анализа", (a, b) -> send(Engine.START, 0, null))
                    .show();
        } else
            ask.run();
    }
    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == 41)
            send(Engine.START, 0, null);
    }
    void pick() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                           .setType("audio/*")
                                           .addCategory(Intent.CATEGORY_OPENABLE),
                    42);
        } catch (Exception e) {
            toast("Нет приложения для выбора файлов");
        }
    }
    @Override
    protected void onActivityResult(int req, int result, Intent i) {
        super.onActivityResult(req, result, i);
        if (req == 43 && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == 0
                && Engine.state.mode == 1)
            start();
        if (req == 42 && result == RESULT_OK && i != null && i.getData() != null) {
            if (!Engine.options.on)
                save(prefs.edit().putBoolean("on", true));
            send(Engine.FILE, 0, i.getData());
        }
    }
    void openMusic() {
        Intent i = getPackageManager().getLaunchIntentForPackage("ru.yandex.music");
        if (i == null)
            toast("Запустите музыку в своём плеере");
        else
            startActivity(i);
    }
    void choose() {
        menu(0);
    }
    void routing() {
        menu(1);
    }
    void menu(int kind) {
        boolean routes = kind == 1, variant = kind == 2;
        int device = Engine.options.model;
        Dialog dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout shell = box(false);
        shell.setBackground(bg(CARD, 23));
        pad(shell, 12, 12);
        LinearLayout heading = row(shell, 0);
        TextView cap = put(heading,
                label(routes              ? "Подключение"
                                : variant ? Tuning.SHORT_NAME[device]
                                          : "Профиль звука",
                        19, WHITE, true),
                0, W, 10);
        button(heading, "Готово", W, 6, v -> dlg.dismiss());
        ScrollView sc = put(shell, new ScrollView(this), FULL, W, 10);
        LinearLayout list = box(false);
        sc.addView(list, new ScrollView.LayoutParams(FULL, W));
        String[] names = routes ? ROUTES : variant ? Tuning.VARIANT[device] : NAME;
        String[] hints = routes ? new String[] {"Сеанс плеера, если доступен. Иначе общий выход.",
                                          "Только приложения, передающие сеанс Android.",
                                          "Для остальных плееров. Может затронуть все звуки."}
                : variant ? Tuning.HINT[device]
                          : NOTE;
        for (int j = 0; j < names.length; j++) {
            final int k = kind == 0 ? (j == 0 ? NATURAL : j - 1) : j;
            boolean selected = (routes                   ? Engine.options.route
                                               : variant ? Engine.options.tuning.variant
                                                         : preset())
                    == k;
            LinearLayout line = row(list, j > 0 ? 5 : 0);
            pad(line, 13, 11);
            line.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),
                    bg(selected ? 0xff382e26 : 0xff222426, 14), bg(WHITE, 14)));
            LinearLayout group = put(line, box(false), 0, W, 0);
            put(group, label(names[k], 16, selected ? GOLD : WHITE, true), FULL, W, 0);
            put(group, label(hints[k], 13, MUTED, false), FULL, W, 4);
            if (selected)
                put(line, label("✓", 18, GOLD, true), W, W, 8);
            line.setSelected(selected);
            line.setOnClickListener(v -> {
                if (variant && device == 0)
                    save(prefs.edit().putBoolean("foam", k == 1));
                else
                    save(prefs.edit().putInt(routes ? "route" : field(variant ? "variant" : "preset"), k));
                dlg.dismiss();
                if (routes && Engine.state.mode == 1)
                    send(Engine.START, 0, null);
            });
        }
        dlg.setContentView(shell);
        Window w = dlg.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        dlg.show();
        w.setLayout(Math.min(d(500), getResources().getDisplayMetrics().widthPixels - d(30)), W);
    }
    void fine(int i) {
        LinearLayout b = box(false);
        pad(b, 22, 18);
        TextView v = put(b, label("", 26, GOLD, true), FULL, W, 0);
        float old = Engine.options.base[i];
        v.setText(format(old) + " дБ");
        SeekBar bar = put(b, new SeekBar(this), FULL, 48, 8);
        bar.setMax(120);
        bar.setProgress(Math.round((old + 6) * 10));
        bar.setOnSeekBarChangeListener(new Slide() {
            public void onProgressChanged(SeekBar s, int x, boolean user) {
                v.setText(format((x - 60) / 10f) + " дБ");
            }
        });
        put(b, label("Настройка основы до адаптации", 14, MUTED, false), FULL, W, 8);
        new AlertDialog.Builder(this)
                .setTitle(F[i] + " Гц")
                .setView(b)
                .setPositiveButton("Применить", (a, k) -> adjust(i, (bar.getProgress() - 60) / 10f))
                .setNeutralButton("По профилю", (a, k) -> save(prefs.edit().remove(key(i))))
                .setNegativeButton("Отмена", null)
                .show();
    }
    void compareSound() {
        Engine.State s = Engine.state;
        if (s.failed || s.v == null || s.applied != Engine.options || !Engine.options.on) {
            toast("Сначала включите EQ и музыку");
            return;
        }
        if (s.mode == 2 && !s.playing) {
            toast("Запустите воспроизведение");
            return;
        }
        final float match = s.reference;
        Dialog dlg = comparison = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout b = box(false);
        b.setBackground(bg(CARD, 22));
        pad(b, 18, 19);
        put(b, label("Сравнение A / B", 20, WHITE, true), FULL, W, 0);
        put(b, label(Tuning.SHORT_NAME[Engine.options.model] + "   ·   " + NAME[preset()], 14, GOLD, true),
                FULL, W, 6);
        TextView info = put(b,
                label("A — ровные полосы, B — ваши настройки. Для A уровень подобран примерно по спектру при "
                      + "открытии. Переключайте на одном фрагменте без смены громкости.",
                        14, MUTED, false),
                FULL, W, 14);
        info.setLineSpacing(d(3), 1);
        LinearLayout row = row(b, 18);
        TextView a = button(row, "A  ·  Ровно", 0, 0, null);
        TextView wet = button(row, "B  ·  С EQ", 0, 8, null);
        select(a, false);
        select(wet, true);
        TextView status = put(b, label("B  ·  Обработка включена", 14, MINT, true), FULL, W, 14);
        a.setOnClickListener(v -> {
            Engine.options = new Engine.Options(prefs, match);
            select(a, true);
            select(wet, false);
            status.setText("A  ·  Ровно    " + format(match) + " дБ");
            refresh();
        });
        wet.setOnClickListener(v -> {
            Engine.refresh(this);
            select(a, false);
            select(wet, true);
            status.setText("B  ·  Обработка включена");
            refresh();
        });
        button(b, "Вернуться к эквалайзеру", FULL, 16, v -> dlg.dismiss());
        dlg.setOnDismissListener(x -> {
            comparison = null;
            Engine.refresh(this);
            refresh();
        });
        dlg.setContentView(b);
        dlg.getWindow().setBackgroundDrawable(new ColorDrawable(0));
        dlg.show();
        dlg.getWindow().setLayout(
                Math.min(d(440), getResources().getDisplayMetrics().widthPixels - d(30)), W);
    }
    void help() {
        new AlertDialog.Builder(this)
                .setTitle("99 Studio  •  2.2")
                .setMessage(
                        "«Естественный» бережнее меняет тембр. «Баланс» сохраняет прежнюю обработку версии "
                        + "2.1. Кнопка A/B сравнивает варианты с приблизительным выравниванием уровня. Для "
                        + "полного отключения нажмите EQ или «Стоп».\n\nВыберите наушники вверху. Это выбор "
                        + "настройки EQ, он не переключает Bluetooth. Для каждой модели отдельно сохраняются "
                        + "профиль, правки полос, вариант звучания, режим и сила адаптации.\n\nMeze 99 "
                        + "Classics 2nd Gen\nУкажите, установлены ли комплектные демпферы.\n\nOnePlus Buds "
                        + "Pro 3 и Pro 4\nНачните со штатной настройки наушников без дополнительного "
                        + "усиления баса. Если у вас настроен персональный звук, попробуйте «Свой EQ». "
                        + "Варианты меняют звук только в 99 Studio. Профили авторские и зависят от посадки и "
                        + "прошивки.\n\nВ потоке включите EQ и запустите музыку. Общий выход может влиять на "
                        + "все звуки. Некоторые телефоны, USB-режимы и плееры обходят эффекты Android. "
                        + "Сравните с отключённым EQ. Если разницы нет, смените подключение, перезапустите "
                        + "плеер или откройте файл. Выключите второй EQ.\n\nДля файлов работает встроенная "
                        + "обработка. Поддержка форматов зависит от Android.\n\nАнализатор учитывает "
                        + "последнюю секунду музыки и обновляет коррекцию примерно каждые 100 мс. Свежие "
                        + "звуки имеют больший вес. Он мягко ослабляет преобладающие области и не усиливает "
                        + "отсутствующие. График показывает настройки фильтров, а не измерения наушников. "
                        + "При запасном Android EQ несколько полос могут объединяться.\n\nТяните ползунки "
                        + "или коснитесь полосы для настройки с шагом 0,1 дБ. Изменения хранятся для каждого "
                        + "профиля. Верхняя кнопка отключает обработку для сравнения.")
                .setPositiveButton("Понятно", null)
                .show();
    }
    static abstract class Slide implements SeekBar.OnSeekBarChangeListener {
        public void onStartTrackingTouch(SeekBar s) {
        }
        public void onStopTrackingTouch(SeekBar s) {
        }
    }
    void readIntent(Intent i) {
        if (AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL.equals(i.getAction())) {
            panel = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0);
            pkg = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME);
        }
    }
    @Override
    public void onNewIntent(Intent i) {
        super.onNewIntent(i);
        readIntent(i);
        refresh();
    }
    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        readIntent(getIntent());
        prefs = getSharedPreferences("eq", 0);
        Engine.refresh(this);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        if (Build.VERSION.SDK_INT >= 30)
            getWindow().setDecorFitsSystemWindows(false);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setBackgroundColor(BG);
        column = box(false);
        column.setGravity(Gravity.TOP);
        scroll.addView(column, new ScrollView.LayoutParams(FULL, W));
        if (Build.VERSION.SDK_INT >= 30)
            scroll.setOnApplyWindowInsetsListener((v, in) -> {
                Insets a = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(a.left, a.top, a.right, a.bottom);
                return in;
            });
        int side = Math.max(14, (getResources().getConfiguration().screenWidthDp - 580) / 2);
        column.setPadding(d(side), d(14), d(side), d(30));
        LinearLayout head = row(column, 0);
        ImageView icon = put(head, new ImageView(this), 48, 48, 0);
        icon.setImageResource(R.drawable.icon);
        LinearLayout brand = put(head, box(false), 0, W, 9);
        put(brand, label("99 Studio", 24, WHITE, true), FULL, W, 0);
        headphone = put(brand, label("", 13, MUTED, false), FULL, W, 2);
        power = button(head, "EQ", W, 4, v -> {
            if (Engine.state.mode == 0 || panel > 0)
                start();
            else
                save(prefs.edit().putBoolean("on", !Engine.options.on));
        });
        power.setMinWidth(d(78));
        LinearLayout selector = row(column, 11);
        selector.setBackground(bg(CARD, 17));
        pad(selector, 4, 4);
        for (int j = 0; j < models.length; j++) {
            final int k = j;
            TextView m = models[j] =
                    button(selector, Tuning.SHORT_NAME[j], 0, j == 0 ? 0 : 3, v -> headphones(k));
            m.setTextSize(13);
            pad(m, 2, 7);
            m.setMinHeight(d(39));
            m.setContentDescription(Tuning.FULL_NAME[j]);
        }
        source = card();
        LinearLayout top = row(source, 0);
        title = put(top, label("", 17, WHITE, true), 0, W, 0);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        stop = button(top, "Стоп", W, 6, v -> send(Engine.STOP, 0, null));
        stop.setMinHeight(d(32));
        stop.setTextSize(12);
        detail = put(source, label("", 13, MUTED, false), FULL, W, 5);
        detail.setMinLines(1);
        detail.setLineSpacing(d(2), 1);
        seekrow = row(source, 5);
        seek = put(seekrow, new SeekBar(this), 0, 36, 0);
        time = put(seekrow, label("", 12, MUTED, false), W, W, 3);
        seek.setOnSeekBarChangeListener(new Slide() {
            public void onProgressChanged(SeekBar s, int x, boolean user) {
                if (user)
                    time.setText(clock(x));
            }
            public void onStartTrackingTouch(SeekBar b) {
                seeking = true;
            }
            public void onStopTrackingTouch(SeekBar s) {
                seeking = false;
                send(Engine.SEEK, s.getProgress(), null);
            }
        });
        actions = row(source, 12);
        action = button(actions, "", 0, 0, v -> {
            Engine.State s = Engine.state;
            if (s.mode == 2 && panel <= 0)
                send(Engine.PLAY, 0, null);
            else if (s.mode == 0 || panel > 0 || s.failed)
                start();
            else if (s.blocked && Engine.options.on && Engine.options.strength > 0
                    && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0) {
                if (shouldShowRequestPermissionRationale(android.Manifest.permission.RECORD_AUDIO))
                    start();
                else
                    startActivityForResult(
                            new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + getPackageName())),
                            43);
            } else
                openMusic();
        });
        skin(action, BG, GOLD, 13);
        alt = button(actions, "Открыть файл", 0, 9, v -> pick());
        LinearLayout eq = card();
        LinearLayout t = row(eq, 0);
        put(t, label("Эквалайзер", 19, WHITE, true), 0, W, 0);
        compare = button(t, "A/B", W, 4, v -> compareSound());
        compare.setMinHeight(d(32));
        compare.setTextSize(13);
        compare.setContentDescription("Сравнение при близкой громкости");
        badge = put(t, label("", 11, GOLD, true), W, W, 2);
        pad(badge, 9, 5);
        LinearLayout modes = row(eq, 14);
        adapt = button(modes, "Адаптивный", 0, 0, v -> mode(true));
        manual = button(modes, "Постоянный", 0, 8, v -> mode(false));
        bank = put(eq, new Bank(this), FULL, 202, 12);
        LinearLayout labels = row(eq, 9);
        legend = put(labels, label("", 12, MUTED, false), 0, W, 0);
        readout = put(labels, label("", 12, MUTED, false), W, W, 4);
        depthRow = row(eq, 10);
        put(depthRow, label("Сила", 14, WHITE, true), W, W, 0);
        depth = put(depthRow, new SeekBar(this), 0, 40, 4);
        depth.setMax(100);
        depth.setMin(1);
        depth.setProgress(Engine.options.depth);
        depth.setContentDescription("Сила адаптации");
        depthLabel = put(depthRow, label("", 14, MINT, true), W, W, 2);
        depth.setProgressTintList(ColorStateList.valueOf(MINT));
        depth.setThumbTintList(ColorStateList.valueOf(MINT));
        depth.setOnSeekBarChangeListener(new Slide() {
            public void onProgressChanged(SeekBar s, int x, boolean from) {
                if (from)
                    save(prefs.edit().putInt(field("depth"), x));
            }
        });
        summary = put(eq, label("", 13, MUTED, false), FULL, W, 5);
        LinearLayout tuning = card();
        LinearLayout ph = row(tuning, 0);
        put(ph, label("Профиль", 14, MUTED, true), 0, W, 0);
        reset = button(ph, "Сбросить правки", W, 0, v -> {
            SharedPreferences.Editor e = prefs.edit();
            for (int i = 0; i < N; i++) e.remove(key(i));
            save(e);
        });
        reset.setTextSize(12);
        reset.setMinHeight(d(32));
        LinearLayout picks = row(tuning, 8);
        profile = button(picks, "", 0, 0, v -> choose());
        profile.setTextSize(16);
        skin(profile, GOLD, 0xff332a24, 12);
        foam = button(picks, "", 0, 8, v -> menu(2));
        foam.setTextSize(14);
        pad(foam, 4, 7);
        profileSub = put(tuning, label("", 13, MUTED, false), FULL, W, 9);
        variantInfo = put(tuning, label("", 13, MUTED, false), FULL, W, 7);
        variantInfo.setLineSpacing(d(2), 1);
        LinearLayout foot = row(column, 12);
        route = button(foot, "", 0, 0, v -> routing());
        route.setTextSize(13);
        button(foot, "Справка", W, 8, v -> help()).setTextSize(13);
        setContentView(scroll);
        refresh();
    }
    void mode(boolean a) {
        save(prefs.edit().putBoolean(field("auto"), a));
        if (a && Engine.state.mode == 1 && Engine.options.on
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0)
            start();
    }
    String clock(int ms) {
        return String.format(Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60);
    }
    Engine.State seen;
    void refresh() {
        Engine.State s = seen = Engine.state;
        Engine.Options o = Engine.options;
        boolean running = s.mode != 0, playing = s.mode == 2, auto = o.strength > 0,
                active = running && o.on && !s.failed;
        headphone.setText(Tuning.FULL_NAME[o.model]);
        for (int k = 0; k < models.length; k++) select(models[k], o.model == k);
        if (depth.getProgress() != o.depth)
            depth.setProgress(o.depth);
        boolean real = active && s.applied == o && s.enabled && s.v != null && bank.drag < 0;
        boolean live = real && auto && s.live;
        boolean ask = o.on && s.mode == 1 && auto && s.blocked
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0;
        title.setText(panel > 0 ? "Сеанс плеера" : running ? s.title : "Источник звука");
        stop.setVisibility(running ? 0 : 8);
        detail.setText(panel > 0  ? "Подключите EQ к выбранному плееру."
                        : running ? s.detail
                        : !s.issue.isEmpty()
                        ? s.issue
                        : "Включите поток для музыки из приложений или выберите аудиофайл.");
        seekrow.setVisibility(playing ? 0 : 8);
        if (playing && !seeking) {
            seek.setMax(s.duration);
            seek.setProgress(s.position);
            time.setText(clock(s.position) + " / " + clock(s.duration));
        }
        action.setText(panel > 0   ? "Подключить"
                        : !running ? "Включить поток"
                        : playing  ? s.playing ? "Пауза" : "Слушать"
                        : s.failed ? "Повторить"
                        : ask      ? "Дать доступ"
                                   : "Яндекс Музыка");
        alt.setText(playing ? "Другой файл" : "Открыть файл");

        power.setText(!running ? "EQ  ○" : o.on ? "EQ  ●" : "EQ  ○");
        power.setContentDescription(running && o.on ? "Отключить EQ" : "Включить EQ");
        skin(power, running && o.on ? MINT : MUTED, running && o.on ? 0xff193632 : SUB, 24);
        select(adapt, auto);
        select(manual, !auto);
        compare.setVisibility(active && s.v != null ? 0 : 8);
        badge.setText(o.comparing               ? "ЭТАЛОН"
                        : live                  ? "●  LIVE"
                        : !running              ? "НАСТРОЙКА"
                        : s.failed              ? "НЕТ EQ"
                        : !o.on                 ? "ОБХОД"
                        : playing && !s.playing ? "ПАУЗА"
                        : !auto || s.blocked    ? "СТАТИКА"
                                                : "ОЖИДАНИЕ");
        badge.setTextColor(live ? MINT : GOLD);
        badge.setBackground(bg(live ? 0xff193632 : 0xff342c26, 9));
        showBands(s, o);
        boolean custom = false;
        for (int i = 0; i < N; i++)
            if (prefs.getInt(key(i), 0) != 0)
                custom = true;
        profile.setText(NAME[preset()] + "   ▾");
        profileSub.setText(NOTE[preset()]);
        reset.setVisibility(custom ? 0 : 8);
        int variant = o.tuning.variant;
        foam.setText(Tuning.VARIANT[o.model][variant] + "  ▾");
        foam.setContentDescription("Вариант звучания · " + Tuning.VARIANT[o.model][variant]);
        foam.setEnabled(preset() != FLAT);
        foam.setAlpha(foam.isEnabled() ? 1f : .46f);
        variantInfo.setVisibility(foam.isEnabled() ? 0 : 8);
        variantInfo.setText(Tuning.HINT[o.model][variant]);
        route.setText("Поток  ·  " + ROUTES[o.route] + "   ▾");
        if (playing)
            route.setOnClickListener(v -> start());
        else
            route.setOnClickListener(v -> routing());
        if (playing)
            route.setText("Перейти к потоку");
    }
    void showBands(Engine.State s, Engine.Options o) {
        boolean running = s.mode != 0, auto = o.strength > 0;
        boolean real =
                running && o.on && !s.failed && s.applied == o && s.enabled && s.v != null && bank.drag < 0;
        boolean live = real && auto && s.live;
        bank.plot(real ? s.v : o.base, o.base, live);
        depthRow.setVisibility(auto ? 0 : 8);
        depthLabel.setText(depth.getProgress() + " %");
        legend.setText(
                live ? "Точки · сейчас   /   риски · база" : "Частоты, Гц   /   ±" + (int) bank.span + " дБ");
        readout.setText("Вход  " + format(running && !o.on ? 0 : real ? s.pad : o.gain) + " дБ");
        String info = !auto ? "Фиксированные полосы. Коснитесь для правки."
                            : "Автокоррекция во время музыки · шаг 0,1 с";
        if (running && !o.on)
            info = "EQ отключён. Показаны настройки профиля.";
        else if (live) {
            int k = 0;
            for (int i = 1; i < N; i++)
                if (Math.abs(s.v[i] - o.base[i]) > Math.abs(s.v[k] - o.base[k]))
                    k = i;
            float change = s.v[k] - o.base[k];
            info = Math.abs(change) < .05 ? "Спектр сбалансирован · без поправок"
                                          : "Поправка   ·   " + F[k] + " Гц   " + format(change) + " дБ";
        } else if (s.blocked && auto)
            info = "Анализ недоступен. Полосы можно менять вручную.";
        else if (s.failed)
            info = "Показаны настройки. Обработка не подключена.";
        summary.setText(info);
    }
    final Runnable update = new Runnable() {
        public void run() {
            Engine.State next = Engine.state;
            if (seen != next) {
                if (next.mode != 0 && seen != null && next.mode == seen.mode && next.live == seen.live
                        && next.playing == seen.playing && next.applied == seen.applied
                        && next.applied == Engine.options && next.duration == seen.duration
                        && next.failed == seen.failed && next.blocked == seen.blocked
                        && next.detail.equals(seen.detail) && next.title.equals(seen.title)) {
                    if (next.v != seen.v)
                        showBands(next, Engine.options);
                    if (next.mode == 2 && !seeking) {
                        seek.setProgress(next.position);
                        if (next.position / 1000 != seen.position / 1000)
                            time.setText(clock(next.position) + " / " + clock(next.duration));
                    }
                    seen = next;
                } else
                    refresh();
            }
            h.postDelayed(this, seen != null && seen.mode != 0 ? 40 : 140);
        }
    };
    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        h.post(update);
    }
    @Override
    protected void onPause() {
        if (comparison != null)
            comparison.dismiss();
        h.removeCallbacks(update);
        super.onPause();
    }
}
