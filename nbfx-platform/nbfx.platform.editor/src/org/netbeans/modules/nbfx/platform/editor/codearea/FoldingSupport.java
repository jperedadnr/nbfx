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
import javafx.util.Subscription;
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
 * <li>expands the folds that would hide the caret when something puts it in a hidden line (Go to
 *     Line, a search match, a declaration, an error);</li>
 * <li>expands the collapsed ranges that an edit left without a fold (their brace was deleted),
 *     which the control would keep hidden with no toggle to bring them back;</li>
 * <li>runs the {@link FoldAction}s of the menu;</li>
 * <li>remembers the collapsed folds of the file, and collapses them again when it is opened.</li>
 * </ul>
 * The state of the control is reached through {@link FoldAccess}.
 */
final class FoldingSupport {

    private final CodeArea area;
    private final FoldingCodeTextModel model;
    private final FileObject file;
    /** Whether the collapsed folds of this view are the ones remembered for the file. */
    private final boolean remember;

    private final StyledTextModel.Listener editListener = this::onChange;
    private final EventHandler<MouseEvent> toggleClicked = this::onMouseClicked;
    private Subscription subscription;
    private boolean pruning;
    private boolean disposed;

    FoldingSupport(CodeArea area, FoldingCodeTextModel model, FileObject file, boolean remember) {
        this.area = area;
        this.model = model;
        this.file = file;
        this.remember = remember;
    }

    /** Starts following the area; the collapsed folds remembered for the file are restored once it has a skin. */
    void install() {
        subscription = area.caretPositionProperty().subscribe(this::reveal)
                .and(area.anchorPositionProperty().subscribe(this::reveal));
        model.addListener(editListener);
        area.addEventFilter(MouseEvent.MOUSE_CLICKED, toggleClicked);
        if (remember) {
            RestoreViewSupport.whenSkinned(area, this::restore);
        }
    }

    void dispose() {
        disposed = true;
        if (subscription != null) {
            subscription.unsubscribe();
        }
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
            if (range != null && region.contains(line) && offered(range) && !FoldAccess.isCollapsed(area, range)) {
                innermost = range;
            }
        }
        if (innermost == null) {
            return false;
        }
        // the caret goes to the header, where the next Expand Fold finds it
        area.select(area.getParagraphEnd(innermost.start()));
        return FoldAccess.setCollapsed(area, innermost, true);
    }

    /** The collapsed fold the caret's line is the header of. */
    private boolean expandAtCaret() {
        int line = caretLine();
        for (FoldRange range : FoldAccess.collapsed(area)) {
            if (range.start() == line) {
                return FoldAccess.setCollapsed(area, range, false);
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
            changed |= FoldAccess.setCollapsed(area, range, true);
        }
        return changed;
    }

    private boolean expandAll() {
        boolean changed = false;
        for (FoldRange range : FoldAccess.collapsed(area)) {
            changed |= FoldAccess.setCollapsed(area, range, false);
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

    /** Expands every fold that hides {@code position}: the caret is never left where it cannot be seen. */
    private void reveal(TextPos position) {
        if (position == null || pruning) {
            return;
        }
        boolean changed = false;
        FoldRange hiding;
        while ((hiding = FoldAccess.hiding(area, position.index())) != null) {
            if (!FoldAccess.setCollapsed(area, hiding, false)) {
                break;
            }
            changed = true;
        }
        if (changed) {
            save();
        }
    }

    private void onChange(ContentChange change) {
        if (change.isEdit()) {
            // after the control has moved its ranges with the edit, and the decorator has the new text
            Platform.runLater(this::prune);
        }
    }

    /** Expands the collapsed ranges that are no longer folds of the text. */
    private void prune() {
        if (disposed) {
            return;
        }
        List<FoldRange> collapsed = FoldAccess.collapsed(area);
        if (!collapsed.isEmpty()) {
            List<FoldRange> folds = model.allFoldRanges();
            pruning = true;
            try {
                for (FoldRange range : collapsed) {
                    if (!folds.contains(range)) {
                        FoldAccess.setCollapsed(area, range, false);
                    }
                }
            } finally {
                pruning = false;
            }
        }
        save();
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
                FoldAccess.setCollapsed(area, range, true);
            }
        }
        reveal(area.getCaretPosition());
    }

    private void save() {
        if (remember && !disposed && area.getSkin() != null) {
            FoldStateRegistry.save(file, FoldAccess.collapsed(area));
        }
    }
}
