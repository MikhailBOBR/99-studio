package studio.walnut.eq;
import static studio.walnut.eq.Tone.*;
import java.util.Arrays;
class Test {
    public static void main(String[] args) {
        for (int n : new int[] {1024, 4096}) {
            Analysis m = new Analysis(n);
            float[] x = new float[n];
            for (int f : new int[] {90, 90, 90, 1400, 1400, 7200, 7200, 0, 0, 0, 0, 0, 0}) {
                for (int t = 0; t < 12; t++) {
                    for (int i = 0; i < n; i++)
                        x[i] = (float) Math.sin(2 * Math.PI * f * (i + t * n) / 48000) * .6f;
                    m.ingest(x, 48000);
                }
                boolean live = m.step();
                if (f != 0 && !live)
                    throw new Error();
                System.out.println(n + " " + f + " " + Arrays.toString(mix(new float[N], m.delta, 1)));
                if (f > 0 && m.delta[f == 90 ? 1 : f == 1400 ? 5 : 8] >= 0)
                    throw new Error("direction");
            }
        }
        for (int rate : new int[] {44100, 48000, 96000}) {
            for (int i = 0; i < N; i++) {
                Filters filters = new Filters(rate);
                float[] x = new float[rate * 2];
                float[] goal = new float[N];
                goal[i] = -3;
                for (int j = 0; j < rate; j++)
                    x[j * 2] = (float) (.5 * Math.sin(2 * Math.PI * F[i] * j / rate));
                filters.process(x, x.length, goal, 0);
                double power = 0;
                for (int j = rate / 2; j < rate; j++) {
                    power += x[j * 2] * x[j * 2];
                    if (x[2 * j + 1] != 0)
                        throw new Error("leak");
                }
                double db = 10 * Math.log10(power * 16 / rate);
                if (!(Math.abs(db + 3) < .03))
                    throw new Error("gain " + db);
            }
            Filters f = new Filters(rate);
            float[] g = new float[N];
            Arrays.fill(g, 6);
            float[] data = new float[rate * 2];
            for (int i = 0; i < rate; i++)
                data[i * 2] = data[i * 2 + 1] = (float) Math.sin(2 * Math.PI * 90 * i / rate);
            f.process(data, data.length, g, 0);
            for (float v : data)
                if (!(Math.abs(v) < .981f))
                    throw new Error("clip");
        }
        System.out.println("PASS: DSP, stereo, bounds");
    }
}
