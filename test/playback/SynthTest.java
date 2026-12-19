package playback;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.File;
import java.util.List;

import javax.sound.midi.MidiSystem;
import javax.sound.midi.Soundbank;

import org.junit.Test;

public class SynthTest {
	@Test
	public void soundfontCandidatesIncludeFluidR3() {
		List<File> candidates = Synth.getSoundfontCandidates();
		assertTrue(candidates.stream().anyMatch(file -> file.getName().equals("FluidR3_GM.sf2")));
	}

	@Test
	public void pianoInstrumentFoundInSystemSoundfont() throws Exception {
		File soundfont = null;
		for(File candidate:Synth.getSoundfontCandidates()) {
			if(candidate.isFile()) {
				soundfont = candidate;
				break;
			}
		}

		// Skipped on machines without a system soundfont.
		assumeTrue("No system soundfont found", soundfont != null);

		Soundbank soundbank = MidiSystem.getSoundbank(soundfont);
		assertNotNull("No piano instrument in " + soundfont, Synth.findPianoInstrument(soundbank));
	}
}
