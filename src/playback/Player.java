package playback;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.IntConsumer;

import score.Chord;
import score.Measure;
import score.MeasureDataCache;
import score.Model;
import score.Note;
import score.Rest;
import score.Voice;
import score.VoiceItem;

/**
 * Plays the notes in the score through the synthesizer, from a given start time.
 *
 * Playback can be paused and resumed. While paused the position is kept, and the
 * notes that were sounding when it paused sound again when it resumes. Listeners
 * registered with setPositionListener are told the score time whenever playback
 * reaches the start of an item, so the selection can advance with the music.
 */
public class Player {
	/**
	 * A note starting or ending at a time, in duration counts from the start of the score.
	 */
	public static class Event {
		private final int time;
		private final boolean on;
		private final Note note;

		private Event(int time, boolean on, Note note) {
			this.time = time;
			this.on = on;
			this.note = note;
		}

		public int getTime() {
			return time;
		}

		public boolean isOn() {
			return on;
		}

		public Note getNote() {
			return note;
		}
	}

	/** The default tempo, in quarter notes per minute. */
	public static final int DEFAULT_BPM = 120;

	private final Synth synth;
	private final Object lock = new Object();

	private List<Event> events = new ArrayList<>();
	private List<Integer> positions = new ArrayList<>();

	private int bpm = DEFAULT_BPM;
	private int startTime;
	private long startWallTime;
	private long pauseWallTime;
	private int nextEventIndex;
	private int nextPositionIndex;

	private volatile int currentTime;
	private volatile boolean paused;
	private volatile boolean stopped = true;
	private boolean needsRetrigger;

	private volatile Thread thread;
	private volatile IntConsumer positionListener;

	public Player(Synth synth) {
		this.synth = synth;
	}

	/**
	 * Registers a listener that is called with the score time, in duration counts,
	 * whenever playback reaches the start of an item. The listener is called on the
	 * playback thread, so it must not touch UI widgets directly.
	 */
	public void setPositionListener(IntConsumer listener) {
		positionListener = listener;
	}

	/**
	 * Returns whether the score is currently playing.
	 */
	public boolean isPlaying() {
		Thread thread = this.thread;
		return thread != null && thread.isAlive() && !paused && !stopped;
	}

	/**
	 * Returns whether playback is paused.
	 */
	public boolean isPaused() {
		Thread thread = this.thread;
		return thread != null && thread.isAlive() && paused;
	}

	/**
	 * Returns the score time, in duration counts, that playback has reached.
	 */
	public int getCurrentTime() {
		return currentTime;
	}

	/**
	 * Returns the tempo currently used for playback, in quarter notes per minute.
	 */
	public int getBpm() {
		synchronized(lock) {
			return bpm;
		}
	}

	/**
	 * Sets the playback tempo, in quarter notes per minute. If playback is
	 * playing or paused, the change takes effect immediately at the current
	 * playback position.
	 */
	public void setBpm(int bpm) {
		int safeBpm = (bpm > 0) ? bpm : DEFAULT_BPM;

		synchronized(lock) {
			if(safeBpm == this.bpm) {
				return;
			}

			// Rebase the start time so the current score time maps to now (or
			// to when it paused) under the new tempo.
			long baseTime = paused ? pauseWallTime : System.currentTimeMillis();
			this.bpm = safeBpm;
			startWallTime = baseTime - (long) (currentTime - startTime) * 60000 / (safeBpm * 8);
			lock.notifyAll();
		}
	}

	/**
	 * Starts playing the score from the beginning at the score's tempo.
	 */
	public void play(Model model) {
		play(model, model.getTempoBpm());
	}

	/**
	 * Starts playing the score from the beginning, where bpm is the number of quarter
	 * notes per minute.
	 */
	public void play(Model model, int bpm) {
		playFrom(model, bpm, 0);
	}

	/**
	 * Starts playing the score from the given time at the score's tempo. Notes that
	 * started earlier and are still sounding at that time are played from there.
	 * The time is in duration counts from the beginning of the score.
	 */
	public void playFrom(Model model, int fromTime) {
		playFrom(model, model.getTempoBpm(), fromTime);
	}

	/**
	 * Starts playing the score from the given time, where bpm is the number of quarter
	 * notes per minute.
	 */
	public void playFrom(Model model, int bpm, int fromTime) {
		stop();

		int safeBpm = (bpm > 0) ? bpm : DEFAULT_BPM;
		int safeFromTime = Math.max(0, fromTime);

		List<Event> newEvents = getEvents(model, safeFromTime);
		List<Integer> newPositions = getPositionTimes(model, safeFromTime);

		if(newEvents.isEmpty()) {
			// There is nothing to play, so there are no positions to advance to.
			newPositions.clear();
		} else {
			int lastEventTime = newEvents.get(newEvents.size() - 1).getTime();
			newPositions.removeIf(time -> time > lastEventTime);
		}

		Thread newThread = new Thread(this::runPlayback);
		newThread.setDaemon(true);

		synchronized(lock) {
			events = newEvents;
			positions = newPositions;
			this.bpm = safeBpm;
			startTime = safeFromTime;
			currentTime = safeFromTime;
			nextEventIndex = 0;
			nextPositionIndex = 0;
			startWallTime = System.currentTimeMillis();
			pauseWallTime = 0;
			stopped = false;
			paused = false;
			needsRetrigger = false;
			thread = newThread;
			newThread.start();
		}
	}

	/**
	 * Pauses playback, keeping the current position. Sounding notes are silenced,
	 * and sound again when playback resumes.
	 */
	public void pause() {
		synchronized(lock) {
			Thread thread = this.thread;
			if(thread == null || !thread.isAlive() || stopped || paused) {
				return;
			}

			paused = true;
			pauseWallTime = System.currentTimeMillis();
			lock.notifyAll();
		}

		synth.allNotesOff();
	}

	/**
	 * Resumes playback from the position it paused at.
	 */
	public void resume() {
		synchronized(lock) {
			if(!paused) {
				return;
			}

			// Shift the start time by the paused duration, so the remaining time
			// until the next event is the same as when playback paused.
			startWallTime += System.currentTimeMillis() - pauseWallTime;
			paused = false;
			needsRetrigger = true;
			lock.notifyAll();
		}
	}

	/**
	 * Stops playing and silences all notes.
	 */
	public void stop() {
		Thread threadToStop;
		synchronized(lock) {
			stopped = true;
			paused = false;
			needsRetrigger = false;
			threadToStop = thread;
			lock.notifyAll();
		}

		if(threadToStop != null && threadToStop != Thread.currentThread()) {
			threadToStop.interrupt();
			try {
				threadToStop.join(1000);
			} catch(InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}

		synchronized(lock) {
			if(thread == threadToStop) {
				thread = null;
			}
		}
		synth.allNotesOff();
	}

	private void runPlayback() {
		try {
			while(true) {
				boolean notifyPosition = false;
				int notifyTime = 0;

				synchronized(lock) {
					while(!stopped && paused) {
						lock.wait();
					}
					if(stopped) {
						break;
					}

					if(needsRetrigger) {
						needsRetrigger = false;
						getActiveNotes(currentTime).forEach(synth::noteOn);
					}

					boolean hasEvent = nextEventIndex < events.size();
					boolean hasPosition = nextPositionIndex < positions.size();
					if(!hasEvent && !hasPosition) {
						break;
					}

					int nextEventTime = hasEvent ? events.get(nextEventIndex).getTime() : Integer.MAX_VALUE;
					int nextPositionTime = hasPosition ? positions.get(nextPositionIndex) : Integer.MAX_VALUE;
					int wakeTime = Math.min(nextEventTime, nextPositionTime);

					long waitMillis = getWallTimeFor(wakeTime) - System.currentTimeMillis();
					if(waitMillis > 0) {
						lock.wait(waitMillis);
						continue;
					}

					currentTime = wakeTime;

					if(wakeTime == nextPositionTime) {
						nextPositionIndex++;
						notifyPosition = true;
						notifyTime = nextPositionTime;
					}

					if(wakeTime == nextEventTime) {
						Event event = events.get(nextEventIndex++);
						if(event.isOn()) {
							synth.noteOn(event.getNote());
						} else {
							synth.noteOff(event.getNote());
						}
					}
				}

				if(notifyPosition && positionListener != null) {
					try {
						positionListener.accept(notifyTime);
					} catch(RuntimeException e) {
						// A faulty listener must not stop playback.
					}
				}
			}
		} catch(InterruptedException e) {
			Thread.currentThread().interrupt();
		} finally {
			synchronized(lock) {
				paused = false;
			}
			if(stopped) {
				synth.allNotesOff();
			}
		}
	}

	private long getWallTimeFor(int time) {
		return startWallTime + (long) (time - startTime) * 60000 / (bpm * 8);
	}

	/**
	 * Returns the notes that are sounding at the given time.
	 */
	private List<Note> getActiveNotes(int time) {
		Map<Note, Integer> endTimes = new HashMap<>();
		for(Event event:events) {
			if(!event.isOn()) {
				endTimes.put(event.getNote(), event.getTime());
			}
		}

		List<Note> activeNotes = new ArrayList<>();
		for(Event event:events) {
			if(event.isOn() && event.getTime() <= time) {
				Integer endTime = endTimes.get(event.getNote());
				if(endTime != null && endTime > time) {
					activeNotes.add(event.getNote());
				}
			}
		}
		return activeNotes;
	}

	/**
	 * Returns all the note on and off events in score order. Notes ending at a time
	 * come before notes starting at the same time.
	 */
	static List<Event> getEvents(Model model) {
		return getEvents(model, 0);
	}

	/**
	 * Returns the note on and off events at or after the given time, in score order.
	 * A note that started before the time but ends after it gets a note on event at
	 * the given time, so sustained notes are heard when playing from the middle of
	 * the score.
	 */
	static List<Event> getEvents(Model model, int fromTime) {
		List<Event> events = new ArrayList<>();
		MeasureDataCache measureDataCache = new MeasureDataCache(model.getMeasures());

		for(Measure measure:model.getMeasures()) {
			for(Voice voice:measure.getVoices()) {
				for(VoiceItem item:voice.getItems()) {
					if(item instanceof Chord) {
						int itemStartTime = measureDataCache.getStartTime(item);
						int itemEndTime = itemStartTime + item.getDurationCount();
						if(itemEndTime <= fromTime) {
							continue;
						}

						int eventStartTime = Math.max(itemStartTime, fromTime);
						for(Note note:item.getNotes()) {
							events.add(new Event(eventStartTime, true, note));
							events.add(new Event(itemEndTime, false, note));
						}
					}
				}
			}
		}

		events.sort(Comparator.comparingInt((Event event) -> event.time).thenComparing(event -> event.on));
		return events;
	}

	/**
	 * Returns the distinct start times of every chord and rest at or after the given
	 * time, in increasing order. Playback reaches these times as it plays, including
	 * through rests, so the selection can advance over silent items too.
	 */
	static List<Integer> getPositionTimes(Model model, int fromTime) {
		MeasureDataCache measureDataCache = new MeasureDataCache(model.getMeasures());

		TreeSet<Integer> times = new TreeSet<>();
		for(Measure measure:model.getMeasures()) {
			for(Voice voice:measure.getVoices()) {
				for(VoiceItem item:voice.getItems()) {
					if(item instanceof Chord || item instanceof Rest) {
						int startTime = measureDataCache.getStartTime(item);
						if(startTime >= fromTime) {
							times.add(startTime);
						}
					}
				}
			}
		}

		return new ArrayList<>(times);
	}
}
