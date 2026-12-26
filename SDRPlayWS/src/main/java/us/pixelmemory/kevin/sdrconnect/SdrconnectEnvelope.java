package us.pixelmemory.kevin.sdrconnect;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Common JSON envelope of the SDRconnect WebSocket API (1.0.4). All values are strings on the wire.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SdrconnectEnvelope(
		@JsonProperty("event_type") String eventType,
		@JsonProperty("property") String property,
		@JsonProperty("value") String value,
		@JsonProperty("device") String device) {

	public static SdrconnectEnvelope of(EventType eventType, String property, String value) {
		return new SdrconnectEnvelope(eventType.wire(), property, value, null);
	}

	public static SdrconnectEnvelope of(EventType eventType, String property, String value, String device) {
		return new SdrconnectEnvelope(eventType.wire(), property, value, device);
	}

	public EventType type() {
		return EventType.fromWire(eventType);
	}
}