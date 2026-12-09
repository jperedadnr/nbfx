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
package org.netbeans.modules.nbfx.platform.editor.codearea;

import java.util.ArrayList;
import java.util.List;
import javafx.application.Platform;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.input.MouseEvent;
import jfx.incubator.scene.control.richtext.CodeArea;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.ContentChange;
import jfx.incubator.scene.control.richtext.model.FoldRange;
import jfx.incubator.scene.control.richtext.model.StyledTextModel;
import org.netbeans.api.nbfx.editor.FoldAction;
import org.netbeans.api.nbfx.editor.FoldRegion;
import org.openide.filesystems.FileObject;

/**
 * What an editor adds to the code area's own folding (the gutter toggles and the collapsed look,
 * which are the control's): the folds are those of the {@link FoldingCodeTextModel}, and this
 * class
 * <ul>
 * <li>runs the {@link FoldAction}s of the menu;</li>
 * <li>remembers the collapsed folds of the file, and collapses them again when it is opened.</li>
 * </ul>
 * The control tells nobody when a fold is collapsed or expanded, so the state is saved after what
 * can change it: a click on a toggle, an edit, an action.
 */
final class FoldingSupport {

    private final CodeArea area;
    private final FoldingCodeTextModel model;
    private final FileObject file;
    /** Whether the collapsed folds of this view are the ones remembered for the file. */
    private final boolean remember;

    private final StyledTextModel.Listener editListener = this::onChange;
    private final EventHandler<MouseEvent> toggleClicked = this::onMouseClicked;
    private boolean disposed;

    FoldingSupport(CodeArea area, FoldingCodeTextModel model, FileObject file, boolean remember) {
        this.area = area;
        this.model = model;
        this.file = file;
        this.remember = remember;
    }

    /** Starts following the area; the collapsed folds remembered for the file are restored once it has a skin. */
    void install() {
        model.addListener(editListener);
        area.addEventFilter(MouseEvent.MOUSE_CLICKED, toggleClicked);
        if (remember) {
            RestoreViewSupport.whenSkinned(area, this::restore);
        }
    }

    void dispose() {
        disposed = true;
        model.removeListener(editListener);
        area.removeEventFilter(MouseEvent.MOUSE_CLICKED, toggleClicked);
    }

    /** Runs {@code action}; whether it collapsed or expanded anything. */
    boolean run(FoldAction action) {
        boolean changed = switch (action) {
            case COLLAPSE_FOLD -> collapseAtCaret();
            case EXPAND_FOLD -> expandAtCaret();
            case COLLAPSE_ALL -> collapseAll();
            case EXPAND_ALL -> expandAll();
        };
        if (changed) {
            save();
        }
        return changed;
    }

    // --- actions ---------------------------------------------------------------------------------

    private int caretLine() {
        TextPos caret = area.getCaretPosition();
        return caret == null ? -1 : caret.index();
    }

    /** The innermost expanded fold around the caret: its header, its hidden lines or its closing line. */
    private boolean collapseAtCaret() {
        int line = caretLine();
        FoldRange innermost = null;
        for (FoldRegion region : model.foldRegions()) {
            FoldRange range = FoldingCodeTextModel.toRange(region);
            if (range != null && region.contains(line) && offered(range) && !area.getCollapsedRanges().contains(range)) {
                innermost = range;
            }
        }
        if (innermost == null) {
            return false;
        }
        // the caret goes to the header, where the next Expand Fold finds it
        area.select(area.getParagraphEnd(innermost.start()));
        return area.setFolded(innermost, true);
    }

    /** The collapsed fold the caret's line is the header of. */
    private boolean expandAtCaret() {
        int line = caretLine();
        for (FoldRange range : area.getCollapsedRanges()) {
            if (range.start() == line) {
                return area.setFolded(range, false);
            }
        }
        return false;
    }

    private boolean collapseAll() {
        List<FoldRegion> regions = model.foldRegions();
        boolean changed = false;
        for (FoldRegion region : regions) {
            FoldRange range = FoldingCodeTextModel.toRange(region);
            if (range == null || !offered(range) || isOuterContainer(region, regions)) {
                continue;
            }
            changed |= area.setFolded(range, true);
        }
        return changed;
    }

    private boolean expandAll() {
        boolean changed = false;
        for (FoldRange range : area.getCollapsedRanges()) {
            changed |= area.setFolded(range, false);
        }
        return changed;
    }

    /** Whether {@code range} is one the model gives the control a toggle for (one fold per header line). */
    private boolean offered(FoldRange range) {
        return model.getFoldRanges(range.start(), range.start()).contains(range);
    }

    /** A block or element that no other one is around and that has folds inside: the body of a top-level class. */
    private static boolean isOuterContainer(FoldRegion region, List<FoldRegion> regions) {
        if (!region.type().closesOnLastLine()) {
            return false;
        }
        boolean holdsFolds = false;
        for (FoldRegion other : regions) {
            if (other.equals(region)) {
                continue;
            }
            if (other.type().closesOnLastLine() && other.startLine() <= region.startLine() && other.endLine() >= region.endLine()) {
                return false;
            }
            holdsFolds |= other.startLine() >= region.startLine() && other.endLine() <= region.endLine();
        }
        return holdsFolds;
    }

    // --- following the control --------------------------------------------------------------------

    private void onChange(ContentChange change) {
        if (change.isEdit()) {
            // the control moves its collapsed ranges with the lines added or removed, and drops
            // those the edit left without a fold: remember them as they are after it
            Platform.runLater(this::save);
        }
    }

    /** A click on a gutter toggle changes what is collapsed, and the control does not tell: save after it. */
    private void onMouseClicked(MouseEvent event) {
        if (event.getTarget() instanceof Node node) {
            for (Node n = node; n != null && n != area; n = n.getParent()) {
                if (n.getStyleClass().contains("fold-toggle-outer")) {
                    Platform.runLater(this::save);
                    return;
                }
            }
        }
    }

    // --- remembered state --------------------------------------------------------------------------

    private void restore() {
        if (disposed) {
            return;
        }
        List<FoldRange> folds = model.allFoldRanges();
        List<FoldRange> saved = new ArrayList<>(FoldStateRegistry.load(file));
        for (FoldRange range : saved) {
            // only what is still a fold as it was: the file may have changed since
            if (folds.contains(range)) {
                area.setFolded(range, true);
            }
        }
    }

    private void save() {
        if (remember && !disposed && area.getSkin() != null) {
            FoldStateRegistry.save(file, area.getCollapsedRanges());
        }
    }
}
