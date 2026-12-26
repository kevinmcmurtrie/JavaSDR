package us.pixelmemory.kevin.sdrconnect;

/**
 * Tuner channel of a dual tuner device. Omitted on the wire for Primary.
 */
public enum Device {
	PRIMARY("primary"),
	SECONDARY("secondary");

	private final String wire;

	private Device(final String wire) {
		this.wire = wire;
	}

	public String wire() {
		return wire;
	}

	public static Device fromWire(final String wire) {
		if (wire == null || wire.isEmpty()) {
			return PRIMARY;
		}
		return switch (wire) {
			case "primary" -> PRIMARY;
			case "secondary" -> SECONDARY;
			default -> throw new IllegalArgumentException("Unknown device: " + wire);
		};
	}
}