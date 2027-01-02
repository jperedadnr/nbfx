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
package org.netbeans.modules.nbfx.platform.editor.codearea;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import javafx.geometry.HPos;
import jfx.incubator.scene.control.richtext.TextPos;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.editor.EditorSettings;
import org.netbeans.api.nbfx.editor.TextEdit;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Verifies, on the headless JavaFX toolkit, what an editor has of its own as a view: the side of
 * its gutter, and whether it shows the breadcrumbs bar the shared setting has shown.
 */
public class CodeEditorViewTest {

    @Test
    public void theGutterIsOnTheSideAsked() throws Exception {
        FileObject file = file("Gutter.txt");
        JavaFxTestSupport.onFx(() -> {
            CodeEditor editor = new CodeEditor(file);
            assertEquals(HPos.LEFT, editor.gutterPositionProperty().get());
            assertNotNull(editor.codeArea.getLeftDecorator());
            assertNull(editor.codeArea.getRightDecorator());

            editor.gutterPositionProperty().set(HPos.RIGHT);
            assertNull(editor.codeArea.getLeftDecorator());
            assertNotNull(editor.codeArea.getRightDecorator());

            // Of the view alone: a clone has it where editors do.
            EditorDocument clone = editor.cloneDocument();
            assertEquals(HPos.LEFT, clone.gutterPositionProperty().get());
            assertNotNull(((CodeEditor) clone).codeArea.getLeftDecorator());

            // Anything else is the left.
            editor.gutterPositionProperty().set(HPos.CENTER);
            assertNotNull(editor.codeArea.getLeftDecorator());
            assertNull(editor.codeArea.getRightDecorator());
            clone.dispose();
            editor.dispose();
        });
    }

    @Test
    public void theBreadcrumbsAreShownWhenTheSettingAndTheViewHaveThem() throws Exception {
        FileObject file = file("Crumbs.txt");
        EditorSettings settings = Lookup.getDefault().lookup(EditorSettings.class);
        assertNotNull(settings);
        JavaFxTestSupport.onFx(() -> {
            boolean before = settings.showBreadcrumbs().get();
            settings.showBreadcrumbs().set(true);
            CodeEditor editor = new CodeEditor(file);
            CodeEditor other = new CodeEditor(file);
            try {
                assertTrue(editor.showBreadcrumbsProperty().get());
                assertTrue(editor.breadcrumbsBar.isVisible());
                assertTrue(editor.breadcrumbsBar.isManaged());

                editor.showBreadcrumbsProperty().set(false);
                assertFalse(editor.breadcrumbsBar.isVisible());
                assertFalse(editor.breadcrumbsBar.isManaged());
                // The setting is not touched, nor the other views.
                assertTrue(settings.showBreadcrumbs().get());
                assertTrue(other.breadcrumbsBar.isVisible());

                // Hidden for every editor: the view cannot show it.
                settings.showBreadcrumbs().set(false);
                editor.showBreadcrumbsProperty().set(true);
                assertFalse(editor.breadcrumbsBar.isVisible());
                assertFalse(other.breadcrumbsBar.isVisible());

                settings.showBreadcrumbs().set(true);
                assertTrue(editor.breadcrumbsBar.isVisible());
                assertTrue(other.breadcrumbsBar.isVisible());
            } finally {
                other.dispose();
                editor.dispose();
                settings.showBreadcrumbs().set(before);
            }
        });
    }

    @Test
    public void aFileThatDoesNotTellItsStepIsShiftedByTheIndentationSetInTheEditor() throws Exception {
        FileObject flat = file("Flat.txt");
        FileObject indented = FileUtil.createMemoryFileSystem().getRoot().createData("Indented.txt");
        try (OutputStream out = indented.getOutputStream()) {
            out.write("a {\n    b\n}\nc\n".getBytes(StandardCharsets.UTF_8));
        }
        JavaFxTestSupport.onFx(() -> {
            org.netbeans.api.nbfx.editor.EditorSettings settings =
                    org.openide.util.Lookup.getDefault().lookup(org.netbeans.api.nbfx.editor.EditorSettings.class);
            int before = settings.indentation().get();
            CodeEditor editor = new CodeEditor(flat);
            CodeEditor other = new CodeEditor(indented);
            try {
                assertEquals(4, before);
                // Set while the editor is open: the next shift is by it.
                settings.indentation().set(2);
                editor.codeArea.select(jfx.incubator.scene.control.richtext.TextPos.ofLeading(1, 0));
                editor.shiftRight();
                assertEquals("  second", editor.codeArea.getPlainText(1));
                // Indented by now, by two: its own step, whatever is set afterwards.
                settings.indentation().set(8);
                editor.shiftRight();
                assertEquals("    second", editor.codeArea.getPlainText(1));

                // A file indented by four is shifted by four, whatever is set.
                other.codeArea.select(jfx.incubator.scene.control.richtext.TextPos.ofLeading(3, 0));
                other.shiftRight();
                assertEquals("    c", other.codeArea.getPlainText(3));

                // Never out of what it can be.
                settings.indentation().set(0);
                assertEquals(org.netbeans.api.nbfx.editor.EditorSettings.MIN_INDENTATION, settings.indentation().get());
                settings.indentation().set(40);
                assertEquals(org.netbeans.api.nbfx.editor.EditorSettings.MAX_INDENTATION, settings.indentation().get());
            } finally {
                other.dispose();
                editor.dispose();
                settings.indentation().set(before);
            }
        });
    }

    @Test
    public void linesAreShiftedByTheStepTheirFileIsIndentedWith() throws Exception {
        FileObject file = FileUtil.createMemoryFileSystem().getRoot().createData("Two.txt");
        try (OutputStream out = file.getOutputStream()) {
            out.write("a:\n  b:\n    c: 1\nd: 2\n".getBytes(StandardCharsets.UTF_8));
        }
        JavaFxTestSupport.onFx(() -> {
            CodeEditor editor = new CodeEditor(file);
            try {
                // A file indented by two: by two, and not by the four of a text that does not tell.
                editor.codeArea.select(jfx.incubator.scene.control.richtext.TextPos.ofLeading(3, 0));
                editor.shiftRight();
                assertEquals("  d: 2", editor.codeArea.getPlainText(3));
                editor.shiftRight();
                assertEquals("    d: 2", editor.codeArea.getPlainText(3));
                editor.shiftLeft();
                assertEquals("  d: 2", editor.codeArea.getPlainText(3));
            } finally {
                editor.dispose();
            }
        });
    }

    @Test
    public void theLinesSelectedAreShiftedAsOneEditAndAPlainTextHasNoComment() throws Exception {
        FileObject file = file("Shift.txt");
        JavaFxTestSupport.onFx(() -> {
            CodeEditor editor = new CodeEditor(file);
            try {
                // The line of the caret, with nothing selected.
                editor.codeArea.select(jfx.incubator.scene.control.richtext.TextPos.ofLeading(1, 3));
                editor.shiftRight();
                assertEquals("first", editor.codeArea.getPlainText(0));
                assertEquals("    second", editor.codeArea.getPlainText(1));
                assertEquals(7, editor.codeArea.getCaretPosition().offset());
                // An edit like another: one to undo.
                assertTrue(editor.codeArea.isUndoable());
                editor.shiftLeft();
                assertEquals("second", editor.codeArea.getPlainText(1));
                assertEquals(3, editor.codeArea.getCaretPosition().offset());

                // Both lines: a selection down to the start of the line after is not of that line.
                editor.codeArea.select(jfx.incubator.scene.control.richtext.TextPos.ofLeading(0, 2),
                        jfx.incubator.scene.control.richtext.TextPos.ofLeading(2, 0));
                editor.shiftRight();
                assertEquals("    first", editor.codeArea.getPlainText(0));
                assertEquals("    second", editor.codeArea.getPlainText(1));
                assertEquals("", editor.codeArea.getPlainText(2));
                // They stay selected, whole, to be shifted again.
                assertEquals("    first\n    second", editor.getSelectedText());
                editor.shiftLeft();
                assertEquals("first", editor.codeArea.getPlainText(0));
                assertEquals("second", editor.codeArea.getPlainText(1));

                // No comment in a plain text: nothing to comment a line with.
                assertFalse(editor.canComment());
                editor.comment();
                editor.uncomment();
                assertEquals("first", editor.codeArea.getPlainText(0));
            } finally {
                editor.dispose();
            }
        });
    }

    @Test
    public void whatIsFoundWithoutTheFindBarIsHighlightedAsWithIt() throws Exception {
        FileObject file = FileUtil.createMemoryFileSystem().getRoot().createData("Found.txt");
        try (OutputStream out = file.getOutputStream()) {
            out.write("alpha beta\nalpha\nbeta alpha\n".getBytes(StandardCharsets.UTF_8));
        }
        JavaFxTestSupport.onFx(() -> {
            org.netbeans.modules.nbfx.platform.editor.codearea.search.SearchHistory history =
                    org.netbeans.modules.nbfx.platform.editor.codearea.search.SearchHistory.getDefault();
            boolean was = history.getOptions().highlight();
            CodeEditor editor = new CodeEditor(file);
            try {
                history.setOptions(history.getOptions().withHighlight(true));
                editor.codeArea.select(jfx.incubator.scene.control.richtext.TextPos.ofLeading(0, 0),
                        jfx.incubator.scene.control.richtext.TextPos.ofLeading(0, 5));
                assertFalse(editor.search.isHighlightingWithoutBar());

                // Find Selection, as the tool bar asks for it: no bar, and the matches marked.
                editor.findSelection();
                assertFalse(editor.search.isShowing());
                assertTrue(editor.search.isHighlightingWithoutBar());
                assertEquals(1, editor.codeArea.getCaretPosition().index());

                // The toggle of the tool bar takes the marks away, and puts them back.
                editor.searchHighlightProperty().set(false);
                assertFalse(editor.search.isHighlightingWithoutBar());
                editor.searchHighlightProperty().set(true);
                assertTrue(editor.search.isHighlightingWithoutBar());

                // And so on to the next one.
                editor.findNext();
                assertEquals(2, editor.codeArea.getCaretPosition().index());
                assertTrue(editor.search.isHighlightingWithoutBar());
            } finally {
                history.setOptions(history.getOptions().withHighlight(was));
                editor.dispose();
            }
        });
    }

    @Test
    public void theSearchHighlightIsTheSettingTheEditorsShare() throws Exception {
        FileObject file = file("Highlight.txt");
        JavaFxTestSupport.onFx(() -> {
            org.netbeans.modules.nbfx.platform.editor.codearea.search.SearchHistory history =
                    org.netbeans.modules.nbfx.platform.editor.codearea.search.SearchHistory.getDefault();
            boolean was = history.getOptions().highlight();
            CodeEditor editor = new CodeEditor(file);
            EditorDocument clone = editor.cloneDocument();
            try {
                assertEquals(was, editor.searchHighlightProperty().get());
                editor.searchHighlightProperty().set(!was);
                assertEquals(!was, history.getOptions().highlight());
                assertEquals(!was, clone.searchHighlightProperty().get());
                history.setOptions(history.getOptions().withHighlight(was));
                assertEquals(was, editor.searchHighlightProperty().get());
            } finally {
                history.setOptions(history.getOptions().withHighlight(was));
                clone.dispose();
                editor.dispose();
            }
        });
    }

    @Test
    public void theEditsOfTheTextAreDoneAtTheCaretAsOneEditEach() throws Exception {
        FileObject file = file("Edits.txt");
        JavaFxTestSupport.onFx(() -> {
            CodeEditor editor = new CodeEditor(file);
            try {
                TextPos inSecond = TextPos.ofLeading(1, 3);
                editor.codeArea.select(inSecond);
                editor.edit(TextEdit.COPY_LINES_DOWN);
                assertEquals("second", editor.codeArea.getPlainText(1));
                assertEquals("second", editor.codeArea.getPlainText(2));
                assertEquals(TextPos.ofLeading(2, 3), editor.codeArea.getCaretPosition());
                assertTrue(editor.codeArea.isUndoable());

                editor.edit(TextEdit.MOVE_LINES_UP);
                editor.edit(TextEdit.MOVE_LINES_UP);
                assertEquals("second", editor.codeArea.getPlainText(0));
                assertEquals("first", editor.codeArea.getPlainText(1));
                assertEquals(TextPos.ofLeading(0, 3), editor.codeArea.getCaretPosition());

                editor.edit(TextEdit.DELETE_LINE);
                assertEquals("first", editor.codeArea.getPlainText(0));
                assertEquals("second", editor.codeArea.getPlainText(1));

                // The identifier at the caret, and its case.
                editor.codeArea.select(TextPos.ofLeading(0, 2));
                editor.edit(TextEdit.SELECT_IDENTIFIER);
                assertEquals("first", editor.getSelectedText());
                editor.edit(TextEdit.TO_UPPER_CASE);
                assertEquals("FIRST", editor.codeArea.getPlainText(0));
                assertEquals("FIRST", editor.getSelectedText());

                // A text that takes no edits is not changed, and its identifier is still selected.
                editor.codeArea.setEditable(false);
                editor.edit(TextEdit.DELETE_LINE);
                assertEquals("FIRST", editor.codeArea.getPlainText(0));
                editor.codeArea.select(TextPos.ofLeading(1, 1));
                editor.edit(TextEdit.SELECT_IDENTIFIER);
                assertEquals("second", editor.getSelectedText());
            } finally {
                editor.dispose();
            }
        });
    }

    private static FileObject file(String name) throws IOException {
        FileObject file = FileUtil.createMemoryFileSystem().getRoot().createData(name);
        try (OutputStream out = file.getOutputStream()) {
            out.write("first\nsecond\n".getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }
}
