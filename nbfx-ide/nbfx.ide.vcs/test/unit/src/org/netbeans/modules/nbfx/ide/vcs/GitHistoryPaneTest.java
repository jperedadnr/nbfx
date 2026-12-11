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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Label;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.ListCell;
import javafx.scene.control.Labeled;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.After;
import org.junit.Test;
import org.netbeans.modules.nbfx.ide.diff.DiffPair;
import org.netbeans.modules.nbfx.ide.diff.DiffSource;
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
import org.netbeans.modules.nbfx.platform.theme.NbfxTheme;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.util.NbPreferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Verifies the History summary on the headless JavaFX toolkit, over a stand-in for git: what it
 * searches with, what it shows of what is found, and what Show All Files, the filter and Show more
 * do.
 */
public class GitHistoryPaneTest {

    private static final Change APP = new Change(VcsChangeKind.MODIFIED, "src/app/App.java", null);
    private static final Change README = new Change(VcsChangeKind.ADDED, "README.md", null);
    private static final Commit NEWEST = commit("3333333ccc", "Grace Hopper", "Tidy up\n\nNothing else.", APP);
    private static final Commit MIDDLE = commit("2222222bbb", "Ada Lovelace", "Add the guide", APP);
    private static final Commit OLDEST = commit("1111111aaa", "Ada Lovelace", "first", APP);

    /** What the stand-in was asked: the criteria of each search, with what was skipped. */
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private volatile String failure;
    /** What reading more commits, or the other files of one, fails with; {@code null} when it does not. */
    private volatile String moreFailure;
    private volatile String changesFailure;
    private volatile String diffFailure;
    /** While set, a search is ended as if from outside: given up without the pane having asked. */
    private volatile boolean interrupted;
    /** While set, the other files of a commit, or the two sides of a file, are ended the same way. */
    private volatile boolean changesInterrupted;
    private volatile boolean diffInterrupted;
    private static final String FAILED_DIFF = "The file could not be read: fatal: bad object\nClick its row, or press Enter on it, to try again.";
    /** While set, the two sides of a file are not answered: they wait to be given up. */
    private volatile boolean diffHeld;
    /** While set, a search is not answered: it waits to be given up. */
    private volatile boolean held;
    private final AtomicInteger givenUp = new AtomicInteger();
    /** What is found past the commits of the first search. */
    private volatile GitHistory next = new GitHistory(List.of(OLDEST), false);

    @After
    public void hideWindows() throws InterruptedException {
        JavaFxTestSupport.hideWindows();
        // Forgets the scenes a themed test tracked, its listeners, and the theme it chose.
        NbfxTheme.dispose();
        NbPreferences.forModule(NbfxTheme.class).remove("theme");
        NbPreferences.forModule(NbfxTheme.class).remove("themeMode");
    }

    @Test
    public void showsWhatTheSearchFindsAndOpensACommitToItsFiles() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);

        assertEquals(List.of(new CommitRow(NEWEST, false), new CommitRow(MIDDLE, false), new MoreRow()),
                JavaFxTestSupport.onFx(() -> List.copyOf(pane.rows())));
        // The first search is for the paths the pane was made for, with the usual limit.
        assertEquals(List.of(new Criteria("", "", "", "", "", 50, true, List.of("src")) + " skip 0"), asked);

        JavaFxTestSupport.onFx(() -> {
            pane.list().getSelectionModel().select(1);
            pane.toggle(MIDDLE);
            assertEquals(List.of(new CommitRow(NEWEST, false), new CommitRow(MIDDLE, true), new FileRow(MIDDLE, APP),
                    new MoreRow()), List.copyOf(pane.rows()));
            // The commit that was selected still is, opened.
            assertEquals(new CommitRow(MIDDLE, true), pane.list().getSelectionModel().getSelectedItem());
            pane.toggle(MIDDLE);
            assertEquals(3, pane.rows().size());
        });
    }

    @Test
    public void showMoreAddsTheNextCommitsOfTheSearch() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);

        JavaFxTestSupport.onFx(pane::showMore);
        await(() -> pane.rows().size() == 3 && !(pane.rows().get(2) instanceof MoreRow));

        assertEquals(List.of(new CommitRow(NEWEST, false), new CommitRow(MIDDLE, false), new CommitRow(OLDEST, false)),
                JavaFxTestSupport.onFx(() -> List.copyOf(pane.rows())));
        assertTrue(asked.toString(), asked.get(1).endsWith(" skip 2"));
        // Nothing more to ask for: what is asked next is the search that follows.
        JavaFxTestSupport.onFx(() -> {
            pane.showMore();
            pane.search();
        });
        await(() -> pane.rows().size() == 3 && pane.rows().get(2) instanceof MoreRow);
        assertEquals(3, asked.size());
        assertTrue(asked.toString(), asked.get(2).endsWith(" skip 0"));
    }

    @Test
    public void theWayToThePathOfAHistoryIsALinkForEachFolderOnIt() throws Exception {
        GitHistoryPane pane = show(List.of("src/main/java/app/App.java"));
        List<String> opened = new ArrayList<>();
        JavaFxTestSupport.onFx(() -> {
            pane.setPathOpener("repo", opened::add);
            pane.applyCss();
            pane.layout();
            GitHistoryPathWay way = pane.pathWay();
            // With the room for all of it, which the bar may not have.
            double whole = way.prefWidth(-1);
            way.resize(whole, way.prefHeight(-1));
            way.layout();
            // The repository and each folder down to the file, and the file, which is no link:
            // its history is the one shown.
            assertEquals(List.of("repo", "src", "main", "java", "app"),
                    way.links().stream().map(Hyperlink::getText).toList());
            assertEquals("repo / src / main / java / app / App.java", way.shown());
            // What the path alone told is still told, and each link says what it opens.
            assertEquals("src/main/java/app/App.java", pane.pathsNote());
            assertEquals("Only commits that changed src/main/java/app/App.java", way.getAccessibleText());
            assertEquals("Show the history of src/main", way.links().get(2).getTooltip().getText());
            assertEquals("Show the history of repo", way.links().get(0).getAccessibleText());

            // Each is handed as the way of its folder in the repository; none for the repository.
            way.links().get(2).fire();
            way.links().get(0).fire();
            way.links().get(4).fire();
            assertEquals(List.of("src/main", "", "src/main/java/app"), opened);
            assertFalse(way.links().get(2).isVisited());

            // With less room than the way is long, whole folders give way from the repository
            // on, said by three dots: the folders next to the file are the ones gone to most.
            assertEquals(0, way.minWidth(-1), 0);
            // The room of the dots and of the last two folders with the file, whatever the font
            // the names are written in: the dots first, then the links and what parts them.
            List<Node> laid = way.getChildren();
            double room = Math.ceil(laid.get(0).prefWidth(-1));
            for (Node part : laid.subList(laid.size() - 5, laid.size())) {
                room += Math.ceil(part.prefWidth(-1));
            }
            way.resize(room + 1, way.prefHeight(-1));
            way.layout();
            assertEquals("\u2026 java / app / App.java", way.shown());
            assertFalse(way.links().get(0).isVisible());
            // A folder that has not its whole room is left out whole: not cut.
            way.resize(room - 2, way.prefHeight(-1));
            way.layout();
            assertEquals("\u2026 app / App.java", way.shown());
            // With room for the file alone, it is what is left; with less, it is still there.
            way.resize(1, way.prefHeight(-1));
            way.layout();
            assertEquals("\u2026 App.java", way.shown());
            // And all of it again with the room for it.
            way.resize(whole, way.prefHeight(-1));
            way.layout();
            assertEquals("repo / src / main / java / app / App.java", way.shown());
        });

        // The folders between a project and its sources are left out, where they are said to be:
        // the way goes from the project to the package. They are still what a link opens.
        GitHistoryPane inSources = show(List.of("launcher/src/main/java/app/App.java"));
        JavaFxTestSupport.onFx(() -> {
            opened.clear();
            inSources.setPathOpener("repo", opened::add,
                    java.util.Set.of("launcher/src", "launcher/src/main", "launcher/src/main/java"));
            GitHistoryPathWay way = inSources.pathWay();
            way.resize(way.prefWidth(-1), way.prefHeight(-1));
            way.layout();
            assertEquals("repo / launcher / app / App.java", way.shown());
            way.links().get(2).fire();
            way.links().get(1).fire();
            assertEquals(List.of("launcher/src/main/java/app", "launcher"), opened);
        });

        // A file at the top of the repository has the repository before it.
        GitHistoryPane top = show(List.of("build.xml"));
        JavaFxTestSupport.onFx(() -> {
            top.setPathOpener("repo", opened::add);
            assertEquals("repo / build.xml", top.pathWay().shown());
        });
        // Several paths have no one way, and are said as they were; the whole repository has none.
        GitHistoryPane ofThree = show(List.of("src", "docs", "build.xml"));
        GitHistoryPane ofAll = show(List.of());
        JavaFxTestSupport.onFx(() -> {
            ofThree.setPathOpener("repo", opened::add);
            ofAll.setPathOpener("repo", opened::add);
            assertNull(ofThree.pathWay());
            assertNull(ofAll.pathWay());
            assertEquals("src and 2 more", ofThree.pathsNote());
        });
    }

    @Test
    public void aHistoryOfSomePathsSaysThatItsCommitsAreThoseOfThemOnly() throws Exception {
        GitHistoryPane ofOne = show(List.of("src"));
        // The path alone in the bar, which has little room: what it means is told when pointed at.
        assertEquals("src", JavaFxTestSupport.onFx(ofOne::pathsNote));
        assertEquals("Only commits that changed src", JavaFxTestSupport.onFx(ofOne::pathsNoteTold));
        GitHistoryPane ofThree = show(List.of("src", "docs", "build.xml"));
        assertEquals("src and 2 more", JavaFxTestSupport.onFx(ofThree::pathsNote));
        assertEquals("Only commits that changed src\ndocs\nbuild.xml", JavaFxTestSupport.onFx(ofThree::pathsNoteTold));
        // Of the whole repository: every commit is listed, and nothing is said of paths.
        GitHistoryPane ofAll = show(List.of());
        assertEquals(null, JavaFxTestSupport.onFx(ofAll::pathsNote));
        assertEquals(null, JavaFxTestSupport.onFx(ofAll::pathsNoteTold));
    }

    @Test
    public void showMoreAsksFromWhereTheSearchStartedNotFromWhereTheBranchIsByNow() throws Exception {
        GitHistoryPane pane = show(List.of("src"), new GitHistory(List.of(NEWEST, MIDDLE), true, NEWEST.id()));
        await(() -> pane.rows().size() == 3);

        JavaFxTestSupport.onFx(pane::showMore);
        await(() -> pane.rows().size() == 3 && !(pane.rows().get(2) instanceof MoreRow));

        assertEquals(new Criteria(NEWEST.id(), "", "", "", "", 50, true, List.of("src")) + " skip 2", asked.get(1));
        // Searched again, it is of the branch as it is then.
        JavaFxTestSupport.onFx(pane::search);
        await(() -> asked.size() == 3);
        assertEquals(new Criteria("", "", "", "", "", 50, true, List.of("src")) + " skip 0", asked.get(2));
    }

    @Test
    public void moreCommitsThatCannotBeReadAreSaidSoAndAskedForAgain() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        assertEquals(null, JavaFxTestSupport.onFx(pane::problemText));

        moreFailure = "fatal: unable to read tree";
        JavaFxTestSupport.onFx(() -> {
            pane.list().getSelectionModel().select(2);
            pane.showMore();
        });
        await(() -> pane.problemText() != null);
        JavaFxTestSupport.onFx(() -> {
            assertEquals("No more commits could be read: fatal: unable to read tree", pane.problemText());
            // What was found stays, with the row to ask again.
            assertEquals(List.of(new CommitRow(NEWEST, false), new CommitRow(MIDDLE, false), new MoreRow()),
                    List.copyOf(pane.rows()));
        });

        moreFailure = null;
        JavaFxTestSupport.onFx(pane::showMore);
        await(() -> pane.rows().size() == 3 && !(pane.rows().get(2) instanceof MoreRow));
        JavaFxTestSupport.onFx(() -> {
            assertEquals(null, pane.problemText());
            // The row that asked is gone: the first commit it brought is selected in its place.
            assertEquals(new CommitRow(OLDEST, false), pane.list().getSelectionModel().getSelectedItem());
        });
    }

    @Test
    public void showMoreSelectsTheFirstCommitItBringsAlsoWithMoreToAskFor() throws Exception {
        next = new GitHistory(List.of(OLDEST), true);
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);

        JavaFxTestSupport.onFx(() -> {
            pane.list().getSelectionModel().select(2);
            pane.showMore();
        });
        await(() -> pane.rows().size() == 4);
        JavaFxTestSupport.onFx(() -> {
            // The row that asked is still there, further down: not selected in place of the commit.
            assertEquals(new MoreRow(), pane.rows().get(3));
            assertEquals(new CommitRow(OLDEST, false), pane.list().getSelectionModel().getSelectedItem());
        });

        // Another row was selected meanwhile: left where it is.
        JavaFxTestSupport.onFx(() -> {
            pane.list().getSelectionModel().select(0);
            pane.showMore();
        });
        await(() -> pane.rows().size() == 5);
        assertEquals(new CommitRow(NEWEST, false),
                JavaFxTestSupport.onFx(() -> pane.list().getSelectionModel().getSelectedItem()));
    }

    @Test
    public void showMoreSelectsTheFirstCommitItBringsInTheTableToo() throws Exception {
        next = new GitHistory(List.of(OLDEST), true);
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);

        JavaFxTestSupport.onFx(() -> {
            pane.setDiffMode(true);
            pane.table().select(new MoreRow());
            assertEquals(new MoreRow(), pane.table().selected());
            pane.showMore();
        });
        await(() -> pane.table().selected() instanceof CommitRow);
        // The row that asked is still there, with more to ask for: the commit it brought is selected.
        assertEquals(OLDEST, ((CommitRow) JavaFxTestSupport.onFx(() -> pane.table().selected())).commit());
    }

    @Test
    public void whatFailedOfMoreCommitsAndOfTheFilesOfACommitAreSaidApart() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        String more = "No more commits could be read: fatal: unable to read tree";
        String newest = "The other files of 3333333 could not be read: fatal: bad object";
        String middle = "The other files of 2222222 could not be read: fatal: bad object";

        moreFailure = "fatal: unable to read tree";
        changesFailure = "fatal: bad object";
        JavaFxTestSupport.onFx(pane::showMore);
        await(() -> more.equals(pane.problemText()));
        JavaFxTestSupport.onFx(() -> {
            pane.showAll().setSelected(true);
            pane.toggle(NEWEST);
            pane.toggle(MIDDLE);
        });
        await(() -> (more + "\n" + newest + "\n" + middle).equals(pane.problemText()));

        // The files of one are read at last: what was said of the other, and of the commits, stays.
        changesFailure = null;
        JavaFxTestSupport.onFx(() -> {
            pane.toggle(NEWEST);
            pane.toggle(NEWEST);
        });
        await(() -> (more + "\n" + middle).equals(pane.problemText()));

        // And the commits: what was said of the files of the other stays.
        moreFailure = null;
        JavaFxTestSupport.onFx(pane::showMore);
        await(() -> middle.equals(pane.problemText()));

        // Searched again, nothing of the search before is said.
        JavaFxTestSupport.onFx(pane::search);
        assertEquals(null, JavaFxTestSupport.onFx(pane::problemText));
    }

    @Test
    public void theRootAsAPathIsTheWholeRepository() throws Exception {
        // However it is written.
        for (String written : List.of(".", "", "./", "./.", ".//")) {
            asked.clear();
            GitHistoryPane pane = show(List.of(written));
            await(() -> pane.rows().size() == 3);

            assertEquals(written, List.of(new Criteria("", "", "", "", "", 50, true, List.of()) + " skip 0"), asked);
            assertTrue(written,
                    JavaFxTestSupport.onFx(() -> pane.showAll().isDisabled() && pane.showAll().isSelected()));
        }
        // A folder is not it, nor one that only starts as it is written.
        asked.clear();
        GitHistoryPane ofFolder = show(List.of("./src"));
        await(() -> ofFolder.rows().size() == 3);
        assertTrue(JavaFxTestSupport.onFx(() -> !ofFolder.showAll().isDisabled() && !ofFolder.showAll().isSelected()));
    }

    @Test
    public void whatIsSaidOfTheFilesOfACommitIsSaidWhileItsRowIsThere() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        String newest = "The other files of 3333333 could not be read: fatal: bad object";

        changesFailure = "fatal: bad object";
        JavaFxTestSupport.onFx(() -> {
            pane.showAll().setSelected(true);
            pane.toggle(NEWEST);
        });
        await(() -> newest.equals(pane.problemText()));

        JavaFxTestSupport.onFx(() -> {
            // Filtered away, and back.
            pane.filterText().setText("ada");
            assertEquals(null, pane.problemText());
            pane.filterText().setText("");
            assertEquals(newest, pane.problemText());
            // Only the files of the search asked for, and all of them again: that asks again.
            pane.showAll().setSelected(false);
            assertEquals(null, pane.problemText());
        });
        int before = asked.size();
        JavaFxTestSupport.onFx(() -> pane.showAll().setSelected(true));
        await(() -> asked.size() == before + 1 && newest.equals(pane.problemText()));
        // Closed: nothing is said of a row that is not there.
        JavaFxTestSupport.onFx(() -> {
            pane.toggle(NEWEST);
            assertEquals(null, pane.problemText());
        });
        // Opened again it is asked for again, and what was said of the last time is not said meanwhile.
        changesFailure = null;
        JavaFxTestSupport.onFx(() -> {
            pane.toggle(NEWEST);
            assertEquals(null, pane.problemText());
        });
        await(() -> pane.rows().size() == 5);
        assertEquals(null, JavaFxTestSupport.onFx(pane::problemText));
    }

    @Test
    public void whatIsSaidOfTheFilesOfACommitFollowsItsRowInTheTableToo() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        String newest = "The other files of 3333333 could not be read: fatal: bad object";
        changesFailure = "fatal: bad object";
        JavaFxTestSupport.onFx(() -> {
            pane.setDiffMode(true);
            pane.showAll().setSelected(true);
            pane.toggle(NEWEST);
        });
        await(() -> newest.equals(pane.problemText()));

        JavaFxTestSupport.onFx(() -> {
            // Filtered away and back, and with the files of the search only: as in the list.
            pane.filterText().setText("ada");
            assertEquals(null, pane.problemText());
            pane.filterText().setText("");
            assertEquals(newest, pane.problemText());
            pane.showAll().setSelected(false);
            assertEquals(null, pane.problemText());
        });
    }

    @Test
    public void theRowThatAsksForMoreIsChosenWithTheKeyboard() throws Exception {
        next = new GitHistory(List.of(OLDEST), true);
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);

        JavaFxTestSupport.onFx(() -> {
            pane.list().getSelectionModel().select(2);
            // Another key asks for nothing.
            press(pane, KeyCode.RIGHT);
            assertEquals(1, asked.size());
            press(pane, KeyCode.ENTER);
        });
        await(() -> pane.rows().size() == 4);
        assertEquals(2, asked.size());
        JavaFxTestSupport.onFx(() -> {
            // The commit it brought is selected: the row is chosen again, with the other key.
            pane.list().getSelectionModel().select(3);
            press(pane, KeyCode.SPACE);
        });
        await(() -> pane.rows().size() == 5);
        assertEquals(3, asked.size());
        // And on a commit, the same keys open it: not asked of the search.
        JavaFxTestSupport.onFx(() -> {
            pane.list().getSelectionModel().select(0);
            press(pane, KeyCode.ENTER);
            assertEquals(new CommitRow(NEWEST, true), pane.rows().get(0));
        });
        assertEquals(3, asked.size());
    }

    private static void press(GitHistoryPane pane, KeyCode code) {
        Event.fireEvent(pane.list(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    @Test
    public void aFileIsToldWithTheCommitItIsOf() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);

        JavaFxTestSupport.onFx(() -> pane.toggle(NEWEST));
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            assertEquals("Modified: src/app/App.java, in commit 3333333 Tidy up", cell(pane, 1).getAccessibleText());
        });

        // One moved says where it was too: the row shows that under the pointer only.
        Change moved = new Change(VcsChangeKind.RENAMED, "src/app/Main.java", "src/old/Start.java");
        Commit mover = commit("5555555eee", "Ada Lovelace", "Move it", moved);
        GitHistoryPane other = show(List.of("src"), new GitHistory(List.of(mover), false));
        await(() -> other.rows().size() == 1);
        JavaFxTestSupport.onFx(() -> other.toggle(mover));
        JavaFxTestSupport.onFx(() -> {
            other.applyCss();
            other.layout();
            assertEquals("Renamed: src/app/Main.java, from src/old/Start.java, in commit 5555555 Move it",
                    cell(other, 1).getAccessibleText());
        });
    }

    @Test
    public void theTextsOfASelectedRowAreThoseThatReadOnIt() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        themed(pane);
        Color strong = colourOf(pane, "-nbfx-text-strong");
        Color onAccent = colourOf(pane, "-nbfx-on-accent");
        Color modified = colourOf(pane, "-nbfx-accent-text");
        // Under the dark theme the accent as text is not the fill: a row drawn with the fill would show.
        assertNotEquals(colourOf(pane, "-nbfx-accent"), modified);

        JavaFxTestSupport.onFx(() -> {
            pane.toggle(NEWEST);
            // Something else has the focus: the row is selected on the neutral bar.
            pane.filterText().requestFocus();
        });
        // The commit, its file, and the row to ask for more: each selected in turn.
        for (int index : List.of(0, 1, 3)) {
            JavaFxTestSupport.onFx(() -> {
                pane.list().getSelectionModel().select(index);
                pane.applyCss();
                pane.layout();
                assertFalse(pane.list().isFocused());
                List<Labeled> texts = texts(cell(pane, index));
                assertFalse(texts.isEmpty());
                texts.forEach(text -> assertEquals(text.getStyleClass() + " " + text.getText(), strong,
                        text.getTextFill()));
            });
        }
        JavaFxTestSupport.onFx(() -> pane.list().requestFocus());
        for (int index : List.of(0, 1, 3)) {
            JavaFxTestSupport.onFx(() -> {
                pane.list().getSelectionModel().select(index);
                pane.applyCss();
                pane.layout();
                assertTrue(pane.list().isFocused());
                texts(cell(pane, index)).forEach(text -> assertEquals(text.getStyleClass() + " " + text.getText(),
                        onAccent, text.getTextFill()));
            });
        }
        // And one that is not selected keeps the colour of its change.
        JavaFxTestSupport.onFx(() -> {
            pane.list().getSelectionModel().select(0);
            pane.applyCss();
            pane.layout();
            assertEquals(modified, ((Labeled) cell(pane, 1).lookup(".git-history-kind")).getTextFill());
        });
    }

    /**
     * The pane under the dark theme, as the rows look their colours up through it: the one whose
     * accent as text differs from the accent fill, so that the two cannot be confused.
     */
    private static void themed(GitHistoryPane pane) throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            NbfxTheme.setTheme("dark");
            NbfxTheme.apply(pane.getScene());
            pane.applyCss();
            pane.layout();
        });
    }

    /** The colour {@code token} resolves to in the theme in use. */
    private static Color colourOf(GitHistoryPane pane, String token) throws InterruptedException {
        return JavaFxTestSupport.onFx(() -> {
            Label probe = new Label(token);
            probe.setStyle("-fx-text-fill: " + token + ";");
            pane.getChildren().add(probe);
            try {
                probe.applyCss();
                return (Color) probe.getTextFill();
            } finally {
                pane.getChildren().remove(probe);
            }
        });
    }

    /** The texts a row shows: its labels, and the link of the one that asks for more. */
    private static List<Labeled> texts(ListCell<?> cell) {
        List<Labeled> texts = new ArrayList<>();
        cell.lookupAll(".label").forEach(node -> texts.add((Labeled) node));
        cell.lookupAll(".hyperlink").forEach(node -> texts.add((Labeled) node));
        return texts.stream().filter(text -> text.isVisible() && text != cell).toList();
    }

    @Test
    public void aSearchGivenUpForAnotherIsEndedAndWhatTheOtherFindsIsShown() throws Exception {
        held = true;
        GitHistoryPane pane = show(List.of("src"));
        await(() -> asked.size() == 1);
        assertEquals(0, givenUp.get());

        // Searched again while the first is still on its way: that one is told, and gives up.
        JavaFxTestSupport.onFx(() -> pane.option("message").setText("guide"));
        JavaFxTestSupport.onFx(pane::search);
        awaitOff(() -> givenUp.get() == 1);
        assertTrue(JavaFxTestSupport.onFx(() -> pane.rows().isEmpty()));
        // And once more, while the second is on its way too: given up as the first was, before
        // the third is let go on - let go on first, the second could answer and not give up.
        JavaFxTestSupport.onFx(pane::search);
        awaitOff(() -> givenUp.get() == 2);
        assertTrue(JavaFxTestSupport.onFx(() -> pane.rows().isEmpty()));
        held = false;
        await(() -> pane.rows().size() == 3);
        assertEquals(3, asked.size());
        assertEquals(2, givenUp.get());
    }

    @Test
    public void aPaneThatIsClosedGivesUpWhatItReadsAndReadsNothingMore() throws Exception {
        held = true;
        GitHistoryPane pane = show(List.of("src"));
        await(() -> asked.size() == 1);

        JavaFxTestSupport.onFx(pane::dispose);
        awaitOff(() -> givenUp.get() == 1);
        held = false;
        JavaFxTestSupport.onFx(() -> {
            pane.search();
            pane.showMore();
            pane.toggle(NEWEST);
            pane.showAll().setSelected(true);
        });
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(1, asked.size());
        assertTrue(JavaFxTestSupport.onFx(() -> pane.rows().isEmpty()));
        // Nothing is on its way any longer, and it is not said to be.
        assertEquals("", JavaFxTestSupport.onFx(pane::placeholderText));
    }

    @Test
    public void theOtherFilesOfACommitThatCouldNotBeReadAreAskedForAgain() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);

        changesFailure = "fatal: bad object";
        JavaFxTestSupport.onFx(() -> {
            pane.showAll().setSelected(true);
            pane.toggle(NEWEST);
        });
        await(() -> pane.problemText() != null);
        JavaFxTestSupport.onFx(() -> {
            assertEquals("The other files of 3333333 could not be read: fatal: bad object", pane.problemText());
            // The files the search listed are shown meanwhile.
            assertEquals(List.of(new CommitRow(NEWEST, true), new FileRow(NEWEST, APP), new CommitRow(MIDDLE, false),
                    new MoreRow()), List.copyOf(pane.rows()));
        });

        // Not taken for read: closed and opened again, it is asked for again.
        changesFailure = null;
        JavaFxTestSupport.onFx(() -> {
            pane.toggle(NEWEST);
            pane.toggle(NEWEST);
        });
        await(() -> pane.rows().size() == 5);
        assertEquals(null, JavaFxTestSupport.onFx(pane::problemText));
        assertEquals(List.of("changes " + NEWEST.id(), "changes " + NEWEST.id()), asked.subList(1, 3));
    }

    @Test
    public void theArrowOpensACommitWithOneClickOfTheButtonThatOpens() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);

        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            Node arrow = pane.list().lookupAll(".git-history-arrow-box").iterator().next();
            click(arrow, MouseButton.SECONDARY, 1);
            click(arrow, MouseButton.MIDDLE, 1);
            assertEquals(new CommitRow(NEWEST, false), pane.rows().get(0));
            // Clicked twice: opened by the first, and left so by the second.
            click(arrow, MouseButton.PRIMARY, 1);
            assertEquals(new CommitRow(NEWEST, true), pane.rows().get(0));
            pane.applyCss();
            pane.layout();
            click(pane.list().lookupAll(".git-history-arrow-box").iterator().next(), MouseButton.PRIMARY, 2);
            assertEquals(new CommitRow(NEWEST, true), pane.rows().get(0));
        });
    }

    private static void click(Node on, MouseButton button, int count) {
        Event.fireEvent(on, new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, button, count, false, false, false,
                false, button == MouseButton.PRIMARY, button == MouseButton.MIDDLE, button == MouseButton.SECONDARY,
                true, false, true, new PickResult(on, 0, 0)));
    }

    @Test
    public void aLongMessageIsReadWholeWhenItsCommitIsOpened() throws Exception {
        String line = "A first line that goes on and on, far past what a row of the list has room for, "
                + "and then some more of it so that it cannot fit in nine hundred pixels by any means at all";
        Commit wordy = commit("4444444ddd", "Ada Lovelace", line + "\n\n" + line + " " + line, APP);
        GitHistoryPane pane = show(List.of("src"), new GitHistory(List.of(wordy), false));
        await(() -> pane.rows().size() == 1);

        double closed = JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            ListCell<?> cell = cell(pane, 0);
            // No wider than the list, whatever it holds; its first line is there whole when pointed at.
            assertTrue(cell.getWidth() + " in " + pane.list().getWidth(), cell.getWidth() <= pane.list().getWidth());
            Label summary = (Label) cell.lookup(".git-history-summary");
            assertEquals(line, summary.getTooltip().getText());
            assertTrue(cell.getAccessibleText(), cell.getAccessibleText().endsWith(", collapsed"));
            return cell.getHeight();
        });
        JavaFxTestSupport.onFx(() -> pane.toggle(wordy));
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            ListCell<?> cell = cell(pane, 0);
            // Opened, its first line takes the lines it needs.
            assertTrue(cell.getHeight() + " over " + closed, cell.getHeight() > closed);
            assertTrue(cell.getWidth() <= pane.list().getWidth());
            assertTrue(cell.getAccessibleText(), cell.getAccessibleText().endsWith(", expanded"));
        });
    }

    @Test
    public void theRestOfAMessageIsShownWhenAskedForAndNotByItself() throws Exception {
        String rest = "* one change\n\n* another\n\n* a third\n\n* a fourth\n\n* a fifth\n\n* and one more";
        Commit wordy = commit("4444444ddd", "Ada Lovelace", "Many things at once\n\n" + rest, APP);
        Commit terse = commit("5555555eee", "Ada Lovelace", "One line", APP);
        GitHistoryPane pane = show(List.of("src"), new GitHistory(List.of(wordy, terse), false));
        await(() -> pane.rows().size() == 2);

        double[] opened = new double[1];
        JavaFxTestSupport.onFx(() -> {
            pane.list().getSelectionModel().select(0);
            pane.toggle(wordy);
            pane.toggle(terse);
            pane.applyCss();
            pane.layout();
            // Opened, a commit shows its first line and its files: the rest of what it says
            // would put them far below, and is one link away.
            ListCell<?> cell = cell(pane, 0);
            Hyperlink link = (Hyperlink) cell.lookup(".git-history-message-link");
            assertTrue(link.isVisible());
            assertEquals("Show the whole message", link.getText());
            assertFalse(texts(cell).stream().anyMatch(text -> text.getText().contains("another")));
            assertFalse(pane.isWholeMessage(wordy));
            opened[0] = cell.getHeight();
            // Not a stop of its own for the keyboard, as the other links of a row are not.
            assertFalse(link.isFocusTraversable());
            // A message of one line has nothing more to show.
            ListCell<?> other = pane.list().lookupAll(".list-cell").stream().map(node -> (ListCell<?>) node)
                    .filter(each -> each.getItem() instanceof CommitRow row && row.commit() == terse).findFirst()
                    .orElseThrow();
            assertFalse(other.lookup(".git-history-message-link").isVisible());
            link.fire();
        });
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            ListCell<?> cell = cell(pane, 0);
            assertTrue(pane.isWholeMessage(wordy));
            assertTrue(texts(cell).stream().anyMatch(text -> text.getText().equals(rest)));
            assertTrue(cell.getHeight() + " over " + opened[0], cell.getHeight() > opened[0] * 2);
            Hyperlink link = (Hyperlink) cell.lookup(".git-history-message-link");
            assertEquals("Show the first line only", link.getText());
            // The commit is as it was: opened, with its file under it, and selected.
            assertEquals(new CommitRow(wordy, true), pane.rows().get(0));
            assertEquals(new FileRow(wordy, APP), pane.rows().get(1));
            assertEquals(new CommitRow(wordy, true), pane.list().getSelectionModel().getSelectedItem());
            link.fire();
        });
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            assertFalse(pane.isWholeMessage(wordy));
            assertEquals(opened[0], cell(pane, 0).getHeight(), 0.5);

            // With the keyboard: Right goes one step further in than opened, and Left comes back
            // by that step before it closes the commit.
            press(pane, KeyCode.RIGHT);
            assertTrue(pane.isWholeMessage(wordy));
            assertEquals(new CommitRow(wordy, true), pane.rows().get(0));
            press(pane, KeyCode.LEFT);
            assertFalse(pane.isWholeMessage(wordy));
            assertEquals(new CommitRow(wordy, true), pane.rows().get(0));
            press(pane, KeyCode.LEFT);
            assertEquals(new CommitRow(wordy, false), pane.rows().get(0));

            // Closed with its message whole, and opened again: its first line, as any other.
            pane.toggle(wordy);
            pane.setWholeMessage(wordy, true);
            assertTrue(pane.isWholeMessage(wordy));
            pane.toggle(wordy);
            pane.toggle(wordy);
            assertFalse(pane.isWholeMessage(wordy));
            // Nor is anything shown whole of one that is not opened, or that has one line.
            pane.toggle(wordy);
            pane.setWholeMessage(wordy, true);
            pane.setWholeMessage(terse, true);
            assertFalse(pane.isWholeMessage(wordy));
            assertFalse(pane.isWholeMessage(terse));
        });
    }

    private static ListCell<?> cell(GitHistoryPane pane, int index) {
        return pane.list().lookupAll(".list-cell").stream().map(cell -> (ListCell<?>) cell)
                .filter(cell -> !cell.isEmpty() && cell.getIndex() == index).findFirst().orElseThrow();
    }

    @Test
    public void searchOptionsAreWhatIsSearchedWith() throws Exception {
        GitHistoryPane pane = show(List.of());
        await(() -> pane.rows().size() == 3);

        JavaFxTestSupport.onFx(() -> {
            pane.option("message").setText("guide");
            pane.option("author").setText("ada");
            pane.option("branch").setText("main");
            pane.option("from").setText("2026-03-01");
            pane.option("to").setText("v1");
            pane.option("limit").setText("many");
            pane.includeMerges().setSelected(false);
            pane.toggle(NEWEST);
            pane.search();
            // What was shown goes while the new search runs.
            assertTrue(pane.rows().isEmpty());
            assertEquals("Searching...", pane.placeholderText());
            // A limit that is no number is the usual one, and says so.
            assertEquals("50", pane.option("limit").getText());
        });
        await(() -> pane.rows().size() == 3);

        assertEquals(new Criteria("main", "guide", "ada", "2026-03-01", "v1", 50, false, List.of()) + " skip 0",
                asked.get(1));
        // A new search starts with every commit closed.
        assertEquals(new CommitRow(NEWEST, false), JavaFxTestSupport.onFx(() -> pane.rows().get(0)));
        // The whole repository has no other files to show: all are, which is said in the place
        // of the choice, and is not one to make - the bar is the same from a history to the next.
        JavaFxTestSupport.onFx(() -> {
            assertTrue(pane.showAll().isVisible() && pane.showAll().isManaged());
            assertTrue(pane.showAll().isDisabled() && pane.showAll().isSelected());
            assertEquals("All files of each revision are shown: this is the history of the whole repository",
                    pane.showAll().getTooltip().getText());
        });
        // The options are closed until asked for, and say once what From and To take.
        JavaFxTestSupport.onFx(() -> {
            assertFalse(pane.options().isExpanded());
            assertEquals(1, pane.options().getContent().lookupAll(".git-history-hint").size());
        });
    }

    @Test
    public void showAllFilesReadsTheOtherFilesOfAnOpenedCommit() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        assertTrue(JavaFxTestSupport.onFx(() -> pane.showAll().isVisible() && !pane.showAll().isDisabled()));

        JavaFxTestSupport.onFx(() -> {
            pane.toggle(NEWEST);
            pane.showAll().setSelected(true);
        });
        await(() -> pane.rows().size() == 5);

        assertEquals(List.of(new CommitRow(NEWEST, true), new FileRow(NEWEST, README), new FileRow(NEWEST, APP),
                new CommitRow(MIDDLE, false), new MoreRow()), JavaFxTestSupport.onFx(() -> List.copyOf(pane.rows())));
        assertEquals("changes " + NEWEST.id(), asked.get(1));

        // Read once: opened again, and another one opened, each asks once.
        JavaFxTestSupport.onFx(() -> {
            pane.toggle(NEWEST);
            pane.toggle(NEWEST);
            pane.toggle(MIDDLE);
        });
        await(() -> pane.rows().size() == 7);
        assertEquals(3, asked.size());

        JavaFxTestSupport.onFx(() -> pane.showAll().setSelected(false));
        assertEquals(5, (int) JavaFxTestSupport.onFx(() -> pane.rows().size()));
    }

    @Test
    public void theFilterLeavesTheCommitsThatHaveItsText() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);

        JavaFxTestSupport.onFx(() -> {
            pane.filterText().setText("grace");
            assertEquals(List.of(new CommitRow(NEWEST, false), new MoreRow()), List.copyOf(pane.rows()));
            pane.filterField().setValue(Field.MESSAGE);
            // None left of those read so far, and there are more to read: the row to ask for
            // them stays, and says why it is alone.
            assertEquals(List.of(new MoreRow()), List.copyOf(pane.rows()));
            assertEquals("None of the 2 commits found so far has that text. Show more...", pane.moreText());
            pane.filterText().setText("");
            assertEquals(3, pane.rows().size());
            assertEquals("Show more...", pane.moreText());
            pane.filterText().setText("grace");
            pane.showMore();
        });
        // None in the rest either, and no more to read: said in place of the rows.
        await(() -> pane.rows().isEmpty());
        assertEquals("No commit among those found has that text", JavaFxTestSupport.onFx(pane::placeholderText));
        JavaFxTestSupport.onFx(() -> pane.filterText().setText(""));
        assertEquals(3, (int) JavaFxTestSupport.onFx(() -> pane.rows().size()));
    }

    @Test
    public void anOpenedCommitOffersItsActionsAsLinksAndInItsMenu() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        List<String> done = new CopyOnWriteArrayList<>();

        JavaFxTestSupport.onFx(() -> {
            // Without actions an opened commit shows its files only.
            pane.toggle(MIDDLE);
            assertEquals(List.of(new CommitRow(NEWEST, false), new CommitRow(MIDDLE, true), new FileRow(MIDDLE, APP),
                    new MoreRow()), List.copyOf(pane.rows()));

            pane.setCommitActions(commit -> List.of(
                    new GitHistoryPane.CommitAction("Checkout " + commit.shortId(),
                            () -> done.add("checkout " + commit.id())),
                    new GitHistoryPane.CommitAction("Tag Commit", () -> done.add("tag " + commit.id()))));
            assertEquals(List.of(new CommitRow(NEWEST, false), new CommitRow(MIDDLE, true), new ActionsRow(MIDDLE),
                    new FileRow(MIDDLE, APP), new MoreRow()), List.copyOf(pane.rows()));
        });
        // Drawn as links that do what they say.
        await(() -> !links(pane).isEmpty());
        JavaFxTestSupport.onFx(() -> {
            List<Hyperlink> links = links(pane);
            assertEquals(List.of("Checkout 2222222", "Tag Commit"), links.stream().map(Hyperlink::getText).toList());
            links.get(1).fire();
            assertEquals(List.of("tag " + MIDDLE.id()), done);

            // And in the menu of the commit, whichever of its rows is selected, when it is asked
            // for with the keyboard.
            pane.list().getSelectionModel().select(3);
            List<MenuItem> items = menuAt(pane, null);
            assertEquals(List.of("Checkout 2222222", "Tag Commit"), items.stream().map(MenuItem::getText).toList());
            items.get(0).fire();
            assertEquals(List.of("tag " + MIDDLE.id(), "checkout " + MIDDLE.id()), done);
        });
    }

    @Test
    public void theMenuIsOfTheCommitPointedAtNotOfTheOneSelected() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.setCommitActions(commit -> List.of(new GitHistoryPane.CommitAction("Checkout " + commit.shortId(),
                    () -> { })));
            pane.toggle(MIDDLE);
            // 3333333, 2222222 with its links and its file, and the row that asks for more.
            pane.list().getSelectionModel().select(0);
        });
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            // The newest commit is selected; the other one, and each of its rows, is pointed at.
            for (int index : List.of(1, 2, 3)) {
                assertEquals("row " + index, List.of("Checkout 2222222"),
                        menuAt(pane, cell(pane, index)).stream().map(MenuItem::getText).toList());
            }
            // Something inside a row is that row.
            assertEquals(List.of("Checkout 3333333"), menuAt(pane, cell(pane, 0).lookup(".git-history-summary"))
                    .stream().map(MenuItem::getText).toList());
            assertEquals(new CommitRow(NEWEST, false), pane.list().getSelectionModel().getSelectedItem());
            // The row that asks for more is of no commit, and below the rows there is none.
            assertEquals(List.of(), menuAt(pane, cell(pane, 4)));
            assertEquals(List.of(), menuAt(pane, pane.list()));
            ListCell<?> blank = pane.list().lookupAll(".list-cell").stream().map(cell -> (ListCell<?>) cell)
                    .filter(ListCell::isEmpty).findFirst().orElse(null);
            if (blank != null) {
                assertEquals(List.of(), menuAt(pane, blank));
            }
        });
    }

    /** The menu asked for with the mouse over {@code node}; with the keyboard for {@code null}. */
    private static List<MenuItem> menuAt(GitHistoryPane pane, Node node) {
        Event.fireEvent(pane.list(), new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                0, 0, 0, 0, node == null, new PickResult(node == null ? pane.list() : node, 0, 0)));
        return List.copyOf(pane.list().getContextMenu().getItems());
    }

    @Test
    public void aSearchThatFailsSaysWhatGitSaid() throws Exception {
        failure = "fatal: bad revision 'nowhere'";
        GitHistoryPane pane = show(List.of("src"));
        await(() -> "fatal: bad revision 'nowhere'".equals(pane.placeholderText()));
        assertTrue(JavaFxTestSupport.onFx(() -> pane.rows().isEmpty()));

        // One that says nothing is said to have failed, not shown as nothing.
        failure = "";
        JavaFxTestSupport.onFx(pane::search);
        await(() -> "The history could not be read".equals(pane.placeholderText()));

        failure = null;
        JavaFxTestSupport.onFx(pane::search);
        await(() -> pane.rows().size() == 3);
    }

    @Test
    public void theDiffListsTheCommitsInATableOverTheDiffOfWhatIsSelected() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            // Of the summary, until asked for: nothing of the diff is read, nor to be done with it.
            assertFalse(pane.isDiffMode());
            assertTrue(pane.summaryModeButton().isSelected());
            assertTrue(pane.nextDifferenceButton().isDisabled() && pane.previousDifferenceButton().isDisabled());
            assertTrue(pane.besideButton().isDisabled());
            // Each says what it does, as in NetBeans.
            assertEquals("Show search results as a single list of all found commits",
                    pane.summaryModeButton().getTooltip().getText());
            assertTrue(pane.diffModeButton().getTooltip().getText().startsWith("Show search results as a tree view"));
            assertEquals("Switch between horizontal and vertical Layouts", pane.besideButton().getTooltip().getText());
            assertEquals("Next Difference", pane.nextDifferenceButton().getTooltip().getText());
            assertEquals("Shows all files affected in found revisions", pane.showAll().getTooltip().getText());
            assertNotNull(pane.option("message").getTooltip());
            assertNotNull(pane.option("branch").getTooltip());
            pane.list().getSelectionModel().select(1);
            assertEquals(1, asked.size());
            pane.diffModeButton().fire();
        });
        await(() -> pane.diffNote() == null);

        JavaFxTestSupport.onFx(() -> {
            assertTrue(pane.isDiffMode());
            assertFalse(pane.besideButton().isDisabled());
            // A row for each commit, closed, and the one to ask for more; the one selected still is.
            assertEquals(List.of("3333333", "2222222", "Show more..."), pane.table().texts());
            assertEquals(new CommitRow(MIDDLE, false), pane.table().selected());
            assertEquals("Add the guide", GitHistoryTable.text(pane.table().selected(), "message"));
            assertTrue(GitHistoryTable.text(pane.table().selected(), "author"),
                    GitHistoryTable.text(pane.table().selected(), "author").startsWith("Ada Lovelace <"));
        });
        // Of a commit, the diff of its first file.
        assertEquals("diff 2222222 src/app/App.java", asked.get(1));

        JavaFxTestSupport.onFx(() -> {
            // Opened, its files are below it by their names; and it is opened in the summary too.
            pane.table().view().getRoot().getChildren().get(0).setExpanded(true);
            assertEquals(List.of("3333333", "  M App.java", "2222222", "Show more..."), pane.table().texts());
            pane.table().select(new FileRow(NEWEST, APP));
        });
        await(() -> asked.size() == 3 && pane.diffNote() == null);
        assertEquals("diff 3333333 src/app/App.java", asked.get(2));
        JavaFxTestSupport.onFx(() -> {
            // Put in place again for whatever reason, the diff shown is not read again.
            pane.filterText().setText("a");
            pane.filterText().setText("");
            pane.table().select(new FileRow(NEWEST, APP));
        });
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(3, asked.size());

        JavaFxTestSupport.onFx(() -> {
            pane.summaryModeButton().fire();
            assertFalse(pane.isDiffMode());
            assertEquals(List.of(new CommitRow(NEWEST, true), new FileRow(NEWEST, APP), new CommitRow(MIDDLE, false),
                    new MoreRow()), List.copyOf(pane.rows()));
            assertEquals(new FileRow(NEWEST, APP), pane.list().getSelectionModel().getSelectedItem());
            // The mode shown stays chosen when its button is chosen again.
            pane.summaryModeButton().fire();
            assertTrue(pane.summaryModeButton().isSelected());
        });
    }

    @Test
    public void aDiffThatCannotBeReadIsSaidAndOneNoLongerWantedIsGivenUp() throws Exception {
        diffFailure = "fatal: bad object";
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> pane.setDiffMode(true));
        await(() -> FAILED_DIFF.equals(pane.diffNote()));
        // With no commit selected before, the newest one is.
        assertEquals(new CommitRow(NEWEST, false), JavaFxTestSupport.onFx(() -> pane.table().selected()));

        // Selected again, it is asked for again; and still on its way when another is, given up.
        diffFailure = null;
        diffHeld = true;
        JavaFxTestSupport.onFx(() -> pane.table().select(new CommitRow(MIDDLE, false)));
        await(() -> asked.contains("diff 2222222 src/app/App.java"));
        assertEquals("Loading...", JavaFxTestSupport.onFx(pane::diffNote));
        JavaFxTestSupport.onFx(() -> pane.table().select(new CommitRow(NEWEST, false)));
        awaitOff(() -> givenUp.get() == 1);
        // The row that asks for more is of no commit; and a pane that is closed reads no diff.
        JavaFxTestSupport.onFx(() -> pane.table().select(new MoreRow()));
        awaitOff(() -> givenUp.get() == 2);
        assertEquals("Select a commit or a file to see what it changed", JavaFxTestSupport.onFx(pane::diffNote));
        diffHeld = false;
        int before = asked.size();
        JavaFxTestSupport.onFx(() -> {
            pane.dispose();
            pane.table().select(new CommitRow(MIDDLE, false));
        });
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(before, asked.size());
    }

    @Test
    public void theDiffIsLaidOutAsTheUserHasItAndThatIsKeptForTheNextHistory() throws Exception {
        java.util.prefs.Preferences preferences = java.util.prefs.Preferences.userRoot()
                .node("nbfx-test-history-" + System.nanoTime());
        List<GitHistoryPane> made = new ArrayList<>();
        try {
            GitHistoryPane pane = show(List.of("src"));
            made.add(pane);
            await(() -> pane.rows().size() == 3);
            JavaFxTestSupport.onFx(() -> {
                GitHistorySettings.attach(pane, preferences);
                // As it starts: the summary, the diff below the commits, the path of a file not shown.
                assertFalse(pane.isDiffMode() || pane.isBeside());
                assertEquals(List.of("revision", "time", "author", "message", "path"),
                        pane.table().columns().stream().map(GitHistoryTable.ColumnState::id).toList());
                assertEquals(List.of(true, true, true, true, false),
                        pane.table().columns().stream().map(GitHistoryTable.ColumnState::visible).toList());
                pane.diffModeButton().fire();
                pane.besideButton().fire();
                assertTrue(pane.isBeside());
                pane.table().view().getColumns().get(4).setVisible(true);
                pane.table().view().getColumns().get(2).setVisible(false);
            });
            await(() -> pane.diffNote() == null);
            assertTrue(preferences.getBoolean("history.diff", false));
            assertTrue(preferences.getBoolean("history.diff.beside", false));

            // The next one opened is as this one was left: with the room the commits were given
            // too. The first is closed before that is set: still laid out, it would write its own.
            JavaFxTestSupport.onFx(pane::dispose);
            JavaFxTestSupport.onFx(() -> { });
            preferences.putDouble("history.diff.share", 0.6);
            GitHistoryPane next = show(List.of("src"));
            made.add(next);
            await(() -> next.rows().size() == 3 || next.isDiffMode());
            JavaFxTestSupport.onFx(() -> {
                GitHistorySettings.attach(next, preferences);
                assertTrue(next.isDiffMode() && next.isBeside());
                assertTrue(next.diffModeButton().isSelected() && next.besideButton().isSelected());
                next.applyCss();
                next.layout();
                assertEquals(0.6, next.share(), 0.01);
                assertEquals(List.of(true, true, false, true, true),
                        next.table().columns().stream().map(GitHistoryTable.ColumnState::visible).toList());
            });

            // What a row is of is always said: that column is not hidden.
            JavaFxTestSupport.onFx(() -> next.table().view().getColumns().get(0).setVisible(false));
            JavaFxTestSupport.onFx(() -> { });
            assertTrue(JavaFxTestSupport.onFx(() -> next.table().view().getColumns().get(0).isVisible()));
        } finally {
            // Closed first: a pane that is still laid out would write to what is no longer there.
            JavaFxTestSupport.onFx(() -> made.forEach(GitHistoryPane::dispose));
            JavaFxTestSupport.onFx(() -> { });
            preferences.removeNode();
        }
    }

    @Test
    public void inANarrowViewTheLinksOfACommitTakeTheLinesTheyNeed() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        // More of them, and longer, than the view at its narrowest has room for in a line.
        List<String> texts = List.of("Checkout 3333333...", "Tag Commit...", "Cherry Pick...", "Export Commit...",
                "Revert Commit...", "Another thing to do with a commit...", "And one more of them, with a long name...",
                "The last of the things to do with it...");
        JavaFxTestSupport.onFx(() -> {
            pane.setCommitActions(commit -> texts.stream()
                    .map(text -> new GitHistoryPane.CommitAction(text, () -> { })).toList());
            pane.toggle(NEWEST);
        });
        await(() -> links(pane).size() == texts.size());
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            // With room for all of them, in one line.
            pane.resize(1600, 500);
            pane.layout();
            pane.applyCss();
            pane.layout();
            assertEquals(1, links(pane).stream().map(link -> Math.round(link.getLayoutY())).distinct().count());
            // In a view narrower than they are long, over more than one: each one whole, and in the list.
            pane.resize(600, 500);
            pane.layout();
            pane.applyCss();
            pane.layout();
            List<Hyperlink> links = links(pane);
            assertEquals(texts, links.stream().map(Hyperlink::getText).toList());
            assertTrue(links.stream().map(link -> Math.round(link.getLayoutY())).distinct().count() > 1);
            for (Hyperlink link : links) {
                javafx.geometry.Bounds in = pane.list().sceneToLocal(link.localToScene(link.getBoundsInLocal()));
                assertTrue(link.getText() + " " + in, in.getMinX() >= 0 && in.getMaxX() <= pane.list().getWidth());
                assertTrue(link.getText() + " " + link.getWidth(), link.getWidth() >= Math.floor(link.prefWidth(-1)));
            }
        });
    }

    @Test
    public void inANarrowViewTheButtonsOfTheBarStayWholeAndTheFilterGivesWay() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            // With room for all of it, the text of the filter is as wide as it asks to be.
            assertTrue(pane.filterText().getWidth() + "", pane.filterText().getWidth() > 200);
            // Far narrower than the bar asks for.
            pane.resize(520, 400);
            pane.layout();
            for (javafx.scene.layout.Region whole : List.of(pane.summaryModeButton(), pane.diffModeButton(),
                    pane.nextDifferenceButton(), pane.previousDifferenceButton(), pane.besideButton(), pane.showAll())) {
                assertTrue(whole + ": " + whole.getWidth() + " of " + whole.prefWidth(-1),
                        whole.getWidth() >= Math.floor(whole.prefWidth(-1)));
            }
            // What gives way: the text of the filter, down to what is still a field.
            assertTrue(pane.filterText().getWidth() + "", pane.filterText().getWidth() < 200
                    && pane.filterText().getWidth() >= 60);
            assertTrue(pane.filterField().getWidth() + "", pane.filterField().getWidth() <= 120);
        });
    }

    @Test
    public void aViewThatOpensOnTheDiffSelectsTheNewestCommitOnceItIsFound() throws Exception {
        held = true;
        GitHistoryPane pane = show(List.of("src"));
        await(() -> asked.size() == 1);
        // As a view restored: on the diff before its commits are there.
        JavaFxTestSupport.onFx(() -> {
            pane.setDiffMode(true);
            assertEquals(null, pane.table().selected());
        });
        held = false;
        await(() -> pane.diffNote() == null);

        assertEquals(new CommitRow(NEWEST, false), JavaFxTestSupport.onFx(() -> pane.table().selected()));
        assertEquals("diff 3333333 src/app/App.java", asked.get(1));

        // Searched again, the newest of what is found then.
        JavaFxTestSupport.onFx(pane::search);
        await(() -> asked.size() == 4 && pane.diffNote() == null);
        assertEquals(new CommitRow(NEWEST, false), JavaFxTestSupport.onFx(() -> pane.table().selected()));
    }

    @Test
    public void theCommitSelectedForTheDiffIsOneTheFilterLeaves() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);

        JavaFxTestSupport.onFx(() -> {
            // The newest commit is not among those shown.
            pane.filterText().setText("ada");
            pane.setDiffMode(true);
            assertEquals(List.of("2222222", "Show more..."), pane.table().texts());
            assertEquals(new CommitRow(MIDDLE, false), pane.table().selected());
        });
        await(() -> pane.diffNote() == null);
        assertEquals("diff 2222222 src/app/App.java", asked.get(1));

        // The one selected is filtered away: the first of those left takes its place.
        JavaFxTestSupport.onFx(() -> pane.filterText().setText("grace"));
        assertEquals(new CommitRow(NEWEST, false), JavaFxTestSupport.onFx(() -> pane.table().selected()));
    }

    @Test
    public void aDiffThatCouldNotBeReadIsAskedForAgainByChoosingItsRowAgain() throws Exception {
        diffFailure = "fatal: bad object";
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> pane.setDiffMode(true));
        await(() -> FAILED_DIFF.equals(pane.diffNote()));
        assertEquals(2, asked.size());

        // The rows put in place again - for the filter, for all the files of a commit, for a
        // commit opened - are not the user asking again: what failed stays said, and is not read.
        JavaFxTestSupport.onFx(() -> {
            pane.filterText().setText("a");
            pane.filterText().setText("");
            pane.showAll().setSelected(true);
            pane.showAll().setSelected(false);
            pane.table().view().getRoot().getChildren().get(1).setExpanded(true);
            assertEquals(FAILED_DIFF, pane.diffNote());
        });
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(asked.toString(), 2, asked.stream().filter(what -> what.startsWith("diff ")).count() + 1);
        int before = asked.size();
        // Nor a click below the rows, or on the table and not on a row.
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            click(pane.table().view(), MouseButton.PRIMARY, 1);
        });
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(before, asked.size());

        // Still failing: clicked, the row that is selected already asks again, and says so again.
        JavaFxTestSupport.onFx(() -> click(selectedRow(pane), MouseButton.PRIMARY, 1));
        await(() -> asked.size() == before + 1 && FAILED_DIFF.equals(pane.diffNote()));
        // The other buttons ask for nothing.
        JavaFxTestSupport.onFx(() -> click(selectedRow(pane), MouseButton.SECONDARY, 1));
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(before + 1, asked.size());

        diffFailure = null;
        JavaFxTestSupport.onFx(() -> Event.fireEvent(pane.table().view(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                KeyCode.ENTER, false, false, false, false)));
        await(() -> asked.size() == before + 2 && pane.diffNote() == null);
        assertEquals("diff 3333333 src/app/App.java", asked.get(before + 1));

        // Shown: chosen again, it is not read again.
        JavaFxTestSupport.onFx(() -> click(selectedRow(pane), MouseButton.PRIMARY, 1));
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(before + 2, asked.size());
    }

    /** The row of the table that is selected, as it is drawn. */
    private static Node selectedRow(GitHistoryPane pane) {
        pane.applyCss();
        pane.layout();
        int index = pane.table().view().getSelectionModel().getSelectedIndex();
        return pane.table().view().lookupAll(".tree-table-row-cell").stream()
                .map(row -> (javafx.scene.control.TreeTableRow<?>) row)
                .filter(row -> !row.isEmpty() && row.getIndex() == index).findFirst().orElseThrow();
    }

    @Test
    public void showMoreReadsTheDiffOfTheCommitItSelectsAndOfNoOtherFirst() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> pane.setDiffMode(true));
        // The diff of the newest commit, selected as the table is shown, is read to its end
        // first: still on its way, it would be given up for the row selected next.
        await(() -> pane.diffNote() == null);
        JavaFxTestSupport.onFx(() -> pane.table().select(new MoreRow()));
        JavaFxTestSupport.onFx(() -> { });
        // The row that asks for more is of no commit: no diff is read for it.
        long before = asked.stream().filter(what -> what.startsWith("diff ")).count();
        int givenUpBefore = givenUp.get();

        JavaFxTestSupport.onFx(pane::showMore);
        await(() -> pane.table().selected() instanceof CommitRow && pane.diffNote() == null);

        assertEquals(OLDEST, ((CommitRow) JavaFxTestSupport.onFx(() -> pane.table().selected())).commit());
        // One diff: that of the commit it brought, not that of the newest one before it.
        assertEquals(asked.toString(), List.of("diff 1111111 src/app/App.java"),
                asked.stream().filter(what -> what.startsWith("diff ")).skip(before).toList());
        assertEquals(givenUpBefore, givenUp.get());
    }

    @Test
    public void theKeyboardStaysWithTheCommitsWhenTheViewIsSwitched() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            pane.list().requestFocus();
            pane.setDiffMode(true);
            pane.applyCss();
            pane.layout();
        });
        JavaFxTestSupport.onFx(() -> {
            // With nothing asked for by hand: the table has it once it is laid out.
            assertEquals(pane.table().view(), pane.getScene().getFocusOwner());
            pane.setDiffMode(false);
            pane.applyCss();
            pane.layout();
            assertEquals(pane.list(), pane.getScene().getFocusOwner());

            // Elsewhere, it stays where it is.
            pane.filterText().requestFocus();
            pane.setDiffMode(true);
            pane.applyCss();
            pane.layout();
            assertEquals(pane.filterText(), pane.getScene().getFocusOwner());
        });
    }

    @Test
    public void theKeyboardMovedElsewhereAfterTheViewIsSwitchedIsLeftWhereItWasMoved() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            pane.list().requestFocus();
            pane.setDiffMode(true);
            // The table has it as the switch is made, laid out for it: it does not wait to, and
            // so takes it from nothing it is moved to after.
            assertEquals(pane.table().view(), pane.getScene().getFocusOwner());
            pane.filterText().requestFocus();
            pane.applyCss();
            pane.layout();
            assertEquals(pane.filterText(), pane.getScene().getFocusOwner());
        });
        // Nor a step later, with the window drawn again.
        JavaFxTestSupport.onFx(() -> assertEquals(pane.filterText(), pane.getScene().getFocusOwner()));

        JavaFxTestSupport.onFx(() -> {
            // And back to the summary, the same.
            pane.table().view().requestFocus();
            pane.setDiffMode(false);
            assertEquals(pane.list(), pane.getScene().getFocusOwner());
            pane.filterText().requestFocus();
            pane.applyCss();
            pane.layout();
            assertEquals(pane.filterText(), pane.getScene().getFocusOwner());
        });
    }

    @Test
    public void onTheButtonsOfTheTwoViewsLeftAndRightSwitchAndDownGoesToTheCommits() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            pane.summaryModeButton().requestFocus();
            // Right shows the diff, and the keyboard is on its button: Left shows the summary again.
            press(pane.summaryModeButton(), KeyCode.RIGHT);
            assertTrue(pane.isDiffMode());
            assertEquals(pane.diffModeButton(), pane.getScene().getFocusOwner());
            press(pane.diffModeButton(), KeyCode.LEFT);
            assertFalse(pane.isDiffMode());
            assertEquals(pane.summaryModeButton(), pane.getScene().getFocusOwner());

            // Up and Down do not: Up goes nowhere, and Down to the commits below.
            press(pane.summaryModeButton(), KeyCode.UP);
            assertFalse(pane.isDiffMode());
            assertEquals(pane.summaryModeButton(), pane.getScene().getFocusOwner());
            press(pane.summaryModeButton(), KeyCode.DOWN);
            assertFalse(pane.isDiffMode());
            assertEquals(pane.list(), pane.getScene().getFocusOwner());

            // The same from the button of the diff, to its table.
            pane.summaryModeButton().requestFocus();
            press(pane.summaryModeButton(), KeyCode.RIGHT);
            pane.applyCss();
            pane.layout();
            press(pane.diffModeButton(), KeyCode.UP);
            assertTrue(pane.isDiffMode());
            assertEquals(pane.diffModeButton(), pane.getScene().getFocusOwner());
            press(pane.diffModeButton(), KeyCode.DOWN);
            assertTrue(pane.isDiffMode());
            assertEquals(pane.table().view(), pane.getScene().getFocusOwner());
        });
    }

    private static void press(Node on, KeyCode code) {
        Event.fireEvent(on, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
        Event.fireEvent(on, new KeyEvent(KeyEvent.KEY_RELEASED, "", "", code, false, false, false, false));
    }

    @Test
    public void theRowsOfTheTableSayWhatTheyAreOfAndNothingOfARowBefore() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.setDiffMode(true);
            pane.table().view().getRoot().getChildren().get(0).setExpanded(true);
        });
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            // 3333333, its file, 2222222, and the row that asks for more.
            assertTrue(said(pane, 0), said(pane, 0).startsWith("3333333 Tidy up, Grace Hopper <"));
            assertTrue(said(pane, 0), said(pane, 0).endsWith(", expanded"));
            assertEquals("Modified: src/app/App.java, in commit 3333333 Tidy up", said(pane, 1));
            assertTrue(said(pane, 2), said(pane, 2).endsWith(", collapsed"));
            assertEquals("Show more...", said(pane, 3));
            // The file is gone: the rows below move up into cells that said something else.
            pane.table().view().getRoot().getChildren().get(0).setExpanded(false);
        });
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            assertTrue(said(pane, 1), said(pane, 1).startsWith("2222222 Add the guide"));
            assertEquals("Show more...", said(pane, 2));
            // And no cell without a row says anything.
            pane.table().view().lookupAll(".tree-table-cell").stream().map(cell -> (TreeTableCell<?, ?>) cell)
                    .filter(TreeTableCell::isEmpty).forEach(cell -> assertEquals(null, cell.getAccessibleText()));
        });
    }

    /** What the cell that says what the row at {@code index} is of tells who cannot see it. */
    private static String said(GitHistoryPane pane, int index) {
        return pane.table().view().lookupAll(".tree-table-cell").stream().map(cell -> (TreeTableCell<?, ?>) cell)
                .filter(cell -> !cell.isEmpty() && cell.getTableRow() != null && cell.getTableRow().getIndex() == index
                        && "revision".equals(cell.getTableColumn().getId()))
                .findFirst().orElseThrow().getAccessibleText();
    }

    @Test
    public void theSummaryLetsGoOfTheDiffAndTheKeyboardGoesToTheCommitsShown() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> pane.setDiffMode(true));
        await(() -> pane.diffNote() == null);

        JavaFxTestSupport.onFx(() -> {
            // Laid out, as it is once shown: the table is in the split by then.
            pane.applyCss();
            pane.layout();
            pane.focusRows();
            assertEquals(pane.table().view(), pane.getScene().getFocusOwner());
            pane.setDiffMode(false);
            // No diff, nor its editors, is kept for a view that does not show it.
            assertEquals("Select a commit or a file to see what it changed", pane.diffNote());
            pane.applyCss();
            pane.layout();
            pane.focusRows();
            assertEquals(pane.list(), pane.getScene().getFocusOwner());
        });
    }

    @Test
    public void theMenuOfTheTableIsOfTheCommitPointedAtNotOfTheOneSelected() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.setCommitActions(commit -> List.of(new GitHistoryPane.CommitAction("Checkout " + commit.shortId(),
                    () -> { })));
            pane.setDiffMode(true);
            pane.table().view().getRoot().getChildren().get(1).setExpanded(true);
            pane.table().select(new CommitRow(NEWEST, false));
        });
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            TreeTableView<Row> view = pane.table().view();
            // The newest commit is selected; the other one and its file are pointed at.
            assertEquals(List.of("Checkout 2222222"), tableMenuAt(view, tableRow(view, 1)));
            assertEquals(List.of("Checkout 2222222"), tableMenuAt(view, tableRow(view, 2)));
            // A cell of a row is that row.
            assertEquals(List.of("Checkout 3333333"), tableMenuAt(view, tableRow(view, 0).lookup(".tree-table-cell")));
            assertEquals(NEWEST, ((CommitRow) pane.table().selected()).commit());
            // The row that asks for more is of no commit; below the rows and on the header there is none.
            assertEquals(List.of(), tableMenuAt(view, tableRow(view, 3)));
            assertEquals(List.of(), tableMenuAt(view, view));
            assertEquals(List.of(), tableMenuAt(view, view.lookup(".column-header")));
            // With the keyboard, of the row selected.
            assertEquals(List.of("Checkout 3333333"), tableMenuAt(view, null));
        });
    }

    private static javafx.scene.control.TreeTableRow<?> tableRow(TreeTableView<Row> view, int index) {
        return view.lookupAll(".tree-table-row-cell").stream().map(row -> (javafx.scene.control.TreeTableRow<?>) row)
                .filter(row -> !row.isEmpty() && row.getIndex() == index).findFirst().orElseThrow();
    }

    /** The menu asked for with the mouse over {@code node}; with the keyboard for {@code null}. */
    private static List<String> tableMenuAt(TreeTableView<Row> view, Node node) {
        Event.fireEvent(view, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                0, 0, 0, 0, node == null, new PickResult(node == null ? view : node, 0, 0)));
        return view.getContextMenu().getItems().stream().map(MenuItem::getText).toList();
    }

    @Test
    public void theTextsOfASelectedRowOfTheTableAreThoseThatReadOnIt() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        themed(pane);
        Color strong = colourOf(pane, "-nbfx-text-strong");
        Color onAccent = colourOf(pane, "-nbfx-on-accent");
        Color modified = colourOf(pane, "-nbfx-accent-text");
        // Under the dark theme the accent as text is not the fill: a row drawn with the fill would show.
        assertNotEquals(colourOf(pane, "-nbfx-accent"), modified);
        JavaFxTestSupport.onFx(() -> {
            pane.setDiffMode(true);
            pane.table().view().getRoot().getChildren().get(0).setExpanded(true);
        });
        // The commit, its file, and the row that asks for more, with the table focused and not.
        for (boolean focused : List.of(false, true)) {
            for (int index : List.of(0, 1, 3)) {
                JavaFxTestSupport.onFx(() -> {
                    TreeTableView<Row> view = pane.table().view();
                    pane.applyCss();
                    pane.layout();
                    (focused ? view : pane.filterText()).requestFocus();
                    view.getSelectionModel().select(index);
                    pane.applyCss();
                    pane.layout();
                    assertEquals(focused, view.isFocused());
                    List<Labeled> texts = new ArrayList<>();
                    tableRow(view, index).lookupAll(".tree-table-cell").forEach(cell -> texts.add((Labeled) cell));
                    tableRow(view, index).lookupAll(".hyperlink").forEach(link -> texts.add((Labeled) link));
                    assertFalse(texts.isEmpty());
                    texts.forEach(text -> assertEquals(focused + " " + index + " " + text.getStyleClass(),
                            focused ? onAccent : strong, text.getTextFill()));
                    // And the chevron of the commit reads on the bar as its text does.
                    if (index == 0) {
                        Region arrow = (Region) tableRow(view, index).lookup(".tree-disclosure-node > .arrow");
                        assertNotNull(arrow);
                        assertEquals(focused + " chevron", focused ? onAccent : strong,
                                arrow.getBackground().getFills().get(0).getFill());
                    }
                });
            }
        }
        // A file that is not selected keeps the colour of its change.
        JavaFxTestSupport.onFx(() -> {
            pane.table().view().getSelectionModel().select(0);
            pane.applyCss();
            pane.layout();
            assertEquals(modified,
                    ((Labeled) tableRow(pane.table().view(), 1).lookup(".git-history-file-name")).getTextFill());
        });
    }

    @Test
    public void aDividerDraggedToAnEndIsNotKeptForTheNextHistory() throws Exception {
        java.util.prefs.Preferences preferences = java.util.prefs.Preferences.userRoot()
                .node("nbfx-test-history-" + System.nanoTime());
        GitHistoryPane pane = show(List.of("src"));
        try {
            await(() -> pane.rows().size() == 3);
            JavaFxTestSupport.onFx(() -> {
                GitHistorySettings.attach(pane, preferences);
                pane.setDiffMode(true);
                pane.applyCss();
                pane.layout();
                javafx.scene.control.SplitPane split = (javafx.scene.control.SplitPane) pane.getCenter();
                // As the user drags it: somewhere between, and then all the way.
                split.setDividerPositions(0.7);
                assertEquals(0.7, preferences.getDouble("history.diff.share", -1), 0.01);
                split.setDividerPositions(1.0);
                assertEquals(0.7, preferences.getDouble("history.diff.share", -1), 0.01);
                assertEquals(0.7, pane.shareToKeep(), 0.01);
                split.setDividerPositions(0.0);
                assertEquals(0.7, preferences.getDouble("history.diff.share", -1), 0.01);
                // Laid out again for another reason, it is put where it was last left between them.
                pane.setBeside(true);
                assertEquals(0.7, pane.share(), 0.01);
            });
        } finally {
            JavaFxTestSupport.onFx(pane::dispose);
            JavaFxTestSupport.onFx(() -> { });
            preferences.removeNode();
        }
    }

    @Test
    public void theKeyboardAskedForBeforeTheTableIsThereGoesToTheListWhenTheViewIsSwitchedBack() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.filterText().requestFocus();
            pane.setDiffMode(true);
            // Asked of the table, which is in no window yet; and back to the summary before it is.
            pane.focusRows();
            assertEquals(pane.filterText(), pane.getScene().getFocusOwner());
            pane.setDiffMode(false);
            // Not lost with the table that was to take it: the list has it.
            assertEquals(pane.list(), pane.getScene().getFocusOwner());
        });
    }

    @Test
    public void aDividerLeftAtAnEndIsNotWhatTheNextHistoryOpensWith() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.setDiffMode(true);
            pane.applyCss();
            pane.layout();
            pane.setShare(0.6);
            assertEquals(0.6, pane.share(), 0.01);
            // Neither end: the commits or the diff would not be seen. The usual third instead.
            for (double end : List.of(0.0, 1.0, -0.2, 1.5, Double.NaN)) {
                pane.setShare(end);
                assertEquals(end + "", 1.0 / 3, pane.share(), 0.02);
            }
        });
    }

    @Test
    public void aHistoryThatOpensOnTheDiffGivesTheKeyboardToItsTableOnceThatIsThere() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.filterText().requestFocus();
            // On the diff, and asked for the keyboard before it is laid out: the table is in no window yet.
            pane.setDiffMode(true);
            assertEquals(null, pane.table().view().getScene());
            pane.focusRows();
            pane.focusRows();
            assertEquals(pane.filterText(), pane.getScene().getFocusOwner());
            pane.applyCss();
            pane.layout();
            assertEquals(pane.table().view(), pane.getScene().getFocusOwner());
        });
    }

    @Test
    public void whatTheRepositoryIsInTheMiddleOfIsSaidAboveTheCommitsWithWhatCanBeDone() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        List<String> done = new CopyOnWriteArrayList<>();
        JavaFxTestSupport.onFx(() -> {
            assertEquals(null, pane.noticeText());
            assertTrue(pane.noticeLinks().isEmpty());

            pane.setNotice("A cherry-pick is not finished.", List.of(
                    new GitHistoryPane.CommitAction("Continue", () -> done.add("continue")),
                    new GitHistoryPane.CommitAction("Abort", () -> done.add("abort"))));
            assertEquals("A cherry-pick is not finished.", pane.noticeText());
            assertEquals(List.of("Continue", "Abort"), pane.noticeLinks().stream().map(Hyperlink::getText).toList());
            pane.noticeLinks().get(1).fire();
            assertEquals(List.of("abort"), done);
            // Above the commits in the table as in the list.
            pane.setDiffMode(true);
            pane.applyCss();
            pane.layout();
            assertEquals("A cherry-pick is not finished.", pane.noticeText());
            assertTrue(pane.noticeLinks().get(0).getScene() != null);
            pane.setDiffMode(false);
            pane.applyCss();
            pane.layout();
            assertTrue(pane.noticeLinks().get(0).getScene() != null);

            // Done with: nothing is said, and nothing takes its room.
            pane.setNotice(null, List.of());
            assertEquals(null, pane.noticeText());
            assertTrue(pane.noticeLinks().isEmpty());
        });
    }

    @Test
    public void aCommitThatMovedIntoTheNextPageIsListedOnce() throws Exception {
        // A commit made since the first page moved the last of it down: it comes again with the next.
        next = new GitHistory(List.of(MIDDLE, OLDEST), false);
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);

        JavaFxTestSupport.onFx(pane::showMore);
        await(() -> pane.rows().stream().noneMatch(MoreRow.class::isInstance));

        assertEquals(List.of(new CommitRow(NEWEST, false), new CommitRow(MIDDLE, false), new CommitRow(OLDEST, false)),
                JavaFxTestSupport.onFx(() -> List.copyOf(pane.rows())));
        // And in the table, where a commit keeps its row: each once.
        JavaFxTestSupport.onFx(() -> {
            pane.setDiffMode(true);
            assertEquals(List.of("3333333", "2222222", "1111111"), pane.table().texts());
        });
    }

    @Test
    public void aSearchEndedFromOutsideIsSaidAndNotLeftAsOnItsWay() throws Exception {
        interrupted = true;
        GitHistoryPane pane = show(List.of("src"));
        // Not "Searching..." for ever: said, as what failed.
        await(() -> "Reading the history was interrupted".equals(pane.placeholderText()));
        assertTrue(JavaFxTestSupport.onFx(() -> pane.rows().isEmpty()));

        // And searched again, it is found.
        interrupted = false;
        JavaFxTestSupport.onFx(pane::search);
        await(() -> pane.rows().size() == 3);

        // The commits past those shown, ended the same way: the row to ask again stays, and can.
        interrupted = true;
        JavaFxTestSupport.onFx(pane::showMore);
        await(() -> pane.problemText() != null);
        assertEquals("No more commits could be read: Reading the history was interrupted",
                JavaFxTestSupport.onFx(pane::problemText));
        interrupted = false;
        JavaFxTestSupport.onFx(pane::showMore);
        await(() -> pane.rows().size() == 3 && !(pane.rows().get(2) instanceof MoreRow));
    }

    @Test
    public void theOtherFilesOfACommitEndedFromOutsideAreSaidAndAskedForAgain() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);

        changesInterrupted = true;
        JavaFxTestSupport.onFx(() -> {
            pane.showAll().setSelected(true);
            pane.toggle(NEWEST);
        });
        // Not waited for for ever, with nothing said: said, as what failed.
        await(() -> pane.problemText() != null);
        JavaFxTestSupport.onFx(() -> {
            assertEquals("The other files of 3333333 could not be read: Reading the history was interrupted",
                    pane.problemText());
            // The files the search listed are shown meanwhile.
            assertEquals(List.of(new CommitRow(NEWEST, true), new FileRow(NEWEST, APP), new CommitRow(MIDDLE, false),
                    new MoreRow()), List.copyOf(pane.rows()));
        });

        // Not taken for read, nor for still on its way: closed and opened again, it is asked for again.
        changesInterrupted = false;
        JavaFxTestSupport.onFx(() -> {
            pane.toggle(NEWEST);
            pane.toggle(NEWEST);
        });
        await(() -> pane.rows().size() == 5);
        assertEquals(null, JavaFxTestSupport.onFx(pane::problemText));
        assertEquals(List.of("changes " + NEWEST.id(), "changes " + NEWEST.id()), asked.subList(1, 3));
    }

    @Test
    public void aDiffEndedFromOutsideIsSaidAndAskedForAgainByChoosingItsRowAgain() throws Exception {
        String ended = "The file could not be read: Reading the history was interrupted\n"
                + "Click its row, or press Enter on it, to try again.";
        diffInterrupted = true;
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> pane.setDiffMode(true));
        // Not "Loading..." for ever: said, as what failed.
        await(() -> ended.equals(pane.diffNote()));
        assertEquals(List.of("diff 3333333 src/app/App.java"), asked.subList(1, asked.size()));

        // As what failed, it is read again when its row is chosen again, and not before.
        diffInterrupted = false;
        JavaFxTestSupport.onFx(() -> pane.filterText().setText("a"));
        JavaFxTestSupport.onFx(() -> pane.filterText().setText(""));
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(ended, JavaFxTestSupport.onFx(pane::diffNote));
        assertEquals(2, asked.size());
        JavaFxTestSupport.onFx(() -> click(selectedRow(pane), MouseButton.PRIMARY, 1));
        await(() -> asked.size() == 3 && pane.diffNote() == null);
        assertEquals("diff 3333333 src/app/App.java", asked.get(2));
    }

    @Test
    public void aClickOnTheLinkOfTheTableThatAsksForMoreBringsTheNextCommits() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.setDiffMode(true);
            pane.applyCss();
            pane.layout();
            assertEquals(List.of("3333333", "2222222", "Show more..."), pane.table().texts());
            List<Hyperlink> links = pane.table().view().lookupAll(".hyperlink").stream().map(Hyperlink.class::cast)
                    .filter(link -> link.getScene() != null && link.isVisible()).toList();
            // One link, in the row that asks: no other row of the table has one.
            assertEquals(1, links.size());
            assertEquals("Show more...", links.get(0).getText());
            // As the mouse does it: pressed and let go on the link.
            pressAndLetGo(links.get(0));
        });
        await(() -> pane.table().texts().equals(List.of("3333333", "2222222", "1111111")));
        assertEquals(1, asked.stream().filter(what -> what.endsWith(" skip 2")).count());
        // The link was clicked, not its row, which the click did not select: the commit that was
        // selected still is, and it is its diff that is shown.
        assertEquals(new CommitRow(NEWEST, false), JavaFxTestSupport.onFx(() -> pane.table().selected()));
        assertFalse(asked.contains("diff 1111111 src/app/App.java"));
    }

    /** The primary button pressed and let go on {@code on}, in the middle of it. */
    private static void pressAndLetGo(Node on) {
        double x = on.getLayoutBounds().getCenterX();
        double y = on.getLayoutBounds().getCenterY();
        for (var type : List.of(MouseEvent.MOUSE_ENTERED, MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED)) {
            boolean down = type == MouseEvent.MOUSE_PRESSED;
            Event.fireEvent(on, new MouseEvent(type, x, y, 0, 0, MouseButton.PRIMARY, 1, false, false, false, false,
                    down, false, false, true, false, true, new PickResult(on, x, y)));
        }
    }

    @Test
    public void theDocumentOfAHistoryAskedForTheKeyboardGivesItToTheCommitsShown() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            GitHistoryDocument document = new GitHistoryDocument(
                    new GitHistoryView.Scope(java.nio.file.Path.of("repo").toAbsolutePath(), "src", "src"),
                    "src [ History ]", pane);
            // What the shell asks of a document whose tab is chosen.
            pane.filterText().requestFocus();
            document.requestFocus();
            assertEquals(pane.list(), pane.getScene().getFocusOwner());
            // On the diff, to the table: once that is in the window.
            pane.filterText().requestFocus();
            pane.setDiffMode(true);
            document.requestFocus();
            pane.applyCss();
            pane.layout();
            assertEquals(pane.table().view(), pane.getScene().getFocusOwner());
            // And closed, the document asks for nothing.
            pane.filterText().requestFocus();
            document.dispose();
            document.requestFocus();
            assertEquals(pane.filterText(), pane.getScene().getFocusOwner());
        });
    }

    @Test
    public void theLinkOfTheRowThatAsksForMoreIsNoStopOfItsOwnForTheKeyboard() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            // The row answers to Enter and Space: the link in it is not reached by Tab as well.
            Hyperlink inList = (Hyperlink) cell(pane, 2).lookup(".hyperlink");
            assertFalse(inList.isFocusTraversable());
            pane.setDiffMode(true);
            pane.applyCss();
            pane.layout();
            Hyperlink inTable = (Hyperlink) pane.table().view().lookupAll(".hyperlink").iterator().next();
            assertFalse(inTable.isFocusTraversable());
        });
    }

    @Test
    public void aMenuAskedForWithNothingPointedAtOffersNothingAndARowIsToldByTheEventItIsSent() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.setCommitActions(commit -> List.of(new GitHistoryPane.CommitAction("Checkout " + commit.shortId(),
                    () -> { })));
            pane.applyCss();
            pane.layout();
            // An event made by hand may say nothing of what is pointed at: no menu, and nothing thrown.
            Event.fireEvent(pane.list(), new ContextMenuEvent(
                    ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, 0, 0, false, null));
            assertTrue(pane.list().getContextMenu().getItems().isEmpty());
            pane.setDiffMode(true);
            pane.applyCss();
            pane.layout();
            Event.fireEvent(pane.table().view(), new ContextMenuEvent(
                    ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, 0, 0, false, null));
            assertTrue(pane.table().view().getContextMenu().getItems().isEmpty());
            pane.setDiffMode(false);
            pane.applyCss();
            pane.layout();

            // And as the list itself is asked: the event sent to a row, on its way up to the list,
            // not handed to what the list does with it. Whether the menu is then on screen is
            // not asked here: the toolkit of the tests shows no popups.
            javafx.scene.Node row = cell(pane, 1);
            javafx.geometry.Point2D at = row.localToScreen(5, 5);
            Event.fireEvent(row, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 5, 5,
                    at == null ? 0 : at.getX(), at == null ? 0 : at.getY(), false, new PickResult(row, 5, 5)));
            assertEquals(List.of("Checkout 2222222"),
                    pane.list().getContextMenu().getItems().stream().map(MenuItem::getText).toList());
            pane.list().getContextMenu().hide();
        });
    }

    @Test
    public void theMenuOfACommitIsShownOnScreenAndNoneWhereThereIsNothingToOffer() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        List<String> ran = new CopyOnWriteArrayList<>();
        JavaFxTestSupport.onFx(() -> {
            pane.setCommitActions(commit -> List.of(new GitHistoryPane.CommitAction("Checkout " + commit.shortId(),
                    () -> ran.add("checkout " + commit.shortId()))));
            pane.applyCss();
            pane.layout();
            // As the mouse asks for it: sent to the row pointed at, on its way up to the list.
            askForMenu(cell(pane, 1));
        });
        JavaFxTestSupport.onFx(() -> {
            ContextMenu menu = pane.list().getContextMenu();
            assertTrue(menu.isShowing());
            assertEquals(List.of("Checkout 2222222"), menu.getItems().stream().map(MenuItem::getText).toList());
            // In the window of the History, and what is chosen in it is done.
            assertEquals(pane.getScene().getWindow(), menu.getOwnerWindow());
            menu.getItems().get(0).fire();
            assertEquals(List.of("checkout 2222222"), ran);
            menu.hide();

            // On the row that asks for more there is nothing to offer: no empty menu is left open.
            askForMenu(cell(pane, 2));
        });
        JavaFxTestSupport.onFx(() -> {
            assertTrue(pane.list().getContextMenu().getItems().isEmpty());
            assertFalse(pane.list().getContextMenu().isShowing());

            // The table, the same.
            pane.setDiffMode(true);
            pane.applyCss();
            pane.layout();
            askForMenu(tableRow(pane.table().view(), 0));
        });
        JavaFxTestSupport.onFx(() -> {
            ContextMenu menu = pane.table().view().getContextMenu();
            assertTrue(menu.isShowing());
            assertEquals(List.of("Checkout 3333333"), menu.getItems().stream().map(MenuItem::getText).toList());
            menu.getItems().get(0).fire();
            assertEquals(List.of("checkout 2222222", "checkout 3333333"), ran);
            menu.hide();
            askForMenu(tableRow(pane.table().view(), 2));
        });
        JavaFxTestSupport.onFx(() -> {
            assertTrue(pane.table().view().getContextMenu().getItems().isEmpty());
            assertFalse(pane.table().view().getContextMenu().isShowing());
        });
    }

    /** The menu asked for with the mouse on {@code row}, where it is on screen. */
    private static void askForMenu(Node row) {
        javafx.geometry.Point2D at = row.localToScreen(5, 5);
        Event.fireEvent(row, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 5, 5,
                at == null ? 0 : at.getX(), at == null ? 0 : at.getY(), false, new PickResult(row, 5, 5)));
    }

    @Test
    public void theDiffOfTheRowSelectedIsDrawnBesideTheTableWithItsTwoSides() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> pane.setDiffMode(true));
        await(() -> pane.diffNote() == null);
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            javafx.scene.control.SplitPane split = (javafx.scene.control.SplitPane) pane.getCenter();
            assertEquals(2, split.getItems().size());
            // The table on one side, with the newest commit selected...
            assertTrue(within(pane.table().view(), split.getItems().get(0)));
            assertEquals(NEWEST, ((CommitRow) pane.table().selected()).commit());
            // ...and on the other its diff: the two sides of its first file, each under its heading.
            javafx.scene.Node panel = split.getItems().get(1);
            javafx.scene.Node drawn = panel.lookup(".diff-pane");
            assertTrue("no diff is drawn", drawn != null && drawn.getScene() != null);
            List<String> headings = drawn.lookupAll(".diff-heading").stream()
                    .flatMap(heading -> heading.lookupAll(".label").stream())
                    .map(label -> ((Labeled) label).getText()).filter(text -> text != null && !text.isBlank()).toList();
            assertTrue(headings.toString(), headings.contains("App.java"));
            assertTrue(headings.toString(), headings.contains("App.java (3333333)"));
        });
        // Another row, another diff in its place.
        JavaFxTestSupport.onFx(() -> pane.table().select(new CommitRow(MIDDLE, false)));
        await(() -> asked.contains("diff 2222222 src/app/App.java") && pane.diffNote() == null);
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            javafx.scene.Node drawn = ((javafx.scene.control.SplitPane) pane.getCenter()).getItems().get(1)
                    .lookup(".diff-pane");
            List<String> headings = drawn.lookupAll(".diff-heading").stream()
                    .flatMap(heading -> heading.lookupAll(".label").stream())
                    .map(label -> ((Labeled) label).getText()).filter(text -> text != null).toList();
            assertTrue(headings.toString(), headings.contains("App.java (2222222)"));
        });
    }

    private static boolean within(javafx.scene.Node node, javafx.scene.Node ancestor) {
        for (javafx.scene.Node at = node; at != null; at = at.getParent()) {
            if (at == ancestor) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void aRowSelectedByTheViewFarDownTheTableIsBroughtIntoView() throws Exception {
        List<Commit> many = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            many.add(commit(String.format("%07d", 9000000 - i) + "abc", "Ada Lovelace", "commit " + i, APP));
        }
        GitHistoryPane pane = show(List.of("src"), new GitHistory(many, false));
        await(() -> pane.rows().size() == 80);
        JavaFxTestSupport.onFx(() -> {
            pane.setDiffMode(true);
            pane.applyCss();
            pane.layout();
            assertFalse("the last commit is in view before it is selected", visibleInTable(pane, 79));
            // As Show more does with the first commit of a page, or a switch from the summary.
            pane.table().select(new CommitRow(many.get(79), false));
            pane.applyCss();
            pane.layout();
        });
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            assertTrue("the commit selected is not in view", visibleInTable(pane, 79));
            // One that is in view is left where it is: the table does not jump.
            int first = firstVisibleInTable(pane);
            pane.table().select(new CommitRow(many.get(78), false));
            pane.applyCss();
            pane.layout();
            assertEquals(first, firstVisibleInTable(pane));
        });
    }

    private static boolean visibleInTable(GitHistoryPane pane, int index) {
        javafx.scene.control.skin.VirtualFlow<?> flow =
                (javafx.scene.control.skin.VirtualFlow<?>) pane.table().view().lookup(".virtual-flow");
        return flow.getFirstVisibleCell() != null && flow.getFirstVisibleCell().getIndex() <= index
                && index <= flow.getLastVisibleCell().getIndex();
    }

    private static int firstVisibleInTable(GitHistoryPane pane) {
        return ((javafx.scene.control.skin.VirtualFlow<?>) pane.table().view().lookup(".virtual-flow"))
                .getFirstVisibleCell().getIndex();
    }

    @Test
    public void aViewThatIsClosedTakesNoKeyboardAndWaitsForNone() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.filterText().requestFocus();
            pane.dispose();
            pane.focusRows();
            assertEquals(pane.filterText(), pane.getScene().getFocusOwner());
        });
    }

    @Test
    public void theKeyboardOnWhatGoesWithTheDiffGoesToTheCommitsWhenTheSummaryIsShown() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> pane.setDiffMode(true));
        await(() -> pane.diffNote() == null);

        // On a button that is of the diff alone, and is of no use in the summary.
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            pane.besideButton().requestFocus();
            assertEquals(pane.besideButton(), pane.getScene().getFocusOwner());
            pane.setDiffMode(false);
            pane.applyCss();
            pane.layout();
            assertEquals(pane.list(), pane.getScene().getFocusOwner());
        });
        // And inside the diff itself, which is taken away.
        JavaFxTestSupport.onFx(() -> pane.setDiffMode(true));
        await(() -> pane.diffNote() == null);
        JavaFxTestSupport.onFx(() -> {
            pane.applyCss();
            pane.layout();
            javafx.scene.Node panel = ((javafx.scene.control.SplitPane) pane.getCenter()).getItems().get(1);
            javafx.scene.Node inside = panel.lookupAll("*").stream()
                    .filter(node -> node != panel && node.isFocusTraversable() && node.getScene() != null)
                    .findFirst().orElse(panel);
            inside.requestFocus();
            org.junit.Assume.assumeTrue("nothing in the diff takes the keyboard here",
                    pane.getScene().getFocusOwner() != null && within(pane.getScene().getFocusOwner(), panel));
            pane.setDiffMode(false);
            pane.applyCss();
            pane.layout();
            assertEquals(pane.list(), pane.getScene().getFocusOwner());
        });
    }

    @Test
    public void aViewThatIsClosedWritesNoLayout() throws Exception {
        java.util.prefs.Preferences preferences = java.util.prefs.Preferences.userRoot()
                .node("nbfx-test-history-" + System.nanoTime());
        GitHistoryPane pane = show(List.of("src"));
        try {
            await(() -> pane.rows().size() == 3);
            JavaFxTestSupport.onFx(() -> {
                GitHistorySettings.attach(pane, preferences);
                pane.diffModeButton().fire();
                pane.applyCss();
                pane.layout();
            });
            assertTrue(preferences.getBoolean("history.diff", false));
            assertFalse(preferences.getBoolean("history.diff.beside", false));
            double kept = preferences.getDouble("history.diff.share", -1);

            // Closed with its tab: what happens to it afterwards is not the user laying it out.
            JavaFxTestSupport.onFx(() -> {
                pane.dispose();
                pane.setBeside(true);
                ((javafx.scene.control.SplitPane) pane.getCenter()).setDividerPositions(0.8);
                pane.setDiffMode(false);
            });
            JavaFxTestSupport.onFx(() -> { });
            assertTrue(preferences.getBoolean("history.diff", false));
            assertFalse(preferences.getBoolean("history.diff.beside", false));
            assertEquals(kept, preferences.getDouble("history.diff.share", -1), 0.0001);
        } finally {
            JavaFxTestSupport.onFx(pane::dispose);
            JavaFxTestSupport.onFx(() -> { });
            preferences.removeNode();
        }
    }

    @Test
    public void theColumnsAreKeptAsALineAndReadBackFromIt() {
        List<GitHistoryTable.ColumnState> columns = List.of(new GitHistoryTable.ColumnState("revision", 120.5, true),
                new GitHistoryTable.ColumnState("path", 300, false));
        String line = GitHistorySettings.format(columns);

        assertEquals("revision=120.5:true,path=300.0:false", line);
        assertEquals(columns, GitHistorySettings.parse(line));
        // What cannot be read of a line is left aside, and the rest is read.
        assertEquals(List.of(new GitHistoryTable.ColumnState("time", 80, true)),
                GitHistorySettings.parse("nothing,=1:true,author=wide:true,time=80:true"));
        assertEquals(List.of(), GitHistorySettings.parse(""));
        assertEquals(List.of(), GitHistorySettings.parse(null));
    }

    @Test
    public void theFilterAndTheRowThatAsksForMoreWorkInTheTableAsInTheList() throws Exception {
        GitHistoryPane pane = show(List.of("src"));
        await(() -> pane.rows().size() == 3);
        JavaFxTestSupport.onFx(() -> {
            pane.setDiffMode(true);
            pane.filterText().setText("grace");
            assertEquals(List.of("3333333", "Show more..."), pane.table().texts());
            pane.filterField().setValue(Field.MESSAGE);
            // None left of those read so far: the row to ask for more stays, and says why it is alone.
            assertEquals(1, pane.table().texts().size());
            assertEquals("None of the 2 commits found so far has that text. Show more...", pane.moreText());
            assertEquals("Select a commit or a file to see what it changed", pane.diffNote());
            pane.filterText().setText("");
            pane.table().select(new MoreRow());
            pane.showMore();
        });
        await(() -> pane.table().texts().equals(List.of("3333333", "2222222", "1111111")));
        // The row that asked is gone: the first commit it brought is selected, and its diff shown.
        assertEquals(new CommitRow(OLDEST, false), JavaFxTestSupport.onFx(() -> pane.table().selected()));
        await(() -> asked.contains("diff 1111111 src/app/App.java"));
    }

    @Test
    public void aCommitIsToldByWhoMadeItAndAChangeByItsLetter() {
        assertTrue(GitHistoryPane.who(NEWEST), GitHistoryPane.who(NEWEST)
                .startsWith("Grace Hopper <grace.hopper@example.invalid>  "));
        assertEquals("A", GitHistoryPane.letter(VcsChangeKind.ADDED));
        assertEquals("M", GitHistoryPane.letter(VcsChangeKind.MODIFIED));
        assertEquals("D", GitHistoryPane.letter(VcsChangeKind.DELETED));
        assertEquals("R", GitHistoryPane.letter(VcsChangeKind.RENAMED));
        assertEquals("C", GitHistoryPane.letter(VcsChangeKind.COPIED));
        assertEquals("T", GitHistoryPane.letter(VcsChangeKind.TYPE_CHANGED));
    }

    /** Whether the pane shown is the history of one file, as its editor tab shows it. */
    private boolean ofFile;

    @Test
    public void theHistoryOfAFileIsItsCommitsOverTheDiffWithTheFileAsItIsNow() throws Exception {
        ofFile = true;
        GitHistoryPane pane = show(List.of("src/app/App.java"));
        await(() -> pane.diffNote() == null);

        JavaFxTestSupport.onFx(() -> {
            // The table over the diff, with nothing to choose it by and no other files to show.
            assertTrue(pane.isOfFile() && pane.isDiffMode());
            assertNull(pane.summaryModeButton().getScene());
            assertNull(pane.diffModeButton().getScene());
            assertNull(pane.showAll().getScene());
            assertNotNull(pane.compareBox().getScene());
            // Nor options to search with: its commits are all there is to find.
            assertNull(pane.options());
            // All of the file is put back from the bar, where the diff edits it: not here, where
            // the sides are texts of the test.
            assertNotNull(pane.revertAllButton().getScene());
            assertTrue(pane.revertAllButton().isDisabled());
            assertEquals("Revert All Blocks in This File", pane.revertAllButton().getTooltip().getText());
            // The diff below the commits, always: nothing to put it beside them with.
            assertNull(pane.besideButton().getScene());
            pane.setBeside(true);
            assertFalse(pane.isBeside());
            assertEquals("Refresh", pane.refreshButton().getTooltip().getText());
            assertEquals("Search Git History >", pane.searchHistoryLink().getText());
            pane.setOnSearchHistory(() -> asked.add("search history"));
            pane.searchHistoryLink().fire();
            // The commits alone: none has files under it to open.
            assertEquals(List.of("3333333", "2222222", "Show more..."), pane.table().texts());
            assertTrue(pane.table().view().getRoot().getChildren().stream().allMatch(item -> item.isLeaf()));
            // The newest, compared with the file as it is now.
            assertEquals(new CommitRow(NEWEST, false), pane.table().selected());
            assertEquals(GitHistoryPane.Compare.CURRENT, pane.compare());
            assertEquals("Diff to Current", pane.compareBox().getConverter().toString(pane.compare()));
            // It stays on the diff: there is no summary of one file.
            pane.setDiffMode(false);
            assertTrue(pane.isDiffMode());
        });
        assertTrue(asked.toString(), asked.contains("current 3333333 src/app/App.java src/app/App.java"));
        assertFalse(asked.toString(), asked.stream().anyMatch(what -> what.startsWith("diff ")));
        assertTrue(asked.contains("search history"));

        // Refreshed: the commits are searched for again, and the diff of the one selected read again.
        asked.clear();
        JavaFxTestSupport.onFx(() -> pane.refreshButton().fire());
        await(() -> asked.stream().anyMatch(what -> what.contains(" skip 0"))
                && asked.contains("current 3333333 src/app/App.java src/app/App.java") && pane.diffNote() == null);

        // Told that the file changed: read again, as it is by now.
        asked.clear();
        JavaFxTestSupport.onFx(pane::currentChanged);
        await(() -> asked.contains("current 3333333 src/app/App.java src/app/App.java") && pane.diffNote() == null);

        // With what the commit changed of it, when that is asked for; a change of the file says
        // nothing then.
        asked.clear();
        JavaFxTestSupport.onFx(() -> pane.compareBox().setValue(GitHistoryPane.Compare.PREVIOUS));
        await(() -> asked.contains("diff 3333333 src/app/App.java") && pane.diffNote() == null);
        asked.clear();
        JavaFxTestSupport.onFx(() -> {
            pane.currentChanged();
            pane.table().select(new CommitRow(MIDDLE, false));
        });
        await(() -> asked.contains("diff 2222222 src/app/App.java"));
        assertFalse(asked.toString(), asked.stream().anyMatch(what -> what.startsWith("current ")));
    }

    @Test
    public void theHistoryOfAFileKeepsWhatItComparesWithAndLeavesTheSummaryOfTheOthers() throws Exception {
        java.util.prefs.Preferences preferences = java.util.prefs.Preferences.userRoot()
                .node("nbfx-test-history-file-" + System.nanoTime());
        try {
            ofFile = true;
            GitHistoryPane pane = show(List.of("src/app/App.java"));
            await(() -> pane.diffNote() == null);
            JavaFxTestSupport.onFx(() -> {
                GitHistorySettings.attach(pane, preferences);
                assertTrue(pane.isDiffMode());
                pane.compareBox().setValue(GitHistoryPane.Compare.PREVIOUS);
            });
            assertEquals("PREVIOUS", preferences.get("history.file.compare", ""));
            // Not what a History in a tab of its own opens on.
            assertFalse(preferences.getBoolean("history.diff", false));

            GitHistoryPane next = show(List.of("src/app/App.java"));
            JavaFxTestSupport.onFx(() -> GitHistorySettings.attach(next, preferences));
            assertEquals(GitHistoryPane.Compare.PREVIOUS, JavaFxTestSupport.onFx(next::compare));
        } finally {
            preferences.removeNode();
        }
    }

    /** A pane over a history of three commits, found two at a time. */
    private GitHistoryPane show(List<String> paths) throws InterruptedException {
        return show(paths, new GitHistory(List.of(NEWEST, MIDDLE), true));
    }

    /** A pane whose search finds {@code first}, and {@code OLDEST} past it. */
    private GitHistoryPane show(List<String> paths, GitHistory first) throws InterruptedException {
        GitHistoryPane.Reader reader = new GitHistoryPane.Reader() {
            @Override
            public GitHistory read(Criteria criteria, int skip, BooleanSupplier cancelled) throws IOException {
                asked.add(criteria + " skip " + skip);
                if (interrupted) {
                    // As a reader ended from outside: not by the pane, which asked for nothing else.
                    throw new CancellationException();
                }
                while (held && !cancelled.getAsBoolean()) {
                    try {
                        Thread.sleep(5);
                    } catch (InterruptedException ex) {
                        throw new IllegalStateException(ex);
                    }
                }
                if (cancelled.getAsBoolean()) {
                    givenUp.incrementAndGet();
                    throw new CancellationException();
                }
                String failed = skip == 0 ? failure : moreFailure;
                if (failed != null) {
                    throw new IOException(failed.isEmpty() ? null : failed);
                }
                if (skip == 0) {
                    return first;
                }
                if (skip <= first.commits().size() || !next.more()) {
                    return next;
                }
                // Further down, a commit of its own for each page: a history lists each once.
                return new GitHistory(List.of(commit(String.format("0%06d", skip) + "fff", "Ada Lovelace",
                        "older " + skip, APP)), true);
            }

            @Override
            public List<Change> changes(String id, BooleanSupplier cancelled) throws IOException {
                asked.add("changes " + id);
                if (changesInterrupted) {
                    throw new CancellationException();
                }
                if (changesFailure != null) {
                    throw new IOException(changesFailure);
                }
                return List.of(README, APP);
            }

            @Override
            public DiffPair diff(Commit commit, Change change, BooleanSupplier cancelled) throws IOException {
                asked.add("diff " + commit.shortId() + " " + change.path());
                if (diffInterrupted) {
                    throw new CancellationException();
                }
                while (diffHeld && !cancelled.getAsBoolean()) {
                    try {
                        Thread.sleep(5);
                    } catch (InterruptedException ex) {
                        throw new IllegalStateException(ex);
                    }
                }
                if (cancelled.getAsBoolean()) {
                    givenUp.incrementAndGet();
                    throw new CancellationException();
                }
                if (diffFailure != null) {
                    throw new IOException(diffFailure);
                }
                String name = change.path().substring(change.path().lastIndexOf('/') + 1);
                return new DiffPair(DiffSource.of(name, name, "one\ntwo\n"),
                        DiffSource.of(name + " (" + commit.shortId() + ")", name, "one\n2\n"));
            }

            @Override
            public DiffPair diffToCurrent(Commit commit, Change change, String current, BooleanSupplier cancelled) {
                asked.add("current " + commit.shortId() + " " + change.path() + " " + current);
                return new DiffPair(DiffSource.of(commit.shortId(), "App.java", "one\ntwo\n"),
                        DiffSource.of("Current File", "App.java", "one\nnow\n"));
            }
        };
        return JavaFxTestSupport.onFx(() -> {
            GitHistoryPane pane = new GitHistoryPane(reader, paths, ofFile);
            Stage stage = new Stage();
            stage.setScene(new Scene(pane, 900, 600));
            stage.show();
            return pane;
        });
    }

    /** The links of the action rows that are drawn. */
    private static List<Hyperlink> links(GitHistoryPane pane) {
        return pane.list().lookupAll(".git-history-actions .hyperlink").stream().map(Hyperlink.class::cast).toList();
    }

    private static void await(BooleanSupplier reached) throws InterruptedException {
        long end = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < end) {
            if (JavaFxTestSupport.onFx(reached::getAsBoolean)) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("not reached");
    }

    /** Waits for what happens off the FX thread. */
    private static void awaitOff(BooleanSupplier reached) throws InterruptedException {
        long end = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < end) {
            if (reached.getAsBoolean()) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("not reached");
    }

    private static Commit commit(String id, String author, String message, Change... changes) {
        String email = author.toLowerCase().replace(' ', '.') + "@example.invalid";
        return new Commit(id, new ArrayList<>(), author, email, Instant.ofEpochSecond(1_770_000_000L), message,
                List.of(changes));
    }
}
