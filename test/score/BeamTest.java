package score;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BeamTest {
	@Test
	public void beamIsHorizontalForLevelNotes() {
		int[] beamY = Beam.calculateBeamY(new int[] { 0, 50, 100 }, new int[] { 80, 80, 80 }, true);

		assertArrayEquals(new int[] { 80, 80, 80 }, beamY);
	}

	@Test
	public void beamSlantsTowardsHigherLastNoteForUpStems() {
		int[] beamY = Beam.calculateBeamY(new int[] { 0, 50, 100 }, new int[] { 100, 100, 60 }, true);

		// Slanted up towards the last stem, shifted so every stem reaches it.
		assertArrayEquals(new int[] { 80, 70, 60 }, beamY);
	}

	@Test
	public void beamSlantsTowardsLowerLastNoteForDownStems() {
		int[] beamY = Beam.calculateBeamY(new int[] { 0, 50, 100 }, new int[] { 200, 200, 240 }, false);

		assertArrayEquals(new int[] { 220, 230, 240 }, beamY);
	}

	@Test
	public void beamSlantIsLimited() {
		// A huge pitch difference still only slants the beam by half the
		// difference, at most 32 pixels before shifting to the last stem.
		int[] beamY = Beam.calculateBeamY(new int[] { 0, 100 }, new int[] { 100, 0 }, true);

		assertArrayEquals(new int[] { 32, 0 }, beamY);
		assertTrue(beamY[0] > beamY[1]);
	}

	@Test
	public void singleStemBeamYIsNaturalLength() {
		assertArrayEquals(new int[] { 42 }, Beam.calculateBeamY(new int[] { 10 }, new int[] { 42 }, true));
		assertArrayEquals(new int[0], Beam.calculateBeamY(new int[0], new int[0], false));
	}
}
