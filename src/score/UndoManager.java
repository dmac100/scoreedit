package score;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;

import org.jdom2.JDOMException;

/**
 * Stores snapshots of the score so that changes can be undone and redone.
 * Call checkpoint() before each change that should be undoable.
 */
public class UndoManager {
	private static final int MAX_HISTORY = 100;

	private final Model model;

	private final Deque<byte[]> undoStack = new ArrayDeque<>();
	private final Deque<byte[]> redoStack = new ArrayDeque<>();

	public UndoManager(Model model) {
		this.model = model;
	}

	/**
	 * Saves the current state of the score so that the next change can be undone.
	 */
	public void checkpoint() {
		undoStack.push(save());
		while(undoStack.size() > MAX_HISTORY) {
			undoStack.removeLast();
		}
		redoStack.clear();
	}

	/**
	 * Drops all undo and redo history, for example after opening a new score.
	 */
	public void clear() {
		undoStack.clear();
		redoStack.clear();
	}

	public boolean canUndo() {
		return !undoStack.isEmpty();
	}

	public boolean canRedo() {
		return !redoStack.isEmpty();
	}

	/**
	 * Restores the state from before the last checkpoint.
	 */
	public void undo() {
		if(undoStack.isEmpty()) {
			return;
		}
		redoStack.push(save());
		restore(undoStack.pop());
	}

	/**
	 * Re-applies the last undone change.
	 */
	public void redo() {
		if(redoStack.isEmpty()) {
			return;
		}
		undoStack.push(save());
		restore(redoStack.pop());
	}

	private byte[] save() {
		try {
			ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
			model.save(outputStream);
			return outputStream.toByteArray();
		} catch(IOException e) {
			throw new RuntimeException("Error saving undo state", e);
		}
	}

	private void restore(byte[] snapshot) {
		try {
			model.deselectAll();
			model.load(new ByteArrayInputStream(snapshot));
		} catch(IOException | JDOMException e) {
			throw new RuntimeException("Error restoring undo state", e);
		}
	}
}
