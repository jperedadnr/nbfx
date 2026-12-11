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
package org.netbeans.spi.nbfx.multiview;

import org.openide.util.Lookup;

/**
 * What an editor tab knows of one of its elements before it is created: what its button reads and
 * how to make it. The nbfx counterpart of NetBeans' {@code MultiViewDescription}.
 * <p>
 * The descriptions of the elements declared with {@link MultiViewElementRegistration} are given by
 * {@link org.netbeans.api.nbfx.multiview.MultiViews}; an editor area may be handed others. The
 * methods that describe are safe on any thread; {@link #createElement(Lookup)} is called on the
 * JavaFX Application Thread.
 *
 * @since 1.7
 */
public interface MultiViewDescription {

    /**
     * What tells this element from the others of a tab, and what a tab is saved with to show the
     * same element when it is opened again: stable from one session to the next.
     *
     * @return the id of the element, never {@code null}
     */
    String getId();

    /**
     * What the button of the element reads, in the language of the user.
     *
     * @return the display name, never {@code null}
     */
    String getDisplayName();

    /**
     * The icon of the element, as the path of a resource - {@code org/example/history.png} - or
     * the empty string for none.
     *
     * @return the icon resource, never {@code null}
     */
    default String getIconBase() {
        return "";
    }

    /**
     * Creates the element for one tab. The context is what the tab is of: the
     * {@link org.openide.filesystems.FileObject} it shows and, where it has one, the
     * {@link org.netbeans.api.nbfx.editor.EditorDocument} that edits it - the text every element
     * of the tab is a view of. An element reads from it what it needs and keeps it as long as it
     * lives; the tab outlives its elements.
     *
     * @param context the context of the tab, never {@code null}
     * @return a new element, or {@code null} when none can be made: the tab then shows the others
     */
    MultiViewElement createElement(Lookup context);
}
