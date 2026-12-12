package studio.walnut.eq;
import static studio.walnut.eq.Tone.*;
import java.util.*;
public class Response {
    static void check(boolean b, String issue) {
        if (!b)
            throw new AssertionError(issue);
    }
    static void feed(Analysis a, int rate, int f) {
        float[] x = new float[a.size];
        for (int i = 0; i < x.length; i++) x[i] = (float) Math.sin(2 * Math.PI * f * i / rate) * .6f;
        a.ingest(x, rate);
    }
    public static void main(String[] args) {
        int checks = 0;
        for (int m = 0; m < 3; m++)
            for (int variant = 0; variant < Tuning.VARIANT[m].length; variant++)
                for (int s = 0; s < NAME.length; s++) {
                    Tuning tune = new Tuning(m, variant, s, new float[N]);
                    if (m == 0 && s != NATURAL)
                        check(Arrays.equals(tune.base, base(s, variant == 1, new float[N])), "legacy");
                    if (s == FLAT)
                        check(Arrays.equals(tune.base, new float[N]), "flat");
                    check(Arrays.equals(tune.base, tune.apply(new float[N], .7f)), "no input");
                    for (int rate : new int[] {44100, 48000, 96000}) {
                        for (int n : new int[] {1024, Integer.highestOneBit(rate / STEPS)}) {
                            Analysis a = new Analysis(n);
                            for (int i = 0; i < 60; i++) {
                                int f = i < 10 ? 90 : i < 20 ? 7200 : i < 30 ? 1400 : 0;
                                feed(a, rate, f);
                                boolean signal = a.step();
                                float[] curve = tune.apply(a.delta, .7f);
                                if (i < 30)
                                    check(signal, "missed signal");
                                if (i >= 32)
                                    check(!signal, "stuck");
                                if (i == 59)
                                    check(Arrays.equals(curve, tune.base), "silence didn't return to base");
                                if (i == 0 && rate == 48000 && variant == 0)
                                    check(curve[1] < tune.base[1], "no bass reaction in 100 ms");
                                if (i == 10 && rate == 48000 && variant == 0)
                                    check(curve[8] < tune.base[8], "no treble reaction in 100 ms");
                                for (int k = 0; k < N; k++)
                                    check(curve[k] >= -6 && curve[k] <= 6 && curve[k] + tune.input(.7f) < 0,
                                            "bounds");
                                if (rate == 48000 && variant == 0 && s == 0 && n == 4096
                                        && (i == 0 || i == 9 || i == 10 || i == 19 || i == 20 || i == 29))
                                    System.out.printf(Locale.US, "%s %dms: 90 %.1f, 1400 %.1f, 7200 %.1f%n",
                                            Tuning.SHORT_NAME[m], (i + 1) * STEP_MS, curve[1], curve[5],
                                            curve[8]);
                                checks++;
                            }
                        }
                    }
                }
        System.out.println("PASS " + checks + " steps");
    }
}
