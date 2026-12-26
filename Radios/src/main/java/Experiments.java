import java.awt.Color;

import us.pixelmemory.kevin.sdr.IQVisualizer;
import us.pixelmemory.kevin.sdr.firfilters.QuarterWaveDelay;
import us.pixelmemory.kevin.sdr.iirfilters.RCLowPass;
import us.pixelmemory.kevin.sdr.tuners.Clock;

public class Experiments {

	private static final int G = 0x5b9; // bits (10 8 7 5 4 3) + 1
	private static final int syndromeBits = 10;
	private static final int syndromeMask = (1 << syndromeBits) - 1;
	private static final int messageBits = 16;
	private static final int messageMask = (1 << messageBits) - 1;

	public static void main(final String[] args) throws InterruptedException {
		final IQVisualizer vis = new IQVisualizer();
		final float sampleRateHz = 270000.0f;
		final float carrierHz = 1187.5f;

		final String codeStr = "10010011001001";

		final Clock carrierClock = new Clock(sampleRateHz, carrierHz);
		final Clock tunerClock = new Clock(sampleRateHz, carrierHz * 1.00);

		final QuarterWaveDelay notchFilter1 = new QuarterWaveDelay(sampleRateHz, carrierHz);
		final QuarterWaveDelay notchFilter2 = new QuarterWaveDelay(sampleRateHz, carrierHz * 2);

		final RCLowPass loopFilter = new RCLowPass(sampleRateHz, 0.0002);
		new RCLowPass(sampleRateHz, 0.0002);
		new RCLowPass(sampleRateHz, 0.0002);

		float integrator = 0;
		float lastClock = 0f;
		float dump = 0;

		for (int i = 0; i < 10000000; ++i) {

			// if (i % 4 == 0) {
			// vis.fadeLight();
			// }
			final double c = carrierClock.tickAndGet();
			final double t = tunerClock.tickAndGet();
			final float carrier = (float) Math.sin(c);

			final float rate = carrierHz / sampleRateHz;
			final boolean data = codeStr.charAt((int) (i * rate) % codeStr.length()) == '1';

			final float modulated = (data ? carrier : -carrier);

			// float feedback= lpa.apply(modulated*(float)Math.cos(t)) * lpb.apply(modulated*(float)Math.sin(t));
			final float feedback = (float) (modulated * modulated * Math.sin(2 * t));

			final float signal = (float) (modulated * Math.sin(t));
			final float notchedFeedback1 = notchFilter1.delay(feedback) + feedback;
			final float notchedFeedback2 = notchFilter2.delay(notchedFeedback1) + notchedFeedback1;
			final float slowFeedback = loopFilter.apply(notchedFeedback2);

			integrator += signal;
			final float recoveredClock = (float) Math.sin(t);
			if ((lastClock < 0) && (recoveredClock >= 0)) {
				dump = integrator;
				integrator = 0f;

			}

			lastClock = recoveredClock;

			vis.drawAnalog(Color.green, 5 + slowFeedback);
			// vis.drawAnalog(Color.lightGray, 5);
			vis.drawAnalog(Color.cyan, 6 + signal);
			vis.drawAnalog(Color.lightGray, (float) Math.sin(t));
			vis.drawAnalog(Color.orange, data ? 1 : 2);
			vis.drawAnalog(Color.red, 3 + modulated);
			// vis.drawAnalog(Color.orange, 5 + slowFeedback);
			vis.drawAnalog(Color.gray, 7);
			vis.drawAnalog(Color.yellow, 7f + -0.02f * dump);

			// vis.drawAnalog(Color.cyan, 4+ in);
			// vis.drawAnalog(Color.orange, 4 + quad);
			// vis.drawAnalog(Color.green, signal * in);
			// vis.drawAnalog(Color.blue, signal * quad);

			vis.repaint();

			Thread.sleep(10);
		}

	}
	private static final int checkBits = 10;
	private static final int checkMask = (1 << checkBits) - 1;

	public static final int extractSyndromeFromC(final int register) {
		final int offset = 0;
		
		final int Mr = (register >>> checkBits) & messageMask;
		final int S = (register ^ offset) & checkMask;
		
		final int K2 = 32768;
		final int P = 0x31b;
		final int NK = 0x7ff;
		final int FLAG = 1024;
		final int NK2= 512;

		int Sr = 0;
		int j = K2;
		for (int i = 15; i >= 0; i--) {
			int bit = ((j & Mr) >> i) & 0x01;
			j = j >> 1;
			if (bit != 0)
				Sr = ((Sr << 1) ^ P) & NK;
			else
				Sr = (Sr << 1) & NK;
			if ((Sr & FLAG) != 0)
				Sr = (Sr ^ G) & NK;
		}
		
		
		  j = NK2;
		  for (int i=9; i>=0; i--) {
		    int bit = ( (j & S) >> i ) & 0x01;
		    j = j>>1;
		    if (bit != 0)
		      Sr = ((Sr<<1)^P) & NK;
		    else
		      Sr = (Sr<<1) & NK;
		    if ((Sr & FLAG) != 0)
		      Sr = (Sr^G) & NK;
		    }
		return Sr;
	}
	
	static int decodeC(int Mr, int Sr) {
		final int K2 = 32768;
		final int NK = 0x7ff;
		final int FLAG = 1024;
		final int NK2 = 512;
		final int TRAP = 0x01f;
		final int RED2 = 9;

		int j = K2;
		int Mhat = 0;
		for (int i = 15; i >= 0; i--) {
			int bit = ((j & Mr) >> i) & 0x01;
			// If errors are trapped correct them
			if ((Sr & TRAP) == 0) {
				int error = ((Sr & NK2) >> RED2) & 0x01;
				bit ^= error;
				Sr = (Sr << 1) & NK;
			} else {
				Sr = (Sr << 1) & NK;
				if ((Sr & FLAG) != 0)
					Sr = (Sr ^ G) & NK;
			}
			Mhat += (bit * j);
			j = j >> 1;
		}

		return Mhat;
	}
	
	static int decode2(int Mr, int syndrome) {
		final int trap = 0x1f;

		
		int j = 32768;
		int Mhat = 0;
		for (int i = 15; i >= 0; i--) {
			int bit = ((j & Mr) >> i) & 0x01;
			// If errors are trapped correct them
			if ((syndrome & trap) == 0) {
				int error = ((syndrome & 0x200) >> 9) & 0x01;
				bit ^= error;
				syndrome = (syndrome << 1) & 0x7ff;
			} else {
				syndrome = (syndrome << 1) & 0x7ff;
				if ((syndrome & 0x400) != 0)
					syndrome = (syndrome ^ G) & 0x7ff;
			}
			Mhat += (bit * j);
			j = j >> 1;
		}

		return Mhat;
	}

	public static int assHatDecode(final int encodedMessage, final int offset) {
		final int Mr = (encodedMessage >>> syndromeBits) & messageMask;
		final int S = (encodedMessage ^ offset) & syndromeMask;

		final int K2 = 32768;
		final int P = 0x31b;
		final int NK = 0x7ff;
		final int NK2 = 512;
		final int FLAG = 1024;
		final int TRAP = 0x01f;
		final int RED2 = 9;
		int Mhat; // estimated message
		int Sr; // receiver syndrome register
		int bit; // information bit
		int i, j; // auxiliary variables
		int error;

		Sr = 0;
		j = K2;
		for (i = 15; i >= 0; i--) {
			bit = ((j & Mr) >> i) & 0x01;
			j = j >> 1;
			if (bit != 0) {
				Sr = ((Sr << 1) ^ P) & NK;
			} else {
				Sr = (Sr << 1) & NK;
			}
			if ((Sr & FLAG) != 0) {
				Sr = (Sr ^ G) & NK;
			}
		}

		// STAGE 2: Feed the redundant bits into the receiver shift register
		j = NK2;
		for (i = 9; i >= 0; i--) {
			bit = ((j & S) >> i) & 0x01;
			j = j >> 1;
			if (bit != 0) {
				Sr = ((Sr << 1) ^ P) & NK;
			} else {
				Sr = (Sr << 1) & NK;
			}
			if ((Sr & FLAG) != 0) {
				Sr = (Sr ^ G) & NK;
			}
		}

		System.out.println("AH Syndrome: " + Integer.toHexString(Sr));

		// STAGE 3: Syndrome checking and error correction of information
		j = K2;
		Mhat = 0;
		for (i = 15; i >= 0; i--) {
			bit = ((j & Mr) >> i) & 0x01;
			// If errors are trapped correct them
			if ((Sr & TRAP) == 0) {
				error = ((Sr & NK2) >> RED2) & 0x01;
				bit ^= error;
				Sr = (Sr << 1) & NK;
			} else {
				Sr = (Sr << 1) & NK;
				if ((Sr & FLAG) == 0) {
					Sr = (Sr ^ G) & NK;
				}
			}
			Mhat += (bit * j);
			j = j >> 1;
		}

		return Mhat;
	}

}
