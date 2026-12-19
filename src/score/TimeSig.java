package score;

import static util.XmlUtil.addElement;

import org.jdom2.Element;

import view.FetaFont;
import view.ScoreCanvas;

/**
 * The time signature of a measure.
 */
public class TimeSig {
	private final int upperCount;
	private final int lowerCount;
	
	public TimeSig(int upperCount, int lowerCount) {
		this.upperCount = upperCount;
		this.lowerCount = lowerCount;
	}
	
	public TimeSig(Element parent) {
		upperCount = Integer.parseInt(parent.getChildText("upperCount"));
		lowerCount = Integer.parseInt(parent.getChildText("lowerCount"));
	}

	public int getUpperCount() {
		return upperCount;
	}
	
	public int getLowerCount() {
		return lowerCount;
	}

	/**
	 * Returns the length of this time signature in duration counts.
	 */
	public int getDurationCount() {
		return Duration.WHOLEDURATIONCOUNT / lowerCount * upperCount;
	}

	/**
	 * Returns the length of a beat in duration counts, for beaming. In simple
	 * meters this is one beat unit; in compound meters (6/8, 9/8, 12/8 and
	 * the like) it is a dotted beat the length of three beat units, so eighth
	 * notes beam in groups that show the meter.
	 */
	public int getBeamDurationCount() {
		int beatDuration = Duration.WHOLEDURATIONCOUNT / lowerCount;
		boolean compound = (upperCount == 3 && lowerCount == 8) || (upperCount > 3 && upperCount % 3 == 0);

		return compound ? beatDuration * 3 : beatDuration;
	}

	public boolean isCommonTime() {
		return (upperCount == 4 && lowerCount == 4);
	}

	public boolean isCutCommonTime() {
		return (upperCount == 2 && lowerCount == 4);
	}
	
	public boolean equals(Object other) {
		return (other instanceof TimeSig) && equals((TimeSig) other);
	}
	
	private boolean equals(TimeSig other) {
		return (upperCount == other.upperCount) && (lowerCount == other.lowerCount);
	}
	
	public void draw(ScoreCanvas canvas, int startX, int startY, Measure previousMeasure) {
		for(Clef clef:Clef.values()) {
			if(previousMeasure == null || !previousMeasure.getTimeSig().equals(this)) {
				if(isCommonTime()) {
					canvas.drawText(FetaFont.COMMON, startX, startY - 20 + clef.getOffset(), false);
				} else if(isCutCommonTime()) {
					canvas.drawText(FetaFont.CUTCOMMON, startX, startY - 20 + clef.getOffset(), false);
				} else {
					canvas.drawText(FetaFont.getTimeSigText(upperCount), startX, startY - 33 + clef.getOffset(), false);
					canvas.drawText(FetaFont.getTimeSigText(lowerCount), startX, startY + clef.getOffset(), false);
				}
			}
		}
	}
	
	public int getWidth(Measure previousMeasureOnLine, Measure previousMeasure) {
		if(previousMeasure == null || !previousMeasure.getTimeSig().equals(this)) {
			return 40;
		} else {
			return 0;
		}
	}

	public void save(Element parent) {
		addElement(parent, "upperCount", upperCount);
		addElement(parent, "lowerCount", lowerCount);
	}
}