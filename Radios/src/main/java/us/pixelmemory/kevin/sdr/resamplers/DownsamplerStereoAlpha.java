package us.pixelmemory.kevin.sdr.resamplers;

import us.pixelmemory.kevin.sdr.FloatPairConsumer;
import us.pixelmemory.kevin.sdr.FloatTripleConsumer;
import us.pixelmemory.kevin.sdr.firfilters.KernelTable;

public class DownsamplerStereoAlpha<T extends Throwable> implements FloatTripleConsumer<T> {
	private final KernelTable kernel;
	private final float destinationSampleRate;
	private final FloatPairConsumer<T> out;
	private final float accumulatorsLR[];
	private final float sums[];
	private float position; // -1 .. 1, dump on wrap
	private final float fraction;
	private final float kernelSpan;

	public float getSampleRate() {
		return destinationSampleRate;
	}

	public DownsamplerStereoAlpha(final KernelTable kernel, final float sourceSampleRate, final float destinationSampleRate, final float frequencyCut, final FloatPairConsumer<T> out) {
		this.kernel = kernel;
		this.destinationSampleRate = destinationSampleRate;
		this.out = out;

		final int count = (int) Math.ceil(2 * kernel.A / frequencyCut);
		accumulatorsLR = new float[2 * count];
		sums = new float[count];
		position = -2f;
		fraction = 2f * destinationSampleRate / (sourceSampleRate * count);
		kernelSpan = kernel.getScale() * frequencyCut * count / 2f; // Oversized to account for the collector count being fractionally oversized
	}

	@Override
	public void accept(final float left, final float right, final float alpha) throws T {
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
					final float k = kernel.getPreScaled(p) * alpha;
					final float s = sums[i] + k;
					sums[i] = 0;
					final float l = (left * k + accumulatorsLR[2 * i]) / s;
					final float r = (right * k + accumulatorsLR[2 * i + 1]) / s;
					accumulatorsLR[2 * i] = 0;
					accumulatorsLR[2 * i + 1] = 0;
					out.accept(l, r);
					continue;
				}
			}

			final float k = kernel.getPreScaled(p);
			sums[i] += k;
			accumulatorsLR[2 * i] += left * k;
			accumulatorsLR[2 * i + 1] += right * k;
		}
	}
}
