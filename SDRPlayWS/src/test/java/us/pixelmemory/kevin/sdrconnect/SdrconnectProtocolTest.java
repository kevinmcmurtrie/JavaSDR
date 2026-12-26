package us.pixelmemory.kevin.sdrconnect;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

public class SdrconnectProtocolTest {
	private static final ObjectMapper JSON = new ObjectMapper();

	@Test
	public void envelopeSerializesWithSnakeCaseAndOmitsNullDevice() throws Exception {
		final String json = JSON.writeValueAsString(SdrconnectEnvelope.of(EventType.SET_PROPERTY, "device_center_frequency", "101000000"));
		assertEquals("{\"event_type\":\"set_property\",\"property\":\"device_center_frequency\",\"value\":\"101000000\"}", json);
	}

	@Test
	public void envelopeParsesDocExample() throws Exception {
		final SdrconnectEnvelope e = JSON.readValue("{\"event_type\":\"get_property_response\",\"property\":\"device_vfo_frequency\",\"device\":\"primary\",\"value\":\"101000000\"}", SdrconnectEnvelope.class);
		assertEquals(EventType.GET_PROPERTY_RESPONSE, e.type());
		assertEquals(SdrconnectProperty.DEVICE_VFO_FREQUENCY, SdrconnectProperty.fromWire(e.property()));
		assertEquals("101000000", e.value());
	}

	@Test
	public void allEventWireNamesRoundTrip() {
		for (final EventType t : EventType.values()) {
			assertEquals(t, EventType.fromWire(t.wire()));
		}
	}

	@Test
	public void decodesIqFrame() {
		// payload type 2 (IQ primary), samples 1, -2 LE
		final ByteBuffer frame = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN);
		frame.putShort((short) 2).putShort((short) 1).putShort((short) -2);
		frame.flip();
		final SdrconnectBinary.Data data = SdrconnectBinary.decode(frame);
		assertEquals(SdrconnectBinary.PayloadType.IQ_PRIMARY, data.type());
		assertArrayEquals(new short[] { 1, -2 }, data.samples());
		assertNull(data.spectrum());
	}

	@Test
	public void decodesSpectrumFrame() {
		final ByteBuffer frame = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
		frame.putShort((short) 3).put((byte) 0xFF).put((byte) 0x80);
		frame.flip();
		final SdrconnectBinary.Data data = SdrconnectBinary.decode(frame);
		assertEquals(SdrconnectBinary.PayloadType.SPECTRUM_PRIMARY, data.type());
		assertArrayEquals(new byte[] { (byte) 0xFF, (byte) 0x80 }, data.spectrum());
	}
}