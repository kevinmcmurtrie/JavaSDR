package us.pixelmemory.kevin.sdr.firfilters;

/**
 * KernelTable A should be a higher size for narrower bands. If the bandwidth is too narrow and the KernelTable size too low,
 * there will be out of band ringing that goes in and out of phase. This is the window distortion of the KernelTable excessively amplified.
 */
public record BandPass(KernelTable kernel, float lowCut, float highCut) implements FilterBuilder {

	@Override
	public BandPassFIR build(final float sampleRate) {
		// Kernel distance for half wave
		final int lowLatency = (int) (0.5 * kernel.A * sampleRate / lowCut);
		final int highLatency = (int) (0.5 * kernel.A * sampleRate / highCut);
		final float lowScale = (float) (kernel.getScale() * 2d * lowCut / sampleRate);
		final float highScale = (float) (kernel.getScale() * 2d * highCut / sampleRate);

		// Test run at center frequency to get filter gain.
		// I don't know the formula to compensate for the gain drifting as lowScale and highScale converge.
		final double clockRate = (lowCut + highCut) * Math.PI / sampleRate;
		if (Math.abs(clockRate) >= Math.PI) {
			throw new IllegalArgumentException("Sample rate too low");
		}

		double lowSum = 0;
		double highSum = 0;
		double lowAcc = 0;
		double highAcc = 0;

		// Lowest end of larger low band
		for (int i = -lowLatency; i < -highLatency; ++i) {
			final double sample = Math.cos(i * clockRate);
			final float lzLow = kernel.getPreScaled(lowScale * i);
			lowSum += lzLow;
			lowAcc += lzLow * sample;
		}

		// Overlapping area
		for (int i = -highLatency; i <= highLatency; ++i) {
			final double sample = Math.cos(i * clockRate);
			final float lzLow = kernel.getPreScaled(lowScale * i);
			lowSum += lzLow;
			lowAcc += lzLow * sample;
			final float lzHigh = kernel.getPreScaled(highScale * i);
			highSum += lzHigh;
			highAcc += lzHigh * sample;
		}

		// Highest end of larger low band
		for (int i = highLatency + 1; i <= lowLatency; ++i) {
			final double sample = Math.cos(i * clockRate);
			final float lzLow = kernel.getPreScaled(lowScale * i);
			lowSum += lzLow;
			lowAcc += lzLow * sample;
		}

		return new BandPassFIR(kernel, lowScale, highScale, lowLatency, highLatency, (float) lowSum, (float) highSum, (float) (1d / ((highAcc / highSum) - (lowAcc / lowSum))));
	}

	record BandPassFIR(KernelTable kernel, float lowScale, float highScale, int lowLatency, int highLatency, float lowSum, float highSum, float gain) implements FilterFIR {
		@Override
		public int latency() {
			return lowLatency;
		}

		@Override
		public float apply(final float[] circBuf, final int pos) {
			final int mask = circBuf.length - 1;
			float lowAcc = 0f;
			// Lowest end of larger low band
			for (int i = -lowLatency; i < -highLatency; ++i) {
				lowAcc += kernel.getPreScaled(lowScale * i) * circBuf[(pos + i) & mask];
			}

			// Overlapping area
			float highAcc = 0f;
			for (int i = -highLatency; i <= highLatency; ++i) {
				final float sample = circBuf[(pos + i) & mask];
				lowAcc += kernel.getPreScaled(lowScale * i) * sample;
				highAcc += kernel.getPreScaled(highScale * i) * sample;
			}

			// Highest end of larger low band
			for (int i = highLatency + 1; i <= lowLatency; ++i) {
				lowAcc += kernel.getPreScaled(lowScale * i) * circBuf[(pos + i) & mask];
			}

			return gain * ((highAcc / highSum) - (lowAcc / lowSum));
		}
	}
}