package score;

import static score.Duration.DurationType.QUARTER;
import static util.CollectionUtil.any;
import static util.CollectionUtil.filter;
import static util.CollectionUtil.maxBy;
import static util.XmlUtil.addElement;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jdom2.Element;
import org.jdom2.JDOMException;
import org.jdom2.input.SAXBuilder;
import org.jdom2.output.XMLOutputter;

import score.Duration.DurationType;

/**
 * Contains the score, the selected items, and the currently selected toolbar items.
 */
public class Model {
	/**
	 * The number of voices in each measure: two in each staff. Voice numbers
	 * 1 to 4 refer to the voices in this order: treble upper, bass upper,
	 * treble lower and bass lower.
	 */
	public static final int VOICE_COUNT = 4;

	/** The tempo of a score that does not specify one, in quarter notes per minute. */
	public static final int DEFAULT_TEMPO_BPM = 120;

	private static final Clef[] VOICE_CLEFS = { Clef.TREBLE, Clef.BASS, Clef.TREBLE, Clef.BASS };

	private final List<Measure> measures = new ArrayList<>();
	private final Set<Selectable> selectedItems = new HashSet<>();
	
	private final List<Runnable> selectionChangedHandlers = new ArrayList<>();
	
	private Pitch lastPitch = new Pitch("C4");
	private boolean selectedRest = false;
	private DurationType selectedDurationType = QUARTER;
	private int dots = 0;
	private DurationType defaultDurationType = QUARTER;
	private int defaultDots = 0;
	private int currentVoiceNumber = 1;
	private int tempoBpm = DEFAULT_TEMPO_BPM;
	private final List<ClipboardItem> clipboard = new ArrayList<>();
	
	public Model() {
		for(int x = 0; x < 32; x++) {
			List<Voice> voices = new ArrayList<>();
			for(Clef clef:VOICE_CLEFS) {
				voices.add(new Voice(clef, Arrays.asList(
					new Rest(new Duration(QUARTER)),
					new Rest(new Duration(QUARTER)),
					new Rest(new Duration(QUARTER)),
					new Rest(new Duration(QUARTER))
				)));
			}
			measures.add(new Measure(voices, new TimeSig(4, 4), new KeySig(0)));
		}

		updateActiveVoices();
		
		addSelectionChangedHandler(this::updateLastPitchFromSelection);
		addSelectionChangedHandler(this::updateDurationFromSelection);
	}

	/**
	 * Returns the number, from 1 to VOICE_COUNT, of the voice being edited.
	 */
	public int getCurrentVoiceNumber() {
		return currentVoiceNumber;
	}

	/**
	 * Returns the index, from 0, of the voice being edited in a measure's voices.
	 */
	public int getCurrentVoiceIndex() {
		return currentVoiceNumber - 1;
	}

	/**
	 * Switches to the given voice, from 1 to VOICE_COUNT. That voice becomes
	 * the active one in every measure (the others are drawn faded), any
	 * selection on other voices is deselected, and the cursor moves to the
	 * same time in that voice, so notes typed or pasted afterwards go into it.
	 */
	public void setCurrentVoiceNumber(int voiceNumber) {
		if(voiceNumber < 1 || voiceNumber > VOICE_COUNT) {
			throw new IllegalArgumentException("Invalid voice number: " + voiceNumber);
		}

		currentVoiceNumber = voiceNumber;
		updateActiveVoices();
		deselectOtherVoices();
		moveCursorToCurrentVoice();
	}

	/**
	 * Deselects every selected item that is not in the current voice
	 * (barlines, which have no voice, stay selected), and refreshes the
	 * duration and pitch that follow the selection.
	 */
	private void deselectOtherVoices() {
		MeasureDataCache measureDataCache = new MeasureDataCache(measures);
		boolean deselectedAny = false;

		for(Selectable item:new ArrayList<>(selectedItems)) {
			int voiceIndex = getVoiceIndex(item, measureDataCache);
			if(voiceIndex >= 0 && voiceIndex != getCurrentVoiceIndex()) {
				deselectItem(item);
				deselectedAny = true;
			}
		}

		if(deselectedAny) {
			updateDurationFromSelection();
			updateLastPitchFromSelection();
		}
	}

	/**
	 * Returns the current voice of a measure, adding any missing voices first.
	 */
	public Voice getCurrentVoice(Measure measure) {
		ensureVoices(measure);
		return measure.getVoices().get(getCurrentVoiceIndex());
	}

	/**
	 * Returns the voice of a measure to use for the given clef: the current
	 * voice if it is in that staff, otherwise the first voice of that staff.
	 * Clicking or dragging on a staff therefore enters into the active voice
	 * of that staff when there is one.
	 */
	public Voice getVoiceForClef(Measure measure, Clef clef) {
		Voice currentVoice = getCurrentVoice(measure);
		if(currentVoice.getClef() == clef) {
			return currentVoice;
		}

		List<Voice> voices = measure.getVoices(clef);
		return voices.isEmpty() ? currentVoice : voices.get(0);
	}

	/**
	 * Returns the time signature in effect at the cursor (or the selection,
	 * or the start of the score if there is neither).
	 */
	public TimeSig getCurrentTimeSig() {
		return measures.isEmpty() ? new TimeSig(4, 4) : measures.get(getSignatureMeasureIndex()).getTimeSig();
	}

	/**
	 * Changes the time signature from the measure containing the cursor (or
	 * the selection, or the start of the score) onwards. Each affected
	 * measure's voices are adjusted to the new length: shortened or trimmed
	 * at the end if they are too long, or padded with rests if too short.
	 */
	public void setTimeSig(TimeSig timeSig) {
		int fromIndex = getSignatureMeasureIndex();

		for(int x = fromIndex; x < measures.size(); x++) {
			Measure measure = measures.get(x);
			measure.setTimeSig(timeSig);
			measure.getVoices().forEach(voice -> voice.setTotalDuration(timeSig.getDurationCount()));
			measure.autoBeam();
		}
	}

	/**
	 * Returns the key signature in effect at the cursor (or the selection,
	 * or the start of the score if there is neither).
	 */
	public KeySig getCurrentKeySig() {
		return measures.isEmpty() ? new KeySig(0) : measures.get(getSignatureMeasureIndex()).getKeySig();
	}

	/**
	 * Changes the key signature from the measure containing the cursor (or
	 * the selection, or the start of the score) onwards. Note pitches are
	 * not changed; accidentals are re-spelled against the new key when drawn
	 * and when new notes are entered.
	 */
	public void setKeySig(KeySig keySig) {
		int fromIndex = getSignatureMeasureIndex();

		for(int x = fromIndex; x < measures.size(); x++) {
			measures.get(x).setKeySig(keySig);
		}
	}

	/**
	 * Returns the index of the measure that signature changes apply to: the
	 * cursor's measure if there is a cursor, otherwise the first measure
	 * containing a selected item, otherwise the first measure.
	 */
	private int getSignatureMeasureIndex() {
		Cursor cursor = findCursor();
		if(cursor != null) {
			int index = measures.indexOf(cursor.getMeasure());
			if(index >= 0) {
				return index;
			}
		}

		for(int x = 0; x < measures.size(); x++) {
			Measure measure = measures.get(x);
			if(selectedItems.contains(measure.getBarline())) {
				return x;
			}
			for(Voice voice:measure.getVoices()) {
				for(VoiceItem item:voice.getItems()) {
					if(item instanceof Chord && any(((Chord) item).getNotes(), selectedItems::contains)) {
						return x;
					} else if(item instanceof Rest && selectedItems.contains(item)) {
						return x;
					}
				}
			}
		}

		return 0;
	}

	/**
	 * Adds any missing voices to a measure, filled with rests for its time
	 * signature. Scores saved before there were multiple voices per staff
	 * only have two voices, and gain the other two on load.
	 */
	private void ensureVoices(Measure measure) {
		// Pad to the length the existing voices already have, so that a
		// pickup measure (shorter than its time signature) stays short in
		// the added voices instead of stretching playback timing.
		int duration = measure.getVoices().stream().mapToInt(Model::totalDuration)
			.max().orElse(measure.getTimeSig().getDurationCount());

		while(measure.getVoices().size() < VOICE_COUNT) {
			Voice voice = new Voice(VOICE_CLEFS[measure.getVoices().size()], new ArrayList<>());
			voice.fillWithRests(duration);
			measure.getVoices().add(voice);
		}
	}

	private static int totalDuration(Voice voice) {
		int total = 0;
		for(VoiceItem item:voice.getItems()) {
			total += item.getDurationCount();
		}
		return total;
	}

	/**
	 * Makes the current voice the active one in every measure, and the others
	 * inactive, so the inactive voices are drawn faded.
	 */
	private void updateActiveVoices() {
		for(Measure measure:measures) {
			ensureVoices(measure);
			List<Voice> voices = measure.getVoices();
			for(int x = 0; x < voices.size(); x++) {
				voices.get(x).setActive(x == getCurrentVoiceIndex());
			}
		}
	}

	/**
	 * Moves the cursor to the current voice at the same time as before, or
	 * creates it at the start of the score if there is no cursor yet.
	 */
	private void moveCursorToCurrentVoice() {
		if(measures.isEmpty()) {
			return;
		}

		Cursor cursor = findCursor();
		Measure measure;
		int time;

		if(cursor != null) {
			measure = cursor.getMeasure();
			time = cursor.getVoice().getStartTime(cursor);
			cursor.getVoice().removeItem(cursor);
		} else {
			measure = measures.get(0);
			time = 0;
		}

		Voice targetVoice = getCurrentVoice(measure);
		targetVoice.insertItem(new Cursor(measure, targetVoice), time);
	}
	
	public Pitch getLastPitch() {
		return lastPitch;
	}

	/**
	 * Returns the tempo of the score, in quarter notes per minute.
	 */
	public int getTempoBpm() {
		return tempoBpm;
	}

	/**
	 * Sets the tempo of the score. Values that are not positive reset it to
	 * the default tempo.
	 */
	public void setTempoBpm(int tempoBpm) {
		this.tempoBpm = (tempoBpm > 0) ? tempoBpm : DEFAULT_TEMPO_BPM;
	}
	
	public List<Measure> getMeasures() {
		return measures;
	}

	public DurationType getDurationType() {
		return selectedDurationType;
	}
	
	public void setDurationType(DurationType durationType) {
		this.selectedDurationType = durationType;
		if(hasSelectedScoreItems()) {
			updateSelectedItemsDuration();
		} else {
			this.defaultDurationType = durationType;
		}
	}

	/**
	 * Returns whether a note or rest is selected, so that duration changes apply to it
	 * rather than to the default duration.
	 */
	private boolean hasSelectedScoreItems() {
		return any(selectedItems, item -> item instanceof Note || item instanceof Rest);
	}
	
	public boolean getRest() {
		return selectedRest;
	}

	public void setRest(boolean rest) {
		this.selectedRest = rest;
	}

	public int getDots() {
		return dots;
	}
	
	public void setDots(int dots) {
		this.dots = dots;
		if(hasSelectedScoreItems()) {
			updateSelectedItemsDuration();
		} else {
			this.defaultDots = dots;
		}
	}
	
	/**
	 * Updates the duration of the selected item, shifting the next
	 * items along.
	 */
	private void updateSelectedItemsDuration() {
		Set<Selectable> selectedItems = getSelectedItems();
		
		Duration duration = getDuration();
		
		visitItems(new ItemVisitor() {
			public void visitChord(Chord chord) {
				if(any(chord.getNotes(), selectedItems::contains)) {
					chord.setDuration(duration);
					for(Note note:chord.getNotes()) {
						note.setDuration(duration);
					}
				}
			}
			
			public void visitRest(Rest rest) {
				if(selectedItems.contains(rest)) {
					rest.setDuration(getDuration());
				}
			}
		});
		
		measures.forEach(Measure::autoBeam);
	}

	public Duration getDuration() {
		return new Duration(getDurationType(), getDots());
	}

	/**
	 * Sets the selected duration to match the selected items, or the default duration
	 * when no note is selected.
	 */
	private void updateDurationFromSelection() {
		List<Note> notes = getCurrentSelectedNotes();
		if(notes.isEmpty()) {
			selectedDurationType = defaultDurationType;
			dots = defaultDots;
		} else {
			notes.forEach(note -> {
				Duration duration = note.getDuration();
				selectedDurationType = duration.getType();
				dots = duration.getDots();
			});
		}
	}
	
	/**
	 * Sets the selected pitch to match the selected items.
	 */
	private void updateLastPitchFromSelection() {
		getCurrentSelectedNotes().forEach(note -> {
			lastPitch = note.getPitch();
		});
	}
	
	/**
	 * Returns all the individual notes within the selected items.
	 */
	public List<Note> getCurrentSelectedNotes() {
		Set<Selectable> selectedItems = getSelectedItems();
		MeasureDataCache measureDataCache = new MeasureDataCache(getMeasures());
		
		Map<Integer, List<Note>> notes = new HashMap<>();
		
		visitItems(new ItemVisitor() {
			public void visitNote(Note note) {
				if(selectedItems.contains(note)) {
					int startTime = measureDataCache.getStartTime(note);
					notes.computeIfAbsent(startTime, ArrayList::new).add(note);
				}
			}
		});
		
		if(notes.size() == 1) {
			return notes.values().iterator().next();
		} else {
			return new ArrayList<>();
		}
	}
	
	/**
	 * Inserts a note by its name at the cursor location and advanced the cursor.
	 */
	public void insertNote(char name) {
		Cursor cursor = findOrCreateCursor();

		// Typing a note edits the cursor's voice, so make it the current voice
		// (the cursor is then recreated at the same time in that voice).
		int cursorVoiceIndex = cursor.getMeasure().getVoices().indexOf(cursor.getVoice());
		if(cursorVoiceIndex >= 0 && cursorVoiceIndex != getCurrentVoiceIndex()) {
			setCurrentVoiceNumber(cursorVoiceIndex + 1);
			cursor = findOrCreateCursor();
		}
		
		Voice voice = cursor.getVoice();
		
		int startTime = voice.getStartTime(cursor);
		
		Pitch pitch = voice.getPitchWithSharpsOrFlats(getNewPitch(name), cursor.getMeasure().getKeySig(), startTime);
		Note note = new Note(pitch, getDuration());
		Chord chord = new Chord(voice.getClef(), Arrays.asList(note), getDuration());
		
		voice.insertItem(chord, startTime);
		voice.removeItem(cursor);
		
		voice.insertItem(cursor, startTime + chord.getDurationCount());
		cursor.getMeasure().autoBeam();
		
		deselectAll();
		chord.getNotes().forEach(this::selectItem);
		
		fireSelectionChangedHandlers();
	}
	
	/**
	 * Adds a note by its name to the selected chords.
	 */
	public void addNoteToSelectChords(char name) {
		MeasureDataCache measureDataCache = new MeasureDataCache(measures);
		
		for(Chord chord:getSelectedChords()) {
			Voice voice = measureDataCache.getVoice(chord);
			Measure measure = measureDataCache.getMeasure(chord);
			int startTime = measureDataCache.getStartTime(chord) - measureDataCache.getMeasureStartTime(measure);
			
			Pitch pitch = voice.getPitchWithSharpsOrFlats(getNewPitch(name), measure.getKeySig(), startTime);
			Note note = new Note(pitch, chord.getDuration());
			chord.addNote(note);
			
			selectItem(note);
		}
		
		fireSelectionChangedHandlers();
	}

	/**
	 * Returns all the chords in the current selection.
	 */
	private Collection<Chord> getSelectedChords() {
		Set<Selectable> selectedItems = getSelectedItems();
		Set<Chord> selectedChords = new LinkedHashSet<>();
		visitItems(new ItemVisitor() {
			public void visitChord(Chord chord) {
				if(any(chord.getNotes(), selectedItems::contains)) {
					selectedChords.add(chord);
				}
			}
		});
		return selectedChords;
	}

	/**
	 * Returns the new pitch by its name, setting the octave to be closest to the previous pitch.
	 */
	private Pitch getNewPitch(char name) {
		Pitch newPitch = new Pitch(name, lastPitch.getOctave(), 0);
		for(int d = -1; d <= 1; d++) {
			int scaleNumber = new Pitch(name, lastPitch.getOctave() + d, 0).getScaleNumber();
			if(Math.abs(scaleNumber - lastPitch.getScaleNumber()) < Math.abs(newPitch.getScaleNumber() - lastPitch.getScaleNumber())) {
				newPitch = new Pitch(scaleNumber);
			}
		}
		return newPitch;
	}

	/**
	 * Returns the cursor in the score, or creates a new one.
	 */
	private Cursor findOrCreateCursor() {
		Cursor cursor = findCursor();
		
		if(cursor != null) {
			return cursor;
		}
		
		Measure measure = getMeasures().get(0);
		Voice voice = getCurrentVoice(measure);
	
		cursor = new Cursor(measure, voice);
		voice.insertItem(cursor, 0);
		
		return cursor;
	}

	/**
	 * Returns the cursor in the score.
	 */
	private Cursor findCursor() {
		for(Measure measure:getMeasures()) {
			for(Voice voice:measure.getVoices()) {
				for(VoiceItem item:voice.getItems()) {
					if(item instanceof Cursor) {
						return (Cursor) item;
					}
				}
			}
		}
		return null;
	}

	public void save(OutputStream outputStream) throws IOException {
		Element root = new Element("Model");
		addElement(root, "tempo", tempoBpm);
		for(Measure measure:measures) {
			measure.save(addElement(root, "measure"));
		}
		new XMLOutputter().output(root, outputStream);
	}
	
	public void load(InputStream inputStream) throws IOException, JDOMException {
		Element root = new SAXBuilder().build(inputStream).getRootElement();

		tempoBpm = DEFAULT_TEMPO_BPM;
		String tempoText = root.getChildText("tempo");
		if(tempoText != null) {
			try {
				setTempoBpm(Integer.parseInt(tempoText.trim()));
			} catch(NumberFormatException e) {
				// Keep the default tempo.
			}
		}

		measures.clear();
		for(Element measureElement:root.getChildren("measure")) {
			measures.add(new Measure(measureElement));
		}

		// Scores saved with only one voice per staff gain the other voices.
		updateActiveVoices();

		// Re-beam for each measure's time signature, so scores saved before
		// beaming followed the meter are beamed correctly when opened.
		measures.forEach(Measure::autoBeam);
	}

	/**
	 * Writes the score as a MusicXML document.
	 */
	public void saveMusicXml(OutputStream outputStream) throws IOException {
		MusicXmlIO.save(this, outputStream);
	}

	/**
	 * Replaces the score with the contents of a MusicXML document.
	 */
	public void loadMusicXml(InputStream inputStream) throws IOException, JDOMException {
		MusicXmlIO.Result result = MusicXmlIO.load(inputStream);
		measures.clear();
		measures.addAll(result.measures);
		setTempoBpm(result.tempoBpm);

		updateActiveVoices();
		measures.forEach(Measure::autoBeam);
	}

	/**
	 * Loads a score in either the internal format or MusicXML, detected from
	 * the document contents.
	 */
	public void loadScore(InputStream inputStream) throws IOException, JDOMException {
		byte[] bytes = inputStream.readAllBytes();
		int headLength = Math.min(bytes.length, 4096);
		String head = new String(bytes, 0, headLength, java.nio.charset.StandardCharsets.UTF_8);
		String stripped = head.replaceFirst("^\\uFEFF", "").stripLeading();

		if(stripped.contains("<score-partwise") || stripped.contains("<score-timewise")) {
			loadMusicXml(new java.io.ByteArrayInputStream(bytes));
		} else {
			load(new java.io.ByteArrayInputStream(bytes));
		}
	}

	/**
	 * Deletes the selected items in the current voice, optionally replacing
	 * them with rests. Selected items in other voices are left unchanged (and
	 * stay selected). Deleting a selected barline merges its measure with the
	 * following one.
	 */
	public void deleteSelection(boolean replaceWithRests) {
		deleteSelectedBarlines();

		Set<Rest> collapsableRests = new HashSet<>();
		
		visitItems(new ItemVisitor() {
			private Measure measure;
			private Voice voice;
			private Chord chord;
			private boolean currentVoice;

			public void visitMeasure(Measure measure) {
				this.measure = measure;
			}

			public void visitVoice(Voice voice) {
				this.voice = voice;
				currentVoice = measure.getVoices().indexOf(voice) == getCurrentVoiceIndex();
			}
			
			public void visitChord(Chord chord) {
				this.chord = chord;
			}
			
			public void visitRest(Rest rest) {
				if(currentVoice && selectedItems.contains(rest)) {
					if(replaceWithRests) {
						collapsableRests.add(rest);
					} else {
						voice.removeItem(rest);
					}
					deselectItem(rest);
				}
			}

			public void visitNote(Note note) {
				if(currentVoice && selectedItems.contains(note)) {
					chord.removeNote(note);
					if(chord.getNotes().isEmpty()) {
						if(replaceWithRests) {
							Rest rest = new Rest(new Duration(chord.getDurationCount()));
							voice.replaceItem(chord, rest);
							collapsableRests.add(rest);
						} else {
							voice.removeItem(chord);
						}
					}
					deselectItem(note);
				}
			}
		});
		
		// Replace multiple rests with others of the same duration.
		for(Measure measure:measures) {
			for(Voice voice:measure.getVoices()) {
				voice.collapseRests(collapsableRests);
			}
		}
		
		measures.forEach(measure -> measure.autoBeam());
	}
	
	/**
	 * Deletes the selected barlines by merging their measures with the following one.
	 */
	private void deleteSelectedBarlines() {
		Set<Barline> barlines = new LinkedHashSet<>();
		for(Selectable item:new ArrayList<>(selectedItems)) {
			if(item instanceof Barline) {
				barlines.add((Barline) item);
			}
		}

		for(Barline barline:barlines) {
			int index = measures.indexOf(barline.getMeasure());
			if(index >= 0 && index + 1 < measures.size()) {
				mergeMeasure(index);
			}
			deselectItem(barline);
		}

		// Deselect barlines whose measures have been merged away.
		for(Selectable item:new ArrayList<>(selectedItems)) {
			if(item instanceof Barline && !measures.contains(((Barline) item).getMeasure())) {
				deselectItem(item);
			}
		}
	}

	/**
	 * Merges the measure at the given index with the following measure by appending
	 * the items of each of its voices.
	 */
	private void mergeMeasure(int index) {
		Measure measure = measures.get(index);
		Measure nextMeasure = measures.get(index + 1);

		int voiceCount = Math.min(measure.getVoices().size(), nextMeasure.getVoices().size());
		for(int x = 0; x < voiceCount; x++) {
			measure.getVoices().get(x).appendItems(nextMeasure.getVoices().get(x));
		}

		measures.remove(index + 1);
	}

	/**
	 * Visit every item in the score.
	 */
	public void visitItems(ItemVisitor itemVisitor) {
		for(Measure measure:measures) {
			itemVisitor.visitMeasure(measure);
			for(Voice voice:measure.getVoices()) {
				itemVisitor.visitVoice(voice);
				for(VoiceItem item:voice.getItems()) {
					if(item instanceof Chord) {
						Chord chord = (Chord) item;
						itemVisitor.visitChord(chord);
						for(Note note:chord.getNotes()) {
							itemVisitor.visitNote((Note) note);
						}
					} else if(item instanceof Rest) {
						itemVisitor.visitRest((Rest) item);
					}
				}
			}
		}
	}
	
	public void addSelectionChangedHandler(Runnable handler) {
		selectionChangedHandlers.add(handler);
	}
	
	private void fireSelectionChangedHandlers() {
		selectionChangedHandlers.forEach(Runnable::run);
	}

	/**
	 * Shift selection up or down in pitch by a number of semitones.
	 */
	public void shiftSelectionPitch(int shiftCount) {
		visitItems(new ItemVisitor() {
			public void visitNote(Note note) {
				if(selectedItems.contains(note)) {
					if(shiftCount > 0) {
						for(int x = 0; x < shiftCount; x++) {
							note.setPitch(note.getPitch().nextSemitone());
						}
					} else {
						for(int x = 0; x < -shiftCount; x++) {
							note.setPitch(note.getPitch().prevSemitone());
						}
					}
				}
			}
		});
		
		fireSelectionChangedHandlers();
	}
	
	/**
	 * Shift selection up or down in pitch by a number of octaves.
	 */
	public void shiftSelectionOctave(int shiftCount) {
		visitItems(new ItemVisitor() {
			public void visitNote(Note note) {
				if(selectedItems.contains(note)) {
					Pitch pitch = note.getPitch();
					note.setPitch(new Pitch(pitch.getName(), pitch.getOctave() + shiftCount, pitch.getSharps()));
				}
			}
		});
		
		fireSelectionChangedHandlers();
	}

	/**
	 * Change the selected items. Use shift to expand the selection, or control to add to the selection.
	 */
	public void selectItems(List<? extends Selectable> items, boolean shift, boolean control) {
		MeasureDataCache measureDataCache = new MeasureDataCache(measures);

		// Only items in the current voice can be selected this way (barlines
		// have no voice and are always allowed). Items in other voices are
		// ignored, so a selection made by clicking or dragging only ever
		// covers the selected voice. Playback still selects items in every
		// voice through selectItemsAtTime, which does not use this method.
		List<Selectable> voiceItems = new ArrayList<>();
		for(Selectable item:items) {
			if(isInCurrentVoice(item, measureDataCache)) {
				voiceItems.add(item);
			}
		}
		items = voiceItems;

		// Deselect all if no modifier.
		if(!control && !shift) {
			deselectAll();
		}
		
		// Add to selection with control.
		if(control) {
			items.forEach(item -> {
				if(selectedItems.contains(item)) {
					deselectItem(item);
				} else {
					selectItem(item);
				}
			});
			
			fireSelectionChangedHandlers();
			updateCursorToSelection();
			
			return;
		}
		
		// Add new items to selection.
		items.forEach(item -> selectItem(item));
		
		// Expand selection with shift, staying within the voices that are
		// already selected (normally just the current voice).
		if(shift) {
			if(!selectedItems.isEmpty()) {
				// Find min and max time bounds.
				int minTime = Integer.MAX_VALUE;
				int maxTime = Integer.MIN_VALUE;
				Set<Integer> voiceIndices = new HashSet<>();
				for(Selectable item:selectedItems) {
					int voiceIndex = getVoiceIndex(item, measureDataCache);
					if(voiceIndex < 0) {
						continue;
					}
					voiceIndices.add(voiceIndex);
					int startTime = measureDataCache.getStartTime(item);
					minTime = Math.min(minTime, startTime);
					maxTime = Math.max(maxTime, startTime);
				}
				
				// Select all items between min and max time in those voices.
				for(Selectable item:getAllSelectableItems()) {
					int voiceIndex = getVoiceIndex(item, measureDataCache);
					int startTime = measureDataCache.getStartTime(item);
					if(voiceIndices.contains(voiceIndex) && startTime >= minTime && startTime <= maxTime) {
						selectItem(item);
					}
				}
			}
		}
		
		fireSelectionChangedHandlers();
		updateCursorToSelection();
	}

	/**
	 * Updates the cursor so that it is at the beginning of the current selection.
	 */
	private void updateCursorToSelection() {
		visitItems(new ItemVisitor() {
			private Cursor cursor = findCursor();
			
			private Measure measure;
			private Voice voice;
			private Chord chord;
			
			private boolean done = false;
			
			public void visitMeasure(Measure measure) {
				this.measure = measure;
			}
			
			public void visitVoice(Voice voice) {
				this.voice = voice;
			}
			
			public void visitRest(Rest rest) {
				if(selectedItems.contains(rest)) {
					visitItem(rest);
				}
			}
			
			public void visitChord(Chord chord) {
				this.chord = chord;
			}
			
			public void visitNote(Note note) {
				if(selectedItems.contains(note)) {
					visitItem(chord);
				}
			}
			
			private void visitItem(VoiceItem item) {
				if(!done) {
					if(cursor != null) {
						cursor.getVoice().removeItem(cursor);
					}
				
					cursor = new Cursor(measure, voice);
					voice.insertItemBefore(item, cursor);
					done = true;
				}
			}
		});
	}

	/**
	 * Returns whether an item is in the current voice. Barlines have no voice
	 * and are always allowed, as are items the cache does not know about.
	 */
	private boolean isInCurrentVoice(Selectable item, MeasureDataCache measureDataCache) {
		if(item instanceof Barline) {
			return true;
		}

		int voiceIndex = getVoiceIndex(item, measureDataCache);
		return voiceIndex < 0 || voiceIndex == getCurrentVoiceIndex();
	}

	/**
	 * Returns the index of an item's voice within its measure, or -1 if the
	 * item is not in a voice (for example a barline).
	 */
	private static int getVoiceIndex(Selectable item, MeasureDataCache measureDataCache) {
		Voice voice = measureDataCache.getVoice(item);
		Measure measure = measureDataCache.getMeasure(item);
		if(voice == null || measure == null) {
			return -1;
		}

		return measure.getVoices().indexOf(voice);
	}

	public void deselectAll() {
		new HashSet<>(selectedItems).forEach(item -> deselectItem(item));
	}
	
	private void selectItem(Selectable item) {
		selectedItems.add(item);
		item.setSelected(true);
	}
	
	private void deselectItem(Selectable item) {
		selectedItems.remove(item);
		item.setSelected(false);
	}
	
	/**
	 * Returns all the items that are selectable in the score.
	 */
	private Set<Selectable> getAllSelectableItems() {
		Set<Selectable> items = new HashSet<>();
		visitItems(new ItemVisitor() {
			public void visitRest(Rest rest) {
				items.add(rest);
			}
			
			public void visitNote(Note note) {
				items.add(note);
			}
		});
		return items;
	}

	/**
	 * An item copied to the clipboard, storing the voice it came from, its start time,
	 * its duration, and its notes (null for a rest).
	 */
	private static class ClipboardItem {
		private final int voiceIndex;
		private final int startTime;
		private final Duration duration;
		private final List<Note> notes;

		private ClipboardItem(int voiceIndex, int startTime, Duration duration, List<Note> notes) {
			this.voiceIndex = voiceIndex;
			this.startTime = startTime;
			this.duration = duration;
			this.notes = notes;
		}
	}

	/**
	 * Copies the selected notes and rests into the clipboard.
	 */
	public void copySelection() {
		MeasureDataCache measureDataCache = new MeasureDataCache(measures);
		Set<Selectable> selected = getSelectedItems();

		List<ClipboardItem> copied = new ArrayList<>();

		for(Measure measure:measures) {
			List<Voice> voices = measure.getVoices();
			for(int voiceIndex = 0; voiceIndex < voices.size(); voiceIndex++) {
				for(VoiceItem item:voices.get(voiceIndex).getItems()) {
					if(item instanceof Chord) {
						Chord chord = (Chord) item;
						if(any(chord.getNotes(), selected::contains)) {
							copied.add(new ClipboardItem(voiceIndex, measureDataCache.getStartTime(chord), chord.getDuration(), chord.getNotes()));
						}
					} else if(item instanceof Rest && selected.contains(item)) {
						copied.add(new ClipboardItem(voiceIndex, measureDataCache.getStartTime(item), ((Rest) item).getDuration(), null));
					}
				}
			}
		}

		clipboard.clear();
		clipboard.addAll(copied);
	}

	/**
	 * Returns whether there is anything in the clipboard.
	 */
	public boolean canPaste() {
		return !clipboard.isEmpty();
	}

	/**
	 * Pastes the clipboard items at the cursor, keeping their relative times and voices.
	 */
	public void paste() {
		if(clipboard.isEmpty()) {
			return;
		}

		Cursor cursor = findOrCreateCursor();
		int measureIndex = measures.indexOf(cursor.getMeasure());
		ensureVoices(measures.get(measureIndex));
		int anchorTime = cursor.getVoice().getStartTime(cursor);

		int firstTime = clipboard.stream().mapToInt(item -> item.startTime).min().getAsInt();

		for(ClipboardItem copied:clipboard) {
			List<Voice> voices = measures.get(measureIndex).getVoices();
			if(copied.voiceIndex >= voices.size()) {
				continue;
			}

			Voice voice = voices.get(copied.voiceIndex);

			VoiceItem item;
			if(copied.notes == null) {
				item = new Rest(copied.duration);
			} else {
				List<Note> notes = new ArrayList<>();
				for(Note note:copied.notes) {
					notes.add(new Note(note.getPitch(), note.getDuration()));
				}
				item = new Chord(voice.getClef(), notes, copied.duration);
			}

			voice.insertItem(item, anchorTime + copied.startTime - firstTime);
		}

		measures.forEach(Measure::autoBeam);
	}

	/**
	 * Moves an item to a position in a voice, which may belong to another measure,
	 * shifting the other items in that voice.
	 */
	public void moveItem(VoiceItem item, Measure targetMeasure, Voice targetVoice, int position) {
		moveItems(Arrays.asList(item), targetMeasure, targetVoice, position);
	}

	/**
	 * Moves items as a block to a position in a voice, which may belong to another
	 * measure, shifting the other items in that voice. The items keep their order.
	 */
	public void moveItems(List<VoiceItem> items, Measure targetMeasure, Voice targetVoice, int position) {
		MeasureDataCache measureDataCache = new MeasureDataCache(measures);

		Set<Measure> affectedMeasures = new LinkedHashSet<>();
		affectedMeasures.add(targetMeasure);

		for(VoiceItem item:items) {
			affectedMeasures.add(measureDataCache.getMeasure(item));
			measureDataCache.getVoice(item).removeItem(item);
		}

		int index = position;
		for(VoiceItem item:items) {
			targetVoice.insertItemAt(item, index++);

			// Keep the chord drawn with the clef of its new voice.
			if(item instanceof Chord) {
				((Chord) item).setClef(targetVoice.getClef());
			}
		}

		affectedMeasures.forEach(Measure::autoBeam);
	}

	/**
	 * Adds rests to each voice that is shorter than its measure, so that all the
	 * voices of a measure have the length of its time signature.
	 */
	public void fillRests() {
		for(Measure measure:measures) {
			int duration = measure.getTimeSig().getDurationCount();
			for(Voice voice:measure.getVoices()) {
				voice.fillWithRests(duration);
			}
		}
	}

	/**
	 * Adds a new measure at the end of the score, with the time and key
	 * signatures of the last measure and rests filling its voices. Returns
	 * whether a measure was added.
	 */
	public boolean addBar() {
		if(measures.isEmpty()) {
			return false;
		}

		Measure lastMeasure = measures.get(measures.size() - 1);
		Measure measure = new Measure(new ArrayList<>(), lastMeasure.getTimeSig(), lastMeasure.getKeySig());
		measures.add(measure);
		ensureVoices(measure);
		updateActiveVoices();

		return true;
	}

	/**
	 * Removes the last measure of the score, clearing the selection first.
	 * The score always keeps at least one measure. Returns whether a measure
	 * was removed.
	 */
	public boolean removeLastBar() {
		if(measures.size() <= 1) {
			return false;
		}

		deselectAll();
		measures.remove(measures.size() - 1);

		return true;
	}

	/**
	 * Returns whether there is a cursor at which a barline could be inserted.
	 */
	public boolean canInsertBarline() {
		return findCursor() != null;
	}

	/**
	 * Splits the measure containing the cursor in two at the cursor position,
	 * inserting a barline between them.
	 */
	public void insertBarline() {
		Cursor cursor = findCursor();
		if(cursor == null) {
			return;
		}

		Measure measure = cursor.getMeasure();
		int measureIndex = measures.indexOf(measure);
		if(measureIndex < 0) {
			return;
		}
		ensureVoices(measure);

		int splitTime = cursor.getVoice().getStartTime(cursor);

		Measure newMeasure = new Measure(new ArrayList<>(), measure.getTimeSig(), measure.getKeySig());

		for(Voice voice:measure.getVoices()) {
			Voice newVoice = new Voice(voice.getClef(), new ArrayList<>());

			// Move every item that starts at or after the split to the new measure.
			int time = 0;
			List<VoiceItem> movedItems = new ArrayList<>();
			for(VoiceItem item:voice.getItems()) {
				int startTime = time;
				time += item.getDurationCount();
				if(startTime >= splitTime) {
					movedItems.add(item);
				}
			}

			for(VoiceItem item:movedItems) {
				voice.removeItem(item);
				if(item instanceof Cursor) {
					// Recreate the cursor, so it points at the voice it is now in.
					newVoice.appendItem(new Cursor(newMeasure, newVoice));
				} else {
					newVoice.appendItem(item);
				}
			}

			newMeasure.getVoices().add(newVoice);
		}

		measures.add(measureIndex + 1, newMeasure);
		ensureVoices(newMeasure);
		updateActiveVoices();
		measure.autoBeam();
		newMeasure.autoBeam();
	}

	/**
	 * Selects the previous item in time to the current selection.
	 */
	public void selectPrev(boolean shift, boolean control) {
		selectPrevNext(-1, shift, control);
	}
	
	/**
	 * Selects the next item in time to the current selection.
	 */
	public void selectNext(boolean shift, boolean control) {
		selectPrevNext(1, shift, control);
	}
	
	/**
	 * Selects either the previous or next item in time to the current selection.
	 * Where d is 1 for next, or -1 for previous.
	 */
	private void selectPrevNext(int d, boolean shift, boolean control) {
		MeasureDataCache measureDataCache = new MeasureDataCache(measures);
		
		VoiceItem selectedItem = null;
		
		// Ignore selected items that don't have a time, such as barlines.
		Selectable startSelectable = maxBy(
			filter(selectedItems, item -> item instanceof Note || item instanceof Rest),
			item -> measureDataCache.getStartTime(item) * d
		);
		
		// Find the first selected item.
		if(startSelectable instanceof Note) {
			selectedItem = measureDataCache.getChord((Note) startSelectable);
		} else if(startSelectable instanceof Rest) {
			selectedItem = (Rest) startSelectable;
		}
		
		if(selectedItem != null) {
			Measure measure = measureDataCache.getMeasure(selectedItem);
			Voice voice = measureDataCache.getVoice(selectedItem);
			
			int measureIndex = measures.indexOf(measure);
			int voiceIndex = measure.getVoices().indexOf(voice);
			int itemIndex = voice.getItems().indexOf(selectedItem);

			// Navigating selects in this voice, so make it the current voice.
			if(voiceIndex >= 0 && voiceIndex != getCurrentVoiceIndex()) {
				setCurrentVoiceNumber(voiceIndex + 1);
			}
			
			// Search for the next item beside the selected item.
			while(measureIndex >= 0 && measureIndex < measures.size()) {
				List<VoiceItem> items = voice.getItems();
				
				while(itemIndex + d >= 0 && itemIndex + d < items.size()) {
					itemIndex += d;
					if(items.get(itemIndex) instanceof Chord) {
						selectItems(((Chord) items.get(itemIndex)).getNotes(), shift, control);
						return;
					} else if(items.get(itemIndex) instanceof Rest) {
						selectItems(Arrays.asList((Rest) items.get(itemIndex)), shift, control);
						return;
					}
				}
				
				measureIndex += d;
				
				// Try next measure.
				if(measureIndex >= 0 && measureIndex < measures.size()) {
					measure = measures.get(measureIndex);
					voice = measure.getVoices().get(voiceIndex);
					itemIndex = (d < 0) ? voice.getItems().size() : -1;
				}
			}
		}
	}
	
	public Set<Selectable> getSelectedItems() {
		return new HashSet<>(selectedItems);
	}

	/**
	 * Returns the start time, from the beginning of the score, of the earliest
	 * selected note or rest, or zero if nothing with a start time is selected.
	 * Playback starts at this time, so the score plays from the selection.
	 */
	public int getSelectionStartTime() {
		MeasureDataCache measureDataCache = new MeasureDataCache(measures);

		int startTime = Integer.MAX_VALUE;
		for(Selectable item:selectedItems) {
			if(item instanceof Note || item instanceof Rest) {
				Integer itemStartTime = measureDataCache.getStartTime(item);
				if(itemStartTime != null) {
					startTime = Math.min(startTime, itemStartTime);
				}
			}
		}

		return (startTime == Integer.MAX_VALUE) ? 0 : startTime;
	}

	/**
	 * Selects every note chord and rest starting at the given time, in every voice.
	 * This is used by playback to advance the selection as the score plays.
	 *
	 * Unlike selecting items by clicking, this does not fire the selection changed
	 * handlers, so advancing during playback does not trigger note previews.
	 */
	public void selectItemsAtTime(int time) {
		deselectAll();

		MeasureDataCache measureDataCache = new MeasureDataCache(measures);

		for(Measure measure:measures) {
			for(Voice voice:measure.getVoices()) {
				for(VoiceItem item:voice.getItems()) {
					Integer startTime = measureDataCache.getStartTime(item);
					if(startTime == null || startTime != time) {
						continue;
					}

					if(item instanceof Chord) {
						((Chord) item).getNotes().forEach(this::selectItem);
					} else if(item instanceof Rest) {
						selectItem((Rest) item);
					}
				}
			}
		}

		updateCursorToSelection();
	}
}