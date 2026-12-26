package us.pixelmemory.kevin.sdrconnect;

import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Documented property names. The wire value is always a string; use {@link #isBoolean()} /
 * {@link #isReadOnly()} to interpret.
 */
public enum SdrconnectProperty {
	DEVICE_CENTER_FREQUENCY(false, false),
	DEVICE_SAMPLE_RATE(false, false),
	DEVICE_VFO_FREQUENCY(false, false),
	LNA_STATE(false, false),
	LNA_STATE_MIN(false, true),
	LNA_STATE_MAX(false, true),
	RF_NOTCH_ENABLE(true, false),
	DAB_NOTCH_ENABLE(true, false),
	FILTER_BANDWIDTH(false, false),
	DEMODULATOR(false, false),
	DEMOD_MAX_BANDWIDTH(false, true),
	STARTED(false, true),
	OVERLOAD(true, true),
	CAN_CONTROL(true, true),
	AUDIO_VOLUME_PERCENT(false, false),
	AUDIO_MUTE(true, false),
	AUDIO_LIMITERS(true, false),
	AUDIO_FILTER(true, false),
	SQUELCH_ENABLE(true, false),
	SQUELCH_THRESHOLD(false, false),
	AGC_ENABLE(true, false),
	AGC_THRESHOLD(false, false),
	NB_WIDEBAND_ENABLE(true, false),
	NB_WIDEBAND_THRESHOLD(false, false),
	WFM_STEREO_ENABLE(true, false),
	NOISE_REDUCTION_ENABLE(true, false),
	NOISE_REDUCTION_STRENGTH(false, false),
	NFM_DEEMPHASIS_ENABLE(true, false),
	SPECTRUM_REF_LEVEL(false, false),
	SPECTRUM_BASE(false, false),
	RDS_PS(false, true),
	RDS_PI(false, true),
	RDS_PTY(false, true),
	RDS_RADIOTEXT(false, true),
	RDS_ENABLE(true, false),
	SIGNAL_POWER(false, true),
	SIGNAL_SNR(false, true),
	WFM_STEREO(true, true),
	AM_LOWCUT_FREQUENCY(false, false),
	SSB_LOWCUT_FREQUENCY(false, false),
	NFM_LOWCUT_FREQUENCY(false, false),
	VALID_ANTENNAS(false, true),
	ACTIVE_ANTENNA(false, false),
	VALID_DEVICES(false, true),
	ACTIVE_DEVICE(false, true),
	API_VERSION(false, true),
	IQ_AVAILABLE(true, true);

	private final boolean booleanValued;
	private final boolean readOnly;

	private static final Map<String, SdrconnectProperty> BY_WIRE;

	static {
		BY_WIRE = Stream.of(values()).collect(Collectors.toMap(SdrconnectProperty::wire, p -> p));
	}

	private SdrconnectProperty(final boolean booleanValued, final boolean readOnly) {
		this.booleanValued = booleanValued;
		this.readOnly = readOnly;
	}

	public String wire() {
		return name().toLowerCase(java.util.Locale.ROOT);
	}

	public boolean isBoolean() {
		return booleanValued;
	}

	public boolean isReadOnly() {
		return readOnly;
	}

	public static SdrconnectProperty fromWire(final String wire) {
		return BY_WIRE.get(wire); // null for unknown properties (forward compatible)
	}

	/** Convenience for parsing a property value as its natural Java type. */
	public Object parse(final String value) {
		if (booleanValued) {
			return Boolean.parseBoolean(value);
		}
		if (this == DEVICE_CENTER_FREQUENCY || this == DEVICE_VFO_FREQUENCY || this == LNA_STATE || this == LNA_STATE_MIN || this == LNA_STATE_MAX
				|| this == FILTER_BANDWIDTH || this == DEMOD_MAX_BANDWIDTH || this == RDS_PI || this == RDS_PTY
				|| this == AM_LOWCUT_FREQUENCY || this == SSB_LOWCUT_FREQUENCY || this == NFM_LOWCUT_FREQUENCY) {
			return Long.parseLong(value);
		}
		if (this == DEVICE_SAMPLE_RATE || this == SIGNAL_POWER || this == SIGNAL_SNR) {
			return Double.parseDouble(value);
		}
		return value;
	}
}