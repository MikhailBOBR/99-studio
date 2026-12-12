package studio.walnut.eq;
import android.media.*;
import android.app.*;
import android.os.*;
import android.content.*;
import android.media.audiofx.*;
import android.util.Log;
import java.util.*;

public class Measure extends Activity {
    static final int[] freq = {1, 2, 4, 8, 15, 30, 60, 107, 154, 256};
    static final double[] amp = {.38, .47, .42, .33, .32, .28, .22, .21, .21, .20};
    static final int n = 1024;
    AudioTrack a;
    volatile boolean end;
    void msg(String x) {
        Log.i("OUTPUT_TEST", x);
    }
    void measure() throws Exception {
        float[] x = new float[n * 2];
        double max = 0;
        for (int j = 0; j < n; j++) {
            double v = 0;
            for (int i = 0; i < 10; i++) v += amp[i] * Math.sin(2 * Math.PI * freq[i] * j / n + 2.7 * i * i);
            x[2 * j] = x[2 * j + 1] = (float) v;
            max = Math.max(max, Math.abs(v));
        }
        for (int i = 0; i < x.length; i++) x[i] *= .9 / max;
        a = new AudioTrack.Builder()
                    .setContext(this)
                    .setAudioAttributes(
                            new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                    .setAudioFormat(new AudioFormat.Builder()
                                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                                            .setSampleRate(48000)
                                            .build())
                    .setBufferSizeInBytes(48000 * 2)
                    .build();
        a.play();
        new Thread(() -> {
            while (!end && a.write(x, 0, x.length, AudioTrack.WRITE_BLOCKING) > 0) {
            }
        }).start();
        Thread.sleep(800);
        Visualizer v = new Visualizer(0);
        v.setCaptureSize(n);
        v.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED);
        v.setMeasurementMode(Visualizer.MEASUREMENT_MODE_PEAK_RMS);
        v.setEnabled(true);
        msg("rate=" + a.getSampleRate() + " fmt=" + a.getAudioFormat() + " monitor=" + v.getSamplingRate()
                + " session=" + a.getAudioSessionId());
        byte[] y = new byte[n];
        Visualizer.MeasurementPeakRms m = new Visualizer.MeasurementPeakRms();
        External fx = null;
        for (int device = -1; device < 3; device++) {
            Engine.Options o = null;
            if (device >= 0) {
                android.content.SharedPreferences p = getSharedPreferences("measure", 0);
                p.edit().putInt("headphones", device).apply();
                o = new Engine.Options(p);
                if (fx == null)
                    fx = new External(a.getAudioSessionId(), "test", o, true);
            }
            for (int k = 0; k < (device < 0 ? 8 : 55); k++) {
                if (fx != null)
                    fx.tick(o, true);
                Thread.sleep(38);
            }
            double[] r = new double[10];
            double rms = 0;
            int count = 0;
            for (int k = 0; k < 16; k++) {
                if (fx != null)
                    fx.tick(o, true);
                Thread.sleep(45);
                if (v.getWaveForm(y) != 0 || v.getMeasurementPeakRms(m) != 0)
                    continue;
                double[] bins = new double[10];
                double sum = 0;
                for (int i = 0; i < 10; i++) {
                    double s = 0, c = 0;
                    for (int j = 0; j < n; j++) {
                        int z = (y[j] & 255) - 128;
                        double angle = 2 * Math.PI * freq[i] * j / n;
                        s += z * Math.sin(angle);
                        c += z * Math.cos(angle);
                    }
                    bins[i] = s * s + c * c;
                    sum += bins[i];
                }
                if (sum > 1e5) {
                    for (int i = 0; i < 10; i++) r[i] += bins[i] / sum;
                    rms += m.mRms;
                    count++;
                }
            }
            String log = "dev=" + device + " samples=" + count + " rms=" + rms / (100 * count) + " norm=";
            for (int i = 0; i < 10; i++)
                log += String.format(Locale.US, "%.2f ", 10 * Math.log10(r[i] / count));
            if (fx != null)
                log += "pad=" + fx.appliedPad + " curve=" + Arrays.toString(fx.applied) + " " + fx.backend()
                        + " live=" + fx.live;
            msg(log + " rate=" + a.getSampleRate() + " underruns=" + a.getUnderrunCount());
        }
        if (fx != null)
            fx.close();
        v.release();
        end = true;
        a.stop();
        a.release();
        msg("DONE");
    }
    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        new Thread(() -> {
            try {
                measure();
            } catch (Throwable e) {
                Log.e("OUTPUT_TEST", "error", e);
            } finally {
                end = true;
            }
        }).start();
    }
}
