package studio.walnut.eq;
import android.media.audiofx.*;
import android.media.audiofx.DynamicsProcessing.*;
import android.os.SystemClock;
import android.util.Log;
import static studio.walnut.eq.Tone.*;

final class External {
    final int session;
    final String name;
    DynamicsProcessing dp;
    Equalizer eq;
    Visualizer vis;
    Analysis meter;
    byte[] bytes;
    float[] samples;
    long last, check;
    boolean live, failed, blocked;
    float[] applied, desired;
    float appliedPad;
    Engine.Options options;
    External(int id, String name, Engine.Options o, boolean permission) {
        session = id;
        this.name = name;
        last = SystemClock.elapsedRealtime();
        try {
            Config.Builder b = new Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                    true, N, false, 0, false, 0, true);
            b.setPreferredFrameDuration(32f);
            Eq stage = new Eq(true, true, N);
            for (int i = 0; i < N; i++) stage.setBand(i, new EqBand(true, EDGE[i], 0));
            b.setPreEqAllChannelsTo(stage);
            b.setLimiterAllChannelsTo(new Limiter(true, true, 0, 2, 100, 12, -.8f, 0));
            dp = new DynamicsProcessing(5, id, b.build());
            if (dp.getChannelCount() < 1 || !dp.hasControl())
                throw new IllegalStateException();
            apply(o, true);
        } catch (RuntimeException ex) {
            Log.w("Walnut", "DynamicsProcessing unavailable", ex);
            release(dp);
            dp = null;
            try {
                eq = new Equalizer(5, id);
                if (eq.getNumberOfBands() < 1 || !eq.hasControl())
                    throw new IllegalStateException();
                apply(o, true);
            } catch (RuntimeException e) {
                Log.w("Walnut", "EQ unavailable", e);
                release(eq);
                eq = null;
                failed = true;
            }
        }
        if (!failed)
            analyzer(permission, o);
    }
    static void release(AudioEffect e) {
        if (e != null)
            try {
                e.release();
            } catch (RuntimeException ignored) {
            }
    }
    void stopAnalyzer() {
        if (vis != null)
            try {
                vis.release();
            } catch (RuntimeException ignored) {
            }
        vis = null;
        meter = null;
        live = false;
    }
    void analyzer(boolean permission, Engine.Options o) {
        stopAnalyzer();
        blocked = false;
        if (!permission || o.strength == 0 || !o.on)
            return;
        try {
            vis = new Visualizer(session);
            int n = Integer.highestOneBit(Math.min(4096, Visualizer.getCaptureSizeRange()[1]));
            if (n < 256)
                throw new IllegalStateException();
            if (!vis.getEnabled())
                vis.setCaptureSize(n);
            n = vis.getCaptureSize();
            if (n < 256 || n > 8192 || Integer.bitCount(n) != 1 || vis.setEnabled(true) != 0)
                throw new IllegalStateException();
            meter = new Analysis(n);
            bytes = new byte[n];
            samples = new float[n];
        } catch (RuntimeException e) {
            Log.w("Walnut", "No analysis", e);
            stopAnalyzer();
            blocked = true;
        }
    }
    AudioEffect effect() {
        return dp != null ? dp : eq;
    }
    String backend() {
        return failed ? "Нет EQ" : dp != null ? "DynamicsProcessing" : "Android EQ";
    }
    void apply(Engine.Options o, boolean force) {
        AudioEffect fx = effect();
        if (!fx.hasControl())
            throw new IllegalStateException("control");
        float[] v = o.comparing ? new float[N]
                : meter == null ? o.base
                                : o.tuning.apply(meter.delta, o.strength);
        float pad = o.gain;
        float[] read = new float[N];
        if (dp != null) {
            if (force || pad != appliedPad)
                dp.setInputGainAllChannelsTo(pad);
            for (int i = 0; i < N; i++)
                if (force || desired == null || v[i] != desired[i])
                    dp.setPreEqBandAllChannelsTo(i, new EqBand(true, EDGE[i], v[i]));
            for (int i = 0; i < N; i++) {
                if (!force && applied != null && desired != null && v[i] == desired[i]) {
                    read[i] = applied[i];
                    continue;
                }
                EqBand band = dp.getPreEqBandByChannelIndex(0, i);
                read[i] = band.getGain();
                if (!band.isEnabled() || Math.abs(read[i] - v[i]) > .15
                        || Math.abs(band.getCutoffFrequency() - EDGE[i]) > 2)
                    throw new IllegalStateException("band");
            }
            if ((force || pad != appliedPad) && Math.abs(dp.getInputGainByChannelIndex(0) - pad) > .2)
                throw new IllegalStateException("gain");
        } else {
            short[] range = eq.getBandLevelRange();
            int count = eq.getNumberOfBands();
            for (short k = 0; k < count; k++) {
                float band = interp(v, eq.getCenterFreq(k) / 1000.0) + pad;
                eq.setBandLevel(k, (short) clip(Math.round(band * 100), range[0], range[1]));
            }
            for (int i = 0; i < N; i++) {
                short k = eq.getBand(F[i] * 1000);
                if (k < 0 || k >= count)
                    k = (short) (count - 1);
                read[i] = tenth(eq.getBandLevel(k) / 100f - pad);
            }
        }
        if (fx.getEnabled() != o.on && fx.setEnabled(o.on) != AudioEffect.SUCCESS)
            throw new IllegalStateException();
        if (fx.getEnabled() != o.on)
            throw new IllegalStateException();
        options = o;
        desired = v;
        applied = read;
        appliedPad = pad;
    }
    boolean tick(Engine.Options o, boolean permission) {
        if (failed)
            return false;
        boolean change = o != options;
        long now = SystemClock.elapsedRealtime();
        if (change && ((options.strength == 0) != (o.strength == 0) || options.on != o.on))
            analyzer(permission, o);
        if (vis != null) {
            try {
                if (vis.getWaveForm(bytes) != Visualizer.SUCCESS)
                    throw new IllegalStateException();
                for (int i = 0; i < bytes.length; i++) samples[i] = ((bytes[i] & 255) - 128) / 128f;
                meter.ingest(samples, vis.getSamplingRate() / 1000);
            } catch (RuntimeException e) {
                stopAnalyzer();
                blocked = true;
                change = true;
            }
        }
        if (now - last >= STEP_MS) {
            last = now - last >= 2 * STEP_MS ? now : last + STEP_MS;
            if (meter != null) {
                boolean hadSignal = live;
                live = meter.step();
                change |= hadSignal != live
                        || !o.comparing
                                && !java.util.Arrays.equals(desired, o.tuning.apply(meter.delta, o.strength));
            }
        }
        boolean verify = now - check > 3000;
        if (change || verify) {
            if (verify)
                check = now;
            try {
                apply(o, verify);
            } catch (RuntimeException e) {
                Log.w("Walnut", "Lost effect", e);
                failed = true;
                close();
            }
            return true;
        }
        return false;
    }
    void close() {
        stopAnalyzer();
        release(dp);
        release(eq);
        dp = null;
        eq = null;
    }
}
