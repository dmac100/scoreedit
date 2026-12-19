package playback;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sound.midi.Instrument;
import javax.sound.midi.MidiChannel;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Patch;
import javax.sound.midi.Soundbank;
import javax.sound.midi.Synthesizer;

import score.Chord;
import score.Note;

/**
 * Plays items using Java's MIDI output, with a sampled grand piano soundfont
 * when one is available on the system. Java's built-in piano is a thin,
 * near-mono sample; a soundfont such as FluidR3's Yamaha Grand gives proper
 * stereo piano samples with velocity layers and a natural hammer attack and
 * decay. Without a soundfont file it falls back to the synthesizer's default
 * acoustic grand piano (program 0).
 *
 * The soundfont file can be chosen with the scoreedit.soundfont system
 * property; otherwise well-known system locations are tried in order.
 */
public class Synth {
	private static final int VELOCITY = 100;

	private final int tempo = 10;
	
	private final Synthesizer synth;
	private final MidiChannel channel;
	private String instrumentName = "Acoustic Grand Piano";
	
	/**
	 * Counts how many times each MIDI note is sounding, so that a note is only
	 * stopped when the last voice using it ends.
	 */
	private final Map<Integer, Integer> activeNotes = new HashMap<>();

	public Synth() {
		try {
			synth = MidiSystem.getSynthesizer();
			synth.open();
			
			channel = synth.getChannels()[0];
			loadPianoInstrument();
		} catch(Exception e) {
			throw new RuntimeException(e);
		}
	}

	/**
	 * Returns the name of the piano instrument in use, for diagnostics.
	 */
	public String getInstrumentName() {
		return instrumentName;
	}

	/**
	 * Loads a grand piano instrument from the first available soundfont file
	 * and selects it on the channel. Falls back to selecting program 0 on the
	 * default soundbank.
	 */
	private void loadPianoInstrument() {
		for(File file:getSoundfontCandidates()) {
			try {
				if(!file.isFile()) {
					continue;
				}

				Soundbank soundbank = MidiSystem.getSoundbank(file);
				Instrument piano = findPianoInstrument(soundbank);
				if(piano != null && synth.loadInstrument(piano)) {
					Patch patch = piano.getPatch();
					channel.programChange(patch.getBank(), patch.getProgram());
					instrumentName = piano.getName() + " (" + file.getName() + ")";
					return;
				}
			} catch(Exception e) {
				// Try the next soundfont, and finally the default soundbank.
			}
		}

		channel.programChange(0, 0);
	}

	/**
	 * Returns the soundfont files to try, in order. The scoreedit.soundfont
	 * system property, if set, comes first.
	 */
	static List<File> getSoundfontCandidates() {
		List<File> candidates = new ArrayList<>();

		String configured = System.getProperty("scoreedit.soundfont");
		if(configured != null && !configured.isEmpty()) {
			candidates.add(new File(configured));
		}

		candidates.add(new File("/usr/share/sounds/sf2/FluidR3_GM.sf2"));
		candidates.add(new File("/usr/share/sounds/sf2/default-GM.sf2"));
		candidates.add(new File("/usr/share/sounds/sf2/TimGM6mb.sf2"));
		candidates.add(new File("/usr/share/soundfonts/FluidR3_GM.sf2"));
		candidates.add(new File("/usr/share/soundfonts/TimGM6mb.sf2"));
		candidates.add(new File("/usr/share/soundfonts/default-GM.sf2"));

		return candidates;
	}

	/**
	 * Finds a grand piano instrument in a soundbank: program 0 with a grand
	 * piano name if there is one, otherwise any acoustic piano (not electric
	 * or honky-tonk), excluding drum kits.
	 */
	static Instrument findPianoInstrument(Soundbank soundbank) {
		Instrument fallback = null;

		for(Instrument instrument:soundbank.getInstruments()) {
			Patch patch = instrument.getPatch();
			if(patch.getProgram() != 0) {
				continue;
			}

			String name = instrument.getName().toLowerCase();
			if(name.contains("standard") || name.contains("drum") || name.contains("kit")) {
				continue;
			}
			if(name.contains("grand piano") || name.contains("acoustic grand")) {
				return instrument;
			}
			if(fallback == null && name.contains("piano") && !name.contains("electric") && !name.contains("honky")) {
				fallback = instrument;
			}
		}

		return fallback;
	}
	
	public void play(Chord chord) {
		chord.getNotes().forEach(this::play);
	}
	
	public void play(Note note) {
		noteOn(note);
		
		int duration = note.getDuration().getDurationCount() * tempo;
		
		new Thread(() -> {
			sleep(duration);
			noteOff(note);
		}).start();
	}
	
	/**
	 * Starts playing a note.
	 */
	public synchronized void noteOn(Note note) {
		int midiNumber = note.getPitch().getMidiNumber();
		
		channel.noteOn(midiNumber, VELOCITY);
		activeNotes.merge(midiNumber, 1, Integer::sum);
	}
	
	/**
	 * Stops playing a note, unless the same pitch is still sounding in another voice.
	 */
	public synchronized void noteOff(Note note) {
		int midiNumber = note.getPitch().getMidiNumber();
		
		int count = activeNotes.getOrDefault(midiNumber, 0);
		if(count <= 1) {
			activeNotes.remove(midiNumber);
			channel.noteOff(midiNumber);
		} else {
			activeNotes.put(midiNumber, count - 1);
		}
	}
	
	/**
	 * Stops all sounding notes.
	 */
	public synchronized void allNotesOff() {
		activeNotes.clear();
		channel.allNotesOff();
	}

	private static void sleep(int duration) {
		try {
			Thread.sleep(duration);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
