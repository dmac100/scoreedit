package playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static score.Duration.DurationType.WHOLE;

import java.util.List;

import org.junit.Test;

import score.Model;

public class PlayerEventsTest {
	@Test
	public void eventsAreOrderedByTime() {
		Model model = new Model();
		model.insertNote('C');
		model.insertNote('D');
		model.insertNote('E');
		
		List<Player.Event> events = Player.getEvents(model);
		
		// Each note has a note on and a note off event.
		assertEquals(6, events.size());
		
		int previousTime = -1;
		for(Player.Event event:events) {
			assertTrue(event.getTime() >= previousTime);
			previousTime = event.getTime();
		}
		
		assertEquals(0, events.get(0).getTime());
		assertTrue(events.get(0).isOn());
		assertEquals("C4", events.get(0).getNote().getPitch().toString());
		
		// The first note ends after a quarter note, before the second starts.
		assertEquals(8, events.get(1).getTime());
		assertFalse(events.get(1).isOn());
		assertEquals("C4", events.get(1).getNote().getPitch().toString());
		
		assertEquals(8, events.get(2).getTime());
		assertTrue(events.get(2).isOn());
		assertEquals("D4", events.get(2).getNote().getPitch().toString());
	}

	@Test
	public void eventsFromTimeSkipEarlierNotes() {
		Model model = new Model();
		model.insertNote('C');
		model.insertNote('D');
		model.insertNote('E');
		
		// Play from the second note, so the first note is not played.
		List<Player.Event> events = Player.getEvents(model, 8);
		
		assertEquals(4, events.size());
		
		assertEquals(8, events.get(0).getTime());
		assertTrue(events.get(0).isOn());
		assertEquals("D4", events.get(0).getNote().getPitch().toString());
		
		assertEquals(16, events.get(1).getTime());
		assertFalse(events.get(1).isOn());
		assertEquals("D4", events.get(1).getNote().getPitch().toString());
		
		assertEquals(16, events.get(2).getTime());
		assertTrue(events.get(2).isOn());
		assertEquals("E4", events.get(2).getNote().getPitch().toString());
	}

	@Test
	public void eventsFromTimeClampNoteStartedEarlier() {
		Model model = new Model();
		model.setDurationType(WHOLE);
		model.insertNote('C');
		
		// Play from the middle of the whole note, so it starts there instead.
		List<Player.Event> events = Player.getEvents(model, 8);
		
		assertEquals(2, events.size());
		
		assertEquals(8, events.get(0).getTime());
		assertTrue(events.get(0).isOn());
		assertEquals("C4", events.get(0).getNote().getPitch().toString());
		
		assertEquals(32, events.get(1).getTime());
		assertFalse(events.get(1).isOn());
	}

	@Test
	public void positionTimesIncludeNotesAndRests() {
		Model model = new Model();
		model.insertNote('C');
		model.insertNote('D');
		model.insertNote('E');
		
		List<Integer> positions = Player.getPositionTimes(model, 0);
		
		// The quarter notes and the following rest start on four quarter notes.
		assertEquals(Integer.valueOf(0), positions.get(0));
		assertEquals(Integer.valueOf(8), positions.get(1));
		assertEquals(Integer.valueOf(16), positions.get(2));
		assertEquals(Integer.valueOf(24), positions.get(3));
		
		for(int x = 1; x < positions.size(); x++) {
			assertTrue(positions.get(x) > positions.get(x - 1));
		}
		
		// Playing from a later time only reaches positions from there on.
		List<Integer> laterPositions = Player.getPositionTimes(model, 16);
		assertEquals(Integer.valueOf(16), laterPositions.get(0));
	}

	@Test
	public void tempoCanBeChanged() {
		// No synth is used, because nothing is played here.
		Player player = new Player(null);

		assertEquals(Player.DEFAULT_BPM, player.getBpm());

		player.setBpm(90);
		assertEquals(90, player.getBpm());

		player.setBpm(0);
		assertEquals(Player.DEFAULT_BPM, player.getBpm());
	}

	@Test
	public void notesInOtherVoicesArePlayed() {
		Model model = new Model();
		model.insertNote('C');

		// The cursor moves to the third voice at the same time, so this note
		// is in the treble staff's second voice.
		model.setCurrentVoiceNumber(3);
		model.insertNote('E');

		List<Player.Event> events = Player.getEvents(model);

		assertEquals(4, events.size());

		assertEquals(0, events.get(0).getTime());
		assertTrue(events.get(0).isOn());
		assertEquals("C4", events.get(0).getNote().getPitch().toString());

		assertEquals(8, events.get(2).getTime());
		assertTrue(events.get(2).isOn());
		assertEquals("E4", events.get(2).getNote().getPitch().toString());
	}
}
