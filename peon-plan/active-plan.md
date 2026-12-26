# SDRconnect WebSocket API — Java client (project SDRPlayWS)

## Context
- API doc: SDRPlayWS/SDRconnect_WebSocket_API.pdf (API 1.0.4) — extracted to /tmp/sdrconnect_api.txt.
- JSON envelope: {event_type, property, value, device?}, all strings.
- Client→server events: set_property, get_property, iq_stream_enable, audio_stream_enable, spectrum_enable, device_stream_enable, selected_device(_serial/_name), start/stop_recording, apply_device_profile, set_primary/secondary_device_enable, auth (TLS).
- Server→client events: property_changed, get_property_response, auth_request, auth_status.
- Binary frames: 2-byte LE payload type: 1/4 PCM stereo LRLR @48k (primary/secondary), 2/5 int16 interleaved IQ, 3/6 u8 spectrum bins.
- Transport: java.net.http.WebSocket via HttpClient.newWebSocketBuilder() (JDK built-in, user-confirmed). No hand-rolled framing.
- Jackson 2.19.2 available in local ~/.m2 → no network needed.

## Design
Package us.pixelmemory.kevin.sdrconnect, files:
1. pom.xml — add jackson-databind 2.19.2.
2. SdrconnectEnvelope — Jackson record: @JsonProperty event_type/property/value/device.
3. EventType — enum for client + server event_type values (SNAKE_CASE wire names).
4. Property — enum of documented property names.
5. SdrconnectClient — main class:
   - connect(URI, optional credentials), close()
   - typed send helpers per documented event (setProperty, getProperty, enableIq/Audio/Spectrum, selectDevice, startRecording, …)
   - getProperty → CompletableFuture<String> completed by get_property_response (request/response correlation by property+device; timeouts)
   - event push listener callbacks
   - auth: answer auth_request with credentials automatically (TLS)
6. SdrconnectBinaryHandler + SdrconnectData — decode binary frames: payload type enum, decode PCM (short[]), IQ (short[] interleaved), spectrum (byte[]); deliver to listener.
7. SdrconnectDemo (main) — tiny CLI demo: connect, get api_version, tune, enable audio, print property changes (or just a usage skeleton).

## Steps
1. Confirm WS transport question with user.
2. pom + envelope/enums.
3. Client (text protocol + correlation + auth).
4. Binary decode.
5. Demo + build (mvn -pl SDRPlayWS compile) + small offline unit test of envelope/binary decode with Jackson.

## Verification
- mvn compile clean; unit tests for JSON round-trip and binary frame decode.