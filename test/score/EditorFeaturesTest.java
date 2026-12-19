package score;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static score.Duration.DurationType.EIGHTH;
import static score.Duration.DurationType.HALF;
import static score.Duration.DurationType.QUARTER;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class EditorFeaturesTest {
	private static Chord chord(String pitch) {
		Duration duration = new Duration(QUARTER);
		return new Chord(Arrays.asList(new Note(new Pitch(pitch), duration)), duration);
	}
	
	private static List<VoiceItem> itemsWithoutCursors(Voice voice) {
		List<VoiceItem> items = new ArrayList<>();
		for(VoiceItem item:voice.getItems()) {
			if(!(item instanceof Cursor)) {
				items.add(item);
			}
		}
		return items;
	}
	
	@Test
	public void deleteBarlineMergesMeasures() {
		Model model = new Model();
		Measure first = model.getMeasures().get(0);
		Measure second = model.getMeasures().get(1);
		
		model.selectItems(Arrays.asList(first.getBarline()), false, false);
		assertTrue(first.getBarline().isSelected());
		
		model.deleteSelection(false);
		
		assertEquals(31, model.getMeasures().size());
		assertFalse(model.getMeasures().contains(second));
		assertFalse(first.getBarline().isSelected());
		
		// The rests of the second measure are appended to the first.
		assertEquals(8, first.getVoices().get(0).getItems().size());
		assertEquals(8, first.getVoices().get(1).getItems().size());
	}
	
	@Test
	public void moveItemShiftsOtherItems() {
		Model model = new Model();
		Voice voice = model.getMeasures().get(0).getVoices().get(0);
		
		Chord a = chord("C4");
		Chord b = chord("D4");
		Chord c = chord("E4");
		Chord d = chord("F4");
		
		voice.insertItem(a, 0);
		voice.insertItem(b, 8);
		voice.insertItem(c, 16);
		voice.insertItem(d, 24);
		
		assertEquals(Arrays.asList(a, b, c, d), voice.getItems());
		
		// Drag the third item to the start.
		voice.moveItem(c, 0);
		assertEquals(Arrays.asList(c, a, b, d), voice.getItems());
		
		// Drag it to the end.
		voice.moveItem(c, 3);
		assertEquals(Arrays.asList(a, b, d, c), voice.getItems());
	}
	
	@Test
	public void moveItemBetweenMeasures() {
		Model model = new Model();
		Measure first = model.getMeasures().get(0);
		Measure second = model.getMeasures().get(1);
		
		Voice firstVoice = first.getVoices().get(0);
		Voice secondVoice = second.getVoices().get(0);
		
		Chord a = chord("C4");
		Chord b = chord("D4");
		firstVoice.insertItem(a, 0);
		firstVoice.insertItem(b, 8);
		
		// Move the first chord into the second measure.
		model.moveItem(a, second, secondVoice, 0);
		
		List<VoiceItem> firstItems = itemsWithoutCursors(firstVoice);
		assertEquals(3, firstItems.size());
		assertEquals(b, firstItems.get(0));
		
		assertEquals(a, itemsWithoutCursors(secondVoice).get(0));
		assertEquals(secondVoice.getClef(), ((Chord) itemsWithoutCursors(secondVoice).get(0)).getClef());
	}
	
	@Test
	public void moveMultipleItemsTogether() {
		Model model = new Model();
		Measure first = model.getMeasures().get(0);
		Measure second = model.getMeasures().get(1);
		
		Voice firstVoice = first.getVoices().get(0);
		Voice secondVoice = second.getVoices().get(0);
		
		Chord a = chord("C4");
		Chord b = chord("D4");
		Chord c = chord("E4");
		Chord d = chord("F4");
		
		firstVoice.insertItem(a, 0);
		firstVoice.insertItem(b, 8);
		firstVoice.insertItem(c, 16);
		firstVoice.insertItem(d, 24);
		
		// Move two items together into the second measure.
		model.moveItems(Arrays.asList(a, c), second, secondVoice, 0);
		
		assertEquals(Arrays.asList(b, d), itemsWithoutCursors(firstVoice));
		
		List<VoiceItem> secondItems = itemsWithoutCursors(secondVoice);
		assertEquals(a, secondItems.get(0));
		assertEquals(c, secondItems.get(1));
		
		// Reorder them as a block within the voice.
		model.moveItems(Arrays.asList(a, c), second, secondVoice, 2);
		secondItems = itemsWithoutCursors(secondVoice);
		assertEquals(a, secondItems.get(2));
		assertEquals(c, secondItems.get(3));
	}
	
	@Test
	public void insertBarlineSplitsMeasure() {
		Model model = new Model();
		Voice voice = model.getMeasures().get(0).getVoices().get(0);
		
		model.insertNote('C');
		model.insertNote('D');
		model.insertNote('E');
		model.insertNote('F');
		
		int measureCount = model.getMeasures().size();
		
		// Select the third note, so the cursor is before it.
		Note e = ((Chord) voice.getItems().get(2)).getNotes().get(0);
		model.selectItems(Arrays.asList(e), false, false);
		
		assertTrue(model.canInsertBarline());
		model.insertBarline();
		
		assertEquals(measureCount + 1, model.getMeasures().size());
		
		// The first measure keeps C and D.
		List<VoiceItem> firstItems = itemsWithoutCursors(model.getMeasures().get(0).getVoices().get(0));
		assertEquals(2, firstItems.size());
		assertEquals(new Pitch("C4"), ((Chord) firstItems.get(0)).getNotes().get(0).getPitch());
		assertEquals(new Pitch("D4"), ((Chord) firstItems.get(1)).getNotes().get(0).getPitch());
		
		// The new measure starts with E and F.
		List<VoiceItem> secondItems = itemsWithoutCursors(model.getMeasures().get(1).getVoices().get(0));
		assertEquals(new Pitch("E4"), ((Chord) secondItems.get(0)).getNotes().get(0).getPitch());
		assertEquals(new Pitch("F4"), ((Chord) secondItems.get(1)).getNotes().get(0).getPitch());
	}
	
	private static int totalDuration(Voice voice) {
		int total = 0;
		for(VoiceItem item:voice.getItems()) {
			total += item.getDurationCount();
		}
		return total;
	}
	
	@Test
	public void fillRests() {
		Model model = new Model();
		Voice treble = model.getMeasures().get(0).getVoices().get(0);
		Voice bass = model.getMeasures().get(0).getVoices().get(1);
		
		// Shorten the treble voice, so the voices have different lengths.
		treble.removeItem(treble.getItems().get(0));
		treble.removeItem(treble.getItems().get(0));
		
		assertEquals(16, totalDuration(treble));
		assertEquals(32, totalDuration(bass));
		
		model.fillRests();
		
		assertEquals(32, totalDuration(treble));
		assertEquals(32, totalDuration(bass));
		
		// Nothing is added when the voices are already full.
		int itemCount = treble.getItems().size();
		model.fillRests();
		assertEquals(itemCount, treble.getItems().size());
	}
	
	@Test
	public void fillRestsUsesTimeSignature() {
		Model model = new Model();
		Measure measure = model.getMeasures().get(0);
		measure.setTimeSig(new TimeSig(3, 4));
		
		Voice treble = measure.getVoices().get(0);
		treble.removeItem(treble.getItems().get(0));
		treble.removeItem(treble.getItems().get(0));
		
		model.fillRests();
		
		assertEquals(24, totalDuration(treble));
	}
	
	@Test
	public void insertBarlineTwice() {
		Model model = new Model();
		
		model.insertNote('C');
		model.insertNote('D');
		
		// Select the first note, so the cursor is before it.
		Note first = ((Chord) model.getMeasures().get(0).getVoices().get(0).getItems().get(0)).getNotes().get(0);
		model.selectItems(Arrays.asList(first), false, false);
		
		model.insertBarline();
		
		// The cursor moved into the new measure and must still be usable.
		assertTrue(model.canInsertBarline());
		model.insertBarline();
	}
	
	@Test
	public void copyAndPaste() {
		Model model = new Model();
		Voice first = model.getMeasures().get(0).getVoices().get(0);
		
		model.insertNote('C');
		model.insertNote('D');
		
		List<Note> notes = new ArrayList<>();
		notes.add(((Chord) first.getItems().get(0)).getNotes().get(0));
		notes.add(((Chord) first.getItems().get(1)).getNotes().get(0));
		
		model.selectItems(notes, false, false);
		model.copySelection();
		assertTrue(model.canPaste());
		
		// Move the cursor to the start of the second measure and paste.
		Voice second = model.getMeasures().get(1).getVoices().get(0);
		model.selectItems(Arrays.asList((Rest) second.getItems().get(0)), false, false);
		model.paste();
		
		List<VoiceItem> items = itemsWithoutCursors(second);
		
		assertTrue(items.get(0) instanceof Chord);
		assertTrue(items.get(1) instanceof Chord);
		assertEquals(new Pitch("C4"), ((Chord) items.get(0)).getNotes().get(0).getPitch());
		assertEquals(new Pitch("D4"), ((Chord) items.get(1)).getNotes().get(0).getPitch());
		assertEquals(QUARTER, ((Chord) items.get(1)).getDuration().getType());
		assertEquals(8, ((Chord) items.get(1)).getDurationCount());
	}
	
	@Test
	public void undoAndRedo() {
		Model model = new Model();
		UndoManager undoManager = new UndoManager(model);
		
		undoManager.checkpoint();
		model.insertNote('C');
		
		assertTrue(undoManager.canUndo());
		assertFalse(undoManager.canRedo());
		
		undoManager.undo();
		
		assertFalse(undoManager.canUndo());
		assertTrue(undoManager.canRedo());
		for(VoiceItem item:model.getMeasures().get(0).getVoices().get(0).getItems()) {
			assertTrue(item instanceof Rest);
		}
		
		undoManager.redo();
		
		Voice voice = model.getMeasures().get(0).getVoices().get(0);
		assertTrue(voice.getItems().get(0) instanceof Chord);
		assertEquals(new Pitch("C4"), ((Chord) voice.getItems().get(0)).getNotes().get(0).getPitch());
	}
	
	@Test
	public void durationReturnsToDefaultWhenDeselected() {
		Model model = new Model();
		
		model.insertNote('C');
		assertEquals(QUARTER, model.getDurationType());
		
		// Changing the duration edits the selected note.
		model.setDurationType(HALF);
		assertEquals(HALF, model.getDurationType());
		Chord chord = (Chord) model.getMeasures().get(0).getVoices().get(0).getItems().get(0);
		assertEquals(HALF, chord.getNotes().get(0).getDuration().getType());
		
		// Deselecting restores the default duration.
		model.selectItems(Arrays.asList(), false, false);
		assertEquals(QUARTER, model.getDurationType());
		
		// With nothing selected, changing the duration changes the default.
		model.setDurationType(EIGHTH);
		assertEquals(EIGHTH, model.getDurationType());
		
		// The next inserted note uses the new default.
		model.insertNote('D');
		chord = (Chord) model.getMeasures().get(0).getVoices().get(0).getItems().get(1);
		assertEquals(EIGHTH, chord.getNotes().get(0).getDuration().getType());
		
		// The default survives deselecting the new note.
		model.selectItems(Arrays.asList(), false, false);
		assertEquals(EIGHTH, model.getDurationType());
	}

	@Test
	public void selectionStartTimeIsEarliestSelectedItem() {
		Model model = new Model();

		model.insertNote('C');
		model.insertNote('D');
		model.insertNote('E');

		// The last inserted note is selected.
		assertEquals(16, model.getSelectionStartTime());

		// Nothing selected plays from the beginning.
		model.deselectAll();
		assertEquals(0, model.getSelectionStartTime());

		// The earliest of several selected items is used.
		Voice voice = model.getMeasures().get(0).getVoices().get(0);
		Note c = ((Chord) voice.getItems().get(0)).getNotes().get(0);
		Note d = ((Chord) voice.getItems().get(1)).getNotes().get(0);
		Note e = ((Chord) voice.getItems().get(2)).getNotes().get(0);
		model.selectItems(Arrays.asList(c, e), false, false);
		assertEquals(0, model.getSelectionStartTime());

		model.selectItems(Arrays.asList(d), false, false);
		assertEquals(8, model.getSelectionStartTime());
	}

	@Test
	public void selectItemsAtTimeSelectsEveryVoice() {
		Model model = new Model();

		model.insertNote('C');
		model.insertNote('D');
		model.insertNote('E');

		model.selectItemsAtTime(8);

		assertEquals(8, model.getSelectionStartTime());
		assertEquals(1, model.getCurrentSelectedNotes().size());
		assertEquals(new Pitch("D4"), model.getCurrentSelectedNotes().get(0).getPitch());

		model.selectItemsAtTime(0);

		assertEquals(new Pitch("C4"), model.getCurrentSelectedNotes().get(0).getPitch());

		// At the rest after the notes, both voices have a rest selected.
		model.selectItemsAtTime(24);

		assertTrue(model.getCurrentSelectedNotes().isEmpty());
		assertEquals(24, model.getSelectionStartTime());
	}

	@Test
	public void loadedChordsUseTheirVoicesClef() throws Exception {
		Model model = new Model();

		// A chord inserted into the bass voice takes the bass clef, even though
		// it was created with the default treble clef.
		Voice bass = model.getMeasures().get(0).getVoices().get(1);
		assertEquals(Clef.BASS, bass.getClef());
		bass.insertItem(chord("C3"), 0);
		assertEquals(Clef.BASS, ((Chord) bass.getItems().get(0)).getClef());

		// After a save and load round trip the bass chord must still use the
		// bass clef, otherwise it is drawn far below the bass staff.
		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		model.save(outputStream);

		Model loaded = new Model();
		loaded.load(new ByteArrayInputStream(outputStream.toByteArray()));

		Voice loadedBass = loaded.getMeasures().get(0).getVoices().get(1);
		Chord loadedChord = (Chord) loadedBass.getItems().get(0);
		assertEquals(new Pitch("C3"), loadedChord.getNotes().get(0).getPitch());
		assertEquals(Clef.BASS, loadedChord.getClef());
	}

	@Test
	public void defaultModelHasTwoVoicesInEachStaff() {
		Model model = new Model();

		assertEquals(1, model.getCurrentVoiceNumber());

		for(Measure measure:model.getMeasures()) {
			assertEquals(4, measure.getVoices().size());
			assertEquals(2, measure.getVoices(Clef.TREBLE).size());
			assertEquals(2, measure.getVoices(Clef.BASS).size());
			assertEquals(Clef.TREBLE, measure.getVoices().get(0).getClef());
			assertEquals(Clef.BASS, measure.getVoices().get(1).getClef());
			assertEquals(Clef.TREBLE, measure.getVoices().get(2).getClef());
			assertEquals(Clef.BASS, measure.getVoices().get(3).getClef());

			// Only the first voice is active at first.
			assertTrue(measure.getVoices().get(0).isActive());
			assertFalse(measure.getVoices().get(1).isActive());
			assertFalse(measure.getVoices().get(2).isActive());
			assertFalse(measure.getVoices().get(3).isActive());
		}
	}

	@Test
	public void switchingVoiceMovesCursorAndActiveState() {
		Model model = new Model();
		model.insertNote('C');

		model.setCurrentVoiceNumber(3);

		assertEquals(3, model.getCurrentVoiceNumber());

		for(Measure measure:model.getMeasures()) {
			assertFalse(measure.getVoices().get(0).isActive());
			assertFalse(measure.getVoices().get(1).isActive());
			assertTrue(measure.getVoices().get(2).isActive());
			assertFalse(measure.getVoices().get(3).isActive());
		}

		// Notes typed now go into the third voice, at the cursor time.
		model.insertNote('E');

		Measure measure = model.getMeasures().get(0);
		List<VoiceItem> firstVoiceItems = itemsWithoutCursors(measure.getVoices().get(0));
		assertEquals(new Pitch("C4"), ((Chord) firstVoiceItems.get(0)).getNotes().get(0).getPitch());

		List<VoiceItem> thirdVoiceItems = itemsWithoutCursors(measure.getVoices().get(2));
		assertTrue(thirdVoiceItems.get(0) instanceof Rest);
		assertEquals(new Pitch("E4"), ((Chord) thirdVoiceItems.get(1)).getNotes().get(0).getPitch());
	}

	@Test
	public void voiceForClefUsesActiveVoiceOfThatStaff() {
		Model model = new Model();
		Measure measure = model.getMeasures().get(0);

		assertEquals(measure.getVoices().get(0), model.getVoiceForClef(measure, Clef.TREBLE));
		assertEquals(measure.getVoices().get(1), model.getVoiceForClef(measure, Clef.BASS));

		model.setCurrentVoiceNumber(3);
		assertEquals(measure.getVoices().get(2), model.getVoiceForClef(measure, Clef.TREBLE));
		assertEquals(measure.getVoices().get(1), model.getVoiceForClef(measure, Clef.BASS));

		model.setCurrentVoiceNumber(4);
		assertEquals(measure.getVoices().get(0), model.getVoiceForClef(measure, Clef.TREBLE));
		assertEquals(measure.getVoices().get(3), model.getVoiceForClef(measure, Clef.BASS));
	}

	@Test
	public void oldScoreWithTwoVoicesGainsVoicesOnLoad() throws Exception {
		Model model = new Model();
		model.insertNote('C');

		// Drop the second voices of the first measure, as in a score saved
		// before there were multiple voices per staff.
		model.getMeasures().get(0).getVoices().remove(3);
		model.getMeasures().get(0).getVoices().remove(2);

		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		model.save(outputStream);

		Model loaded = new Model();
		loaded.load(new ByteArrayInputStream(outputStream.toByteArray()));

		Measure measure = loaded.getMeasures().get(0);
		assertEquals(4, measure.getVoices().size());
		assertEquals(Clef.TREBLE, measure.getVoices().get(2).getClef());
		assertEquals(Clef.BASS, measure.getVoices().get(3).getClef());
		assertEquals(32, totalDuration(measure.getVoices().get(2)));
		assertEquals(32, totalDuration(measure.getVoices().get(3)));

		// The existing voices are unchanged.
		assertEquals(new Pitch("C4"), ((Chord) measure.getVoices().get(0).getItems().get(0)).getNotes().get(0).getPitch());
	}

	@Test(expected = IllegalArgumentException.class)
	public void invalidVoiceNumberThrows() {
		new Model().setCurrentVoiceNumber(5);
	}

	@Test
	public void changeTimeSignatureFromCursorMeasureOnwards() {
		Model model = new Model();

		// Put the cursor in the third measure by selecting its first rest.
		Measure third = model.getMeasures().get(2);
		model.selectItems(Arrays.asList((Rest) third.getVoices().get(0).getItems().get(0)), false, false);
		assertEquals(new TimeSig(4, 4), model.getCurrentTimeSig());

		model.setTimeSig(new TimeSig(3, 4));

		assertEquals(4, model.getMeasures().get(0).getTimeSig().getUpperCount());
		assertEquals(4, model.getMeasures().get(1).getTimeSig().getUpperCount());
		assertEquals(3, model.getMeasures().get(2).getTimeSig().getUpperCount());
		assertEquals(3, model.getMeasures().get(31).getTimeSig().getUpperCount());
		assertEquals(3, model.getCurrentTimeSig().getUpperCount());

		// Earlier measures keep their length, changed ones are trimmed to fit.
		assertEquals(32, totalDuration(model.getMeasures().get(0).getVoices().get(0)));
		assertEquals(24, totalDuration(third.getVoices().get(0)));
		assertEquals(24, totalDuration(third.getVoices().get(3)));
		assertEquals(3, itemsWithoutCursors(third.getVoices().get(0)).size());

		// Changing back pads the voices with rests again.
		model.setTimeSig(new TimeSig(4, 4));
		assertEquals(32, totalDuration(third.getVoices().get(0)));
		assertEquals(4, itemsWithoutCursors(third.getVoices().get(0)).size());
	}

	@Test
	public void changeKeySignatureFromCursorMeasureOnwards() {
		Model model = new Model();

		Measure second = model.getMeasures().get(1);
		model.setCurrentVoiceNumber(2);
		model.selectItems(Arrays.asList((Rest) second.getVoices().get(1).getItems().get(0)), false, false);
		assertEquals(0, model.getCurrentKeySig().getFifths());

		model.setKeySig(new KeySig(2));

		assertEquals(0, model.getMeasures().get(0).getKeySig().getFifths());
		assertEquals(2, second.getKeySig().getFifths());
		assertEquals(2, model.getMeasures().get(31).getKeySig().getFifths());
		assertEquals(2, model.getCurrentKeySig().getFifths());

		model.setKeySig(new KeySig(-3));
		assertEquals(-3, second.getKeySig().getFifths());
		assertEquals(0, model.getMeasures().get(0).getKeySig().getFifths());
	}

	@Test
	public void flatKeySignatureHasWidth() {
		// Flat key signatures take up room before the first note, just like sharps.
		assertEquals(90, new KeySig(-3).getWidth(null, null));
		assertEquals(50, new KeySig(1).getWidth(null, null));
		assertEquals(0, new KeySig(0).getWidth(null, null));
	}

	@Test
	public void beamDurationFollowsTimeSignature() {
		assertEquals(8, new TimeSig(4, 4).getBeamDurationCount());
		assertEquals(8, new TimeSig(3, 4).getBeamDurationCount());
		assertEquals(16, new TimeSig(2, 2).getBeamDurationCount());
		assertEquals(12, new TimeSig(6, 8).getBeamDurationCount());
		assertEquals(12, new TimeSig(9, 8).getBeamDurationCount());
		assertEquals(12, new TimeSig(3, 8).getBeamDurationCount());
		assertEquals(24, new TimeSig(6, 4).getBeamDurationCount());
	}

	@Test
	public void beamingInCompoundTimeGroupsThreeEighths() {
		Model model = new Model();
		Measure measure = model.getMeasures().get(0);
		measure.setTimeSig(new TimeSig(6, 8));

		Voice voice = measure.getVoices().get(0);
		for(int x = 0; x < 6; x++) {
			voice.insertItem(chordOf("C4", 4), x * 4);
		}
		measure.autoBeam();

		List<Chord> chords = chordsOf(voice);
		assertEquals(6, chords.size());
		assertTrue(chords.get(0).getBeam() != null);
		assertEquals(chords.get(0).getBeam(), chords.get(1).getBeam());
		assertEquals(chords.get(1).getBeam(), chords.get(2).getBeam());
		assertEquals(chords.get(3).getBeam(), chords.get(4).getBeam());
		assertEquals(chords.get(4).getBeam(), chords.get(5).getBeam());
		assertFalse(chords.get(2).getBeam().equals(chords.get(3).getBeam()));
	}

	@Test
	public void beamingDoesNotCrossBeatBoundary() {
		Model model = new Model();
		Voice voice = model.getMeasures().get(0).getVoices().get(0);

		// Eighth notes at 0, 4, 8, 12 in 4/4 beam in quarter-note pairs.
		for(int x = 0; x < 4; x++) {
			voice.insertItem(chordOf("C4", 4), x * 4);
		}
		model.getMeasures().get(0).autoBeam();

		List<Chord> chords = chordsOf(voice);
		assertEquals(chords.get(0).getBeam(), chords.get(1).getBeam());
		assertEquals(chords.get(2).getBeam(), chords.get(3).getBeam());
		assertFalse(chords.get(1).getBeam().equals(chords.get(2).getBeam()));
	}

	@Test
	public void mixedDurationsShareOneBeamGroup() {
		Model model = new Model();
		Voice voice = model.getMeasures().get(0).getVoices().get(0);

		// Sixteenth, sixteenth, eighth within the first beat of 4/4, then an
		// eighth starting the next beat.
		voice.insertItem(chordOf("C4", 2), 0);
		voice.insertItem(chordOf("D4", 2), 2);
		voice.insertItem(chordOf("E4", 4), 4);
		voice.insertItem(chordOf("F4", 4), 8);
		model.getMeasures().get(0).autoBeam();

		List<Chord> chords = chordsOf(voice);
		assertEquals(4, chords.size());
		for(int x = 0; x < 3; x++) {
			assertTrue(chords.get(x).getBeam() != null);
			assertEquals(chords.get(0).getBeam(), chords.get(x).getBeam());
		}
		assertFalse(chords.get(0).getBeam().equals(chords.get(3).getBeam()));
	}

	@Test
	public void typedNotesAreBeamedWithoutExplicitAutoBeam() {
		Model model = new Model();
		model.setDurationType(EIGHTH);
		model.insertNote('C');
		model.insertNote('D');
		model.insertNote('E');
		model.insertNote('F');

		List<Chord> chords = chordsOf(model.getMeasures().get(0).getVoices().get(0));
		assertEquals(4, chords.size());
		assertTrue(chords.get(0).getBeam() != null);
		assertEquals(chords.get(0).getBeam(), chords.get(1).getBeam());
		assertEquals(chords.get(2).getBeam(), chords.get(3).getBeam());
		assertFalse(chords.get(1).getBeam().equals(chords.get(2).getBeam()));
	}

	@Test
	public void loadedScoreIsBeamedForItsTimeSignature() throws Exception {
		Model model = new Model();
		Measure measure = model.getMeasures().get(0);
		measure.setTimeSig(new TimeSig(6, 8));

		Voice voice = measure.getVoices().get(0);
		for(int x = 0; x < 6; x++) {
			voice.insertItem(chordOf("C4", 4), x * 4);
		}

		// Deliberately save without beaming, as older files were saved.
		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		model.save(outputStream);

		Model loaded = new Model();
		loaded.load(new ByteArrayInputStream(outputStream.toByteArray()));

		List<Chord> chords = chordsOf(loaded.getMeasures().get(0).getVoices().get(0));
		assertEquals(6, chords.size());
		assertTrue(chords.get(0).getBeam() != null);
		assertEquals(chords.get(0).getBeam(), chords.get(1).getBeam());
		assertEquals(chords.get(1).getBeam(), chords.get(2).getBeam());
		assertFalse(chords.get(2).getBeam().equals(chords.get(3).getBeam()));
	}

	@Test
	public void addAndRemoveBarsAtEnd() {
		Model model = new Model();
		int originalCount = model.getMeasures().size();

		Measure last = model.getMeasures().get(originalCount - 1);
		last.setTimeSig(new TimeSig(3, 4));
		last.setKeySig(new KeySig(2));

		assertTrue(model.addBar());
		assertEquals(originalCount + 1, model.getMeasures().size());

		Measure added = model.getMeasures().get(model.getMeasures().size() - 1);
		assertEquals(3, added.getTimeSig().getUpperCount());
		assertEquals(2, added.getKeySig().getFifths());
		assertEquals(4, added.getVoices().size());
		for(Voice voice:added.getVoices()) {
			assertEquals(24, totalDuration(voice));
		}

		assertTrue(model.removeLastBar());
		assertEquals(originalCount, model.getMeasures().size());
		assertEquals(last, model.getMeasures().get(model.getMeasures().size() - 1));

		while(model.getMeasures().size() > 1) {
			assertTrue(model.removeLastBar());
		}
		assertFalse(model.removeLastBar());
		assertEquals(1, model.getMeasures().size());
	}

	@Test
	public void lastLayoutRowIsNotJustified() {
		Model model = new Model();
		List<score.layout.MeasureLayout.Row> rows = new score.layout.MeasureLayout(400, model.getMeasures()).getRows();

		assertFalse(rows.isEmpty());
		assertEquals(0, rows.get(rows.size() - 1).getExtraWidth());
		assertTrue(rows.size() < 2 || rows.stream().limit(rows.size() - 1).anyMatch(row -> row.getExtraWidth() != 0));
	}

	@Test
	public void selectionOnlyIncludesCurrentVoice() {
		Model model = new Model();
		Voice firstVoice = model.getMeasures().get(0).getVoices().get(0);
		Voice thirdVoice = model.getMeasures().get(0).getVoices().get(2);
		firstVoice.insertItem(chordOf("C4", 8), 0);
		thirdVoice.insertItem(chordOf("E4", 8), 0);

		Note firstVoiceNote = firstVoice.getItems().get(0).getNotes().get(0);
		Note thirdVoiceNote = thirdVoice.getItems().get(0).getNotes().get(0);

		// Voice 1 is current, so the third voice's note cannot be selected.
		model.selectItems(Arrays.asList(thirdVoiceNote), false, false);
		assertTrue(model.getSelectedItems().isEmpty());

		model.selectItems(Arrays.asList(firstVoiceNote), false, false);
		assertEquals(1, model.getSelectedItems().size());
		assertTrue(model.getSelectedItems().contains(firstVoiceNote));
	}

	@Test
	public void shiftSelectionStaysInVoice() {
		Model model = new Model();
		Voice firstVoice = model.getMeasures().get(0).getVoices().get(0);
		Voice thirdVoice = model.getMeasures().get(0).getVoices().get(2);

		String[] pitches = { "C4", "D4", "E4", "F4" };
		for(int x = 0; x < pitches.length; x++) {
			firstVoice.insertItem(chordOf(pitches[x], 8), x * 8);
			thirdVoice.insertItem(chordOf(pitches[x], 8), x * 8);
		}

		List<Note> firstVoiceNotes = new ArrayList<>();
		for(Chord chord:chordsOf(firstVoice)) {
			firstVoiceNotes.add(chord.getNotes().get(0));
		}

		model.selectItems(Arrays.asList(firstVoiceNotes.get(0)), false, false);
		model.selectItems(Arrays.asList(firstVoiceNotes.get(3)), true, false);

		for(Note note:firstVoiceNotes) {
			assertTrue(model.getSelectedItems().contains(note));
		}
		for(Chord chord:chordsOf(thirdVoice)) {
			assertFalse(model.getSelectedItems().contains(chord.getNotes().get(0)));
		}
	}

	@Test
	public void deleteOnlyDeletesCurrentVoice() {
		Model model = new Model();
		Voice firstVoice = model.getMeasures().get(0).getVoices().get(0);
		Voice thirdVoice = model.getMeasures().get(0).getVoices().get(2);
		firstVoice.insertItem(chordOf("C4", 8), 0);
		thirdVoice.insertItem(chordOf("E4", 8), 0);

		// Playback-style selection: items at time 0 in every voice.
		model.selectItemsAtTime(0);
		model.deleteSelection(true);

		assertTrue(itemsWithoutCursors(firstVoice).get(0) instanceof Rest);
		assertTrue(thirdVoice.getItems().get(0) instanceof Chord);
		assertEquals(new Pitch("E4"), thirdVoice.getItems().get(0).getNotes().get(0).getPitch());
	}

	@Test
	public void tempoPersistsInInternalFormat() throws Exception {
		Model model = new Model();
		assertEquals(Model.DEFAULT_TEMPO_BPM, model.getTempoBpm());
		model.setTempoBpm(84);

		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		model.save(outputStream);

		Model loaded = new Model();
		loaded.load(new ByteArrayInputStream(outputStream.toByteArray()));
		assertEquals(84, loaded.getTempoBpm());

		// Files saved before tempo was stored load with the default tempo,
		// even if the model previously had a different tempo.
		String xml = outputStream.toString(java.nio.charset.StandardCharsets.UTF_8).replace("<tempo>84</tempo>", "");
		loaded.setTempoBpm(60);
		loaded.load(new ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		assertEquals(Model.DEFAULT_TEMPO_BPM, loaded.getTempoBpm());
	}

	@Test
	public void changingVoiceDeselectsPreviousVoice() {
		Model model = new Model();
		Voice firstVoice = model.getMeasures().get(0).getVoices().get(0);
		Voice thirdVoice = model.getMeasures().get(0).getVoices().get(2);
		firstVoice.insertItem(chordOf("C4", 8), 0);
		thirdVoice.insertItem(chordOf("E4", 8), 0);

		Note firstVoiceNote = firstVoice.getItems().get(0).getNotes().get(0);
		Note thirdVoiceNote = thirdVoice.getItems().get(0).getNotes().get(0);
		Barline barline = model.getMeasures().get(0).getBarline();

		model.selectItems(Arrays.asList(barline), false, false);
		model.selectItems(Arrays.asList(firstVoiceNote), false, true);
		assertTrue(model.getSelectedItems().contains(firstVoiceNote));

		model.setCurrentVoiceNumber(3);
		assertFalse(model.getSelectedItems().contains(firstVoiceNote));
		// Barlines have no voice, so they stay selected.
		assertTrue(model.getSelectedItems().contains(barline));

		model.selectItems(Arrays.asList(thirdVoiceNote), false, false);
		assertTrue(model.getSelectedItems().contains(thirdVoiceNote));

		model.setCurrentVoiceNumber(1);
		assertFalse(model.getSelectedItems().contains(thirdVoiceNote));
	}

	@Test
	public void changingVoiceKeepsSelectionInNewVoice() {
		Model model = new Model();
		Voice firstVoice = model.getMeasures().get(0).getVoices().get(0);
		Voice thirdVoice = model.getMeasures().get(0).getVoices().get(2);
		firstVoice.insertItem(chordOf("C4", 8), 0);
		thirdVoice.insertItem(chordOf("E4", 8), 0);

		Note firstVoiceNote = firstVoice.getItems().get(0).getNotes().get(0);
		Note thirdVoiceNote = thirdVoice.getItems().get(0).getNotes().get(0);

		// Playback-style selection: items at time 0 in every voice.
		model.selectItemsAtTime(0);

		model.setCurrentVoiceNumber(3);
		assertFalse(model.getSelectedItems().contains(firstVoiceNote));
		assertTrue(model.getSelectedItems().contains(thirdVoiceNote));
	}

	private static Chord chordOf(String pitch, int durationCount) {
		Duration duration = new Duration(durationCount);
		return new Chord(Arrays.asList(new Note(new Pitch(pitch), duration)), duration);
	}

	private static List<Chord> chordsOf(Voice voice) {
		List<Chord> chords = new ArrayList<>();
		for(VoiceItem item:voice.getItems()) {
			if(item instanceof Chord) {
				chords.add((Chord) item);
			}
		}
		return chords;
	}
}
