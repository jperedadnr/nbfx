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

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import javafx.application.Platform;
import org.netbeans.api.nbfx.editor.ContentManager;
import org.netbeans.api.nbfx.editor.EditorContext;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.project.OpenProject;
import org.netbeans.api.nbfx.project.ProjectRegistry;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;

/**
 * Project-aware editor scope: the IDE contribution that maps open editor documents to the project
 * they belong to. It keeps project concepts out of the platform editor API.
 * <p>
 * A document belongs to the project of the file it edits; one that is the editor of no file - a
 * diff, a history - to the project of the file or folder its {@linkplain EditorDocument#getLookup()
 * lookup} says it is of, when it says so. Either is closed with that project.
 */
public final class ProjectEditorScope {

    /** Project paths resolved per document; tab-title bindings call this repeatedly. */
    private static final Map<EditorDocument, String> PROJECT_PATHS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private ProjectEditorScope() {
    }

    /**
     * The path of the open project owning {@code document}, or {@code null} when it belongs to none.
     *
     * @param document the editor document
     * @return the owning project's path, or {@code null}
     */
    public static String projectPathOf(EditorDocument document) {
        if (document == null) {
            return null;
        }
        synchronized (PROJECT_PATHS) {
            if (PROJECT_PATHS.containsKey(document)) {
                return PROJECT_PATHS.get(document);
            }
        }
        ProjectRegistry registry = Lookup.getDefault().lookup(ProjectRegistry.class);
        OpenProject project = registry == null ? null : registry.ownerOf(subjectOf(document));
        String path = project == null ? null : project.getPath();
        PROJECT_PATHS.put(document, path);
        return path;
    }

    /**
     * The file {@code document} is about: the one it edits, or, for the editor of no file, the file
     * or folder its lookup says it is of - {@code null} when it says nothing.
     */
    private static FileObject subjectOf(EditorDocument document) {
        FileObject file = document.getFileObject();
        if (file != null) {
            return file;
        }
        Lookup lookup = document.getLookup();
        return lookup == null ? null : lookup.lookup(FileObject.class);
    }

    /**
     * The open documents of the project rooted at {@code projectPath}, in editor-context order.
     *
     * @param projectPath the project path, or {@code null} for documents that belong to no project
     * @return an immutable snapshot of the matching documents
     */
    public static List<EditorDocument> documentsOf(String projectPath) {
        EditorContext context = Lookup.getDefault().lookup(EditorContext.class);
        if (context == null) {
            return List.of();
        }
        return context.getDocuments().stream()
                .filter(document -> Objects.equals(projectPath, projectPathOf(document)))
                .toList();
    }

    /**
     * Closes every editor tab of the files belonging to the project rooted at {@code projectPath},
     * and every tab of a document of no file that is of something in it - a diff, a history. The
     * documents are resolved before closing, so a project that is already being closed still
     * closes them.
     * <p>
     * A document that was asked to be opened just before - a history, whose tab is attached in a
     * later step - is not among the open ones yet: what is of the project among those that got
     * there by the step after this one is closed then, and not left behind by its project.
     *
     * @param projectPath the project path, or {@code null} for documents that belong to no project
     */
    public static void closeFiles(String projectPath) {
        ContentManager contentManager = Lookup.getDefault().lookup(ContentManager.class);
        if (contentManager == null) {
            return;
        }
        closeArriving(projectPath);
        Set<FileObject> files = new LinkedHashSet<>();
        List<EditorDocument> ofNoFile = new ArrayList<>();
        for (EditorDocument document : documentsOf(projectPath)) {
            if (document.getFileObject() != null) {
                files.add(document.getFileObject());
            } else {
                ofNoFile.add(document);
            }
        }
        for (FileObject file : files) {
            contentManager.closeFile(file);
        }
        for (EditorDocument document : ofNoFile) {
            contentManager.closeDocument(document);
        }
    }

    /** Runs a step later, on the FX thread; other than that in tests, which have no such thread. */
    static Consumer<Runnable> later = Platform::runLater;

    /**
     * Has what is of the project at {@code projectPath} closed, among the documents that are open
     * a step from now and are not yet: those on their way to a tab as their project closes.
     */
    private static void closeArriving(String projectPath) {
        EditorContext context = Lookup.getDefault().lookup(EditorContext.class);
        ProjectRegistry registry = Lookup.getDefault().lookup(ProjectRegistry.class);
        OpenProject project = registry == null || projectPath == null ? null : registry.find(projectPath);
        FileObject root = project == null ? null : project.getRoot();
        if (context == null || root == null) {
            return;
        }
        Set<EditorDocument> open = Collections.newSetFromMap(new IdentityHashMap<>());
        open.addAll(context.getDocuments());
        later.accept(() -> {
            ContentManager contentManager = Lookup.getDefault().lookup(ContentManager.class);
            if (contentManager == null) {
                return;
            }
            for (EditorDocument document : List.copyOf(context.getDocuments())) {
                if (open.contains(document)) {
                    continue;
                }
                // The project is closed by now, and owns nothing: of it by where it is, unless
                // a project that is still open - one inside it - has it as its own.
                FileObject subject = subjectOf(document);
                if (subject == null || !(subject.equals(root) || FileUtil.isParentOf(root, subject))) {
                    continue;
                }
                OpenProject owner = registry.ownerOf(subject);
                if (owner != null && !projectPath.equals(owner.getPath())) {
                    continue;
                }
                if (document.getFileObject() != null) {
                    contentManager.closeFile(document.getFileObject());
                } else {
                    contentManager.closeDocument(document);
                }
            }
        });
    }
}
