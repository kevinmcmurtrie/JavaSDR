package us.pixelmemory.kevin.sdr.firfilters;

import us.pixelmemory.kevin.sdr.FloatPairConsumer;

public final class SingleFilterStereoAlpha<T extends Throwable> {
	private final FloatPairConsumer<T> consumer;
	private final float circBufLeft[], circBufRight[], circBufAlpha[];
	private final FilterAlphaFIR filter;
	private final int sampleLatency;
	private int pos = 0;

	public SingleFilterStereoAlpha(final float sampleRate, final FilterAlphaBuilder filter, final FloatPairConsumer<T> consumer) {
		this.consumer = consumer;
		this.filter = filter.build(sampleRate);
		sampleLatency = this.filter.latency();
		circBufLeft = CircbufBuilder.createMaskableCircularBuffer(1 + 2 * sampleLatency);
		circBufRight = CircbufBuilder.createMaskableCircularBuffer(1 + 2 * sampleLatency);
		circBufAlpha = CircbufBuilder.createMaskableCircularBuffer(1 + 2 * sampleLatency);
	}


	public void accept(final float left, final float right, final float alpha) throws T {
		circBufLeft[pos] = left;
		circBufRight[pos] = right;
		circBufAlpha[pos]= alpha;
		final int sampleIdx = (pos - sampleLatency) & (circBufLeft.length - 1);
		pos = (pos + 1) & (circBufLeft.length - 1);
		consumer.accept(filter.apply(circBufLeft, circBufAlpha, sampleIdx), filter.apply(circBufRight, circBufAlpha, sampleIdx));
	}
}
