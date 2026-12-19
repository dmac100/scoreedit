package view;

import static view.ScoreCanvas.MEASURE_SPACING;
import static view.ScoreCanvas.PAGE_WIDTH;
import static view.ScoreCanvas.STAFF_SPACING;
import static view.ScoreCanvas.SYSTEM_SPACING;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.io.IOUtils;
import org.eclipse.swt.SWT;
import org.jdom2.JDOMException;
import org.eclipse.swt.events.ControlAdapter;
import org.eclipse.swt.events.ControlEvent;
import org.eclipse.swt.events.KeyAdapter;
import org.eclipse.swt.events.KeyEvent;
import org.eclipse.swt.events.MouseAdapter;
import org.eclipse.swt.events.MouseEvent;
import org.eclipse.swt.events.MouseMoveListener;
import org.eclipse.swt.events.MouseWheelListener;
import org.eclipse.swt.events.PaintEvent;
import org.eclipse.swt.events.PaintListener;
import org.eclipse.swt.events.SelectionAdapter;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.graphics.Transform;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.MessageBox;
import org.eclipse.swt.widgets.ScrollBar;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Spinner;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;

import playback.Player;
import playback.Synth;
import score.Barline;
import score.Clef;
import score.Duration.DurationType;
import score.KeySig;
import score.Measure;
import score.Model;
import score.Note;
import score.Rest;
import score.Selectable;
import score.TimeSig;
import score.UndoManager;
import score.layout.Divider;
import score.layout.MeasureLayout;
import score.layout.MeasureLayout.Row;
import view.common.CommandList;
import view.common.GridDataBuilder;
import view.common.GridLayoutBuilder;
import view.common.MenuBuilder;
import view.common.RunCommand;
import view.tool.MoveTool;
import view.tool.NoteEntryTool;
import view.tool.SelectionTool;
import view.tool.Tool;

/**
 * Handles the main window, toolbar, menubar, and keyboard shortcuts.
 */
public class Main {
	private final Shell shell;
	private final Composite composite;
	
	private final CommandList commandList = new CommandList();
	
	private String currentFile;

	private final PanAndZoomHandler panAndZoomHandler;
	private final SelectionTool selectionTool;
	private final NoteEntryTool noteEntryTool;
	private final MoveTool moveTool;
	
	private final ScoreCanvas canvas = new ScoreCanvas();
	private final Model model = new Model();
	private final UndoManager undoManager = new UndoManager(model);
	private final Synth synth = new Synth();
	private final Player player = new Player(synth);
	
	private Tool currentTool;
	private ToolItem insertItem;
	private ToolItem moveItem;
	private ToolItem[] voiceItems;
	private final Map<DurationType, ToolItem> durationItems = new EnumMap<>(DurationType.class);
	private ToolItem dotItem;
	private ToolItem restItem;
	private ToolItem beginningItem;
	private ToolItem playPauseItem;
	private boolean selectionChangedWhilePaused;

	private ScrollBar horizontalScrollBar;
	private ScrollBar verticalScrollBar;
	private int pageHeight = 3000;
	private boolean updatingScrollBars;
	
	public Main(Shell shell) {
		this.shell = shell;
		
		shell.setLayout(new GridLayoutBuilder().numColumns(1).verticalSpacing(1).marginHeight(0).build());
		
		ToolBar toolbar = new ToolBar(shell, SWT.FLAT | SWT.BORDER);
		toolbar.setLayoutData(new GridDataBuilder().fillHorizontal().build());
		styleToolbar(toolbar);
		
		composite = new Composite(shell, SWT.DOUBLE_BUFFERED | SWT.BORDER | SWT.H_SCROLL | SWT.V_SCROLL);
		composite.setLayoutData(new GridDataBuilder().fillHorizontal().fillVertical().build());

		verticalScrollBar = composite.getVerticalBar();
		verticalScrollBar.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				float scale = panAndZoomHandler.getScale();
				panAndZoomHandler.setPan(panAndZoomHandler.getTx(),
					PanAndZoomHandler.PAGE_MARGIN - verticalScrollBar.getSelection() / scale);
			}
		});

		horizontalScrollBar = composite.getHorizontalBar();
		horizontalScrollBar.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				float scale = panAndZoomHandler.getScale();
				panAndZoomHandler.setPan(
					PanAndZoomHandler.PAGE_MARGIN - horizontalScrollBar.getSelection() / scale,
					panAndZoomHandler.getTy());
			}
		});

		panAndZoomHandler = new PanAndZoomHandler(composite);
		panAndZoomHandler.setViewChangedListener(this::updateScrollBars);

		composite.addControlListener(new ControlAdapter() {
			public void controlResized(ControlEvent event) {
				updateScrollBars();
			}
		});
		
		selectionTool = new SelectionTool(composite, model, canvas);
		noteEntryTool = new NoteEntryTool(composite, model, canvas, undoManager::checkpoint);
		moveTool = new MoveTool(composite, model, canvas, undoManager::checkpoint);
		
		currentTool = selectionTool;
		
		refreshToolbarItems(toolbar);
		model.addSelectionChangedHandler(() -> refreshToolbarItems(toolbar));
		
		model.addSelectionChangedHandler(() -> {
			model.getCurrentSelectedNotes().forEach(note -> synth.play(note));
		});
		
		// Playback advancing the selection does not fire this handler, so it
		// only observes selections the user makes themselves. If the user
		// selects a note while paused, Play should start from that note
		// rather than resuming where playback paused.
		model.addSelectionChangedHandler(() -> {
			if(player.isPaused()) {
				selectionChangedWhilePaused = true;
			}
		});
		
		composite.addMouseListener(new MouseAdapter() {
			public void mouseDown(MouseEvent event) {
				float[] position = transform(event.x, event.y);
				
				currentTool.mouseDown(event.button, event.stateMask, position[0], position[1]);
			}

			public void mouseUp(MouseEvent event) {
				float[] position = transform(event.x, event.y);
				
				currentTool.mouseUp(event.button, event.stateMask, position[0], position[1]);
			}
		});
		
		composite.addMouseWheelListener(new MouseWheelListener() {
			public void mouseScrolled(MouseEvent event) {
				currentTool.mouseScrolled(event.count);
			}
		});
		
		composite.addMouseMoveListener(new MouseMoveListener() {
			public void mouseMove(MouseEvent event) {
				float[] position = transform(event.x, event.y);
				
				currentTool.mouseMove(position[0], position[1]);
			}
		});
		
		composite.addPaintListener(new PaintListener() {
			public void paintControl(PaintEvent event) {
				GC gc = event.gc;
				
				canvas.reset(gc);
				
				Font mscore = new Font(Display.getCurrent(), "MScore", 46, SWT.NORMAL);
				gc.setFont(mscore);
				
				Transform transform = panAndZoomHandler.getTransform();
				
				gc.setTransform(transform);
				
				gc.setAlpha(255);
				
				drawScore(canvas);
				
				gc.setAlpha(255);
				currentTool.paint(gc);

				// The page size may have changed with the score's layout.
				updateScrollBars();
				
				transform.dispose();
				
				mscore.dispose();
			}
		});
		
		composite.addKeyListener(new KeyAdapter() {
			public void keyPressed(KeyEvent event) {
				onKeyPressed(event);
				
				composite.redraw();
				refreshToolbarItems(toolbar);
			}
		});
		
		// Advance the selection as playback reaches each item. The listener is
		// called on the playback thread, so the score is updated on the UI thread.
		Display display = Display.getCurrent();
		player.setPositionListener(time -> display.asyncExec(() -> {
			if(composite.isDisposed()) {
				return;
			}
			model.selectItemsAtTime(time);
			composite.redraw();
		}));

		// Keep the playback buttons in sync while the score plays.
		display.timerExec(250, new Runnable() {
			public void run() {
				updateTransportItems();
				display.timerExec(250, this);
			}
		});
		
		createMenu();
	}
	
	private void onKeyPressed(KeyEvent event) {
		if(event.stateMask == 0) {
			if(event.keyCode == 'n') {
				currentTool = noteEntryTool;
			} else if(event.keyCode == 'm') {
				currentTool = moveTool;
			} else if(event.keyCode == SWT.ESC) {
				currentTool = selectionTool;
			} else if(event.keyCode == SWT.DEL) {
				undoManager.checkpoint();
				model.deleteSelection(true);
			} else if(event.keyCode == '1') {
				checkpointForDurationChange();
				model.setDurationType(DurationType.WHOLE);
			} else if(event.keyCode == '2') {
				checkpointForDurationChange();
				model.setDurationType(DurationType.HALF);
			} else if(event.keyCode == '3') {
				checkpointForDurationChange();
				model.setDurationType(DurationType.QUARTER);
			} else if(event.keyCode == '4') {
				checkpointForDurationChange();
				model.setDurationType(DurationType.EIGHTH);
			} else if(event.keyCode == '5') {
				checkpointForDurationChange();
				model.setDurationType(DurationType.SIXTEENTH);
			} else if(event.keyCode == '6') {
				checkpointForDurationChange();
				model.setDurationType(DurationType.THIRTYSECOND);
			} else if(event.keyCode == '.') {
				checkpointForDurationChange();
				model.setDots((model.getDots() == 1) ? 0 : 1);
			} else if(event.keyCode == 'r') {
				model.setRest(!model.getRest());
			} else if(event.keyCode == SWT.SPACE) {
				togglePlayPause();
			} else if(event.keyCode >= 'a' && event.keyCode <= 'g') {
				undoManager.checkpoint();
				model.insertNote(Character.toUpperCase((char) event.keyCode));
			} else if(event.keyCode == SWT.ARROW_UP) {
				checkpointForPitchShift();
				model.shiftSelectionPitch(1);
			} else if(event.keyCode == SWT.ARROW_DOWN) {
				checkpointForPitchShift();
				model.shiftSelectionPitch(-1);
			}
		} else if(event.stateMask == SWT.CONTROL) {
			if(event.keyCode == SWT.DEL) {
				undoManager.checkpoint();
				model.deleteSelection(false);
			} else if(event.keyCode == SWT.ARROW_UP) {
				checkpointForPitchShift();
				model.shiftSelectionOctave(1);
			} else if(event.keyCode == SWT.ARROW_DOWN) {
				checkpointForPitchShift();
				model.shiftSelectionOctave(-1);
			} else if(event.keyCode == 'c') {
				model.copySelection();
			} else if(event.keyCode == 'v') {
				undoManager.checkpoint();
				model.paste();
			} else if(event.keyCode == 'z') {
				undo();
			} else if(event.keyCode == 'y') {
				redo();
			} else if(event.keyCode == 'b') {
				insertBarline();
			}
		} else if(event.stateMask == SWT.SHIFT) {
			if(event.keyCode >= 'a' && event.keyCode <= 'g') {
				undoManager.checkpoint();
				model.addNoteToSelectChords(Character.toUpperCase((char) event.keyCode));
			}
		} else if(event.stateMask == SWT.ALT) {
			if(event.keyCode >= '1' && event.keyCode <= '4') {
				model.setCurrentVoiceNumber(event.keyCode - '0');
			}
		}
		
		if(event.keyCode == SWT.ARROW_LEFT) {
			model.selectPrev((event.stateMask & (SWT.SHIFT)) > 0, (event.stateMask & (SWT.CONTROL)) > 0);
		} else if(event.keyCode == SWT.ARROW_RIGHT) {
			model.selectNext((event.stateMask & (SWT.SHIFT)) > 0, (event.stateMask & (SWT.CONTROL)) > 0);
		}
	}
	
	/**
	 * Returns whether a note or rest is selected, so a duration change would edit the score.
	 */
	private boolean hasSelectedNotesOrRests() {
		for(Selectable item:model.getSelectedItems()) {
			if(item instanceof Note || item instanceof Rest) {
				return true;
			}
		}
		return false;
	}
	
	private void checkpointForDurationChange() {
		if(hasSelectedNotesOrRests()) {
			undoManager.checkpoint();
		}
	}
	
	private void checkpointForPitchShift() {
		for(Selectable item:model.getSelectedItems()) {
			if(item instanceof Note) {
				undoManager.checkpoint();
				return;
			}
		}
	}
	
	/**
	 * Adds a bar at the end of the score.
	 */
	private void addBar() {
		undoManager.checkpoint();
		model.addBar();
		composite.redraw();
	}

	/**
	 * Removes the last bar of the score, if there is more than one.
	 */
	private void removeLastBar() {
		if(model.getMeasures().size() > 1) {
			undoManager.checkpoint();
			model.removeLastBar();
			composite.redraw();
		}
	}

	/**
	 * Splits the measure at the cursor by inserting a barline, if there is a cursor.
	 */
	private void insertBarline() {
		if(model.canInsertBarline()) {
			undoManager.checkpoint();
			model.insertBarline();
			composite.redraw();
		}
	}
	
	/**
	 * Starts playing from the selection. If playback is paused and the
	 * selection has not been changed since it paused, resumes from the
	 * paused position instead; if the user selected a note while paused,
	 * starts from that note.
	 */
	private void playPlayback() {
		if(player.isPaused()) {
			if(selectionChangedWhilePaused) {
				selectionChangedWhilePaused = false;
				player.playFrom(model, model.getSelectionStartTime());
			} else {
				player.resume();
			}
		} else if(!player.isPlaying()) {
			player.playFrom(model, model.getSelectionStartTime());
		}
		updateTransportItems();
	}

	/**
	 * Pauses playback at the current position.
	 */
	private void pausePlayback() {
		boolean wasPlaying = player.isPlaying();
		player.pause();
		if(wasPlaying) {
			selectionChangedWhilePaused = false;
		}
		updateTransportItems();
	}

	/**
	 * Plays or pauses playback, for the space bar and the Playback menu.
	 */
	private void togglePlayPause() {
		if(player.isPlaying()) {
			pausePlayback();
		} else {
			playPlayback();
		}
	}

	/**
	 * Goes to the beginning of the score, selecting the first item. If the score
	 * is playing it carries on playing from the beginning, otherwise playback
	 * stops (which also clears a pause).
	 */
	private void goToBeginning() {
		selectionChangedWhilePaused = false;
		if(player.isPlaying()) {
			player.playFrom(model, 0);
		} else {
			player.stop();
		}

		model.selectItemsAtTime(0);
		composite.redraw();
		updateTransportItems();
	}

	/**
	 * Updates the playback buttons to match the playback state. The combined
	 * play/pause button shows pause while playing and play otherwise.
	 */
	private void updateTransportItems() {
		boolean playing = player.isPlaying();

		if(beginningItem != null && !beginningItem.isDisposed()) {
			beginningItem.setEnabled(true);
		}
		if(playPauseItem != null && !playPauseItem.isDisposed()) {
			playPauseItem.setEnabled(true);
			playPauseItem.setImage(playing ? ToolbarImages.getPauseImage() : ToolbarImages.getPlayImage());
			playPauseItem.setToolTipText(playing ? "Pause" : "Play");
		}
	}
	
	private void undo() {
		undoManager.undo();
		composite.redraw();
	}
	
	private void redo() {
		undoManager.redo();
		composite.redraw();
	}
	
	/**
	 * Creates the toolbar items on the first call, and on every call updates
	 * their selections in place to match the model. The items are never
	 * disposed and recreated: rebuilding them on every key press (including
	 * Alt, while GTK is activating menu mnemonics) could leave the toolbar
	 * empty.
	 */
	private void refreshToolbarItems(ToolBar toolbar) {
		if(insertItem == null) {
			createToolbarItems(toolbar);
		}

		insertItem.setSelection(currentTool == noteEntryTool);
		moveItem.setSelection(currentTool == moveTool);
		for(int x = 0; x < voiceItems.length; x++) {
			voiceItems[x].setSelection(x == model.getCurrentVoiceNumber() - 1);
		}
		durationItems.forEach((type, item) -> item.setSelection(model.getDurationType() == type));
		dotItem.setSelection(model.getDots() == 1);
		restItem.setSelection(model.getRest());

		updateTransportItems();
	}

	private void createToolbarItems(ToolBar toolbar) {
		insertItem = new ToolItem(toolbar, SWT.CHECK);
		insertItem.setImage(ToolbarImages.getInsertImage());

		moveItem = new ToolItem(toolbar, SWT.CHECK);
		moveItem.setImage(ToolbarImages.getMoveImage());

		insertItem.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				if(insertItem.getSelection()) {
					moveItem.setSelection(false);
				}
				currentTool = (insertItem.getSelection() ? noteEntryTool : selectionTool);
			}
		});

		moveItem.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				if(moveItem.getSelection()) {
					insertItem.setSelection(false);
				}
				currentTool = (moveItem.getSelection() ? moveTool : selectionTool);
			}
		});

		addToolbarSeparator(toolbar);

		String[] voiceDescriptions = { "treble, upper", "bass, upper", "treble, lower", "bass, lower" };
		voiceItems = new ToolItem[Model.VOICE_COUNT];
		for(int voiceNumber = 1; voiceNumber <= Model.VOICE_COUNT; voiceNumber++) {
			int currentVoiceNumber = voiceNumber;
			ToolItem voiceItem = new ToolItem(toolbar, SWT.RADIO);
			voiceItem.setImage(ToolbarImages.getVoiceImage(voiceNumber));
			voiceItem.setToolTipText("Voice " + voiceNumber + " (" + voiceDescriptions[voiceNumber - 1] + ")");
			voiceItem.addSelectionListener(new SelectionAdapter() {
				public void widgetSelected(SelectionEvent event) {
					if(voiceItem.getSelection()) {
						model.setCurrentVoiceNumber(currentVoiceNumber);
						composite.redraw();
					}
				}
			});
			voiceItems[voiceNumber - 1] = voiceItem;
		}

		addToolbarSeparator(toolbar);

		durationItems.put(DurationType.WHOLE, addToolbarRadioItem(toolbar, ToolbarImages.createImage(DurationType.WHOLE), () -> {
			checkpointForDurationChange();
			model.setDurationType(DurationType.WHOLE);
			composite.redraw();
		}));

		durationItems.put(DurationType.HALF, addToolbarRadioItem(toolbar, ToolbarImages.createImage(DurationType.HALF), () -> {
			checkpointForDurationChange();
			model.setDurationType(DurationType.HALF);
			composite.redraw();
		}));

		durationItems.put(DurationType.QUARTER, addToolbarRadioItem(toolbar, ToolbarImages.createImage(DurationType.QUARTER), () -> {
			checkpointForDurationChange();
			model.setDurationType(DurationType.QUARTER);
			composite.redraw();
		}));

		durationItems.put(DurationType.EIGHTH, addToolbarRadioItem(toolbar, ToolbarImages.createImage(DurationType.EIGHTH), () -> {
			checkpointForDurationChange();
			model.setDurationType(DurationType.EIGHTH);
			composite.redraw();
		}));

		durationItems.put(DurationType.SIXTEENTH, addToolbarRadioItem(toolbar, ToolbarImages.createImage(DurationType.SIXTEENTH), () -> {
			checkpointForDurationChange();
			model.setDurationType(DurationType.SIXTEENTH);
			composite.redraw();
		}));

		durationItems.put(DurationType.THIRTYSECOND, addToolbarRadioItem(toolbar, ToolbarImages.createImage(DurationType.THIRTYSECOND), () -> {
			checkpointForDurationChange();
			model.setDurationType(DurationType.THIRTYSECOND);
			composite.redraw();
		}));

		addToolbarSeparator(toolbar);

		dotItem = new ToolItem(toolbar, SWT.CHECK);
		dotItem.setImage(ToolbarImages.getDotImage());
		dotItem.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				checkpointForDurationChange();
				model.setDots(dotItem.getSelection() ? 1 : 0);
				composite.redraw();
			}
		});

		addToolbarSeparator(toolbar);

		restItem = new ToolItem(toolbar, SWT.CHECK);
		restItem.setImage(ToolbarImages.getRestImage());
		restItem.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				model.setRest(restItem.getSelection());
				composite.redraw();
			}
		});

		addToolbarSeparator(toolbar);

		beginningItem = new ToolItem(toolbar, SWT.PUSH);
		beginningItem.setImage(ToolbarImages.getBeginningImage());
		beginningItem.setToolTipText("Go to beginning");
		beginningItem.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				goToBeginning();
			}
		});

		playPauseItem = new ToolItem(toolbar, SWT.PUSH);
		playPauseItem.setImage(player.isPlaying() ? ToolbarImages.getPauseImage() : ToolbarImages.getPlayImage());
		playPauseItem.setToolTipText(player.isPlaying() ? "Pause" : "Play");
		playPauseItem.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				togglePlayPause();
			}
		});
	}

	/**
	 * Adds a separator between groups of toolbar items.
	 */
	private static void addToolbarSeparator(ToolBar toolbar) {
		ToolItem separator = new ToolItem(toolbar, SWT.SEPARATOR);
		separator.setWidth(9);
	}

	private ToolItem addToolbarRadioItem(ToolBar toolbar, Image image, Runnable runnable) {
		ToolItem item = new ToolItem(toolbar, SWT.RADIO);
		item.setImage(image);
		item.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				runnable.run();
			}
		});
		return item;
	}

	private void createMenu() {
		MenuBuilder menuBuilder = new MenuBuilder(shell, commandList);
		
		menuBuilder.addMenu("File")
			.addItem("&New\tCtrl+N").addSelectionListener(() -> newFile())
			.setAccelerator(SWT.CONTROL |  'n')
			.addItem("&Open\tCtrl+O").addSelectionListener(() -> {
				String selected = selectOpenLocationWithDialog("*.pgn", "*.musicxml", "*.xml", "*.*");
				if(selected != null) {
					try {
						open(selected);
					} catch(Exception e) {
						displayException(e);
					}
				}
			})
			.setAccelerator(SWT.CONTROL | 'o')
			.addSeparator()
			.addItem("&Save\tCtrl+S").addSelectionListener(() -> {
				try {
					save();
				} catch(Exception e) {
					displayException(e);
				}
			})
			.setAccelerator(SWT.CONTROL | 's')
			.addItem("Save &As...\tShift+Ctrl+S").addSelectionListener(() -> {
				String selected = selectSaveLocationWithDialog("Untitled.pgn", "*.pgn", "*.*");
				if(selected != null) {
					try {
						saveAs(selected);
					} catch(Exception e) {
						displayException(e);
					}
				}
			})
			.setAccelerator(SWT.CONTROL | SWT.SHIFT | 's')
			.addSeparator()
			.addItem("&Import MusicXML...").addSelectionListener(() -> {
				String selected = selectOpenLocationWithDialog("*.musicxml", "*.xml", "*.*");
				if(selected != null) {
					try {
						importMusicXml(selected);
					} catch(Exception e) {
						displayException(e);
					}
				}
			})
			.addItem("&Export MusicXML...").addSelectionListener(() -> {
				String selected = selectSaveLocationWithDialog("Untitled.musicxml", "*.musicxml", "*.xml", "*.*");
				if(selected != null) {
					try {
						exportMusicXml(selected);
					} catch(Exception e) {
						displayException(e);
					}
				}
			})
			.addSeparator()
			.addItem("Run Command...\tCtrl+3").addSelectionListener(() -> runCommand()).setAccelerator(SWT.CONTROL | '3')
			.addSeparator()
			.addItem("E&xit\tCtrl+Q").addSelectionListener(() -> shell.dispose())
			.setAccelerator(SWT.CONTROL |  'q');
		
		menuBuilder.addMenu("&Edit")
			.addItem("&Undo\tCtrl+Z").addSelectionListener(this::undo)
			.setAccelerator(SWT.CONTROL | 'z')
			.addItem("&Redo\tCtrl+Y").addSelectionListener(this::redo)
			.setAccelerator(SWT.CONTROL | 'y')
			.addSeparator()
			.addItem("&Copy\tCtrl+C").addSelectionListener(() -> model.copySelection())
			.setAccelerator(SWT.CONTROL | 'c')
			.addItem("&Paste\tCtrl+V").addSelectionListener(() -> {
				undoManager.checkpoint();
				model.paste();
				composite.redraw();
			})
			.setAccelerator(SWT.CONTROL | 'v')
			.addSeparator()
			.addItem("Insert &Barline\tCtrl+B").addSelectionListener(this::insertBarline)
			.setAccelerator(SWT.CONTROL | 'b')
			.addSeparator()
			.addItem("Fill &Rests").addSelectionListener(() -> {
				undoManager.checkpoint();
				model.fillRests();
				composite.redraw();
			});
		
		menuBuilder.addMenu("&Score")
			.addItem("&Time Signature...").addSelectionListener(this::changeTimeSignature)
			.addItem("&Key Signature...").addSelectionListener(this::changeKeySignature)
			.addSeparator()
			.addItem("&Add Bar").addSelectionListener(this::addBar)
			.addItem("&Remove Last Bar").addSelectionListener(this::removeLastBar);
		
		menuBuilder.addMenu("&Playback")
			.addItem("&Play/Pause\tSpace").addSelectionListener(this::togglePlayPause)
			.addItem("&Pause").addSelectionListener(this::pausePlayback)
			.addItem("Go to &Beginning").addSelectionListener(this::goToBeginning)
			.addSeparator()
			.addItem("&Tempo...").addSelectionListener(this::changeTempo);
		
		menuBuilder.build();
	}
	
	/**
	 * Opens a dialog to change the time signature from the cursor measure onwards.
	 */
	private void changeTimeSignature() {
		TimeSig current = model.getCurrentTimeSig();

		Shell dialog = createDialogShell("Time Signature");
		new Label(dialog, SWT.NONE).setText("Beats per bar:");

		Spinner upperSpinner = new Spinner(dialog, SWT.BORDER);
		upperSpinner.setLayoutData(new GridDataBuilder().fillHorizontal().build());
		upperSpinner.setMinimum(1);
		upperSpinner.setMaximum(9);
		upperSpinner.setSelection(Math.max(1, Math.min(9, current.getUpperCount())));

		new Label(dialog, SWT.NONE).setText("Beat unit:");

		Combo lowerCombo = new Combo(dialog, SWT.READ_ONLY);
		lowerCombo.setLayoutData(new GridDataBuilder().fillHorizontal().build());
		lowerCombo.setItems(new String[] { "1", "2", "4", "8" });
		int[] beatUnits = { 1, 2, 4, 8 };
		int lowerIndex = 3;
		for(int x = 0; x < beatUnits.length; x++) {
			if(beatUnits[x] == current.getLowerCount()) {
				lowerIndex = x;
			}
		}
		lowerCombo.select(lowerIndex);

		Button okButton = createDialogButton(dialog, "OK");
		Button cancelButton = createDialogButton(dialog, "Cancel");
		okButton.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				TimeSig timeSig = new TimeSig(upperSpinner.getSelection(), beatUnits[lowerCombo.getSelectionIndex()]);
				if(!timeSig.equals(current)) {
					undoManager.checkpoint();
					model.setTimeSig(timeSig);
					composite.redraw();
				}
				dialog.dispose();
			}
		});
		cancelButton.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				dialog.dispose();
			}
		});

		dialog.setDefaultButton(okButton);
		openDialog(dialog);
	}

	/**
	 * Opens a dialog to change the key signature from the cursor measure onwards.
	 */
	private void changeKeySignature() {
		KeySig current = model.getCurrentKeySig();
		String[] keyNames = {
			"C♭ major", "G♭ major", "D♭ major", "A♭ major", "E♭ major", "B♭ major", "F major",
			"C major", "G major", "D major", "A major", "E major", "B major", "F♯ major", "C♯ major"
		};

		Shell dialog = createDialogShell("Key Signature");
		new Label(dialog, SWT.NONE).setText("Key:");

		Combo keyCombo = new Combo(dialog, SWT.READ_ONLY);
		keyCombo.setLayoutData(new GridDataBuilder().fillHorizontal().build());
		keyCombo.setItems(keyNames);
		keyCombo.select(current.getFifths() + 7);

		Button okButton = createDialogButton(dialog, "OK");
		Button cancelButton = createDialogButton(dialog, "Cancel");
		okButton.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				KeySig keySig = new KeySig(keyCombo.getSelectionIndex() - 7);
				if(keySig.getFifths() != current.getFifths()) {
					undoManager.checkpoint();
					model.setKeySig(keySig);
					composite.redraw();
				}
				dialog.dispose();
			}
		});
		cancelButton.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				dialog.dispose();
			}
		});

		dialog.setDefaultButton(okButton);
		openDialog(dialog);
	}

	/**
	 * Opens a dialog to set the tempo of the score. If playback is playing or
	 * paused, the new tempo also takes effect immediately.
	 */
	private void changeTempo() {
		Shell dialog = createDialogShell("Tempo");
		new Label(dialog, SWT.NONE).setText("Tempo (quarter notes per minute):");

		Spinner tempoSpinner = new Spinner(dialog, SWT.BORDER);
		tempoSpinner.setLayoutData(new GridDataBuilder().fillHorizontal().build());
		tempoSpinner.setMinimum(20);
		tempoSpinner.setMaximum(300);
		tempoSpinner.setSelection(Math.max(20, Math.min(300, model.getTempoBpm())));

		Button okButton = createDialogButton(dialog, "OK");
		Button cancelButton = createDialogButton(dialog, "Cancel");
		okButton.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				int bpm = tempoSpinner.getSelection();
				if(bpm != model.getTempoBpm()) {
					undoManager.checkpoint();
					model.setTempoBpm(bpm);
					player.setBpm(bpm);
				}
				dialog.dispose();
			}
		});
		cancelButton.addSelectionListener(new SelectionAdapter() {
			public void widgetSelected(SelectionEvent event) {
				dialog.dispose();
			}
		});

		dialog.setDefaultButton(okButton);
		openDialog(dialog);
	}

	private Shell createDialogShell(String title) {
		Shell dialog = new Shell(shell, SWT.DIALOG_TRIM | SWT.APPLICATION_MODAL);
		dialog.setText(title);
		dialog.setLayout(new GridLayoutBuilder().numColumns(2).horizontalSpacing(10).verticalSpacing(10).marginWidth(12).marginHeight(12).build());
		return dialog;
	}

	private static Button createDialogButton(Shell dialog, String text) {
		Button button = new Button(dialog, SWT.PUSH);
		button.setText(text);
		button.setLayoutData(new GridDataBuilder().fillHorizontal().build());
		return button;
	}

	/**
	 * Opens a dialog shell and runs a nested event loop until it is closed.
	 */
	private void openDialog(Shell dialog) {
		dialog.pack();

		org.eclipse.swt.graphics.Rectangle parentBounds = shell.getBounds();
		org.eclipse.swt.graphics.Rectangle dialogBounds = dialog.getBounds();
		dialog.setLocation(
			parentBounds.x + (parentBounds.width - dialogBounds.width) / 2,
			parentBounds.y + (parentBounds.height - dialogBounds.height) / 2);

		dialog.open();

		Display display = Display.getCurrent();
		while(!dialog.isDisposed()) {
			if(!display.readAndDispatch()) {
				display.sleep();
			}
		}
	}

	private void runCommand() {
		RunCommand runCommand = new RunCommand(shell);
		runCommand.setSearchFunction(findText -> commandList.findCommands(findText));
		String result = runCommand.open();
		if(result != null) {
			commandList.runCommand(result);
		}
	}

	private void newFile() {
		player.stop();
		try {
			// Reset the model by loading the state of a fresh one.
			ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
			new Model().save(outputStream);
			
			model.deselectAll();
			model.load(new ByteArrayInputStream(outputStream.toByteArray()));
			model.setCurrentVoiceNumber(1);
			
			undoManager.clear();
			currentFile = null;
			shell.setText("ScoreEdit");
			composite.redraw();
			updateTransportItems();
		} catch(IOException | JDOMException e) {
			displayException(e);
		}
	}

	private void open(String path) throws IOException, JDOMException {
		player.stop();
		try(InputStream inputStream = new FileInputStream(path)) {
			model.deselectAll();
			model.loadScore(inputStream);
		}
		
		undoManager.clear();
		// A MusicXML file opened here is not overwritten with the internal
		// format by Save; saving it asks for a new location instead.
		currentFile = isMusicXmlPath(path) ? null : path;
		shell.setText("ScoreEdit - " + new File(path).getName());
		composite.redraw();
		updateTransportItems();
	}

	/**
	 * Imports a MusicXML file, replacing the current score. The imported file
	 * is not remembered as the current file, so Save writes the internal
	 * format to a new location.
	 */
	private void importMusicXml(String path) throws IOException, JDOMException {
		player.stop();
		try(InputStream inputStream = new FileInputStream(path)) {
			model.deselectAll();
			model.loadScore(inputStream);
		}

		undoManager.clear();
		currentFile = null;
		shell.setText("ScoreEdit - " + new File(path).getName());
		composite.redraw();
		updateTransportItems();
	}

	/**
	 * Exports the current score as MusicXML, without changing the current file.
	 */
	private void exportMusicXml(String path) throws IOException {
		try(OutputStream outputStream = new FileOutputStream(path)) {
			model.saveMusicXml(outputStream);
		}
	}

	private static boolean isMusicXmlPath(String path) {
		String lowerPath = path.toLowerCase();
		return lowerPath.endsWith(".musicxml") || lowerPath.endsWith(".xml") || lowerPath.endsWith(".mxl");
	}

	private void save() throws IOException {
		if(currentFile == null) {
			String selected = selectSaveLocationWithDialog("Untitled.pgn", "*.pgn", "*.*");
			if(selected != null) {
				saveAs(selected);
			}
		} else {
			saveAs(currentFile);
		}
	}

	private void saveAs(String path) throws IOException {
		try(OutputStream outputStream = new FileOutputStream(path)) {
			model.save(outputStream);
		}
		
		currentFile = path;
		shell.setText("ScoreEdit - " + new File(path).getName());
	}
	
	private String selectOpenLocationWithDialog(String... extensions) {
		FileDialog dialog = new FileDialog(shell, SWT.OPEN);
		dialog.setText("Open");
		dialog.setFilterExtensions(extensions);
		
		return dialog.open();
	}
	
	private String selectSaveLocationWithDialog(String defaultName, String... extensions) {
		FileDialog dialog = new FileDialog(shell, SWT.SAVE);
		dialog.setText("Save");
		dialog.setFilterExtensions(extensions);
		dialog.setFileName(defaultName);
		
		return dialog.open();
	}
	
	private void displayException(Exception e) {
		MessageBox messageBox = new MessageBox(shell);
		messageBox.setText("Error");
		messageBox.setMessage(e.getMessage() == null ? e.toString() : e.getMessage());
		e.printStackTrace();
		
		messageBox.open();
	}

	/**
	 * Shows, sizes and positions the scrollbars to match how much of the page
	 * is outside the visible area at the current zoom and pan. A scrollbar is
	 * hidden when the whole page fits in that direction.
	 */
	private void updateScrollBars() {
		if(updatingScrollBars || horizontalScrollBar == null || horizontalScrollBar.isDisposed() || composite.isDisposed()) {
			return;
		}

		updatingScrollBars = true;
		try {
			Rectangle clientArea = composite.getClientArea();
			if(clientArea.width <= 0 || clientArea.height <= 0) {
				return;
			}

			panAndZoomHandler.setContentSize(PAGE_WIDTH, pageHeight, clientArea.width, clientArea.height);

			float scale = panAndZoomHandler.getScale();
			int horizontalMaximum = (int) Math.ceil(scale * (PAGE_WIDTH + PanAndZoomHandler.PAGE_MARGIN));
			int verticalMaximum = (int) Math.ceil(scale * (pageHeight + PanAndZoomHandler.PAGE_MARGIN));
			int horizontalSelection = (int) Math.round(scale * (PanAndZoomHandler.PAGE_MARGIN - panAndZoomHandler.getTx()));
			int verticalSelection = (int) Math.round(scale * (PanAndZoomHandler.PAGE_MARGIN - panAndZoomHandler.getTy()));

			updateScrollBar(horizontalScrollBar, horizontalMaximum, clientArea.width, horizontalSelection);
			updateScrollBar(verticalScrollBar, verticalMaximum, clientArea.height, verticalSelection);
		} finally {
			updatingScrollBars = false;
		}
	}

	private void updateScrollBar(ScrollBar scrollBar, int maximum, int thumb, int selection) {
		boolean needed = maximum > thumb;

		scrollBar.setMinimum(0);
		scrollBar.setThumb(Math.max(1, thumb));
		scrollBar.setMaximum(Math.max(maximum, thumb));
		scrollBar.setPageIncrement(Math.max(1, thumb));
		scrollBar.setIncrement(Math.max(1, thumb / 10));

		int maxSelection = Math.max(0, scrollBar.getMaximum() - thumb);
		scrollBar.setSelection(Math.max(0, Math.min(maxSelection, selection)));
		scrollBar.setVisible(needed);
	}

	private void drawScore(ScoreCanvas canvas) {
		List<Row> rows = new MeasureLayout(PAGE_WIDTH - 100, model.getMeasures()).getRows();
		
		pageHeight = Math.max(3000, SYSTEM_SPACING * rows.size() + 100);
		
		drawPage(canvas, 0, 0, PAGE_WIDTH + 50, pageHeight);
		
		int startY = 150;
		
		Measure previousMeasure = null;
		
		for(Row row:rows) {
			Measure previousMeasureOnLine = null;
			
			// The final system ends at its final barline part-way across the
			// page, rather than its staff lines running on to the margin.
			int systemEndX = PAGE_WIDTH;
			if(row == rows.get(rows.size() - 1)) {
				systemEndX = 100;
				Measure widthPreviousMeasureOnLine = null;
				Measure widthPreviousMeasure = previousMeasure;
				for(Measure measure:row.getMeasures()) {
					systemEndX += MEASURE_SPACING + measure.getWidth(widthPreviousMeasureOnLine, widthPreviousMeasure);
					widthPreviousMeasureOnLine = measure;
					widthPreviousMeasure = measure;
				}
			}
			
			drawSystem(canvas, 50, systemEndX, startY);
			
			Divider measureSpacingDividor = new Divider(row.getExtraWidth(), row.getMeasures().size());
			
			int x = 100;
			for(Measure measure:row.getMeasures()) {
				int extraMeasureWidth = measureSpacingDividor.next();
				
				x += MEASURE_SPACING;
				measure.drawMeasure(canvas, x, startY, extraMeasureWidth, previousMeasureOnLine, previousMeasure);
				int measureWidth = measure.getWidth(previousMeasureOnLine, previousMeasure) + extraMeasureWidth;
				canvas.setMeasureBounds(measure, x - MEASURE_SPACING, startY, measureWidth + MEASURE_SPACING, 8*8 + Clef.BASS.getOffset());
				x += measureWidth;
				boolean finalBarline = measure == model.getMeasures().get(model.getMeasures().size() - 1);
				drawBarLine(canvas, measure, x, startY, finalBarline);
				
				previousMeasure = measure;
				previousMeasureOnLine = measure;
			}
			
			startY += SYSTEM_SPACING;
		}
	}

	private void drawPage(ScoreCanvas canvas, int startX, int startY, int pageWidth, int pageHeight) {
		canvas.fillRectangle(startX, startY, pageWidth, pageHeight);
	}

	private void drawBarLine(ScoreCanvas canvas, Measure measure, int startX, int startY, boolean finalBarline) {
		int height = 8*8 + 8*8 + STAFF_SPACING;
		Barline barline = measure.getBarline();
		
		if(finalBarline) {
			// The double bar at the end of the piece: a thin line then a thick one.
			canvas.drawLine(barline.isSelected() ? 6 : 2, SWT.CAP_SQUARE, startX - 7, startY, startX - 7, startY + height, barline.isSelected());
			canvas.drawLine(barline.isSelected() ? 10 : 6, SWT.CAP_SQUARE, startX, startY, startX, startY + height, barline.isSelected());
			canvas.setSelectableBounds(barline, startX - 10, startY, 20, height);
		} else {
			canvas.drawLine(barline.isSelected() ? 6 : 2, SWT.CAP_SQUARE, startX, startY, startX, startY + height, barline.isSelected());
			canvas.setSelectableBounds(barline, startX - 8, startY, 16, height);
		}
	}
	
	private void drawSystem(ScoreCanvas canvas, int startX, int endX, int startY) {
		canvas.drawLine(2, SWT.CAP_SQUARE, startX, startY, startX, startY + STAFF_SPACING + 8*8 + 8*8);
		drawStaff(canvas, Clef.TREBLE, startX, endX, startY);
		drawStaff(canvas, Clef.BASS, startX, endX, startY + STAFF_SPACING + 8*8);
	}

	private void drawStaff(ScoreCanvas canvas, Clef clef, int startX, int endX, int startY) {
		for(int y = 0; y <= 64; y += 16) {
			canvas.drawLine(2, SWT.CAP_SQUARE, startX, y + startY, endX, y + startY);
		}
		
		if(clef == Clef.TREBLE) {
			canvas.drawText(FetaFont.TREBLECLEF, startX + 20, startY, false);
		} else if(clef == Clef.BASS) {
			canvas.drawText(FetaFont.BASSCLEF, startX + 20, startY - 33, false);
		}
	}
	
	private static File createFont() {
		try {
			File file = Files.createTempFile("mscore", ".ttf").toFile();
			file.deleteOnExit();
			try(InputStream inputStream = Main.class.getResourceAsStream("/resource/mscore.ttf")) {
				try(OutputStream outputStream = new FileOutputStream(file)) {
					IOUtils.copy(inputStream, outputStream);
					return file;
				}
			}
		} catch(IOException e) {
			throw new RuntimeException("Error loading font", e);
		}
	}

	private float[] transform(float x, float y) {
		Transform transform = panAndZoomHandler.getTransform();
		transform.invert();
		float[] position = { x, y };
		transform.transform(position);
		transform.dispose();
		return position;
	}

	public static void main(String[] args) {
		File fontFile = createFont();
		boolean fontLoaded = loadFontWithFontConfig(fontFile);
		
		Display display = new Display();
		
		if(!fontLoaded) {
			display.loadFont(fontFile.getAbsolutePath());
		}
		
		Shell shell = new Shell(display, SWT.SHELL_TRIM);
		
		Main main = new Main(shell);
		
		shell.setVisible(true);
		shell.setSize(1100, 800);
		shell.setText("ScoreEdit");
		
		main.composite.setFocus();
		
		while(!shell.isDisposed()) {
			while(!display.readAndDispatch()) {
				display.sleep();
			}
		}
		
		display.dispose();
	}
	
	/**
	 * Gives the toolbar a light background. On GTK a CSS provider is used, because
	 * plain setBackground() is ignored by themes that paint the toolbar with a
	 * background image.
	 */
	private static void styleToolbar(ToolBar toolbar) {
		if(!"gtk".equals(SWT.getPlatform())) {
			toolbar.setBackground(Display.getCurrent().getSystemColor(SWT.COLOR_WHITE));
			return;
		}
		try {
			Class<?> os = Class.forName("org.eclipse.swt.internal.gtk.OS");
			
			long screen = (Long) os.getMethod("gdk_screen_get_default").invoke(null);
			long provider = (Long) os.getMethod("gtk_css_provider_new").invoke(null);
			
			byte[] css = (
				"toolbar { background-image: none; background-color: #ffffff; border: none; }" +
				"toolbar * { background-image: none; }" +
				"toolbar *:hover { background-color: #f2f2f2; }" +
				"toolbar *:checked { background-color: #dcdcdc; }"
			).getBytes(StandardCharsets.UTF_8);
			
			os.getMethod("gtk_css_provider_load_from_data", long.class, byte[].class, long.class, long[].class)
					.invoke(null, provider, css, (long) css.length, null);
			
			int priority = (Integer) os.getField("GTK_STYLE_PROVIDER_PRIORITY_APPLICATION").get(null);
			os.getMethod("gtk_style_context_add_provider_for_screen", long.class, long.class, int.class)
					.invoke(null, screen, provider, priority);
		} catch(Exception e) {
			toolbar.setBackground(Display.getCurrent().getSystemColor(SWT.COLOR_WHITE));
		}
	}
	
	/**
	 * Loads the music font into fontconfig before the Display is created.
	 * On GTK, Pango's font map is created while the Display is initialized, so
	 * fonts loaded with Display.loadFont() afterwards are never seen by Pango.
	 */
	private static boolean loadFontWithFontConfig(File fontFile) {
		if(!"gtk".equals(SWT.getPlatform())) {
			return false;
		}
		try {
			Class<?> os = Class.forName("org.eclipse.swt.internal.gtk.OS");
			Class<?> converter = Class.forName("org.eclipse.swt.internal.Converter");
			
			byte[] path = (byte[]) converter.getMethod("wcsToMbcs", String.class, boolean.class)
					.invoke(null, fontFile.getAbsolutePath(), true);
			
			return (Boolean) os.getMethod("FcConfigAppFontAddFile", long.class, byte[].class)
					.invoke(null, 0L, path);
		} catch(Exception e) {
			return false;
		}
	}
}