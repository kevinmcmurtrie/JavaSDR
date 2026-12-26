package us.pixelmemory.kevin.sdr.firfilters;

public record HighPass(KernelTable kernel, float lowBand) implements FilterBuilder {
	@Override
	public FilterFIR build(final float sampleRate) {
		final int lowLatency = (int) Math.ceil(0.5 * kernel.A * sampleRate / lowBand);
		final float lowScale = (float) (2d * kernel.getScale() * lowBand / sampleRate);
		float lowSum = 0f;
		float lowLzPos = -lowLatency * lowScale;
		for (int i = -lowLatency; i <= lowLatency; ++i, lowLzPos += lowScale) {
			lowSum += kernel.getPreScaled(lowLzPos);
		}
		return new HighPassFIR(kernel, lowScale, lowLatency, lowSum);
	}

	record HighPassFIR(KernelTable kernel, float lowScale, int latency, float sum) implements FilterFIR {
		@Override
		public float apply(final float[] circBuf, final int pos) {
			final int mask = circBuf.length - 1;
			final int highStart = pos - latency;
			final int highEnd = pos + latency;
			float lowLzPos = -latency * lowScale;
			float highAcc = 0f;
			for (int i = highStart; i <= highEnd; ++i, lowLzPos += lowScale) {
				highAcc += kernel.getPreScaled(lowLzPos) * circBuf[i & mask];
			}
			return circBuf[pos] - highAcc / sum;
		}
	}
}