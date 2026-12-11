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

import com.sun.jfx.incubator.scene.control.richtext.RichTextAreaSkinHelper;
import com.sun.jfx.incubator.scene.control.richtext.VFlow;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import jfx.incubator.scene.control.richtext.CodeArea;
import jfx.incubator.scene.control.richtext.model.FoldRange;

/**
 * What the code area's folding does not offer yet as API, reached through the private state of its
 * skin: which ranges a view has collapsed, and collapsing or expanding one from code.
 * <p>
 * <b>Exploratory.</b> The OpenJFX change under review (code folding in {@code CodeArea}) keeps the
 * collapsed ranges in {@code VFlow.foldController.collapsed} and changes them only on a click of a
 * gutter toggle. Everything here is a request for public API on that change; each method says
 * which. Nothing here works before the area has a skin, and it all degrades to "nothing folded"
 * should the fields be renamed.
 */
final class FoldAccess {

    private static final Logger LOG = Logger.getLogger(FoldAccess.class.getName());

    private static Field controllerField;
    private static Field collapsedField;
    private static boolean broken;

    private FoldAccess() {
    }

    /**
     * The ranges {@code area} has collapsed, by start. Wanted:
     * {@code ObservableList<FoldRange> CodeArea.getCollapsedRanges()} (read-only, observable).
     */
    static List<FoldRange> collapsed(CodeArea area) {
        List<FoldRange> list = list(area, false);
        return list == null ? List.of() : List.copyOf(list);
    }

    /** Whether {@code range} is collapsed in {@code area}. Wanted: {@code CodeArea.isCollapsed(FoldRange)}. */
    static boolean isCollapsed(CodeArea area, FoldRange range) {
        List<FoldRange> list = list(area, false);
        return list != null && list.contains(range);
    }

    /**
     * The collapsed range that hides paragraph {@code index} (not the one {@code index} is the
     * header of), or {@code null}. Wanted: {@code CodeArea.isParagraphHidden(int)} or the like.
     */
    static FoldRange hiding(CodeArea area, int index) {
        List<FoldRange> list = list(area, false);
        if (list != null) {
            for (FoldRange range : list) {
                if (index > range.start() && index <= range.end()) {
                    return range;
                }
            }
        }
        return null;
    }

    /**
     * Collapses or expands {@code range}; {@code true} when that changed anything. As a click on
     * the toggle does it: the selection is moved out of a range being collapsed. Wanted:
     * {@code CodeArea.setCollapsed(FoldRange, boolean)} / {@code collapse} / {@code expand}.
     */
    static boolean setCollapsed(CodeArea area, FoldRange range, boolean collapse) {
        List<FoldRange> list = list(area, true);
        if (list == null || list.contains(range) == collapse) {
            return false;
        }
        VFlow flow = RichTextAreaSkinHelper.getVFlow(area);
        if (collapse) {
            flow.checkSelection_CodeArea(range, false);
            list.add(range);
            list.sort(Comparator.comparingInt(FoldRange::start).thenComparing(Comparator.comparingInt(FoldRange::end).reversed()));
        } else {
            list.remove(range);
        }
        flow.invalidateLayout();
        return true;
    }

    /** The controller's own list, created on demand when {@code create}; {@code null} when unreachable. */
    @SuppressWarnings("unchecked")
    private static List<FoldRange> list(CodeArea area, boolean create) {
        if (broken || area == null || !area.isFoldingEnabled()) {
            return null;
        }
        try {
            VFlow flow = RichTextAreaSkinHelper.getVFlow(area);
            if (flow == null) {
                return null;
            }
            if (controllerField == null) {
                Field controller = VFlow.class.getDeclaredField("foldController");
                controller.setAccessible(true);
                Field collapsed = controller.getType().getDeclaredField("collapsed");
                collapsed.setAccessible(true);
                collapsedField = collapsed;
                controllerField = controller;
            }
            Object controller = controllerField.get(flow);
            if (controller == null) {
                return null;
            }
            List<FoldRange> list = (List<FoldRange>) collapsedField.get(controller);
            if (list == null && create) {
                list = new ArrayList<>();
                collapsedField.set(controller, list);
            }
            return list;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            broken = true;
            LOG.log(Level.WARNING, "The code area's folding state cannot be reached; folding from code is off", ex);
            return null;
        }
    }
}
