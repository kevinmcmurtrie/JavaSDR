package us.pixelmemory.kevin.sdrconnect;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Decoding of SDRconnect binary frames. A frame starts with a 2-byte little endian
 * payload type; the remainder depends on the type.
 */
public final class SdrconnectBinary {
	public enum PayloadType {
		PCM_STEREO_PRIMARY(1),
		IQ_PRIMARY(2),
		SPECTRUM_PRIMARY(3),
		PCM_STEREO_SECONDARY(4),
		IQ_SECONDARY(5),
		SPECTRUM_SECONDARY(6);

		private final int wire;

		private PayloadType(final int wire) {
			this.wire = wire;
		}

		public int wire() {
			return wire;
		}

		public static PayloadType fromWire(final int wire) {
			for (final PayloadType t : values()) {
				if (t.wire == wire) {
					return t;
				}
			}
			return null;
		}
	}

	public record Data(PayloadType type, short[] samples, byte[] spectrum) {
	}

	private SdrconnectBinary() {
	}

	public static Data decode(final ByteBuffer frame) {
		if (frame.remaining() < 2) {
			throw new IllegalArgumentException("Binary frame shorter than payload type header");
		}
		final ByteBuffer buf = frame.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
		if (buf.remaining() < 2) {
			throw new IllegalArgumentException("Binary frame shorter than payload type header");
		}
		final short typeWire = buf.getShort();
		final PayloadType type = PayloadType.fromWire(Short.toUnsignedInt(typeWire));
		if (type == null) {
			throw new IllegalArgumentException("Unknown binary payload type: " + typeWire);
		}
		return switch (type) {
			case PCM_STEREO_PRIMARY, PCM_STEREO_SECONDARY, IQ_PRIMARY, IQ_SECONDARY ->
				new Data(type, int16(buf), null);
			case SPECTRUM_PRIMARY, SPECTRUM_SECONDARY ->
				new Data(type, null, u8(buf));
		};
	}

	private static short[] int16(final ByteBuffer buf) {
		final short[] out = new short[buf.remaining() / 2];
		for (int i = 0; i < out.length; i++) {
			out[i] = buf.getShort();
		}
		return out;
	}

	private static byte[] u8(final ByteBuffer buf) {
		final byte[] out = new byte[buf.remaining()];
		buf.get(out);
		return out;
	}
}