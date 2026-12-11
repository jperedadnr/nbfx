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

/**
 * The way from a {@link MultiViewElement} back to the tab it is an element of, handed to it with
 * {@link MultiViewElement#setMultiViewCallback}. The nbfx counterpart of NetBeans'
 * {@code MultiViewElementCallback}.
 * <p>
 * Implemented by the editor area that hosts the elements, never by an element or a plugin: methods
 * may be added to it. Called on the JavaFX Application Thread.
 *
 * @since 1.7
 */
public interface MultiViewElementCallback {

    /**
     * Makes the element the one its tab shows, brings the tab to the front and gives the element
     * the keyboard focus.
     */
    void requestActive();

    /**
     * Makes the element the one its tab shows, without bringing the tab to the front or moving
     * the keyboard focus.
     */
    void requestVisible();

    /**
     * Whether the element is the one its tab shows by now.
     *
     * @return whether it is the selected element of its tab
     */
    boolean isSelectedElement();
}
