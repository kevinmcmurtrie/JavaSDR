package us.pixelmemory.kevin.sdr.resamplers;

import us.pixelmemory.kevin.sdr.FloatArrayConsumer;
import us.pixelmemory.kevin.sdr.firfilters.KernelTable;

/**
 * Like a float downsampler but process an array of individual values in parallel. The values across the array match phase exactly in the output,
 * so this can downsample correlated datastreams.
 *
 * @param <T>
 */
public class DownsamplerArray<T extends Throwable> implements FloatArrayConsumer<T> {
	private final KernelTable kernel;
	private final float destinationSampleRate;
	private final FloatArrayConsumer<T> out;
	private final float accumulators[][];
	private final float sums[];
	private float position; // -1 .. 1, dump on wrap
	private final float fraction;
	private final float kernelSpan;
	private final float outBuffer[];

	public float getSampleRate() {
		return destinationSampleRate;
	}

	public DownsamplerArray(final KernelTable kernel, final float sourceSampleRate, final float destinationSampleRate, final float frequencyCut, final int elementCount, final FloatArrayConsumer<T> out) {
		this.kernel = kernel;
		this.destinationSampleRate = destinationSampleRate;
		this.out = out;

		final int count = (int) Math.ceil(2 * kernel.A / frequencyCut);
		accumulators = new float[count][elementCount];
		outBuffer = new float[elementCount];
		sums = new float[count];
		position = -2f;
		fraction = 2f * destinationSampleRate / (sourceSampleRate * count);
		kernelSpan = kernel.getScale() * frequencyCut * count / 2f; // Oversized to account for the collector count being fractionally oversized
	}

	@Override
	public void accept(final float[] f) throws T {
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
			final float elements[] = accumulators[i];

			if (p > wrapThreshold) {
				if (p >= kernelSpan) {
					p -= 2f * kernelSpan;
				} else {
					final float k = kernel.getPreScaled(p);
					final float s = sums[i] + k;
					sums[i] = 0;

					for (int e = 0; e < elements.length; ++e) {
						outBuffer[e] = (f[e] * k + elements[e]) / s;
						elements[e] = 0;
					}

					out.accept(outBuffer);
					continue;
				}
			}

			final float k = kernel.getPreScaled(p);
			sums[i] += k;
			for (int e = 0; (e < f.length) && (e < elements.length); ++e) {
				elements[e] += f[e] * k;
			}
		}
	}

}
