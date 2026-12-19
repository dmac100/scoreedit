package view;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PanAndZoomTest {
	@Test
	public void panIsClampedAbovePage() {
		// Scrolling up past the top leaves no gap: the translation never
		// exceeds the page margin.
		assertEquals(PanAndZoomHandler.PAGE_MARGIN, PanAndZoomHandler.clampPan(500, 0.5f, 3000, 700), 0.001f);
	}

	@Test
	public void panIsClampedBelowPage() {
		// Maximum selection is 0.5 * (3000 + 100) - 700 = 850px, so the
		// furthest pan is 100 - 850 / 0.5 = -1600.
		assertEquals(-1600f, PanAndZoomHandler.clampPan(-5000, 0.5f, 3000, 700), 0.001f);
	}

	@Test
	public void panWithinRangeIsUnchanged() {
		assertEquals(-100f, PanAndZoomHandler.clampPan(-100, 0.5f, 3000, 700), 0.001f);
		assertEquals(PanAndZoomHandler.PAGE_MARGIN, PanAndZoomHandler.clampPan(PanAndZoomHandler.PAGE_MARGIN, 0.5f, 3000, 700), 0.001f);
	}

	@Test
	public void panIsFixedAtMarginWhenContentFits() {
		// Content of 1000 score units at 0.5 scale is 550px with margin,
		// which fits a 700px viewport, so the pan is pinned to the margin.
		assertEquals(PanAndZoomHandler.PAGE_MARGIN, PanAndZoomHandler.clampPan(-300, 0.5f, 1000, 700), 0.001f);
		assertEquals(PanAndZoomHandler.PAGE_MARGIN, PanAndZoomHandler.clampPan(300, 0.5f, 1000, 700), 0.001f);
	}
}
