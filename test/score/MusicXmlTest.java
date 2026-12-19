package score;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static score.Duration.DurationType.EIGHTH;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class MusicXmlTest {
	@Test
	public void roundTripPreservesVoicesPitchesDurationsAndBeams() throws Exception {
		Model model = new Model();
		model.getMeasures().subList(2, model.getMeasures().size()).clear();

		Measure first = model.getMeasures().get(0);
		Voice treble = first.getVoices().get(0);
		treble.insertItem(chord(4, "C4", "E4"), 0);
		treble.insertItem(chord(4, "D4"), 4);
		treble.insertItem(chord(2, "E4"), 8);
		treble.insertItem(chord(2, "F4"), 10);
		treble.insertItem(chord(4, "G4"), 12);
		treble.insertItem(chord(8, "A4"), 16);

		Voice bass = first.getVoices().get(1);
		bass.insertItem(chord(16, "C3"), 0);
		bass.insertItem(chord(16, "G2"), 16);

		Voice trebleLower = first.getVoices().get(2);
		trebleLower.insertItem(chord(16, "B3"), 0);
		trebleLower.insertItem(chord(8, "D4"), 16);
		first.autoBeam();

		Measure second = model.getMeasures().get(1);
		second.setKeySig(new KeySig(2));
		second.setTimeSig(new TimeSig(3, 4));
		second.getVoices().get(0).insertItem(chord(24, "F#4"), 0);

		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		model.saveMusicXml(outputStream);
		String xml = outputStream.toString(StandardCharsets.UTF_8);

		assertTrue(xml.contains("<score-partwise"));
		assertTrue(xml.contains("<fifths>2</fifths>"));
		assertTrue(xml.contains("<beats>3</beats>"));
		assertTrue(xml.contains("light-heavy"));
		// With 32 divisions per quarter, an eighth is 16 and a quarter is 32.
		assertTrue(xml.contains("<duration>16</duration>"));
		assertTrue(xml.contains("<duration>32</duration>"));

		Model loaded = new Model();
		loaded.loadMusicXml(new ByteArrayInputStream(outputStream.toByteArray()));

		assertEquals(2, loaded.getMeasures().size());
		Measure loadedFirst = loaded.getMeasures().get(0);
		Measure loadedSecond = loaded.getMeasures().get(1);
		assertEquals(4, loadedFirst.getTimeSig().getUpperCount());
		assertEquals(0, loadedFirst.getKeySig().getFifths());
		assertEquals(3, loadedSecond.getTimeSig().getUpperCount());
		assertEquals(2, loadedSecond.getKeySig().getFifths());

		assertEquals(4, loadedFirst.getVoices().size());
		assertEquals(Clef.TREBLE, loadedFirst.getVoices().get(0).getClef());
		assertEquals(Clef.BASS, loadedFirst.getVoices().get(1).getClef());
		assertEquals(Clef.TREBLE, loadedFirst.getVoices().get(2).getClef());
		assertEquals(Clef.BASS, loadedFirst.getVoices().get(3).getClef());

		List<Chord> chords = chordsOf(loadedFirst.getVoices().get(0));
		assertEquals(6, chords.size());
		assertEquals(2, chords.get(0).getNotes().size());
		assertEquals(new Pitch("C4"), chords.get(0).getNotes().get(0).getPitch());
		assertEquals(new Pitch("E4"), chords.get(0).getNotes().get(1).getPitch());
		assertEquals(EIGHTH, chords.get(0).getDuration().getType());
		assertNotNull(chords.get(0).getBeam());
		assertEquals(chords.get(0).getBeam(), chords.get(1).getBeam());
		assertEquals(chords.get(2).getBeam(), chords.get(3).getBeam());
		assertEquals(chords.get(3).getBeam(), chords.get(4).getBeam());
		assertNull(chords.get(5).getBeam());

		assertEquals(new Pitch("C3"), ((Chord) loadedFirst.getVoices().get(1).getItems().get(0)).getNotes().get(0).getPitch());
		assertEquals(new Pitch("B3"), ((Chord) loadedFirst.getVoices().get(2).getItems().get(0)).getNotes().get(0).getPitch());
		assertEquals(16, loadedFirst.getVoices().get(2).getItems().get(0).getDurationCount());

		Chord lastChord = (Chord) loadedSecond.getVoices().get(0).getItems().get(0);
		assertEquals(24, lastChord.getDurationCount());
		assertEquals(new Pitch('F', 4, 1), lastChord.getNotes().get(0).getPitch());
	}

	@Test
	public void importsHandWrittenPartwiseMusicXml() throws Exception {
		String xml =
			"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
			"<score-partwise version=\"3.1\">" +
			"<part-list><score-part id=\"P1\"><part-name>Piano</part-name></score-part></part-list>" +
			"<part id=\"P1\"><measure number=\"1\">" +
			"<attributes><divisions>2</divisions><key><fifths>1</fifths></key>" +
			"<time><beats>3</beats><beat-type>4</beat-type></time><staves>2</staves>" +
			"<clef number=\"1\"><sign>G</sign><line>2</line></clef>" +
			"<clef number=\"2\"><sign>F</sign><line>4</line></clef></attributes>" +
			"<note><pitch><step>C</step><octave>4</octave></pitch><duration>2</duration><voice>1</voice><type>quarter</type><staff>1</staff></note>" +
			"<note><pitch><step>E</step><alter>1</alter><octave>4</octave></pitch><duration>1</duration><voice>1</voice><type>eighth</type><staff>1</staff></note>" +
			"<note><rest/><duration>1</duration><voice>1</voice><type>eighth</type><staff>1</staff></note>" +
			"<note><pitch><step>G</step><octave>4</octave></pitch><duration>2</duration><voice>1</voice><type>quarter</type><staff>1</staff></note>" +
			"<backup><duration>6</duration></backup>" +
			"<note><pitch><step>C</step><octave>3</octave></pitch><duration>6</duration><voice>1</voice><type>half</type><dot/><staff>2</staff></note>" +
			"</measure></part></score-partwise>";

		Model model = new Model();
		model.loadMusicXml(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

		assertEquals(1, model.getMeasures().size());
		Measure measure = model.getMeasures().get(0);
		assertEquals(1, measure.getKeySig().getFifths());
		assertEquals(3, measure.getTimeSig().getUpperCount());
		assertEquals(4, measure.getVoices().size());

		List<VoiceItem> trebleItems = measure.getVoices(Clef.TREBLE).get(0).getItems();
		assertEquals(4, trebleItems.size());
		assertEquals(new Pitch("C4"), ((Chord) trebleItems.get(0)).getNotes().get(0).getPitch());
		assertEquals(8, trebleItems.get(0).getDurationCount());
		assertEquals(new Pitch('E', 4, 1), ((Chord) trebleItems.get(1)).getNotes().get(0).getPitch());
		assertEquals(4, trebleItems.get(1).getDurationCount());
		assertTrue(trebleItems.get(2) instanceof Rest);
		assertEquals(new Pitch("G4"), ((Chord) trebleItems.get(3)).getNotes().get(0).getPitch());

		VoiceItem bassItem = measure.getVoices(Clef.BASS).get(0).getItems().get(0);
		assertEquals(new Pitch("C3"), ((Chord) bassItem).getNotes().get(0).getPitch());
		assertEquals(24, bassItem.getDurationCount());
	}

	@Test
	public void tempoRoundTripsThroughMusicXml() throws Exception {
		Model model = new Model();
		model.setTempoBpm(84);

		ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		model.saveMusicXml(outputStream);
		String xml = outputStream.toString(StandardCharsets.UTF_8);
		assertTrue(xml.contains("<per-minute>84</per-minute>"));
		assertTrue(xml.contains("<beat-unit>quarter</beat-unit>"));

		Model loaded = new Model();
		loaded.loadMusicXml(new ByteArrayInputStream(outputStream.toByteArray()));
		assertEquals(84, loaded.getTempoBpm());
	}

	@Test
	public void tempoImportedFromMusicXmlDirection() throws Exception {
		String xml =
			"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
			"<score-partwise version=\"3.1\">" +
			"<part-list><score-part id=\"P1\"><part-name>Piano</part-name></score-part></part-list>" +
			"<part id=\"P1\"><measure number=\"1\">" +
			"<attributes><divisions>1</divisions></attributes>" +
			"<direction placement=\"above\"><direction-type><metronome>" +
			"<beat-unit>half</beat-unit><per-minute>33</per-minute></metronome></direction-type></direction>" +
			"<note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration><voice>1</voice><type>quarter</type><staff>1</staff></note>" +
			"</measure></part></score-partwise>";

		Model model = new Model();
		model.setTempoBpm(200);
		model.loadMusicXml(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

		// A half-note metronome mark at 33 per minute is 66 quarter notes per minute.
		assertEquals(66, model.getTempoBpm());
	}

	private static Chord chord(int durationCount, String... pitches) {
		Duration duration = new Duration(durationCount);
		List<Note> notes = new ArrayList<>();
		for(String pitch:pitches) {
			notes.add(new Note(parsePitch(pitch), duration));
		}
		return new Chord(Clef.TREBLE, notes, duration);
	}

	private static Pitch parsePitch(String text) {
		int sharps = 0;
		if(text.length() > 2 && text.charAt(1) == '#') {
			sharps = 1;
		}
		return new Pitch(text.charAt(0), Integer.parseInt(text.substring(text.length() - 1)), sharps);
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
