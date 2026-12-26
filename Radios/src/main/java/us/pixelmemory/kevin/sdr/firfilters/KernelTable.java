package us.pixelmemory.kevin.sdr.firfilters;

import java.awt.Color;
import java.util.concurrent.ConcurrentHashMap;

import us.pixelmemory.kevin.sdr.FloatFunction;
import us.pixelmemory.kevin.sdr.IQVisualizer;

public final class KernelTable implements FloatFunction<RuntimeException> {

	@FunctionalInterface
	public interface KernelInterface {
		/**
		 * Build a kernel. These are generated per window.
		 *
		 * @param a Lobes; size
		 * @param windowCenter The center of the window. May be zero for a half window.
		 * @param halfWidth The number of samples to generate. If there's a non zero center, the samples are doubled.
		 * @param window Destination
		 */
		void fill(int a, int windowCenter, int halfWidth, float window[]);
	}

	@FunctionalInterface
	public interface WindowInterface {
		/**
		 * Apply a kernel window to a kernel table. The result is cached.
		 *
		 * @param windowCenter
		 * @param halfWidth
		 * @param window
		 */
		void apply(int windowCenter, int halfWidth, float window[]);
	}

	public enum Base implements KernelInterface {
		Sync() {
			@Override
			public void fill(final int a, final int windowCenter, final int halfWidth, final float window[]) {
				for (int k = 0; k <= halfWidth; ++k) {
					final double v = (k != 0) ? sinc((double) k * a / halfWidth) : 1;
					if (windowCenter > 0) {
						window[windowCenter - k] = (float) v;
					}
					window[windowCenter + k] = (float) v;
				}
			}
		}
	}

	public enum Window implements WindowInterface {
		/** Bouncy but a sharp response. It's a very wide window. */
		Welch9() {
			@Override
			public void apply(final int windowCenter, final int halfWidth, final float window[]) {
				for (int k = 1; k <= halfWidth; ++k) {
					final double v = 1 - Math.pow(k / (double) halfWidth, 9);
					if (windowCenter > 0) {
						window[windowCenter - k] *= (float) v;
					}
					window[windowCenter + k] *= (float) v;
				}
			}
		},
		Welch3() {
			@Override
			public void apply(final int windowCenter, final int halfWidth, final float window[]) {
				for (int k = 1; k <= halfWidth; ++k) {
					final double v = 1 - Math.pow(k / (double) halfWidth, 3);
					if (windowCenter > 0) {
						window[windowCenter - k] *= (float) v;
					}
					window[windowCenter + k] *= (float) v;
				}
			}
		},
		/** Fast and some bumping */
		Welch2() {
			@Override
			public void apply(final int windowCenter, final int halfWidth, final float window[]) {
				for (int k = 1; k <= halfWidth; ++k) {
					final double v = 1 - Math.pow(k / (double) halfWidth, 2);
					if (windowCenter > 0) {
						window[windowCenter - k] *= (float) v;
					}
					window[windowCenter + k] *= (float) v;
				}
			}
		},

		/** Good general purpose window */
		Lanczos() {
			@Override
			public void apply(final int windowCenter, final int halfWidth, final float window[]) {
				for (int k = 1; k <= halfWidth; ++k) {
					final double v = sinc((double) k / halfWidth);
					if (windowCenter > 0) {
						window[windowCenter - k] *= (float) v;
					}
					window[windowCenter + k] *= (float) v;
				}
			}
		},
		/** Slow and very smooth. It's a very narrow window. */
		BlackmanNuttall() {
			@Override
			public void apply(final int windowCenter, final int halfWidth, final float window[]) {
				for (int k = 1; k <= halfWidth; ++k) {
					final double d = 0.5 + k / (halfWidth * 2d - 1d);
					final double v = 0.3635819 - 0.4891775 * Math.cos(2 * PI * d) + 0.1365995 * Math.cos(4 * PI * d) - 0.0106411 * Math.cos(6 * PI * d);
					if (windowCenter > 0) {
						window[windowCenter - k] *= (float) v;
					}
					window[windowCenter + k] *= (float) v;
				}
			}
		}
	}

	public static KernelTable of(final int a) {
		return of(a, Base.Sync, Window.Lanczos);
	}

	public static KernelTable of(final int a, final WindowInterface wi) {
		return of(a, Base.Sync, wi);
	}

	public static KernelTable of(final int a, final KernelInterface ki, final WindowInterface wi) {
		if (a < 0) {
			throw new IllegalArgumentException("a must be positive");
		}

		return singletons.computeIfAbsent(new CacheKey(a, ki, wi), KernelTable::new);
	}

	public final int A;

	/**
	 * Kernel is -A .. A, 0 is center
	 */
	@Override
	public float apply(final float distance) {
		return get(distance);
	}

	public float get(final float distance) {
		// Use linear interpolation to reduce the table size
		final float scaledDistance = Math.abs(distance) * xScale;
		final int base = (int) scaledDistance;
		if (base >= tableSize) {
			return 0f;
		}

		final float interpolation = scaledDistance - base;
		return (1 - interpolation) * table[base] + interpolation * table[base + 1]; // Table is oversized by 1 to accommodate
	}

	// To factor out an internal scaling factor
	public float getScale() {
		return xScale;
	}

	public float getPreScaled(final float distance) {
		// Use linear interpolation to reduce the table size
		final float scaledDistance = Math.abs(distance);
		final int base = (int) scaledDistance;
		if (base >= tableSize) {
			// Downsamplers intentionally go out of bounds
			return 0f;
		}

		final float interpolation = scaledDistance - base;
		return (1 - interpolation) * table[base] + interpolation * table[base + 1]; // Table is oversized by 1 to accommodate
	}

	private record CacheKey(int a, KernelInterface ki, WindowInterface wi) {
	}

	/** Need to cache these to reduce RAM footprint (therefore throughput) */
	private static final ConcurrentHashMap<CacheKey, KernelTable> singletons = new ConcurrentHashMap<>();
	private final int tableSize;
	private final float table[]; // Half of the symmetrical table
	private final float xScale;

	private KernelTable(final CacheKey key) {
		this.A = key.a;
		tableSize = A * 48; // Samples per half-lobe. Uses linear interpolation.

		xScale = (float) tableSize / A;
		final int overSizedTable = tableSize + 1; // For linear interpolation
		table = new float[overSizedTable];
		key.ki.fill(A, 0, tableSize, table);
		key.wi.apply(0, tableSize, table);
	}

	private static final double PI = Math.PI;

	private static double sinc(final double x) {
		if (x == 0) {
			return 1;
		}
		final double px = PI * x;
		return Math.sin(px) / px;
	}

	public static void main(final String args[]) throws InterruptedException {
		final IQVisualizer vis = new IQVisualizer();
		final int a = 10;
		final KernelTable lz = KernelTable.of(a);
		final float zoom = 8f;
		for (float i = -a / zoom; i < a / zoom; i += a / (zoom * 500f)) {
			vis.drawAnalog(Color.red, 6 * lz.apply(i));
		}
		vis.repaint();
	}
}
