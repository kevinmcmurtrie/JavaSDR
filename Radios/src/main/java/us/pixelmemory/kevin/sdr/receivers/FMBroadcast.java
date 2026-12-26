package us.pixelmemory.kevin.sdr.receivers;

import java.awt.Color;

import us.pixelmemory.kevin.sdr.FloatPairConsumer;
import us.pixelmemory.kevin.sdr.IQSample;
import us.pixelmemory.kevin.sdr.IQSampleConsumer;
import us.pixelmemory.kevin.sdr.IQVisualizer;
import us.pixelmemory.kevin.sdr.firfilters.BandPass;
import us.pixelmemory.kevin.sdr.firfilters.FilterBuilder;
import us.pixelmemory.kevin.sdr.firfilters.IdentityPass;
import us.pixelmemory.kevin.sdr.firfilters.KernelTable;
import us.pixelmemory.kevin.sdr.firfilters.KernelTable.Window;
import us.pixelmemory.kevin.sdr.firfilters.LowPass;
import us.pixelmemory.kevin.sdr.firfilters.MultiFilter;
import us.pixelmemory.kevin.sdr.firfilters.QuarterWaveDelay;
import us.pixelmemory.kevin.sdr.firfilters.SingleFilterStereo;
import us.pixelmemory.kevin.sdr.iirfilters.RCLowPassStereo;
import us.pixelmemory.kevin.sdr.pipeline.IQSampleBufferThread;
import us.pixelmemory.kevin.sdr.rds.RDSDecoder;
import us.pixelmemory.kevin.sdr.resamplers.DownsamplerIQ;
import us.pixelmemory.kevin.sdr.resamplers.DownsamplerStereo;
import us.pixelmemory.kevin.sdr.tuners.FrequencyLock;
import us.pixelmemory.kevin.sdr.tuners.FrequencyShift;
import us.pixelmemory.kevin.sdr.tuners.PhaseLock;

//WORK IN PROGRESS
public class FMBroadcast<T extends Throwable> implements IQSampleConsumer<T> {
	public record Options (float audioCutFrequency, double deEmphasis, float stereoGain, boolean rds) {
		
	}
	
	public static final Options Mono = new Options(20000f, 0.000050d, 0, true);
	public static final Options NorthAmerica = new Options(16500f, 0.000075d, 2, true);
	public static final Options EuropeAsia = new Options(16500f, 0.000050d, 2, true);
	
	//Bandwidth is 270kHz end to end, which is +/- 135kHz from center
	public static final float targetSampleRate= 270000f;
	public static final float maxSampleRate= targetSampleRate * 1.5f;
	
	private static final boolean enableDebug = true;
	private static final float pilotFrequency = 19000f;
	private static final float pilotGain= 12f; //Pilot is 10% modulation, but a little more gets lost

	private final IQSampleConsumer<T> firstIQStage;
	private final FrequencyLock fmDemod;
	private final IQSample fmDemodIQ= new IQSample();
	private final PhaseLock pilotTuner;
	private final IQSample pilotLockedIQ = new IQSample();
	private final IQSample pilotIQ = new IQSample();
	private final MultiFilter<T> sourceMultiFilter;
	private final FloatPairConsumer<T> audioPipeline;
	private final RDSDecoder rds;
	private final float initialGain;
	private final float stereoGain;

	
	// A sharper level on the pilot BandPass filter helps with stations that have overwhelming noise or a small pilot guard.
	// Too high of a level causes a false pilot of resonant noise.
	private static final FilterBuilder stereoPilotFilter = new BandPass(KernelTable.of(3, Window.Welch9), pilotFrequency-100f, pilotFrequency+100f);
	private static final FilterBuilder noFilter = IdentityPass.INSTANCE; //Audio and RDS have their own post-processed filters
	

	private final QuarterWaveDelay pilotQuad;
	private final IQVisualizer vis;
	

	public FMBroadcast(float rawSampleRate, float radioTuningOffsetFrequency, float radioAFTRange, FloatPairConsumer<T> audioOutput, float audioSampleRate, Options options, boolean debug) {
		vis = enableDebug & debug ? new IQVisualizer(2f) : null;
		
		final boolean intermediateResample = rawSampleRate > maxSampleRate;
		final float radioSampleRate = intermediateResample ? targetSampleRate : rawSampleRate;
		
		IQSampleConsumer<T> firstStage= this::acceptIF;
		if (intermediateResample) {
			//This actually has to be rather sharp or modulation clips more, especially with noise.
			firstStage= new DownsamplerIQ<>(KernelTable.of(10), rawSampleRate, radioSampleRate, 0.89f, new IQSampleBufferThread<>(2048, "First DS", firstStage));
		}
		if (Math.abs(radioTuningOffsetFrequency) > (radioAFTRange/10f)) {
			firstStage = new FrequencyShift(rawSampleRate, radioTuningOffsetFrequency).asConsumer(firstStage);
			radioTuningOffsetFrequency= 0;
		}
		firstIQStage= firstStage;

		
		if (audioSampleRate > radioSampleRate) {
			throw new IllegalArgumentException ("Audio sample rate " + audioSampleRate + " exceeds radio sample rate " + radioSampleRate);
		}
		
		fmDemod= new FrequencyLock(radioTuningOffsetFrequency, radioSampleRate, 0.1f, radioAFTRange, debug);
		
		final FloatPairConsumer<T> deEmphasisPipe = new RCLowPassStereo<>(audioSampleRate, options.deEmphasis(), audioOutput);
		if (audioSampleRate < radioSampleRate) {
			// Normal
			final float fCut = Math.min(0.95f, 2f * options.audioCutFrequency / audioSampleRate);
			audioPipeline = new DownsamplerStereo<>(KernelTable.of(24), radioSampleRate, audioSampleRate, fCut, deEmphasisPipe);
		} else if (audioSampleRate > (options.audioCutFrequency / 2f)) {
			audioPipeline = new SingleFilterStereo<>(audioSampleRate, new LowPass(KernelTable.of(24), options.audioCutFrequency), deEmphasisPipe);
		} else {
			audioPipeline = deEmphasisPipe;
		}
		
		
		stereoGain= options.stereoGain;
		
		rds= options.rds ? new RDSDecoder (radioSampleRate) : null;
		
		pilotTuner = new PhaseLock(radioSampleRate, pilotFrequency, 0.2f, 500f, debug);
		sourceMultiFilter = new MultiFilter<>(radioSampleRate, f -> bandpassIn(f[0], f[1]), stereoPilotFilter, noFilter);
		pilotQuad= new QuarterWaveDelay(radioSampleRate, pilotFrequency);
		initialGain= radioSampleRate/500000;
		if (vis != null) {
			vis.fadeOnWrap(false);
			vis.clearOnWrap(false);
			vis.fadeOnColor(Color.gray);
		}
	}

	private void bandpassIn(final float pilotBand, final float fullBand) throws T {
		pilotQuad.convert(pilotGain * pilotBand, pilotIQ);
		pilotTuner.accept(pilotIQ, pilotLockedIQ);
		// Calculate the strength of the stereo and scale it gradually. It will naturally fade in and out on weak signals.
		final float stereoStrength = pilotTuner.getLockQuality(1.5f, 3f);
		final float doubleClock = (float) Math.sin(2 * pilotTuner.getClock());
		final float stereo= stereoStrength * stereoGain * fullBand * doubleClock; // L-R

		if (rds != null) {
			rds.accept(fullBand, pilotTuner.getClock());
		}
		
		final float left= fullBand + stereo;
		final float right= fullBand - stereo;

		if (vis != null) {
			vis.drawAnalog(Color.gray, 0);
			vis.drawAnalog(Color.DARK_GRAY, 1);
			vis.drawAnalog(Color.green, stereoStrength);
			vis.drawAnalog(Color.cyan, 3 + fullBand);
			vis.drawAnalog(Color.red, 4 + left);
			vis.drawAnalog(Color.blue, 4 + right);
		}

		audioPipeline.accept(left, right);
	}
	
	public void acceptIF(IQSample iq) throws T {
		fmDemod.accept(iq, fmDemodIQ);
		sourceMultiFilter.accept(fmDemod.getPhase() * initialGain);
	}

	@Override
	public void accept(IQSample iq) throws T {
		firstIQStage.accept(iq);
	}
}
