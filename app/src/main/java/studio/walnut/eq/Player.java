package studio.walnut.eq;
import android.media.*;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.os.*;
import java.nio.*;
import static studio.walnut.eq.Tone.*;

final class Player {
    final Engine service;
    MediaExtractor ex;
    MediaCodec codec;
    AudioTrack track;
    AudioFocusRequest focus;
    boolean playing, hasFocus, done, inputEnd, complete;
    String name = "Аудиофайл";
    int channels, rate, encoding, duration, start, position, fill, tick;
    long lastUi, frames;
    boolean live;
    float[] pcm = new float[8192], window = new float[4096], values = new float[N];
    Analysis meter = new Analysis(window.length);
    Filters filters;
    MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    Engine.Options settings;
    float gain;
    final AudioAttributes attr = new AudioAttributes.Builder()
                                         .setUsage(AudioAttributes.USAGE_MEDIA)
                                         .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                         .build();
    Player(Engine s) {
        service = s;
    }
    void open(Uri uri) throws Exception {
        try (Cursor c = service.getContentResolver().query(
                     uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null)
                name = c.getString(0);
        } catch (Exception ignored) {
        }
        ex = new MediaExtractor();
        ex.setDataSource(service, uri, null);
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat m = ex.getTrackFormat(i);
            String type = m.getString(MediaFormat.KEY_MIME);
            if (type != null && type.startsWith("audio/")) {
                ex.selectTrack(i);
                duration = m.containsKey(MediaFormat.KEY_DURATION)
                        ? (int) (m.getLong(MediaFormat.KEY_DURATION) / 1000)
                        : 0;
                if (!type.equals("audio/raw")) {
                    codec = MediaCodec.createDecoderByType(type);
                    codec.configure(m, null, null, 0);
                    codec.start();
                } else
                    configure(m);
                focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                                .setAudioAttributes(attr)
                                .setOnAudioFocusChangeListener(
                                        change
                                        -> {
                                            if (service.player == this && change < 0)
                                                pause();
                                        },
                                        service.worker)
                                .build();
                play();
                return;
            }
        }
        throw new IllegalArgumentException();
    }
    void configure(MediaFormat m) {
        if (track != null) {
            track.release();
            track = null;
        }
        channels = m.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        rate = m.getInteger(MediaFormat.KEY_SAMPLE_RATE);
        encoding = m.containsKey(MediaFormat.KEY_PCM_ENCODING) ? m.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                                               : AudioFormat.ENCODING_PCM_16BIT;
        if (channels < 1 || channels > 2 || rate < 8000 || rate > 192000)
            throw new IllegalArgumentException();
        int windowSize = Math.min(8192, Integer.highestOneBit(rate / STEPS));
        window = new float[windowSize];
        meter = new Analysis(windowSize);
        fill = tick = 0;
        int min = AudioTrack.getMinBufferSize(
                rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT);
        track = new AudioTrack.Builder()
                        .setAudioAttributes(attr)
                        .setAudioFormat(new AudioFormat.Builder()
                                                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                                                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                                                .setSampleRate(rate)
                                                .build())
                        .setBufferSizeInBytes((Math.max(min, rate * 3 / 4) + 7) & ~7)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build();
        filters = new Filters(rate);
        frames = 0;
        if (playing)
            track.play();
    }
    void pause() {
        playing = false;
        if (track != null)
            track.pause();
        if (hasFocus) {
            service.audio.abandonAudioFocusRequest(focus);
            hasFocus = false;
        }
        service.report();
    }
    void play() {
        if (complete)
            seek(0);
        if (!hasFocus)
            hasFocus = service.audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if (hasFocus) {
            playing = true;
            if (track != null)
                track.play();
        }
        service.report();
    }
    void seek(int ms) {
        if (track != null) {
            track.pause();
            track.flush();
            filters = new Filters(rate);
            if (playing)
                track.play();
        }
        ex.seekTo(ms * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
        if (codec != null)
            codec.flush();
        start = position = (int) Math.max(0, ex.getSampleTime() / 1000);
        inputEnd = done = complete = live = false;
        frames = fill = tick = 0;
        meter = new Analysis(window.length);
        settings = null;
        service.report();
    }
    float read(ByteBuffer buf) {
        switch (encoding) {
            case 4:
                return buf.getFloat();
            case 3:
                return ((buf.get() & 255) - 128) / 128f;
            case 21:
                return ((buf.get() & 255) | ((buf.get() & 255) << 8) | (buf.get() << 16)) / 8388608f;
            case 22:
                return buf.getInt() / 2147483648f;
            case 2:
                return buf.getShort() / 32768f;
            default:
                throw new IllegalArgumentException();
        }
    }
    void update() {
        settings = Engine.options;
        values = settings.on && !settings.comparing ? settings.tuning.apply(meter.delta, settings.strength)
                                                    : new float[N];
        gain = settings.on ? settings.gain : 0;
    }
    void output(ByteBuffer buf) {
        buf.order(ByteOrder.LITTLE_ENDIAN);
        int n = 0;
        while (buf.hasRemaining()) {
            float a = read(buf), b = channels == 1 ? a : read(buf);
            pcm[n++] = a;
            pcm[n++] = b;
            window[fill++] = (a + b) * .5f;
            if (fill == window.length) {
                meter.ingest(window, rate);
                fill = 0;
            }
            if (++tick >= rate / STEPS) {
                tick = 0;
                live = meter.step();
                update();
            }
            if (n >= 2048 || !buf.hasRemaining()) {
                if (settings != Engine.options)
                    update();
                if (settings.on || filters.gain < .99999)
                    filters.process(pcm, n, values, gain);
                int sent = 0;
                while (sent < n) {
                    int count = track.write(pcm, sent, n - sent, AudioTrack.WRITE_BLOCKING);
                    if (count <= 0)
                        throw new IllegalStateException();
                    sent += count;
                }
                frames += n / 2;
                n = 0;
            }
        }
    }
    final ByteBuffer raw = ByteBuffer.allocateDirect(1024 * 1024);
    void pump() {
        if (!playing)
            return;
        if (!done) {
            if (codec == null) {
                raw.clear();
                int n = ex.readSampleData(raw, 0);
                if (n <= 0)
                    done = true;
                else {
                    raw.position(0).limit(n);
                    output(raw);
                    ex.advance();
                }
            } else {
                if (!inputEnd) {
                    int i = codec.dequeueInputBuffer(1500);
                    if (i >= 0) {
                        ByteBuffer b = codec.getInputBuffer(i);
                        b.clear();
                        int n = ex.readSampleData(b, 0);
                        if (n < 0) {
                            inputEnd = true;
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int index = codec.dequeueOutputBuffer(info, 3000);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED)
                    configure(codec.getOutputFormat());
                if (index >= 0) {
                    if (info.size > 0) {
                        if (track == null)
                            configure(codec.getOutputFormat(index));
                        output(codec.getOutputBuffer(index));
                    }
                    codec.releaseOutputBuffer(index, false);
                    done = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                }
            }
        }
        if (track != null) {
            long played = track.getPlaybackHeadPosition() & 0xffffffffL;
            position = start + (int) (played * 1000 / rate);
            if (done && played >= frames) {
                complete = true;
                pause();
            }
        } else if (done)
            throw new IllegalStateException();
        long t = SystemClock.elapsedRealtime();
        if (t - lastUi >= STEP_MS || settings != Engine.state.applied || values != Engine.state.v) {
            lastUi = t;
            service.report();
        }
    }
    void close() {
        if (hasFocus)
            service.audio.abandonAudioFocusRequest(focus);
        if (track != null)
            try {
                track.pause();
                track.flush();
                track.release();
            } catch (Exception ignored) {
            }
        if (codec != null)
            try {
                codec.release();
            } catch (Exception ignored) {
            }
        if (ex != null)
            ex.release();
    }
}
