package us.pixelmemory.kevin.sdr.resamplers;

import us.pixelmemory.kevin.sdr.IQSample;
import us.pixelmemory.kevin.sdr.IQSampleConsumer;
import us.pixelmemory.kevin.sdr.firfilters.KernelTable;

public class DownsamplerIQ<T extends Throwable> implements IQSampleConsumer<T> {
	private final KernelTable kernel;
	private final float destinationSampleRate;
	private final IQSampleConsumer<T> out;
	private final float accumulatorsIQ[];
	private final float sums[];
	private float position; // -1 .. 1, dump on wrap
	private final float fraction;
	private final float kernelSpan;
	private final IQSample outIQ = new IQSample();

	public float getSampleRate() {
		return destinationSampleRate;
	}

	public DownsamplerIQ(final KernelTable kernel, final float sourceSampleRate, final float destinationSampleRate, final float frequencyCut, final IQSampleConsumer<T> out) {
		this.kernel = kernel;
		this.destinationSampleRate = destinationSampleRate;
		this.out = out;

		final int count = (int) Math.ceil(2 * kernel.A / frequencyCut);
		accumulatorsIQ = new float[2 * count];
		sums = new float[count];
		position = -2f;
		fraction = 2f * destinationSampleRate / (sourceSampleRate * count);
		kernelSpan = kernel.getScale() * frequencyCut * count / 2f; // Oversized to account for the collector count being fractionally oversized
	}

	@Override
	public void accept(final IQSample iq) throws T {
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
					final float s = sums[i] + k;
					sums[i] = 0;
					outIQ.in = (iq.in * k + accumulatorsIQ[2 * i]) / s;
					outIQ.quad = (iq.quad * k + accumulatorsIQ[2 * i + 1]) / s;
					accumulatorsIQ[2 * i] = 0;
					accumulatorsIQ[2 * i + 1] = 0;
					out.accept(outIQ);
					continue;
				}
			}
			
			final float k = kernel.getPreScaled(p);
			sums[i] += k;
			accumulatorsIQ[2 * i] += iq.in * k;
			accumulatorsIQ[2 * i + 1] += iq.quad * k;
		}
	}
}
