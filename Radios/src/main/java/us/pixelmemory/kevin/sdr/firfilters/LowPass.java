package us.pixelmemory.kevin.sdr.firfilters;

public record LowPass(KernelTable kernel, float highBand) implements FilterBuilder {
	@Override
	public LowPassFIR build(final float sampleRate) {
		final float highScale = (float) (2d * kernel.getScale() * highBand / sampleRate);
		final int highLatency = (int) Math.ceil(0.5 * kernel.A * sampleRate / highBand);
		float highSum = 0f;
		float highLzPos = -highLatency * highScale;
		for (int i = -highLatency; i <= highLatency; ++i, highLzPos += highScale) {
			highSum += kernel.getPreScaled(highLzPos);
		}
		return new LowPassFIR(kernel, highScale, highLatency, highSum);
	}

	record LowPassFIR(KernelTable kernel, float highScale, int latency, float sum) implements FilterFIR {
		@Override
		public float apply(final float[] circBuf, final int pos) {
			final int mask = circBuf.length - 1;
			final int highStart = pos - latency;
			final int highEnd = pos + latency;
			float highLzPos = -latency * highScale;
			float highAcc = 0f;
			for (int i = highStart; i <= highEnd; ++i, highLzPos += highScale) {
				highAcc += kernel.getPreScaled(highLzPos) * circBuf[i & mask];
			}
			return highAcc / sum;
		}
	}
}