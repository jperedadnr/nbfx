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

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Tab;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.util.Subscription;
import org.netbeans.api.nbfx.editor.CaretInfo;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.view.ActiveComponent;
import org.netbeans.api.nbfx.view.ActiveComponentContext;
import org.netbeans.spi.nbfx.multiview.MultiViewDescription;
import org.netbeans.spi.nbfx.multiview.MultiViewElement;
import org.netbeans.spi.nbfx.multiview.MultiViewElementCallback;
import org.openide.filesystems.FileObject;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ProxyLookup;

/**
 * The elements of one editor tab: the bar of buttons that picks one, the element shown under it,
 * and what each element is told as it is opened, shown, activated and closed - the nbfx
 * counterpart of NetBeans' multiview component, for a tab of the editor area.
 * <p>
 * The tab is still the tab of its document: titled, saved, closed and restored by it. The Source
 * ({@link SourceElement}) shows that document. While another element is the one shown, the tab's
 * active document is a stand-in for it ({@link #elementDocument()}): the same file, saved as the
 * document is, with nothing to undo, find or paste in - so what acts on the editor does not act
 * on one that is out of sight - and with the lookup of the element before that of the document.
 * <p>
 * An element is created when it is first shown. What an element throws is logged and does not
 * reach the tab; one that cannot give its content, its tool bar or its lookup is closed at once
 * and not shown again. FX thread.
 */
final class MultiViewTab {

    private static final String KEY = "nbfx.multiview";

    private static final Logger LOG = Logger.getLogger(MultiViewTab.class.getName());

    /** One element of the tab: what describes it, its button, and itself once it is created. */
    private final class Entry implements MultiViewElementCallback {

        final MultiViewDescription description;
        final ToggleButton button;
        MultiViewElement element;
        /** What stands for the tab's document while this element is shown; none for the Source. */
        ElementDocument stand;
        boolean failed;
        /** Whether the element was told it is opened, and is to be told it is closed. */
        boolean opened;
        boolean showing;
        boolean active;

        Entry(MultiViewDescription description) {
            this.description = description;
            this.button = new ToggleButton(description.getDisplayName());
            button.setMnemonicParsing(false);
            // Read whole, however little room the tool bar beside it is left with.
            button.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            button.getStyleClass().add("multiview-button");
            button.setOnAction(event -> {
                if (select(this)) {
                    NbfxTabPane.focusDocument(tab);
                } else {
                    syncButtons();
                }
            });
        }

        String id() {
            return description.getId();
        }

        @Override
        public void requestActive() {
            if (select(this) && tab.getTabPane() != null) {
                NbfxTabPane.selectTabAndMoveToFront(tab);
            }
        }

        @Override
        public void requestVisible() {
            select(this);
        }

        @Override
        public boolean isSelectedElement() {
            return selected == this;
        }
    }

    private final Tab tab;
    private final EditorDocument document;
    private final Lookup context;
    private final BorderPane root = new BorderPane();
    private final StackPane toolBar = new StackPane();
    private final StackPane content = new StackPane();
    private final List<Entry> entries = new ArrayList<>();
    private final ReadOnlyObjectWrapper<EditorDocument> elementDocument =
            new ReadOnlyObjectWrapper<>(this, "elementDocument");
    private Entry selected;
    private Subscription following = Subscription.EMPTY;
    private boolean disposed;

    private MultiViewTab(Tab tab, EditorDocument document, List<MultiViewDescription> descriptions) {
        this.tab = tab;
        this.document = document;
        FileObject file = document.getFileObject();
        this.context = file == null ? Lookups.fixed(document) : Lookups.fixed(document, file);
        HBox buttons = new HBox();
        buttons.getStyleClass().add("multiview-buttons");
        for (MultiViewDescription description : descriptions) {
            Entry entry = new Entry(description);
            entries.add(entry);
            buttons.getChildren().add(entry.button);
        }
        // The buttons that pick the element are always there, whole: it is the tool bar of the
        // element that gives way in a narrow tab, and what does not fit of it is not drawn.
        buttons.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        toolBar.setMinWidth(0);
        javafx.scene.shape.Rectangle clip = new javafx.scene.shape.Rectangle();
        clip.widthProperty().bind(toolBar.widthProperty());
        clip.heightProperty().bind(toolBar.heightProperty());
        toolBar.setClip(clip);
        toolBar.getStyleClass().add("multiview-tool-bar");
        HBox.setHgrow(toolBar, Priority.ALWAYS);
        HBox bar = new HBox(buttons, toolBar);
        bar.getStyleClass().add("multiview-bar");
        bar.setAccessibleRole(AccessibleRole.TOOL_BAR);
        content.getStyleClass().add("multiview-content");
        root.getStyleClass().add("multiview");
        root.setTop(bar);
        root.setCenter(content);
    }

    /**
     * Whether a tab of a file with {@code descriptions} has a bar to pick an element with: more
     * than one, the Source among them. With the Source alone the tab is as it ever was.
     */
    static boolean wanted(List<MultiViewDescription> descriptions) {
        return descriptions.size() > 1 && has(descriptions, SourceElement.ID);
    }

    /** Whether {@code descriptions} has an element of {@code id}. */
    static boolean has(List<MultiViewDescription> descriptions, String id) {
        return descriptions.stream().anyMatch(description -> description.getId().equals(id));
    }

    /**
     * Gives {@code tab}, the tab of {@code document}, the elements of {@code descriptions}: its
     * content from now on is the bar and the element shown.
     *
     * @param first the id of the element to show first, or {@code null} for the first of them;
     *        one that is not there, or cannot be created, gives way to the first that can
     */
    static MultiViewTab install(Tab tab, EditorDocument document, List<MultiViewDescription> descriptions,
            String first) {
        MultiViewTab elements = new MultiViewTab(Objects.requireNonNull(tab), Objects.requireNonNull(document),
                List.copyOf(descriptions));
        tab.getProperties().put(KEY, elements);
        tab.setContent(elements.root);
        elements.selectFirst(first);
        elements.follow();
        return elements;
    }

    /** The elements of {@code tab}, or {@code null} for a tab that has none: any tab but an editor's with several. */
    static MultiViewTab of(Tab tab) {
        return tab == null ? null : (MultiViewTab) tab.getProperties().get(KEY);
    }

    /** Closes the elements of {@code tab}, if it has any, when the tab is closed for good. */
    static void dispose(Tab tab) {
        MultiViewTab elements = of(tab);
        if (elements != null) {
            elements.dispose();
        }
    }

    /** The ids of the elements, in the order of their buttons. */
    List<String> ids() {
        return entries.stream().map(Entry::id).toList();
    }

    /** The id of the element shown, or {@code null} when none could be. */
    String selectedId() {
        return selected == null ? null : selected.id();
    }

    /** Whether the element shown is the Source: the editor of the document, which acts as itself. */
    boolean sourceSelected() {
        return selected != null && selected.stand == null;
    }

    /**
     * What stands for the tab's document while an element other than the Source is shown, or
     * {@code null} while the Source is: the document then stands for itself.
     */
    EditorDocument elementDocument() {
        return elementDocument.get();
    }

    /** {@link #elementDocument()}, as it changes with the element shown. */
    ObservableValue<EditorDocument> elementDocumentProperty() {
        return elementDocument.getReadOnlyProperty();
    }

    /** Whether {@code other} is what stands for the document with one of the elements of this tab. */
    boolean standsFor(EditorDocument other) {
        return other != null && entries.stream().anyMatch(entry -> entry.stand == other);
    }

    /**
     * Shows the element of {@code id}.
     *
     * @return whether it is the one shown by now: not for an id that is not of this tab, nor for
     *         an element that could not be created
     */
    boolean select(String id) {
        for (Entry entry : entries) {
            if (entry.id().equals(id)) {
                return select(entry);
            }
        }
        return false;
    }

    /** Shows the Source: what is done with the editor is done in sight. */
    boolean selectSource() {
        return select(SourceElement.ID);
    }

    /**
     * Shows {@code node} as the editor of the document in the Source, which is created for it
     * if it was not shown yet.
     *
     * @return whether the Source took it: not when it could not be created, or is another's
     */
    boolean presentSource(Node node) {
        for (Entry entry : entries) {
            if (entry.id().equals(SourceElement.ID)) {
                if (entry.element == null && !entry.failed) {
                    create(entry);
                }
                if (entry.element instanceof SourceElement source) {
                    source.present(node);
                    return true;
                }
            }
        }
        return false;
    }

    private void selectFirst(String first) {
        if (first != null && select(first)) {
            return;
        }
        for (Entry entry : entries) {
            if (select(entry)) {
                return;
            }
        }
        syncButtons();
    }

    private boolean select(Entry entry) {
        if (disposed || entry.failed) {
            return false;
        }
        if (selected == entry) {
            syncButtons();
            return true;
        }
        if (entry.element == null && !create(entry)) {
            syncButtons();
            return false;
        }
        Node node;
        Node tools;
        try {
            node = Objects.requireNonNull(entry.element.getNode(), "getNode()");
            tools = entry.element.getToolBar();
        } catch (RuntimeException ex) {
            fail(entry, ex);
            syncButtons();
            return false;
        }
        // The one shown until now is told it is not, before the other takes its place.
        Entry was = selected;
        selected = null;
        if (was != null) {
            refresh();
        }
        selected = entry;
        content.getChildren().setAll(node);
        if (tools == null) {
            toolBar.getChildren().clear();
        } else {
            toolBar.getChildren().setAll(tools);
        }
        elementDocument.set(entry.stand);
        syncButtons();
        refresh();
        // The active component is the tab with the element it shows: told again.
        NbfxTabPane.elementSelected(tab);
        return true;
    }

    private boolean create(Entry entry) {
        MultiViewElement element;
        try {
            element = entry.description.createElement(context);
        } catch (RuntimeException ex) {
            fail(entry, ex);
            return false;
        }
        if (element == null) {
            fail(entry, null);
            return false;
        }
        entry.element = element;
        if (element instanceof SourceElement source) {
            // Its tool bar acts where the keyboard is: on the clone, in the second half of a split.
            source.actOn(() -> EditorSplit.focusedDocumentOf(tab));
        }
        try {
            if (!(element instanceof SourceElement)) {
                // Asks the element for its lookup, which it may fail to give.
                entry.stand = new ElementDocument(document, element);
            }
        } catch (RuntimeException ex) {
            fail(entry, ex);
            return false;
        }
        tell(entry, () -> element.setMultiViewCallback(entry));
        entry.opened = true;
        tell(entry, element::componentOpened);
        return true;
    }

    /**
     * An element that cannot be shown: its button stays, and says so by taking no click. One
     * that was created is let go of here, closed if it was told it is opened: it will never be
     * shown, and what it started as it was opened - a History reads from then on - is not left
     * running, out of sight, for as long as the tab is open.
     */
    private void fail(Entry entry, RuntimeException ex) {
        LOG.log(Level.WARNING, "The element " + entry.id() + " cannot be shown", ex);
        entry.failed = true;
        entry.button.setDisable(true);
        MultiViewElement element = entry.element;
        entry.element = null;
        entry.stand = null;
        if (element != null && entry.opened) {
            entry.opened = false;
            tell(entry, element::componentClosed);
        }
    }

    private void syncButtons() {
        for (Entry entry : entries) {
            entry.button.setSelected(entry == selected);
        }
    }

    /** Follows what makes an element shown or active: its tab selected, in a pane, the active component. */
    private void follow() {
        ActiveComponentContext components = Lookup.getDefault().lookup(ActiveComponentContext.class);
        following = tab.selectedProperty().subscribe(isSelected -> refresh())
                .and(tab.tabPaneProperty().subscribe(pane -> refresh()));
        if (components != null) {
            following = following.and(components.activeComponent().subscribe(component -> refresh()));
        }
    }

    /**
     * Tells the elements what they are by now: the one picked is showing while its tab is the
     * selected one of a pane, and active while that tab is the active component. One that is so
     * no longer is told first.
     */
    private void refresh() {
        if (disposed) {
            return;
        }
        boolean shown = tab.getTabPane() != null && tab.isSelected();
        boolean activated = shown && selected != null && isActiveComponent(selected);
        for (Entry entry : entries) {
            if (entry.active && !(entry == selected && activated)) {
                entry.active = false;
                tell(entry, entry.element::componentDeactivated);
            }
        }
        for (Entry entry : entries) {
            if (entry.showing && !(entry == selected && shown)) {
                entry.showing = false;
                tell(entry, entry.element::componentHidden);
            }
        }
        Entry now = selected;
        if (now != null && now.element != null) {
            if (shown && !now.showing) {
                now.showing = true;
                tell(now, now.element::componentShowing);
            }
            if (activated && !now.active && now == selected) {
                now.active = true;
                tell(now, now.element::componentActivated);
            }
        }
    }

    /** Whether the active component is this tab with {@code entry} shown. */
    private boolean isActiveComponent(Entry entry) {
        ActiveComponentContext components = Lookup.getDefault().lookup(ActiveComponentContext.class);
        ActiveComponent component = components == null ? null : components.activeComponent().getValue();
        if (!(component instanceof ActiveComponent.EditorComponent editor)) {
            return false;
        }
        EditorDocument active = editor.document();
        return entry.stand != null ? active == entry.stand
                : active == document || active == EditorSplit.secondOf(tab);
    }

    private void tell(Entry entry, Runnable what) {
        try {
            what.run();
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "The element " + entry.id() + " failed", ex);
        }
    }

    /** The tab is closed: every element that was created is hidden, and closed, once. */
    private void dispose() {
        if (disposed) {
            return;
        }
        selected = null;
        refresh();
        disposed = true;
        // What stood for the document is the active one no longer, as the document itself is
        // not once it is let go of.
        org.netbeans.api.nbfx.editor.EditorContext editors =
                Lookup.getDefault().lookup(org.netbeans.api.nbfx.editor.EditorContext.class);
        if (editors != null && standsFor(editors.getActiveDocument())) {
            editors.setActiveDocument(null);
        }
        following.unsubscribe();
        for (Entry entry : entries) {
            if (entry.element != null && entry.opened) {
                entry.opened = false;
                tell(entry, entry.element::componentClosed);
            }
        }
        content.getChildren().clear();
        toolBar.getChildren().clear();
        tab.getProperties().remove(KEY);
    }

    /**
     * What stands for the document of a tab while an element other than its Source is shown: the
     * same file, title and unsaved changes, saved as the document is; no editor to act on.
     */
    private static final class ElementDocument implements EditorDocument {

        private final EditorDocument document;
        private final MultiViewElement element;
        private final Lookup lookup;
        private final ReadOnlyBooleanWrapper never = new ReadOnlyBooleanWrapper(this, "never", false);
        private final ObservableValue<CaretInfo> noCaret = new SimpleObjectProperty<>();

        ElementDocument(EditorDocument document, MultiViewElement element) {
            this.document = document;
            this.element = element;
            // What the element adds comes first; then this, as the document that is active; then
            // what the document says of itself but itself - its file.
            this.lookup = new ProxyLookup(element.getLookup(), Lookups.fixed(this),
                    Lookups.exclude(document.getLookup(), EditorDocument.class));
        }

        @Override
        public Lookup getLookup() {
            return lookup;
        }

        @Override
        public FileObject getFileObject() {
            return document.getFileObject();
        }

        @Override
        public Node getNode() {
            return element.getNode();
        }

        @Override
        public String getTitle() {
            return document.getTitle();
        }

        @Override
        public boolean isModified() {
            return document.isModified();
        }

        @Override
        public ReadOnlyBooleanProperty modifiedProperty() {
            return document.modifiedProperty();
        }

        @Override
        public void save() throws IOException {
            document.save();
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
            return never.getReadOnlyProperty();
        }

        @Override
        public ReadOnlyBooleanProperty canRedoProperty() {
            return never.getReadOnlyProperty();
        }

        @Override
        public ReadOnlyBooleanProperty hasSelectionProperty() {
            return never.getReadOnlyProperty();
        }

        @Override
        public ReadOnlyBooleanProperty editableProperty() {
            return never.getReadOnlyProperty();
        }

        @Override
        public ObservableValue<CaretInfo> caretInfoProperty() {
            return noCaret;
        }

        @Override
        public ObservableValue<String> lineSeparatorProperty() {
            return document.lineSeparatorProperty();
        }

        @Override
        public void setLineSeparator(String separator) {
            document.setLineSeparator(separator);
        }

        @Override
        public void requestFocus() {
            element.requestFocus();
        }

        @Override
        public boolean sharesContentWith(EditorDocument other) {
            return other == this || document.sharesContentWith(other);
        }
    }
}
