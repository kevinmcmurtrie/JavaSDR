package us.pixelmemory.kevin.sdrconnect;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Java client for the SDRconnect WebSocket API 1.0.4. Uses the built-in
 * {@link HttpClient#newWebSocketBuilder()} stack and Jackson for JSON.
 *
 * <pre>
 * try (var client = SdrconnectClient.connect(URI.create("ws://host/ws"))) {
 *     System.out.println(client.getApiVersion());
 *     client.setProperty(SdrconnectProperty.DEVICE_VFO_FREQUENCY, "101000000");
 *     client.enableAudioStream(true);
 * }
 * </pre>
 *
 * Callbacks (push messages, binary data) run on the WebSocket listener thread;
 * keep them short or hand off to your own executor.
 */
public final class SdrconnectClient implements AutoCloseable {
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);

	/** Receives decoded binary frames (audio, IQ, spectrum). */
	@FunctionalInterface
	public interface DataListener {
		void onData(SdrconnectBinary.Data data);
	}

	/** Receives push messages that are not get_property_response/auth (i.e. property_changed). */
	@FunctionalInterface
	public interface PushListener {
		void onPush(SdrconnectEnvelope message);
	}

	public enum RecordingType {
		IQ("iq"),
		AUDIO("audio"),
		COMPRESSED_AUDIO("compressed_audio");

		private final String wire;

		private RecordingType(final String wire) {
			this.wire = wire;
		}
	}

	private final Duration timeout;
	private final String authUser;
	private final String authPassword;
	private final ConcurrentHashMap<String, CompletableFuture<SdrconnectEnvelope>> pendingGets = new ConcurrentHashMap<>();
	private volatile DataListener dataListener;
	private volatile PushListener pushListener;
	private volatile WebSocket socket;
	private final Listener listener = new Listener();

	private SdrconnectClient(final Duration timeout, final String authUser, final String authPassword) {
		this.timeout = timeout;
		this.authUser = authUser;
		this.authPassword = authPassword;
	}

	// ---- Connection ---------------------------------------------------------

	public static SdrconnectClient connect(final URI wsUri) throws Exception {
		return connect(wsUri, null, null, DEFAULT_TIMEOUT);
	}

	/** Connect with credentials; they are sent automatically when the server issues an auth_request. */
	public static SdrconnectClient connect(final URI wsUri, final String user, final String password) throws Exception {
		return connect(wsUri, user, password, DEFAULT_TIMEOUT);
	}

	public static SdrconnectClient connect(final URI wsUri, final String user, final String password, final Duration timeout) throws Exception {
		final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();
		final SdrconnectClient client = new SdrconnectClient(timeout, user, password);
		// The listener sets client.socket in onOpen, before buildAsync can complete.
		http.newWebSocketBuilder().buildAsync(wsUri, client.listener).join();
		if (client.socket == null) {
			throw new IllegalStateException("WebSocket handshake failed");
		}
		return client;
	}

	// ---- Commands -----------------------------------------------------------

	public void setProperty(final SdrconnectProperty property, final String value) throws Exception {
		setProperty(property, value, null);
	}

	public void setProperty(final SdrconnectProperty property, final String value, final Device device) throws Exception {
		send(SdrconnectEnvelope.of(EventType.SET_PROPERTY, property.wire(), value, device == null ? null : device.wire()));
	}

	public void setProperty(final SdrconnectProperty property, final long value) throws Exception {
		setProperty(property, Long.toString(value));
	}

	public void setProperty(final SdrconnectProperty property, final boolean value) throws Exception {
		setProperty(property, Boolean.toString(value));
	}

	public void setDemodulator(final DemodMode mode) throws Exception {
		setProperty(SdrconnectProperty.DEMODULATOR, mode.name());
	}

	public enum DemodMode {
		AM, USB, LSB, CW, SAM, NFM, WFM;
	}

	/** Request a property value; completes when the matching get_property_response arrives. */
	public CompletableFuture<SdrconnectEnvelope> getPropertyAsync(final SdrconnectProperty property) {
		return getPropertyAsync(property, null);
	}

	public CompletableFuture<SdrconnectEnvelope> getPropertyAsync(final SdrconnectProperty property, final Device device) {
		final String key = key(property, device);
		final CompletableFuture<SdrconnectEnvelope> future = new CompletableFuture<>();
		pendingGets.put(key, future);
		try {
			send(SdrconnectEnvelope.of(EventType.GET_PROPERTY, property.wire(), "", device == null ? null : device.wire()));
		} catch (Exception e) {
			pendingGets.remove(key);
			future.completeExceptionally(e);
		}
		return future;
	}

	/** Blocking convenience with timeout. */
	public String getProperty(final SdrconnectProperty property) throws Exception {
		return getProperty(property, null);
	}

	public String getProperty(final SdrconnectProperty property, final Device device) throws Exception {
		try {
			return getPropertyAsync(property, device).get(timeout.toMillis(), TimeUnit.MILLISECONDS).value();
		} catch (ExecutionException e) {
			Throwable c = e.getCause();
			if (c instanceof Exception ex) {
				throw ex;
			}
			throw e;
		} catch (TimeoutException e) {
			pendingGets.keySet().removeIf(k -> k.startsWith(property.wire() + "|"));
			throw e;
		}
	}

	public String getApiVersion() throws Exception {
		return getProperty(SdrconnectProperty.API_VERSION);
	}

	public void enableIqStream(final boolean enable) throws Exception {
		sendBool(EventType.IQ_STREAM_ENABLE, enable);
	}

	public void enableAudioStream(final boolean enable) throws Exception {
		sendBool(EventType.AUDIO_STREAM_ENABLE, enable);
	}

	public void enableSpectrumStream(final boolean enable) throws Exception {
		sendBool(EventType.SPECTRUM_ENABLE, enable);
	}

	public void enableDeviceStream(final boolean enable) throws Exception {
		sendBool(EventType.DEVICE_STREAM_ENABLE, enable);
	}

	public void selectDeviceByIndex(final int index) throws Exception {
		send(SdrconnectEnvelope.of(EventType.SELECTED_DEVICE, "", Integer.toString(index)));
	}

	public void selectDeviceBySerial(final String serialOrMode) throws Exception {
		send(SdrconnectEnvelope.of(EventType.SELECTED_DEVICE_SERIAL, "", serialOrMode));
	}

	public void selectDeviceByName(final String nameOrMode) throws Exception {
		send(SdrconnectEnvelope.of(EventType.SELECTED_DEVICE_NAME, "", nameOrMode));
	}

	public void startRecording(final RecordingType type) throws Exception {
		send(SdrconnectEnvelope.of(EventType.START_RECORDING, "", type.wire));
	}

	public void stopRecording() throws Exception {
		send(SdrconnectEnvelope.of(EventType.STOP_RECORDING, "", ""));
	}

	public void applyDeviceProfile(final String profileName) throws Exception {
		send(SdrconnectEnvelope.of(EventType.APPLY_DEVICE_PROFILE, "", profileName));
	}

	public void setPrimaryDeviceEnabled(final boolean enable) throws Exception {
		sendBool(EventType.SET_PRIMARY_DEVICE_ENABLE, enable);
	}

	public void setSecondaryDeviceEnabled(final boolean enable) throws Exception {
		sendBool(EventType.SET_SECONDARY_DEVICE_ENABLE, enable);
	}

	// ---- Listeners and lifecycle ---------------------------------------------

	public void onData(final DataListener listener) {
		this.dataListener = listener;
	}

	public void onPush(final PushListener listener) {
		this.pushListener = listener;
	}

	@Override
	public void close() {
		final WebSocket s = socket;
		if (s != null) {
			try {
				s.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
			} catch (RuntimeException ignored) {
				// already closed
			}
		}
	}

	// ---- Internals -------------------------------------------------------------

	private void send(final SdrconnectEnvelope envelope) throws Exception {
		socket.sendText(JSON.writeValueAsString(envelope), true).join();
	}

	private void sendAuth() {
		if (authUser == null || authPassword == null) {
			System.err.println("SDRconnectClient: server requested auth but no credentials were configured");
			return;
		}
		try {
			send(SdrconnectEnvelope.of(EventType.AUTH, authUser, authPassword));
		} catch (Exception e) {
			System.err.println("SDRconnectClient: auth send failed: " + e.getMessage());
		}
	}

	private void sendBool(final EventType type, final boolean value) throws Exception {
		send(SdrconnectEnvelope.of(type, "", Boolean.toString(value)));
	}

	/** Requests may omit device (server defaults to primary) and responses name it explicitly. */
	private static String key(final SdrconnectProperty property, final Device device) {
		return property.wire() + "|" + (device == null ? Device.PRIMARY.wire() : device.wire());
	}

	private String keyOfResponse(final SdrconnectEnvelope e) {
		final SdrconnectProperty p = SdrconnectProperty.fromWire(e.property());
		final String prop = p == null ? e.property() : p.wire();
		final Device d = e.device() == null || e.device().isEmpty() ? Device.PRIMARY : Device.fromWire(e.device());
		return prop + "|" + d.wire();
	}

	private void handleText(final String json) {
		final SdrconnectEnvelope envelope;
		try {
			envelope = JSON.readValue(json, SdrconnectEnvelope.class);
		} catch (Exception e) {
			System.err.println("SDRconnectClient: unparsable message: " + json);
			return;
		}
		switch (envelope.type()) {
			case GET_PROPERTY_RESPONSE -> {
				final CompletableFuture<SdrconnectEnvelope> future = pendingGets.remove(keyOfResponse(envelope));
				if (future != null) {
					future.complete(envelope);
				}
			}
			case AUTH_REQUEST -> sendAuth();
			default -> {
				final PushListener listener = pushListener;
				if (listener != null) {
					listener.onPush(envelope);
				}
			}
		}
	}

	private void failAllPending(final Throwable cause) {
		pendingGets.values().forEach(f -> f.completeExceptionally(cause));
		pendingGets.clear();
	}

	private final class Listener implements WebSocket.Listener {
		private StringBuilder textBuffer;

		@Override
		public void onOpen(final WebSocket ws) {
			socket = ws;
			ws.request(1);
		}

		@Override
		public CompletionStage<?> onText(final WebSocket ws, final CharSequence data, final boolean last) {
			if (textBuffer == null) {
				textBuffer = new StringBuilder();
			}
			textBuffer.append(data);
			if (last) {
				final String json = textBuffer.toString();
				textBuffer = null;
				handleText(json);
			}
			ws.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onBinary(final WebSocket ws, final ByteBuffer data, final boolean last) {
			// One payload per binary frame per the API doc.
			final DataListener listener = dataListener;
			if (listener != null && last) {
				listener.onData(SdrconnectBinary.decode(data));
			}
			ws.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(final WebSocket ws, final int statusCode, final String reason) {
			failAllPending(new IllegalStateException("WebSocket closed: " + statusCode + " " + reason));
			return null;
		}

		@Override
		public void onError(final WebSocket ws, final Throwable error) {
			failAllPending(error);
		}
	}
}