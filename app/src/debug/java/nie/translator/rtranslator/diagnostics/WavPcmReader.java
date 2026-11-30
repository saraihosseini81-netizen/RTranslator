package nie.translator.rtranslator.diagnostics;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Parses validated PCM WAV files into mono float PCM at 16 kHz for the Whisper pipeline.
 * Accepts PCM 16-bit or IEEE float 32-bit, mono or stereo; resamples with linear interpolation.
 */
final class WavPcmReader {
    static final int TARGET_SAMPLE_RATE = 16000;
    static final int MAX_BYTES = 15 * 1024 * 1024;
    static final double MAX_DURATION_SECONDS = 30.0;

    static final class Audio {
        final float[] samples;
        final int sampleRate;
        final double durationSeconds;

        Audio(float[] samples, int sampleRate, double durationSeconds) {
            this.samples = samples;
            this.sampleRate = sampleRate;
            this.durationSeconds = durationSeconds;
        }
    }

    static Audio read(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IllegalArgumentException("wav_missing");
        if (file.length() <= 44 || file.length() > MAX_BYTES) throw new IllegalArgumentException("wav_size");
        byte[] all = readFully(file);
        ByteBuffer buffer = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
        if (buffer.remaining() < 12) throw new IllegalArgumentException("wav_header");
        requireChunk(buffer, "RIFF");
        buffer.getInt(); // file size minus 8
        requireChunk(buffer, "WAVE");

        int audioFormat = -1;
        int channels = -1;
        int sampleRate = -1;
        int bitsPerSample = -1;
        byte[] pcm = null;

        while (buffer.remaining() >= 8) {
            byte[] idBytes = new byte[4];
            buffer.get(idBytes);
            String id = new String(idBytes, StandardCharsets.US_ASCII);
            int size = buffer.getInt();
            if (size < 0 || size > buffer.remaining()) throw new IllegalArgumentException("wav_chunk");
            int next = buffer.position() + size + (size & 1);
            if ("fmt ".equals(id)) {
                if (size < 16) throw new IllegalArgumentException("wav_fmt");
                audioFormat = buffer.getShort() & 0xffff;
                channels = buffer.getShort() & 0xffff;
                sampleRate = buffer.getInt();
                buffer.getInt(); // byte rate
                buffer.getShort(); // block align
                bitsPerSample = buffer.getShort() & 0xffff;
            } else if ("data".equals(id)) {
                pcm = new byte[size];
                buffer.get(pcm);
            }
            buffer.position(Math.min(next, buffer.limit()));
        }

        if (pcm == null) throw new IllegalArgumentException("wav_data_missing");
        if (audioFormat != 1 && audioFormat != 3) throw new IllegalArgumentException("wav_format");
        if (channels != 1 && channels != 2) throw new IllegalArgumentException("wav_channels");
        if (sampleRate < 8000 || sampleRate > 48000) throw new IllegalArgumentException("wav_sample_rate");
        if (audioFormat == 1 && bitsPerSample != 16) throw new IllegalArgumentException("wav_bits");
        if (audioFormat == 3 && bitsPerSample != 32) throw new IllegalArgumentException("wav_bits");

        float[] mono = toMonoFloat(pcm, audioFormat, channels, bitsPerSample);
        double duration = mono.length / (double) sampleRate;
        if (duration <= 0 || duration > MAX_DURATION_SECONDS) throw new IllegalArgumentException("wav_duration");
        float[] target = sampleRate == TARGET_SAMPLE_RATE ? mono : resampleLinear(mono, sampleRate, TARGET_SAMPLE_RATE);
        double targetDuration = target.length / (double) TARGET_SAMPLE_RATE;
        if (targetDuration <= 0 || targetDuration > MAX_DURATION_SECONDS) {
            throw new IllegalArgumentException("wav_duration");
        }
        return new Audio(target, TARGET_SAMPLE_RATE, targetDuration);
    }

    private static float[] toMonoFloat(byte[] pcm, int audioFormat, int channels, int bitsPerSample) {
        ByteBuffer samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
        int bytesPerSample = bitsPerSample / 8;
        int frameSize = bytesPerSample * channels;
        if (frameSize <= 0 || pcm.length % frameSize != 0) throw new IllegalArgumentException("wav_alignment");
        int frames = pcm.length / frameSize;
        float[] mono = new float[frames];
        for (int i = 0; i < frames; i++) {
            float left;
            float right = 0f;
            if (audioFormat == 1) {
                left = samples.getShort() / 32768.0f;
                if (channels == 2) right = samples.getShort() / 32768.0f;
            } else {
                left = samples.getFloat();
                if (channels == 2) right = samples.getFloat();
                if (!Float.isFinite(left) || (channels == 2 && !Float.isFinite(right))) {
                    throw new IllegalArgumentException("wav_non_finite");
                }
            }
            float mixed = channels == 1 ? left : 0.5f * (left + right);
            if (!Float.isFinite(mixed)) throw new IllegalArgumentException("wav_non_finite");
            mono[i] = mixed;
        }
        return mono;
    }

    private static float[] resampleLinear(float[] input, int fromRate, int toRate) {
        if (input.length == 0) return input;
        long outLength = Math.max(1L, (input.length * (long) toRate + fromRate - 1) / fromRate);
        if (outLength > TARGET_SAMPLE_RATE * (long) MAX_DURATION_SECONDS + 1) {
            throw new IllegalArgumentException("wav_duration");
        }
        float[] output = new float[(int) outLength];
        double ratio = (double) fromRate / (double) toRate;
        for (int i = 0; i < output.length; i++) {
            double src = i * ratio;
            int i0 = (int) Math.floor(src);
            int i1 = Math.min(i0 + 1, input.length - 1);
            double frac = src - i0;
            output[i] = (float) ((1.0 - frac) * input[i0] + frac * input[i1]);
        }
        return output;
    }

    private static void requireChunk(ByteBuffer buffer, String expected) {
        byte[] id = new byte[4];
        buffer.get(id);
        if (!expected.equals(new String(id, StandardCharsets.US_ASCII))) {
            throw new IllegalArgumentException("wav_header");
        }
    }

    private static byte[] readFully(File file) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            if (length > MAX_BYTES) throw new IllegalArgumentException("wav_size");
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) length);
            byte[] chunk = new byte[8192];
            int read;
            while ((read = raf.read(chunk)) >= 0) {
                out.write(chunk, 0, read);
                if (out.size() > MAX_BYTES) throw new IllegalArgumentException("wav_size");
            }
            return out.toByteArray();
        }
    }

    private WavPcmReader() {}
}
