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
package org.netbeans.api.nbfx.icons;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;

/**
 * The tool bar and tree glyphs the result views share - Find Usages, Find in Projects - copied
 * from NetBeans (Apache 2.0): refresh, stop, previous / next match, expand / collapse all, the
 * logical / physical view pair, the preview toggle, the "edit parameters" pencil, the plain
 * folder, and those of the editor tool bar - find selection / previous / next, toggle highlight
 * search, shift line left / right, comment / uncomment. Each is a 16 pixel PNG in this package; {@link #view(String)} gives a fresh node, as a
 * scene graph node has one parent.
 */
public final class ToolIcons {

    public static final String REFRESH = "refresh";
    public static final String STOP = "stop";
    public static final String PREVIOUS_MATCH = "prevmatch";
    public static final String NEXT_MATCH = "nextmatch";
    public static final String EXPAND_TREE = "expandTree";
    public static final String COLLAPSE_TREE = "collapseTree";
    public static final String LOGICAL_VIEW = "logical_view";
    public static final String FILE_VIEW = "file_view";
    public static final String PREVIEW = "preview";
    public static final String EDIT_PARAMETERS = "edit_parameters";
    public static final String FOLDER = "defaultFolder";
    /** The editor tool bar glyphs: what finds, what shifts lines, and what comments them. @since 1.11 */
    public static final String FIND_SELECTION = "find_selection";
    /** @since 1.11 */
    public static final String FIND_PREVIOUS = "find_previous";
    /** @since 1.11 */
    public static final String FIND_NEXT = "find_next";
    /** @since 1.11 */
    public static final String TOGGLE_HIGHLIGHT = "toggle_highlight";
    /** @since 1.11 */
    public static final String SHIFT_LINE_LEFT = "shift_line_left";
    /** @since 1.11 */
    public static final String SHIFT_LINE_RIGHT = "shift_line_right";
    /** @since 1.11 */
    public static final String COMMENT = "comment";
    /** @since 1.11 */
    public static final String UNCOMMENT = "uncomment";

    /** Edge length, in pixels, the icons are designed for. */
    public static final double SIZE = 16;

    private static final Map<String, Image> CACHE = new ConcurrentHashMap<>();

    private ToolIcons() {
    }

    /**
     * The (cached) image of the shared icon {@code name}.
     *
     * @throws NullPointerException for a name that is not a shared icon
     */
    public static Image image(String name) {
        return CACHE.computeIfAbsent(name, ToolIcons::load);
    }

    /** A {@link #SIZE}-pixel view of the shared icon {@code name}. */
    public static ImageView view(String name) {
        ImageView view = new ImageView(image(name));
        view.setFitWidth(SIZE);
        view.setFitHeight(SIZE);
        view.setPreserveRatio(true);
        return view;
    }

    private static Image load(String name) {
        return new Image(Objects.requireNonNull(ToolIcons.class.getResource(name + ".png"),
                () -> "Missing shared icon " + name).toExternalForm());
    }
}
