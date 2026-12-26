package us.pixelmemory.kevin.sdr.firfilters;

public record IdentityPass() implements FilterBuilder {
	public static final FilterBuilder INSTANCE = new IdentityPass();
	private static final FilterFIR FIR = new FilterFIR() {
		@Override
		public int latency() {
			return 0;
		}

		@Override
		public float apply(final float[] circBuf, final int pos) {
			return circBuf[pos];
		}
	};

	@Override
	public FilterFIR build(final float sampleRate) {
		return FIR;
	}
}