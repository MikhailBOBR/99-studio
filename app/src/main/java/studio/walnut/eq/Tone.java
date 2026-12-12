package studio.walnut.eq;
import java.util.Arrays;

final class Tone {
    static final int FLAT = 10, NATURAL = 11;
    static final int N = 10, STEP_MS = 100, STEPS = 1000 / STEP_MS;
    static final int[] F = {45, 90, 180, 360, 710, 1400, 2800, 5000, 7200, 12000};
    static final int[] EDGE = {64, 127, 255, 505, 1000, 1980, 3740, 6000, 9300, 20000};
    static final String[] LABEL = {"45", "90", "180", "360", "710", "1.4k", "2.8k", "5k", "7.2k", "12k"};
    static final String[] NAME = {"Баланс", "Глубина", "Вокал", "Мягкий", "Рок", "Электроника", "Акустика",
            "Джаз", "Классика", "Кино", "Без коррекции", "Естественный"};
    static final String[] NOTE = {"Чистая середина и спокойный верх", "Плотный саб-бас без лишнего гула",
            "Голос ближе, бас легче", "Для ярких записей и долгого прослушивания",
            "Атака гитар и собранная бочка", "Глубокий низ и ясный ритм", "Струны и естественные обертоны",
            "Тёплый контрабас и мягкие тарелки", "Ровная середина и воздушный верх",
            "Диалоги на фоне глубокого баса", "Ровная основа для ручной настройки",
            "Минимум изменений тембра, больше воздуха и меньше потери уровня"};
    static final float[][] STYLE = {new float[N], {2, 1.3f, .2f, -.2f, 0, 0, .2f, 0, 0, 0},
            {-1.2f, -1, -.8f, -.3f, .4f, 1.2f, 1, .1f, -.2f, -.3f},
            {.3f, .2f, 0, .2f, 0, -.3f, -.5f, -1.3f, -1.4f, -1.1f},
            {.1f, .8f, -.4f, -.3f, .7f, 1, .5f, -.4f, -.7f, .1f},
            {1.8f, 1, -.5f, -.5f, 0, .2f, .6f, .2f, -.2f, .6f},
            {-.5f, -.7f, -.4f, .1f, .4f, .5f, .5f, .2f, -.1f, .5f},
            {.1f, .4f, .1f, .3f, .4f, .1f, .1f, -.4f, -.6f, .3f},
            {0, -.3f, -.3f, 0, .1f, .3f, 0, -.2f, 0, .6f}, {1.5f, .3f, -.7f, -.4f, .3f, 1, 1.1f, -.2f, 0, 0},
            new float[N]};
    static final float[][] MODEL = {{.3f, 0, -.6f, -.3f, .1f, 0, .4f, .1f, -1.9f, -.4f},
            {0, -.3f, -.8f, -.4f, .1f, .2f, .6f, .7f, -.3f, .6f}};
    static float clip(float x, float a, float b) {
        return Math.max(a, Math.min(x, b));
    }
    static float tenth(float v) {
        return Math.round(v * 10) * .1f;
    }
    static float[] base(int preset, boolean foam, float[] trim) {
        float[] v = new float[N];
        for (int i = 0; i < N; i++)
            v[i] = tenth(
                    clip(trim[i] + STYLE[preset][i] + (preset == FLAT ? 0 : MODEL[foam ? 1 : 0][i]), -6, 6));
        return v;
    }
    static float[] mix(float[] base, float[] auto, float strength) {
        float[] v = base.clone();
        for (int i = 0; i < N; i++) v[i] = tenth(clip(v[i] + auto[i] * strength, -6, 6));
        return v;
    }
    // Fixed during adaptation to avoid modulating the overall level with the beat.
    static float pad(float[] base, float strength) {
        float high = 0;
        for (float b : base) high = Math.max(high, b);
        return -tenth(high + strength * .9f + .8f);
    }
    static float interp(float[] v, double f) {
        if (f <= F[0])
            return v[0];
        for (int i = 1; i < N; i++)
            if (f <= F[i])
                return v[i - 1]
                        + (v[i] - v[i - 1])
                        * (float) (Math.log(f / F[i - 1]) / Math.log((double) F[i] / F[i - 1]));
        return v[N - 1];
    }
    // Hann-windowed FFT, accumulating power per logarithmic band.
    static final class Analysis {
        final int size;
        final double[] re, im, w, cos, sin;
        final double[] energy = new double[N];
        final float[] delta = new float[N];
        final double[][] history = new double[STEPS][N];
        final double[] smoothPower = new double[N];
        final float[] aim = new float[N];
        int frames, silent, cursor;
        boolean active;
        Analysis(int size) {
            this.size = size;
            re = new double[size];
            im = new double[size];
            w = new double[size];
            cos = new double[size];
            sin = new double[size];
            for (int i = 0; i < size; i++) {
                double a = 2 * Math.PI * i / size;
                cos[i] = Math.cos(a);
                sin[i] = -Math.sin(a);
                w[i] = .5 - .5 * cos[i];
            }
        }
        boolean ingest(float[] pcm, int rate) {
            if (rate < 8000 || pcm.length < size)
                return false;
            double mean = 0, p = 0;
            for (int i = 0; i < size; i++) mean += pcm[i];
            mean /= size;
            for (int i = 0; i < size; i++) {
                double x = pcm[i] - mean;
                p += x * x;
                int j = Integer.reverse(i) >>> (32 - Integer.numberOfTrailingZeros(size));
                re[j] = x * w[i];
                im[j] = 0;
            }
            if (p / size < 0.000002)
                return false;
            for (int len = 2; len <= size; len *= 2) {
                int half = len / 2;
                for (int k = 0; k < size; k += len)
                    for (int j = 0; j < half; j++) {
                        int a = k + j, b = a + half, c = j * (size / len);
                        double x = re[b] * cos[c] - im[b] * sin[c], y = re[b] * sin[c] + im[b] * cos[c];
                        re[b] = re[a] - x;
                        im[b] = im[a] - y;
                        re[a] += x;
                        im[a] += y;
                    }
            }
            for (int k = 1, i = 0; k < size / 2; k++) {
                double f = (double) rate * k / size;
                if (f < 24)
                    continue;
                if (f > 16500)
                    break;
                while (i < N - 1 && f > EDGE[i]) i++;
                energy[i] += re[k] * re[k] + im[k] * im[k];
            }
            frames++;
            return true;
        }
        // Relative energies; ignore missing content instead of boosting empty bands.
        static final double[] REF = {.16, .22, .19, .15, .11, .08, .05, .023, .012, .005};
        boolean step() {
            // Rolling one-second history. Give the newest slices extra weight.
            double total = 0;
            for (double e : energy) total += e;
            boolean live = frames > 0 && total > 1e-8;
            if (live) {
                silent = 0;
                active = true;
            } else if (++silent >= 3)
                active = false;
            for (int i = 0; i < N; i++) history[cursor][i] = live ? energy[i] / frames : 0;
            Arrays.fill(smoothPower, 0);
            double weight = 1;
            for (int k = 0; k < STEPS; k++, weight *= .74) {
                double[] part = history[(cursor + STEPS - k) % STEPS];
                for (int i = 0; i < N; i++) smoothPower[i] += part[i] * weight;
            }
            cursor = (cursor + 1) % STEPS;
            total = 0;
            for (double v : smoothPower) total += v;
            Arrays.fill(aim, 0);
            if (live)
                for (int i = 0; i < N; i++) {
                    double rel = smoothPower[i] / total, db = 10 * Math.log10((rel + 1e-9) / REF[i]);
                    float cut = i == 8 ? 2.3f : i < 4 ? 2f : 1.55f;
                    float boost = i >= 7 ? .42f : .85f;
                    float target = clip((float) (-db * .225), -cut, boost);
                    if (db < -6)
                        target *= clip((float) ((db + 16) / 10), 0, 1);
                    aim[i] = target;
                }
            if (live || !active)
                for (int i = 0; i < N; i++) {
                    float goal =
                            .65f * aim[i] + .175f * (aim[Math.max(0, i - 1)] + aim[Math.min(N - 1, i + 1)]);
                    float coef = !live ? .32f : goal < delta[i] ? .32f : .17f;
                    delta[i] += clip((goal - delta[i]) * coef, -.34f, .22f);
                    if (Math.abs(delta[i]) < .015)
                        delta[i] = 0;
                }
            Arrays.fill(energy, 0);
            frames = 0;
            return active;
        }
    }
    // Linked stereo peaking filters. Ramp parameters at sub-block boundaries.
    static final class Filters {
        final double[][] z = new double[4][N];
        final double[] a1 = new double[N], a2 = new double[N], b0 = new double[N], b2 = new double[N],
                       c = new double[N], alpha = new double[N];
        final float[] now = new float[N];
        final int rate;
        double gain = 1, lim = 1;
        boolean fresh = true;
        Filters(int rate) {
            this.rate = rate;
            for (int i = 0; i < N; i++) {
                double w = 2 * Math.PI * F[i] / rate;
                c[i] = -2 * Math.cos(w);
                alpha[i] = Math.sin(w) / (2 * (i == 8 ? 2.65 : i > 6 ? 1.55 : 1.35));
            }
        }
        void process(float[] data, int len, float[] goal, float pad) {
            for (int start = 0; start < len; start += 128) {
                double smooth = fresh ? 1 : 1 - Math.exp(-64.0 / (rate * .058));
                gain += smooth * (Math.pow(10, pad / 20.0) - gain);
                for (int i = 0; i < N; i++) {
                    now[i] += smooth * (goal[i] - now[i]);
                    if (F[i] >= rate * .48)
                        continue;
                    double A = Math.pow(10, now[i] / 40.0), d = 1 + alpha[i] / A;
                    b0[i] = (1 + alpha[i] * A) / d;
                    b2[i] = (1 - alpha[i] * A) / d;
                    a1[i] = c[i] / d;
                    a2[i] = (1 - alpha[i] / A) / d;
                }
                fresh = false;
                for (int k = start; k < Math.min(len, start + 128); k += 2) {
                    double l = data[k] * gain, r = data[k + 1] * gain;
                    for (int i = 0; i < N; i++)
                        if (F[i] < rate * .48) {
                            double u = b0[i] * l + z[0][i], v = b0[i] * r + z[2][i];
                            z[0][i] = a1[i] * (l - u) + z[1][i];
                            z[1][i] = b2[i] * l - a2[i] * u;
                            z[2][i] = a1[i] * (r - v) + z[3][i];
                            z[3][i] = b2[i] * r - a2[i] * v;
                            l = u;
                            r = v;
                        }
                    double peak = Math.max(Math.abs(l), Math.abs(r));
                    lim = Math.min(lim + (1 - lim) / (rate * .12), peak > .98 ? .98 / peak : 1);
                    data[k] = (float) (l * lim);
                    data[k + 1] = (float) (r * lim);
                }
            }
        }
    }
}
