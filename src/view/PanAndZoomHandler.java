package view;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.MouseEvent;
import org.eclipse.swt.events.MouseListener;
import org.eclipse.swt.events.MouseMoveListener;
import org.eclipse.swt.events.MouseWheelListener;
import org.eclipse.swt.graphics.Transform;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;

/**
 * Stores a transformation that is updated by dragging or using the mouse wheel to
 * allow panning and zooming of the canvas.
 */
public class PanAndZoomHandler {
	/** The margin, in score units, between the page edge and the initial view offset. */
	public static final float PAGE_MARGIN = 100;

	private Control control;
	
	private float scale = 0.5f;
	private float tx = PAGE_MARGIN;
	private float ty = PAGE_MARGIN;

	private float contentWidth;
	private float contentHeight;
	private int viewportWidth;
	private int viewportHeight;

	private Runnable viewChangedListener;
	
	public PanAndZoomHandler(Control control) {
		this.control = control;
	
		// Update scaling when the mouse wheel is moved.
		control.addMouseWheelListener(new MouseWheelListener() {
			public void mouseScrolled(MouseEvent event) {
				if((event.stateMask & SWT.CTRL) > 0) {
					int x = event.x;
					int y = event.y;
					
					float newScale = (float) (scale * Math.pow(1.1f, event.count));
		
					tx = (scale * tx - x) / scale + x / newScale;
					ty = (scale * ty - y) / scale + y / newScale;
					
					scale = newScale;
					clampPan();
				}
				// Without Ctrl, plain wheel scrolling is left to the native
				// scrollbar, whose selection listener pans by the same amount
				// the scrollbar moved. Adjusting here as well would apply the
				// wheel delta twice, by an amount that depends on event order.

				control.redraw();
				notifyViewChanged();
			}
		});
		
		// Update panning when the mouse is dragged.
		class Handler implements MouseListener, MouseMoveListener {
			private boolean mouseDown = false;
			private int mouseDownX;
			private int mouseDownY;
			private int prevX;
			private int prevY;
			
			public void mouseMove(MouseEvent event) {
				if(mouseDown) {
					tx += (event.x - prevX) / scale;
					ty += (event.y - prevY) / scale;
					clampPan();

					prevX = event.x;
					prevY = event.y;
					
					control.redraw();
					notifyViewChanged();
				}
			}

			public void mouseDoubleClick(MouseEvent event) {
			}

			public void mouseDown(MouseEvent event) {
				if(event.button == 2) {
					mouseDown = true;
					prevX = event.x;
					prevY = event.y;
					mouseDownX = event.x;
					mouseDownY = event.y;
				}
			}

			public void mouseUp(MouseEvent event) {
				if(event.button == 2) {
					mouseDown = false;
				}
			}
		}
		
		Handler handler = new Handler();
		control.addMouseListener(handler);
		control.addMouseMoveListener(handler);
	}
	
	public Transform getTransform() {
		Transform transform = new Transform(Display.getDefault());
		transform.scale(scale, scale);
		transform.translate(tx, ty);
		return transform;
	}

	public float getScale() {
		return scale;
	}

	public float getTx() {
		return tx;
	}

	public float getTy() {
		return ty;
	}

	/**
	 * Sets the pan translation, in score units, for example from a scrollbar.
	 */
	public void setPan(float newTx, float newTy) {
		tx = newTx;
		ty = newTy;
		clampPan();
		control.redraw();
		notifyViewChanged();
	}

	/**
	 * Sets the size of the content being viewed, in score units, and the
	 * viewport size in pixels, and clamps the pan to the visible range.
	 */
	public void setContentSize(float contentWidth, float contentHeight, int viewportWidth, int viewportHeight) {
		this.contentWidth = contentWidth;
		this.contentHeight = contentHeight;
		this.viewportWidth = viewportWidth;
		this.viewportHeight = viewportHeight;
		clampPan();
	}

	/**
	 * Clamps the pan so the page cannot be scrolled past its edges: the
	 * translation never exceeds the top/left margin (no blank gap above or
	 * left of the page), and never goes so far that the page's far edge
	 * leaves the viewport. When the content fits, the pan is exactly the margin.
	 */
	private void clampPan() {
		if(contentWidth <= 0 || contentHeight <= 0 || viewportWidth <= 0 || viewportHeight <= 0) {
			return;
		}

		tx = clampPan(tx, scale, contentWidth, viewportWidth);
		ty = clampPan(ty, scale, contentHeight, viewportHeight);
	}

	static float clampPan(float translation, float scale, float contentSize, int viewportSize) {
		float maxSelection = Math.max(0, scale * (contentSize + PAGE_MARGIN) - viewportSize);
		float minTranslation = PAGE_MARGIN - maxSelection / scale;
		return Math.max(minTranslation, Math.min(PAGE_MARGIN, translation));
	}

	/**
	 * Registers a listener that is run whenever the pan or zoom changes, for
	 * example to keep scrollbars in sync.
	 */
	public void setViewChangedListener(Runnable listener) {
		viewChangedListener = listener;
	}

	private void notifyViewChanged() {
		if(viewChangedListener != null) {
			viewChangedListener.run();
		}
	}
}