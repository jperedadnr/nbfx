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

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.netbeans.modules.nbfx.platform.terminal.MouseEncoder.*;

/** What the mouse sends, in each of the modes a program asks for it in and in both forms of the report. */
public class MouseEncoderTest {

    private static final String CSI = "\u001B[";

    private static String sgr(int tracking, int kind, int button, int column, int row) {
        return encode(tracking, true, kind, button, column, row, false, false, false);
    }

    @Test
    public void aProgramIsToldOnlyWhatItAskedFor() {
        assertNull(sgr(NONE, PRESS, LEFT, 0, 0));
        // X10: presses, and nothing else.
        assertEquals(CSI + "<0;1;1M", sgr(X10, PRESS, LEFT, 0, 0));
        assertNull(sgr(X10, RELEASE, LEFT, 0, 0));
        assertNull(sgr(X10, PRESS, WHEEL_UP, 0, 0));
        // Normal: presses, releases and the wheel, no moves.
        assertEquals(CSI + "<2;11;6M", sgr(NORMAL, PRESS, RIGHT, 10, 5));
        assertEquals(CSI + "<2;11;6m", sgr(NORMAL, RELEASE, RIGHT, 10, 5));
        assertEquals(CSI + "<64;11;6M", sgr(NORMAL, PRESS, WHEEL_UP, 10, 5));
        assertEquals(CSI + "<65;11;6M", sgr(NORMAL, PRESS, WHEEL_DOWN, 10, 5));
        assertNull(sgr(NORMAL, MOTION, LEFT, 10, 5));
        // Button event: the mouse moved with a button down too.
        assertEquals(CSI + "<32;11;6M", sgr(BUTTON_EVENT, MOTION, LEFT, 10, 5));
        assertNull(sgr(BUTTON_EVENT, MOTION, NO_BUTTON, 10, 5));
        // Any event: every move.
        assertEquals(CSI + "<35;11;6M", sgr(ANY_EVENT, MOTION, NO_BUTTON, 10, 5));
        // A wheel is not released, and no button is not pressed.
        assertNull(sgr(ANY_EVENT, RELEASE, WHEEL_UP, 0, 0));
        assertNull(sgr(ANY_EVENT, PRESS, NO_BUTTON, 0, 0));
    }

    @Test
    public void theModifierKeysAreInTheButtonExceptInTheFirstMode() {
        assertEquals(CSI + "<4;1;1M", encode(NORMAL, true, PRESS, LEFT, 0, 0, true, false, false));
        assertEquals(CSI + "<8;1;1M", encode(NORMAL, true, PRESS, LEFT, 0, 0, false, true, false));
        assertEquals(CSI + "<17;1;1M", encode(NORMAL, true, PRESS, MIDDLE, 0, 0, false, false, true));
        assertEquals(CSI + "<80;1;1M", encode(NORMAL, true, PRESS, WHEEL_UP, 0, 0, false, false, true));
        assertEquals(CSI + "<0;1;1M", encode(X10, true, PRESS, LEFT, 0, 0, true, true, true));
    }

    @Test
    public void theFirstFormIsThreeCharactersAndStopsWhereTheyEnd() {
        assertEquals(CSI + "M !!", encode(NORMAL, false, PRESS, LEFT, 0, 0, false, false, false));
        assertEquals(CSI + "M\"+&", encode(NORMAL, false, PRESS, RIGHT, 10, 5, false, false, false));
        // A release does not say which button, but says the keys held.
        assertEquals(CSI + "M#+&", encode(NORMAL, false, RELEASE, RIGHT, 10, 5, false, false, false));
        assertEquals(CSI + "M3+&", encode(NORMAL, false, RELEASE, LEFT, 10, 5, false, false, true));
        assertEquals(CSI + "M@+&", encode(BUTTON_EVENT, false, MOTION, LEFT, 10, 5, false, false, false));
        assertEquals(CSI + "M`+&", encode(NORMAL, false, PRESS, WHEEL_UP, 10, 5, false, false, false));
        assertEquals(CSI + "M ~~", encode(NORMAL, false, PRESS, LEFT, 93, 93, false, false, false));
        assertNull("past what a character can name", encode(NORMAL, false, PRESS, LEFT, 94, 0, false, false, false));
        assertNull(encode(NORMAL, false, PRESS, LEFT, 0, 94, false, false, false));
        assertEquals(CSI + "<0;300;200M", encode(NORMAL, true, PRESS, LEFT, 299, 199, false, false, false));
    }
}
