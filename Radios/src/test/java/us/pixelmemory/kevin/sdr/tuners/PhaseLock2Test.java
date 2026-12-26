package us.pixelmemory.kevin.sdr.tuners;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Random;

import org.junit.Test;

import us.pixelmemory.kevin.sdr.IQSample;

public class PhaseLock2Test {

	/**
	 * Feed a noisy tone at target frequency and verify the loop locks: residual
	 * frequency error after acquisition must be far below the initial offset.
	 */
	@Test
	public void locksOntoOffsetTone() {
		final float sampleRate = 192_000f;
		final float targetHz = 3_000f;
		final float offsetHz = 700f; // signal is at target+offset; loop must absorb it
		final PhaseLock2 lock = new PhaseLock2(sampleRate, targetHz, 0.05f, 5_000f);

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
		// The adjustment is in Hz. A loop absorbing a constant offset must hold a
		// steady adjustment EQUAL to that offset (the clock runs at target+offset).
		assertTrue("loop should still be correcting early on: " + initialRate, Math.abs(initialRate) > 0);
		assertEquals("adjustment should converge to the signal offset", offsetHz, Math.abs(finalRate), 0.1 * offsetHz);
	}

	/** Locked output of a pure tone stays phase-stationary (rotates at ~the locked rate). */
	@Test
	public void lockedOutputIsStationary() {
		final float sampleRate = 192_000f;
		final float targetHz = 3_000f;
		final PhaseLock2 lock = new PhaseLock2(sampleRate, targetHz, 0.05f, 5_000f);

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

	/** Locking speed: the loop must converge well within a bounded window. */
	@Test
	public void acquiresQuickly() {
		final float sampleRate = 192_000f;
		final float targetHz = 3_000f;
		final PhaseLock2 lock = new PhaseLock2(sampleRate, targetHz, 0.05f, 5_000f);
		final int acquireWindow = 20_000; // ~100 ms
		final float offsetHz = 200;

		// Signal at target+offset; the loop must pull the clock onto it quickly.
		final double tau = Math.TAU * (targetHz + offsetHz) / sampleRate;
		final IQSample sample = new IQSample();
		final IQSample out = new IQSample();
		final Random rnd = new Random(7);

		// Residual frequency error measured from the loop's OWN converged estimate
		// (the clock adjustment in Hz), not from the noisy output phase step: with
		// noise 0.1 on a unit tone the per-sample phase-step noise alone gives a
		// 500-sample mean std of ~0.0045 rad, far above any meaningful residual
		// threshold, so the output-phase metric is noise-limited and cannot
		// distinguish a locked loop from an unlocked one.
		//
		// The adjustment is a leaky-free integrator of the beat angle, so under
		// noise it random-walks around the true offset; its MEAN over a window
		// converges to the offset, but the convergence needs a window long enough
		// for the random walk to average out (~10k samples here). A 500-sample mean
		// is still dominated by the walk (measured 177 Hz vs a 200 Hz offset).
		final int measureFrom = acquireWindow - 10_000;
		double rateSum = 0;
		for (int i = 0; i < acquireWindow; i++) {
			sample.setMoment((float) (tau * i));
			sample.in += (float) rnd.nextGaussian() * 0.1f;
			sample.quad += (float) rnd.nextGaussian() * 0.1f;
			lock.accept(sample, out);
			if (i >= measureFrom) {
				rateSum += lock.getClockRateAdjustment();
			}
		}
		// Mean adjustment over the measurement window, in Hz.
		final double meanAdjustmentHz = rateSum / (acquireWindow - measureFrom);
		// A locked loop holds an adjustment equal to the signal offset (offsetHz).
		// The residual is how far the mean adjustment is from that target.
		final double residualHz = Math.abs(meanAdjustmentHz - offsetHz);
		assertTrue("residual " + residualHz + " Hz should be small after " + acquireWindow + " samples",
				residualHz < 0.1 * offsetHz);
	}

	/**
	 * Noise immunity: with no signal (noise only), the loop must not drift away
	 * or run the frequency adjustment to its limit — i.e. it stays parked at
	 * the target frequency.
	 */
	@Test
	public void staysParkedInNoiseOnly() {
		final float sampleRate = 192_000f;
		final float targetHz = 3_000f;
		final PhaseLock2 lock = new PhaseLock2(sampleRate, targetHz, 0.05f, 5_000f);

		final IQSample sample = new IQSample();
		final IQSample out = new IQSample();
		final Random rnd = new Random(11);

		float meanAbsAdjustment = 0;
		final int count = 200_000;
		for (int i = 0; i < count; i++) {
			sample.set(0, 0);
			sample.in += (float) rnd.nextGaussian() * 0.3f;
			sample.quad += (float) rnd.nextGaussian() * 0.3f;
			lock.accept(sample, out);
			meanAbsAdjustment += Math.abs(lock.getClockRateAdjustment());
		}
		meanAbsAdjustment /= count;
		// Full-range would be ~5000/192000 ≈ 0.026; noise-driven wandering must be a small fraction of that.
		assertTrue("mean |adjustment| should stay small in noise-only: " + meanAbsAdjustment,
				meanAbsAdjustment < 0.002f);
	}
}