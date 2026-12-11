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
package org.netbeans.modules.nbfx.project.context;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.CaretInfo;
import org.netbeans.api.nbfx.editor.ContentManager;
import org.netbeans.api.nbfx.editor.EditorContext;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.project.OpenProject;
import org.netbeans.api.nbfx.project.ProjectRegistry;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileSystem;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.test.MockLookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * The documents of a project: the editors of its files, and the documents of no file - a diff, a
 * history - whose lookup says they are of something in it. Each is closed with the project, in its
 * own way; one of what is in no project belongs to none, and stays.
 */
public class ProjectEditorScopeTest {

    private FileObject projectRoot;
    private FileObject source;
    private FileObject elsewhere;
    private OpenProject project;
    private final ObservableList<EditorDocument> documents = FXCollections.observableArrayList();
    private final Closed closed = new Closed();
    /** The steps asked to be run later, instead of by an FX thread there is none of here. */
    private final List<Runnable> steps = new ArrayList<>();
    private Registry registry;

    @Before
    public void setUp() throws IOException {
        FileSystem fs = FileUtil.createMemoryFileSystem();
        projectRoot = fs.getRoot().createFolder("proj");
        source = projectRoot.createData("A.java");
        elsewhere = fs.getRoot().createFolder("other").createData("B.java");
        project = new OpenProject(projectRoot);
        registry = new Registry();
        MockLookup.setInstances(registry, new Context(), closed);
        steps.clear();
        ProjectEditorScope.later = steps::add;
    }

    @After
    public void tearDown() {
        ProjectEditorScope.later = javafx.application.Platform::runLater;
        MockLookup.setInstances();
    }

    @Test
    public void aDocumentOfNoFileBelongsToTheProjectOfWhatItsLookupSaysItIsOf() {
        Document editor = new Document(source, null);
        Document history = new Document(null, projectRoot);
        Document ofElsewhere = new Document(null, elsewhere);
        Document ofNothing = new Document(null, null);
        documents.setAll(editor, history, ofElsewhere, ofNothing);

        assertEquals(project.getPath(), ProjectEditorScope.projectPathOf(editor));
        assertEquals(project.getPath(), ProjectEditorScope.projectPathOf(history));
        assertNull(ProjectEditorScope.projectPathOf(ofElsewhere));
        assertNull(ProjectEditorScope.projectPathOf(ofNothing));
        assertEquals(List.of(editor, history), ProjectEditorScope.documentsOf(project.getPath()));
        assertEquals(List.of(ofElsewhere, ofNothing), ProjectEditorScope.documentsOf(null));
    }

    @Test
    public void aDiffWithUnsavedEditsIsAmongWhatTheProjectAsksAboutBeforeItCloses() {
        // What closeProject hands to the unsaved-changes confirmation: the project's documents,
        // a diff that edits one of its files among them, modified or not - the confirmation sorts them.
        Document editor = new Document(source, null);
        Document diff = new Document(null, source);
        diff.modified.set(true);
        Document ofElsewhere = new Document(null, elsewhere);
        ofElsewhere.modified.set(true);
        documents.setAll(editor, diff, ofElsewhere);

        List<EditorDocument> asked = ProjectEditorScope.documentsOf(project.getPath());

        assertEquals(List.of(editor, diff), asked);
        assertEquals(List.of(diff), asked.stream().filter(EditorDocument::isModified).toList());
    }

    @Test
    public void theProjectClosesItsEditorsByTheirFileAndItsOtherDocumentsByThemselves() {
        Document editor = new Document(source, null);
        Document history = new Document(null, projectRoot);
        Document diff = new Document(null, source);
        Document ofElsewhere = new Document(null, elsewhere);
        documents.setAll(editor, history, diff, ofElsewhere);

        ProjectEditorScope.closeFiles(project.getPath());

        assertEquals(List.of(source), closed.files);
        assertEquals(List.of(history, diff), closed.documents);
    }

    @Test
    public void aDocumentOnItsWayToATabAsItsProjectClosesIsClosedOnceItIsThere() {
        Document editor = new Document(source, null);
        documents.setAll(editor);

        ProjectEditorScope.closeFiles(project.getPath());
        assertEquals(1, steps.size());
        // As closeProject goes on: the project is open no more, and owns nothing.
        registry.projects.clear();
        // Their tabs are attached now, after the project closed: a history and an editor of
        // it, and a history of something else.
        Document history = new Document(null, projectRoot);
        Document late = new Document(source, null);
        Document ofElsewhere = new Document(null, elsewhere);
        documents.addAll(history, late, ofElsewhere);
        closed.files.clear();
        closed.documents.clear();
        steps.remove(0).run();

        assertEquals("the history of the project that got there late is closed", List.of(history), closed.documents);
        assertEquals(List.of(source), closed.files);
    }

    @Test
    public void whatIsOnItsWayAndOfAProjectStillOpenInsideTheOneClosedIsLeftOpen() throws IOException {
        FileObject inner = projectRoot.createFolder("inner");
        OpenProject nested = new OpenProject(inner);
        registry.projects.add(nested);

        ProjectEditorScope.closeFiles(project.getPath());
        registry.projects.remove(project);
        Document ofNested = new Document(null, inner);
        Document ofClosed = new Document(null, projectRoot);
        documents.addAll(ofNested, ofClosed);
        steps.remove(0).run();

        assertEquals(List.of(ofClosed), closed.documents);
    }

    /** The editor area: notes what it is asked to close. */
    public static final class Closed implements ContentManager {

        final List<FileObject> files = new ArrayList<>();
        final List<EditorDocument> documents = new ArrayList<>();

        @Override
        public void closeFile(FileObject file) {
            files.add(file);
        }

        @Override
        public void closeDocument(EditorDocument document) {
            documents.add(document);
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

    private final class Context implements EditorContext {

        private final ReadOnlyObjectWrapper<EditorDocument> active = new ReadOnlyObjectWrapper<>();

        @Override
        public ObservableList<EditorDocument> getDocuments() {
            return documents;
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
            documents.add(document);
        }

        @Override
        public void unregister(EditorDocument document) {
            documents.remove(document);
        }
    }

    /** The one project, owning what is under its root. */
    private final class Registry implements ProjectRegistry {

        private final ObservableList<OpenProject> projects = FXCollections.observableArrayList(project);
        private final ReadOnlyObjectWrapper<OpenProject> selected = new ReadOnlyObjectWrapper<>(project);

        @Override
        public ObservableList<OpenProject> getOpenProjects() {
            return projects;
        }

        @Override
        public ReadOnlyObjectProperty<OpenProject> selectedProjectProperty() {
            return selected.getReadOnlyProperty();
        }

        @Override
        public OpenProject getSelected() {
            return selected.get();
        }

        @Override
        public void select(OpenProject chosen) {
            selected.set(chosen);
        }

        @Override
        public OpenProject find(String path) {
            return projects.stream().filter(open -> open.getPath().equals(path)).findFirst().orElse(null);
        }

        @Override
        public OpenProject ownerOf(FileObject file) {
            // Of the open project nearest above it: one inside another has its own files.
            OpenProject owner = null;
            for (OpenProject open : projects) {
                FileObject root = open.getRoot();
                if (file != null && (file.equals(root) || FileUtil.isParentOf(root, file))
                        && (owner == null || FileUtil.isParentOf(owner.getRoot(), root))) {
                    owner = open;
                }
            }
            return owner;
        }

        @Override
        public OpenProject open(FileObject root) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close(OpenProject closed) {
            projects.remove(closed);
        }

        @Override
        public void closeAll() {
            projects.clear();
        }
    }

    /** An editor of {@code file}, or with {@code null} a document of no file that is of {@code subject}. */
    private static final class Document implements EditorDocument {

        private final FileObject file;
        private final FileObject subject;
        final ReadOnlyBooleanWrapper modified = new ReadOnlyBooleanWrapper(false);

        Document(FileObject file, FileObject subject) {
            this.file = file;
            this.subject = subject;
        }

        @Override
        public Lookup getLookup() {
            FileObject about = file != null ? file : subject;
            return about == null ? Lookups.fixed(this) : Lookups.fixed(this, about);
        }

        @Override
        public FileObject getFileObject() {
            return file;
        }

        @Override
        public Node getNode() {
            return null;
        }

        @Override
        public String getTitle() {
            return "document";
        }

        @Override
        public boolean isModified() {
            return modified.get();
        }

        @Override
        public ReadOnlyBooleanProperty modifiedProperty() {
            return modified.getReadOnlyProperty();
        }

        @Override
        public void save() {
        }

        @Override
        public void undo() {
        }

        @Override
        public void redo() {
        }

        @Override
        public void copy() {
        }

        @Override
        public void cut() {
        }

        @Override
        public void paste() {
        }

        @Override
        public ReadOnlyBooleanProperty canUndoProperty() {
            return new ReadOnlyBooleanWrapper(false).getReadOnlyProperty();
        }

        @Override
        public ReadOnlyBooleanProperty canRedoProperty() {
            return new ReadOnlyBooleanWrapper(false).getReadOnlyProperty();
        }

        @Override
        public ReadOnlyBooleanProperty hasSelectionProperty() {
            return new ReadOnlyBooleanWrapper(false).getReadOnlyProperty();
        }

        @Override
        public ReadOnlyBooleanProperty editableProperty() {
            return new ReadOnlyBooleanWrapper(false).getReadOnlyProperty();
        }

        @Override
        public ObservableValue<CaretInfo> caretInfoProperty() {
            return new SimpleObjectProperty<>();
        }

        @Override
        public ObservableValue<String> lineSeparatorProperty() {
            return new SimpleObjectProperty<>();
        }

        @Override
        public void setLineSeparator(String separator) {
        }
    }
}
