package us.pixelmemory.kevin.sdr.firfilters;

import java.awt.Color;

import us.pixelmemory.kevin.sdr.IQSample;
import us.pixelmemory.kevin.sdr.IQVisualizer;
import us.pixelmemory.kevin.sdr.firfilters.KernelTable.Window;
import us.pixelmemory.kevin.sdr.tuners.Clock;

public class FilterTester {
	public static void main(final String args[]) throws InterruptedException {
		final float sampleRate = 44100;
		final int overSample = 1000;

		final double frequency = 16500f;

		final double start = 15000;
		final double end = 19000;
		final double incExp = 0;// 0.0000015;
		final double incLin = (end - start) / (1000 * overSample);

		final IQVisualizer vis = new IQVisualizer(1f / overSample);

		final int A = 14;

		// Red
		final FilterBuilder filterBuilderA = new LowPass(KernelTable.of(A, Window.Welch2), (float) frequency);
		final SingleFilterIQ filterA = new SingleFilterIQ(sampleRate, filterBuilderA);

		// Green
		final FilterBuilder filterBuilderB = new LowPass(KernelTable.of(A), (float) frequency);
		final SingleFilterIQ filterB = new SingleFilterIQ(sampleRate, filterBuilderB);

		// Blue
		final FilterBuilder filterBuilderC = new LowPass(KernelTable.of(A, Window.Welch9), (float) frequency - 100);
		final SingleFilterIQ filterC = new SingleFilterIQ(sampleRate, filterBuilderC);

		final float graphY = 0f;
		double f = start;
		double clock = 0;
		final double tauPerSample = Math.TAU / sampleRate;
		final IQSample in = new IQSample();
		final IQSample out = new IQSample();
		for (int i = 0; (i < overSample * 1000) && (f < end); ++i) {
			clock = Clock.wrapClock(clock + f * tauPerSample);
			f += incLin + f * incExp;
			in.setMoment(clock);

			vis.drawAnalog(Color.lightGray, graphY);
			vis.drawAnalog(Color.gray, 4 + graphY);

			filterC.accept(in, out);
			vis.drawAnalog(Color.blue, graphY + 4 * out.magnitude());

			filterA.accept(in, out);
			vis.drawAnalog(Color.red, graphY + 4 * out.magnitude());

			filterB.accept(in, out);
			vis.drawAnalog(Color.green, graphY + 4 * out.magnitude());

			if (i % 1000 == 0) {
				vis.repaint();
			}
		}
		vis.repaint();
		System.out.println("Done");
	}
}
