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
package org.netbeans.modules.nbfx.ide.diff;

import java.util.Objects;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;

/**
 * A diff to show as part of another view - below the commits of a history, say - where
 * {@link DiffView} opens one in a tab of its own. It shows the two sides it is given, side by
 * side or as a unified diff on the tab the last diff was left on, and has no buttons: who shows
 * it has its own for the next and the previous difference, and says the summary where it wants.
 * <p>
 * The left side is only shown. The right one may be {@linkplain DiffSource#isEditable() edited}:
 * it is then typed in, and its blocks put back as on the left - each by the arrow beside it, all
 * by {@link #revertAll()} - in an editor of its file, which shares what it holds with the other
 * editors of the file. There is no tab here to save it with: it is for who shows the panel to
 * have that file saved, as the editor tab of the file does. Must be made and used on the JavaFX
 * Application Thread, and {@linkplain #dispose() disposed of} with the view it is part of.
 */
public final class DiffPanel {

    private final StackPane root = new StackPane();
    private final Label placeholder = new Label();
    private final ReadOnlyBooleanWrapper canNext = new ReadOnlyBooleanWrapper(this, "canNext");
    private final ReadOnlyBooleanWrapper canPrevious = new ReadOnlyBooleanWrapper(this, "canPrevious");
    private final ReadOnlyStringWrapper summary = new ReadOnlyStringWrapper(this, "summary", "");
    private final ReadOnlyBooleanWrapper canRevertAll = new ReadOnlyBooleanWrapper(this, "canRevertAll");
    private DiffPane pane;
    /** What the diff shown is of, while one is shown. */
    private DiffPair shown;
    private boolean disposed;

    /** A panel that shows nothing yet. */
    public DiffPanel() {
        root.getStyleClass().add("diff-panel");
        root.getStylesheets().add(Objects.requireNonNull(DiffPanel.class.getResource("diff.css")).toExternalForm());
        placeholder.getStyleClass().add("diff-placeholder");
        placeholder.setWrapText(true);
        // What is said in place of a diff is the caller's words, and may be those of a file.
        placeholder.setMnemonicParsing(false);
        root.getChildren().add(placeholder);
        say(null);
    }

    /** The node to put in the view. */
    public Node getNode() {
        return root;
    }

    /**
     * Shows the diff of {@code pair} in place of what was shown. The texts are compared off the
     * FX thread: {@link #summaryProperty()} says so until they are. A pair that is the one shown
     * already is left as it is, at the difference and the place it is scrolled to.
     *
     * @throws IllegalArgumentException for a left side that is edited
     */
    public void show(DiffPair pair) {
        Objects.requireNonNull(pair, "pair");
        if (pair.left().isEditable()) {
            throw new IllegalArgumentException("the left side shown here is not edited");
        }
        if (disposed || pane != null && pair.equals(shown)) {
            return;
        }
        release();
        say(null);
        shown = pair;
        pane = new DiffPane(pair.left(), pair.right(), pair.note(), false);
        // On the tab the last diff was left on, here or in a diff of its own.
        DiffSettings.attach(pane);
        canNext.bind(pane.nextButton().disableProperty().not());
        canPrevious.bind(pane.previousButton().disableProperty().not());
        summary.bind(pane.summaryProperty());
        canRevertAll.bind(pane.revertAllButton().disableProperty().not());
        root.getChildren().add(pane);
    }

    /**
     * Makes the right side the text of the left one, once the user said so, when the right side
     * is edited here and the two differ; see {@link #canRevertAllProperty()}.
     */
    public void revertAll() {
        if (pane != null && canRevertAll.get()) {
            pane.revertAll();
        }
    }

    /** Whether the right side is edited here and has blocks to put back as on the left. */
    public ReadOnlyBooleanProperty canRevertAllProperty() {
        return canRevertAll.getReadOnlyProperty();
    }

    /** The icon of what reverts all the blocks, for the button of who shows the panel; a new one each time. */
    public static Node revertAllIcon() {
        // Drawn by the style sheet of the diff, which a bar outside the panel does not have:
        // brought with the icon.
        StackPane icon = new StackPane(DiffIcons.revertAll());
        icon.getStylesheets().add(Objects.requireNonNull(DiffPanel.class.getResource("diff.css")).toExternalForm());
        return icon;
    }

    /** What the button that reverts all the blocks says of itself. */
    public static String revertAllText() {
        return org.openide.util.NbBundle.getMessage(DiffPanel.class, "Diff.revertAll");
    }

    /**
     * Shows {@code message} in place of a diff: that one is on its way, that there is none to
     * show, or why. {@code null} shows nothing at all.
     */
    public void showMessage(String message) {
        if (disposed) {
            return;
        }
        release();
        say(message);
    }

    /**
     * Says {@code message} in place of a diff, or nothing for {@code null}: the label is then
     * neither shown nor counted for the size of the panel, whatever it said before.
     */
    private void say(String message) {
        placeholder.setText(message == null ? "" : message);
        placeholder.setVisible(message != null);
        placeholder.setManaged(message != null);
    }

    /** Goes to the next difference of the diff shown, if there is one. */
    public void next() {
        if (pane != null && canNext.get()) {
            pane.nextButton().fire();
        }
    }

    /** Goes to the previous difference of the diff shown, if there is one. */
    public void previous() {
        if (pane != null && canPrevious.get()) {
            pane.previousButton().fire();
        }
    }

    /** Whether there is a difference after the one the diff shown is at. */
    public ReadOnlyBooleanProperty canNextProperty() {
        return canNext.getReadOnlyProperty();
    }

    /** Whether there is a difference before the one the diff shown is at. */
    public ReadOnlyBooleanProperty canPreviousProperty() {
        return canPrevious.getReadOnlyProperty();
    }

    /**
     * What there is to say of the diff shown - how many differences, that the texts are the
     * same, that they are being compared; empty while no diff is shown.
     */
    public ReadOnlyStringProperty summaryProperty() {
        return summary.getReadOnlyProperty();
    }

    /** Gives the keyboard to the text compared to, so that the keys scroll the diff. */
    public void requestFocus() {
        if (pane != null) {
            pane.focusEditor();
        } else {
            root.requestFocus();
        }
    }

    /** Releases the diff shown and its editors. Nothing is shown afterwards. */
    public void dispose() {
        release();
        say(null);
        disposed = true;
    }

    /** The diff shown, or {@code null}; for tests. */
    DiffPane pane() {
        return pane;
    }

    /** What is said in place of a diff; for tests. */
    String message() {
        return placeholder.isVisible() ? placeholder.getText() : null;
    }

    private void release() {
        canNext.unbind();
        canNext.set(false);
        canPrevious.unbind();
        canPrevious.set(false);
        summary.unbind();
        summary.set("");
        canRevertAll.unbind();
        canRevertAll.set(false);
        shown = null;
        if (pane != null) {
            root.getChildren().remove(pane);
            DiffPane gone = pane;
            pane = null;
            gone.dispose();
        }
    }
}
