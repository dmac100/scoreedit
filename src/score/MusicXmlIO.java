package score;

import static util.XmlUtil.addElement;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jdom2.DocType;
import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.JDOMException;
import org.jdom2.input.SAXBuilder;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

import score.Duration.DurationType;
import score.MeasureAccidentals.Accidental;

/**
 * Reads and writes MusicXML (partwise, uncompressed). The score is written as
 * a single piano part on two staves. MusicXML voices are numbered globally
 * across the part in the model's voice order: treble upper is voice 1 on
 * staff 1, bass upper is voice 2 on staff 2, treble lower is voice 3 on
 * staff 1 and bass lower is voice 4 on staff 2. On import, voices are matched
 * by staff and by their order of appearance within each staff, so files from
 * other notation software (which may number voices per staff) also map onto
 * the model's voices. Ties and tuplets have no equivalent in the model:
 * tied notes import as separate notes (rearticulated) and durations are
 * rounded to the nearest representable duration.
 */
public class MusicXmlIO {
	/** MusicXML divisions per quarter note. A quarter note is 8 internal
	 * duration counts, so exported durations are counts times DIVISIONS / 8. */
	private static final int DIVISIONS = 32;

	/** The result of reading a MusicXML document: its measures and tempo. */
	public static class Result {
		public final List<Measure> measures;
		public final int tempoBpm;

		private Result(List<Measure> measures, int tempoBpm) {
			this.measures = measures;
			this.tempoBpm = tempoBpm;
		}
	}

	private MusicXmlIO() {
	}

	/**
	 * Writes the model as a MusicXML score-partwise document.
	 */
	public static void save(Model model, OutputStream outputStream) throws IOException {
		Element root = new Element("score-partwise");
		root.setAttribute("version", "3.1");

		Element partList = addElement(root, "part-list");
		Element scorePart = addElement(partList, "score-part");
		scorePart.setAttribute("id", "P1");
		addElement(scorePart, "part-name", "Piano");

		Element part = addElement(root, "part");
		part.setAttribute("id", "P1");

		List<Measure> measures = model.getMeasures();
		for(int measureIndex = 0; measureIndex < measures.size(); measureIndex++) {
			part.addContent(exportMeasure(measures.get(measureIndex), measures, measureIndex, model.getTempoBpm()));
		}

		Document document = new Document(root, new DocType("score-partwise",
			"-//Recordare//DTD MusicXML 3.1 Partwise//EN", "http://www.musicxml.org/dtds/partwise.dtd"));
		new XMLOutputter(Format.getPrettyFormat().setEncoding("UTF-8")).output(document, outputStream);
	}

	private static Element exportMeasure(Measure measure, List<Measure> measures, int measureIndex, int tempoBpm) {
		Element measureElement = new Element("measure");
		measureElement.setAttribute("number", Integer.toString(measureIndex + 1));

		boolean first = measureIndex == 0;
		Measure previous = first ? null : measures.get(measureIndex - 1);
		boolean keyChanged = first || !measure.getKeySig().equals(previous.getKeySig());
		boolean timeChanged = first || !measure.getTimeSig().equals(previous.getTimeSig());

		if(first || keyChanged || timeChanged) {
			Element attributes = addElement(measureElement, "attributes");
			if(first) {
				addElement(attributes, "divisions", DIVISIONS);
			}
			if(keyChanged) {
				Element key = addElement(attributes, "key");
				addElement(key, "fifths", measure.getKeySig().getFifths());
			}
			if(timeChanged) {
				Element time = addElement(attributes, "time");
				addElement(time, "beats", measure.getTimeSig().getUpperCount());
				addElement(time, "beat-type", measure.getTimeSig().getLowerCount());
			}
			if(first) {
				addElement(attributes, "staves", 2);
				addClef(attributes, 1, "G", 2);
				addClef(attributes, 2, "F", 4);
			}
		}

		if(first) {
			Element direction = addElement(measureElement, "direction");
			direction.setAttribute("placement", "above");
			Element directionType = addElement(direction, "direction-type");
			Element metronome = addElement(directionType, "metronome");
			addElement(metronome, "beat-unit", "quarter");
			addElement(metronome, "per-minute", tempoBpm);
			Element sound = addElement(direction, "sound");
			sound.setAttribute("tempo", Integer.toString(tempoBpm));
		}

		List<Voice> voices = measure.getVoices();
		for(int voiceIndex = 0; voiceIndex < voices.size(); voiceIndex++) {
			Voice voice = voices.get(voiceIndex);

			if(voiceIndex > 0) {
				int previousDuration = totalDuration(voices.get(voiceIndex - 1));
				if(previousDuration > 0) {
					Element backup = addElement(measureElement, "backup");
					addElement(backup, "duration", toMusicXmlDuration(previousDuration));
				}
			}

			exportVoice(measureElement, measure, voice, voiceIndex + 1);
		}

		if(measureIndex == measures.size() - 1) {
			Element barline = addElement(measureElement, "barline");
			barline.setAttribute("location", "right");
			addElement(barline, "bar-style", "light-heavy");
		}

		return measureElement;
	}

	private static void addClef(Element attributes, int staff, String sign, int line) {
		Element clef = addElement(attributes, "clef");
		clef.setAttribute("number", Integer.toString(staff));
		addElement(clef, "sign", sign);
		addElement(clef, "line", line);
	}

	private static int totalDuration(Voice voice) {
		int total = 0;
		for(VoiceItem item:voice.getItems()) {
			total += item.getDurationCount();
		}
		return total;
	}

	private static void exportVoice(Element measureElement, Measure measure, Voice voice, int voiceNumber) {
		int staff = (voice.getClef() == Clef.BASS) ? 2 : 1;
		Map<Chord, List<String>> beamTexts = calculateBeamTexts(voice);
		MeasureAccidentals accidentals = new MeasureAccidentals(measure.getKeySig());

		for(VoiceItem item:voice.getItems()) {
			if(item instanceof Chord) {
				exportChord(measureElement, (Chord) item, voice, voiceNumber, staff, accidentals, beamTexts.get(item));
			} else if(item instanceof Rest) {
				exportRest(measureElement, (Rest) item, voiceNumber, staff);
			}
			// Cursors and other items are not exported.
		}
	}

	private static void exportChord(Element measureElement, Chord chord, Voice voice, int voiceNumber, int staff,
			MeasureAccidentals accidentals, List<String> beamTexts) {
		List<Note> notes = chord.getNotes();
		List<String> accidentalTexts = new ArrayList<>();
		for(Note note:notes) {
			accidentalTexts.add(getAccidentalText(accidentals.getAccidental(note.getPitch())));
		}

		for(int x = 0; x < notes.size(); x++) {
			Note note = notes.get(x);
			Element noteElement = addElement(measureElement, "note");

			if(x > 0) {
				noteElement.addContent(new Element("chord"));
			}

			Element pitch = addElement(noteElement, "pitch");
			addElement(pitch, "step", String.valueOf(note.getPitch().getName()));
			if(note.getPitch().getSharps() != 0) {
				addElement(pitch, "alter", note.getPitch().getSharps());
			}
			addElement(pitch, "octave", note.getPitch().getOctave());

			addElement(noteElement, "duration", toMusicXmlDuration(chord.getDurationCount()));
			addElement(noteElement, "voice", voiceNumber);
			addElement(noteElement, "type", getTypeText(chord.getDuration().getType()));
			for(int dot = 0; dot < chord.getDuration().getDots(); dot++) {
				noteElement.addContent(new Element("dot"));
			}
			if(accidentalTexts.get(x) != null) {
				addElement(noteElement, "accidental", accidentalTexts.get(x));
			}
			String stem = getStemText(chord, voice.getClef());
			if(stem != null) {
				addElement(noteElement, "stem", stem);
			}
			addElement(noteElement, "staff", staff);

			if(x == 0 && beamTexts != null) {
				for(int level = 0; level < beamTexts.size(); level++) {
					if(beamTexts.get(level) != null) {
						Element beam = addElement(noteElement, "beam", beamTexts.get(level));
						beam.setAttribute("number", Integer.toString(level + 1));
					}
				}
			}
		}

		chord.setAccidentals(accidentals);
	}

	private static void exportRest(Element measureElement, Rest rest, int voiceNumber, int staff) {
		Element noteElement = addElement(measureElement, "note");
		noteElement.addContent(new Element("rest"));
		addElement(noteElement, "duration", toMusicXmlDuration(rest.getDurationCount()));
		addElement(noteElement, "voice", voiceNumber);
		addElement(noteElement, "type", getTypeText(rest.getDuration().getType()));
		for(int dot = 0; dot < rest.getDuration().getDots(); dot++) {
			noteElement.addContent(new Element("dot"));
		}
		addElement(noteElement, "staff", staff);
	}

	private static String getTypeText(DurationType type) {
		switch(type) {
			case WHOLE: return "whole";
			case HALF: return "half";
			case QUARTER: return "quarter";
			case EIGHTH: return "eighth";
			case SIXTEENTH: return "16th";
			case THIRTYSECOND: return "32nd";
			default: throw new IllegalArgumentException("Unknown duration type: " + type);
		}
	}

	private static String getAccidentalText(Accidental accidental) {
		switch(accidental) {
			case NATURAL: return "natural";
			case SHARP: return "sharp";
			case FLAT: return "flat";
			case DOUBLESHARP: return "double-sharp";
			case DOUBLEFLAT: return "flat-flat";
			default: return null;
		}
	}

	private static String getStemText(Chord chord, Clef clef) {
		if(chord.getDuration().getType() == DurationType.WHOLE) {
			return null;
		}

		int downCount = 0;
		for(Note note:chord.getNotes()) {
			if(note.getScaleNumber() - clef.getLowScaleNumber() > 5) {
				downCount++;
			} else {
				downCount--;
			}
		}

		return (downCount > 0) ? "down" : "up";
	}

	/**
	 * Returns the beam text for each level of each beamed chord in a voice.
	 * A level runs in full between chords that both need it; a chord alone at
	 * a level within its group gets a hook (forwards, or backwards at the end
	 * of the group).
	 */
	private static Map<Chord, List<String>> calculateBeamTexts(Voice voice) {
		Map<Chord, List<String>> beamTexts = new HashMap<>();

		List<Chord> group = new ArrayList<>();
		Beam groupBeam = null;
		for(VoiceItem item:voice.getItems()) {
			Beam beam = (item instanceof Chord) ? ((Chord) item).getBeam() : null;
			if(beam == null || beam != groupBeam) {
				assignBeamTexts(group, beamTexts);
				group.clear();
				groupBeam = beam;
			}
			if(beam != null) {
				group.add((Chord) item);
			}
		}
		assignBeamTexts(group, beamTexts);

		return beamTexts;
	}

	private static void assignBeamTexts(List<Chord> group, Map<Chord, List<String>> beamTexts) {
		if(group.size() < 2) {
			return;
		}

		int[] levels = new int[group.size()];
		int maxLevels = 0;
		for(int x = 0; x < group.size(); x++) {
			levels[x] = getBeamLevelCount(group.get(x).getDuration().getType());
			maxLevels = Math.max(maxLevels, levels[x]);
		}

		for(Chord chord:group) {
			beamTexts.put(chord, new ArrayList<>(Collections.nCopies(maxLevels, null)));
		}

		for(int level = 1; level <= maxLevels; level++) {
			int x = 0;
			while(x < group.size()) {
				if(levels[x] < level) {
					x++;
					continue;
				}

				int start = x;
				while(x < group.size() && levels[x] >= level) {
					x++;
				}
				int end = x - 1;

				if(start == end) {
					String text = (end == group.size() - 1) ? "backward hook" : "forward hook";
					beamTexts.get(group.get(start)).set(level - 1, text);
				} else {
					for(int k = start; k <= end; k++) {
						String text = (k == start) ? "begin" : (k == end) ? "end" : "continue";
						beamTexts.get(group.get(k)).set(level - 1, text);
					}
				}
			}
		}
	}

	private static int getBeamLevelCount(DurationType type) {
		switch(type) {
			case EIGHTH: return 1;
			case SIXTEENTH: return 2;
			case THIRTYSECOND: return 3;
			default: return 0;
		}
	}

	/**
	 * Reads a MusicXML partwise document and returns its measures and tempo.
	 * Only the first part is read, and the first metronome tempo found (or the
	 * default tempo if there is none) is used, since scores have one tempo.
	 */
	public static Result load(InputStream inputStream) throws IOException, JDOMException {
		// Strip the DOCTYPE so the parser never tries to fetch the external
		// MusicXML DTD.
		byte[] bytes = stripDoctype(inputStream.readAllBytes());
		SAXBuilder saxBuilder = new SAXBuilder();
		saxBuilder.setExpandEntities(false);
		Element root = saxBuilder.build(new ByteArrayInputStream(bytes)).getRootElement();

		if(root.getName().equals("score-timewise")) {
			throw new JDOMException("Only partwise MusicXML is supported");
		}
		if(!root.getName().equals("score-partwise")) {
			throw new JDOMException("Not a MusicXML score-partwise document");
		}

		Element part = root.getChild("part");
		if(part == null) {
			throw new JDOMException("MusicXML document has no part");
		}

		List<Measure> measures = new ArrayList<>();
		int divisions = 1;
		int fifths = 0;
		int tempoBpm = Model.DEFAULT_TEMPO_BPM;
		boolean foundTempo = false;
		TimeSig timeSig = new TimeSig(4, 4);
		Map<Integer, Clef> staffClefs = new HashMap<>();
		staffClefs.put(1, Clef.TREBLE);
		staffClefs.put(2, Clef.BASS);

		for(Element measureElement:part.getChildren("measure")) {
			int measureFifths = fifths;
			TimeSig measureTimeSig = timeSig;
			boolean seenNote = false;

			Map<String, VoiceBuilder> builders = new LinkedHashMap<>();
			VoiceBuilder lastBuilder = null;

			for(Element child:measureElement.getChildren()) {
				String name = child.getName();

				if(name.equals("attributes")) {
					Integer newDivisions = parseInt(child.getChildText("divisions"));
					if(newDivisions != null && newDivisions > 0) {
						divisions = newDivisions;
					}

					Element key = child.getChild("key");
					if(key != null) {
						Integer newFifths = parseInt(key.getChildText("fifths"));
						if(newFifths != null) {
							fifths = newFifths;
						}
					}

					Element time = child.getChild("time");
					if(time != null) {
						Integer beats = parseInt(firstToken(time.getChildText("beats")));
						Integer beatType = parseInt(firstToken(time.getChildText("beat-type")));
						if(beats != null && beatType != null && beats > 0 && beatType > 0) {
							timeSig = new TimeSig(beats, beatType);
						}
					}

					for(Element clefElement:child.getChildren("clef")) {
						int staff = parseIntOrDefault(clefElement.getAttributeValue("number"), 1);
						String sign = clefElement.getChildText("sign");
						staffClefs.put(staff, "F".equals(sign) ? Clef.BASS : Clef.TREBLE);
					}

					if(!seenNote) {
						measureFifths = fifths;
						measureTimeSig = timeSig;
					}
				} else if(name.equals("note")) {
					seenNote = true;
					lastBuilder = readNote(child, builders, staffClefs, divisions);
				} else if(name.equals("backup")) {
					builders.values().forEach(builder -> {
						builder.lastChords.clear();
						builder.currentBeam = null;
					});
				} else if(name.equals("direction") && !foundTempo) {
					Integer tempo = parseTempo(child);
					if(tempo != null) {
						tempoBpm = tempo;
						foundTempo = true;
					}
				} else if(name.equals("forward") && lastBuilder != null) {
					Integer duration = parseInt(child.getChildText("duration"));
					if(duration != null) {
						addRest(lastBuilder, toInternalDuration(duration, divisions));
						lastBuilder.lastChords.clear();
						lastBuilder.currentBeam = null;
					}
				}
				// Other elements (harmony, print, ...) are ignored.
			}

			List<Voice> voices = new ArrayList<>();
			for(VoiceBuilder builder:builders.values()) {
				voices.add(new Voice(builder.clef, builder.items));
			}

			measures.add(new Measure(voices, measureTimeSig, new KeySig(measureFifths)));
		}

		return new Result(measures, tempoBpm);
	}

	/**
	 * Returns the tempo in quarter notes per minute from a direction element,
	 * from its metronome mark if present, else from a sound tempo attribute.
	 * Metronome marks in other beat units are converted to quarters.
	 */
	private static Integer parseTempo(Element direction) {
		Element metronome = direction.getChild("direction-type");
		if(metronome != null) {
			metronome = metronome.getChild("metronome");
		}
		if(metronome != null) {
			Integer perMinute = parseInt(metronome.getChildText("per-minute"));
			String beatUnit = metronome.getChildText("beat-unit");
			if(perMinute != null && perMinute > 0 && beatUnit != null) {
				// Convert the metronome unit to quarter notes per minute.
				switch(beatUnit.trim()) {
					case "whole": return perMinute * 4;
					case "half": return perMinute * 2;
					case "eighth": return (int) Math.round(perMinute / 2.0);
					case "16th": return (int) Math.round(perMinute / 4.0);
					default: return perMinute;
				}
			}
		}

		Element sound = direction.getChild("sound");
		if(sound != null) {
			Integer tempo = parseInt(sound.getAttributeValue("tempo"));
			if(tempo != null && tempo > 0) {
				return tempo;
			}
		}

		return null;
	}

	/** A voice being built up while importing one measure. */
	private static class VoiceBuilder {
		private final Clef clef;
		private final List<VoiceItem> items = new ArrayList<>();
		private final List<Chord> lastChords = new ArrayList<>();
		private Beam currentBeam;

		private VoiceBuilder(Clef clef) {
			this.clef = clef;
		}
	}

	private static VoiceBuilder readNote(Element noteElement, Map<String, VoiceBuilder> builders,
			Map<Integer, Clef> staffClefs, int divisions) {
		if(noteElement.getChild("grace") != null || noteElement.getChild("cue") != null) {
			return null;
		}

		Integer durationValue = parseInt(noteElement.getChildText("duration"));
		if(durationValue == null) {
			return null;
		}
		int durationCount = toInternalDuration(durationValue, divisions);

		int staff = parseIntOrDefault(noteElement.getChildText("staff"), 1);
		String voice = noteElement.getChildText("voice");
		if(voice == null) {
			voice = "1";
		}

		String key = staff + ":" + voice;
		VoiceBuilder builder = builders.computeIfAbsent(key,
			k -> new VoiceBuilder(staffClefs.getOrDefault(staff, Clef.TREBLE)));

		if(noteElement.getChild("rest") != null) {
			addRest(builder, durationCount);
			builder.lastChords.clear();
			builder.currentBeam = null;
			return builder;
		}

		Element pitchElement = noteElement.getChild("pitch");
		if(pitchElement == null) {
			return builder;
		}

		String step = pitchElement.getChildText("step");
		Integer octave = parseInt(pitchElement.getChildText("octave"));
		if(step == null || step.isEmpty() || octave == null) {
			return builder;
		}
		int alter = (int) Math.round(parseDoubleOrDefault(pitchElement.getChildText("alter"), 0));

		boolean isChordNote = noteElement.getChild("chord") != null;
		List<Chord> targetChords;
		if(isChordNote && !builder.lastChords.isEmpty()) {
			targetChords = builder.lastChords;
			for(Chord chord:targetChords) {
				chord.addNote(new Note(new Pitch(step.charAt(0), octave, alter), chord.getDuration()));
			}
		} else {
			targetChords = new ArrayList<>();
			for(Duration duration:decomposeDuration(durationCount)) {
				Chord chord = new Chord(builder.clef,
					Collections.singletonList(new Note(new Pitch(step.charAt(0), octave, alter), duration)), duration);
				builder.items.add(chord);
				targetChords.add(chord);
			}
			builder.lastChords.clear();
			builder.lastChords.addAll(targetChords);
		}

		String beamText = getBeamText(noteElement, 1);
		if(beamText != null && !targetChords.isEmpty()) {
			if(beamText.equals("begin")) {
				builder.currentBeam = new Beam();
			} else if(builder.currentBeam == null) {
				builder.currentBeam = new Beam();
			}
			for(Chord chord:targetChords) {
				chord.setBeam(builder.currentBeam);
			}
			if(beamText.equals("end")) {
				builder.currentBeam = null;
			}
		}

		return builder;
	}

	private static String getBeamText(Element noteElement, int level) {
		for(Element beam:noteElement.getChildren("beam")) {
			String number = beam.getAttributeValue("number");
			int beamLevel = parseIntOrDefault(number, 1);
			if(beamLevel == level) {
				return beam.getText();
			}
		}
		return null;
	}

	private static void addRest(VoiceBuilder builder, int durationCount) {
		for(Duration duration:decomposeDuration(durationCount)) {
			builder.items.add(new Rest(duration));
		}
	}

	/**
	 * Splits a duration count into representable durations, largest first.
	 */
	static List<Duration> decomposeDuration(int durationCount) {
		int[] values = { 48, 32, 24, 16, 12, 8, 6, 4, 3, 2, 1 };
		List<Duration> durations = new ArrayList<>();

		int remaining = Math.max(1, durationCount);
		while(remaining > 0) {
			for(int value:values) {
				if(value <= remaining) {
					durations.add(new Duration(value));
					remaining -= value;
					break;
				}
			}
		}

		return durations;
	}

	private static int toMusicXmlDuration(int durationCount) {
		return durationCount * DIVISIONS / 8;
	}

	private static int toInternalDuration(int duration, int divisions) {
		// A quarter note is DIVISIONS duration units in MusicXML and 8 counts internally.
		return Math.max(1, (int) Math.round(duration * 8.0 / divisions));
	}

	private static Integer parseInt(String text) {
		if(text == null) {
			return null;
		}
		try {
			return Integer.parseInt(text.trim());
		} catch(NumberFormatException e) {
			return null;
		}
	}

	private static int parseIntOrDefault(String text, int defaultValue) {
		Integer value = parseInt(text);
		return (value == null) ? defaultValue : value;
	}

	private static double parseDoubleOrDefault(String text, double defaultValue) {
		if(text == null) {
			return defaultValue;
		}
		try {
			return Double.parseDouble(text.trim());
		} catch(NumberFormatException e) {
			return defaultValue;
		}
	}

	private static String firstToken(String text) {
		if(text == null) {
			return null;
		}
		String trimmed = text.trim();
		int plus = trimmed.indexOf('+');
		return (plus < 0) ? trimmed : trimmed.substring(0, plus);
	}

	/**
	 * Removes any DOCTYPE declaration from a document's bytes, so parsing
	 * never requires fetching the external MusicXML DTD. Decoding as
	 * ISO-8859-1 keeps byte positions aligned with the original bytes.
	 */
	private static byte[] stripDoctype(byte[] bytes) {
		String text = new String(bytes, StandardCharsets.ISO_8859_1);
		int start = text.indexOf("<!DOCTYPE");
		if(start < 0) {
			return bytes;
		}

		int end = start;
		int bracketDepth = 0;
		while(end < text.length()) {
			char c = text.charAt(end);
			if(c == '[') {
				bracketDepth++;
			} else if(c == ']') {
				bracketDepth--;
			} else if(c == '>' && bracketDepth <= 0) {
				break;
			}
			end++;
		}
		if(end >= text.length()) {
			return bytes;
		}

		String stripped = text.substring(0, start) + text.substring(end + 1);
		return stripped.getBytes(StandardCharsets.ISO_8859_1);
	}
}
