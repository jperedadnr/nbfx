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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.netbeans.modules.nbfx.platform.terminal.TerminalLinks.Link;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** What the text of a terminal leads to: the links of its programs, the addresses and the files written on it. */
public class TerminalLinksTest {

    private static final String ESC = "\u001B";

    private TerminalScreen screen = new TerminalScreen(40, 4, 100);
    private TerminalEmulator terminal = new TerminalEmulator(screen, reply -> { });
    private Path folder;

    @Before
    public void setUp() throws IOException {
        folder = Files.createTempDirectory("links").toRealPath();
        Files.createDirectories(folder.resolve("src/app"));
        Files.writeString(folder.resolve("src/app/Main.java"), "one\ntwo\nthree\n");
        Files.writeString(folder.resolve("notes.txt"), "notes");
    }

    @After
    public void tearDown() throws IOException {
        try (var files = Files.walk(folder)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
        }
    }

    private void size(int columns, int rows) {
        screen = new TerminalScreen(columns, rows, 100);
        terminal = new TerminalEmulator(screen, reply -> { });
    }

    private Link at(int row, int column) {
        return TerminalLinks.at(screen, row, column, folder);
    }

    @Test
    public void anAddressWrittenOnTheTerminalIsALinkWithoutThePunctuationAfterIt() {
        terminal.write("see https://example.org/a_(b)?q=1, or (http://example.org/x).");
        Link first = at(0, 10);
        assertEquals("https://example.org/a_(b)?q=1", first.uri());
        assertEquals(4, first.fromColumn());
        assertEquals(33, first.toColumn());
        assertNull("the word before it is none", at(0, 1));
        assertNull("nor the comma after it", at(0, 33));
        assertEquals("http://example.org/x", at(1, 3).uri());
    }

    @Test
    public void anAddressThatGoesOnInTheNextRowIsOneLink() {
        size(20, 4);
        terminal.write("go https://example.org/a/long/path now");
        Link link = at(1, 2);
        assertEquals("https://example.org/a/long/path", link.uri());
        assertEquals(0, link.fromLine());
        assertEquals(3, link.fromColumn());
        assertEquals(1, link.toLine());
        assertEquals(14, link.toColumn());
        assertEquals(link, at(0, 5));
    }

    @Test
    public void theLinkOfAProgramLeadsWhereItSaysAndOnlyToWhatIsFollowed() {
        terminal.write(ESC + "]8;;https://example.org/doc" + ESC + "\\the docs" + ESC + "]8;;" + ESC + "\\ and "
                + ESC + "]8;;javascript:alert(1)" + ESC + "\\this" + ESC + "]8;;" + ESC + "\\ and "
                + ESC + "]8;;file://" + folder.resolve("notes.txt").toUri().getRawPath() + ESC + "\\notes" + ESC + "]8;;" + ESC + "\\");
        Link docs = at(0, 5);
        assertEquals("https://example.org/doc", docs.uri());
        assertEquals(0, docs.fromColumn());
        assertEquals(8, docs.toColumn());
        assertNull("no link past its text", at(0, 9));
        assertNull("nothing but the web, mail and files is followed", at(0, 14));
        assertEquals(folder.resolve("notes.txt"), at(0, 23).file());
    }

    @Test
    public void aFileThatIsThereIsALinkWithItsLineAndColumn() {
        terminal.write("src/app/Main.java:2:5: error: no\r\n" + folder.resolve("notes.txt") + "\r\nsrc/app/Gone.java:3\r\nnotes.txt.");
        Link place = at(0, 3);
        assertNotNull(place);
        assertEquals(folder.resolve("src/app/Main.java"), place.file());
        assertEquals(2, place.line());
        assertEquals(5, place.column());
        assertEquals(0, place.fromColumn());
        assertEquals("the colon before what the compiler says is not of it", 21, place.toColumn());
        int below = screen.scrollbackSize();
        Link whole = null;
        for (int row = 1; row < below + screen.rows() && whole == null; row++) {
            Link found = at(row, 3);
            whole = found != null && found.file().equals(folder.resolve("notes.txt")) && found.line() == 0 ? found : null;
        }
        assertNotNull("a whole path, with no line", whole);
        int last = below + screen.cursorRow();
        assertNull("a file that is not there is no link", at(last - 1, 3));
        Link sentence = at(last, 3);
        assertEquals(folder.resolve("notes.txt"), sentence.file());
        assertEquals("without the full stop", 9, sentence.toColumn());
    }

    @Test
    public void aPathThatIsNotWholeIsNoLinkWithoutAFolder() {
        terminal.write("src/app/Main.java:2");
        assertNull(TerminalLinks.at(screen, 0, 3, null));
        assertNull("off the screen", TerminalLinks.at(screen, 9, 3, folder));
        assertNull(TerminalLinks.at(screen, 0, 99, folder));
    }

    @Test
    public void theOffsetOfALineAndAColumn() {
        assertEquals(4, TerminalLinks.offset("one\ntwo\nthree", 2, 0));
        assertEquals(6, TerminalLinks.offset("one\ntwo\nthree", 2, 3));
        assertEquals("a column past the line is its end", 7, TerminalLinks.offset("one\ntwo\nthree", 2, 40));
        assertEquals("a line past the text is its end", 13, TerminalLinks.offset("one\ntwo\nthree", 9, 1));
    }
}
