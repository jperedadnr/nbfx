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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.stage.Window;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.api.nbfx.editor.EditorContext;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.junit.MockServices;
import org.netbeans.modules.nbfx.platform.editor.EditorServiceImpl;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.filesystems.FileUtil;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * An action of git that changes the files, with one of them open in an editor of the editor
 * module and changed there: it is saved first when the user says so, and nothing is done otherwise.
 */
public class GitUnsavedTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private final List<String> failures = new CopyOnWriteArrayList<>();
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private Path root;
    private EditorDocument editor;
    private CountDownLatch done;
    private GitBrowserActions actions;

    /** The documents that are open. */
    public static final class Context implements EditorContext {

        static final ObservableList<EditorDocument> OPEN = FXCollections.observableArrayList();
        private final ReadOnlyObjectWrapper<EditorDocument> active = new ReadOnlyObjectWrapper<>();

        @Override
        public ObservableList<EditorDocument> getDocuments() {
            return OPEN;
        }

        @Override
        public ReadOnlyObjectProperty<EditorDocument> activeDocumentProperty() {
            return active.getReadOnlyProperty();
        }

        @Override
        public EditorDocument getActiveDocument() {
            return active.get();
        }

        @Override
        public void setActiveDocument(EditorDocument document) {
            active.set(document);
        }

        @Override
        public void register(EditorDocument document) {
            OPEN.add(document);
        }

        @Override
        public void unregister(EditorDocument document) {
            OPEN.remove(document);
        }
    }

    @Before
    public void aFileTypedIn() throws Exception {
        Assume.assumeTrue("git is not installed", GitRefsTest.gitAvailable());
        MockServices.setServices(Context.class);
        root = temp.newFolder("repository").toPath().toRealPath();
        GitRefsTest.git(root, "init", "--quiet", "--initial-branch=main");
        GitRefsTest.git(root, "config", "user.name", "nbfx test");
        GitRefsTest.git(root, "config", "user.email", "test@example.invalid");
        GitRefsTest.git(root, "config", "commit.gpgsign", "false");
        GitRefsTest.git(root, "config", "core.autocrlf", "false");
        write("a.txt", "first\n");
        write("b.txt", "first\n");
        GitRefsTest.git(root, "add", "-A");
        GitRefsTest.git(root, "commit", "--quiet", "-m", "initial");
        write("a.txt", "second\n");
        write("b.txt", "second\n");
        editor = JavaFxTestSupport.onFx(() -> {
            EditorDocument made = new EditorServiceImpl().createDocument(
                    FileUtil.toFileObject(root.resolve("a.txt").toFile()));
            Context.OPEN.setAll(made);
            assertTrue(made.replaceRange(0, 0, "typed "));
            assertTrue(made.isModified());
            return made;
        });
        done = new CountDownLatch(1);
        actions = new GitBrowserActions(done::countDown, (title, said) -> failures.add(title + ": " + said));
    }

    @After
    public void closed() throws Exception {
        if (editor != null) {
            JavaFxTestSupport.onFx(() -> editor.dispose());
        }
        JavaFxTestSupport.onFx(Context.OPEN::clear);
        JavaFxTestSupport.hideWindows();
        MockServices.setServices();
    }

    @Test
    public void whatIsTypedIsSavedBeforeTheFilesChangeAndTheEditorTakesWhatGitWrote() throws Exception {
        GitRepositoryInfo repository = GitRefs.read(root);
        List<String> before = new CopyOnWriteArrayList<>();
        JavaFxTestSupport.onFx(() -> {
            answer("Save");
            actions.run("Git.branch.merge.title", repository, true, () -> {
                // As a checkout would write it.
                before.add(read("a.txt"));
                try {
                    // As long as git takes to start: a file written twice in one millisecond is
                    // not told as changed.
                    Thread.sleep(20);
                } catch (InterruptedException ex) {
                    throw new IllegalStateException(ex);
                }
                write("a.txt", "written by git\n");
                return new GitClient.Result(0, "");
            });
        });
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals(List.of("Not saved: a.txt. Save before git changes the files?"), asked);
        assertEquals("git has what was typed", List.of("typed second\n"), before);
        until(() -> "written by git\n".equals(text()));
        JavaFxTestSupport.onFx(() -> {
            assertTrue("not locked", editor.editableProperty().get());
            assertFalse(editor.isModified());
        });
        assertEquals(List.of(), failures);
    }

    @Test
    public void nothingIsDoneWhenItIsNotToBeSaved() throws Exception {
        GitRepositoryInfo repository = GitRefs.read(root);
        List<String> ran = new CopyOnWriteArrayList<>();
        JavaFxTestSupport.onFx(() -> {
            answer(ButtonType.CANCEL.getText());
            actions.run("Git.branch.merge.title", repository, true, () -> {
                ran.add("ran");
                return new GitClient.Result(0, "");
            });
        });
        assertEquals(1, asked.size());
        assertFalse(done.await(300, TimeUnit.MILLISECONDS));
        assertEquals(List.of(), ran);
        assertEquals("second\n", read("a.txt"));
        JavaFxTestSupport.onFx(() -> assertTrue(editor.isModified()));
    }

    @Test
    public void anotherFileAndAnActionThatChangesNoneAreNotAskedAbout() throws Exception {
        GitRepositoryInfo repository = GitRefs.read(root);
        // What is in an editor is told by where it is.
        assertEquals(java.util.Map.of(), GitUnsaved.among(root, List.of(root.resolve("b.txt"))));
        assertEquals(1, GitUnsaved.among(root, List.of(root.resolve("a.txt"))).size());
        // Also where a link leads to the repository.
        try {
            Path link = Files.createSymbolicLink(temp.getRoot().toPath().resolve("link"), root);
            assertEquals(1, GitUnsaved.among(link, List.of(link)).size());
        } catch (java.nio.file.FileSystemException | UnsupportedOperationException ex) {
            // No links to make here: the rest is told all the same.
        }
        JavaFxTestSupport.onFx(() -> actions.ignore(repository, List.of(root.resolve("new.txt"))));
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals("/new.txt", read(".gitignore").strip());
        JavaFxTestSupport.onFx(() -> {
            actions.run("Git.add", repository, false, () -> new GitClient.Result(0, ""));
            assertTrue("as it was", editor.isModified());
        });
        assertEquals(List.of(), asked);
    }

    @Test
    public void whatCannotBeSavedIsSaidAndNothingIsDone() throws Exception {
        GitRepositoryInfo repository = GitRefs.read(root);
        // In no tab that is known: there is nothing to save it with.
        JavaFxTestSupport.onFx(Context.OPEN::clear);
        List<String> ran = new CopyOnWriteArrayList<>();
        JavaFxTestSupport.onFx(() -> {
            answer("Save");
            actions.run("Git.branch.merge.title", repository, true, () -> {
                ran.add("ran");
                return new GitClient.Result(0, "");
            });
        });
        assertEquals(List.of("Merge Revision: a.txt could not be saved: nothing was done."), failures);
        assertFalse(done.await(300, TimeUnit.MILLISECONDS));
        assertEquals(List.of(), ran);
    }

    @Test
    public void theActionsOfTheHistoryAskTooAndLeaveTheRepositoryFreeWhenNotAgreedTo() throws Exception {
        CountDownLatch changed = new CountDownLatch(1);
        GitCommitActions history = new GitCommitActions(root, changed::countDown, () -> { },
                (title, said) -> failures.add(title + ": " + said));
        JavaFxTestSupport.onFx(() -> {
            answer(ButtonType.CANCEL.getText());
            assertFalse(history.run("Git.commit.revert.title", true, () -> new GitClient.Result(0, "")));
            answer("Save");
            assertTrue("free again", history.run("Git.commit.revert.title", true, () -> new GitClient.Result(0, "")));
        });
        assertTrue(changed.await(10, TimeUnit.SECONDS));
        assertEquals(2, asked.size());
        assertEquals("typed second\n", read("a.txt"));
        assertEquals(List.of(), failures);
    }

    @Test
    public void anActionOfTheHistoryThatFailsBeforeItStartsLeavesTheRepositoryFree() throws Exception {
        // In no tab that is known: there is nothing to save it with, and who is told of it fails.
        JavaFxTestSupport.onFx(Context.OPEN::clear);
        GitCommitActions history = new GitCommitActions(root, () -> { }, () -> { }, (title, said) -> {
            throw new IllegalStateException("told: " + said);
        });
        CountDownLatch ran = new CountDownLatch(1);
        JavaFxTestSupport.onFx(() -> {
            answer("Save");
            try {
                history.run("Git.commit.revert.title", true, () -> new GitClient.Result(0, ""));
                org.junit.Assert.fail();
            } catch (IllegalStateException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().startsWith("told: "));
            }
            assertTrue("free again", history.run("Git.commit.tag.title", false, () -> {
                ran.countDown();
                return new GitClient.Result(0, "");
            }));
        });
        assertTrue(ran.await(10, TimeUnit.SECONDS));
    }

    /** A tab of no file, changed, that says it is of {@code subjects} and does {@code save} when saved. */
    private static EditorDocument tabOfNoFile(String name, List<String> saved, Runnable save, Object... subjects) {
        org.openide.util.Lookup lookup = org.openide.util.lookup.Lookups.fixed(subjects);
        return (EditorDocument) java.lang.reflect.Proxy.newProxyInstance(EditorDocument.class.getClassLoader(),
                new Class<?>[] {EditorDocument.class}, (proxy, method, arguments) -> switch (method.getName()) {
                    case "getFileObject" -> null;
                    case "isModified" -> !saved.contains(name);
                    case "getLookup" -> lookup;
                    case "save" -> {
                        saved.add(name);
                        save.run();
                        yield null;
                    }
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> name;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    public void ofTheTabsOfNoFileOnlyThoseOfAFileThatIsChangedAreSaved() throws Exception {
        GitRepositoryInfo repository = GitRefs.read(root);
        List<String> saved = new CopyOnWriteArrayList<>();
        Runnable asItsEditor = () -> {
            try {
                editor.save();
            } catch (java.io.IOException ex) {
                throw new IllegalStateException(ex);
            }
        };
        Path elsewhere = temp.newFolder("elsewhere").toPath();
        // The file is in no tab of its own now: in a diff of its folder, among others.
        EditorDocument notNamed = tabOfNoFile("not named yet", saved, () -> { });
        EditorDocument other = tabOfNoFile("a diff of another folder", saved, () -> { },
                FileUtil.toFileObject(elsewhere.toFile()));
        EditorDocument diff = tabOfNoFile("a diff of its folder", saved, asItsEditor,
                FileUtil.toFileObject(root.toFile()));
        JavaFxTestSupport.onFx(() -> Context.OPEN.setAll(notNamed, other, diff));
        JavaFxTestSupport.onFx(() -> {
            answer("Save");
            actions.run("Git.branch.merge.title", repository, true, () -> new GitClient.Result(0, ""));
        });
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals(List.of("a diff of its folder"), saved);
        assertEquals("typed second\n", read("a.txt"));
        assertEquals(List.of(), failures);
    }

    @Test
    public void aFileEditedInItsTabAndInADiffIsSavedOnceAndNothingIsLeft() throws Exception {
        GitRepositoryInfo repository = GitRefs.read(root);
        List<String> saved = new CopyOnWriteArrayList<>();
        // A diff edits the text of its file, the one the tab of the file has: changed while that is.
        EditorDocument diff = (EditorDocument) java.lang.reflect.Proxy.newProxyInstance(
                EditorDocument.class.getClassLoader(), new Class<?>[] {EditorDocument.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getFileObject" -> null;
                    case "isModified" -> editor.isModified();
                    case "getLookup" -> org.openide.util.lookup.Lookups.fixed(editor.getFileObject());
                    case "save" -> {
                        saved.add("the diff");
                        editor.save();
                        yield null;
                    }
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "a diff of the file";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        EditorDocument notNamed = tabOfNoFile("not named yet", saved, () -> { });
        JavaFxTestSupport.onFx(() -> Context.OPEN.setAll(editor, diff, notNamed));
        JavaFxTestSupport.onFx(() -> {
            answer("Save");
            actions.run("Git.branch.merge.title", repository, true, () -> new GitClient.Result(0, ""));
        });
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals("typed second\n", read("a.txt"));
        assertEquals("with the tab of the file, and nothing left for the diff or for another", List.of(), saved);
        assertEquals(List.of(), failures);
    }

    @Test
    public void aHardResetAsksToSaveWhatIsTypedBeforeItAsksOnceMoreAndSaysItIsDiscardedToo() throws Exception {
        GitRepositoryInfo repository = GitRefs.read(root);
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        JavaFxTestSupport.onFx(() -> {
            // The dialog of Reset, then the two questions, in the order they come.
            hard(until);
            answer("Save", until);
            answer("OK", until);
            actions.reset(repository);
        });
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals(List.of("Not saved: a.txt. Save first? The reset discards it with the rest.",
                "Reset to HEAD, and discard every change that is not committed?"), asked);
        assertEquals("first\n", read("a.txt"));
        until(() -> "first\n".equals(text()));
        assertEquals(List.of(), failures);
    }

    /** Chooses a hard reset to HEAD in the dialog of Reset, once it shows. */
    private void hard(long until) {
        Platform.runLater(() -> {
            for (Window window : List.copyOf(Window.getWindows())) {
                if (window.isShowing() && window.getScene() != null
                        && window.getScene().getRoot() instanceof DialogPane dialog
                        && dialog.lookup(".combo-box") instanceof javafx.scene.control.ComboBox<?> revision) {
                    revision.getEditor().setText("HEAD");
                    dialog.lookupAll(".radio-button").stream().map(javafx.scene.control.RadioButton.class::cast)
                            .toList().get(2).fire();
                    ((Button) dialog.lookupButton(ButtonType.OK)).fire();
                    return;
                }
            }
            if (System.nanoTime() < until) {
                hard(until);
            }
        });
    }

    @Test
    public void whatIsTypedIsAskedToBeSavedForAPatchOfWhatIsNotCommitted() throws Exception {
        GitRepositoryInfo repository = GitRefs.read(root);
        Path patch = temp.getRoot().toPath().resolve("all.patch");
        actions.setFiles((title, name) -> patch);
        JavaFxTestSupport.onFx(() -> {
            answer(ButtonType.CANCEL.getText());
            actions.exportChanges(repository, List.of(root));
        });
        assertFalse("not agreed to, nothing is written", done.await(400, TimeUnit.MILLISECONDS));
        assertFalse(java.nio.file.Files.exists(patch));
        JavaFxTestSupport.onFx(() -> {
            answer("Save");
            actions.exportChanges(repository, List.of(root));
        });
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals("Not saved: a.txt. Save, to have it in the patch?", asked.getLast());
        assertTrue(java.nio.file.Files.readString(patch).contains("+typed second"));
        assertEquals(List.of(), failures);
    }

    @Test
    public void whatIsTypedIsStashedWithTheRest() throws Exception {
        GitRepositoryInfo repository = GitRefs.read(root);
        JavaFxTestSupport.onFx(() -> {
            answer(ButtonType.OK.getText());
            answer("Save");
            actions.stash(repository);
        });
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals("first\n", read("a.txt"));
        assertEquals("typed second\n", GitRefsTest.git(root, "show", "stash@{0}:a.txt"));
        until(() -> "first\n".equals(text()));
        assertEquals(List.of(), failures);
    }

    private String text() {
        return org.openide.util.Lookup.getDefault().lookup(org.netbeans.api.nbfx.editor.OpenSources.class)
                .textOf(editor.getFileObject());
    }

    /** Answers the dialog that is shown next with the button called {@code button}. */
    private void answer(String button) {
        answer(button, System.nanoTime() + TimeUnit.SECONDS.toNanos(5));
    }

    private void answer(String button, long until) {
        Platform.runLater(() -> {
            for (Window window : List.copyOf(Window.getWindows())) {
                if (window.isShowing() && window.getScene() != null
                        && window.getScene().getRoot() instanceof DialogPane dialog) {
                    ButtonType type = dialog.getButtonTypes().stream()
                            .filter(candidate -> candidate.getText().equals(button)).findFirst().orElse(null);
                    if (type != null) {
                        asked.add(String.valueOf(dialog.getContentText()));
                        ((Button) dialog.lookupButton(type)).fire();
                        return;
                    }
                }
            }
            // Not shown yet.
            if (System.nanoTime() < until) {
                answer(button, until);
            }
        });
    }

    private void write(String path, String text) {
        try {
            Files.writeString(root.resolve(path), text, StandardCharsets.UTF_8);
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    private String read(String path) {
        try {
            return Files.readString(root.resolve(path), StandardCharsets.UTF_8);
        } catch (java.io.IOException ex) {
            throw new java.io.UncheckedIOException(ex);
        }
    }

    private static void until(BooleanSupplier condition) throws Exception {
        for (int i = 0; i < 200; i++) {
            if (JavaFxTestSupport.onFx(condition::getAsBoolean)) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("timed out");
    }
}
