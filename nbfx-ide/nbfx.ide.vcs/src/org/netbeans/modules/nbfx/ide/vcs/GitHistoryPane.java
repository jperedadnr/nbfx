/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.netbeans.modules.nbfx.ide.vcs;

import java.io.IOException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Separator;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;
import org.netbeans.api.nbfx.icons.ToolIcons;
import org.netbeans.modules.nbfx.ide.diff.DiffPair;
import org.netbeans.modules.nbfx.ide.diff.DiffPanel;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Change;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Commit;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Criteria;
import org.netbeans.modules.nbfx.ide.vcs.HistoryRows.ActionsRow;
import org.netbeans.modules.nbfx.ide.vcs.HistoryRows.CommitRow;
import org.netbeans.modules.nbfx.ide.vcs.HistoryRows.Field;
import org.netbeans.modules.nbfx.ide.vcs.HistoryRows.FileRow;
import org.netbeans.modules.nbfx.ide.vcs.HistoryRows.MoreRow;
import org.netbeans.modules.nbfx.ide.vcs.HistoryRows.Row;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsChangeKind;
import org.openide.util.NbBundle;
import org.openide.util.RequestProcessor;

/**
 * The summary of the History view, as NetBeans' Show History: the commits a search found, each
 * opened to its whole message and the files it changed, a filter over what was found, and the
 * Search Options the search is made with. It searches off the FX thread through its
 * {@link Reader}, and knows nothing of where it is shown.
 * <p>
 * It shows the commits in one of two ways, as NetBeans does: the <em>Summary</em>, a list with
 * the message of each, or the <em>Diff</em>, a table of them ({@link GitHistoryTable}) over the
 * diff of the file selected - what the commit did to it - or beside it. What is found, opened
 * and selected is the same in both.
 * <p>
 * It is made for some paths of a repository - a project, a folder, a file - and searches the
 * commits that changed them; Show All Files lists, for those commits, the files outside those
 * paths too. Must be made and used on the JavaFX Application Thread.
 * <p>
 * The history <em>of a file</em> ({@link #ofFile}), as the editor tab of the file shows it, is the
 * table over the diff alone, as NetBeans' History of an editor: the commits that changed the
 * file, with no files under them - each has the one - and the diff of the commit selected, with
 * the file as it is now or with what the commit changed of it. It has no summary and no Show All
 * Files: neither says anything of one file.
 *
 * @since 1.7
 */
final class GitHistoryPane extends BorderPane {

    /** What reads the history: git in the IDE, a stand-in in a test. Called off the FX thread. */
    interface Reader {

        /**
         * The commits {@code criteria} asks for, past the first {@code skip} of them. Gives up,
         * with a {@link CancellationException}, once {@code cancelled} says they are no longer
         * wanted: searched for again, or the pane closed.
         */
        GitHistory read(Criteria criteria, int skip, BooleanSupplier cancelled) throws IOException;

        /** All the files the commit {@code id} changed; gives up as {@link #read} does. */
        List<Change> changes(String id, BooleanSupplier cancelled) throws IOException;

        /**
         * The two sides of what {@code commit} did to the file of {@code change}: as it was
         * before, and as the commit left it. Gives up as {@link #read} does.
         */
        DiffPair diff(Commit commit, Change change, BooleanSupplier cancelled) throws IOException;

        /**
         * The file of {@code change} as {@code commit} left it, and the file at {@code current}
         * as it is now on disk. Gives up as {@link #read} does. What {@link #diff} reads, unless
         * told otherwise.
         *
         * @param current the path of the file now, relative to the root of the working tree
         */
        default DiffPair diffToCurrent(Commit commit, Change change, String current, BooleanSupplier cancelled)
                throws IOException {
            return diff(commit, change, cancelled);
        }
    }

    /** What the diff of the history of a file compares the file of the commit selected with. */
    enum Compare {
        /** The file as it is now, as NetBeans' Diff to Current. */
        CURRENT,
        /** The file as it was before the commit: what the commit did to it. */
        PREVIOUS
    }

    /**
     * Something to do with a commit, offered as a link under it and in its context menu.
     *
     * @param text what the link says
     * @param action what choosing it does; run on the FX thread
     */
    record CommitAction(String text, Runnable action) {
    }

    /**
     * Several at a time: a search that is given up ends its git and makes way, and one History
     * does not wait for another, nor the files of a commit for a search.
     */
    private static final RequestProcessor RP = new RequestProcessor("nbfx-git-history", 4);
    private static final PseudoClass FAILED = PseudoClass.getPseudoClass("failed");
    /** What of the width of the list the text of a commit does not have: arrow, padding, scroll bar. */
    private static final double TEXT_INSET = 48;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
            .withZone(ZoneId.systemDefault());
    private static final PseudoClass ADDED = PseudoClass.getPseudoClass("vcs-added");
    private static final PseudoClass MODIFIED = PseudoClass.getPseudoClass("vcs-modified");
    private static final PseudoClass DELETED = PseudoClass.getPseudoClass("vcs-deleted");
    private static final PseudoClass EXPANDED = PseudoClass.getPseudoClass("expanded");

    private final Reader reader;
    private final List<String> paths;
    /** Whether this is the history of one file: the table over the diff, and nothing else. */
    private final boolean ofFile;
    private final ComboBox<Compare> compare = new ComboBox<>();
    private final ListView<Row> list = new ListView<>();
    private final Label placeholder = new Label();
    /** The paths the commits are those of only, in the bar; not shown for a whole repository. */
    private final Label pathsNote = new Label();
    /** What says the paths in the bar: the note, or the way to the one path with its links. */
    private Node pathsShown = pathsNote;
    /** The same, in the table: a node is in one place. */
    private final Label tablePlaceholder = new Label();
    private final ToggleButton summaryMode = new ToggleButton(message("Git.history.mode.summary"));
    private final ToggleButton diffMode = new ToggleButton(message("Git.history.mode.diff"));
    private final Button nextDifference = toolButton(ToolIcons.view(ToolIcons.NEXT_MATCH), "Git.history.diff.next");
    private final Button previousDifference = toolButton(ToolIcons.view(ToolIcons.PREVIOUS_MATCH),
            "Git.history.diff.previous");
    private final ToggleButton beside = new ToggleButton();
    /** Of the history of a file: puts all of the file back as the commit selected has it. */
    private final Button revertAll = new Button();
    /** Of the history of a file: reads its commits again, and the diff of the one selected. */
    private final Button refresh = toolButton(ToolIcons.view(ToolIcons.REFRESH), "Git.history.refresh");
    /** Of the history of a file: opens Show History on it, with all there is to search by. */
    private final Hyperlink searchHistory = new Hyperlink(message("Git.history.searchHistory"));
    /** Whether the diff shown is with the file itself, edited there: it follows the file by itself. */
    private boolean diffEdits;
    /** The commits as the Diff lists them, and the diff of the file selected among them. */
    private final GitHistoryTable table;
    private final DiffPanel diff = new DiffPanel();
    private final SplitPane split = new SplitPane();
    /** The bar above the commits, until it is {@linkplain #takeToolBar() taken} elsewhere. */
    private final HBox bar;
    /** The rows - the list or the table - over what is said of a failure. */
    private final VBox rowsBox = new VBox();
    /** What the repository is in the middle of, above the commits, with what can be done about it. */
    private final Label noticeText = new Label();
    private final FlowPane noticeLinks = new FlowPane();
    private final FlowPane notice = new FlowPane(noticeText, noticeLinks);
    /** Counts the diffs asked for: one read for a selection that moved on is not shown. */
    private final AtomicLong diffs = new AtomicLong();
    /** The commit and the file the diff shown, or on its way, is of; {@code null} for none. */
    private String diffOf;
    /**
     * The commit and the file whose diff could not be read, while that is what is said: not
     * asked for again each time the rows are put in place, but when the user chooses its row.
     */
    private String diffFailed;
    /** What is said in place of a diff, or {@code null} while one is shown. */
    private String diffNote;
    /** How much of the room the commits have beside the diff; less than zero until told. */
    private double share = -1;
    private Runnable onLayoutChanged = () -> { };
    /** While the view is laid out from here: what changes then is not the user's doing. */
    private boolean arranging;
    /** What failed of what was asked for beside the search: more commits, the other files of one. */
    private final Label problem = new Label();
    /** What reading more commits failed with, until they are read or searched for again. */
    private String moreProblem;
    /**
     * What reading the other files of a commit failed with, by its id, until they are read or
     * asked for again. Kept on purpose while the row it is about is not there - the commit
     * closed, or filtered away - and left unsaid then by {@link #sayProblems()}: said again when
     * the row is back, without reading again what is known to fail. A new search forgets all.
     */
    private final Map<String, String> changesProblems = new LinkedHashMap<>();
    private final CheckBox showAll = new CheckBox(message("Git.history.showAll"));
    private final ComboBox<Field> field = new ComboBox<>();
    private final TextField contains = new TextField();
    private final TextField message = new TextField();
    private final TextField author = new TextField();
    private final TextField limit = new TextField(String.valueOf(Criteria.DEFAULT_LIMIT));
    private final CheckBox merges = new CheckBox(message("Git.history.merges"));
    private final TextField branch = new TextField();
    private final TextField from = new TextField();
    private final TextField to = new TextField();
    private final Button search = new Button(message("Git.history.search"));

    /** The commits found so far, and whether the search has more. */
    private final List<Commit> commits = new ArrayList<>();
    private boolean more;
    /** The ids of the commits that are opened. */
    private final Set<String> expanded = new HashSet<>();
    /** The ids of the commits, among those opened, whose message is shown whole: past its first line. */
    private final Set<String> wholeMessages = new HashSet<>();
    /** All the files of the commits they were read for, by id. */
    private final Map<String, List<Change>> allChanges = new HashMap<>();
    /** The ids of the commits whose files are being read: asked for once, and again if that fails. */
    private final Set<String> readingChanges = new HashSet<>();
    /** What the commits shown were searched with. */
    private Criteria searched;
    /** The commit the search shown started from, or {@code null} when that is not known. */
    private String startedFrom;
    /** Counts the searches: what an earlier one finds is no longer wanted. */
    private final AtomicLong searches = new AtomicLong();
    /** What can be done with a commit; nothing unless told. */
    private Function<Commit, List<CommitAction>> commitActions = commit -> List.of();
    private boolean hasCommitActions;
    private final ContextMenu menu = new ContextMenu();
    /** How many commits the rows shown have: none when the filter leaves only the row that asks for more. */
    private int shownCommits;
    /** How wide the list of what the filter is looked for in is, and how narrow it and the text get. */
    private static final double FIELD_WIDTH = 120;
    private static final double FIELD_MIN_WIDTH = 70;
    /** How wide the lists of the bar of the history of a file are: what is filtered by, and compared with. */
    private static final double FILE_FIELD_WIDTH = 90;
    private static final double FILE_COMPARE_WIDTH = 130;
    private static final double CONTAINS_MIN_WIDTH = 60;
    /** How much of the room the commits have beside the diff until the user says. */
    private static final double DEFAULT_SHARE = 1.0 / 3;
    private boolean searching;
    private boolean readingMore;
    private String failure;
    /** Whether the pane is closed: nothing more is read for it. */
    private boolean closed;

    /** The history of {@code paths}, relative to {@code root}, in the repository at {@code root}. */
    GitHistoryPane(Path root, List<String> paths) {
        this(reader(root), paths, false);
    }

    /**
     * The history of the file at {@code path}, relative to {@code root}, as its editor tab shows
     * it: see the class.
     */
    static GitHistoryPane ofFile(Path root, String path) {
        return new GitHistoryPane(reader(root), List.of(path), true);
    }

    private static Reader reader(Path root) {
        return new Reader() {
            @Override
            public GitHistory read(Criteria criteria, int skip, BooleanSupplier cancelled) throws IOException {
                return GitLog.read(root, criteria, skip, cancelled);
            }

            @Override
            public List<Change> changes(String id, BooleanSupplier cancelled) throws IOException {
                return GitLog.changes(root, id, cancelled);
            }

            @Override
            public DiffPair diff(Commit commit, Change change, BooleanSupplier cancelled) {
                return GitCommitDiff.pair(root, commit, change, cancelled);
            }

            @Override
            public DiffPair diffToCurrent(Commit commit, Change change, String current, BooleanSupplier cancelled) {
                return GitCommitDiff.toCurrent(root, commit, change, current, cancelled);
            }
        };
    }

    GitHistoryPane(Reader reader, List<String> paths) {
        this(reader, paths, false);
    }

    /**
     * @param ofFile whether {@code paths} is one file, whose history is shown as the editor tab
     *        of the file shows it
     */
    GitHistoryPane(Reader reader, List<String> paths, boolean ofFile) {
        this.reader = Objects.requireNonNull(reader);
        this.ofFile = ofFile;
        // No path, or the root itself, is the whole repository: nothing is searched for by path.
        this.paths = paths.stream().anyMatch(path -> path.matches("(\\./+)*\\.?")) ? List.of()
                : List.copyOf(paths);
        getStylesheets().add(Objects.requireNonNull(GitHistoryPane.class.getResource("history.css")).toExternalForm());
        getStyleClass().add("git-history");
        table = new GitHistoryTable(new GitHistoryTable.Host() {
            @Override
            public void opened(Commit commit, boolean open) {
                if (expanded.contains(commit.id()) != open) {
                    toggle(commit);
                }
            }

            @Override
            public void selected(Row row) {
                // Chosen by the user: what could not be read of it is asked for again.
                showDiffOf(row, true);
            }

            @Override
            public void showMore() {
                GitHistoryPane.this.showMore();
            }

            @Override
            public String moreText() {
                return GitHistoryPane.this.moreText();
            }

            @Override
            public List<CommitAction> actionsOf(Commit commit) {
                return GitHistoryPane.this.actionsOf(commit);
            }
        }, tablePlaceholder);
        bar = createBar();
        setTop(bar);
        problem.getStyleClass().add("git-history-problem");
        problem.setWrapText(true);
        problem.setMnemonicParsing(false);
        problem.setMaxWidth(Double.MAX_VALUE);
        sayProblems();
        VBox.setVgrow(createList(), Priority.ALWAYS);
        VBox.setVgrow(table.view(), Priority.ALWAYS);
        tablePlaceholder.getStyleClass().add("git-history-empty");
        tablePlaceholder.setWrapText(true);
        tablePlaceholder.setMnemonicParsing(false);
        tablePlaceholder.textProperty().bind(placeholder.textProperty());
        notice.getStyleClass().add("git-history-notice");
        noticeText.setWrapText(true);
        noticeText.setMnemonicParsing(false);
        setNotice(null, List.of());
        rowsBox.getChildren().setAll(notice, list, problem);
        split.getStyleClass().add("git-history-split");
        split.setOrientation(Orientation.VERTICAL);
        setCenter(rowsBox);
        // Of one file there is nothing to search for but its commits: no options, as in NetBeans.
        TitledPane options = createOptions();
        if (!ofFile) {
            setBottom(options);
        }
        showDiffNote(message("Git.history.diff.none"));
        if (ofFile) {
            // The table over the diff, from the start and for good.
            setDiffMode(true);
        }
        search();
    }

    /**
     * Takes the bar out of the pane, for who shows the pane to put elsewhere - beside the
     * buttons of the editor tab the history is a view of: the pane is then the commits and the
     * diff alone. The bar keeps its look where it is put. The same node each time.
     */
    Node takeToolBar() {
        if (getTop() == bar) {
            setTop(null);
            bar.getStylesheets().add(
                    Objects.requireNonNull(GitHistoryPane.class.getResource("history.css")).toExternalForm());
            bar.getStyleClass().add("git-history-bar-embedded");
        }
        return bar;
    }

    /** Whether this is the history of one file, as its editor tab shows it. */
    boolean isOfFile() {
        return ofFile;
    }

    /** What the diff of the history of a file compares the commit selected with. */
    Compare compare() {
        return compare.getValue();
    }

    /** Has the diff of the history of a file compare with {@code with}; the file as it is now when {@code null}. */
    void setCompare(Compare with) {
        arranging = true;
        try {
            compare.setValue(with == null ? Compare.CURRENT : with);
        } finally {
            arranging = false;
        }
    }

    /**
     * Reads the history again: the commits, and the diff of the one selected. Must run on the
     * JavaFX Application Thread.
     */
    void refresh() {
        diffOf = null;
        diffFailed = null;
        search();
    }

    /** Has {@code action} run when Search Git History is chosen in the history of a file. */
    void setOnSearchHistory(Runnable action) {
        searchHistory.setOnAction(event -> {
            // Not left as visited: it is something to do, each time.
            searchHistory.setVisited(false);
            action.run();
        });
    }

    /** What reads the history of a file again; for tests. */
    Button refreshButton() {
        return refresh;
    }

    /** What opens Show History from the history of a file; for tests. */
    Hyperlink searchHistoryLink() {
        return searchHistory;
    }

    /** What puts all of the file back as the commit selected has it; for tests. */
    Button revertAllButton() {
        return revertAll;
    }

    /** The list of what the diff compares with; for tests. */
    ComboBox<Compare> compareBox() {
        return compare;
    }

    /**
     * Told that the file may be another by now - saved from its editor, say: a diff with the
     * file as it is now is read again. Must run on the JavaFX Application Thread.
     */
    void currentChanged() {
        if (ofFile && !closed && compare.getValue() == Compare.CURRENT && isDiffMode() && !diffEdits) {
            diffOf = null;
            diffFailed = null;
            showDiffOf(currentRow());
        }
    }

    /**
     * Closes the pane: what is being read for it is given up, and nothing it finds is shown. Must
     * run on the JavaFX Application Thread.
     */
    void dispose() {
        closed = true;
        searches.incrementAndGet();
        diffs.incrementAndGet();
        diff.dispose();
        // What was on its way never comes: not said to be searched for any longer.
        readingMore = false;
        readingChanges.clear();
        if (searching) {
            searching = false;
            placeholder.setText("");
        }
    }

    /**
     * Shows the commits as a table over the diff of the file selected, or as the summary. The
     * commits found, those opened and the one selected stay as they are. Must run on the JavaFX
     * Application Thread.
     */
    void setDiffMode(boolean shown) {
        if (ofFile && !shown) {
            // The history of a file has no summary.
            return;
        }
        if (shown == isDiffMode() && (shown ? diffMode : summaryMode).isSelected()) {
            return;
        }
        Row selected = currentRow();
        // The keyboard stays with the commits when it was with them: in the list or in the table.
        Node rows = isDiffMode() ? table.view() : list;
        Node owner = rows.getScene() == null ? null : rows.getScene().getFocusOwner();
        boolean keyboard = owner != null && within(owner, rows);
        if (!shown && owner != null && (within(owner, diff.getNode()) || owner == nextDifference
                || owner == previousDifference || owner == beside)) {
            // On what goes with the diff: taken away, or of no use, once the summary is shown.
            // The keyboard would be left on nothing: it goes to the commits.
            keyboard = true;
        }
        arranging = true;
        try {
            (shown ? diffMode : summaryMode).setSelected(true);
            if (shown) {
                rowsBox.getChildren().setAll(notice, table.view(), problem);
                split.getItems().setAll(rowsBox, diff.getNode());
                setCenter(split);
                applyShare();
            } else {
                // The diff is of what is selected in the table: none is read for the summary,
                // and the one shown is let go of with its editors.
                diffs.incrementAndGet();
                diffOf = null;
                diffFailed = null;
                showDiffNote(message("Git.history.diff.none"));
                split.getItems().clear();
                rowsBox.getChildren().setAll(notice, list, problem);
                setCenter(rowsBox);
            }
        } finally {
            arranging = false;
        }
        showRowsSelecting(selected);
        if (keyboard && getScene() != null) {
            // The commits shown from now on are put in the window when it is next laid out: laid
            // out here, they take the keyboard as the switch is made. Left to wait for it, they
            // would take it from wherever it was moved to in between.
            applyCss();
            layout();
        }
        if (keyboard || focusWanted != null) {
            // Also what was asked of the commits of the view before, and not given yet.
            focusRows();
        }
        layoutChanged();
    }

    /** Whether {@code node} is {@code ancestor}, or in it. */
    private static boolean within(Node node, Node ancestor) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (at == ancestor) {
                return true;
            }
        }
        return false;
    }

    /** Whether the commits are shown as a table over the diff of the file selected. */
    boolean isDiffMode() {
        return getCenter() == split;
    }

    /** Shows the diff beside the commits, or below them. Must run on the JavaFX Application Thread. */
    void setBeside(boolean shown) {
        if (ofFile && shown) {
            // The history of a file has its diff below its commits, as in NetBeans.
            return;
        }
        arranging = true;
        try {
            beside.setSelected(shown);
            split.setOrientation(shown ? Orientation.HORIZONTAL : Orientation.VERTICAL);
            applyShare();
        } finally {
            arranging = false;
        }
        layoutChanged();
    }

    /** Whether the diff is shown beside the commits. */
    boolean isBeside() {
        return split.getOrientation() == Orientation.HORIZONTAL;
    }

    /** How much of the room the commits have beside the diff, from 0 to 1; a third until told. */
    double share() {
        return split.getDividers().isEmpty() ? (share < 0 ? DEFAULT_SHARE : share) : split.getDividerPositions()[0];
    }

    /**
     * The share to keep for the next History: where the divider was last left between its ends,
     * or the usual third. Not where it is while it is dragged to one of them.
     */
    double shareToKeep() {
        return share < 0 ? DEFAULT_SHARE : share;
    }

    /**
     * Gives the commits {@code share} of the room, between 0 and 1; anything else is the usual
     * third. Neither end is taken: a divider left at one of them hides the commits or the diff,
     * and a History that opens so would show only half of what this view is chosen for.
     */
    void setShare(double share) {
        this.share = share > 0 && share < 1 ? share : -1;
        arranging = true;
        try {
            applyShare();
        } finally {
            arranging = false;
        }
    }

    private void applyShare() {
        if (!split.getDividers().isEmpty()) {
            split.setDividerPositions(share < 0 ? DEFAULT_SHARE : share);
        }
    }

    /** Has {@code action} run when the user changes how the view is laid out. */
    void setOnLayoutChanged(Runnable action) {
        onLayoutChanged = Objects.requireNonNull(action);
        table.setOnLayoutChanged(this::layoutChanged);
    }

    private void layoutChanged() {
        if (!arranging && !closed) {
            if (!split.getDividers().isEmpty()) {
                double position = split.getDividerPositions()[0];
                // Dragged to an end, the commits or the diff are hidden: not what is kept for
                // the next History, nor put back when the view is laid out again.
                if (position > 0 && position < 1) {
                    share = position;
                }
            }
            onLayoutChanged.run();
        }
    }

    /**
     * Gives the keyboard to the commits: to the list, or to the table when that is what is shown.
     * Asked before they are in a window - a History that opens on the diff has its table put in
     * place when it is first laid out - they take it once they are.
     */
    void focusRows() {
        if (closed) {
            // Asked of a view that is closed, as its tab goes: nothing takes the keyboard, and
            // nothing waits to.
            focusWanted = null;
            return;
        }
        Node rows = isDiffMode() ? table.view() : list;
        if (rows.getScene() != null) {
            focusWanted = null;
            rows.requestFocus();
        } else if (focusWanted != rows) {
            focusWanted = rows;
            rows.sceneProperty().addListener(new ChangeListener<>() {
                @Override
                public void changed(ObservableValue<? extends Scene> observable, Scene was, Scene now) {
                    if (now != null) {
                        rows.sceneProperty().removeListener(this);
                        // Still the one that is wanted: not the list, with the view switched to
                        // the table meanwhile, which then waits for its own window.
                        if (!closed && focusWanted == rows) {
                            focusWanted = null;
                            rows.requestFocus();
                        }
                    }
                }
            });
        }
    }

    /**
     * The commits that were asked to take the keyboard before they were in a window, and are
     * still to: the list or the table; {@code null} for none.
     */
    private Node focusWanted;

    /** The row selected, in the list or in the table, whichever is shown. */
    private Row currentRow() {
        return isDiffMode() ? table.selected() : list.getSelectionModel().getSelectedItem();
    }

    /**
     * Shows the diff of what {@code row} is of: of its file, or of the first file of its commit.
     * Read off the FX thread, and not shown for a selection that moved on meanwhile.
     */
    private void showDiffOf(Row row) {
        showDiffOf(row, false);
    }

    /**
     * As {@link #showDiffOf(Row)}.
     *
     * @param chosen whether the user chose the row - selected it, clicked it, or pressed Enter on
     *        it - and so asks again for a diff that could not be read. The rows being put in
     *        place again, for a filter or a commit opened, do not: what failed stays said
     */
    private void showDiffOf(Row row, boolean chosen) {
        if (!isDiffMode() || closed) {
            return;
        }
        Commit commit = switch (row) {
            case CommitRow of -> of.commit();
            case ActionsRow of -> of.commit();
            case FileRow of -> of.commit();
            case MoreRow more -> null;
            case null -> null;
        };
        Change change = row instanceof FileRow file ? file.change()
                : commit == null || changesOf(commit).isEmpty() ? null : changesOf(commit).get(0);
        if (change == null) {
            diffs.incrementAndGet();
            diffOf = null;
            diffFailed = null;
            showDiffNote(message(commit == null ? "Git.history.diff.none" : "Git.history.diff.noFiles"));
            return;
        }
        // With the file as it is now, where that is what the history of a file compares with.
        boolean toCurrent = ofFile && !paths.isEmpty() && compare.getValue() == Compare.CURRENT;
        String wanted = commit.id() + "\n" + change.path() + (toCurrent ? "\n" : "");
        if (wanted.equals(diffOf) || !chosen && wanted.equals(diffFailed)) {
            // Shown already, or on its way, or said to have failed: the rows are put in place
            // again for many a reason, and none of them is the user asking for it again.
            return;
        }
        diffOf = wanted;
        diffFailed = null;
        long asked = diffs.incrementAndGet();
        showDiffNote(message("Git.history.diff.loading"));
        BooleanSupplier cancelled = () -> diffs.get() != asked;
        RP.post(() -> {
            DiffPair found = null;
            String said = null;
            try {
                found = toCurrent ? reader.diffToCurrent(commit, change, paths.get(0), cancelled)
                        : reader.diff(commit, change, cancelled);
            } catch (CancellationException ex) {
                if (cancelled.getAsBoolean()) {
                    return;
                }
                // Not given up by this pane: interrupted from outside. A failure like another,
                // so that what was being read is not left as still on its way.
                said = message("Git.history.interrupted");
            } catch (IOException | RuntimeException ex) {
                said = said(ex);
            }
            DiffPair pair = found;
            String failed = said;
            Platform.runLater(() -> {
                if (diffs.get() != asked) {
                    return;
                }
                if (pair == null) {
                    // Asked for again when its row is chosen again, not before.
                    diffOf = null;
                    diffFailed = wanted;
                    showDiffNote(NbBundle.getMessage(GitHistoryPane.class, "Git.history.diff.failed", failed));
                } else {
                    diffNote = null;
                    diffEdits = pair.right().isEditable();
                    diff.show(pair);
                }
            });
        });
    }

    private void showDiffNote(String note) {
        diffEdits = false;
        diffNote = note;
        diff.showMessage(note);
    }

    private static Button toolButton(Node icon, String key) {
        Button button = new Button();
        button.setGraphic(icon);
        button.setTooltip(new Tooltip(message(key)));
        button.setAccessibleText(message(key));
        button.getStyleClass().add("git-history-tool-button");
        return button;
    }

    /**
     * Says below the rows what failed, each on its line, or nothing when nothing did. More commits
     * and the other files of each commit are told apart: one that is read at last takes back what
     * was said of it, and leaves what was said of the others. What is said of the files of a
     * commit is said while the row it is about is there - the commit opened, left by the filter,
     * and all its files asked for - and in the order of the commits, whichever was answered first.
     */
    private void sayProblems() {
        List<String> said = new ArrayList<>();
        if (moreProblem != null) {
            said.add(moreProblem);
        }
        if (showAll.isSelected()) {
            for (Commit commit : commits) {
                String failed = changesProblems.get(commit.id());
                if (failed != null && expanded.contains(commit.id())
                        && HistoryRows.matches(commit, changesOf(commit), field.getValue(), contains.getText())) {
                    said.add(failed);
                }
            }
        }
        problem.setText(String.join("\n", said));
        problem.setVisible(!said.isEmpty());
        problem.setManaged(!said.isEmpty());
    }

    /** What git said of {@code ex}, or that the history could not be read when it said nothing. */
    private static String said(Exception ex) {
        String text = ex.getMessage();
        return text == null || text.isBlank() ? message("Git.history.failed") : text.strip();
    }

    private HBox createBar() {
        // Nothing more to show when the history is that of the whole repository: every file of
        // a commit is listed there. Said so, in its place, and not to be changed: the bar is the
        // same from one history to the next, and it reads as what is shown.
        if (paths.isEmpty()) {
            showAll.setSelected(true);
            showAll.setDisable(true);
        }
        showAll.setTooltip(new Tooltip(message(paths.isEmpty() ? "Git.history.showAll.whole"
                : "Git.history.showAll.tooltip")));
        showAll.selectedProperty().subscribe(selected -> {
            if (selected) {
                commits.stream().filter(commit -> expanded.contains(commit.id())).forEach(this::readAllChanges);
            }
            showRows();
        });
        field.getItems().setAll(Field.values());
        field.setValue(Field.ALL);
        field.setConverter(new StringConverter<>() {
            @Override
            public String toString(Field value) {
                return value == null ? "" : message("Git.history.field." + value.name());
            }

            @Override
            public Field fromString(String text) {
                return null;
            }
        });
        field.valueProperty().subscribe(this::showRows);
        contains.textProperty().subscribe(this::showRows);
        contains.setPrefColumnCount(24);
        Label filter = new Label(message("Git.history.filter"));
        filter.setLabelFor(field);
        Label containsLabel = new Label(message("Git.history.contains"));
        containsLabel.setLabelFor(contains);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        // One of the two, always: chosen again, the one shown stays chosen.
        ToggleGroup modes = new ToggleGroup();
        summaryMode.setToggleGroup(modes);
        diffMode.setToggleGroup(modes);
        summaryMode.setSelected(true);
        summaryMode.getStyleClass().add("git-history-mode");
        diffMode.getStyleClass().add("git-history-mode");
        // Said as NetBeans says it, where the view does the same.
        summaryMode.setTooltip(new Tooltip(message("Git.history.mode.summary.tooltip")));
        diffMode.setTooltip(new Tooltip(message("Git.history.mode.diff.tooltip")));
        for (ToggleButton mode : List.of(summaryMode, diffMode)) {
            // Two of a group, side by side: Left and Right go from one to the other, which
            // shows it. Up and Down would do the same, as the buttons of a group take every
            // arrow: Down goes to the commits below instead, which is what is there, and Up
            // nowhere - neither shows the other view.
            mode.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                if (event.isShiftDown() || event.isControlDown() || event.isAltDown() || event.isMetaDown()) {
                    return;
                }
                if (event.getCode() == KeyCode.DOWN) {
                    event.consume();
                    focusRows();
                } else if (event.getCode() == KeyCode.UP) {
                    event.consume();
                }
            });
        }
        modes.selectedToggleProperty().addListener((observable, was, now) -> {
            if (now == null) {
                was.setSelected(true);
            } else if (!arranging) {
                setDiffMode(now == diffMode);
            }
        });
        // Of the diff, and there with it only: what steps through it, and where it is put.
        nextDifference.setOnAction(event -> diff.next());
        previousDifference.setOnAction(event -> diff.previous());
        nextDifference.disableProperty().bind(diffMode.selectedProperty().not().or(diff.canNextProperty().not()));
        previousDifference.disableProperty().bind(
                diffMode.selectedProperty().not().or(diff.canPreviousProperty().not()));
        Region layoutIcon = new Region();
        layoutIcon.getStyleClass().add("git-history-beside-icon");
        beside.setGraphic(layoutIcon);
        beside.setTooltip(new Tooltip(message("Git.history.diff.beside")));
        beside.setAccessibleText(message("Git.history.diff.beside"));
        beside.getStyleClass().add("git-history-tool-button");
        beside.disableProperty().bind(diffMode.selectedProperty().not());
        beside.selectedProperty().addListener((observable, was, now) -> {
            if (!arranging) {
                setBeside(now);
            }
        });
        split.getDividers().addListener((ListChangeListener<SplitPane.Divider>) change -> {
            while (change.next()) {
                change.getAddedSubList().forEach(divider -> divider.positionProperty()
                        .addListener((observable, was, now) -> layoutChanged()));
            }
        });
        // In a view too narrow for all of it, the buttons and what names a field stay whole: it
        // is the text of the filter that gives way, and the list of what it is looked for in.
        for (Region whole : List.of(summaryMode, diffMode, nextDifference, previousDifference, beside, showAll, filter,
                containsLabel)) {
            whole.setMinWidth(Region.USE_PREF_SIZE);
        }
        field.setPrefWidth(FIELD_WIDTH);
        field.setMinWidth(FIELD_MIN_WIDTH);
        contains.setMinWidth(CONTAINS_MIN_WIDTH);
        compare.getItems().setAll(Compare.values());
        compare.setValue(Compare.CURRENT);
        compare.setConverter(new StringConverter<>() {
            @Override
            public String toString(Compare value) {
                return value == null ? "" : message("Git.history.compare." + value.name());
            }

            @Override
            public Compare fromString(String text) {
                return null;
            }
        });
        compare.valueProperty().addListener((observable, was, now) -> {
            showDiffOf(currentRow());
            layoutChanged();
        });
        Label compareLabel = new Label(message("Git.history.compare"));
        compareLabel.setLabelFor(compare);
        compareLabel.setMinWidth(Region.USE_PREF_SIZE);
        compare.setMinWidth(FIELD_MIN_WIDTH);
        // Of one file there is the table over the diff, and what the diff compares with: no
        // summary to choose, and no other files to show.
        // The file is edited in the diff with it as it is now: each block put back by its arrow
        // there, and all of them from here, as in the Diff view.
        revertAll.setGraphic(DiffPanel.revertAllIcon());
        revertAll.setTooltip(new Tooltip(DiffPanel.revertAllText()));
        revertAll.setAccessibleText(DiffPanel.revertAllText());
        revertAll.getStyleClass().add("git-history-tool-button");
        revertAll.setMinWidth(Region.USE_PREF_SIZE);
        revertAll.setOnAction(event -> diff.revertAll());
        revertAll.disableProperty().bind(diff.canRevertAllProperty().not());
        if (ofFile) {
            // Beside the buttons of an editor tab there is little room: narrow, as in NetBeans.
            field.setPrefWidth(FILE_FIELD_WIDTH);
            contains.setPrefColumnCount(8);
            compare.setPrefWidth(FILE_COMPARE_WIDTH);
        }
        refresh.setMinWidth(Region.USE_PREF_SIZE);
        refresh.setOnAction(event -> refresh());
        searchHistory.setMinWidth(Region.USE_PREF_SIZE);
        searchHistory.getStyleClass().add("git-history-search-link");
        // A history of some paths lists the commits that changed them, which may be a few of
        // many: said where the commits are, so that a short list is not taken for all of them.
        // The first thing to give way in a narrow view, down to nothing: its tooltip has it whole.
        if (!paths.isEmpty()) {
            String where = paths.size() == 1 ? paths.get(0) : NbBundle.getMessage(GitHistoryPane.class,
                    "Git.history.paths.more", paths.get(0), paths.size() - 1);
            // The path alone, which is long enough by itself: what it means is told when pointed at.
            pathsNote.setText(where);
            pathsNote.setAccessibleText(NbBundle.getMessage(GitHistoryPane.class, "Git.history.paths", where));
            pathsNote.setTooltip(new Tooltip(NbBundle.getMessage(GitHistoryPane.class, "Git.history.paths",
                    String.join("\n", paths))));
        }
        pathsNote.getStyleClass().add("git-history-paths");
        pathsNote.setMnemonicParsing(false);
        pathsNote.setMinWidth(0);
        pathsNote.setVisible(!paths.isEmpty());
        pathsNote.setManaged(!paths.isEmpty());
        // As NetBeans lays it out: what steps through the diff and reads again, the filter, what
        // is compared with, and at the far end the way to the whole Show History.
        // The history of a file is in the tab of the file: no path to say there.
        HBox bar = ofFile
                ? new HBox(nextDifference, previousDifference, new Separator(Orientation.VERTICAL), revertAll,
                        refresh, new Separator(Orientation.VERTICAL), filter, field, containsLabel, contains,
                        compareLabel, compare, gap, searchHistory)
                : new HBox(summaryMode, diffMode, new Separator(Orientation.VERTICAL), nextDifference,
                        previousDifference, new Separator(Orientation.VERTICAL), beside, showAll, pathsNote, gap,
                        filter, field, containsLabel, contains);
        bar.getStyleClass().add("git-history-bar");
        return bar;
    }

    private ListView<Row> createList() {
        list.getStyleClass().add("git-history-list");
        list.setCellFactory(view -> new RowCell());
        placeholder.getStyleClass().add("git-history-empty");
        // What git says takes lines, and is user data.
        placeholder.setWrapText(true);
        placeholder.setMnemonicParsing(false);
        list.setPlaceholder(placeholder);
        // The actions of a commit, for the keyboard too: the menu of its row, or of one of its rows.
        list.setContextMenu(menu);
        // Filled as the request comes down to the list, before the list shows its menu on the
        // way back up: filled after, the menu shown would be the one of the request before, and
        // none at all the first time.
        list.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, event -> {
            // Of the row that is pointed at, whichever is selected; of the one selected when it
            // is asked for with the keyboard. Below the rows there is none to offer it for.
            // With the keyboard on a link of a commit it is still the row selected that decides:
            // the links are of the commit that is opened, whose rows are selected with it.
            Commit commit = switch (event.isKeyboardTrigger() ? list.getSelectionModel().getSelectedItem()
                    : event.getPickResult() == null ? null : rowAt(event.getPickResult().getIntersectedNode())) {
                case CommitRow row -> row.commit();
                case ActionsRow row -> row.commit();
                case FileRow row -> row.commit();
                case MoreRow row -> null;
                case null -> null;
            };
            List<MenuItem> items = new ArrayList<>();
            for (CommitAction action : commit == null ? List.<CommitAction>of() : actionsOf(commit)) {
                MenuItem item = new MenuItem(action.text());
                item.setOnAction(chosen -> action.action().run());
                items.add(item);
            }
            menu.getItems().setAll(items);
            if (items.isEmpty()) {
                // Nothing to offer: no empty menu, and the one of a row before is not left open.
                menu.hide();
                event.consume();
            }
        });
        list.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            Row row = list.getSelectionModel().getSelectedItem();
            if (row instanceof CommitRow commit && commit.expanded() && !rest(commit.commit()).isEmpty()
                    && (event.getCode() == KeyCode.RIGHT && !isWholeMessage(commit.commit())
                    || event.getCode() == KeyCode.LEFT && isWholeMessage(commit.commit()))) {
                // One step further in than opened, and the first one back: the rest of its message.
                setWholeMessage(commit.commit(), event.getCode() == KeyCode.RIGHT);
                event.consume();
            } else if (row instanceof CommitRow commit && (event.getCode() == KeyCode.ENTER
                    || event.getCode() == KeyCode.SPACE
                    || (event.getCode() == KeyCode.RIGHT && !commit.expanded())
                    || (event.getCode() == KeyCode.LEFT && commit.expanded()))) {
                toggle(commit.commit());
                event.consume();
            } else if (row instanceof MoreRow && (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE)) {
                showMore();
                event.consume();
            }
        });
        return list;
    }

    /** The row drawn at {@code node}, or {@code null} below the rows. */
    private static Row rowAt(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (at instanceof RowCell cell) {
                return cell.isEmpty() ? null : cell.getItem();
            }
        }
        return null;
    }

    private TitledPane createOptions() {
        merges.setSelected(true);
        limit.setPrefColumnCount(6);
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        ColumnConstraints label = new ColumnConstraints();
        label.setHalignment(HPos.RIGHT);
        ColumnConstraints value = new ColumnConstraints();
        value.setHgrow(Priority.ALWAYS);
        value.setFillWidth(true);
        grid.getColumnConstraints().setAll(label, value, label, value);
        HBox limited = new HBox(12, limit, merges);
        limited.setAlignment(Pos.CENTER_LEFT);
        grid.addRow(0, labelFor("Git.history.message", message), message, labelFor("Git.history.branch", branch), branch);
        grid.addRow(1, labelFor("Git.history.author", author), author, labelFor("Git.history.from", from), from);
        grid.addRow(2, labelFor("Git.history.limit", limit), limited, labelFor("Git.history.to", to), to);
        search.setOnAction(event -> search());
        search.setTooltip(new Tooltip(message("Git.history.search.tooltip")));
        message.setTooltip(new Tooltip(message("Git.history.message.tooltip")));
        author.setTooltip(new Tooltip(message("Git.history.author.tooltip")));
        from.setTooltip(new Tooltip(message("Git.history.from.tooltip")));
        to.setTooltip(new Tooltip(message("Git.history.to.tooltip")));
        limit.setTooltip(new Tooltip(message("Git.history.limit.tooltip")));
        merges.setTooltip(new Tooltip(message("Git.history.merges.tooltip")));
        branch.setTooltip(new Tooltip(message("Git.history.branch.tooltip")));
        // What From and To take, said once below the two of them, beside the button.
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox last = new HBox(8, hint(), gap, search);
        last.setAlignment(Pos.CENTER_LEFT);
        grid.add(last, 3, 3);
        for (TextField text : List.of(message, author, limit, branch, from, to)) {
            // Enter in a field searches, as the button does.
            text.setOnAction(event -> search());
        }
        TitledPane options = new TitledPane(message("Git.history.options"), grid);
        options.getStyleClass().add("git-history-options");
        options.setAnimated(false);
        // The history is searched as it is opened: the options are there for another search, and
        // the commits have the room until then.
        options.setExpanded(false);
        return options;
    }

    private static Label labelFor(String key, TextField text) {
        Label label = new Label(message(key));
        label.setLabelFor(text);
        return label;
    }

    private static Label hint() {
        Label hint = new Label(message("Git.history.hint"));
        hint.getStyleClass().add("git-history-hint");
        return hint;
    }

    /**
     * Has an expanded commit show {@code actions} under it, as links, and in its context menu.
     * The pane runs them and knows nothing of what they do; one that changes the repository has
     * the pane {@link #search() search} again.
     */
    void setCommitActions(Function<Commit, List<CommitAction>> actions) {
        commitActions = Objects.requireNonNull(actions);
        hasCommitActions = true;
        showRows();
    }

    /**
     * Says {@code text} above the commits, in the list and in the table, with {@code actions} as
     * links after it: what the repository is in the middle of, and what can be done about it.
     * Nothing for {@code null}. Must run on the JavaFX Application Thread.
     */
    void setNotice(String text, List<CommitAction> actions) {
        noticeText.setText(text == null ? "" : text);
        List<Hyperlink> links = new ArrayList<>();
        for (CommitAction action : text == null ? List.<CommitAction>of() : actions) {
            Hyperlink link = new Hyperlink(action.text());
            link.setMnemonicParsing(false);
            link.setOnAction(event -> {
                // Chosen once, it is not shown as a link followed.
                link.setVisited(false);
                action.action().run();
            });
            links.add(link);
        }
        noticeLinks.getChildren().setAll(links);
        notice.setVisible(text != null);
        notice.setManaged(text != null);
    }

    /** What is said above the commits, or {@code null}; for tests. */
    String noticeText() {
        return notice.isVisible() ? noticeText.getText() : null;
    }

    /** The links of what is said above the commits; for tests. */
    List<Hyperlink> noticeLinks() {
        return noticeLinks.getChildren().stream().map(Hyperlink.class::cast).toList();
    }

    /** What can be done with {@code commit}. */
    List<CommitAction> actionsOf(Commit commit) {
        return commitActions.apply(commit);
    }

    /** Search: finds the commits the Search Options ask for, in place of those shown. */
    void search() {
        if (closed) {
            return;
        }
        Criteria criteria = criteria();
        long asked = searches.incrementAndGet();
        searched = criteria;
        startedFrom = null;
        commits.clear();
        more = false;
        expanded.clear();
        wholeMessages.clear();
        allChanges.clear();
        readingChanges.clear();
        // What the diff was of is of the commits before.
        diffs.incrementAndGet();
        diffOf = null;
        diffFailed = null;
        failure = null;
        searching = true;
        readingMore = false;
        moreProblem = null;
        changesProblems.clear();
        sayProblems();
        showRows();
        // Searched again, or closed: the git of this search is ended, and makes way for the next.
        BooleanSupplier cancelled = () -> searches.get() != asked;
        RP.post(() -> {
            GitHistory found = null;
            String said = null;
            try {
                found = reader.read(criteria, 0, cancelled);
            } catch (CancellationException ex) {
                if (cancelled.getAsBoolean()) {
                    // Given up for a search that came after it, or for the pane being closed:
                    // that one set what is being read anew, and nothing of this one is to be
                    // taken back. So it is for the commits past those shown, for the files of a
                    // commit and for a diff below.
                    return;
                }
                // Interrupted from outside, with nothing else asked for meanwhile: a failure
                // like another, so that the search is not left as still on its way.
                said = message("Git.history.interrupted");
            } catch (IOException | RuntimeException ex) {
                said = said(ex);
            }
            GitHistory history = found;
            String failed = said;
            Platform.runLater(() -> {
                if (searches.get() != asked) {
                    return;
                }
                searching = false;
                failure = failed;
                if (history != null) {
                    commits.addAll(history.commits());
                    more = history.more();
                    startedFrom = history.start();
                }
                showRows();
            });
        });
    }

    /** Show more: the next commits of the search, after those shown. */
    void showMore() {
        if (!more || searching || readingMore || closed) {
            return;
        }
        long asked = searches.get();
        // Of the history the commits shown are of: from where their search started, not from
        // where the branch stands by now.
        Criteria criteria = GitLog.startingAt(searched, startedFrom);
        int skip = commits.size();
        readingMore = true;
        moreProblem = null;
        sayProblems();
        BooleanSupplier cancelled = () -> searches.get() != asked;
        RP.post(() -> {
            GitHistory found = null;
            String said = null;
            try {
                found = reader.read(criteria, skip, cancelled);
            } catch (CancellationException ex) {
                if (cancelled.getAsBoolean()) {
                    return;
                }
                // Not given up by this pane: interrupted from outside. A failure like another,
                // so that what was being read is not left as still on its way.
                said = message("Git.history.interrupted");
            } catch (IOException | RuntimeException ex) {
                said = said(ex);
            }
            GitHistory history = found;
            String failed = said;
            Platform.runLater(() -> {
                if (searches.get() != asked) {
                    return;
                }
                readingMore = false;
                if (history == null) {
                    // The commits found stay, and the row to ask again: with what git said, so
                    // that it is not taken for a row that does nothing.
                    moreProblem = NbBundle.getMessage(GitHistoryPane.class, "Git.history.more.failed", failed);
                    sayProblems();
                    return;
                }
                boolean wasAsking = currentRow() instanceof MoreRow;
                // Those not shown yet. They are asked for from where the search started, and so
                // are the ones that follow those shown; where that is not known - a reader that
                // does not tell it - a commit made on the branch since the page before moves
                // every one after it down by one, and the first of this page is then the last of
                // that one. Listed once either way, as each row is of one commit.
                Set<String> shown = new HashSet<>();
                commits.forEach(commit -> shown.add(commit.id()));
                history.commits().stream().filter(commit -> shown.add(commit.id())).forEach(commits::add);
                more = history.more();
                // The row that asked is gone, or further down with more to ask for: the first
                // commit it brought that is shown is where the selection goes on from, in the
                // list or in the table. With none shown, as the filter leaves none, the row
                // keeps it. Selected as the rows are put in place, not after: the diff read is
                // that of this commit, and of no other first.
                Commit next = !wasAsking ? null : history.commits().stream().filter(brought -> HistoryRows.matches(
                        brought, changesOf(brought), field.getValue(), contains.getText())).findFirst().orElse(null);
                if (next == null) {
                    showRows();
                } else {
                    showRowsSelecting(new CommitRow(next, false));
                }
            });
        });
    }

    /** What the Search Options ask for; a limit that is no number above zero is the usual one. */
    Criteria criteria() {
        int most;
        try {
            most = Integer.parseInt(limit.getText().strip());
        } catch (NumberFormatException ex) {
            most = 0;
        }
        if (most < 1) {
            most = Criteria.DEFAULT_LIMIT;
            limit.setText(String.valueOf(most));
        }
        return new Criteria(branch.getText(), message.getText(), author.getText(), from.getText(), to.getText(), most,
                merges.isSelected(), paths);
    }

    /** Opens {@code commit} to its message and files, or closes it. */
    void toggle(Commit commit) {
        // Opened again, its message is as that of any commit opened: its first line.
        wholeMessages.remove(commit.id());
        if (!expanded.remove(commit.id())) {
            expanded.add(commit.id());
            if (showAll.isSelected()) {
                readAllChanges(commit);
            }
        }
        showRows();
    }

    /**
     * Shows the message of {@code commit} whole under its first line, or the first line alone
     * again: a commit that is opened shows its files, which a long message would put far below.
     * Nothing for one that is not opened, or whose message is one line.
     */
    void setWholeMessage(Commit commit, boolean whole) {
        if (!expanded.contains(commit.id()) || rest(commit).isEmpty()
                || whole == wholeMessages.contains(commit.id())) {
            return;
        }
        if (whole) {
            wholeMessages.add(commit.id());
        } else {
            wholeMessages.remove(commit.id());
        }
        // The row is the same, and as high as its lines by now: drawn again.
        list.refresh();
    }

    /** Whether the message of {@code commit} is shown whole. */
    boolean isWholeMessage(Commit commit) {
        return wholeMessages.contains(commit.id());
    }

    /** The message of {@code commit} past its first line; empty for a message of one line. */
    private static String rest(Commit commit) {
        int firstLineEnd = commit.message().indexOf(commit.summary()) + commit.summary().length();
        return commit.message().substring(Math.min(firstLineEnd, commit.message().length())).strip();
    }

    /** Reads all the files of {@code commit}, once; until they are read it lists those of the search. */
    private void readAllChanges(Commit commit) {
        if (paths.isEmpty() || closed || allChanges.containsKey(commit.id()) || !readingChanges.add(commit.id())) {
            return;
        }
        // Asked for again: what was said of the last time is no longer what is known.
        changesProblems.remove(commit.id());
        long asked = searches.get();
        BooleanSupplier cancelled = () -> searches.get() != asked;
        RP.post(() -> {
            List<Change> found = null;
            String said = null;
            try {
                found = reader.changes(commit.id(), cancelled);
            } catch (CancellationException ex) {
                if (cancelled.getAsBoolean()) {
                    return;
                }
                // Not given up by this pane: interrupted from outside. A failure like another,
                // so that what was being read is not left as still on its way.
                said = message("Git.history.interrupted");
            } catch (IOException | RuntimeException ex) {
                said = said(ex);
            }
            List<Change> all = found;
            String failed = said;
            Platform.runLater(() -> {
                if (searches.get() != asked) {
                    return;
                }
                // Read, or not: asked for again the next time the commit is opened, if not.
                readingChanges.remove(commit.id());
                if (all == null) {
                    changesProblems.put(commit.id(), NbBundle.getMessage(GitHistoryPane.class,
                            "Git.history.changes.failed", commit.shortId(), failed));
                    sayProblems();
                } else {
                    allChanges.put(commit.id(), all);
                    changesProblems.remove(commit.id());
                    sayProblems();
                    showRows();
                }
            });
        });
    }

    private List<Change> changesOf(Commit commit) {
        return showAll.isSelected() ? allChanges.getOrDefault(commit.id(), commit.changes()) : commit.changes();
    }

    /** Shows the rows for what was found, with the row that was selected still selected. */
    private void showRows() {
        showRowsSelecting(currentRow());
    }

    /** As {@link #showRows()}, with the row to select: the one that was, in the list or in the table. */
    private void showRowsSelecting(Row selected) {
        if (closed) {
            return;
        }
        if (searching) {
            placeholder.setText(message("Git.history.searching"));
        } else if (failure != null) {
            placeholder.setText(failure);
        } else {
            placeholder.setText(message(commits.isEmpty() ? "Git.history.none" : "Git.history.filtered"));
        }
        placeholder.pseudoClassStateChanged(FAILED, !searching && failure != null);
        tablePlaceholder.pseudoClassStateChanged(FAILED, !searching && failure != null);
        if (isDiffMode()) {
            // Every commit with its files, opened or not: the table opens and closes them itself.
            // Of one file, the commits alone: each has that file, and nothing to open.
            Set<String> all = new HashSet<>();
            if (!ofFile) {
                commits.forEach(commit -> all.add(commit.id()));
            }
            shownCommits = (int) commits.stream().filter(commit -> HistoryRows.matches(commit, changesOf(commit),
                    field.getValue(), contains.getText())).count();
            table.show(HistoryRows.of(commits, all, this::changesOf, field.getValue(), contains.getText(), more, false),
                    ofFile ? Set.of() : expanded, selected);
            if (table.selected() == null) {
                // Something to show the diff of, until the user chooses: the newest commit that
                // is shown, as the filter leaves it. Also for a view that opens on the diff,
                // before its commits are found, and for a selection the filter took away.
                commits.stream().filter(commit -> HistoryRows.matches(commit, changesOf(commit), field.getValue(),
                        contains.getText())).findFirst().ifPresent(commit -> table.select(new CommitRow(commit, false)));
            }
            // Of what is selected by now: another file, when the one it was of is gone.
            showDiffOf(table.selected());
            // And of the rows of the table, as below of those of the list.
            sayProblems();
            return;
        }
        List<Row> rows = HistoryRows.of(commits, expanded, this::changesOf, field.getValue(), contains.getText(),
                more, hasCommitActions);
        shownCommits = (int) rows.stream().filter(CommitRow.class::isInstance).count();
        // With no commit the filter leaves, the row to ask for more stays, and says why it is
        // alone: the text may be in the commits that were not read yet.
        list.getItems().setAll(rows);
        int again = selected == null ? -1 : indexOf(list.getItems(), selected);
        if (again >= 0) {
            select(again);
        } else {
            list.getSelectionModel().clearSelection();
        }
        // Of the rows there are by now: not of a commit closed, or filtered away, meanwhile.
        sayProblems();
    }

    /** Selects the row at {@code index}, and brings it into view if it is out of it. */
    private void select(int index) {
        if (index < 0) {
            return;
        }
        list.getSelectionModel().select(index);
        if (list.lookup(".virtual-flow") instanceof VirtualFlow<?> flow && flow.getFirstVisibleCell() != null
                && flow.getLastVisibleCell() != null
                && (index < flow.getFirstVisibleCell().getIndex() || index > flow.getLastVisibleCell().getIndex())) {
            // Rows came or went above it: not moved while it is in view.
            list.scrollTo(index);
        }
    }

    /** What the row that asks for more says: also why it is alone, when the filter left no commit. */
    String moreText() {
        boolean alone = shownCommits == 0;
        return alone ? NbBundle.getMessage(GitHistoryPane.class, "Git.history.more.filtered", commits.size())
                : message("Git.history.more");
    }

    /** The commits as the Diff lists them. */
    GitHistoryTable table() {
        return table;
    }

    /** The diff of the file selected, shown with the table. */
    DiffPanel diffPanel() {
        return diff;
    }

    /** What is said in place of a diff - none to show, one on its way, why not - or {@code null} while one is shown. */
    String diffNote() {
        return diffNote;
    }

    ToggleButton summaryModeButton() {
        return summaryMode;
    }

    ToggleButton diffModeButton() {
        return diffMode;
    }

    Button nextDifferenceButton() {
        return nextDifference;
    }

    Button previousDifferenceButton() {
        return previousDifference;
    }

    ToggleButton besideButton() {
        return beside;
    }

    /** What is said below the rows of what failed beside the search, or {@code null}. */
    String problemText() {
        return problem.isVisible() ? problem.getText() : null;
    }

    /** The Search Options, closed until they are asked for. */
    TitledPane options() {
        return (TitledPane) getBottom();
    }

    /** Where the row for what {@code row} stood for is now: the same commit, opened or not, the same file. */
    private static int indexOf(List<Row> rows, Row row) {
        for (int i = 0; i < rows.size(); i++) {
            Row at = rows.get(i);
            boolean same = switch (row) {
                case CommitRow commit -> at instanceof CommitRow other && other.commit().id().equals(commit.commit().id());
                case ActionsRow actions -> at instanceof ActionsRow other
                        && other.commit().id().equals(actions.commit().id());
                case FileRow file -> at instanceof FileRow other && other.commit().id().equals(file.commit().id())
                        && other.change().path().equals(file.change().path());
                case MoreRow ignored -> at instanceof MoreRow;
            };
            if (same) {
                return i;
            }
        }
        return -1;
    }

    /** The rows shown. */
    List<Row> rows() {
        return list.getItems();
    }

    ListView<Row> list() {
        return list;
    }

    /** What the bar says the commits are limited to, or {@code null} for those of the whole repository. */
    String pathsNote() {
        return paths.isEmpty() ? null : pathsNote.getText();
    }

    /**
     * Has the path the history is of shown as the way to it: the repository, called
     * {@code repository}, and each folder down to it a link, which hands {@code opener} the way
     * of that folder in the repository - empty for the repository itself - to open its history.
     * Nothing for a history of the whole repository, which has no way to show, nor for one of
     * several paths, which is said as it was, nor for that of a file in its editor tab, whose bar
     * says no path.
     */
    void setPathOpener(String repository, Consumer<String> opener) {
        setPathOpener(repository, opener, Set.of());
    }

    /**
     * As {@link #setPathOpener(String, Consumer)}, with the folders on the way that are not
     * shown, by their way in the repository: those every file of a project is under, as
     * {@code src/main/java}, which tell nothing one from another.
     */
    void setPathOpener(String repository, Consumer<String> opener, Set<String> omitted) {
        if (paths.size() != 1 || ofFile) {
            return;
        }
        GitHistoryPathWay way = new GitHistoryPathWay(repository, paths.get(0), opener, omitted);
        // What it means is told when it is pointed at, as it was of the path alone.
        Tooltip.install(way, pathsNote.getTooltip());
        way.setAccessibleText(pathsNote.getAccessibleText());
        bar.getChildren().set(bar.getChildren().indexOf(pathsShown), way);
        pathsShown = way;
    }

    /** The way to the one path of the history, or {@code null} where it is not shown as one. */
    GitHistoryPathWay pathWay() {
        return pathsShown instanceof GitHistoryPathWay way ? way : null;
    }

    /** What is told of {@link #pathsNote()} when it is pointed at, or {@code null} with none. */
    String pathsNoteTold() {
        return pathsNote.isVisible() ? pathsNote.getTooltip().getText() : null;
    }

    /** What is said in place of the rows when there are none. */
    String placeholderText() {
        return placeholder.getText();
    }

    CheckBox showAll() {
        return showAll;
    }

    ComboBox<Field> filterField() {
        return field;
    }

    TextField filterText() {
        return contains;
    }

    /** A field of the Search Options: {@code message}, {@code author}, {@code limit}, {@code branch}, {@code from}, {@code to}. */
    TextField option(String name) {
        return switch (name) {
            case "message" -> message;
            case "author" -> author;
            case "limit" -> limit;
            case "branch" -> branch;
            case "from" -> from;
            case "to" -> to;
            default -> throw new IllegalArgumentException(name);
        };
    }

    CheckBox includeMerges() {
        return merges;
    }

    /** The letter a change is told by, as git does. */
    static String letter(VcsChangeKind kind) {
        return switch (kind) {
            case ADDED, UNTRACKED -> "A";
            case MODIFIED, CONFLICTED -> "M";
            case DELETED -> "D";
            case RENAMED -> "R";
            case COPIED -> "C";
            case TYPE_CHANGED -> "T";
        };
    }

    /** Who made {@code commit} and when, as its row says it. */
    static String who(Commit commit) {
        String name = commit.email().isBlank() ? commit.author()
                : NbBundle.getMessage(GitHistoryPane.class, "Git.history.who", commit.author(), commit.email());
        return name + "  " + DATE.format(commit.date());
    }

    private static String message(String key) {
        return NbBundle.getMessage(GitHistoryPane.class, key);
    }

    /** Draws a row: a commit, a file of one, or the request for more. */
    private final class RowCell extends ListCell<Row> {

        private final Region arrow = new Region();
        private final Label id = new Label();
        private final Label who = new Label();
        private final Label summary = new Label();
        private final Label body = new Label();
        private final Hyperlink messageLink = new Hyperlink();
        private final HBox commitBox;
        private final Label kind = new Label();
        private final Label folder = new Label();
        private final Label name = new Label();
        private final HBox fileBox = new HBox(kind, folder, name);
        private final Hyperlink moreLink = new Hyperlink(message("Git.history.more"));
        private final FlowPane actionsBox = new FlowPane();
        private final Tooltip moved = new Tooltip();
        private final Tooltip whole = new Tooltip();

        RowCell() {
            arrow.getStyleClass().add("git-history-arrow");
            StackPane arrowBox = new StackPane(arrow);
            arrowBox.getStyleClass().add("git-history-arrow-box");
            arrowBox.setOnMouseClicked(event -> {
                // With the button that opens, once: clicked twice it is opened or closed once, not
                // both, and the other buttons leave it as it is.
                if (event.getButton() == MouseButton.PRIMARY && getItem() instanceof CommitRow row) {
                    if (event.getClickCount() == 1) {
                        toggle(row.commit());
                    }
                    event.consume();
                }
            });
            who.getStyleClass().add("git-history-who");
            summary.getStyleClass().add("git-history-summary");
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            messageLink.getStyleClass().add("git-history-message-link");
            // Chosen with the keyboard as its row is, with Right and Left: not a stop of its own.
            messageLink.setFocusTraversable(false);
            messageLink.setOnAction(event -> {
                // Chosen once, it is not shown as a link followed.
                messageLink.setVisited(false);
                if (getItem() instanceof CommitRow row) {
                    setWholeMessage(row.commit(), !isWholeMessage(row.commit()));
                }
            });
            VBox text = new VBox(new HBox(id, gap, who), summary, body, messageLink);
            HBox.setHgrow(text, Priority.ALWAYS);
            commitBox = new HBox(arrowBox, text);
            commitBox.setAlignment(Pos.TOP_LEFT);
            // As wide as the list, not as its longest text: a message that is opened takes lines,
            // and one that is not says the whole of its first line when pointed at.
            setPrefWidth(0);
            text.setMinWidth(0);
            body.setWrapText(true);
            // The list asks a row how high it is before it says how wide: the lines are counted
            // for the room the list has, less the arrow, the padding and a scroll bar.
            summary.maxWidthProperty().bind(list.widthProperty().subtract(TEXT_INSET));
            body.maxWidthProperty().bind(list.widthProperty().subtract(TEXT_INSET));
            whole.setWrapText(true);
            whole.setMaxWidth(600);
            kind.getStyleClass().add("git-history-kind");
            folder.getStyleClass().add("git-history-folder");
            // Names are user data: an underscore in one is no mnemonic.
            for (Label label : List.of(id, who, summary, body, folder, name)) {
                label.setMnemonicParsing(false);
            }
            moreLink.setOnAction(event -> showMore());
            // Chosen with the keyboard as its row is, with Enter or Space: not a stop of its own
            // between the list and what follows it.
            moreLink.setFocusTraversable(false);
            // The links of a commit take the lines they need in a view too narrow for one.
            actionsBox.prefWrapLengthProperty().bind(list.widthProperty().subtract(TEXT_INSET));
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2
                        && getItem() instanceof CommitRow row) {
                    toggle(row.commit());
                }
            });
        }

        @Override
        protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            getStyleClass().removeAll("git-history-commit", "git-history-file", "git-history-more",
                    "git-history-actions");
            setText(null);
            setTooltip(null);
            switch (empty ? null : row) {
                case CommitRow commit -> showCommit(commit);
                case ActionsRow actions -> showActions(actions.commit());
                case FileRow file -> showFile(file.commit(), file.change());
                case MoreRow ignored -> {
                    getStyleClass().add("git-history-more");
                    moreLink.setText(moreText());
                    setGraphic(moreLink);
                    setAccessibleText(moreLink.getText());
                }
                case null -> {
                    setGraphic(null);
                    setAccessibleText(null);
                }
            }
        }

        private void showCommit(CommitRow row) {
            Commit commit = row.commit();
            getStyleClass().add("git-history-commit");
            arrow.pseudoClassStateChanged(EXPANDED, row.expanded());
            id.setText(commit.shortId());
            who.setText(who(commit));
            summary.setText(commit.summary());
            // Opened, the first line is there whole. The rest of the message follows it when
            // asked for: by itself it may be many lines, with the files of the commit far below.
            summary.setWrapText(row.expanded());
            whole.setText(commit.summary());
            summary.setTooltip(commit.summary().isEmpty() ? null : whole);
            String rest = rest(commit);
            boolean more = row.expanded() && !rest.isEmpty();
            boolean shown = more && isWholeMessage(commit);
            body.setText(shown ? rest : "");
            body.setVisible(shown);
            body.setManaged(shown);
            messageLink.setText(message(shown ? "Git.history.message.less" : "Git.history.message.more"));
            messageLink.setVisible(more);
            messageLink.setManaged(more);
            setGraphic(commitBox);
            setAccessibleText(NbBundle.getMessage(GitHistoryPane.class,
                    row.expanded() ? "Git.history.commit.expanded" : "Git.history.commit.collapsed",
                    commit.shortId() + " " + commit.summary() + ", " + who(commit)));
        }

        private void showActions(Commit commit) {
            getStyleClass().add("git-history-actions");
            List<Hyperlink> links = new ArrayList<>();
            StringBuilder told = new StringBuilder();
            for (CommitAction action : actionsOf(commit)) {
                Hyperlink link = new Hyperlink(action.text());
                link.setMnemonicParsing(false);
                link.setOnAction(event -> {
                    // Chosen once, it is not shown as a link followed.
                    link.setVisited(false);
                    action.action().run();
                });
                links.add(link);
                told.append(told.isEmpty() ? "" : ", ").append(action.text());
            }
            actionsBox.getChildren().setAll(links);
            setGraphic(actionsBox);
            setAccessibleText(told.toString());
        }

        private void showFile(Commit commit, Change change) {
            getStyleClass().add("git-history-file");
            kind.setText(letter(change.kind()));
            kind.pseudoClassStateChanged(ADDED, change.kind() == VcsChangeKind.ADDED || change.kind() == VcsChangeKind.COPIED);
            kind.pseudoClassStateChanged(MODIFIED, change.kind() == VcsChangeKind.MODIFIED
                    || change.kind() == VcsChangeKind.RENAMED || change.kind() == VcsChangeKind.TYPE_CHANGED);
            kind.pseudoClassStateChanged(DELETED, change.kind() == VcsChangeKind.DELETED);
            int slash = change.path().lastIndexOf('/');
            folder.setText(change.path().substring(0, slash + 1));
            name.setText(change.path().substring(slash + 1));
            if (change.originalPath() != null) {
                moved.setText(NbBundle.getMessage(GitHistoryPane.class, "Git.history.file.moved",
                        change.originalPath(), change.path()));
                setTooltip(moved);
            } else {
                // Where it is, whole, for a row too narrow to say it.
                moved.setText(change.path());
                setTooltip(moved);
            }
            setGraphic(fileBox);
            // With where it was, for one moved or copied: the row shows that under the pointer only.
            setAccessibleText(change.originalPath() == null
                    ? NbBundle.getMessage(GitHistoryPane.class, "Git.history.file.accessible",
                            message("Git.kind." + change.kind().name()), change.path(), commit.shortId(), commit.summary())
                    : NbBundle.getMessage(GitHistoryPane.class, "Git.history.file.accessible.moved",
                            message("Git.kind." + change.kind().name()), change.path(), commit.shortId(), commit.summary(),
                            change.originalPath()));
        }
    }
}
