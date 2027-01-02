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
package org.netbeans.modules.nbfx.platform.shell;


import org.netbeans.api.nbfx.editor.ContentManager;
import org.netbeans.api.nbfx.editor.EditorContext;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.editor.EditorService;
import org.netbeans.api.nbfx.editor.FileIconProvider;
import org.netbeans.api.nbfx.multiview.MultiViews;
import org.netbeans.spi.nbfx.multiview.MultiViewDescription;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.HashMap;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.Region;
import org.netbeans.api.nbfx.shell.PaneRole;
import org.netbeans.api.nbfx.shell.ShellBranding;
import org.openide.filesystems.FileObject;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;
import org.openide.util.lookup.ServiceProvider;

@ServiceProvider(service = ContentManager.class)
public class ContentManagerService implements ContentManager {

    static final Logger LOG = Logger.getLogger(ContentManagerService.class.getName());

    /** Tooltip for an editor tab's close button, advertising its modifier-click shortcuts. */
    private static final String EDITOR_CLOSE_TOOLTIP =
            NbBundle.getMessage(ContentManagerService.class, "Tab.editorClose.tooltip",
                    NbfxTabPane.SYM_SHIFT, NbfxTabPane.SYM_OPT);

    /** Pseudoclass active on a tab's title label while its document does not accept edits. */
    private static final PseudoClass READONLY = PseudoClass.getPseudoClass("readonly");

    private final TabPane mainPane;
    /**
     * The files whose tab is on its way since one was asked for, by {@link #openFile} or by
     * {@link #openElement}, with the id of the element that tab is to show - {@code null} for
     * the first it has: from when it is asked for to the step that attaches the tab. Of the
     * whole application, as the tabs a file is looked for in are: whichever editor area is
     * asked, a file has one tab. On the FX thread.
     */
    private static final Map<FileObject, String> ARRIVING_FILES = new HashMap<>();
    /**
     * Who waits to be told whether the tab of a file that is on its way shows the element it
     * asked for ({@link #openElement(FileObject, String, Consumer)}): told in the step that
     * makes the tab, whatever happens in it. On the FX thread.
     */
    private static final Map<FileObject, List<Asked>> ASKED = new HashMap<>();

    /** An element asked for, and who is told whether the tab shows it. */
    private record Asked(String elementId, Consumer<Boolean> shown) {
    }

    public ContentManagerService() {
        LOG.info("Creating main pane");
        NbfxTabPane pane = new NbfxTabPane(PaneRole.MAIN);
        mainPane = pane;
        ShellBranding branding = ShellBranding.select(Lookup.getDefault()).orElse(null);
        pane.applyEmptyEditorText(branding == null ? null : branding.emptyEditorText());
    }

    public Region getMainPane() {
        return this.mainPane;
    }

    @Override
    public void openFile(FileObject file, Node graphic) {
        if (file == null || !file.isData()) {
            return;
        }
        // Search across all TabPanes (main + detached windows) for an existing tab. One that is
        // being closed is not one to bring to the front: it is gone in a step, and the file is
        // then opened in a tab of its own, as one that had none.
        Tab existing = openTabOf(file);
        if (existing != null) {
            NbfxTabPane.selectTabAndMoveToFront(existing);
            return;
        }
        // Its tab is attached in a later step: asked for again before that, the file is on its
        // way already, and a second tab would be of the same file. The one on its way shows the
        // element it was asked for with, as a tab that is there is left showing what it shows.
        if (ARRIVING_FILES.containsKey(file)) {
            return;
        }
        EditorService editorService = Lookup.getDefault().lookup(EditorService.class);
        if (editorService == null) {
            LOG.warning("No EditorService found; cannot open " + file);
            return;
        }
        attachTabOf(file, null, editorService, graphic);
    }

    /**
     * Has a tab made for {@code file}, which has none and is not on its way, in a later step:
     * on its way from here until that step, whatever happens in it.
     *
     * @param elementId the element the tab shows first; {@code null} for the first it has
     * @return the document of the tab
     */
    private EditorDocument attachTabOf(FileObject file, String elementId, EditorService editorService, Node graphic) {
        ARRIVING_FILES.put(file, elementId);
        try {
            EditorDocument document = editorService.createDocument(file);
            attachNewTab(document, graphic, false, file);
            return document;
        } catch (RuntimeException | Error ex) {
            // No document for it, or not even asked to be attached: not on its way after all.
            ARRIVING_FILES.remove(file);
            throw ex;
        }
    }

    /** The tab of {@code file} that is there to stay: not one that is being closed; {@code null} with none. */
    private static Tab openTabOf(FileObject file) {
        return NbfxTabPane.findTab(file).filter(tab -> !NbfxTabPane.isClosing(tab)).orElse(null);
    }

    @Override
    public void openFile(FileObject file, int start, int end) {
        if (file == null || !file.isData()) {
            return;
        }
        Tab existing = openTabOf(file);
        if (existing != null) {
            // What is selected is in the Source: shown, where the tab was showing another element.
            MultiViewTab elements = MultiViewTab.of(existing);
            if (elements != null) {
                elements.selectSource();
            }
            NbfxTabPane.selectTabAndMoveToFront(existing);
            EditorDocument document = NbfxTabPane.documentOf(existing);
            if (document != null) {
                document.selectRange(start, end);
            }
            return;
        }
        if (ARRIVING_FILES.containsKey(file)) {
            // On its way already: selected in the tab it gets, once that is there - and in the
            // Source, whatever element that tab was asked for with before.
            ARRIVING_FILES.put(file, SourceElement.ID);
            Platform.runLater(() -> Optional.ofNullable(openTabOf(file)).map(NbfxTabPane::documentOf)
                    .ifPresent(arrived -> arrived.selectRange(start, end)));
            return;
        }
        EditorService editorService = Lookup.getDefault().lookup(EditorService.class);
        if (editorService == null) {
            LOG.warning("No EditorService found; cannot open " + file);
            return;
        }
        EditorDocument document = attachTabOf(file, SourceElement.ID, editorService, null);
        // After the tab is attached (same deferred step), so the selection scrolls into view
        Platform.runLater(() -> document.selectRange(start, end));
    }

    @Override
    public boolean openElement(FileObject file, String elementId) {
        return openElement(file, elementId, null, false);
    }

    /**
     * Told before this returns where the answer is known, and in the step that makes the tab
     * otherwise: there whatever happens in it, a tab that cannot be made too.
     */
    @Override
    public void openElement(FileObject file, String elementId, Consumer<Boolean> shown) {
        Objects.requireNonNull(shown, "shown");
        boolean[] told = new boolean[1];
        boolean asked;
        try {
            asked = openElement(file, elementId, answer -> {
                told[0] = true;
                shown.accept(answer);
            }, true);
        } catch (RuntimeException | Error ex) {
            // No document for the file: no tab is on its way, and who asked is told so. What
            // telling it fails with goes with what there was no document for, and not over it.
            if (!told[0]) {
                try {
                    shown.accept(false);
                } catch (RuntimeException | Error left) {
                    ex.addSuppressed(left);
                }
            }
            throw ex;
        }
        if (!asked && !told[0]) {
            shown.accept(false);
        }
    }

    /**
     * @param later told whether the tab shows the element, or {@code null}
     * @param tellNow whether {@code later} is told of a tab that is open already; one that has
     *        no such element is told by who called
     */
    private boolean openElement(FileObject file, String elementId, Consumer<Boolean> later, boolean tellNow) {
        if (file == null || !file.isData() || elementId == null) {
            return false;
        }
        // A tab that is being closed is not one to show an element in: it is gone in a step, and
        // the file is then opened in a tab of its own, as one that had none.
        Tab existing = openTabOf(file);
        if (existing != null) {
            // The tab as it was opened: one without that element is left as it is.
            MultiViewTab elements = MultiViewTab.of(existing);
            if (elements == null || !elements.select(elementId)) {
                return false;
            }
            NbfxTabPane.selectTabAndMoveToFront(existing);
            if (later != null && tellNow) {
                later.accept(true);
            }
            return true;
        }
        List<MultiViewDescription> descriptions = descriptionsOf(file);
        EditorService editorService = Lookup.getDefault().lookup(EditorService.class);
        if (editorService == null || !MultiViewTab.wanted(descriptions)
                || !MultiViewTab.has(descriptions, elementId)) {
            return false;
        }
        // Its tab is attached in a later step: asked for again before that, the file is on its
        // way already, and a second tab would be of the same file. The one on its way shows
        // the element asked for last.
        if (ARRIVING_FILES.containsKey(file)) {
            ARRIVING_FILES.put(file, elementId);
            await(file, elementId, later);
            return true;
        }
        // Before the tab is asked for: told in the step that makes it, also when that fails.
        await(file, elementId, later);
        try {
            attachTabOf(file, elementId, editorService, null);
        } catch (RuntimeException | Error ex) {
            // Not on its way after all: nobody is told later, and who called tells who asked.
            ASKED.remove(file);
            throw ex;
        }
        return true;
    }

    private static void await(FileObject file, String elementId, Consumer<Boolean> later) {
        if (later != null) {
            ASKED.computeIfAbsent(file, key -> new ArrayList<>()).add(new Asked(elementId, later));
        }
    }

    /**
     * Tells who waits for the tab of {@code file} whether it shows the element each asked for:
     * {@code tab} is the one made, or {@code null} when none could be. Each is told, whatever
     * another one of them throws.
     */
    private static void answer(FileObject file, Tab tab) {
        List<Asked> waiting = ASKED.remove(file);
        if (waiting == null) {
            return;
        }
        MultiViewTab elements = tab == null || tab.getTabPane() == null ? null : MultiViewTab.of(tab);
        String shown = elements == null ? null : elements.selectedId();
        for (Asked asked : waiting) {
            try {
                asked.shown().accept(asked.elementId().equals(shown));
            } catch (RuntimeException | Error ex) {
                // An Error too: thrown from here it would leave the others waiting, and the
                // document told as on its way for good.
                LOG.log(java.util.logging.Level.WARNING, "Who asked for an element of " + file.getPath()
                        + " failed when told of it", ex);
            }
        }
    }

    /** The elements registered for the tabs of {@code file}; none when they cannot be read. */
    private static List<MultiViewDescription> descriptionsOf(FileObject file) {
        try {
            return MultiViews.descriptions(file);
        } catch (RuntimeException ex) {
            // A tab with its editor alone, then: a file is opened whatever is registered for it.
            LOG.log(java.util.logging.Level.WARNING, "The elements of " + file.getPath() + " could not be read", ex);
            return List.of();
        }
    }

    @Override
    public void openDocument(EditorDocument document, Node graphic) {
        if (document == null) {
            return;
        }
        // A tab that is being closed is not one to bring to the front: it is gone in a step,
        // and the document it shows is then opened in a tab of its own, as one that had none.
        NbfxTabPane.findTab(document).filter(tab -> !NbfxTabPane.isClosing(tab)).ifPresentOrElse(
            NbfxTabPane::selectTabAndMoveToFront,
            () -> {
                // Its tab is attached in a later step: asked for again before that, by whoever
                // asks, the document is on its way already, and a second tab would share it
                // with the first. Known to the panes, which are of the whole application: the
                // tab it had, closed just before, is let go of in a later step, and must not
                // take the document with it.
                if (NbfxTabPane.arriving(document, true)) {
                    try {
                        attachNewTab(document, graphic, true);
                    } catch (RuntimeException | Error ex) {
                        // Not even asked to be attached: not on its way after all.
                        NbfxTabPane.arriving(document, false);
                        throw ex;
                    }
                }
            });
    }

    @Override
    public boolean opensDocuments() {
        return true;
    }

    /**
     * Lets go of {@code document}, whose tab could not be made or put in a pane: disposed of
     * once, and known to {@code context} no longer. A tab that got into a pane before what
     * failed is taken out of it: the pane then lets go of its document as of any tab closed,
     * in a later step, and nothing is disposed of here.
     *
     * @param tab the tab made for it, or {@code null} if none was
     */
    static void letGoOf(EditorDocument document, Tab tab, EditorContext context) {
        if (tab != null && tab.getTabPane() == null) {
            // Never in a pane, which would have closed its elements with it.
            MultiViewTab.dispose(tab);
        }
        if (tab != null && tab.getTabPane() != null) {
            tab.getTabPane().getTabs().remove(tab);
            if (context == null) {
                // Nobody the pane could have let go of it through: disposed of here.
                document.dispose();
            }
            return;
        }
        if (context != null && context.getDocuments().contains(document)) {
            // Registered as its tab was made: release its content, which unregisters and disposes.
            NbfxTabPane.releaseEditorContent(document);
        } else {
            document.dispose();
        }
    }

    /**
     * Lets go of {@code document} as {@link #letGoOf(EditorDocument, Tab, EditorContext)}, for
     * {@code failure}, which is what its tab could not be made with and is thrown after this:
     * what letting go of it fails with is added to that, and does not hide it.
     */
    private static void letGoOf(EditorDocument document, Tab tab, EditorContext context, Throwable failure) {
        try {
            letGoOf(document, tab, context);
        } catch (RuntimeException | Error left) {
            failure.addSuppressed(left);
        }
    }

    /**
     * Builds a tab for a freshly created {@code document} and adds it to the pane editors open in.
     *
     * @param arriving whether the document was told to the panes as on its way, by who calls
     *        this: taken back here once it is there, and not for one that was never told
     */
    private void attachNewTab(EditorDocument document, Node graphic, boolean arriving) {
        attachNewTab(document, graphic, arriving, null);
    }

    /**
     * As {@link #attachNewTab(EditorDocument, Node, boolean)}.
     *
     * @param onItsWay the file of the document when it is {@linkplain #ARRIVING_FILES on its
     *        way}, with the element its tab shows first: read in the step that makes the tab,
     *        and on its way no longer after it, whatever happens there; {@code null} for a
     *        document that is not, whose tab shows the first of its elements
     */
    private void attachNewTab(EditorDocument document, Node graphic, boolean arriving, FileObject onItsWay) {
        // Nothing is asked of the document here: what it throws would leave it told as on its
        // way for good, with every later request for it refused and its dispose skipped. All
        // of it is in the step below, which takes that back whatever happens.
        Platform.runLater(() -> {
            EditorContext editorContext = Lookup.getDefault().lookup(EditorContext.class);
            Tab[] made = new Tab[1];
            try {
                String element = onItsWay == null ? null : ARRIVING_FILES.get(onItsWay);
                LOG.info("Open tab named " + document.getTitle() + " with content " + document.getNode());
                made[0] = createTab(document, graphic, editorContext, element);
                NbfxTabPane.attachTab(NbfxTabPane.editorHome(mainPane, editorContext), made[0]);
            } catch (RuntimeException | Error ex) {
                // No tab for it after all: let go of, as one whose tab was closed, so that who
                // made it does not keep it for one that is open.
                letGoOf(document, made[0], editorContext, ex);
                throw ex;
            } finally {
                if (onItsWay != null) {
                    ARRIVING_FILES.remove(onItsWay);
                    // Attached or not: who asked for an element of it knows now.
                    answer(onItsWay, made[0]);
                }
                if (arriving) {
                    NbfxTabPane.arriving(document, false);
                }
            }
        });
    }

    @Override
    public EditorDocument cloneDocument(EditorDocument document) {
        Tab original = document == null ? null : NbfxTabPane.findTab(document).orElse(null);
        TabPane pane = original == null ? null : original.getTabPane();
        if (pane == null) {
            return null;
        }
        EditorDocument clone = document.cloneDocument();
        if (clone == null) {
            return null;
        }
        EditorContext editorContext = Lookup.getDefault().lookup(EditorContext.class);
        Tab[] made = new Tab[1];
        try {
            made[0] = createTab(clone, null, editorContext);
            NbfxTabPane.attachTabAt(pane, made[0], pane.getTabs().indexOf(original) + 1);
            // With the rest: a clone that cannot be shown where its original is keeps no tab either.
            clone.restoreView(document.getTopParagraph(), document.getCaretParagraph(), document.getCaretColumn());
        } catch (RuntimeException | Error ex) {
            // No tab for the clone after all: let go of, as a document whose tab could not be attached.
            letGoOf(clone, made[0], editorContext, ex);
            throw ex;
        }
        return clone;
    }

    /** Builds the editor tab of {@code document} and registers the document with the editor context. */
    private Tab createTab(EditorDocument document, Node graphic, EditorContext editorContext) {
        return createTab(document, graphic, editorContext, null);
    }

    /**
     * As {@link #createTab(EditorDocument, Node, EditorContext)}.
     *
     * @param element the id of the element the tab shows first, where its file has several
     *        registered, or {@code null} for the first of them
     */
    private Tab createTab(EditorDocument document, Node graphic, EditorContext editorContext, String element) {
        FileObject fileObject = document.getFileObject();
        ObservableList<EditorDocument> openDocuments = editorContext != null
                ? editorContext.getDocuments() : FXCollections.emptyObservableList();
        Tab tab = new Tab();
        Label titleLabel = new Label();
        titleLabel.getStyleClass().add("tab-title");
        // Gray the title out (":readonly" styling) while the editor of a file does not accept
        // edits, e.g. when it is locked after a conflicting external modification. A document
        // that is the editor of no file - a history, a diff of what cannot be edited - is not
        // locked for taking none: its title reads as any other.
        document.editableProperty().subscribe(editable ->
                titleLabel.pseudoClassStateChanged(READONLY, fileObject != null && !Boolean.TRUE.equals(editable)));
        // Prefix the title with a dirty marker while the document has unsaved changes, and let
        // it follow the open documents: a file whose name also exists in another open project
        // is shown with its project name.
        titleLabel.textProperty().bind(Bindings.createStringBinding(
                () -> (document.isModified() ? "*" : "") + TabTitles.titleFor(document, openDocuments),
                document.modifiedProperty(), openDocuments));
        // Callers that have no icon at hand (session restore, clones) pass none; fall back to the
        // shared provider so every tab for a given file looks the same however it was opened.
        Node icon = graphic != null ? graphic : iconFor(fileObject);
        if (icon != null) {
            titleLabel.setGraphic(icon);
        }
        tab.setGraphic(titleLabel);
        // The editor of a file whose type has other elements registered - a History - is one of
        // the elements of its tab, picked from a bar; with none but the Source, the tab is the
        // editor alone.
        List<MultiViewDescription> descriptions = fileObject == null ? List.of() : descriptionsOf(fileObject);
        if (MultiViewTab.wanted(descriptions)) {
            MultiViewTab.install(tab, document, descriptions, element);
        } else {
            tab.setContent(document.getNode());
        }
        NbfxTabPane.installTabLabelTooltip(tab, TabTitles.tooltipFor(document));
        tab.setUserData(fileObject);
        tab.setOnCloseRequest(event -> {
            if (NbfxTabPane.handleEditorCloseModifiers(event, document)) {
                return;
            }
            if (!CloseConfirmation.confirmClose(List.of(document))) {
                event.consume();
            }
        });
        NbfxTabPane.setDocument(tab, document);
        NbfxTabPane.installCloseButtonTooltip(tab, EDITOR_CLOSE_TOOLTIP);
        TabContextMenu.installForEditor(tab);
        if (editorContext != null) {
            editorContext.register(document);
        }
        NbfxTabPane.notifyEditorOpened(document);
        return tab;
    }

    /** The icon for {@code file} from the registered {@link FileIconProvider}, or {@code null}. */
    private static Node iconFor(FileObject file) {
        FileIconProvider icons = Lookup.getDefault().lookup(FileIconProvider.class);
        // A document that is no file's editor has the icon it was opened with, or none.
        return icons == null || file == null ? null : icons.createIcon(file);
    }

    @Override
    public void closeAll() {
        NbfxTabPane.closeAllTabs();
    }

    @Override
    public List<EditorDocument> getMainPaneDocuments() {
        return NbfxTabPane.documentsOf(mainPane);
    }

    @Override
    public FileObject getActiveFile() {
        Tab selected = mainPane.getSelectionModel().getSelectedItem();
        return selected != null && selected.getUserData() instanceof FileObject fo ? fo : null;
    }

    @Override
    public void selectFile(FileObject file) {
        if (file == null) {
            return;
        }
        for (Tab tab : mainPane.getTabs()) {
            if (file.equals(tab.getUserData())) {
                mainPane.getSelectionModel().select(tab);
                return;
            }
        }
    }

    @Override
    public void focusActiveEditor() {
        NbfxTabPane.focusSelectedTab(mainPane);
    }

    @Override
    public void closeFile(FileObject file) {
        if (file == null) {
            return;
        }
        NbfxTabPane.closeTabs(document -> file.equals(document.getFileObject()));
    }

    @Override
    public void closeDocument(EditorDocument document) {
        if (document != null) {
            NbfxTabPane.findTab(document).ifPresent(NbfxTabPane::closeTab);
        }
    }

    @Override
    public void deleteFile(FileObject file) throws IOException {
        if (file == null) {
            return;
        }
        file.delete();
        closeFile(file);
    }

    @Override
    public void deleteFolder(FileObject folder) throws IOException {
        if (folder == null) {
            return;
        }
        // Collect the open files under the folder before deleting it, then close their tabs.
        List<FileObject> openFiles = new ArrayList<>();
        collectOpenFiles(folder, openFiles);
        folder.delete();
        openFiles.forEach(this::closeFile);
    }

    private void collectOpenFiles(FileObject folder, List<FileObject> out) {
        for (FileObject child : folder.getChildren()) {
            if (child.isFolder()) {
                collectOpenFiles(child, out);
            } else if (documentForFile(child) != null) {
                out.add(child);
            }
        }
    }

    @Override
    public ObservableValue<EditorDocument> mainPaneActiveDocument() {
        // The document of the tab selected; for a tab that shows an element other than its
        // Source, what stands for it then, as that element comes and goes.
        return mainPane.getSelectionModel().selectedItemProperty().flatMap(tab -> {
            MultiViewTab elements = MultiViewTab.of(tab);
            EditorDocument document = NbfxTabPane.documentOf(tab);
            return elements == null ? new javafx.beans.property.SimpleObjectProperty<>(document)
                    : elements.elementDocumentProperty().orElse(document);
        });
    }

    @Override
    public EditorDocument documentForFile(FileObject file) {
        return file == null ? null
                : NbfxTabPane.findTab(file).map(NbfxTabPane::documentOf).orElse(null);
    }
}
