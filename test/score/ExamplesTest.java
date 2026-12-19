package score;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

/**
 * Checks that the example scores in the examples directory still load.
 */
public class ExamplesTest {
	@Test
	public void exampleFilesLoad() throws Exception {
		File[] files = new File("examples").listFiles((dir, name) -> name.endsWith(".pgn"));
		
		assertTrue("No example files found", files != null && files.length >= 10);
		
		boolean hasLowerTrebleNotes = false;
		boolean hasLowerBassNotes = false;

		for(File file:files) {
			Model model = new Model();
			try(InputStream inputStream = new FileInputStream(file)) {
				model.load(inputStream);
			}
			
			assertFalse(file + " has no measures", model.getMeasures().isEmpty());
			assertTrue(file + " has no notes", hasNotes(model));

			// Every example has all four voices, either in the file or
			// added when the older two-voice files are loaded.
			for(Measure measure:model.getMeasures()) {
				assertEquals(file + " does not have four voices per measure", 4, measure.getVoices().size());
			}

			hasLowerTrebleNotes |= hasNotesInVoice(model, 2);
			hasLowerBassNotes |= hasNotesInVoice(model, 3);
		}

		// The more complex examples use the lower voices of each staff.
		assertTrue("No example has notes in the lower treble voice", hasLowerTrebleNotes);
		assertTrue("No example has notes in the lower bass voice", hasLowerBassNotes);
	}
	
	@Test
	public void examplesHaveNoClashingVoices() throws Exception {
		File[] files = new File("examples").listFiles((dir, name) -> name.endsWith(".pgn"));
		assertTrue("No example files found", files != null && files.length >= 10);

		for(File file:files) {
			Model model = new Model();
			try(InputStream inputStream = new FileInputStream(file)) {
				model.load(inputStream);
			}

			for(int measureIndex = 0; measureIndex < model.getMeasures().size(); measureIndex++) {
				checkMeasure(file, measureIndex, model.getMeasures().get(measureIndex));
			}
		}
	}

	/**
	 * Fails if two voices in the same staff sound the same pitch at overlapping
	 * times in a measure, which draws the noteheads on top of each other. Notes
	 * in different staves, or at different pitches, never clash this way.
	 */
	private static void checkMeasure(File file, int measureIndex, Measure measure) {
		for(Clef clef:Clef.values()) {
			List<Voice> voices = measure.getVoices(clef);
			List<Map<Pitch, List<int[]>>> intervalsByVoice = new ArrayList<>();
			for(Voice voice:voices) {
				intervalsByVoice.add(intervalsOf(voice));
			}

			for(int x = 0; x < voices.size(); x++) {
				for(int y = x + 1; y < voices.size(); y++) {
					for(Map.Entry<Pitch, List<int[]>> entry:intervalsByVoice.get(x).entrySet()) {
						List<int[]> otherIntervals = intervalsByVoice.get(y).get(entry.getKey());
						if(otherIntervals == null) {
							continue;
						}
						for(int[] interval:entry.getValue()) {
							for(int[] otherInterval:otherIntervals) {
								if(interval[0] < otherInterval[1] && otherInterval[0] < interval[1]) {
									fail(file + " bar " + (measureIndex + 1) + ": voices " + (x + 1) + " and " + (y + 1) +
										" in the " + clef + " staff both sound " + entry.getKey() + " at overlapping times");
								}
							}
						}
					}
				}
			}
		}
	}

	private static Map<Pitch, List<int[]>> intervalsOf(Voice voice) {
		Map<Pitch, List<int[]>> intervals = new HashMap<>();
		int time = 0;
		for(VoiceItem item:voice.getItems()) {
			int duration = item.getDurationCount();
			for(Note note:item.getNotes()) {
				intervals.computeIfAbsent(note.getPitch(), pitch -> new ArrayList<>()).add(new int[] { time, time + duration });
			}
			time += duration;
		}
		return intervals;
	}

	@Test
	public void exampleBarsMatchTimeSignature() throws Exception {
		File[] files = new File("examples").listFiles((dir, name) -> name.endsWith(".pgn"));
		assertTrue("No example files found", files != null && files.length >= 10);

		for(File file:files) {
			Model model = new Model();
			try(InputStream inputStream = new FileInputStream(file)) {
				model.load(inputStream);
			}

			for(int measureIndex = 0; measureIndex < model.getMeasures().size(); measureIndex++) {
				Measure measure = model.getMeasures().get(measureIndex);
				int signatureDuration = measure.getTimeSig().getDurationCount();
				int expectedTotal = -1;

				for(Voice voice:measure.getVoices()) {
					int total = 0;
					for(VoiceItem item:voice.getItems()) {
						total += item.getDurationCount();
					}

					if(expectedTotal < 0) {
						expectedTotal = total;
					}
					assertEquals(file + " bar " + (measureIndex + 1) + " has voices of different lengths",
						expectedTotal, total);
				}

				if(measureIndex == 0 && expectedTotal < signatureDuration) {
					// A pickup bar: every voice is short by the same amount.
					assertTrue(file + " pickup bar is empty", expectedTotal > 0);
				} else {
					assertEquals(file + " bar " + (measureIndex + 1) + " does not fill its time signature",
						signatureDuration, expectedTotal);
				}
			}
		}
	}

	private static boolean hasNotes(Model model) {
		for(Measure measure:model.getMeasures()) {
			for(Voice voice:measure.getVoices()) {
				for(VoiceItem item:voice.getItems()) {
					if(item instanceof Chord) {
						return true;
					}
				}
			}
		}
		return false;
	}

	private static boolean hasNotesInVoice(Model model, int voiceIndex) {
		for(Measure measure:model.getMeasures()) {
			if(voiceIndex < measure.getVoices().size()) {
				for(VoiceItem item:measure.getVoices().get(voiceIndex).getItems()) {
					if(item instanceof Chord) {
						return true;
					}
				}
			}
		}
		return false;
	}
}
