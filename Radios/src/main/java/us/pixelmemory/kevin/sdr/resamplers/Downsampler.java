package us.pixelmemory.kevin.sdr.resamplers;

import us.pixelmemory.kevin.sdr.FloatConsumer;
import us.pixelmemory.kevin.sdr.firfilters.KernelTable;

public class Downsampler<T extends Throwable> implements FloatConsumer<T> {
	private final KernelTable kernel;
	private final float destinationSampleRate;
	private final FloatConsumer<T> out;
	private final float accumulators[];
	private final float sums[];
	private final float fraction;
	private final float kernelSpan;
	private float position; // -1 .. 1, dump on wrap

	public float getSampleRate() {
		return destinationSampleRate;
	}

	public Downsampler(final KernelTable kernel, final float sourceSampleRate, final float destinationSampleRate, final float frequencyCut, final FloatConsumer<T> out) {
		this.kernel = kernel;
		this.destinationSampleRate = destinationSampleRate;
		this.out = out;

		final int count = (int) Math.ceil(2 * kernel.A / frequencyCut);
		accumulators = new float[count];
		sums = new float[count];
		position = -2f;
		fraction = 2f * destinationSampleRate / (sourceSampleRate * count);
		kernelSpan = kernel.getScale() * frequencyCut * count / 2f; // Oversized to account for the collector count being fractionally oversized
	}

	@Override
	public void accept(final float f) throws T {
		// p and related are pre-multiplied by kernelSpan for performance

		final int count = sums.length;
		final float wrapThreshold = kernelSpan * (1 - fraction);
		final float inc = (2f * kernelSpan) / count;
		float p = position * kernelSpan;

		position += fraction;
		if (position >= 1.0f) {
			position -= 2.0f;
		}

		for (int i = 0; i < count; ++i, p += inc) {
			if (p > wrapThreshold) {
				if (p >= kernelSpan) {
					p -= 2f * kernelSpan;
				} else {
					final float k = kernel.getPreScaled(p);
					final float result = (f * k + accumulators[i]) / (k + sums[i]);
					accumulators[i] = 0;
					sums[i] = 0;
					out.accept(result);
					continue;
				}
			}

			final float k = kernel.getPreScaled(p);
			sums[i] += k;
			accumulators[i] += f * k;
		}
	}
}
