package score;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.swt.SWT;

import score.Duration.DurationType;
import score.Stem.StemDirection;
import view.ScoreCanvas;

/**
 * A beam connecting multiple chords together. Items that are beamed together share the same instance
 * of this class, and add their stems as they are being drawn. Then the beam is drawn using these stems.
 *
 * The beam slants to follow the contour of the notes, by a limited amount, and
 * each of its levels spans only the stems whose duration needs that many
 * beams: a sixteenth among eighths gets a short partial beam (a hook) instead
 * of a full second beam, and a thirty-second gets shorter hooks still.
 */
public class Beam {
	/** The most a beam may slant from its first stem to its last, in pixels. */
	private static final int MAX_SLANT = 32;

	private List<Stem> stems = new ArrayList<>();
	
	public void clearStems() {
		stems.clear();
	}
	
	public void addStem(Stem stem) {
		stems.add(stem);
	}
	
	public void draw(ScoreCanvas canvas) {
		if(stems.isEmpty()) {
			return;
		}

		int upDirections = 0;
		for(Stem stem:stems) {
			upDirections += (stem.getDirection() == StemDirection.UP) ? 1 : -1;
		}
		
		StemDirection direction = (upDirections > 0) ? StemDirection.UP : StemDirection.DOWN;
		boolean up = direction == StemDirection.UP;

		// Set horizontal start position of each stem.
		int[] stemStartX = new int[stems.size()];
		int[] naturalY = new int[stems.size()];
		for(int i = 0; i < stems.size(); i++) {
			Stem stem = stems.get(i);
			stemStartX[i] = getStemStartX(stem, direction);
			naturalY[i] = up ? Math.min(stem.getUpEndY(), stem.getUpStartY() - 30) : Math.max(stem.getDownEndY(), stem.getDownStartY() + 30);
		}

		// The beam slants between the first and last stems, and every stem is
		// drawn long enough to reach it.
		int[] beamY = calculateBeamY(stemStartX, naturalY, up);

		for(int i = 0; i < stems.size(); i++) {
			canvas.drawLine(3, SWT.CAP_ROUND, stemStartX[i], getStartY(stems.get(i), direction), stemStartX[i], beamY[i]);
		}

		// Set number of beams at each stem.
		int[] flags = new int[stems.size()];
		for(int i = 0; i < stems.size(); i++) {
			flags[i] = getFlagCount(stems.get(i).getDuration().getType());
		}

		// Draw each beam level. A level is drawn in full between two stems
		// that both need it, and as a short hook at a stem that needs it
		// alone: forwards, unless it is the last stem of the group.
		int d = up ? 1 : -1;
		for(int i = 0; i < stems.size(); i++) {
			for(int j = 1; j <= flags[i]; j++) {
				int y = beamY[i] + d * (j - 1) * 9;
				boolean sharedWithNext = i + 1 < stems.size() && j <= flags[i + 1];
				boolean sharedWithPrevious = i > 0 && j <= flags[i - 1];

				if(sharedWithNext) {
					int nextY = beamY[i + 1] + d * (j - 1) * 9;
					canvas.drawLine(6, SWT.CAP_SQUARE, stemStartX[i] + 1, y, stemStartX[i + 1] - 1, nextY);
				} else if(sharedWithPrevious) {
					// Already drawn as part of the previous full beam.
				} else if(i + 1 < stems.size()) {
					int nextY = beamY[i + 1] + d * (j - 1) * 9;
					canvas.drawLine(6, SWT.CAP_SQUARE, stemStartX[i] + 1, y, (stemStartX[i] + stemStartX[i + 1]) / 2, (y + nextY) / 2);
				} else if(i > 0) {
					int previousY = beamY[i - 1] + d * (j - 1) * 9;
					canvas.drawLine(6, SWT.CAP_SQUARE, (stemStartX[i - 1] + stemStartX[i]) / 2, (previousY + y) / 2, stemStartX[i] - 1, y);
				}
			}
		}
	}

	/**
	 * Returns the y position of the beam at each stem. The beam is a straight
	 * line slanting from the first stem towards the last, following half of
	 * their difference and at most MAX_SLANT pixels, then shifted as a whole
	 * so that it reaches beyond every stem's natural length: above them all
	 * for up-stem beams, below them all for down-stem beams.
	 */
	static int[] calculateBeamY(int[] stemX, int[] naturalY, boolean up) {
		int count = naturalY.length;
		int[] beamY = new int[count];
		if(count == 0) {
			return beamY;
		}
		if(count == 1) {
			beamY[0] = naturalY[0];
			return beamY;
		}

		int delta = naturalY[count - 1] - naturalY[0];
		int limitedDelta = Math.max(-MAX_SLANT, Math.min(MAX_SLANT, delta / 2));

		int span = stemX[count - 1] - stemX[0];
		for(int i = 0; i < count; i++) {
			double fraction = (span == 0) ? 0 : (double) (stemX[i] - stemX[0]) / span;
			beamY[i] = naturalY[0] + (int) Math.round(limitedDelta * fraction);
		}

		int shift = 0;
		for(int i = 0; i < count; i++) {
			shift = Math.max(shift, up ? beamY[i] - naturalY[i] : naturalY[i] - beamY[i]);
		}
		if(shift > 0) {
			for(int i = 0; i < count; i++) {
				beamY[i] += up ? -shift : shift;
			}
		}

		return beamY;
	}
	
	private int getStemStartX(Stem stem, StemDirection direction) {
		int offset = (stem.getDirection() != direction) ? -18 : 0;
		if(direction == StemDirection.UP) {
			offset = -offset;
		}
		return stem.getStartX() + offset;
	}

	private int getStartY(Stem stem, StemDirection direction) {
		return (direction == StemDirection.UP) ? stem.getUpStartY() : stem.getDownStartY();
	}

	private int getFlagCount(DurationType duration) {
		switch(duration) {
			case EIGHTH: return 1;
			case SIXTEENTH: return 2;
			case THIRTYSECOND: return 3;
			default: return 0;
		}
	}
}
