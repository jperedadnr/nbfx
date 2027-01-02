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
package org.netbeans.modules.nbfx.platform.terminal;

import javafx.scene.input.KeyCode;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** What the keys of a terminal send, as xterm sends it. */
public class KeyEncoderTest {

    private static final String ESC = "\u001B";

    private static String pressed(KeyCode code, boolean shift, boolean alt, boolean control) {
        return KeyEncoder.pressed(code, shift, alt, control, false, false);
    }

    @Test
    public void theArrowsSendTheirSequenceAsAShellOrAnApplicationReadsIt() {
        assertEquals(ESC + "[A", pressed(KeyCode.UP, false, false, false));
        assertEquals(ESC + "[B", pressed(KeyCode.DOWN, false, false, false));
        assertEquals(ESC + "[C", pressed(KeyCode.RIGHT, false, false, false));
        assertEquals(ESC + "[D", pressed(KeyCode.LEFT, false, false, false));
        assertEquals(ESC + "[H", pressed(KeyCode.HOME, false, false, false));
        assertEquals(ESC + "[F", pressed(KeyCode.END, false, false, false));
        assertEquals(ESC + "OA", KeyEncoder.pressed(KeyCode.UP, false, false, false, true, false));
        assertEquals(ESC + "OF", KeyEncoder.pressed(KeyCode.END, false, false, false, true, false));
        // With a modifier the sequence says which, in either mode.
        assertEquals(ESC + "[1;2A", pressed(KeyCode.UP, true, false, false));
        assertEquals(ESC + "[1;5C", KeyEncoder.pressed(KeyCode.RIGHT, false, false, true, true, false));
        assertEquals(ESC + "[1;8D", pressed(KeyCode.LEFT, true, true, true));
    }

    @Test
    public void theEditingAndFunctionKeysSendTheirSequence() {
        assertEquals(ESC + "[2~", pressed(KeyCode.INSERT, false, false, false));
        assertEquals(ESC + "[3~", pressed(KeyCode.DELETE, false, false, false));
        assertEquals(ESC + "[5~", pressed(KeyCode.PAGE_UP, false, false, false));
        assertEquals(ESC + "[6;2~", pressed(KeyCode.PAGE_DOWN, true, false, false));
        assertEquals(ESC + "OP", pressed(KeyCode.F1, false, false, false));
        assertEquals(ESC + "OS", pressed(KeyCode.F4, false, false, false));
        assertEquals(ESC + "[1;2Q", pressed(KeyCode.F2, true, false, false));
        assertEquals(ESC + "[15~", pressed(KeyCode.F5, false, false, false));
        assertEquals(ESC + "[17~", pressed(KeyCode.F6, false, false, false));
        assertEquals(ESC + "[24~", pressed(KeyCode.F12, false, false, false));
        assertEquals(ESC + "[21;5~", pressed(KeyCode.F10, false, false, true));
    }

    @Test
    public void enterTabBackspaceAndEscapeSendTheirCharacter() {
        assertEquals("\r", pressed(KeyCode.ENTER, false, false, false));
        assertEquals("\r\n", KeyEncoder.pressed(KeyCode.ENTER, false, false, false, false, true));
        assertEquals(ESC + "\r", pressed(KeyCode.ENTER, false, true, false));
        assertEquals("\t", pressed(KeyCode.TAB, false, false, false));
        assertEquals(ESC + "[Z", pressed(KeyCode.TAB, true, false, false));
        assertEquals("\u007F", pressed(KeyCode.BACK_SPACE, false, false, false));
        assertEquals("\b", pressed(KeyCode.BACK_SPACE, false, false, true));
        assertEquals(ESC + "\u007F", pressed(KeyCode.BACK_SPACE, false, true, false));
        assertEquals(ESC, pressed(KeyCode.ESCAPE, false, false, false));
    }

    @Test
    public void controlWithAKeySendsItsControlCharacter() {
        assertEquals("\u0001", pressed(KeyCode.A, false, false, true));
        assertEquals("\u0003", pressed(KeyCode.C, false, false, true));
        assertEquals("\u0004", pressed(KeyCode.D, false, false, true));
        assertEquals("\u001A", pressed(KeyCode.Z, false, false, true));
        assertEquals("\u0000", pressed(KeyCode.SPACE, false, false, true));
        assertEquals(ESC, pressed(KeyCode.OPEN_BRACKET, false, false, true));
        assertEquals("\u001C", pressed(KeyCode.BACK_SLASH, false, false, true));
        assertEquals("\u001D", pressed(KeyCode.CLOSE_BRACKET, false, false, true));
        assertEquals("\u001F", pressed(KeyCode.SLASH, false, false, true));
        assertEquals(ESC + "\u0018", pressed(KeyCode.X, false, true, true));
        // A key that types sends nothing by being pressed.
        assertNull(pressed(KeyCode.A, false, false, false));
        assertNull(pressed(KeyCode.A, true, false, false));
        assertNull(pressed(KeyCode.DIGIT1, false, false, true));
        assertNull(pressed(KeyCode.SHIFT, true, false, false));
    }

    @Test
    public void aCharacterTypedIsSentAsItIsAndAfterEscapeWithAlt() {
        assertEquals("a", KeyEncoder.typed("a", false));
        assertEquals("\u00E9", KeyEncoder.typed("\u00E9", false));
        assertEquals("\uD83D\uDE00", KeyEncoder.typed("\uD83D\uDE00", false));
        assertEquals(ESC + "b", KeyEncoder.typed("b", true));
        // A control character was sent by its key.
        assertNull(KeyEncoder.typed("\r", false));
        assertNull(KeyEncoder.typed("\u007F", false));
        assertNull(KeyEncoder.typed("\u0003", false));
        assertNull(KeyEncoder.typed("", false));
        assertNull(KeyEncoder.typed(null, false));
    }
}
