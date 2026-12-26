package us.pixelmemory.kevin.sdr.iirfilters;

import us.pixelmemory.kevin.sdr.IQSample;
import us.pixelmemory.kevin.sdr.IQSampleProcessor;

/**
 * Frequency discriminator: the angle of (previous sample) × conj(current sample)
 * is the sample-to-sample phase step, i.e. the instantaneous frequency offset.
 * Zero exactly at lock, linear in the offset, unbiased — unlike low-passing the
 * beat itself, whose DC part is offset × tau and acts like a hidden phase error.
 */
public final class FrequencyDiscriminator implements IQSampleProcessor<RuntimeException> {
	private final IQSample step = new IQSample();

	@Override
	public void accept(final IQSample previous, final IQSample current) throws RuntimeException {
		// Copy: the caller's `previous` (the running beat) must not be consumed.
		step.set(previous);
		step.conjugate();
		step.multiply(current);
		step.set((float) Math.atan2(step.quad, step.in), 0);
	}

	/** The phase step of the most recent accept() call, in radians. */
	public float getStep() {
		return step.in;
	}

	/** Clears the discriminator so a retune does not carry a stale step. */
	public void reset() {
		step.set(0, 0);
	}
}