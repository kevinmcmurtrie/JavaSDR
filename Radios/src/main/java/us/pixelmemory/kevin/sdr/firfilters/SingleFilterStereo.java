package us.pixelmemory.kevin.sdr.firfilters;

import us.pixelmemory.kevin.sdr.FloatPairConsumer;

public final class SingleFilterStereo<T extends Throwable> implements FloatPairConsumer<T> {
	private final FloatPairConsumer<T> consumer;
	private final float circBufLeft[], circBufRight[];
	private final FilterFIR filter;
	private final int sampleLatency;
	private int pos = 0;

	public SingleFilterStereo(final float sampleRate, final FilterBuilder filter, final FloatPairConsumer<T> consumer) {
		this.consumer = consumer;
		this.filter = filter.build(sampleRate);
		sampleLatency = this.filter.latency();
		circBufLeft = CircbufBuilder.createMaskableCircularBuffer(1 + 2 * sampleLatency);
		circBufRight = CircbufBuilder.createMaskableCircularBuffer(1 + 2 * sampleLatency);
	}

	@Override
	public void accept(final float left, final float right) throws T {
		circBufLeft[pos] = left;
		circBufRight[pos] = right;
		final int sampleIdx = (pos - sampleLatency) & (circBufLeft.length - 1);
		pos = (pos + 1) & (circBufLeft.length - 1);
		consumer.accept(filter.apply(circBufLeft, sampleIdx), filter.apply(circBufRight, sampleIdx));
	}
}
