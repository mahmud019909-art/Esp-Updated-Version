package dev.fx.blockesp.gui;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Small hand-drawn widgets and drawing helpers used by {@link EspScreen}. */
final class Ui {
	static final int PANEL = 0xF2101319;
	static final int CARD = 0xFF181C26;
	static final int CARD_HOVER = 0xFF202533;
	static final int STROKE = 0xFF2B3142;
	static final int ACCENT = 0xFF00D4FF;
	static final int TEXT = 0xFFE9ECF3;
	static final int MUTED = 0xFF8C93A6;
	static final int ON = 0xFF27C97A;
	static final int OFF = 0xFF4A5066;
	static final int DANGER = 0xFFE5484D;

	private Ui() {
	}

	static boolean inside(int mx, int my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	static void rect(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
		g.fill(x, y, x + w, y + h, color);
	}

	static void border(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
		g.fill(x, y, x + w, y + 1, color);
		g.fill(x, y + h - 1, x + w, y + h, color);
		g.fill(x, y + 1, x + 1, y + h - 1, color);
		g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}

	static String clip(Font font, String text, int maxWidth) {
		if (maxWidth <= 0) {
			return "";
		}
		if (font.width(text) <= maxWidth) {
			return text;
		}
		String s = text;
		while (!s.isEmpty() && font.width(s + "...") > maxWidth) {
			s = s.substring(0, s.length() - 1);
		}
		return s + "...";
	}

	static int argb(int rgb) {
		return 0xFF000000 | (rgb & 0xFFFFFF);
	}

	/** Base class for the simple widgets. */
	abstract static class Widget {
		int x;
		int y;
		int w;
		int h;

		Widget(int x, int y, int w, int h) {
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
		}

		boolean contains(int mx, int my) {
			return inside(mx, my, x, y, w, h);
		}

		abstract void render(GuiGraphicsExtractor g, Font font, int mx, int my);

		/** @return true when the click was handled. */
		boolean click(int mx, int my) {
			return false;
		}

		void drag(int mx, int my) {
		}

		void release() {
		}
	}

	/** Label on the left, pill switch on the right. */
	static final class Toggle extends Widget {
		private final String label;
		private final BooleanSupplier getter;
		private final java.util.function.Consumer<Boolean> setter;

		Toggle(int x, int y, int w, int h, String label, BooleanSupplier getter, java.util.function.Consumer<Boolean> setter) {
			super(x, y, w, h);
			this.label = label;
			this.getter = getter;
			this.setter = setter;
		}

		@Override
		void render(GuiGraphicsExtractor g, Font font, int mx, int my) {
			boolean on = getter.getAsBoolean();
			rect(g, x, y, w, h, contains(mx, my) ? CARD_HOVER : CARD);
			g.text(font, label, x + 6, y + (h - 8) / 2, TEXT);
			int pw = 24;
			int ph = 10;
			int px = x + w - pw - 6;
			int py = y + (h - ph) / 2;
			rect(g, px, py, pw, ph, on ? ON : OFF);
			int knob = ph - 2;
			rect(g, on ? px + pw - knob - 1 : px + 1, py + 1, knob, knob, 0xFFFFFFFF);
		}

		@Override
		boolean click(int mx, int my) {
			if (!contains(mx, my)) {
				return false;
			}
			setter.accept(!getter.getAsBoolean());
			return true;
		}
	}

	/** Horizontal slider with a label and a value read-out. */
	static final class Slider extends Widget {
		private final String label;
		private final double min;
		private final double max;
		private final double step;
		private final DoubleSupplier getter;
		private final DoubleConsumer setter;
		private final java.util.function.DoubleFunction<String> format;
		private final int fillColor;
		private final boolean compact;
		private boolean dragging;

		Slider(int x, int y, int w, int h, String label, double min, double max, double step,
				DoubleSupplier getter, DoubleConsumer setter, java.util.function.DoubleFunction<String> format,
				int fillColor, boolean compact) {
			super(x, y, w, h);
			this.label = label;
			this.min = min;
			this.max = max;
			this.step = step;
			this.getter = getter;
			this.setter = setter;
			this.format = format;
			this.fillColor = fillColor;
			this.compact = compact;
		}

		private int trackX() {
			return compact ? x + 16 : x + 6;
		}

		private int trackWidth() {
			return compact ? w - 16 - 30 - 4 : w - 12;
		}

		private int trackY() {
			return compact ? y + (h - 6) / 2 : y + h - 8;
		}

		@Override
		void render(GuiGraphicsExtractor g, Font font, int mx, int my) {
			rect(g, x, y, w, h, (contains(mx, my) || dragging) ? CARD_HOVER : CARD);
			double value = Math.max(min, Math.min(max, getter.getAsDouble()));
			double t = (value - min) / (max - min);
			int tx = trackX();
			int tw = trackWidth();
			int ty = trackY();

			if (compact) {
				g.text(font, label, x + 5, y + (h - 8) / 2, TEXT);
				g.text(font, format.apply(value), x + w - 28, y + (h - 8) / 2, MUTED);
			} else {
				g.text(font, label, x + 6, y + 3, TEXT);
				String v = format.apply(value);
				g.text(font, v, x + w - 6 - font.width(v), y + 3, MUTED);
			}
			rect(g, tx, ty, tw, 4, 0xFF0B0D12);
			rect(g, tx, ty, Math.max(1, (int) Math.round(tw * t)), 4, fillColor);
			int kx = tx + (int) Math.round(tw * t) - 2;
			rect(g, kx, ty - 2, 4, 8, 0xFFFFFFFF);
		}

		@Override
		boolean click(int mx, int my) {
			if (!contains(mx, my)) {
				return false;
			}
			dragging = true;
			apply(mx);
			return true;
		}

		@Override
		void drag(int mx, int my) {
			if (dragging) {
				apply(mx);
			}
		}

		@Override
		void release() {
			dragging = false;
		}

		private void apply(int mx) {
			double t = (mx - trackX()) / (double) trackWidth();
			t = Math.max(0.0, Math.min(1.0, t));
			double v = min + t * (max - min);
			if (step > 0) {
				v = Math.round(v / step) * step;
			}
			v = Math.max(min, Math.min(max, v));
			setter.accept(v);
		}
	}

	/** Plain button. */
	static final class Button extends Widget {
		private final Supplier<String> label;
		private final Runnable action;
		private final Supplier<Integer> accent;

		Button(int x, int y, int w, int h, Supplier<String> label, Supplier<Integer> accent, Runnable action) {
			super(x, y, w, h);
			this.label = label;
			this.accent = accent;
			this.action = action;
		}

		@Override
		void render(GuiGraphicsExtractor g, Font font, int mx, int my) {
			int color = accent.get();
			rect(g, x, y, w, h, contains(mx, my) ? CARD_HOVER : CARD);
			border(g, x, y, w, h, color);
			String text = clip(font, label.get(), w - 6);
			g.text(font, text, x + (w - font.width(text)) / 2, y + (h - 8) / 2, TEXT);
		}

		@Override
		boolean click(int mx, int my) {
			if (!contains(mx, my)) {
				return false;
			}
			action.run();
			return true;
		}
	}
}
