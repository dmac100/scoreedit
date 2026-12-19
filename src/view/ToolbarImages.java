package view;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Display;

import score.Duration;
import score.Duration.DurationType;
import score.Stem.StemDirection;

/**
 * Creates and caches the images used in the toolbar.
 */
public class ToolbarImages {
	private static final int IMAGE_WIDTH = 25;
	private static final int IMAGE_HEIGHT = 30;
	
	private static final Map<DurationType, Image> durationTypeImages = new HashMap<>();
	private static final Map<Integer, Image> voiceImages = new HashMap<>();
	
	private static Image beginningImage;
	private static Image playImage;
	private static Image pauseImage;
	
	public static Image createImage(DurationType durationType) {
		return durationTypeImages.computeIfAbsent(durationType, key -> {
			return createImage(gc -> {
				gc.drawText(FetaFont.getNoteHead(new Duration(durationType)), 5, 1, true);
				gc.drawText(FetaFont.getFlags(new Duration(durationType), StemDirection.UP), 14, -25, true);
				
				if(durationType != DurationType.WHOLE) {
					gc.setLineWidth(2);
					gc.setLineCap(SWT.CAP_ROUND);
					gc.drawLine(15, 0, 15, 25);
				}			
			});			
		});
	}

	public static Image getDotImage() {
		return createImage(gc -> {
			gc.drawText(FetaFont.DOT, 10, -5, true);	
		});
	}
	
	public static Image getRestImage() {
		return createImage(gc -> {
			gc.drawText(FetaFont.QUARTERREST, 10, -8, true);	
		});
	}
	
	public static Image getInsertImage() {
		return createImage(gc -> {
			Point extent = gc.stringExtent("N");
			gc.drawText("N", (IMAGE_WIDTH - extent.x) / 2, (IMAGE_HEIGHT - extent.y) / 2, true);
		});
	}

	/**
	 * Returns an image of a voice number, drawn in black like the other toolbar
	 * images. Text toolbar items render light on some themes and make the
	 * toolbar taller than the image items around them.
	 */
	public static Image getVoiceImage(int voiceNumber) {
		return voiceImages.computeIfAbsent(voiceNumber, key -> {
			return createImage(gc -> {
				String text = Integer.toString(key);
				gc.setForeground(Display.getCurrent().getSystemColor(SWT.COLOR_BLACK));
				Point extent = gc.stringExtent(text);
				gc.drawText(text, (IMAGE_WIDTH - extent.x) / 2, (IMAGE_HEIGHT - extent.y) / 2, true);
			});
		});
	}

	public static Image getBeginningImage() {
		if(beginningImage == null) {
			beginningImage = createImage(gc -> {
				gc.setBackground(Display.getCurrent().getSystemColor(SWT.COLOR_BLACK));
				gc.fillRectangle(5, 8, 3, 14);
				gc.fillPolygon(new int[] { 20, 8, 20, 22, 10, 15 });
			});
		}
		return beginningImage;
	}

	public static Image getPlayImage() {
		if(playImage == null) {
			playImage = createImage(gc -> {
				gc.setBackground(Display.getCurrent().getSystemColor(SWT.COLOR_BLACK));
				gc.fillPolygon(new int[] { 9, 7, 9, 23, 21, 15 });
			});
		}
		return playImage;
	}

	public static Image getPauseImage() {
		if(pauseImage == null) {
			pauseImage = createImage(gc -> {
				gc.setBackground(Display.getCurrent().getSystemColor(SWT.COLOR_BLACK));
				gc.fillRectangle(8, 8, 4, 14);
				gc.fillRectangle(15, 8, 4, 14);
			});
		}
		return pauseImage;
	}

	public static Image getMoveImage() {
		return createImage(gc -> {
			int y = IMAGE_HEIGHT / 2;
			gc.setLineWidth(2);
			gc.setLineCap(SWT.CAP_ROUND);
			gc.drawLine(4, y, 20, y);
			gc.drawLine(20, y, 16, y - 4);
			gc.drawLine(20, y, 16, y + 4);
			gc.drawLine(4, y, 8, y - 4);
			gc.drawLine(4, y, 8, y + 4);
		});
	}

	/**
	 * Creates a transparent image using a GC by calling the given callback.
	 */
	private static Image createImage(Consumer<GC> callback) {
		ImageData imageData = new ImageData(IMAGE_WIDTH, IMAGE_HEIGHT, 24, new PaletteData(0xff0000, 0x00ff00, 0x0000ff));
		imageData.setAlpha(0, 0, 0);
		Arrays.fill(imageData.alphaData, (byte) 0);
		
		Image image = new Image(null, imageData);
		
		GC gc = new GC(image);
		Font mscore = new Font(Display.getCurrent(), "MScore", 23, SWT.NORMAL);
		gc.setFont(mscore);
		
		gc.setAntialias(SWT.ON);
		gc.setBackground(Display.getCurrent().getSystemColor(SWT.COLOR_BLACK));
		
		callback.accept(gc);
		
		gc.dispose();
		
		mscore.dispose();
		
		return image;
	}
}