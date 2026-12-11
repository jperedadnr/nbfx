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

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Registers a {@link MultiViewElement}: the editor tabs of the files of the given MIME types then
 * have it among their views. The nbfx counterpart of NetBeans'
 * {@code @MultiViewElement.Registration}.
 * <p>
 * The annotated class must be public, must implement {@link MultiViewElement} and must have a
 * public constructor that takes an {@link org.openide.util.Lookup} - the context of the tab, see
 * {@link MultiViewDescription#createElement} - or a public constructor that takes nothing. It is
 * published in the generated layer under {@code NbFx/MultiViews/<mimeType>/<id>.instance}, with
 * its metadata; the tab creates it when it is first shown.
 * <p>
 * A tab shows the bar that picks an element when more than one is registered for its file.
 *
 * @since 1.7
 */
@Retention(RetentionPolicy.SOURCE)
@Target(ElementType.TYPE)
public @interface MultiViewElementRegistration {

    /**
     * The MIME types whose tabs have this element, such as {@code "text/x-java"}; the empty string
     * for the tabs of every file. At least one is required. A type with a suffix,
     * {@code "text/x-fxml+xml"}, also has the elements of its base, {@code "text/xml"}.
     */
    String[] mimeType();

    /**
     * What tells this element from the others of a tab, and what a tab is saved with to show the
     * same element again: letters, digits, {@code _}, {@code .} and {@code -}. Defaults to the
     * binary name of the annotated class.
     */
    String id() default "";

    /** What the button of the element reads; may be a {@code #key} bundle reference. */
    String displayName();

    /** The icon of the element, as the path of a resource in the module, or the empty string for none. */
    String iconBase() default "";

    /**
     * The position of the element among those of a tab: the lowest is first, and is the one a tab
     * shows when it is opened.
     */
    int position() default Integer.MAX_VALUE;
}
