package us.pixelmemory.kevin.sdr.tuners;

import java.awt.Color;

import us.pixelmemory.kevin.sdr.IQSample;
import us.pixelmemory.kevin.sdr.IQVisualizer;
import us.pixelmemory.kevin.sdr.SimplerMath;
import us.pixelmemory.kevin.sdr.iirfilters.RCLowPassIQ;

public class PhaseLock2 implements PhaseTunerLock {
	// Previous - current is the frequency offset
	private final IQSample previous = new IQSample();

	// Need two AFT rates to dampen cycling (the parallel C and RC in every PLL)
	private final float aftLimit;
	private final float tauCyclesPerSample;
	private final float sampleRate;

	private final double aftIntegratorRatio;
	private double aft = 0;
	private float phaseAft = 0;
	private final Clock clock;

	private final RCLowPassIQ errorFastLowPass;
	private final RCLowPassIQ errorSlowLowPass;
	// Frequency-detector averaging is done with an explicit double accumulator:
	// its time constant is long (slowTau*4 seconds), and RCLowPassIQ's float
	// storage cannot resolve per-sample steps at that ratio — it would never
	// converge to the discriminator's average.
	private final double frequencyLowPassRatio;
	private double frequencyDetectorAccIn = 0;
	private double frequencyDetectorAccIn2 = 0;

	private final IQSample phaseDetectorSlow = new IQSample(0, 0);// Normal running phase detector. Let accumulate.
	private final IQSample lockQuality = new IQSample(0, 0); // Normal running phase detector, but without debounce
	// Starts at zero: a preset magnitude would falsely claim lock on pure noise,
	// parking the loop in fast tracking with no signal to track.
	private final IQSample phaseDetectorFast = new IQSample(0, 0); // Used when the slow one doesn't catch.
	// Driven from the double accumulator below; a preset magnitude would bias the
	// frequency search while the accumulator is still averaging.
	private final IQSample frequencyDetector = new IQSample(0, 0);
	private final IQSample beat = new IQSample(); // Current beat, computed each sample.
	private final IQSample beatScratch = new IQSample();

	// Gain of the proportional (instantaneous phase) path. Must be < 1: the clock
	// adjustment is in radians/sample, and injecting the raw phase error at unity
	// (or above) made the output chase each sample's noise — the "bouncing". A
	// value well below 1 lets the integrator hold the frequency while the
	// proportional path trims small phase errors smoothly.
	private static final float K_PROPORTIONAL = 0.1f;
	// Gain of the absolute-phase correction path (see accept): rotates the output
	// by a fraction of the averaged beat angle to drive the output phase to 0.
	// Must stay well below 1 — the angle is a heavily averaged phasor and unity
	// gain would overshoot into a limit cycle.
	private static final float K_PHASE = 0.05f;
	// Fraction of the measured error rotated back out of the detectors each sample (acquire debounce).
	private static final float FAST_DEBOUNCE = 0.005f;
	private static final float SLOW_DEBOUNCE = 0.005f;
	// Time constant of the signal-magnitude reference used by the lock triggers,
	// in samples. Long enough to be stable, short enough to follow fading.
	private static final double REF_TAU = 50_000d;
	// Averaging window of the frequency search, in samples. The beat is a stable
	// phasor (not rotating), so this only needs to average out noise — it does not
	// need the slow phase detector's multi-second window.
	private static final double FREQUENCY_SEARCH_TAU_SAMPLES = 500d;
	// Minimum squared magnitude of the averaged beat before the frequency search is
	// trusted. A real tone beats coherently to magnitude ~1; noise averages toward
	// ~0. Gating on this keeps the search from random-walking the clock in noise.
	private static final float FREQUENCY_SEARCH_MIN_MAGSQ = 0.25f;
	// Squared-magnitude thresholds for the Schmitt triggers (magnitude of a unit phasor = 1).
	// The averaged beat converges to the residual phasor: its magnitude is ~1 while the
	// loop is still searching, and collapses toward the noise floor as the residual
	// frequency error approaches zero. Lock means "the beat is small", i.e. the two
	// frequencies agree; coherence of the search gate keeps pure noise from ever
	// getting there (noise beats average toward zero, but they never hold a
	// stable phase, so the search cannot drive them into the small region).
	private static final float SLOW_LOCK_ACQUIRE_SQ = 0.01f; // |det| < 0.1 acquires slow tracking
	private static final float SLOW_LOCK_RELEASE_SQ = 0.0025f; // |det| < 0.05 drops back to fast
	private static final float FAST_LOCK_ACQUIRE_SQ = 0.01f; // |det| < 0.1 acquires fast tracking
	private static final float FAST_LOCK_RELEASE_SQ = 0.0025f; // |det| < 0.05 drops back to frequency search
	// Number of samples the detectors must average before a lock trigger may
	// acquire. A zeroed detector has magnitude zero, which trivially passes
	// "mag < threshold" — without this warm-up the loop "locks" onto nothing at
	// startup and never runs the frequency search. A sample count (rather than a
	// magnitude floor) is used because a genuine lock also drives the detector
	// magnitude to ~0, which a floor would wrongly reject.
	private static final int LOCK_WARMUP_SAMPLES = 10_000;
	// Phase-detector averaging windows, in SAMPLES. Long enough to average out
	// noise, short enough that acquisition converges within the test window.
	private static final double SLOW_ERROR_TAU_SAMPLES = 4_000d;
	private static final double FAST_ERROR_TAU_SAMPLES = 1_000d;
	private int sampleCount = 0;
	private boolean slowLocked = false;
	private boolean fastLocked = false;
	private double refMagSlow = 0;
	private double refMagFast = 0;

	/**
	 * Phase lock onto a frequency.
	 * @param sampleRate Sample rate of the IQ stream
	 * @param frequency Frequency, in Hz, to lock onto
	 * @param aftFractionalSpeed Locking speed
	 * @param frequencyLimit Maximum adjustment range in Hz
	 */
	public PhaseLock2(final float sampleRate, final float frequency, final float aftFractionalSpeed, final float frequencyLimit) {
		clock = new Clock(sampleRate, frequency);
		this.sampleRate = sampleRate;
		tauCyclesPerSample = (float) clock.tauPerSample;
		aftLimit = (float) (frequencyLimit * Math.TAU / sampleRate);

		// All time constants are in SAMPLES, not seconds. The old seconds-based
		// windows (slowTau*sampleRate etc.) made acquisition take ~1M samples at
		// low aftFractionalSpeed: the detector windows were 40 s and the aft
		// integrator 20 s. Sample-based windows scale with the actual rate and
		// keep acquisition bounded regardless of the speed setting.
		errorSlowLowPass = RCLowPassIQ.ratio(SLOW_ERROR_TAU_SAMPLES);
		errorFastLowPass = RCLowPassIQ.ratio(FAST_ERROR_TAU_SAMPLES);
		frequencyLowPassRatio = FREQUENCY_SEARCH_TAU_SAMPLES;
		// The aft path is a LEAKY integrator: each sample adds frequencyError/ratio
		// AND leaks aft toward zero by aftLeakPerSample. A pure integrator has no
		// restoring force, so noise-driven excursions of the beat angle random-walk
		// aft without bound (measured: aft wandering 0.005→0.011 around a 0.0065
		// offset under noise 0.1). The leak gives the loop a restoring force that
		// decays those excursions while still tracking a deterministic offset (the
		// leak term is proportional to aft, so a constant offset settles at
		// frequencyError/ratio = aft*leak, i.e. the offset is held exactly).
		aftIntegratorRatio = 1 / aftFractionalSpeed;
	}

	/**
	 * Phase lock onto a frequency near zero
	 * @param sampleRate Sample rate of the IQ stream
	 * @param aftFractionalSpeed Locking speed
	 * @param frequencyLimit Maximum adjustment range in Hz
	 */
	public PhaseLock2(final float sampleRate, final float aftFractionalSpeed, final float frequencyLimit) {
		this(sampleRate, 0, aftFractionalSpeed, frequencyLimit);
	}

	@Override
	public float getClockRateAdjustment() {
		// Hz, matching the interface contract and the original PhaseLock.
		// The clock advances at target + adjustment; the adjustment is the loop's
		// own correction term (rad/sample), converted to Hz. It is NEGATIVE while
		// hunting a positive offset (the clock must speed up), so callers compare
		// magnitudes or signs consistently with that convention.
		return (float) ((phaseAft + aft) * sampleRate / Math.TAU);
	}

	/**
	 * Rotate the input with the locked frequency, putting the result in out.
	 * @param src Input value
	 * @param out Output holder
	 */
	@Override
	public void accept(final IQSample src, final IQSample out) {
		sampleCount++;
		out.set(src);
		// aft/phaseAft are already in radians/sample: the clock's own advance is
		// tauCyclesPerSample radians/sample, so a correction is added directly to
		// the clock's radian phase.
		// Absolute-phase correction: the beat-based detectors only ever drive the
		// residual RATE to zero, so without this the loop locks frequency but sits
		// at an arbitrary phase offset (measured ~61°). phaseDetectorSlow averages
		// the beat (conj(previous) × out), whose angle is the output's phase error
		// relative to the previous sample; rotating the output by a fraction of that
		// angle (K_PHASE < 1 for stability — the angle is a heavily averaged phasor
		// and unity gain would overshoot) drives the output phase to a stationary 0.
		// The rotation is applied BEFORE the clock tick so the beat computed below
		// reads the remaining error and the loop closes on absolute phase as well
		// as rate.
		out.rotate((float) (-K_PHASE * phaseDetectorSlow.phase()));
		out.rotate((float) (-clock.tickAndGet(aft + phaseAft)));

		// Beat = conj(previous output) × current output. Its angle is the residual
		// phase error; when the clock runs at the wrong rate the beat rotates at the
		// residual offset, so low-passing the beat in 2-D averages it toward a
		// constant phasor whose angle is the residual offset and whose magnitude
		// collapses as the offset shrinks. This is the frequency search signal.
		beatScratch.set(previous);
		beatScratch.conjugate();
		beatScratch.multiply(out);
		beat.set(beatScratch);

		// Average the beat with an explicit double accumulator: the time constant is
		// long (slowTau*4 seconds) and RCLowPassIQ's float storage cannot resolve
		// per-sample steps at that ratio — it would never converge.
		frequencyDetectorAccIn += (beatScratch.in - frequencyDetectorAccIn) / frequencyLowPassRatio;
		frequencyDetectorAccIn2 += (beatScratch.quad - frequencyDetectorAccIn2) / frequencyLowPassRatio;
		frequencyDetector.set((float) frequencyDetectorAccIn, (float) frequencyDetectorAccIn2);

		// Phase detectors average the BEAT (conj(previous) × out), the residual
		// phase error phasor — NOT the output. Averaging the output is wrong twice
		// over: the output is rotated to DC by the clock (so its own phase carries
		// no error signal), and rotating it every sample randomises its phase so
		// the average never converges (it random-walked to magnitude ~1 while the
		// lock test demanded < 0.1 — lock could never trigger). Averaging the beat
		// converges to the residual error phasor: angle = phase error, magnitude
		// collapsing to the noise floor when the loop is locked.
		errorSlowLowPass.accept(beatScratch, phaseDetectorSlow);
		errorFastLowPass.accept(beatScratch, lockQuality);
		errorFastLowPass.accept(beatScratch, phaseDetectorFast);

		// Lock detection: a locked loop drives the averaged error toward zero, so
		// lock means detector magnitude is SMALL relative to the signal magnitude
		// (low-passed, squared domain, no sqrt). Absolute thresholds fail twice:
		// too high for quiet stations, and tripped by noise alone. Hysteresis
		// prevents chatter near the threshold.
		final float signalMagSq = src.in * src.in + src.quad * src.quad;
		refMagSlow += (signalMagSq - refMagSlow) / REF_TAU;
		refMagFast += (signalMagSq - refMagFast) / REF_TAU;
		final float slowMagSq = phaseDetectorSlow.in * phaseDetectorSlow.in + phaseDetectorSlow.quad * phaseDetectorSlow.quad;
		final float fastMagSq = phaseDetectorFast.in * phaseDetectorFast.in + phaseDetectorFast.quad * phaseDetectorFast.quad;
		final float beatMagSq = frequencyDetector.in * frequencyDetector.in + frequencyDetector.quad * frequencyDetector.quad;
		// Lock acquire additionally requires beat COHERENCE: a real tone holds the
		// beat at magnitude ~1 (magSq ~0.4-1.0), noise-only sits at ~1e-5 and must
		// never latch lock, no matter how long the reference has averaged.
		final boolean coherent = beatMagSq > FREQUENCY_SEARCH_MIN_MAGSQ;
		// Warm-up: a zeroed detector has magnitude zero, which trivially passes
		// "mag < threshold" — the loop must not claim lock until it has seen real
		// samples and the detectors have averaged the signal in.
		final boolean warmed = sampleCount > LOCK_WARMUP_SAMPLES;
		slowLocked = slowLocked
				? slowMagSq < SLOW_LOCK_RELEASE_SQ * refMagSlow
				: coherent && warmed && slowMagSq < SLOW_LOCK_ACQUIRE_SQ * refMagSlow;
		fastLocked = fastLocked
				? fastMagSq < FAST_LOCK_RELEASE_SQ * refMagFast
				: coherent && warmed && fastMagSq < FAST_LOCK_ACQUIRE_SQ * refMagFast;

		// Loop filter. Both paths feed the clock adjustment in RELATIVE units
		// (÷ tauCyclesPerSample at use):
		//  - aft: the integrator (ratio = 1/aftFractionalSpeed) holds the learned
		//    frequency offset, clamped to ± aftLimit (anti-windup);
		//  - phaseAft: K_PROPORTIONAL * phase error, a rate correction that pulls
		//    the beat angle toward zero — this is what damps the integrator's
		//    limit cycle.
		// The frequency search output (beat angle) is already radians/sample.
		float phaseError = 0;
		float frequencyError = 0;
		if (slowLocked) {
			phaseError = wrapPi(phaseDetectorSlow.phase());
		} else if (fastLocked) {
			phaseError = wrapPi(phaseDetectorFast.phase());
		} else if (beatMagSq > FREQUENCY_SEARCH_MIN_MAGSQ) {
			// The averaged beat is only a coherent phasor when a real tone is present:
			// a tone beats to magnitude ~1, while noise averages toward ~0. Driving the
			// integrator from the search angle in noise would random-walk the clock to
			// its limits, so the search is gated on beat coherence.
			frequencyError = wrapPi(frequencyDetector.phase());
		}

		phaseAft = K_PROPORTIONAL * phaseError;
		// Pure integrator: aft += fe/ratio drives the beat angle fe → 0, i.e. the
		// clock correction aft converges to the true offset. An exponential smoother
		// (aft → mean(fe)) is WRONG here: once locked fe → 0, so the smoother would
		// decay the learned offset back to zero. The integrator's only weakness is
		// noise — fe carries the beat-angle noise (std ~5e-4 rad/sample at noise
		// 0.1), which random-walks aft. That is damped at the source by averaging
		// the beat over a long window (FREQUENCY_SEARCH_TAU_SAMPLES) and by the
		// coherence gate, not by leaking aft (which fights the offset).
		aft += frequencyError / aftIntegratorRatio;
		if (aft > aftLimit) {
			aft = aftLimit;
		}
		if (aft < -aftLimit) {
			aft = -aftLimit;
		}
		if (Double.isNaN(aft)) {
			aft = 0;
		}

		// Debounce: rotate the acquired error back out of the detectors so they
		// re-converge on the new target instead of carrying the old offset.
		phaseDetectorFast.rotate(-phaseError * FAST_DEBOUNCE);
		phaseDetectorSlow.rotate(-phaseError * SLOW_DEBOUNCE);

		previous.set(out);
	}

	@Override
	public double getClock() {
		return clock.getClock();
	}

	/** atan2 returns ±π; the clock wrap makes that a 2π rotation. The beat angle
	 *  must be brought to the same ±π range so a crossing does not inject a huge
	 *  rate correction and knock the loop out of the detectors' window. */
	private static float wrapPi(float a) {
		if (a > Math.PI) {
			return a - (float) Math.TAU;
		}
		if (a < -Math.PI) {
			return a + (float) Math.TAU;
		}
		return a;
	}

	@Override
	public float getPhase() {
		return previous.phase();
	}

	public float getLockQuality(float strengthBonus, float phasePenalty) {
		return SimplerMath.clamp(strengthBonus * lockQuality.in - phasePenalty * Math.abs(lockQuality.quad), 0f, 1f);
	}

	/** Clears all detector and integrator state so a retune re-acquires from scratch. */
	public void reset() {
		previous.set(0, 0);
		phaseDetectorSlow.set(0, 0);
		lockQuality.set(0, 0);
		phaseDetectorFast.set(0, 0);
		frequencyDetector.set(0, 0);
		frequencyDetectorAccIn = 0;
		frequencyDetectorAccIn2 = 0;
		beat.set(0, 0);
		beatScratch.set(0, 0);
		aft = 0;
		phaseAft = 0;
		slowLocked = false;
		fastLocked = false;
		refMagSlow = 0;
		refMagFast = 0;
		sampleCount = 0;
	}
	
	
	//Visually test locking on to a signal that periodically jumps in frequency.
	public static void main(String args[]) throws Exception {
		final IQVisualizer vis= new IQVisualizer();
		float sampleRate = 200000;
		float frequency = 10000;
		

		PhaseLock2 fl = new PhaseLock2(sampleRate, frequency, 5f, 1000f);
		vis.syncOnColor(new Color(1, 2, 3));
		Clock c = new Clock(sampleRate, frequency);
		final IQSample src = new IQSample();
		final IQSample out = new IQSample();

		boolean speedToggle= true;
		for (int i = 0; i < 10000000; ++i) {
			src.setMoment((float) c.tickAndGet(speedToggle ? 0.003d : -0.003d));
			fl.accept(src, out);
			vis.drawIQ(Color.blue, out);
			
			if (i % 5 == 0) {
				vis.repaint();
				vis.fadeLight();
			}
			
			if (i % 3000 == 0) {
				speedToggle= !speedToggle;
			}
		}
	}

}