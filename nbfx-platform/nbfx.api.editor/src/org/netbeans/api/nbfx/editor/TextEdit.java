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

/**
 * An edit of the text of a document at its caret or on its selection, that a command asks of
 * {@link EditorDocument#edit(TextEdit)}. Those of whole lines act on the lines the selection
 * reaches into, or on the line of the caret.
 *
 * @since 1.21
 */
public enum TextEdit {

    /** Deletes the lines, with their line break. */
    DELETE_LINE,

    /** Moves the lines above the line before them. */
    MOVE_LINES_UP,

    /** Moves the lines below the line after them. */
    MOVE_LINES_DOWN,

    /** Copies the lines above themselves: the selection stays in the upper copy. */
    COPY_LINES_UP,

    /** Copies the lines below themselves: the selection goes to the lower copy. */
    COPY_LINES_DOWN,

    /** Starts a line after that of the caret, indented as it is, wherever the caret is in it. */
    START_NEW_LINE,

    /** Breaks the line at the caret, which stays before the break. */
    SPLIT_LINE,

    /** Swaps the character after the caret with the one after it. */
    TRANSPOSE_LETTERS,

    /** Makes the selection, or the character after the caret, upper case. */
    TO_UPPER_CASE,

    /** Makes the selection, or the character after the caret, lower case. */
    TO_LOWER_CASE,

    /** Makes each upper case letter of the selection, or the character after the caret, lower case, and each lower case one upper case. */
    SWITCH_CASE,

    /** Selects the identifier at the caret. It is no change of the text: a text that takes no edits has it too. */
    SELECT_IDENTIFIER
}
