package us.pixelmemory.kevin.sdr.firfilters;

import java.awt.Color;
import java.util.concurrent.atomic.AtomicInteger;

import us.pixelmemory.kevin.sdr.IQSample;
import us.pixelmemory.kevin.sdr.IQVisualizer;
import us.pixelmemory.kevin.sdr.firfilters.KernelTable.Window;
import us.pixelmemory.kevin.sdr.resamplers.Downsampler;
import us.pixelmemory.kevin.sdr.resamplers.DownsamplerIQ;
import us.pixelmemory.kevin.sdr.resamplers.DownsamplerStereo;
import us.pixelmemory.kevin.sdr.tuners.Clock;

public class DownsampleTester {
	public static void main(final String args[]) throws InterruptedException {
		testGain ();
	}
	private static void testImpulse () {
		final float sampleRate = 270000f;

		final float outRate = 44100f;
		final float maxFrequency= 1650.0f;

		final float undersample= 1f;
		final IQVisualizer visImpulse = new IQVisualizer(undersample);

		final float gain = 5f;

		final int A = 1;
		final float fCut = Math.min(0.95f, 2f * maxFrequency/outRate);

		final AtomicInteger count = new AtomicInteger(0);


		// Red
		final Downsampler<RuntimeException> downA = new Downsampler<>(KernelTable.of(A), sampleRate, outRate, fCut, f -> {
			visImpulse.drawAnalog(Color.red, gain * f);
			count.incrementAndGet();
		});

		while (count.get() < 10/undersample) {
			downA.accept(0f);
		}
		visImpulse.repaint();
		
		while (count.get() < 1000/undersample) {
			downA.accept(1f);
		}
		visImpulse.repaint();
	}
	private static void testGain () throws InterruptedException {
		final float sampleRate = 270000f;
		final float overSample = 100f;
	
		final float outRate = 44100f;
		final float maxFrequency= 16500;
	
		final double start = maxFrequency - 10000;
		final double end = outRate/2f;
		final double incExp = 0;// 0.0000015;
		final double incLin = outRate * (end - start) / (1000 * overSample * sampleRate);
	
		final IQVisualizer visGain = new IQVisualizer(1f  / overSample);
		visGain.clearOnWrap(true);
		
		final float gain = 1f;
	
		final int A = 1;
		final float fCut = Math.min(0.95f, 2f * maxFrequency/outRate);
	
		final AtomicInteger count = new AtomicInteger(0);
		final AtomicInteger countSt = new AtomicInteger(0);
		final AtomicInteger countIQ = new AtomicInteger(0);
	
		// Red
		final Downsampler<RuntimeException> downA = new Downsampler<>(KernelTable.of(A), sampleRate, outRate, fCut, f -> {
			visGain.drawAnalog(Color.red, 5f + gain * f);
			count.incrementAndGet();
		});
	
		// Green
		final DownsamplerIQ<RuntimeException> downAIQ = new DownsamplerIQ<>(KernelTable.of(A), sampleRate, outRate, fCut, iq -> {
			visGain.drawAnalog(Color.green, 2.5f + gain * iq.in);
			countIQ.incrementAndGet();
		});
	
		// Blue
		final DownsamplerStereo<RuntimeException> downSt = new DownsamplerStereo<>(KernelTable.of(A), sampleRate, outRate, fCut, (l, r) -> {
			visGain.drawAnalog(Color.blue, gain * 0.5f * (l + r));
			countSt.incrementAndGet();
		});
	
		int inCount = 0;
		final IQSample iq = new IQSample();
		double clock = 0;
		final double tauPerSample = Math.TAU / sampleRate;
	

		double f = start;
		int lastCount= 0;
		while (f < end) {
			clock = Clock.wrapClock(clock + f * tauPerSample);
			f += incLin + f * incExp;
			iq.setMoment(clock);

			downAIQ.accept(iq);
			downA.accept(iq.in);
			downSt.accept(iq.in, iq.in);
			inCount++;
			
//			int outCount = count.get();
//			if ((outCount % 1000 == 0) && (outCount != lastCount)) {
//				Thread.sleep(1000);
//				lastCount= outCount;
//			}
		}
		
		System.out.println("Done. In: " + inCount + " OutF: " + count.get() + " OutSt: " + countSt.get() + " OutIQ: " + countIQ.get() + " Wanted out: " + (int) (inCount * outRate / sampleRate));


	}
}
