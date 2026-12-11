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

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import org.netbeans.api.nbfx.editor.ContentManager;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.editor.SavedDocument;
import org.netbeans.api.nbfx.project.OpenProject;
import org.netbeans.junit.MockServices;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Commit;
import org.netbeans.modules.nbfx.ide.vcs.GitHistoryView.Scope;
import org.netbeans.modules.nbfx.project.context.ProjectContext;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Verifies what Show History opens: the scope it makes of a file, a folder or a project, the
 * document of its tab, and what a later session opens it again from.
 */
public class GitHistoryViewTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path root;
    private File source;

    @Before
    public void createWorkingTree() throws Exception {
        // As the disk has it, which is how a scope names its working tree.
        root = temp.newFolder("repo").toPath().toRealPath();
        // Told from its .git entry, as the menus do: git is not run to find it. A history that
        // is opened asks git, which knows no repository here and says so in its pane.
        Files.createDirectories(root.resolve(".git"));
        MockServices.setServices(Content.class);
        Content.OPENED.clear();
        // A layout of its own: not that of whoever runs the tests, which a History opened
        // through the view would be laid out as, and would write to.
        preferences = java.util.prefs.Preferences.userRoot().node("nbfx-test-history-view-" + System.nanoTime());
        GitHistorySettings.keepIn(preferences);
        source = Files.createDirectories(root.resolve("ui/src")).resolve("App.java").toFile();
        Files.writeString(source.toPath(), "class App {}");
    }

    private java.util.prefs.Preferences preferences;

    @After
    public void hideWindows() throws Exception {
        // Closed, as their tabs would be: none is left for the next test to find open.
        JavaFxTestSupport.onFx(() -> List.copyOf(Content.OPENED).forEach(EditorDocument::dispose));
        JavaFxTestSupport.hideWindows();
        // Once they are closed, and write no more.
        JavaFxTestSupport.onFx(() -> { });
        GitHistorySettings.keepIn(null);
        if (preferences != null) {
            preferences.removeNode();
        }
    }

    @Test
    public void aHistoryOpenedThroughTheViewIsLaidOutFromTheLayoutItIsGiven() throws Exception {
        // Left on the diff, beside the commits: in the node of the test, not in that of the module.
        preferences.putBoolean("history.diff", true);
        preferences.putBoolean("history.diff.beside", true);
        Scope scope = GitHistoryView.scopeOf(source, null);

        GitHistoryDocument document = JavaFxTestSupport.onFx(() -> GitHistoryView.document(scope));
        try {
            JavaFxTestSupport.onFx(() -> {
                assertTrue(document.pane().isDiffMode());
                assertTrue(document.pane().isBeside());
                // And what the user changes of it is kept there.
                document.pane().summaryModeButton().fire();
            });
            assertFalse(preferences.getBoolean("history.diff", true));
        } finally {
            JavaFxTestSupport.onFx(document::dispose);
        }
    }

    /** The editor area: keeps what it was asked to open, in the order it was asked. */
    public static class Content implements ContentManager {

        static final List<EditorDocument> OPENED = new CopyOnWriteArrayList<>();

        @Override
        public void openDocument(EditorDocument document, Node graphic) {
            OPENED.add(document);
        }

        /** While set, an editor area that shows no document it is handed, as the default is. */
        static volatile boolean deaf;

        @Override
        public boolean opensDocuments() {
            return !deaf;
        }

        @Override
        public void openFile(FileObject file, Node graphic) {
        }

        @Override
        public void openFile(FileObject file, int start, int end) {
        }

        @Override
        public void closeAll() {
        }

        @Override
        public List<EditorDocument> getMainPaneDocuments() {
            return List.of();
        }

        @Override
        public ObservableValue<EditorDocument> mainPaneActiveDocument() {
            return new SimpleObjectProperty<>();
        }

        @Override
        public FileObject getActiveFile() {
            return null;
        }

        @Override
        public void selectFile(FileObject file) {
        }

        @Override
        public void focusActiveEditor() {
        }

        @Override
        public void closeFile(FileObject file) {
        }

        @Override
        public void closeDocument(EditorDocument document) {
        }

        @Override
        public EditorDocument cloneDocument(EditorDocument document) {
            return null;
        }

        @Override
        public EditorDocument documentForFile(FileObject file) {
            return null;
        }

        @Override
        public void deleteFile(FileObject file) {
        }

        @Override
        public void deleteFolder(FileObject folder) {
        }
    }

    @Test
    public void aHistoryAskedForTwiceInARowIsOpenedOnce() throws Exception {
        Scope scope = GitHistoryView.scopeOf(source, null);

        JavaFxTestSupport.onFx(() -> {
            // Before the editor area has shown the first: it is still the one opened.
            assertTrue(GitHistoryView.open(scope));
            assertTrue(GitHistoryView.open(new Scope(root, "ui/src/App.java", "called otherwise")));
        });

        assertEquals(2, Content.OPENED.size());
        assertSame(Content.OPENED.get(0), Content.OPENED.get(1));
        GitHistoryDocument document = (GitHistoryDocument) Content.OPENED.get(0);
        assertEquals("Show History - App.java", document.getTitle());
        assertSame(document, JavaFxTestSupport.onFx(() -> GitHistoryView.openFor(scope)));

        // Closed, it is forgotten: asked for again, another one is opened.
        JavaFxTestSupport.onFx(document::dispose);
        assertNull(JavaFxTestSupport.onFx(() -> GitHistoryView.openFor(scope)));
        JavaFxTestSupport.onFx(() -> GitHistoryView.open(scope));
        assertEquals(3, Content.OPENED.size());
        assertFalse(document == Content.OPENED.get(2));
    }

    @Test
    public void historiesCalledTheSameAreToldApartByWhereTheyAre() throws Exception {
        File other = Files.createDirectories(root.resolve("core/src")).resolve("App.java").toFile();
        Files.writeString(other.toPath(), "class App {}");

        JavaFxTestSupport.onFx(() -> {
            GitHistoryView.open(GitHistoryView.scopeOf(source, null));
            GitHistoryView.open(GitHistoryView.scopeOf(other, null));
            GitHistoryView.open(GitHistoryView.scopeOf(root.resolve("ui").toFile(), null));
            // One called as another that is right in the repository: by the repository.
            GitHistoryView.open(new Scope(root, "App.java", "App.java"));
        });

        // By the folder it is in, not by the whole way to it.
        assertEquals(List.of("Show History - App.java", "Show History - App.java [src]", "Show History - ui",
                "Show History - App.java [repo]"),
                Content.OPENED.stream().map(EditorDocument::getTitle).toList());
    }

    @Test
    public void withNoEditorAreaNoHistoryIsOpenedNorRead() throws Exception {
        MockServices.setServices();
        Scope scope = GitHistoryView.scopeOf(source, null);

        assertFalse(JavaFxTestSupport.onFx(() -> GitHistoryView.open(scope)));

        assertNull(JavaFxTestSupport.onFx(() -> GitHistoryView.openFor(scope)));
        assertTrue(Content.OPENED.isEmpty());
    }

    @Test
    public void aHistoryIsOfTheSameWorkingTreeHoweverItIsReached() throws Exception {
        Path link = temp.getRoot().toPath().resolve("link");
        try {
            Files.createSymbolicLink(link, root);
        } catch (IOException | UnsupportedOperationException ex) {
            org.junit.Assume.assumeNoException("no links to make here", ex);
        }

        Scope direct = GitHistoryView.scopeOf(source, null);
        Scope linked = GitHistoryView.scopeOf(link.resolve("ui/src/App.java").toFile(), null);

        assertEquals(direct, linked);
        JavaFxTestSupport.onFx(() -> {
            GitHistoryView.open(direct);
            GitHistoryView.open(linked);
        });
        assertSame(Content.OPENED.get(0), Content.OPENED.get(1));
    }

    @Test
    public void aHistoryOfAProjectOpenedThroughALinkIsClosedWithItAndOpenedAgainWithIt() throws Exception {
        Path link = temp.getRoot().toPath().resolve("link");
        try {
            Files.createSymbolicLink(link, root);
        } catch (IOException | UnsupportedOperationException ex) {
            org.junit.Assume.assumeNoException("no links to make here", ex);
        }
        MockServices.setServices(Content.class, OpenProjectsStub.class);
        OpenProjectsStub.reset();
        try {
            // The project knows its files by the link's path; the history, by where the disk has them.
            OpenProject project = JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(link.resolve("ui")));
            File asked = link.resolve("ui/src/App.java").toFile();
            Scope scope = GitHistoryView.scopeOf(asked, null);
            assertEquals(root, scope.root());
            JavaFxTestSupport.onFx(() -> GitHistoryView.open(scope, asked));
            assertEquals(1, Content.OPENED.size());
            EditorDocument document = Content.OPENED.get(0);
            SavedDocument saved;
            try {
                // Of the project as the project knows the file: what closes it with the project.
                assertEquals(project, ProjectContext.projectOf(document.getLookup().lookup(FileObject.class)));
                saved = document.getSavedState();
                assertEquals(new SavedDocument("git-history", "project\n" + scope.saved()), saved);
            } finally {
                JavaFxTestSupport.onFx(document::dispose);
                Content.OPENED.clear();
            }

            // Read back, it is of the file where the disk has it: the project opened through the
            // link still has that, and the history comes back with it.
            JavaFxTestSupport.onFx(() -> new GitHistoryView.Restorer().restore(saved.state()));
            assertEquals(1, Content.OPENED.size());
            assertEquals(scope, ((GitHistoryDocument) Content.OPENED.get(0)).scope());
            JavaFxTestSupport.onFx(() -> Content.OPENED.get(0).dispose());
            Content.OPENED.clear();

            // Not without it.
            JavaFxTestSupport.onFx(() -> {
                OpenProjectsStub.reset();
                new GitHistoryView.Restorer().restore(saved.state());
            });
            assertTrue(Content.OPENED.isEmpty());
        } finally {
            OpenProjectsStub.reset();
            MockServices.setServices(Content.class);
            Files.delete(link);
        }
    }

    @Test
    public void withItsTabActiveWhatAHistoryIsOfIsStillWhatIsSelected() throws Exception {
        Scope scope = GitHistoryView.scopeOf(root.resolve("ui").toFile(), "My UI");
        GitHistoryDocument document = JavaFxTestSupport.onFx(() -> GitHistoryView.document(scope));
        try {
            // The history itself, for what is done with the tab.
            assertSame(document, document.getLookup().lookup(EditorDocument.class));
            FileObject subject = FileUtil.toFileObject(root.resolve("ui").toFile());
            assertNotNull("the tests have the files of the disk", subject);
            // And the folder it is of: the project of that folder is the one selected.
            assertEquals(subject, document.getLookup().lookup(FileObject.class));
        } finally {
            JavaFxTestSupport.onFx(document::dispose);
        }
    }

    @Test
    public void onceItsFileIsDeletedAHistoryIsOfTheNearestFolderStillThere() throws Exception {
        Scope scope = GitHistoryView.scopeOf(source, null);
        JavaFxTestSupport.onFx(() -> GitHistoryView.open(scope, source));
        assertEquals(1, Content.OPENED.size());
        EditorDocument document = Content.OPENED.get(0);
        assertEquals(FileUtil.toFileObject(source), document.getLookup().lookup(FileObject.class));

        // The file gone: of its folder, which the project it was of still has.
        Files.delete(source.toPath());
        FileUtil.refreshFor(source.getParentFile());
        assertEquals(FileUtil.toFileObject(source.getParentFile()), document.getLookup().lookup(FileObject.class));

        // Its folders gone too: of the nearest one left, up to the root of the working tree.
        Files.delete(source.getParentFile().toPath());
        Files.delete(root.resolve("ui"));
        FileUtil.refreshFor(root.toFile());
        assertEquals(FileUtil.toFileObject(root.toFile()), document.getLookup().lookup(FileObject.class));
    }

    @Test
    public void theScopeIsTheWorkingTreeAndWhereTheFileIsInIt() {
        assertEquals(new Scope(root, "ui/src/App.java", "App.java"), GitHistoryView.scopeOf(source, null));
        // A project is called as the IDE calls it.
        Scope project = GitHistoryView.scopeOf(root.resolve("ui").toFile(), "My UI");
        assertEquals(new Scope(root, "ui", "My UI"), project);
        assertEquals(List.of("ui"), project.paths());

        // The working tree itself: the whole repository, no path to search.
        Scope whole = GitHistoryView.scopeOf(root.toFile(), null);
        assertEquals(new Scope(root, "", "repo"), whole);
        assertEquals(List.of(), whole.paths());
    }

    @Test
    public void aFileInNoWorkingTreeHasNoHistory() throws Exception {
        File plain = Files.createTempDirectory("nbfx-no-repository").toFile();
        try {
            org.junit.Assume.assumeFalse(GitMenus.inWorkingTree(plain));

            assertNull(GitHistoryView.scopeOf(plain, null));
            assertNull(GitHistoryView.scopeOf(null, "none"));
            // Opening nothing is nothing, not a failure.
            GitHistoryView.open(null);
        } finally {
            Files.delete(plain.toPath());
        }
    }

    @Test
    public void theSameFoldersInTwoRepositoriesAreToldApartByTheRepositoryAndTheWayToIt() throws Exception {
        Path a = root.resolveSibling("a").resolve("repo");
        Path b = root.resolveSibling("b").resolve("repo");

        JavaFxTestSupport.onFx(() -> {
            GitHistoryView.open(new Scope(root, "ui/src/App.java", "App.java"));
            GitHistoryView.open(new Scope(root, "core/src/App.java", "App.java"));
            // Same folder, another repository called otherwise; then two called the same.
            GitHistoryView.open(new Scope(a.resolveSibling("other"), "core/src/App.java", "App.java"));
            GitHistoryView.open(new Scope(a, "core/src/App.java", "App.java"));
            GitHistoryView.open(new Scope(b, "core/src/App.java", "App.java"));
            // And right in two repositories called the same.
            GitHistoryView.open(new Scope(a, "App.java", "App.java"));
            GitHistoryView.open(new Scope(b, "App.java", "App.java"));
        });

        List<String> titles = Content.OPENED.stream().map(EditorDocument::getTitle).toList();
        assertEquals(List.of("Show History - App.java", "Show History - App.java [src]",
                "Show History - App.java [other/core/src]", "Show History - App.java [repo/core/src]",
                "Show History - App.java [b/repo/core/src]", "Show History - App.java [repo]",
                "Show History - App.java [b/repo]"), titles);
        // Every one its own.
        assertEquals(titles.size(), titles.stream().distinct().count());
    }

    @Test
    public void noHistoryIsMadeForAnEditorAreaThatShowsNoDocument() throws Exception {
        Scope scope = GitHistoryView.scopeOf(source, null);
        Content.deaf = true;
        try {
            assertFalse(JavaFxTestSupport.onFx(() -> GitHistoryView.open(scope)));
            // None made, none read for, and none kept as the one that is open.
            assertEquals(0, Content.OPENED.size());
            assertNull(JavaFxTestSupport.onFx(() -> GitHistoryView.openFor(scope)));
        } finally {
            Content.deaf = false;
        }
        // One that does: opened as ever.
        assertTrue(JavaFxTestSupport.onFx(() -> GitHistoryView.open(scope)));
        assertEquals(1, Content.OPENED.size());
    }

    @Test
    public void aFileThatIsALinkHasTheHistoryOfTheLinkNotOfWhatItPointsAt() throws Exception {
        Path outside = temp.newFolder("outside").toPath().resolve("target.txt");
        Files.writeString(outside, "elsewhere");
        Path link = root.resolve("ui/link.txt");
        try {
            Files.createSymbolicLink(link, outside);
        } catch (IOException | UnsupportedOperationException ex) {
            org.junit.Assume.assumeNoException("no links to make here", ex);
        }

        // An entry of this repository, where it is: not in no working tree, as what it points at is.
        Scope scope = GitHistoryView.scopeOf(link.toFile(), null);
        assertEquals(GitHistoryView.scopeOf(source, null).root(), scope.root());
        assertEquals("ui/link.txt", scope.path());
        assertEquals("link.txt", scope.name());
        assertNull(GitHistoryView.scopeOf(outside.toFile(), null));

        // And pointing into the repository, still the link: not the file it points at.
        Path inner = root.resolve("ui/inner.txt");
        Files.createSymbolicLink(inner, source.toPath());
        assertEquals("ui/inner.txt", GitHistoryView.scopeOf(inner.toFile(), null).path());
    }

    @Test
    public void theHistoryOfAProjectHasTheActionsOfItsCommits() throws Exception {
        Scope scope = GitHistoryView.scopeOf(source, null);
        GitHistoryDocument document = JavaFxTestSupport.onFx(() -> GitHistoryView.document(scope));
        try {
            Commit commit = new Commit("1234567890abcdef", List.of(), "Ada", "ada@example.invalid",
                    java.time.Instant.ofEpochSecond(1_770_000_000L), "first", List.of());
            // As the view is put together: the links of a commit are those of the actions.
            assertEquals(List.of("Checkout 1234567...", "Tag Commit...", "Cherry Pick...", "Export Commit...",
                    "Revert Commit..."), JavaFxTestSupport.onFx(() -> document.pane().actionsOf(commit).stream()
                            .map(GitHistoryPane.CommitAction::text).toList()));
            // And nothing is said above the commits of a repository that is in the middle of nothing.
            JavaFxTestSupport.onFx(() -> { });
            assertNull(JavaFxTestSupport.onFx(() -> document.pane().noticeText()));
        } finally {
            JavaFxTestSupport.onFx(document::dispose);
        }
    }

    @Test
    public void aHistoryCalledAsTheTitleOfAnotherIsToldApartToo() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            GitHistoryView.open(new Scope(root, "ui/src/App.java", "App.java"));
            GitHistoryView.open(new Scope(root, "core/src/App.java", "App.java"));
            // A file whose own name is what the second one is told as, folder and all.
            GitHistoryView.open(new Scope(root, "docs/App.java [src]", "App.java [src]"));
        });

        List<String> titles = Content.OPENED.stream().map(EditorDocument::getTitle).toList();
        assertEquals(List.of("Show History - App.java", "Show History - App.java [src]",
                "Show History - App.java [src] [docs]"), titles);
        assertEquals(titles.size(), titles.stream().distinct().count());
    }

    @Test
    public void aHistoryWhoseWholeWayIsTheTitleOfAnotherIsToldApartByANumber() throws Exception {
        // The way to a file is spelt with the separator of the disk up to its repository and with
        // a slash from there: where the two differ, no two repositories spell the same way.
        org.junit.Assume.assumeTrue(java.io.File.separatorChar == '/');
        // Repositories one inside another, and one file in the innermost: its history can be
        // asked for as of each of them, and the whole way to it is the same for all.
        Path outer = root.resolveSibling("n").resolve("a");
        Path middle = outer.resolve("x");
        Path inner = middle.resolve("sub");
        Path innermost = inner.resolve("dir");
        Scope ofInnermost = new Scope(innermost, "f.txt", "f.txt");

        JavaFxTestSupport.onFx(() -> {
            GitHistoryView.open(ofInnermost);
            GitHistoryView.open(new Scope(middle, "sub/dir/f.txt", "f.txt"));
            GitHistoryView.open(new Scope(inner, "dir/f.txt", "f.txt"));
            // Two repositories elsewhere, called as the folders on the way to it are: told as
            // the outer one would be, by its name and then by the folder it is in.
            GitHistoryView.open(new Scope(root.resolveSibling("q").resolve("a"), "x/sub/dir/f.txt", "f.txt"));
            GitHistoryView.open(new Scope(root.resolveSibling("zz").resolve("n"), "a/x/sub/dir/f.txt", "f.txt"));
            // So that the outer one is left with the whole way.
            GitHistoryView.open(new Scope(outer, "x/sub/dir/f.txt", "f.txt"));
        });
        List<String> titles = Content.OPENED.stream().map(EditorDocument::getTitle).toList();
        assertEquals(List.of("Show History - f.txt", "Show History - f.txt [dir]", "Show History - f.txt [sub/dir]",
                "Show History - f.txt [a/x/sub/dir]", "Show History - f.txt [n/a/x/sub/dir]",
                "Show History - f.txt [" + innermost + "]"), titles);

        // The first one closed and asked for again: its folder, the folder that is in and the
        // whole way to it are the titles of three that are open. A number, at last.
        JavaFxTestSupport.onFx(() -> {
            Content.OPENED.get(0).dispose();
            GitHistoryView.open(ofInnermost);
        });
        List<String> after = Content.OPENED.stream().map(EditorDocument::getTitle).toList();
        String numbered = "Show History - f.txt [" + innermost + " (2)]";
        assertEquals(after.toString(), numbered, after.get(after.size() - 1));
        // Every one that is open its own.
        List<String> open = JavaFxTestSupport.onFx(() -> Content.OPENED.stream()
                .filter(document -> GitHistoryView.openFor(((GitHistoryDocument) document).scope()) == document)
                .map(EditorDocument::getTitle).toList());
        assertEquals(open.toString(), 6, open.size());
        assertEquals(open.size(), open.stream().distinct().count());
        assertTrue(open.contains(numbered));
    }

    @Test
    public void aFolderOnTheWayToWhatAHistoryIsOfOpensItsOwnHistoryOnce() throws Exception {
        Scope ofFile = new Scope(root, "ui/src/App.java", "App.java");
        JavaFxTestSupport.onFx(() -> GitHistoryView.open(ofFile));
        GitHistoryDocument first = (GitHistoryDocument) Content.OPENED.get(0);
        GitHistoryPathWay way = JavaFxTestSupport.onFx(() -> first.pane().pathWay());
        // The repository, called as its folder, and the folders down to the file.
        assertEquals(List.of("repo", "ui", "src"),
                JavaFxTestSupport.onFx(() -> way.links().stream().map(link -> link.getText()).toList()));

        JavaFxTestSupport.onFx(() -> way.links().get(1).fire());
        // In a tab of its own, with a way of its own; the one it was asked from is as it was.
        Scope ofFolder = new Scope(root, "ui", "ui");
        GitHistoryDocument folder = JavaFxTestSupport.onFx(() -> GitHistoryView.openFor(ofFolder));
        assertNotNull(folder);
        assertEquals("Show History - ui", folder.getTitle());
        assertEquals(ofFolder, folder.scope());
        assertEquals(ofFolder, Scope.ofSaved(ofFolder.saved()));
        assertSame(first, JavaFxTestSupport.onFx(() -> GitHistoryView.openFor(ofFile)));
        assertEquals("repo / ui", JavaFxTestSupport.onFx(() -> {
            folder.pane().applyCss();
            folder.pane().layout();
            return folder.pane().pathWay().shown();
        }));

        // Asked for again, from either: the same one, brought to the front.
        JavaFxTestSupport.onFx(() -> way.links().get(1).fire());
        assertSame(folder, Content.OPENED.get(Content.OPENED.size() - 1));
        assertEquals(2, Content.OPENED.stream().distinct().count());

        // The repository: its whole history, which has no way to show.
        JavaFxTestSupport.onFx(() -> folder.pane().pathWay().links().get(0).fire());
        GitHistoryDocument whole = JavaFxTestSupport.onFx(() -> GitHistoryView.openFor(new Scope(root, "", "repo")));
        assertNotNull(whole);
        assertEquals("Show History - repo", whole.getTitle());
        assertNull(JavaFxTestSupport.onFx(() -> whole.pane().pathWay()));
        assertEquals(3, Content.OPENED.stream().distinct().count());
    }

    @Test
    public void theFoldersBetweenAProjectAndItsSourcesAreTheOnesLeftOutOfAWay() {
        assertEquals(java.util.Set.of("app/src", "app/src/main", "app/src/main/java"),
                GitHistoryView.between("app", "app/src/main/java", "app/src/main/java/com/x/App.java"));
        // A project that is the repository, or that the repository is inside of.
        assertEquals(java.util.Set.of("src", "src/main", "src/main/java"),
                GitHistoryView.between("", "src/main/java", "src/main/java/com/App.java"));
        assertEquals(java.util.Set.of("src"), GitHistoryView.between(null, "src", "src/App.java"));
        // The sources themselves, or a folder over them, are said whole: what a history is of
        // is not left out of its way. Nor anything for what is in no sources.
        assertEquals(java.util.Set.of(), GitHistoryView.between("app", "app/src/main/java", "app/src/main/java"));
        assertEquals(java.util.Set.of(), GitHistoryView.between("app", "app/src/main/java", "app/src/main"));
        assertEquals(java.util.Set.of(), GitHistoryView.between("app", "app/src/main/java", "app/docs/a.md"));
        assertEquals(java.util.Set.of(), GitHistoryView.between("app", null, "app/docs/a.md"));
        // Sources that are the folder of the project have nothing between the two.
        assertEquals(java.util.Set.of(), GitHistoryView.between("app", "app", "app/App.java"));
        assertEquals(java.util.Set.of(), GitHistoryView.between("", "", "App.java"));
        // Nor sources that are not in the project they are said of.
        assertEquals(java.util.Set.of(), GitHistoryView.between("app", "lib/src", "lib/src/A.java"));
    }

    @Test
    public void aScopeIsReadBackFromWhatItWasSavedAs() {
        Scope scope = new Scope(root, "ui/src/App.java", "App.java");

        assertEquals(scope, Scope.ofSaved(scope.saved()));
        Scope whole = new Scope(root, "", "repo");
        assertEquals(whole, Scope.ofSaved(whole.saved()));
        assertNull(Scope.ofSaved(null));
        assertNull(Scope.ofSaved(""));
        assertNull(Scope.ofSaved("only a root"));
        assertNull(Scope.ofSaved("\nui\nname"));
        assertNull(Scope.ofSaved(root + "\nui\n"));
        assertNull(Scope.ofSaved(root + "\nui\nname\nand more"));
        // Nor one a layout that was damaged may hold: a root that is no whole way to a folder,
        // a path that leaves it or is not as one is written.
        assertNull(Scope.ofSaved("repo\nui\nname"));
        assertNull(Scope.ofSaved(root + "/../elsewhere\nui\nname"));
        for (String path : List.of("../other", "ui/../../other", "/etc", "ui//src", "ui/", "./ui", "ui/.", "ui/..",
                "ui/\u0000/src")) {
            assertNull(path, Scope.ofSaved(root + "\n" + path + "\nname"));
        }
        if (java.io.File.separatorChar == '\\') {
            // As Windows writes a way out, a drive and a share.
            for (String path : List.of("..\\..\\outside", "C:relative", "C:\\outside", "\\\\server\\share\\file")) {
                assertNull(path, Scope.ofSaved(root + "\n" + path.replace("\\", "\\\\") + "\nname"));
            }
        }

        // Whatever it is called: nothing but spaces, and a folder with a space in its name.
        Scope plain = new Scope(root.resolve("two words"), "a b/c", "  ");
        assertEquals(3, plain.saved().lines().count());
        assertEquals(plain, Scope.ofSaved(plain.saved()));
        // And whatever a folder or a file is called where a name may hold it: a line end, a
        // backslash. On Windows neither is a letter of a name - a backslash parts names, and a
        // path with a line end is none at all, not even to make one for the test.
        if (java.io.File.separatorChar == '/') {
            Scope spaced = new Scope(root.resolve("two\nlines"), "a/b\nc", "  ");
            assertEquals(3, spaced.saved().lines().count());
            assertEquals(spaced, Scope.ofSaved(spaced.saved()));
            Scope odd = new Scope(root.resolve("two\nlines"), "a\\n/b\nc", "  ");
            assertEquals(3, odd.saved().lines().count());
            assertEquals(odd, Scope.ofSaved(odd.saved()));
        }

        // The same history, whatever it is called; another one, elsewhere.
        assertTrue(scope.sameAs(new Scope(root, "ui/src/App.java", "other name")));
        assertFalse(scope.sameAs(whole));
    }

    @Test
    public void theDocumentIsATabWithNoFileAndNothingToSave() throws Exception {
        Scope scope = GitHistoryView.scopeOf(root.resolve("ui").toFile(), "My UI");

        GitHistoryDocument document = JavaFxTestSupport.onFx(() -> GitHistoryView.document(scope));

        assertEquals("Show History - My UI", document.getTitle());
        assertNull(document.getFileObject());
        assertSame(document.pane(), document.getNode());
        assertFalse(document.isModified());
        assertFalse(document.editableProperty().get());
        assertFalse(document.canUndoProperty().get());
        assertNull(document.caretInfoProperty().getValue());
        assertEquals(scope, document.scope());
        // The pane searches the path of the scope.
        assertEquals(List.of("ui"), JavaFxTestSupport.onFx(() -> document.pane().criteria().paths()));
        // Opened again with the session, from its scope.
        assertEquals(new SavedDocument("git-history", scope.saved()), document.getSavedState());
        assertEquals("git-history", new GitHistoryView.Restorer().id());
    }

    @Test
    public void aTabThatIsClosedGivesUpWhatItsHistoryReads() throws Exception {
        AtomicInteger asked = new AtomicInteger();
        AtomicInteger givenUp = new AtomicInteger();
        GitHistoryPane.Reader reader = new GitHistoryPane.Reader() {
            @Override
            public GitHistory read(GitHistory.Criteria criteria, int skip, BooleanSupplier cancelled) {
                asked.incrementAndGet();
                // As a search that takes long: until it is no longer wanted.
                for (int i = 0; i < 2000 && !cancelled.getAsBoolean(); i++) {
                    try {
                        Thread.sleep(5);
                    } catch (InterruptedException ex) {
                        throw new IllegalStateException(ex);
                    }
                }
                givenUp.incrementAndGet();
                throw new CancellationException();
            }

            @Override
            public List<GitHistory.Change> changes(String id, BooleanSupplier cancelled) {
                asked.incrementAndGet();
                return List.of();
            }

            @Override
            public org.netbeans.modules.nbfx.ide.diff.DiffPair diff(GitHistory.Commit commit, GitHistory.Change change,
                    BooleanSupplier cancelled) {
                throw new IllegalStateException("no diff is asked for here");
            }
        };
        GitHistoryDocument document = JavaFxTestSupport.onFx(() -> new GitHistoryDocument(
                new Scope(root, "", "repo"), "repo [ History ]", new GitHistoryPane(reader, List.of("src"))));
        for (int i = 0; i < 400 && asked.get() == 0; i++) {
            Thread.sleep(10);
        }
        assertEquals(1, asked.get());

        JavaFxTestSupport.onFx(document::dispose);
        for (int i = 0; i < 400 && givenUp.get() == 0; i++) {
            Thread.sleep(10);
        }
        assertEquals(1, givenUp.get());
        // And nothing more is read for it, whatever is still asked of it.
        JavaFxTestSupport.onFx(() -> document.pane().search());
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(1, asked.get());
    }

    @Test
    public void aHistoryIsOpenedAgainWithTheSessionWhileItIsStillOfAWorkingTree() throws Exception {
        Scope scope = new Scope(root, "ui", "My UI");

        JavaFxTestSupport.onFx(() -> {
            new GitHistoryView.Restorer().restore(scope.saved());
            // Asked for meanwhile, before its tab is there: the one the session opened.
            GitHistoryView.open(scope);
        });

        assertEquals(2, Content.OPENED.size());
        assertSame(Content.OPENED.get(0), Content.OPENED.get(1));
        GitHistoryDocument restored = (GitHistoryDocument) Content.OPENED.get(0);
        assertEquals(scope, restored.scope());
        assertEquals("Show History - My UI", restored.getTitle());
        // What it is saved as is what it was opened from: the session finds its tab by it.
        assertEquals(new SavedDocument("git-history", scope.saved()), restored.getSavedState());
    }

    @Test
    public void restoringWhatIsNoWorkingTreeAnyMoreDoesNothing() throws Exception {
        Scope scope = new Scope(root, "ui", "My UI");
        Files.delete(root.resolve(".git"));
        org.junit.Assume.assumeFalse("the temporary folder is in a repository", GitMenus.inWorkingTree(root.toFile()));

        // Neither does a state that cannot be read.
        JavaFxTestSupport.onFx(() -> {
            new GitHistoryView.Restorer().restore(scope.saved());
            new GitHistoryView.Restorer().restore("not a scope");
        });

        assertTrue(Content.OPENED.toString(), Content.OPENED.isEmpty());
        assertNull(JavaFxTestSupport.onFx(() -> GitHistoryView.openFor(scope)));
    }

    @Test
    public void aHistoryOfAProjectIsSavedAsSuchAndOpenedAgainOnlyWhileAProjectOfItIsOpen() throws Exception {
        MockServices.setServices(Content.class, OpenProjectsStub.class);
        OpenProjectsStub.reset();
        try {
            Path ui = root.resolve("ui");
            Scope ofProject = new Scope(root, "ui/src/App.java", "App.java");
            Scope ofNone = new Scope(root, "", "repo");
            JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(ui));

            // Of a project while an open one has what it is of: said so in what it is saved as.
            GitHistoryDocument document = JavaFxTestSupport.onFx(() -> GitHistoryView.document(ofProject));
            GitHistoryDocument whole = JavaFxTestSupport.onFx(() -> GitHistoryView.document(ofNone));
            try {
                assertEquals(new SavedDocument("git-history", "project\n" + ofProject.saved()), document.getSavedState());
                assertEquals(new SavedDocument("git-history", ofNone.saved()), whole.getSavedState());
            } finally {
                JavaFxTestSupport.onFx(() -> {
                    document.dispose();
                    whole.dispose();
                });
            }

            // With its project open: opened again, and saved as it was, for the session to find its tab.
            String saved = "project\n" + ofProject.saved();
            JavaFxTestSupport.onFx(() -> new GitHistoryView.Restorer().restore(saved));
            assertEquals(1, Content.OPENED.size());
            assertEquals(new SavedDocument("git-history", saved), Content.OPENED.get(0).getSavedState());
            JavaFxTestSupport.onFx(() -> Content.OPENED.get(0).dispose());
            Content.OPENED.clear();

            // Its project not open again - another of the repository is - it is not; one of no project is.
            Path core = Files.createDirectories(root.resolve("core"));
            JavaFxTestSupport.onFx(() -> {
                OpenProjectsStub.reset();
                OpenProjectsStub.open(core);
                new GitHistoryView.Restorer().restore(saved);
                new GitHistoryView.Restorer().restore(ofNone.saved());
            });
            assertEquals(1, Content.OPENED.size());
            assertEquals(ofNone, ((GitHistoryDocument) Content.OPENED.get(0)).scope());
            assertNull(JavaFxTestSupport.onFx(() -> GitHistoryView.openFor(ofProject)));
        } finally {
            OpenProjectsStub.reset();
            MockServices.setServices(Content.class);
        }
    }
}
