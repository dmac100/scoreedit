package score;

/**
 * The barline at the end of a measure. It can be selected on the canvas, and deleting
 * it merges its measure with the following one.
 */
public class Barline implements Selectable {
	private final Measure measure;
	private boolean selected;

	public Barline(Measure measure) {
		this.measure = measure;
	}

	/**
	 * Returns the measure that this barline ends.
	 */
	public Measure getMeasure() {
		return measure;
	}

	public boolean isSelected() {
		return selected;
	}

	@Override
	public void setSelected(boolean selected) {
		this.selected = selected;
	}

	@Override
	public String toString() {
		return "[BARLINE]";
	}
}
