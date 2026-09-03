package io.github.bilisummary.core;

/** Streaming interpolation retains phase across decoder buffers. */
public final class PcmResampler {
    public interface Sink {
        void sample(short value) throws Exception;
    }

    private final double step;
    private long index;
    private double next;
    private float previous;

    public PcmResampler(int inputRate) {
        if (inputRate < 8000 || inputRate > 384000) throw new IllegalArgumentException("不支持的采样率");
        step = inputRate / 16000.0;
    }

    public void sample(float value, Sink sink) throws Exception {
        if (index == 0) previous = value;
        while (next <= index) {
            double fraction = index == 0 ? 1 : next - (index - 1);
            float mixed = (float) (previous + (value - previous) * fraction);
            mixed = Math.max(-1, Math.min(1, mixed));
            sink.sample((short) Math.round(mixed * (mixed < 0 ? 32768 : 32767)));
            next += step;
        }
        previous = value;
        index++;
    }
}
