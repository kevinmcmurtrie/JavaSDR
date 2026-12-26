package us.pixelmemory.kevin.sdr;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.util.HashMap;
import java.util.HashSet;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.WindowConstants;

public class IQVisualizer extends JPanel {
	private static final long serialVersionUID = -2563504248168923189L;
	private final HashMap<Color, Point2D.Float> previousPoints = new HashMap<>();
	private final HashSet<Color> syncColor = new HashSet<>();
	private final HashSet<Color> fadeColor = new HashSet<>();
	private boolean clearOnWrap= false;
	private boolean fadeOnWrap= false;

	private final BufferedImage img;
	private final BufferedImage imgOff;
	private final byte pixels[];
	private final byte pixelsOff[];
	private float analogXScale;

	private final Graphics imgG;

	private final JFrame frame;
	private boolean doClear;
	private boolean doFade;

	public IQVisualizer() {
		this(1);
	}

	public IQVisualizer(final float analogXScale) {
		super(false);	//This repaints in the middle of the fucking super constructor.
		this.analogXScale = analogXScale;

		img = new BufferedImage(1000, 1000, BufferedImage.TYPE_3BYTE_BGR);
		pixels = ((DataBufferByte) img.getRaster().getDataBuffer()).getData();
		imgOff = new BufferedImage(1000, 1000, BufferedImage.TYPE_3BYTE_BGR);
		pixelsOff = ((DataBufferByte) imgOff.getRaster().getDataBuffer()).getData();
		imgG = img.createGraphics();

		frame = new JFrame();
		frame.setSize(1000, 1000);
		frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
		frame.setTitle("Test Frame");
		frame.add(this);
		setBounds(0, 0, 1000, 1000);
		frame.setVisible(true);
	}
	
	public void setScale (float analogXScale) {
		this.analogXScale = analogXScale;
	}


	public void close() {
		frame.setVisible(false);
	}
	
	@Override
	public void repaint() {
		if ((frame == null) || !frame.isVisible()) {
			System.out.println("Fuck AWT");
			return;
		}
		
		System.arraycopy(pixels, 0, pixelsOff, 0, pixelsOff.length);
		if (doClear) {
			doClear = false;
			doFade= false;
			for (int i = pixels.length - 1; i >= 0; --i) {
				pixels[i] = 0;
			}
			previousPoints.clear();
		}
		if (doFade) {
			doFade = false;
			fadeStrong();
		}
		super.repaint();
	}

	@Override
	protected void paintComponent(final Graphics g) {
		super.paintComponent(g);
		g.drawImage(imgOff, 0, 0, null);
		
	}

	public void fadeLight() {
		for (int i = pixels.length - 1; i >= 0; --i) {
			int v = pixels[i] & 0xFF;
			v -= 1;
			if (v > 0) {
				pixels[i] = (byte) v;
			} else {
				pixels[i] = (byte) 0;
			}
		}
	}

	public void fade() {
		for (int i = pixels.length - 1; i >= 0; --i) {
			int v = pixels[i] & 0xFF;
			v -= 1 + v / 64;
			if (v > 0) {
				pixels[i] = (byte) v;
			} else {
				pixels[i] = (byte) 0;
			}
		}
	}

	public void fadeStrong() {
		for (int i = pixels.length - 1; i >= 0; --i) {
			int v = pixels[i] & 0xFF;
			v -= 1 + v / 2;
			if (v > 0) {
				pixels[i] = (byte) v;
			} else {
				pixels[i] = (byte) 0;
			}
		}
	}

	public void clear() {
		doClear = true;
	}

	private static IQSample phase0 = new IQSample();
	private static IQSample phase1 = new IQSample((float)Math.PI / 2);
	private static IQSample phase2 = new IQSample((float)Math.PI);
	private static IQSample phase3 = new IQSample((float)Math.PI + (float)Math.PI / 2);

	private static Color marker0 = new Color(254, 254, 254);
	private static Color markerQuads = new Color(50, 50, 50);

	public void markCenter() {
		imgG.setColor(marker0);
		imgG.fillOval(500, 500, 9, 9);
		drawIQ(marker0, phase0);
		previousPoints.remove(marker0);
		drawIQ(markerQuads, phase1);
		previousPoints.remove(markerQuads);
		drawIQ(markerQuads, phase2);
		previousPoints.remove(markerQuads);
		drawIQ(markerQuads, phase3);
		previousPoints.remove(markerQuads);
	}

	public void syncOnColor(final Color c) {
		syncColor.add(c);
	}
	public void fadeOnColor(final Color c) {
		fadeColor.add(c);
	}
	public void clearOnWrap (boolean on) {
		clearOnWrap= on;
	}
	public void fadeOnWrap (boolean on) {
		fadeOnWrap= on;
	}

	public void drawAnalog(final Color c, final float v) {
		if (!Float.isFinite(v)) {
			throw new IllegalArgumentException ("Invalid analog sample: " + v);
		}
		final Point2D.Float previous = previousPoints.computeIfAbsent(c, x -> new Point2D.Float(0, 800));

		float x = previous.x + analogXScale;
		final boolean wrap= x >= 1000;
		if (wrap) {
			x= 0;
		}
		final int y = SimplerMath.clamp((int) (800 - (v * 100)), 0, img.getHeight()-1);

		imgG.setColor(c);
		if (previous.x < x) {
			imgG.drawLine(Math.round(previous.x), Math.round(previous.y), Math.round(x), y);
		}
		previous.x = x;
		previous.y = y;
		
		if (wrap) {
			doClear = clearOnWrap || syncColor.contains(c);
			doFade = fadeOnWrap || fadeColor.contains(c);
			repaint();
		}
	}

	public void reset(final Color c) {
		previousPoints.remove(c);
	}

	// Vertical = in, horizontal= quadrature
	public void drawIQ(final Color c, final IQSample s) {
		if (s != null) {
			if (!Float.isFinite(s.in) || !Float.isFinite(s.in)) {
				throw new IllegalArgumentException ("Invalid IQSample: " + s);
			}
			final int x = SimplerMath.clamp(500 + (int) (400 * s.in), 0, img.getWidth()-8);
			final int y = SimplerMath.clamp(500 - (int) (400 * s.quad), 0, img.getHeight()-8);
			imgG.setColor(c);
			imgG.fillOval(x, y, 9, 9);
			final Point2D.Float previous = previousPoints.get(c);
			if (previous != null) {
				imgG.setColor(Color.gray);
				imgG.drawLine(Math.round(previous.x), Math.round(previous.y), x, y);

				if ((y > 500) && (previous.y <= 500) && syncColor.contains(c)) {
					doFade = true;
					repaint();
				}

				previous.x = x;
				previous.y = y;
			} else {
				previousPoints.put(c, new Point2D.Float(x, y));
			}
		} else {
			previousPoints.remove(c);
		}
	}
}
