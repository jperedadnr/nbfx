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

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.MouseButton;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Change;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Commit;
import org.netbeans.modules.nbfx.ide.vcs.GitHistoryPane.CommitAction;
import org.netbeans.modules.nbfx.ide.vcs.HistoryRows.ActionsRow;
import org.netbeans.modules.nbfx.ide.vcs.HistoryRows.CommitRow;
import org.netbeans.modules.nbfx.ide.vcs.HistoryRows.FileRow;
import org.netbeans.modules.nbfx.ide.vcs.HistoryRows.MoreRow;
import org.netbeans.modules.nbfx.ide.vcs.HistoryRows.Row;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsChangeKind;
import org.openide.util.NbBundle;

/**
 * The commits of the History view as its Diff mode lists them, as NetBeans does: a table with a
 * row for each commit - its id, when and by whom it was made, the first line of its message -
 * and below a commit that is opened a row for each file it changed, by its name. The columns are
 * chosen, moved and sized by the user; that of the id is always there. It shows what it is given
 * and reads nothing: what is opened, selected or asked for is told to its {@link Host}.
 *
 * @since 1.10
 */
final class GitHistoryTable {

    /** Who the table is part of. Called on the FX thread. */
    interface Host {

        /** The user opened {@code commit}, or closed it. */
        void opened(Commit commit, boolean open);

        /**
         * The user selected {@code row}; {@code null} for none. Told again for the row that is
         * selected already when the user chooses it again, with the mouse or with Enter.
         */
        void selected(Row row);

        /** The user asked for the next commits of the search. */
        void showMore();

        /** What the row that asks for more says. */
        String moreText();

        /** What can be done with {@code commit}, for its context menu. */
        List<CommitAction> actionsOf(Commit commit);
    }

    /**
     * A column as it is laid out.
     *
     * @param id which one: {@code revision}, {@code time}, {@code author}, {@code message},
     *        {@code path}
     * @param width its width
     * @param visible whether it is shown
     */
    record ColumnState(String id, double width, boolean visible) {
    }

    /** The column of the id of a commit and of the name of a file: the one that is always shown. */
    static final String REVISION = "revision";
    private static final String TIME = "time";
    private static final String AUTHOR = "author";
    private static final String MESSAGE = "message";
    private static final String PATH = "path";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
            .withZone(ZoneId.systemDefault());
    private static final PseudoClass ADDED = PseudoClass.getPseudoClass("vcs-added");
    private static final PseudoClass MODIFIED = PseudoClass.getPseudoClass("vcs-modified");
    private static final PseudoClass DELETED = PseudoClass.getPseudoClass("vcs-deleted");

    private final Host host;
    private final TreeTableView<Row> view = new TreeTableView<>(new TreeItem<>());
    private final ContextMenu menu = new ContextMenu();
    /** While the rows are put in place: what changes then is not the user's doing. */
    private boolean filling;
    private Runnable onLayoutChanged = () -> { };

    GitHistoryTable(Host host, Label placeholder) {
        this.host = Objects.requireNonNull(host);
        view.setShowRoot(false);
        view.getRoot().setExpanded(true);
        view.getStyleClass().add("git-history-table");
        view.setPlaceholder(placeholder);
        view.setAccessibleText(message("Git.history.table"));
        // Chosen by the user, as in NetBeans: all but the one that says what a row is of.
        view.setTableMenuButtonVisible(true);
        view.setColumnResizePolicy(TreeTableView.CONSTRAINED_RESIZE_POLICY_SUBSEQUENT_COLUMNS);
        for (String id : List.of(REVISION, TIME, AUTHOR, MESSAGE, PATH)) {
            TreeTableColumn<Row, Row> column = new TreeTableColumn<>(message("Git.history.column." + id));
            column.setId(id);
            column.setCellValueFactory(features -> new ReadOnlyObjectWrapper<>(features.getValue().getValue()));
            column.setCellFactory(made -> new Cell(id));
            // The commits keep the order of the history, the newest first.
            column.setSortable(false);
            column.widthProperty().addListener((observable, was, now) -> layoutChanged());
            column.visibleProperty().addListener((observable, was, now) -> {
                if (!now && REVISION.equals(id)) {
                    // What a row is of is always said.
                    Platform.runLater(() -> column.setVisible(true));
                }
                layoutChanged();
            });
            view.getColumns().add(column);
        }
        column(REVISION).setPrefWidth(200);
        column(TIME).setPrefWidth(170);
        column(AUTHOR).setPrefWidth(170);
        column(MESSAGE).setPrefWidth(420);
        // Where a file is, for who wants it: not shown until asked for, as in NetBeans.
        column(PATH).setVisible(false);
        view.setTreeColumn(column(REVISION));
        view.getColumns().addListener((ListChangeListener<TreeTableColumn<Row, ?>>) change -> layoutChanged());
        view.getSelectionModel().selectedItemProperty().addListener((observable, was, now) -> {
            if (!filling) {
                host.selected(now == null ? null : now.getValue());
            }
        });
        // The actions of a commit, for the keyboard too: the menu of its row, or of one of its files.
        view.setContextMenu(menu);
        // Filled as the request comes down to the table, before the table shows its menu on the
        // way back up: filled after, the menu shown would be the one of the request before, and
        // none at all the first time.
        view.addEventFilter(ContextMenuEvent.CONTEXT_MENU_REQUESTED, event -> {
            // Of the row that is pointed at, whichever is selected; of the one selected when it
            // is asked for with the keyboard. Below the rows there is none to offer it for.
            Commit commit = switch (event.isKeyboardTrigger() ? selected()
                    : event.getPickResult() == null ? null : rowAt(event.getPickResult().getIntersectedNode())) {
                case CommitRow row -> row.commit();
                case ActionsRow row -> row.commit();
                case FileRow row -> row.commit();
                case MoreRow row -> null;
                case null -> null;
            };
            List<MenuItem> items = new ArrayList<>();
            for (CommitAction action : commit == null ? List.<CommitAction>of() : host.actionsOf(commit)) {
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
        view.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (selected() instanceof MoreRow && (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE)) {
                host.showMore();
                event.consume();
            } else if (selected() != null && event.getCode() == KeyCode.ENTER) {
                // Chosen again: what could not be shown of it is asked for again.
                host.selected(selected());
                event.consume();
            }
        });
        view.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            // The row selected, clicked again: no change of the selection tells of it. On that
            // row, not below the rows or on the header, where a click chooses nothing.
            if (event.getButton() == MouseButton.PRIMARY && selected() != null && !(selected() instanceof MoreRow)
                    && event.getPickResult() != null && selected().equals(rowAt(event.getPickResult().getIntersectedNode()))) {
                host.selected(selected());
            }
        });
    }

    /** The row drawn at {@code node}, or {@code null} below the rows and on the header. */
    private static Row rowAt(Node node) {
        for (Node at = node; at != null; at = at.getParent()) {
            if (at instanceof TreeTableRow<?> row) {
                return row.isEmpty() || !(row.getItem() instanceof Row item) ? null : item;
            }
        }
        return null;
    }

    /** The table itself. */
    TreeTableView<Row> view() {
        return view;
    }

    /**
     * Shows {@code rows}: each commit, the files that follow it below it, and the row that asks
     * for more. A commit that was there keeps its row, so that the table does not move for what
     * did not change.
     *
     * @param rows the rows in their order, with the files of every commit, opened or not
     * @param expanded the ids of the commits that are opened
     * @param selected the row to select, by what it is of; {@code null} for none
     */
    void show(List<Row> rows, Set<String> expanded, Row selected) {
        filling = true;
        try {
            Map<String, TreeItem<Row>> known = new HashMap<>();
            for (TreeItem<Row> item : view.getRoot().getChildren()) {
                if (item.getValue() instanceof CommitRow row) {
                    known.put(row.commit().id(), item);
                }
            }
            List<TreeItem<Row>> top = new ArrayList<>();
            TreeItem<Row> commit = null;
            List<Row> files = new ArrayList<>();
            for (Row row : rows) {
                switch (row) {
                    case CommitRow of -> {
                        setFiles(commit, files);
                        commit = known.get(of.commit().id());
                        if (commit == null) {
                            commit = commitItem();
                        }
                        commit.setValue(new CommitRow(of.commit(), expanded.contains(of.commit().id())));
                        files = new ArrayList<>();
                        top.add(commit);
                    }
                    case FileRow file -> files.add(file);
                    // What can be done with a commit is in its menu here, not in a row of links.
                    case ActionsRow actions -> { }
                    case MoreRow more -> {
                        setFiles(commit, files);
                        commit = null;
                        files = new ArrayList<>();
                        top.add(new TreeItem<>(more));
                    }
                }
            }
            setFiles(commit, files);
            if (!values(view.getRoot().getChildren()).equals(values(top))
                    || view.getRoot().getChildren().size() != top.size()) {
                view.getRoot().getChildren().setAll(top);
            }
            for (TreeItem<Row> item : top) {
                if (item.getValue() instanceof CommitRow row) {
                    item.setExpanded(row.expanded());
                }
            }
            TreeItem<Row> again = selected == null ? null : find(selected);
            if (again == null) {
                view.getSelectionModel().clearSelection();
            } else if (again != view.getSelectionModel().getSelectedItem()) {
                view.getSelectionModel().select(again);
                reveal(again);
            }
            // The row that asks for more says how many commits it is alone after.
            view.refresh();
        } finally {
            filling = false;
        }
    }

    /** The row selected, or {@code null}. */
    Row selected() {
        TreeItem<Row> item = view.getSelectionModel().getSelectedItem();
        return item == null ? null : item.getValue();
    }

    /** Selects the row of what {@code row} is of, as the user would: its host is told. */
    void select(Row row) {
        TreeItem<Row> item = row == null ? null : find(row);
        if (item == null) {
            view.getSelectionModel().clearSelection();
        } else {
            view.getSelectionModel().select(item);
            reveal(item);
        }
    }

    /**
     * Brings the row of {@code item}, selected by the view and not by the user, into view if it
     * is out of it: the first commit a page brought, below what is shown, or the one that was
     * selected far down the list of the summary. Not moved while it is in view.
     * <p>
     * What is in view is asked of the part the default skin lists its rows with (the
     * {@code virtual-flow}): there is no public way to it. Before that is there, or with a skin
     * that has none, nothing is moved - the row is selected all the same, and may be out of view.
     */
    private void reveal(TreeItem<Row> item) {
        int index = view.getRow(item);
        if (index >= 0 && view.lookup(".virtual-flow") instanceof VirtualFlow<?> flow && flow.getFirstVisibleCell() != null
                && flow.getLastVisibleCell() != null
                && (index < flow.getFirstVisibleCell().getIndex() || index > flow.getLastVisibleCell().getIndex())) {
            view.scrollTo(index);
        }
    }

    /** The rows in their order from the top, each with how deep it is: a file is below its commit. */
    List<String> texts() {
        List<String> texts = new ArrayList<>();
        for (int i = 0; i < view.getExpandedItemCount(); i++) {
            TreeItem<Row> item = view.getTreeItem(i);
            texts.add("  ".repeat(view.getTreeItemLevel(item) - 1) + text(item.getValue(), REVISION));
        }
        return texts;
    }

    /** The columns in their order, with their widths and whether they are shown. */
    List<ColumnState> columns() {
        return view.getColumns().stream()
                .map(column -> new ColumnState(column.getId(), column.getWidth(), column.isVisible())).toList();
    }

    /**
     * Arranges the columns as {@code saved}: their order, their widths and which are shown. A
     * column it does not name keeps its place after those it does; one it names that there is
     * none of is left aside, and that of the id is shown whatever it says.
     */
    void restoreColumns(List<ColumnState> saved) {
        List<TreeTableColumn<Row, ?>> ordered = new ArrayList<>();
        for (ColumnState state : saved) {
            TreeTableColumn<Row, ?> column = column(state.id());
            if (column != null && !ordered.contains(column)) {
                if (state.width() > 0) {
                    column.setPrefWidth(state.width());
                }
                column.setVisible(state.visible() || REVISION.equals(state.id()));
                ordered.add(column);
            }
        }
        for (TreeTableColumn<Row, ?> column : view.getColumns()) {
            if (!ordered.contains(column)) {
                ordered.add(column);
            }
        }
        if (!ordered.equals(view.getColumns())) {
            view.getColumns().setAll(ordered);
        }
    }

    /** Has {@code action} run when the user moves, sizes, shows or hides a column. */
    void setOnLayoutChanged(Runnable action) {
        onLayoutChanged = Objects.requireNonNull(action);
    }

    private void layoutChanged() {
        if (!filling) {
            onLayoutChanged.run();
        }
    }

    private TreeTableColumn<Row, ?> column(String id) {
        return view.getColumns().stream().filter(column -> id.equals(column.getId())).findFirst().orElse(null);
    }

    /** The item of a commit: told to the host when the user opens or closes it. */
    private TreeItem<Row> commitItem() {
        TreeItem<Row> item = new TreeItem<>();
        item.expandedProperty().addListener((observable, was, now) -> {
            if (!filling && item.getValue() instanceof CommitRow row && row.expanded() != now) {
                host.opened(row.commit(), now);
            }
        });
        return item;
    }

    private static void setFiles(TreeItem<Row> commit, List<Row> files) {
        if (commit != null && !values(commit.getChildren()).equals(files)) {
            commit.getChildren().setAll(files.stream().map(TreeItem::new).toList());
        }
    }

    private static List<Row> values(List<TreeItem<Row>> items) {
        return items.stream().map(TreeItem::getValue).toList();
    }

    /** The item of what {@code row} is of: the same commit, opened or not, the same file of it. */
    private TreeItem<Row> find(Row row) {
        for (TreeItem<Row> top : view.getRoot().getChildren()) {
            switch (row) {
                case CommitRow commit -> {
                    if (top.getValue() instanceof CommitRow at && at.commit().id().equals(commit.commit().id())) {
                        return top;
                    }
                }
                case ActionsRow actions -> {
                    // No row of its own here: that of its commit.
                    if (top.getValue() instanceof CommitRow at && at.commit().id().equals(actions.commit().id())) {
                        return top;
                    }
                }
                case FileRow file -> {
                    if (top.getValue() instanceof CommitRow at && at.commit().id().equals(file.commit().id())) {
                        for (TreeItem<Row> below : top.getChildren()) {
                            if (below.getValue() instanceof FileRow other
                                    && other.change().path().equals(file.change().path())) {
                                // Under a commit that is closed it is not to be seen: that one.
                                return top.isExpanded() ? below : top;
                            }
                        }
                        return top;
                    }
                }
                case MoreRow more -> {
                    if (top.getValue() instanceof MoreRow) {
                        return top;
                    }
                }
            }
        }
        return null;
    }

    /** What {@code row} says in the column {@code id}. */
    static String text(Row row, String id) {
        return switch (row) {
            case CommitRow of -> switch (id) {
                case REVISION -> of.commit().shortId();
                case TIME -> DATE.format(of.commit().date());
                case AUTHOR -> of.commit().email().isBlank() ? of.commit().author()
                        : NbBundle.getMessage(GitHistoryTable.class, "Git.history.who", of.commit().author(),
                                of.commit().email());
                case MESSAGE -> of.commit().summary();
                default -> "";
            };
            case FileRow file -> switch (id) {
                // How it changed by a letter, as in the Summary: its colour alone does not say it.
                case REVISION -> GitHistoryPane.letter(file.change().kind()) + " "
                        + file.change().path().substring(file.change().path().lastIndexOf('/') + 1);
                case PATH -> file.change().path();
                default -> "";
            };
            case ActionsRow actions -> "";
            case MoreRow more -> REVISION.equals(id) ? message("Git.history.more") : "";
        };
    }

    private static String message(String key) {
        return NbBundle.getMessage(GitHistoryTable.class, key);
    }

    /** A cell: what its row says in its column. */
    private final class Cell extends TreeTableCell<Row, Row> {

        private final String column;
        private final Hyperlink moreLink = new Hyperlink();
        private final Tooltip whole = new Tooltip();

        Cell(String column) {
            this.column = column;
            // Names and messages are user data: an underscore in one is no mnemonic.
            setMnemonicParsing(false);
            moreLink.setOnAction(event -> host.showMore());
            // Chosen with the keyboard as its row is: not a stop of its own.
            moreLink.setFocusTraversable(false);
            whole.setWrapText(true);
            whole.setMaxWidth(600);
        }

        @Override
        protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            getStyleClass().removeAll("git-history-revision", "git-history-file-name");
            pseudoClassStateChanged(ADDED, false);
            pseudoClassStateChanged(MODIFIED, false);
            pseudoClassStateChanged(DELETED, false);
            setGraphic(null);
            setTooltip(null);
            // A cell is used again for another row: what it said of the one before is not kept.
            setAccessibleText(null);
            if (empty || row == null) {
                setText(null);
                return;
            }
            String text = text(row, column);
            if (row instanceof MoreRow && REVISION.equals(column)) {
                moreLink.setText(host.moreText());
                setText(null);
                setGraphic(moreLink);
                setAccessibleText(moreLink.getText());
                return;
            }
            setText(text);
            if (!text.isEmpty()) {
                // Whole, for a column too narrow to say it.
                whole.setText(text);
                setTooltip(whole);
            }
            if (REVISION.equals(column) && row instanceof CommitRow commit) {
                getStyleClass().add("git-history-revision");
                // As its row in the Summary says it: what it is, who made it, opened or not.
                setAccessibleText(NbBundle.getMessage(GitHistoryTable.class,
                        commit.expanded() ? "Git.history.commit.expanded" : "Git.history.commit.collapsed",
                        commit.commit().shortId() + " " + commit.commit().summary() + ", "
                                + GitHistoryPane.who(commit.commit())));
            } else if (REVISION.equals(column) && row instanceof FileRow file) {
                getStyleClass().add("git-history-file-name");
                Change change = file.change();
                // By its colour how it changed, beside the letter that says it; and in words,
                // with the commit it is of, for who cannot see it.
                pseudoClassStateChanged(ADDED, change.kind() == VcsChangeKind.ADDED || change.kind() == VcsChangeKind.COPIED);
                pseudoClassStateChanged(MODIFIED, change.kind() == VcsChangeKind.MODIFIED
                        || change.kind() == VcsChangeKind.RENAMED || change.kind() == VcsChangeKind.TYPE_CHANGED);
                pseudoClassStateChanged(DELETED, change.kind() == VcsChangeKind.DELETED);
                setAccessibleText(NbBundle.getMessage(GitHistoryTable.class, "Git.history.file.accessible",
                        message("Git.kind." + change.kind().name()), change.path(), file.commit().shortId(),
                        file.commit().summary()));
                if (change.originalPath() != null) {
                    whole.setText(NbBundle.getMessage(GitHistoryTable.class, "Git.history.file.moved",
                            change.originalPath(), change.path()));
                } else {
                    whole.setText(change.path());
                }
            }
        }
    }
}
