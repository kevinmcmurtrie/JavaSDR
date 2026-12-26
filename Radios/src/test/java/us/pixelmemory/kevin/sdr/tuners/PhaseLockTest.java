package us.pixelmemory.kevin.sdr.tuners;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Random;

import org.junit.Test;

import us.pixelmemory.kevin.sdr.IQSample;

public class PhaseLockTest {

	/**
	 * Feed a noisy tone at target frequency and verify the loop locks: residual
	 * frequency error after acquisition must be far below the initial offset.
	 */
	@Test
	public void locksOntoOffsetTone() {
		final float sampleRate = 192_000f;
		final float targetHz = 3_000f;
		final float offsetHz = 700f; // signal is at target+offset; loop must absorb it
		final PhaseLock lock = new PhaseLock(sampleRate, targetHz, 0.05f, 5_000f, false);

		final double tau = Math.TAU * (targetHz + offsetHz) / sampleRate;
		final IQSample sample = new IQSample();
		final IQSample out = new IQSample();
		final Random rnd = new Random(42);

		float initialRate = 0;
		float finalRate = 0;
		for (int i = 0; i < 400_000; i++) {
			sample.setMoment((float) (tau * i));
			sample.in += (float) rnd.nextGaussian() * 0.05f;
			sample.quad += (float) rnd.nextGaussian() * 0.05f;
			lock.accept(sample, out);
			if (i == 1_000) {
				initialRate = lock.getClockRateAdjustment();
			}
			if (i >= 390_000) {
				finalRate = lock.getClockRateAdjustment();
			}
		}
		// Adjustment is in cycles/sample-ish units; the initial offset is offsetHz/sampleRate.
		final float offsetFraction = offsetHz / sampleRate;
		assertTrue("loop should still be correcting early on: " + initialRate, Math.abs(initialRate) > 0);
		assertEquals("residual adjustment should converge near zero", 0d, finalRate / offsetFraction, 0.1d);
	}

	/** Locked output of a pure tone stays phase-stationary (rotates at ~the locked rate). */
	@Test
	public void lockedOutputIsStationary() {
		final float sampleRate = 192_000f;
		final float targetHz = 3_000f;
		final PhaseLock lock = new PhaseLock(sampleRate, targetHz, 0.05f, 5_000f, false);

		final double tau = Math.TAU * targetHz / sampleRate;
		final IQSample sample = new IQSample();
		final IQSample out = new IQSample();

		float lastPhase = 0;
		float maxPhaseDrift = 0;
		for (int i = 0; i < 200_000; i++) {
			sample.setMoment((float) (tau * i));
			lock.accept(sample, out);
			if (i >= 190_000) {
				final float phase = (float) Math.atan2(out.quad, out.in);
				float drift = Math.abs(phase - lastPhase);
				if (drift > Math.PI) {
					drift = (float) Math.TAU - drift;
				}
				if (i > 190_000) {
					maxPhaseDrift = Math.max(maxPhaseDrift, drift);
				}
				lastPhase = phase;
			}
		}
		// Per-sample phase step of a locked tone is tau (tiny); allow generous margin.
		assertTrue("output phase should be stationary, max drift=" + maxPhaseDrift, maxPhaseDrift < 10 * tau);
	}
}