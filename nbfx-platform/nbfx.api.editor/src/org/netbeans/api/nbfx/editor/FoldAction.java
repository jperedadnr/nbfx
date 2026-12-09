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
package org.netbeans.api.nbfx.editor;

/** What the View menu's code fold actions ask of an editor document; see {@link EditorDocument#runFoldAction}. */
public enum FoldAction {
    /** Collapses the innermost fold the caret is in. */
    COLLAPSE_FOLD,
    /** Expands the fold on the caret's line. */
    EXPAND_FOLD,
    /**
     * Collapses every fold, but for the outermost blocks that hold other folds (the body of a
     * top-level class, the root element), which would leave nothing to read.
     */
    COLLAPSE_ALL,
    /** Expands every fold. */
    EXPAND_ALL
}
