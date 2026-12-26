package us.pixelmemory.kevin.sdr.iirfilters;

import us.pixelmemory.kevin.sdr.IQSample;
import us.pixelmemory.kevin.sdr.IQSampleProcessor;

public final class RCLowPassIQ implements IQSampleProcessor<RuntimeException> {
	private final double ratio;

	public RCLowPassIQ(final double sampleRate, final double r, final double c) {
		this(sampleRate, r * c);
	}

	public RCLowPassIQ(final double sampleRate, final double tau) {
		this(tau * sampleRate);
	}

	/** Time constant in samples (the averaging ratio). Named apart from the
	 *  (sampleRate, tau) pair so single-argument calls can't be misread. */
	public static RCLowPassIQ ratio(final double ratioInSamples) {
		return new RCLowPassIQ(ratioInSamples);
	}

	private RCLowPassIQ(final double ratioInSamples) {
		this.ratio = ratioInSamples;
	}

	/**
	 * Merge in to out as an RC low pass.
	 * The accumulator lives in out (float) but each step is computed in double:
	 * with a large ratio (long time constant) the float step (in-out)/ratio is far
	 * below the float resolution of out, so float accumulation never converges.
	 * Callers that need very long time constants should keep their own double
	 * accumulator (see PhaseLock2.frequencyDetectorAcc).
	 */
	@Override
	public void accept(final IQSample in, final IQSample out) throws RuntimeException {
		out.in = (float) (out.in + (in.in - out.in) / ratio);
		out.quad = (float) (out.quad + (in.quad - out.quad) / ratio);
	}
}
