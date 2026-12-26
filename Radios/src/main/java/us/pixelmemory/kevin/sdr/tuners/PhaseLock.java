package us.pixelmemory.kevin.sdr.tuners;

import java.awt.Color;

import us.pixelmemory.kevin.sdr.IQSample;
import us.pixelmemory.kevin.sdr.IQVisualizer;
import us.pixelmemory.kevin.sdr.SimplerMath;
import us.pixelmemory.kevin.sdr.iirfilters.RCLowPass;
import us.pixelmemory.kevin.sdr.iirfilters.RCLowPassIQ;

public class PhaseLock implements PhaseTunerLock {
	private static final boolean enableDebug = false;
	private static final boolean liveDebug = false;
	private final boolean debug;
	private final IQVisualizer vis;

	// Previous - current is the frequency offset
	private final IQSample previous = new IQSample();

	// Need two AFT rates to dampen cycling (the parallel C and RC in every PLL)
	private final float aftLimit;
	private final float tauCyclesPerSample;

	private final RCLowPass frequencyAft;
	private float phaseAft = 0;
	private int currentPoint = 0;
	private final Clock clock;

	private final RCLowPassIQ errorFastLowPass;
	private final RCLowPassIQ errorSlowLowPass;

	private final IQSample phaseDetectorSlow = new IQSample(0, 0);// Normal running phase detector. Let accumulate.
	private final IQSample lockQuality = new IQSample(0, 0); // Normal running phase detector, but without debounce
	private final IQSample phaseDetectorFast = new IQSample(1, 0); // Used when the slow one doesn't catch. Start off strong.
	private final IQSample frequencyDetector = new IQSample(0.5f, 0); // Used when no phase detector catches. Start off hopeful of an easy lock.

	public PhaseLock(final float sampleRate, final float frequency, final float aftFractionalSpeed, final float frequencyLimit, final boolean debug) {
		this (new Clock(sampleRate, frequency), sampleRate, aftFractionalSpeed, frequencyLimit, debug, (float) (Math.TAU / (frequency/sampleRate)));

	}

	public PhaseLock(final float sampleRate, final float aftFractionalSpeed, final float frequencyLimit, final boolean debug) {
		this (new Clock(sampleRate, 0), sampleRate, aftFractionalSpeed, frequencyLimit, debug, (float) (Math.TAU / sampleRate));
	}
	
	public PhaseLock(Clock clock, final float sampleRate, final float aftFractionalSpeed, final float frequencyLimit, final boolean debug, final float tauCyclesPerSample) {
		this.clock= clock;
		this.tauCyclesPerSample = tauCyclesPerSample;
		aftLimit = (float) (frequencyLimit * Math.TAU / sampleRate);
		this.debug = debug;
		errorSlowLowPass = new RCLowPassIQ(sampleRate, 2 / aftFractionalSpeed);
		errorFastLowPass = new RCLowPassIQ(sampleRate, 0.8 / aftFractionalSpeed);
		frequencyAft = new RCLowPass(sampleRate, 1 / aftFractionalSpeed);
		vis = (enableDebug && debug) ? new IQVisualizer() : null;
		if (enableDebug && !liveDebug && debug) {
			vis.syncOnColor(Color.orange);
		}
	}

	//Visually test locking on to a signal that periodically jumps in frequency.
	public static void main(String args[]) throws Exception {
		final IQVisualizer vis= new IQVisualizer();
		float sampleRate = 200000;
		float frequency = 10000;
		

		PhaseLock fl = new PhaseLock(sampleRate, frequency, 5f, 1000f, false);
		vis.syncOnColor(new Color(1, 2, 3));
		Clock c = new Clock(sampleRate, frequency);
		final IQSample src = new IQSample();
		final IQSample out = new IQSample();

		boolean speedToggle= false;
		for (int i = 0; i < 10000000; ++i) {
			src.setMoment((float) c.tickAndGet(speedToggle ? 0.003d : -0.003d));
			fl.accept(src, out);
			vis.drawIQ(Color.blue, out);
			
			if (i % 5 == 0) {
				vis.repaint();
				vis.fadeLight();
			}
			
			if (i % 9000 == 0) {
				speedToggle= !speedToggle;
			}
		}
	}

	@Override
	public float getClockRateAdjustment() {
		return (phaseAft + frequencyAft.getLastValue()) / tauCyclesPerSample;
	}

	@Override
	public void accept(final IQSample src, final IQSample out) {
		out.set(src);
		out.rotate((float) (-clock.tickAndGet(frequencyAft.getLastValue() + phaseAft)));

		if (enableDebug && debug) {
			if (liveDebug) {
				vis.fadeLight();
				vis.markCenter();
			}
			vis.drawIQ(Color.blue, out);
		}

		previous.conjugate();
		previous.multiply(out);

		// Average in two dimensions using an IQ sample. This tolerates high levels of noise and moments of negative
		// amplitude. If phase detection comes before averaging, noise dominates so much that it doesn't average out.
		errorSlowLowPass.accept(out, phaseDetectorSlow);
		errorFastLowPass.accept(out, lockQuality);
		errorFastLowPass.accept(out, phaseDetectorFast);
		errorSlowLowPass.accept(previous, frequencyDetector);

		final float slowLockStrength = SimplerMath.clamp(2 * phaseDetectorSlow.magnitude(), 0, 1);
		final float fastLockStrength = SimplerMath.clamp(2 * phaseDetectorFast.magnitude(), 0.2f, 1);

		final float slowPhaseError = phaseDetectorSlow.phase();
		final float fastPhaseError = phaseDetectorFast.phase();

		phaseAft = (slowLockStrength * slowPhaseError) + (1 - slowLockStrength) * (fastLockStrength * fastPhaseError);
		final float frequencyError = (1 - slowLockStrength) * (1 - fastLockStrength) * frequencyDetector.phase();

		// Fast adjustments to the phase. This adjustment is consumed to prevent bouncing.
		float aft= frequencyAft.integrate(8f*phaseAft + frequencyError);

		// Debounce
		phaseDetectorFast.rotate(-fastPhaseError * 0.01d);// 0.008f
		phaseDetectorSlow.rotate(-slowPhaseError * 0.005d);// 0.0004f

		// phaseDetectorFast.rotate(-phaseError*0.008f);//0.008f
		// phaseDetectorSlow.rotate(-phaseError*0.0004f);//0.0004f
		// frequencyDetector.rotate(-frequencyError*0.00001f);//0.00001f
		// phaseDetectorFast.rotate(frequencyError* 0.05f);//0.05f

		if (aft > aftLimit) {
			if (enableDebug) {
				System.out.println("PLL AFT limit: " + aft/tauCyclesPerSample);
			}
			frequencyAft.setValue(aftLimit);
		}
		if (aft < -aftLimit) {
			if (enableDebug) {
				System.out.println("PLL AFT limit: " + aft/tauCyclesPerSample);
			}
			frequencyAft.setValue(-aftLimit);
		}
		if (Float.isNaN(aft)) {
			frequencyAft.setValue(0);
		}

		if (enableDebug && debug) {
			vis.drawIQ(Color.red, src);
			vis.drawAnalog(Color.gray, currentPoint);
			vis.drawAnalog(Color.cyan, 1000*frequencyError/tauCyclesPerSample);
			vis.drawAnalog(Color.orange,phaseAft / tauCyclesPerSample);
			vis.drawAnalog(Color.pink, 0.1f*(aft / tauCyclesPerSample));

			vis.drawIQ(Color.magenta, frequencyDetector);
			vis.drawIQ(Color.green, phaseDetectorSlow);
			vis.drawIQ(Color.yellow, phaseDetectorFast);
			if (liveDebug) {
				vis.repaint();
			}
		}
		previous.set(out);
	}

	@Override
	public double getClock() {
		return clock.getClock();
	}

	/**
	 * @return Constellation point of the last tuned currentPoint
	 */
	public int getLastPoint() {
		return currentPoint;
	}

	@Override
	public float getPhase() {
		return previous.phase();
	}

	public float getLockQuality(float strengthBonus, float phasePenalty) {
		return SimplerMath.clamp(strengthBonus * lockQuality.in - phasePenalty * Math.abs(lockQuality.quad), 0f, 1f);
	}

}
