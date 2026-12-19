package view.tool;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;

import score.Chord;
import score.Clef;
import score.Cursor;
import score.Measure;
import score.MeasureDataCache;
import score.Model;
import score.Note;
import score.Rest;
import score.Selectable;
import score.Voice;
import score.VoiceItem;
import view.ScoreCanvas;

/**
 * Allows the user to drag notes or rests forward or backward in time, within a
 * measure or into another one. If the grabbed item is selected, the whole
 * selection moves together. The other items shift to fill the gap.
 */
public class MoveTool implements Tool {
	private final Composite composite;
	private final Model model;
	private final ScoreCanvas scoreCanvas;
	private final Runnable beforeChange;

	private final List<VoiceItem> draggedItems = new ArrayList<>();
	private Voice draggedVoice;
	private Measure draggedMeasure;

	private int dragX;
	private int dragY;
	private boolean dragging;

	public MoveTool(Composite composite, Model model, ScoreCanvas scoreCanvas, Runnable beforeChange) {
		this.composite = composite;
		this.model = model;
		this.scoreCanvas = scoreCanvas;
		this.beforeChange = beforeChange;
	}

	@Override
	public void mouseDown(int button, int stateMask, float x, float y) {
		if(button != 1) {
			return;
		}

		Selectable item = scoreCanvas.getItemAt((int) x, (int) y);
		MeasureDataCache measureDataCache = new MeasureDataCache(model.getMeasures());

		VoiceItem grabbedItem;
		if(item instanceof Note) {
			grabbedItem = measureDataCache.getChord((Note) item);
		} else if(item instanceof Rest) {
			grabbedItem = (Rest) item;
		} else {
			draggedItems.clear();
			return;
		}

		draggedVoice = measureDataCache.getVoice(grabbedItem);
		draggedMeasure = measureDataCache.getMeasure(grabbedItem);

		// Move the whole selection when the grabbed item is part of it.
		draggedItems.clear();
		if(model.getSelectedItems().contains(item)) {
			draggedItems.addAll(getSelectedMovableItems());
		}
		if(!draggedItems.contains(grabbedItem)) {
			draggedItems.clear();
			draggedItems.add(grabbedItem);
		}

		dragX = (int) x;
		dragY = (int) y;
		dragging = true;
	}

	@Override
	public void mouseMove(float x, float y) {
		if(dragging) {
			dragX = (int) x;
			dragY = (int) y;
			composite.redraw();
		}
	}

	@Override
	public void mouseUp(int button, int stateMask, float x, float y) {
		if(button != 1 || !dragging) {
			return;
		}

		dragging = false;

		Measure targetMeasure = getTargetMeasure((int) x, (int) y);
		Voice targetVoice = getTargetVoice(targetMeasure, (int) y);
		List<VoiceItem> ordered = getOrderedItems(targetVoice);

		int to = getTargetPosition((int) x, ordered, draggedItems);

		if(hasChanged(targetVoice, ordered, to)) {
			beforeChange.run();
			model.moveItems(new ArrayList<>(draggedItems), targetMeasure, targetVoice, to);

			// The moved items are reselected in their new voice, so make it
			// the current voice (selection is limited to the current voice).
			int targetVoiceIndex = targetMeasure.getVoices().indexOf(targetVoice);
			if(targetVoiceIndex >= 0) {
				model.setCurrentVoiceNumber(targetVoiceIndex + 1);
			}
			model.selectItems(getDraggedSelectables(), false, false);
		}

		draggedItems.clear();
		draggedVoice = null;
		draggedMeasure = null;
		composite.redraw();
	}

	@Override
	public void paint(GC gc) {
		if(!dragging || draggedItems.isEmpty()) {
			return;
		}

		Measure targetMeasure = getTargetMeasure(dragX, dragY);
		Voice targetVoice = getTargetVoice(targetMeasure, dragY);
		List<VoiceItem> ordered = getOrderedItems(targetVoice);

		if(ordered.isEmpty()) {
			return;
		}

		int target = getTargetPosition(dragX, ordered, draggedItems);

		int x;
		if(target <= 0) {
			x = scoreCanvas.getItemBounds().get(ordered.get(0)).x;
		} else if(target >= ordered.size()) {
			Rectangle rectangle = scoreCanvas.getItemBounds().get(ordered.get(ordered.size() - 1));
			x = rectangle.x + rectangle.width;
		} else {
			x = scoreCanvas.getItemBounds().get(ordered.get(target)).x;
		}

		gc.setForeground(Display.getCurrent().getSystemColor(SWT.COLOR_DARK_GREEN));
		gc.setLineWidth(2);
		gc.drawLine(x, dragY - 70, x, dragY + 70);
		gc.setForeground(Display.getCurrent().getSystemColor(SWT.COLOR_BLACK));
	}

	/**
	 * Returns all selected chords and rests in score order.
	 */
	private List<VoiceItem> getSelectedMovableItems() {
		Set<Selectable> selected = model.getSelectedItems();
		List<VoiceItem> items = new ArrayList<>();

		for(Measure measure:model.getMeasures()) {
			for(Voice voice:measure.getVoices()) {
				for(VoiceItem item:voice.getItems()) {
					if(item instanceof Chord) {
						for(Note note:item.getNotes()) {
							if(selected.contains(note)) {
								items.add(item);
								break;
							}
						}
					} else if(item instanceof Rest && selected.contains(item)) {
						items.add(item);
					}
				}
			}
		}

		return items;
	}

	/**
	 * Returns the selectable items for the dragged items, to restore the selection.
	 */
	private List<Selectable> getDraggedSelectables() {
		List<Selectable> selectables = new ArrayList<>();
		for(VoiceItem item:draggedItems) {
			if(item instanceof Rest) {
				selectables.add((Rest) item);
			} else {
				selectables.addAll(item.getNotes());
			}
		}
		return selectables;
	}

	/**
	 * Returns whether moving the dragged items to the given position would change the score.
	 */
	private boolean hasChanged(Voice targetVoice, List<VoiceItem> ordered, int to) {
		MeasureDataCache measureDataCache = new MeasureDataCache(model.getMeasures());
		for(VoiceItem item:draggedItems) {
			if(measureDataCache.getVoice(item) != targetVoice) {
				return true;
			}
		}

		List<VoiceItem> after = new ArrayList<>(ordered);
		after.removeAll(draggedItems);
		after.addAll(Math.min(to, after.size()), draggedItems);

		return !after.equals(ordered);
	}

	/**
	 * Returns the measure under the given position, or the measure being dragged
	 * from when the position is not over a measure.
	 */
	private Measure getTargetMeasure(int x, int y) {
		for(Map.Entry<Measure, Rectangle> entry:scoreCanvas.getMeasureBounds().entrySet()) {
			if(entry.getValue().contains(x, y)) {
				return entry.getKey();
			}
		}
		return draggedMeasure;
	}

	/**
	 * Returns the voice of a measure for the staff at the given y position.
	 */
	private Voice getTargetVoice(Measure measure, int y) {
		Rectangle rectangle = scoreCanvas.getMeasureBounds().get(measure);

		Clef clef = (rectangle != null && y > rectangle.y + 8*8 + ScoreCanvas.STAFF_SPACING / 2) ? Clef.BASS : Clef.TREBLE;

		return model.getVoiceForClef(measure, clef);
	}

	/**
	 * Returns the items of a voice in order, excluding cursors and items that
	 * aren't laid out.
	 */
	private List<VoiceItem> getOrderedItems(Voice voice) {
		List<VoiceItem> ordered = new ArrayList<>();
		for(VoiceItem item:voice.getItems()) {
			if(item instanceof Cursor) {
				continue;
			}
			if(scoreCanvas.getItemBounds().containsKey(item)) {
				ordered.add(item);
			}
		}
		return ordered;
	}

	/**
	 * Returns the position among the ordered items that the dragged items would be
	 * moved to for the given x position. The dragged items are excluded when
	 * counting, as they are removed from the list before insertion.
	 */
	private int getTargetPosition(int x, List<VoiceItem> ordered, Collection<VoiceItem> movingItems) {
		if(ordered.isEmpty()) {
			return 0;
		}

		int to = 0;
		int movingInTarget = 0;
		for(VoiceItem item:ordered) {
			if(movingItems.contains(item)) {
				movingInTarget++;
				continue;
			}
			Rectangle rectangle = scoreCanvas.getItemBounds().get(item);
			if(rectangle != null && x > rectangle.x + rectangle.width / 2) {
				to++;
			}
		}

		return Math.max(0, Math.min(to, ordered.size() - movingInTarget));
	}
}
