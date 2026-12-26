import java.awt.Color;

import us.pixelmemory.kevin.sdr.IQSample;
import us.pixelmemory.kevin.sdr.IQVisualizer;
import us.pixelmemory.kevin.sdr.firfilters.QuarterWaveDelay;
import us.pixelmemory.kevin.sdr.iirfilters.RCLowPass;
import us.pixelmemory.kevin.sdr.tuners.Clock;

public class Experiments2 {

	public static void main(final String[] args) throws InterruptedException {
		final IQVisualizer vis = new IQVisualizer();
		final float sampleRateHz = 270000.0f;
		final float carrierHz = 1187.5f;

		final Clock signalClock = new Clock(sampleRateHz, carrierHz);
		final Clock tunerClock = new Clock(sampleRateHz, carrierHz );
		IQSample iq= new IQSample();

		for (int i = 0; i < 10000000; ++i) {

			// if (i % 4 == 0) {
			// vis.fadeLight();
			// }
			final double c = signalClock.tickAndGet();
			final double t = tunerClock.tickAndGet();
			
			
			final float signal = (float) Math.sin(c);
			
			iq.set(signal * (float)-Math.sin(t), signal * (float)Math.cos(t));

			
			vis.fade();
			vis.drawIQ(Color.red, iq);

			vis.repaint();

			Thread.sleep(10);
		}

	}

}
