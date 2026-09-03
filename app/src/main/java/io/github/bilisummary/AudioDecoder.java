package io.github.bilisummary;

import android.media.*;

import io.github.bilisummary.core.*;

import java.io.*;
import java.nio.*;

/** Native MediaCodec -> mono 16 kHz PCM WAV. At 540 s each upload is < 17 MiB. */
public final class AudioDecoder {
    public interface ChunkConsumer {
        void accept(File wav, double offset, int index) throws Exception;
    }

    public static void decode(
            File source, File dir, int chunkSeconds, TaskToken token, ChunkConsumer consumer)
            throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        WavWriter writer = new WavWriter(dir, chunkSeconds, token, consumer);
        try {
            extractor.setDataSource(source.getAbsolutePath());
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    format = f;
                    extractor.selectTrack(i);
                    break;
                }
            }
            if (format == null) throw new IOException("该音频格式无法在此设备解码。");
            String mime = format.getString(MediaFormat.KEY_MIME);
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();
            int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                    channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
                    encoding = AudioFormat.ENCODING_PCM_16BIT;
            PcmResampler resampler = new PcmResampler(rate);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false, outputDone = false;
            long lastProgress = System.nanoTime();
            while (!outputDone) {
                token.check();
                if (!inputDone) {
                    int slot = codec.dequeueInputBuffer(10000);
                    if (slot >= 0) {
                        ByteBuffer input = codec.getInputBuffer(slot);
                        if (input == null) throw new IOException("无法读取解码缓冲区");
                        int size = extractor.readSampleData(input, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(
                                    slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(slot, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                        lastProgress = System.nanoTime();
                    }
                }
                int slot = codec.dequeueOutputBuffer(info, 10000);
                if (slot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = codec.getOutputFormat();
                    int newRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    encoding =
                            f.containsKey(MediaFormat.KEY_PCM_ENCODING)
                                    ? f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                    : AudioFormat.ENCODING_PCM_16BIT;
                    if (newRate != rate) {
                        rate = newRate;
                        resampler = new PcmResampler(rate);
                    }
                    if (encoding != AudioFormat.ENCODING_PCM_16BIT
                            && encoding != AudioFormat.ENCODING_PCM_FLOAT)
                        throw new IOException("设备返回了不支持的 PCM 格式。");
                } else if (slot >= 0) {
                    ByteBuffer output = codec.getOutputBuffer(slot);
                    try {
                        if (output != null && info.size > 0) {
                            output.position(info.offset);
                            output.limit(info.offset + info.size);
                            output.order(ByteOrder.LITTLE_ENDIAN);
                            int bytes = encoding == AudioFormat.ENCODING_PCM_FLOAT ? 4 : 2;
                            if (channels < 1) throw new IOException("音轨声道数无效。");
                            while (output.remaining() >= channels * bytes) {
                                float mono = 0;
                                for (int c = 0; c < channels; c++)
                                    mono +=
                                            encoding == AudioFormat.ENCODING_PCM_FLOAT
                                                    ? output.getFloat()
                                                    : output.getShort() / 32768f;
                                resampler.sample(mono / channels, writer::sample);
                            }
                        }
                    } finally {
                        codec.releaseOutputBuffer(slot, false);
                    }
                    outputDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    lastProgress = System.nanoTime();
                }
                if (System.nanoTime() - lastProgress > 60_000_000_000L)
                    throw new IOException("音频解码超时。");
            }
            writer.finish();
        } finally {
            writer.close();
            if (codec != null) {
                try {
                    codec.stop();
                } catch (Exception ignored) {
                }
                codec.release();
            }
            extractor.release();
        }
    }

    private static final class WavWriter implements AutoCloseable {
        private final File dir;
        private final long limit;
        private final TaskToken token;
        private final ChunkConsumer consumer;
        private File file;
        private OutputStream out;
        private long samples, total;
        private int index;

        WavWriter(File d, int seconds, TaskToken t, ChunkConsumer c) {
            dir = d;
            limit = seconds * 16000L;
            token = t;
            consumer = c;
        }

        void sample(short value) throws Exception {
            if (out == null) {
                file = File.createTempFile("chunk-", ".wav", dir);
                out = new BufferedOutputStream(new FileOutputStream(file));
                out.write(new byte[44]);
            }
            out.write(value & 255);
            out.write((value >> 8) & 255);
            samples++;
            if (samples % 16000 == 0) token.check();
            if (samples >= limit) flush();
        }

        void flush() throws Exception {
            if (out == null) return;
            out.close();
            out = null;
            try {
                ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
                h.putInt(0x46464952)
                        .putInt((int) (36 + samples * 2))
                        .putInt(0x45564157)
                        .putInt(0x20746d66)
                        .putInt(16)
                        .putShort((short) 1)
                        .putShort((short) 1)
                        .putInt(16000)
                        .putInt(32000)
                        .putShort((short) 2)
                        .putShort((short) 16)
                        .putInt(0x61746164)
                        .putInt((int) (samples * 2));
                try (RandomAccessFile f = new RandomAccessFile(file, "rw")) {
                    f.write(h.array());
                }
                token.check();
                consumer.accept(file, total / 16000.0, ++index);
                total += samples;
                samples = 0;
            } finally {
                if (file != null) file.delete();
                file = null;
            }
        }

        void finish() throws Exception {
            flush();
            if (total == 0) throw new IOException("音频解码未产生任何内容。");
        }

        public void close() {
            if (out != null)
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            if (file != null) file.delete();
        }
    }
}
