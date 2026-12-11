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
import java.util.List;
import java.util.Optional;
import javafx.beans.InvalidationListener;
import javafx.scene.control.Tooltip;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.editor.EditorMark;
import org.netbeans.api.nbfx.editor.EditorMark.Kind;
import org.netbeans.api.nbfx.editor.EditorMarks;
import org.netbeans.api.nbfx.editor.MarkedDecoration;
import org.netbeans.api.nbfx.editor.TokenCategory;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Verifies, on the headless JavaFX toolkit, what the editor does with the marks of its document:
 * that its views give the same ones, and that the tooltip of the diagnostics reads the errors and
 * warnings from them. What the gutter does with them is in {@link GutterGlyphsTest}.
 */
public class CodeEditorMarksTest {

    @Test
    public void theViewsOfAFileGiveTheSameMarks() throws Exception {
        FileObject file = file("Shared.txt", "one\ntwo\nthree\n");
        JavaFxTestSupport.onFx(() -> {
            CodeEditor editor = new CodeEditor(file);
            EditorDocument clone = editor.cloneDocument();
            try {
                EditorMarks marks = editor.getMarks();
                assertSame(marks, clone.getMarks());
                assertTrue(marks.all().isEmpty());

                int[] told = new int[1];
                marks.addListener(_ -> told[0]++);
                CodeTextModel model = (CodeTextModel) editor.codeArea.getModel();
                editor.decorator().applySearchDecorations(model, List.of(new MarkedDecoration(
                        model.getMarker(TextPos.ofLeading(1, 0)), model.getMarker(TextPos.ofLeading(1, 3)),
                        TokenCategory.SEARCH_MATCH.style(), null)));

                assertEquals(1, told[0]);
                List<EditorMark> all = clone.getMarks().all();
                assertEquals(1, all.size());
                assertEquals(Kind.SEARCH_MATCH, all.getFirst().kind());
                assertEquals(1, all.getFirst().startLine());

                editor.decorator().clearSearchDecorations(model);
                assertEquals(2, told[0]);
                assertTrue(marks.all().isEmpty());
            } finally {
                clone.dispose();
                editor.dispose();
            }
        });
    }

    @Test
    public void aTooltipWrapsOnlyATextWithALongLine() throws Exception {
        String longLine = "x".repeat(DiagnosticsSupport.WRAP_AFTER + 1);
        assertFalse(DiagnosticsSupport.wraps("selectProjectOf is never used"));
        assertFalse(DiagnosticsSupport.wraps("one\ntwo"));
        assertFalse(DiagnosticsSupport.wraps(null));
        assertTrue(DiagnosticsSupport.wraps(longLine));
        assertTrue(DiagnosticsSupport.wraps("short\n" + longLine));
        JavaFxTestSupport.onFx(() -> {
            Tooltip tooltip = new Tooltip();
            DiagnosticsSupport.say(tooltip, longLine);
            assertTrue(tooltip.isWrapText());
            assertEquals(500, tooltip.getMaxWidth(), 0);
            // The same tooltip says one thing after another: what it was for the last is not kept.
            DiagnosticsSupport.say(tooltip, "selectProjectOf is never used");
            assertFalse(tooltip.isWrapText());
            assertEquals("selectProjectOf is never used", tooltip.getText());
            assertTrue(tooltip.getMaxWidth() > 500);
        });
    }

    @Test
    public void theTooltipSaysTheDiagnosticUnderThePointer() {
        CodeTextModel model = model("int x = y;\nfoo();\n");
        EditorMarks marks = marks(
                mark(model, 0, 0, 10, Kind.WARNING, "unused variable"),
                mark(model, 0, 8, 9, Kind.ERROR, "cannot find symbol"),
                mark(model, 0, 4, 5, Kind.OCCURRENCE, null),
                mark(model, 1, 0, 3, Kind.SEARCH_MATCH, "not a diagnostic"),
                mark(model, 1, 0, 3, Kind.ERROR, null));

        assertEquals("unused variable", DiagnosticsSupport.messageAt(marks, 0, 0));
        assertEquals("unused variable", DiagnosticsSupport.messageAt(marks, 0, 4));
        // Of two over a character, the first in the text.
        assertEquals("unused variable", DiagnosticsSupport.messageAt(marks, 0, 8));
        assertNull(DiagnosticsSupport.messageAt(marks, 0, 10));
        // Neither a mark that is no diagnostic nor a diagnostic that says nothing.
        assertNull(DiagnosticsSupport.messageAt(marks, 1, 1));
        assertNull(DiagnosticsSupport.messageAt(marks, 2, 0));
    }

    private static CodeTextModel model(String text) {
        CodeTextModel model = new CodeTextModel();
        model.replace(null, TextPos.ZERO, model.getDocumentEnd(), text);
        return model;
    }

    private static EditorMark mark(CodeTextModel model, int line, int from, int to, Kind kind, String message) {
        return new EditorMark(model.getMarker(TextPos.ofLeading(line, from)),
                model.getMarker(TextPos.ofLeading(line, to)), kind, message);
    }

    /** Marks that are the ones given, in the order given, and never others. */
    private static EditorMarks marks(EditorMark... marks) {
        List<EditorMark> all = List.of(marks);
        return new EditorMarks() {
            @Override
            public List<EditorMark> all() {
                return all;
            }

            @Override
            public List<EditorMark> ofLine(int line) {
                return all.stream().filter(mark -> mark.touchesLine(line)).toList();
            }

            @Override
            public Optional<Kind> mostSevere() {
                return all.stream().map(EditorMark::kind).max(Kind::compareTo);
            }

            @Override
            public void addListener(InvalidationListener listener) {
            }

            @Override
            public void removeListener(InvalidationListener listener) {
            }
        };
    }

    private static FileObject file(String name, String text) throws IOException {
        FileObject file = FileUtil.createMemoryFileSystem().getRoot().createData(name);
        try (OutputStream out = file.getOutputStream()) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }
}
