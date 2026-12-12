package studio.walnut.eq;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.media.audiofx.AudioEffect;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import static studio.walnut.eq.Tone.*;

public final class Engine extends Service {
    static final String STOP = "end", START = "start", FILE = "file", PLAY = "play", SEEK = "seek";
    static final class Options {
        final float[] base;
        final float strength;
        final boolean on;
        final int route, model, depth;
        final Tuning tuning;
        String key(String k) {
            return Tuning.key(model, k);
        }
        final boolean comparing;
        final float gain;
        Options(SharedPreferences p) {
            this(p, Float.NaN);
        }
        Options(SharedPreferences p, float reference) {
            comparing = !Float.isNaN(reference);
            model = (int) clip(p.getInt("headphones", 0), 0, Tuning.FULL_NAME.length - 1);
            int preset = (int) clip(p.getInt(key("preset"), 0), 0, NAME.length - 1);
            int variant = model == 0
                    ? (p.getBoolean("foam", false) ? 1 : 0)
                    : (int) clip(p.getInt(key("variant"), 0), 0, Tuning.VARIANT[model].length - 1);
            if (preset == 0 && !p.contains(key("preset"))) {
                boolean custom = false;
                for (int i = 0; i < N; i++)
                    if (p.getInt(key("trim0." + i), 0) != 0)
                        custom = true;
                if (!custom)
                    preset = NATURAL;
            }
            float[] trim = new float[N];
            for (int i = 0; i < N; i++) trim[i] = p.getInt(key("trim" + preset + "." + i), 0) / 10f;
            tuning = new Tuning(model, variant, preset, trim);
            base = tuning.base;
            depth = (int) clip(p.getInt(key("depth"), 70), 1, 100);
            strength = p.getBoolean(key("auto"), true) ? depth / 100f : 0;
            gain = comparing ? reference : tuning.input(strength);
            on = p.getBoolean("on", true);
            route = p.getInt("route", 0);
        }
    }
    static class State {
        Options applied;
        float reference;
        int mode, position, duration, id;
        String title = "", detail = "", backend = "", issue = "";
        float[] v;
        float pad;
        boolean live, playing, failed, blocked, enabled;
    }
    static volatile Options options;
    static volatile State state = new State();
    static void refresh(Context c) {
        options = new Options(c.getSharedPreferences("eq", 0));
    }
    Handler worker;
    HandlerThread thread;
    AudioManager audio;
    Player player;
    External external;
    boolean externalMode, permission;
    volatile boolean dying;
    int pending;
    String pkg = "", notification = "";
    long lostAt;
    final BroadcastReceiver receiver = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(a)) {
                if (player != null)
                    player.pause();
                return;
            }
            if (!externalMode || options.route == 2)
                return;
            int id = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1);
            String p = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME);
            if (id <= 0 || getPackageName().equals(p))
                return;
            if (AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION.equals(a)) {
                if (id != pending)
                    attach(id, p);
            } else if (id == pending)
                attach(0, "");
        }
    };
    @Override
    public void onCreate() {
        super.onCreate();
        refresh(this);
        audio = getSystemService(AudioManager.class);
        thread = new HandlerThread("Walnut audio", android.os.Process.THREAD_PRIORITY_AUDIO);
        thread.start();
        worker = new Handler(thread.getLooper());
        IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        f.addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
        f.addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
        if (Build.VERSION.SDK_INT >= 33)
            registerReceiver(receiver, f, null, worker, Context.RECEIVER_EXPORTED);
        else
            registerReceiver(receiver, f, null, worker);
        NotificationChannel ch =
                new NotificationChannel("listen", "Эквалайзер", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }
    Notification notice(String msg, boolean file) {
        PendingIntent open = PendingIntent.getActivity(
                this, 0, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this, "listen")
                                         .setSmallIcon(R.drawable.note)
                                         .setContentIntent(open)
                                         .setContentTitle("99 Studio  ·  " + Tuning.SHORT_NAME[options.model])
                                         .setContentText(msg)
                                         .setOngoing(true)
                                         .setOnlyAlertOnce(true)
                                         .setShowWhen(false);
        if (file)
            b.addAction(new Notification.Action.Builder(null, "Пуск / пауза", action(PLAY)).build());
        return b.addAction(new Notification.Action.Builder(null, "Остановить", action(STOP)).build()).build();
    }
    PendingIntent action(String s) {
        return PendingIntent.getService(
                this, 0, new Intent(this, Engine.class).setAction(s), PendingIntent.FLAG_IMMUTABLE);
    }
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (STOP.equals(action)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        boolean file = FILE.equals(action);
        boolean grant = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == 0;
        if (file || START.equals(action)) {
            Notification n = notice("Подключение…", file);
            try {
                if (Build.VERSION.SDK_INT >= 34)
                    startForeground(99, n,
                            file ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                                 : ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                                            | (grant ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : 0));
                else if (Build.VERSION.SDK_INT >= 30)
                    startForeground(99, n,
                            file ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                                 : (grant ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : 0));
                else
                    startForeground(99, n);
            } catch (RuntimeException e) {
                Log.e("Walnut", "service", e);
                error("Android запретил запуск службы");
                stopSelf();
                return START_NOT_STICKY;
            }
        }
        worker.post(() -> {
            if (dying)
                return;
            try {
                if (START.equals(action) || file) {
                    clear();
                    notification = "";
                    permission = grant;
                    if (file) {
                        player = new Player(this);
                        player.open(intent.getData());
                    } else {
                        externalMode = true;
                        attach(intent.getIntExtra("session", 0), intent.getStringExtra("pkg"));
                    }
                } else if (player != null) {
                    if (PLAY.equals(action)) {
                        if (player.playing)
                            player.pause();
                        else
                            player.play();
                    }
                    if (SEEK.equals(action))
                        player.seek(intent.getIntExtra("ms", 0));
                }
                worker.removeCallbacks(pump);
                worker.post(pump);
            } catch (Exception e) {
                fail(e);
            }
        });
        return START_NOT_STICKY;
    }
    void attach(int id, String name) {
        if (external != null)
            external.close();
        external = null;
        if (options.route == 2)
            id = 0;
        pending = id;
        pkg = name;
        lostAt = 0;
        if (id > 0 || options.route != 1)
            external = new External(id, name, options, permission);
        if (id > 0 && external.failed && options.route == 0) {
            external.close();
            external = new External(0, "", options, permission);
        }
        report();
    }
    final Runnable pump = new Runnable() {
        public void run() {
            if (dying)
                return;
            try {
                int delay = 80;
                if (player != null) {
                    if (player.playing) {
                        player.pump();
                        delay = player.done ? 25 : 0;
                    } else if (player.settings != options) {
                        player.update();
                        report();
                    }
                } else if (external != null) {
                    if (external.tick(options, permission))
                        report();
                    if (external.meter != null) {
                        long remaining = external.last + STEP_MS - SystemClock.elapsedRealtime();
                        delay = (int) Math.max(1, Math.min(40, remaining));
                        if (options.route == 0 && external.session != 0 && external.meter.silent >= 6 * STEPS
                                && audio.isMusicActive())
                            attach(0, "");
                    }
                    if (external.failed) {
                        if (lostAt == 0)
                            lostAt = SystemClock.elapsedRealtime();
                        if (SystemClock.elapsedRealtime() - lostAt > 6000)
                            attach(pending, pkg);
                        delay = 500;
                    }
                } else
                    delay = 400;
                if (!dying)
                    worker.postDelayed(this, delay);
            } catch (Exception e) {
                fail(e);
            }
        }
    };
    void fail(Exception e) {
        Log.e("Walnut", "Playback", e);
        error(player == null ? "Сбой подключения к Android EQ"
                             : "Не удалось открыть аудио. Выберите другой файл.");
        stopSelf();
    }
    static void error(String msg) {
        State s = new State();
        s.issue = msg;
        state = s;
    }
    void report() {
        if (dying)
            return;
        State s = new State();
        s.enabled = options.on;
        if (player != null) {
            s.mode = 2;
            s.title = player.name;
            s.position = player.position;
            s.duration = player.duration;
            s.playing = player.playing;
            s.live = player.live && player.playing;
            s.v = player.settings == null ? null : player.values;
            s.pad = player.gain;
            s.backend = "PCM";
            s.detail = player.rate == 0 ? "Подготовка…"
                                        : (player.rate / 1000f) + " кГц  ·  "
                            + (player.channels == 2 ? "Стерео" : "Моно") + "  ·  32-bit float";
        } else if (externalMode) {
            s.mode = 1;
            if (external == null) {
                s.title = "Жду сеанс плеера";
                s.detail = "Перезапустите музыку или выберите «Общий выход».";
                s.failed = true;
            } else {
                External x = external;
                s.id = x.session;
                s.live = x.live;
                s.failed = x.failed;
                s.backend = x.backend();
                s.title = x.session == 0                     ? "Общий выход Android"
                        : "ru.yandex.music".equals(x.name) ? "Яндекс Музыка"
                        : x.name == null                     ? "Сеанс плеера"
                                                             : x.name;
                s.v = x.applied;
                s.pad = x.appliedPad;
                s.blocked = x.blocked || !permission;
                if (x.failed)
                    s.detail = "EQ недоступен. Закройте другие эквалайзеры или смените подключение.";
                else if (!options.on)
                    s.detail = "Звук без обработки";
                else if (options.strength == 0)
                    s.detail = x.backend() + "  ·  Постоянная кривая";
                else if (!permission)
                    s.detail = "Статический EQ. Для анализа нужен доступ к аудио.";
                else if (x.blocked)
                    s.detail = "Android не передал спектр. Работает статический EQ.";
                else if (!s.live)
                    s.detail = "Нет сигнала. Включите музыку или смените подключение.";
                else
                    s.detail = x.backend() + "  ·  " + (x.session == 0 ? "Общий микс" : "Сеанс " + x.session)
                            + "\nАнализ спектра включён";
            }
        }
        if (dying)
            return;
        state = s;
        String msg = s.mode == 2 ? s.title + (s.playing ? "" : "  ·  Пауза")
                                 : s.title + "  ·  "
                        + (!s.enabled              ? "Обход"
                                        : s.failed ? "Нет EQ"
                                        : s.live   ? "Адаптация"
                                                   : "Ожидание / статика");
        if (s.v != null)
            s.reference = Tuning.reference(s.v, s.pad,
                    player != null             ? player.meter
                            : external != null ? external.meter
                                               : null);
        s.applied = player != null ? player.settings : external != null ? external.options : null;
        String noticeKey = options.model + " " + msg;
        if (!notification.equals(noticeKey)) {
            notification = noticeKey;
            try {
                getSystemService(NotificationManager.class).notify(99, notice(msg, s.mode == 2));
            } catch (Exception ignored) {
            }
        }
    }
    void clear() {
        externalMode = false;
        if (player != null) {
            player.close();
            player = null;
        }
        if (external != null) {
            external.close();
            external = null;
        }
    }
    @Override
    public void onDestroy() {
        dying = true;
        unregisterReceiver(receiver);
        worker.removeCallbacksAndMessages(null);
        worker.post(() -> {
            clear();
            thread.quitSafely();
        });
        if (state.issue.isEmpty())
            state = new State();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
