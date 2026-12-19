package score;

import static score.Duration.DurationType.EIGHTH;
import static score.Duration.DurationType.HALF;
import static score.Duration.DurationType.QUARTER;
import static score.Duration.DurationType.SIXTEENTH;
import static score.Duration.DurationType.THIRTYSECOND;
import static score.Duration.DurationType.WHOLE;
import static util.CollectionUtil.map;
import static util.CollectionUtil.sum;
import static util.XmlUtil.addElement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jdom2.Element;

import score.Duration.DurationType;

/**
 * A voice of the items within a clef for a measure.
 */
public class Voice {
	private Clef clef;
	private List<VoiceItem> items;
	private boolean active = true;

	public Voice(Clef clef, List<VoiceItem> items) {
		this.clef = clef;
		this.items = new ArrayList<>(items);
		items.forEach(this::applyClef);
	}

	public Voice(Element parent) {
		List<Beam> beams = new ArrayList<>();
		
		clef = Clef.valueOf(parent.getChildText("clef"));
		items = new ArrayList<>();
		for(Element child:parent.getChildren()) {
			if(child.getName().equals("rest")) {
				items.add(new Rest(child));
			} else if(child.getName().equals("chord")) {
				items.add(new Chord(child, beams, clef));
			}
		}
	}

	/**
	 * Sets an item's clef to this voice's clef, so that chords are always drawn
	 * for the clef of the voice they are in. Without this a bass chord loaded
	 * from a file keeps the default treble clef and is drawn far below the
	 * bass staff.
	 */
	private void applyClef(VoiceItem item) {
		item.setClef(clef);
	}
	
	public Clef getClef() {
		return clef;
	}

	/**
	 * Returns whether this is the voice currently being edited. Inactive voices
	 * are drawn faded. The model keeps exactly one voice number active in
	 * every measure.
	 */
	public boolean isActive() {
		return active;
	}

	public void setActive(boolean active) {
		this.active = active;
	}
	
	public List<VoiceItem> getItems() {
		return new ArrayList<>(items);
	}
	
	/**
	 * Returns what sharps or flats a pitch would have if inserted at a start time based on the key signature and previous accidentals.
	 */
	public Pitch getPitchWithSharpsOrFlats(Pitch pitch, KeySig keySig, int startTime) {
		Pitch pitchWithSharpsOrFlats = null;
		
		// Take accidentals from matching pitches up to the start time.
		int time = 0;
		for(VoiceItem item:items) {
			for(Note note:item.getNotes()) {
				if(new Pitch(note.getPitch().getScaleNumber()).equals(new Pitch(pitch.getScaleNumber()))) {
					pitchWithSharpsOrFlats = note.getPitch();
				}
			}
			
			time += item.getDurationCount();
			if(time > startTime) {
				break;
			}
		}
		
		if(pitchWithSharpsOrFlats != null) {
			return pitchWithSharpsOrFlats;
		}
		
		// Otherwise, take accidentals from key signature.
		for(Pitch keySigPitch:keySig.getPitches()) {
			if(pitch.getName() == keySigPitch.getName()) {
				return new Pitch(pitch.getName(), pitch.getOctave(), (keySig.getFifths() > 1) ? 1 : -1);
			}
		}
		
		return pitch;
	}
	
	/**
	 * Returns the start time of an item within this voice.
	 */
	public int getStartTime(VoiceItem item) {
		int time = 0;
		for(VoiceItem voiceItem:items) {
			if(voiceItem == item) {
				return time;
			}
			time += voiceItem.getDurationCount();
		}
		throw new NoSuchElementException("Item not found: " + item);
	}

	/**
	 * Returns the item in this voice at a start time, or null if there is none.
	 */
	public VoiceItem getItemAt(int startTime) {
		int time = 0;
		for(VoiceItem item:items) {
			if(time == startTime && item.includeInLayout()) {
				return item;
			}
			if(time > startTime) {
				return null;
			}
			time += item.getDurationCount();
		}
		return null;
	}
	
	/**
	 * Removes an item within this voice.
	 */
	public void removeItem(VoiceItem item) {
		items.remove(item);
	}

	/**
	 * Appends all the items of another voice to this one, ignoring cursors.
	 */
	public void appendItems(Voice other) {
		for(VoiceItem item:other.getItems()) {
			if(!(item instanceof Cursor)) {
				applyClef(item);
				items.add(item);
			}
		}
	}

	/**
	 * Appends a single item to the end of this voice.
	 */
	public void appendItem(VoiceItem item) {
		applyClef(item);
		items.add(item);
	}

	/**
	 * Appends rests so that the total duration of this voice is at least the given
	 * duration.
	 */
	public void fillWithRests(int duration) {
		int currentDuration = 0;
		for(VoiceItem item:items) {
			currentDuration += item.getDurationCount();
		}

		if(currentDuration < duration) {
			items.addAll(createRests(duration - currentDuration));
		}
	}

	/**
	 * Inserts an item at a position among the items of this voice, excluding cursors.
	 */
	public void insertItemAt(VoiceItem item, int position) {
		int index = 0;
		int count = 0;
		while(index < items.size() && count < position) {
			if(!(items.get(index) instanceof Cursor)) {
				count++;
			}
			index++;
		}

		// Insert after any cursor at the insertion point.
		while(index < items.size() && items.get(index) instanceof Cursor) {
			index++;
		}

		applyClef(item);
		items.add(index, item);
	}

	/**
	 * Moves an item to a new position among the items of this voice, excluding cursors.
	 * The items in between are shifted to fill the gap.
	 */
	public void moveItem(VoiceItem item, int position) {
		if(!items.contains(item)) {
			throw new IllegalArgumentException("Item not in voice: " + item);
		}

		items.remove(item);
		insertItemAt(item, position);
	}
	
	/**
	 * Removes an item within this voice and replaces it with another.
	 */
	public void replaceItem(VoiceItem oldItem, VoiceItem newItem) {
		int index = items.indexOf(oldItem);
		if(index >= 0) {
			applyClef(newItem);
			items.remove(index);
			items.add(index, newItem);
		}
	}

	/**
	 * Inserts a new item before another in this voice.
	 */
	public void insertItemBefore(VoiceItem oldItem, VoiceItem newItem) {
		int index = items.indexOf(oldItem);
		if(index >= 0) {
			applyClef(newItem);
			items.add(index, newItem);
		}
	}

	/**
	 * Inserts a new item at a start time, overwriting any existing items at the same time, inserting
	 * extra rests as necessary.
	 */
	public void insertItem(VoiceItem newItem, int startTime) {
		applyClef(newItem);
		Set<Beam> removedBeams = new HashSet<>();
		
		int i = 0;
		
		int time = 0;
		while(i < items.size()) {
			VoiceItem item = items.get(i++);
			time += item.getDurationCount();
			
			if(time > startTime) {
				i--;
				
				// If the new item doesn't have a duration, then simply add it in this position and return.
				if(newItem.getDurationCount() == 0) {
					items.add(i, newItem);
					return;
				}
				
				// Remove current item at this position.
				int removedTime = item.getDurationCount();
				time -= items.get(i).getDurationCount();
				removedBeams.add(items.get(i).getBeam());
				items.remove(i);
				
				// Remove additional items until duration of new item is reached or we run out of items.
				while(removedTime < newItem.getDurationCount() && i < items.size()) {
					removedTime += items.get(i).getDurationCount();
					removedBeams.add(items.get(i).getBeam());
					items.remove(i);
				}
				
				// Add any rests before new item.
				if(startTime > time) {
					List<Rest> rests = createRests(startTime - time);
					items.addAll(i, rests);
					i += rests.size();
					
					removedTime -= (startTime - time);
				}
				
				// Add new item.
				items.add(i++, newItem);
				
				// Add any rests after new item.
				if(removedTime > newItem.getDurationCount()) {
					List<Rest> rests = createRests(removedTime - newItem.getDurationCount());
					items.addAll(i, rests);
					i += rests.size();
				}
				
				// Remove rests after the new item that overlap its duration.
				if(removedTime < newItem.getDurationCount()) {
					while(i < items.size() && items.get(i) instanceof Rest && removedTime < newItem.getDurationCount()) {
						removedTime += items.get(i).getDurationCount();
						removedBeams.add(items.get(i).getBeam());
						items.remove(i);
					}
					
					if(removedTime > newItem.getDurationCount()) {
						List<Rest> rests = createRests(removedTime - newItem.getDurationCount());
						items.addAll(i, rests);
						i += rests.size();
					}
				}
				
				removeBeams(removedBeams);
				
				return;
			}
		}
		
		// Start time is after the duration of all the items. Add new rests and then the new item at the end.
		if(startTime > time) {
			List<Rest> rests = createRests(startTime - time);
			items.addAll(i, rests);
			i += rests.size();
		}
		
		items.add(i++, newItem);
		
		removeBeams(removedBeams);
	}
	
	/**
	 * Remove all given beams from each item in this voice.
	 */
	private void removeBeams(Set<Beam> beams) {
		for(VoiceItem item:items) {
			if(item instanceof Chord && item.getBeam() != null) {
				if(beams.contains(item.getBeam())) {
					((Chord) item).setBeam(null);
				}
			}
		}
	}
	
	/**
	 * Adjusts the total duration of this voice to the given duration, by
	 * shortening or removing items at the end if it is too long, or by adding
	 * rests at the end if it is too short. Used when a measure's time
	 * signature changes, so that its voices fit the new meter. A chord that
	 * cannot be shortened to the remaining duration is removed instead.
	 * Cursors are kept. The caller should re-run auto-beaming afterwards.
	 */
	public void setTotalDuration(int duration) {
		int currentDuration = 0;
		for(VoiceItem item:items) {
			currentDuration += item.getDurationCount();
		}

		if(currentDuration < duration) {
			fillWithRests(duration);
			return;
		}
		if(currentDuration == duration) {
			return;
		}

		int time = 0;
		boolean truncated = false;
		for(VoiceItem item:new ArrayList<>(items)) {
			if(item instanceof Cursor) {
				continue;
			}

			int itemDuration = item.getDurationCount();

			if(truncated || time >= duration) {
				removeItem(item);
			} else if(time + itemDuration > duration) {
				int remaining = duration - time;
				try {
					Duration newDuration = new Duration(remaining);
					if(item instanceof Chord) {
						((Chord) item).setDuration(newDuration);
						item.getNotes().forEach(note -> note.setDuration(newDuration));
					} else if(item instanceof Rest) {
						((Rest) item).setDuration(newDuration);
					} else {
						removeItem(item);
						truncated = true;
					}
				} catch(IllegalArgumentException e) {
					// The remaining duration is not a single note value.
					removeItem(item);
					truncated = true;
				}
				time = duration;
			} else {
				time += itemDuration;
			}
		}

		if(truncated) {
			fillWithRests(duration);
		}
	}

	/**
	 * Beams notes below a quarter note in groups that fit the time signature:
	 * a group never starts in a different beat from the previous note, and a
	 * note that would cross a beat boundary starts a new group. Beat length
	 * is the given beam duration, which the measure takes from its time
	 * signature (see TimeSig.getBeamDurationCount).
	 */
	public void autoBeam(int beamDuration) {
		List<Chord> beamedChords = new ArrayList<>();
		int groupStartTime = 0;
		
		int time = 0;
		
		for(VoiceItem item:getItems()) {
			int itemDuration = item.getDurationCount();

			if(item instanceof Chord) {
				Chord chord = (Chord) item;
				
				chord.setBeam(null);
				
				if(itemDuration < Duration.WHOLEDURATIONCOUNT / 4) {
					if(!beamedChords.isEmpty() && startsNewBeamGroup(time, itemDuration, groupStartTime, beamDuration)) {
						addBeam(beamedChords);
						beamedChords.clear();
					}
					if(beamedChords.isEmpty()) {
						groupStartTime = time;
					}

					beamedChords.add(chord);
				} else {
					addBeam(beamedChords);
					beamedChords.clear();
				}
			} else if(item.includeInLayout()) {
				addBeam(beamedChords);
				beamedChords.clear();
			}

			time += itemDuration;
		}
			
		addBeam(beamedChords);
	}

	/**
	 * Returns whether a note starting at the given time should start a new
	 * beam group, because it is in a later beat than the group started in,
	 * or because it would cross a beat boundary.
	 */
	private static boolean startsNewBeamGroup(int time, int itemDuration, int groupStartTime, int beamDuration) {
		if(beamDuration <= 0) {
			return false;
		}

		int beat = time / beamDuration;
		return beat != groupStartTime / beamDuration || (time + itemDuration - 1) / beamDuration != beat;
	}
	
	/**
	 * Set the beam of all beamed chords to a new beam, if there are more than one.
	 */
	private static void addBeam(List<Chord> beamedChords) {
		if(beamedChords.size() > 1) {
			Beam beam = new Beam();
			beamedChords.forEach(c -> c.setBeam(beam));
		}
	}

	/**
	 * Rests a list of rests with a duration adding up to the given duration.
	 */
	private static List<Rest> createRests(int duration) {
		int remaining = duration;
		List<Rest> rests = new ArrayList<>();
		while(remaining > 0) {
			for(DurationType durationType:Arrays.asList(WHOLE, HALF, QUARTER, EIGHTH, SIXTEENTH, THIRTYSECOND)) {
				Duration d = new Duration(durationType);
				if(d.getDurationCount() <= remaining) {
					remaining -= d.getDurationCount();
					rests.add(new Rest(new Duration(durationType)));
					break;
				}
			}
		}
		return rests;
	}
	
	/**
	 * Collapse consecutive rests in this voice that are in the given set with rests of an equal duration.
	 */
	public void collapseRests(Set<Rest> rests) {
		replaceSpans(items, item -> rests.contains(item), replacementList -> {
			int totalDuration = sum(map(replacementList, item -> item.getDurationCount()));
			return createRests(totalDuration);
		});
	}
	
	/**
	 * Replaces spans of elements in list matching predicate with the replacement function.
	 */
	private static <T> void replaceSpans(List<T> list, Predicate<T> predicate, Function<List<T>, List<? extends T>> replacementFunction) {
		int startIndex = -1;
		for(int i = 0; i < list.size(); i++) {
			if(predicate.test(list.get(i))) {
				if(startIndex == -1) {
					startIndex = i;
				}
			} else {
				if(startIndex != -1) {
					int endIndex = i;
					
					List<T> subList = list.subList(startIndex, endIndex);
					List<? extends T> replacementList = replacementFunction.apply(subList);
					
					i -= subList.size();
					subList.clear();
					
					i += replacementList.size();
					subList.addAll(replacementList);
					
					startIndex = -1;
				}
			}
		}
		
		if(startIndex != -1) {
			List<T> subList = list.subList(startIndex, list.size());
			List<? extends T> replacementList = replacementFunction.apply(subList);
			
			subList.clear();
			subList.addAll(replacementList);
			
			startIndex = -1;
		}
	}
	
	public String toString() {
		return items.toString();
	}

	public void save(Element parent) {
		List<Beam> beams = new ArrayList<>();
		clef.save(addElement(parent, "clef"));
		for(VoiceItem canvasItem:items) {
			canvasItem.save(parent, beams);
		}
	}
}