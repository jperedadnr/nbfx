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

import javafx.scene.Node;
import org.openide.util.Lookup;

/**
 * One of the views an editor tab has of what it shows: its source, its history, how it looks. The
 * tab shows one of them at a time, picked from a bar of buttons, one for each - the nbfx
 * counterpart of NetBeans' {@code MultiViewElement}.
 * <p>
 * An element is declared with {@link MultiViewElementRegistration}, for the MIME types whose tabs
 * have it. It is created when it is first shown, not with the tab: a tab whose History is never
 * looked at never reads one. Its class has a public constructor that takes a {@link Lookup} - the
 * context of the tab, see {@link MultiViewDescription#createElement(Lookup)} - or one that takes
 * nothing.
 * <p>
 * <b>Lifecycle.</b> The tab calls {@link #setMultiViewCallback} right after it creates the
 * element, then {@link #componentOpened()} once. Each time the element becomes the one shown,
 * {@link #componentShowing()}; when another takes its place or the tab is no longer the selected
 * one of its pane, {@link #componentHidden()}. While it is the one shown and its tab is the active
 * component of the application, it is between {@link #componentActivated()} and
 * {@link #componentDeactivated()}. {@link #componentClosed()} is called once, when the tab is
 * closed, after the element is hidden: it releases there what it holds. An element is not used
 * again after that.
 * <p>
 * <b>Thread.</b> Every method is called on the JavaFX Application Thread. What takes time - reading
 * a history - is the element's to do elsewhere.
 * <p>
 * <b>Ownership.</b> The element owns its nodes; the tab places them and takes them out. What an
 * element subscribes to it lets go of in {@link #componentClosed()}.
 *
 * @since 1.7
 */
public interface MultiViewElement extends Lookup.Provider {

    /**
     * What the tab shows while this element is the selected one. Asked for every time the element
     * is shown: the same node each time, and quick to give.
     *
     * @return the content of the element, never {@code null}
     */
    Node getNode();

    /**
     * The controls of this element, shown beside the buttons that pick the element while this one
     * is selected: the same node each time. {@code null}, the default, for an element with none.
     *
     * @return the tool bar content of the element, or {@code null}
     */
    default Node getToolBar() {
        return null;
    }

    /**
     * What this element adds to the context of the tab while it is the selected one: the tab's
     * lookup, which is the global action context while the tab is active, follows the element
     * shown. Empty by default: the context is then that of the tab alone - its document and file.
     *
     * @return the lookup of the element, never {@code null}; the same one on every call
     */
    @Override
    default Lookup getLookup() {
        return Lookup.EMPTY;
    }

    /**
     * Called once, before the element is shown for the first time. Does nothing by default.
     */
    default void componentOpened() {
    }

    /**
     * Called once when the tab is closed, if {@link #componentOpened()} was: what the element
     * holds - what it reads, what it listens to - is released here. Called earlier, and once
     * too, for an element the tab gives up: one whose {@link #getNode()}, {@link #getToolBar()}
     * or {@link #getLookup()} throws, or that has no node. Does nothing by default.
     */
    default void componentClosed() {
    }

    /**
     * Called when this element is about to be shown: it was picked, or its tab became the selected
     * one of its pane with this element picked. Does nothing by default.
     */
    default void componentShowing() {
    }

    /**
     * Called when this element is no longer shown: another was picked, or another tab of the pane
     * was selected. Does nothing by default.
     */
    default void componentHidden() {
    }

    /**
     * Called when this element is the one shown and its tab becomes the active component of the
     * application. Does nothing by default.
     */
    default void componentActivated() {
    }

    /**
     * Called when this element is no longer the one shown of the active component: another element
     * was picked, or another tab or view became active. Does nothing by default.
     */
    default void componentDeactivated() {
    }

    /**
     * Hands over the way back to the tab: with it the element asks to be the one shown. Called
     * once, right after the element is created and before {@link #componentOpened()}. Does
     * nothing by default: an element that never asks keeps none.
     *
     * @param callback the callback of this element in its tab, never {@code null}
     */
    default void setMultiViewCallback(MultiViewElementCallback callback) {
    }

    /**
     * Moves the keyboard focus into the element, when its tab is asked to take it: to the control
     * a user would start with. By default the focus is asked for {@link #getNode()}.
     */
    default void requestFocus() {
        getNode().requestFocus();
    }
}
