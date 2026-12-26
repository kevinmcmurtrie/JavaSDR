package us.pixelmemory.kevin.sdrconnect;

import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public enum EventType {
	// Client -> SDRconnect
	SET_PROPERTY("set_property"),
	GET_PROPERTY("get_property"),
	IQ_STREAM_ENABLE("iq_stream_enable"),
	AUDIO_STREAM_ENABLE("audio_stream_enable"),
	SPECTRUM_ENABLE("spectrum_enable"),
	DEVICE_STREAM_ENABLE("device_stream_enable"),
	SELECTED_DEVICE("selected_device"),
	SELECTED_DEVICE_SERIAL("selected_device_serial"),
	SELECTED_DEVICE_NAME("selected_device_name"),
	START_RECORDING("start_recording"),
	STOP_RECORDING("stop_recording"),
	APPLY_DEVICE_PROFILE("apply_device_profile"),
	SET_PRIMARY_DEVICE_ENABLE("set_primary_device_enable"),
	SET_SECONDARY_DEVICE_ENABLE("set_secondary_device_enable"),
	AUTH("auth"),

	// SDRconnect -> Client
	PROPERTY_CHANGED("property_changed"),
	GET_PROPERTY_RESPONSE("get_property_response"),
	AUTH_REQUEST("auth_request"),
	AUTH_STATUS("auth_status");

	private final String wire;

	private EventType(final String wire) {
		this.wire = wire;
	}

	public String wire() {
		return wire;
	}

	private static final Map<String, EventType> BY_WIRE = Stream.of(values()).collect(Collectors.toMap(EventType::wire, e -> e));

	public static EventType fromWire(final String wire) {
		final EventType result = BY_WIRE.get(wire);
		if (result == null) {
			throw new IllegalArgumentException("Unknown event_type: " + wire);
		}
		return result;
	}
}