package dev.fx.blockesp.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import dev.fx.blockesp.BlockCatalog;
import dev.fx.blockesp.FxBlockEspClient;
import dev.fx.blockesp.config.EspConfig;

/**
 * The Block ESP GUI: searchable block list with checkboxes on the left, settings and the color editor on
 * the right. Opened with the O key; O (while the search box is not focused) or ESC closes it again.
 */
public final class EspScreen extends Screen {
	private static final int ROW_H = 18;
	private static final int HEADER_H = 26;
	private static final int PAD = 8;

	private final EspConfig cfg = EspConfig.get();
	private final List<BlockCatalog.Entry> catalog = BlockCatalog.all();
	private final List<BlockCatalog.Entry> view = new ArrayList<>();
	private final List<Ui.Widget> widgets = new ArrayList<>();

	private String filter = "";
	private boolean selectedOnly;
	private double scroll;
	private String editId;
	private long resetArmedUntil;

	private EditBox searchBox;
	private Ui.Widget activeWidget;
	private boolean draggingScrollbar;

	// geometry, recomputed in init()
	private int px;
	private int py;
	private int pw;
	private int ph;
	private int listX;
	private int listY;
	private int listW;
	private int listH;
	private int filterRowY;
	private int lx;
	private int rx;
	private int rw;
	private int colorHeaderY;

	public EspScreen() {
		super(Component.literal("FX Block ESP"));
		this.editId = cfg.selected.stream().findFirst().orElse("minecraft:diamond_ore");
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	// ------------------------------------------------------------------ layout

	@Override
	protected void init() {
		widgets.clear();
		activeWidget = null;
		draggingScrollbar = false;

		pw = Math.min(this.width - 12, 640);
		ph = Math.min(this.height - 12, 360);
		px = (this.width - pw) / 2;
		py = (this.height - ph) / 2;

		int bodyY = py + HEADER_H + 4;
		int bodyH = ph - HEADER_H - 4 - PAD;
		int leftW = (pw - PAD * 3) * 58 / 100;
		lx = px + PAD;
		rx = lx + leftW + PAD;
		rw = px + pw - PAD - rx;

		// --- header: reset button
		widgets.add(new Ui.Button(px + pw - 100, py + 5, 92, 17,
				() -> System.currentTimeMillis() < resetArmedUntil ? "Click to confirm" : "Reset Settings",
				() -> Ui.DANGER, this::onResetPressed));

		// --- left: search box + filter row + list
		searchBox = new EditBox(this.font, lx + 1, bodyY + 1, leftW - 2, 18, Component.literal("Search"));
		searchBox.setMaxLength(48);
		searchBox.setHint(Component.literal("Search blocks..."));
		searchBox.setValue(filter);
		searchBox.setResponder(text -> {
			filter = text.toLowerCase(Locale.ROOT).trim();
			scroll = 0;
			rebuildView();
		});

		filterRowY = bodyY + 23;
		widgets.add(new Ui.Button(lx + leftW - 36, filterRowY, 36, 15, () -> "Clear", () -> Ui.STROKE, () -> {
			cfg.clearSelection();
			rebuildView();
		}));
		widgets.add(new Ui.Button(lx + leftW - 36 - 4 - 62, filterRowY, 62, 15, () -> "Selected",
				() -> selectedOnly ? Ui.ACCENT : Ui.STROKE, () -> {
					selectedOnly = !selectedOnly;
					scroll = 0;
					rebuildView();
				}));

		listX = lx;
		listY = bodyY + 41;
		listW = leftW;
		listH = bodyH - 41;

		// --- right: settings
		int y = bodyY;
		widgets.add(new Ui.Toggle(rx, y, rw, 17, "ESP Enabled", () -> cfg.enabled, v -> {
			cfg.enabled = v;
			cfg.touch();
		}));
		y += 19;
		widgets.add(new Ui.Toggle(rx, y, rw, 17, "ESP Outline", () -> cfg.outline, v -> {
			cfg.outline = v;
			cfg.touch();
		}));
		y += 19;
		widgets.add(new Ui.Toggle(rx, y, rw, 17, "ESP Fill", () -> cfg.fill, v -> {
			cfg.fill = v;
			cfg.touch();
		}));
		y += 19;

		widgets.add(new Ui.Slider(rx, y, rw, 22, "ESP Distance",
				EspConfig.MIN_DISTANCE, EspConfig.MAX_DISTANCE, 8,
				() -> cfg.distance, v -> {
					cfg.distance = (int) Math.round(v);
					cfg.touch();
				}, v -> (int) v + " blocks", Ui.ACCENT, false));
		y += 24;
		widgets.add(new Ui.Slider(rx, y, rw, 22, "Outline Thickness",
				EspConfig.MIN_THICKNESS, EspConfig.MAX_THICKNESS, 0.5,
				() -> cfg.thickness, v -> {
					cfg.thickness = (float) v;
					cfg.touch();
				}, v -> String.format(Locale.ROOT, "%.1f", v), Ui.ACCENT, false));
		y += 24;
		widgets.add(new Ui.Slider(rx, y, rw, 22, "Fill Opacity",
				EspConfig.MIN_FILL_OPACITY, EspConfig.MAX_FILL_OPACITY, 5,
				() -> cfg.fillOpacity, v -> {
					cfg.fillOpacity = (int) Math.round(v);
					cfg.touch();
				}, v -> (int) v + "%", Ui.ACCENT, false));
		y += 28;

		// --- right: color editor for the highlighted block
		colorHeaderY = y;
		widgets.add(new Ui.Button(rx + rw - 72, y - 1, 72, 15, () -> "Apply to all", () -> Ui.STROKE,
				this::applyColorToSelected));
		y += 18;
		widgets.add(channelSlider("R", 16, y, 0xFFE5484D));
		y += 16;
		widgets.add(channelSlider("G", 8, y, 0xFF27C97A));
		y += 16;
		widgets.add(channelSlider("B", 0, y, 0xFF3B82F6));

		rebuildView();
	}

	private Ui.Slider channelSlider(String label, int shift, int y, int color) {
		return new Ui.Slider(rx, y, rw, 14, label, 0, 255, 1,
				() -> (cfg.getColor(editId) >> shift) & 0xFF,
				v -> {
					int current = cfg.getColor(editId);
					int updated = (current & ~(0xFF << shift)) | (((int) Math.round(v) & 0xFF) << shift);
					cfg.setColor(editId, updated);
				},
				v -> Integer.toString((int) v), color, true);
	}

	private void applyColorToSelected() {
		int rgb = cfg.getColor(editId);
		for (String id : new ArrayList<>(cfg.selected)) {
			cfg.setColor(id, rgb);
		}
	}

	private void onResetPressed() {
		long now = System.currentTimeMillis();
		if (now < resetArmedUntil) {
			resetArmedUntil = 0;
			cfg.resetToDefaults();
			editId = cfg.selected.stream().findFirst().orElse("minecraft:diamond_ore");
			rebuildView();
		} else {
			resetArmedUntil = now + 3000L;
		}
	}

	// ------------------------------------------------------------------ list model

	private void rebuildView() {
		view.clear();
		String[] tokens = filter.isEmpty() ? new String[0] : filter.split("\\s+");
		for (BlockCatalog.Entry e : catalog) {
			if (selectedOnly && !cfg.isSelected(e.id())) {
				continue;
			}
			boolean ok = true;
			for (String token : tokens) {
				if (!e.searchKey().contains(token)) {
					ok = false;
					break;
				}
			}
			if (ok) {
				view.add(e);
			}
		}
		clampScroll();
	}

	private int maxScroll() {
		return Math.max(0, view.size() * ROW_H - listH);
	}

	private void clampScroll() {
		scroll = Math.max(0, Math.min(maxScroll(), scroll));
	}

	private int thumbHeight() {
		int content = Math.max(1, view.size() * ROW_H);
		return Math.max(14, listH * listH / content);
	}

	// ------------------------------------------------------------------ rendering

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		super.extractRenderState(g, mouseX, mouseY, delta);
		g.fill(0, 0, this.width, this.height, 0x88000000);

		// panel + header
		Ui.rect(g, px, py, pw, ph, Ui.PANEL);
		Ui.border(g, px, py, pw, ph, Ui.STROKE);
		Ui.rect(g, px, py, pw, 2, Ui.ACCENT);
		String title = "FX BLOCK ESP";
		g.text(this.font, title, px + 10, py + 10, Ui.ACCENT);
		g.text(this.font, "O / ESC to close", px + 18 + this.font.width(title), py + 10, Ui.MUTED);
		String status = cfg.enabled ? "ESP: ON" : "ESP: OFF";
		g.text(this.font, status, px + pw - 108 - this.font.width(status), py + 10, cfg.enabled ? Ui.ON : Ui.OFF);

		// left: selected counter, search, list
		g.text(this.font, cfg.selected.size() + " selected", lx + 2, filterRowY + 4, Ui.MUTED);
		renderList(g, mouseX, mouseY);

		// right: color header
		int rgb = cfg.getColor(editId);
		Ui.rect(g, rx, colorHeaderY, 12, 12, Ui.argb(rgb));
		Ui.border(g, rx, colorHeaderY, 12, 12, 0xFFFFFFFF);
		g.text(this.font, Ui.clip(this.font, BlockCatalog.displayName(editId), rw - 16 - 76),
				rx + 17, colorHeaderY + 2, Ui.TEXT);

		for (Ui.Widget widget : widgets) {
			widget.render(g, this.font, mouseX, mouseY);
		}
		searchBox.extractRenderState(g, mouseX, mouseY, delta);
	}

	private void renderList(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		Ui.rect(g, listX, listY, listW, listH, Ui.CARD);
		Ui.border(g, listX, listY, listW, listH, Ui.STROKE);

		if (view.isEmpty()) {
			String msg = selectedOnly ? "No blocks selected" : "No blocks found";
			g.text(this.font, msg, listX + (listW - this.font.width(msg)) / 2, listY + listH / 2 - 4, Ui.MUTED);
			return;
		}

		boolean showId = listW >= 300;
		int idMax = listW * 40 / 100;
		boolean mouseInList = Ui.inside(mouseX, mouseY, listX, listY, listW - 7, listH);
		int scrollPx = (int) scroll;

		g.enableScissor(listX + 1, listY + 1, listX + listW - 1, listY + listH - 1);
		int first = Math.max(0, scrollPx / ROW_H);
		for (int i = first; i < view.size(); i++) {
			int ry = listY + i * ROW_H - scrollPx;
			if (ry >= listY + listH) {
				break;
			}
			BlockCatalog.Entry e = view.get(i);
			boolean selected = cfg.isSelected(e.id());
			boolean editing = e.id().equals(editId);
			boolean hovered = mouseInList && mouseY >= ry && mouseY < ry + ROW_H;

			if (hovered) {
				Ui.rect(g, listX + 1, ry, listW - 8, ROW_H, Ui.CARD_HOVER);
			}
			if (editing) {
				Ui.rect(g, listX + 1, ry, 2, ROW_H, Ui.ACCENT);
			}

			// checkbox
			int cx = listX + 7;
			int cy = ry + 3;
			Ui.border(g, cx, cy, 12, 12, selected ? Ui.ACCENT : Ui.MUTED);
			if (selected) {
				Ui.rect(g, cx + 3, cy + 3, 6, 6, Ui.ACCENT);
			}

			// color swatch (click to edit this block's color)
			int sx = listX + 25;
			Ui.rect(g, sx, ry + 4, 10, 10, Ui.argb(cfg.getColor(e.id())));
			Ui.border(g, sx, ry + 4, 10, 10, editing ? 0xFFFFFFFF : Ui.STROKE);

			int nameX = listX + 41;
			int idW = 0;
			String idText = "";
			if (showId) {
				String id = e.id();
				idText = id.substring(id.indexOf(':') + 1);
				idText = Ui.clip(this.font, idText, idMax);
				idW = this.font.width(idText);
			}
			int nameW = listW - 41 - 12 - (showId ? idW + 8 : 0);
			g.text(this.font, Ui.clip(this.font, e.name(), nameW), nameX, ry + 5, selected ? Ui.TEXT : 0xFFB4BACB);
			if (showId) {
				g.text(this.font, idText, listX + listW - 10 - idW, ry + 5, Ui.MUTED);
			}
		}
		g.disableScissor();

		// scrollbar
		int max = maxScroll();
		if (max > 0) {
			int trackX = listX + listW - 6;
			int thumbH = thumbHeight();
			int thumbY = listY + 1 + (int) ((listH - 2 - thumbH) * (scroll / max));
			Ui.rect(g, trackX, listY + 1, 4, listH - 2, 0xFF0B0D12);
			Ui.rect(g, trackX, thumbY, 4, thumbH, draggingScrollbar ? Ui.ACCENT : Ui.OFF);
		}
	}

	// ------------------------------------------------------------------ input

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		int mx = (int) event.x();
		int my = (int) event.y();
		if (event.button() != 0) {
			return super.mouseClicked(event, doubleClick);
		}

		boolean inSearch = Ui.inside(mx, my, searchBox.getX(), searchBox.getY(), searchBox.getWidth(), searchBox.getHeight());
		searchBox.setFocused(inSearch);
		if (inSearch) {
			searchBox.mouseClicked(event, doubleClick);
			return true;
		}

		for (Ui.Widget widget : widgets) {
			if (widget.click(mx, my)) {
				activeWidget = widget;
				return true;
			}
		}

		if (Ui.inside(mx, my, listX, listY, listW, listH)) {
			if (maxScroll() > 0 && mx >= listX + listW - 8) {
				draggingScrollbar = true;
				dragScrollbarTo(my);
				return true;
			}
			int index = (int) ((my - listY + scroll) / ROW_H);
			if (index >= 0 && index < view.size()) {
				BlockCatalog.Entry e = view.get(index);
				if (mx >= listX + 23 && mx < listX + 37) {
					editId = e.id(); // swatch: edit this block's color
				} else {
					boolean nowSelected = !cfg.isSelected(e.id());
					cfg.setSelected(e.id(), nowSelected);
					if (nowSelected) {
						editId = e.id();
					}
					if (selectedOnly) {
						rebuildView();
					}
				}
			}
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	private void dragScrollbarTo(int my) {
		int thumbH = thumbHeight();
		double t = (my - listY - thumbH / 2.0) / Math.max(1.0, listH - thumbH);
		scroll = Math.max(0.0, Math.min(1.0, t)) * maxScroll();
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		int mx = (int) event.x();
		int my = (int) event.y();
		if (activeWidget != null) {
			activeWidget.drag(mx, my);
			return true;
		}
		if (draggingScrollbar) {
			dragScrollbarTo(my);
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (activeWidget != null) {
			activeWidget.release();
			activeWidget = null;
		}
		draggingScrollbar = false;
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (Ui.inside((int) mouseX, (int) mouseY, listX, listY, listW, listH)) {
			scroll -= scrollY * ROW_H * 2;
			clampScroll();
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == InputConstants.KEY_ESCAPE) {
			onClose();
			return true;
		}
		if (searchBox.isFocused()) {
			// While typing a search, O is just a letter.
			searchBox.keyPressed(event);
			return true;
		}
		if (FxBlockEspClient.OPEN_KEY.matches(event)) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (searchBox.isFocused() && searchBox.charTyped(event)) {
			return true;
		}
		return super.charTyped(event);
	}

	@Override
	public void onClose() {
		cfg.saveNow();
		super.onClose();
	}
}
