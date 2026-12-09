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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import jfx.incubator.scene.control.richtext.CodeArea;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import jfx.incubator.scene.control.richtext.model.FoldRange;
import org.junit.After;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.FoldAction;
import org.netbeans.api.nbfx.editor.FoldRegion;
import org.netbeans.api.nbfx.editor.LineDecoration;
import org.netbeans.api.nbfx.editor.SourceContext;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.netbeans.spi.nbfx.editor.BaseLexDecorationProcessor;
import org.netbeans.spi.nbfx.editor.BaseSyntaxDecorator;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Verifies, with a real editor shown on the headless JavaFX toolkit, the code folding of an editor:
 * the folds the code area is given, what a click on its toggles does, and what the editor adds -
 * the caret kept in sight, the menu's actions, the folds remembered for the file.
 */
public class CodeEditorFoldingTest {

    static final String TEXT = """
            /*
             * header
             */
            class A {
                void first() {
                    one();
                    two();
                }

                void second() {
                    if (x) {
                        three();
                    } else {
                        four();
                    }
                }
            }
            // end""";

    /** A decorator that tells of {@code region} alone, whatever the text. */
    static BaseSyntaxDecorator only(FileObject file, FoldRegion region) {
        return new BaseSyntaxDecorator(file) {
            @Override
            protected BaseLexDecorationProcessor getLexProcessor(FileObject f) {
                return new BaseLexDecorationProcessor(new SourceContext(f, null)) {
                    @Override
                    protected List<List<LineDecoration>> analyze() {
                        return List.of();
                    }
                };
            }

            @Override
            public List<FoldRegion> foldRegions(CodeTextModel model) {
                return List.of(region);
            }
        };
    }

    /** Brace and comment folds, from the model's current text. */
    static BaseSyntaxDecorator braces(FileObject file) {
        return new BaseSyntaxDecorator(file) {
            @Override
            protected BaseLexDecorationProcessor getLexProcessor(FileObject f) {
                return new BaseLexDecorationProcessor(new SourceContext(f, null)) {
                    @Override
                    protected List<List<LineDecoration>> analyze() {
                        return List.of();
                    }
                };
            }

            @Override
            public List<FoldRegion> foldRegions(CodeTextModel model) {
                List<FoldRegion> regions = new ArrayList<>();
                java.util.ArrayDeque<Integer> open = new java.util.ArrayDeque<>();
                int comment = -1;
                for (int i = 0; i < model.size(); i++) {
                    String s = model.getPlainText(i);
                    if (s.contains("/*")) {
                        comment = i;
                    }
                    if (s.contains("*/") && comment >= 0 && i > comment) {
                        regions.add(new FoldRegion(FoldRegion.FoldType.COMMENT, comment, i));
                        comment = -1;
                    }
                    for (char c : s.toCharArray()) {
                        if (c == '{') {
                            open.push(i);
                        } else if (c == '}' && !open.isEmpty()) {
                            int start = open.pop();
                            if (i > start) {
                                regions.add(new FoldRegion(FoldRegion.FoldType.BLOCK, start, i));
                            }
                        }
                    }
                }
                return FoldRegion.normalize(regions);
            }
        };
    }

    private static final FoldRange COMMENT = new FoldRange(0, 2);
    private static final FoldRange CLASS = new FoldRange(3, 15);
    private static final FoldRange FIRST = new FoldRange(4, 6);
    private static final FoldRange SECOND = new FoldRange(9, 14);
    private static final FoldRange IF = new FoldRange(10, 11);
    private static final FoldRange ELSE = new FoldRange(12, 13);

    private FileObject file;
    private final List<CodeEditor> editors = new ArrayList<>();

    @After
    public void close() throws Exception {
        fx(() -> {
            editors.forEach(CodeEditor::dispose);
            return null;
        });
        if (file != null) {
            FoldStateRegistry.save(file, List.of());
        }
        JavaFxTestSupport.hideWindows();
    }

    @Test
    public void theFoldsOfTheTextHaveAToggleEachAndTheClosingLineStaysShown() throws Exception {
        CodeEditor editor = show();
        // A comment is folded whole; a block up to the line before its closing brace, so that
        // "} else {" is still there when the "if" is collapsed.
        assertEquals(List.of(COMMENT, CLASS, FIRST, SECOND, IF, ELSE), fx(() -> model().allFoldRanges()));
        assertEquals(6, (int) fx(() -> editor.codeArea.lookupAll(".fold-toggle-outer").size()));
    }

    @Test
    public void aClickOnAToggleCollapsesTheFoldAndAnotherExpandsIt() throws Exception {
        CodeEditor editor = show();
        click(editor, 4);
        assertEquals(List.of(FIRST), collapsed(editor));
        assertNull("line 5 is still shown", fx(() -> flow(editor).getCell(5)));
        assertNotNull(fx(() -> flow(editor).getCell(7)));

        click(editor, 4);
        assertEquals(List.of(), collapsed(editor));
        assertNotNull(fx(() -> flow(editor).getCell(5)));
    }

    @Test
    public void theCaretPutInAHiddenLineExpandsTheFoldsThatHideIt() throws Exception {
        CodeEditor editor = show();
        click(editor, 10);
        click(editor, 9);
        click(editor, 4);
        assertEquals(List.of(FIRST, SECOND, IF), collapsed(editor));

        // As Go to Line or a search match does it: inside the "if", which is inside second().
        fx(() -> {
            editor.codeArea.select(TextPos.ofLeading(11, 4));
            return null;
        });
        pulses(editor, 3);
        // This is the code area's doing: the caret is never left where it cannot be seen.
        assertEquals(List.of(FIRST), collapsed(editor));
        assertNotNull("the caret is drawn", fx(() -> flow(editor).getCaretInfo()));
    }

    @Test
    public void aSelectionThatStartsInAHiddenLineExpandsItsFoldToo() throws Exception {
        CodeEditor editor = show();
        click(editor, 4);
        // As a search match selected from code: the anchor in the hidden body of first(), the
        // caret after it.
        fx(() -> {
            editor.codeArea.select(TextPos.ofLeading(5, 8), TextPos.ofLeading(8, 0));
            return null;
        });
        pulses(editor, 3);
        assertEquals(List.of(), collapsed(editor));
    }

    @Test
    public void aSelectionAcrossACollapsedFoldLeavesItCollapsed() throws Exception {
        CodeEditor editor = show();
        click(editor, 4);
        // Both ends are in lines that are shown: nothing to reveal.
        fx(() -> {
            editor.codeArea.select(TextPos.ofLeading(3, 0), TextPos.ofLeading(9, 0));
            return null;
        });
        pulses(editor, 3);
        assertEquals(List.of(FIRST), collapsed(editor));
        // And on the header itself, where the caret is in sight.
        fx(() -> {
            editor.codeArea.select(editor.codeArea.getParagraphEnd(4));
            return null;
        });
        pulses(editor, 3);
        assertEquals(List.of(FIRST), collapsed(editor));
    }

    @Test
    public void aCollapsedRangeThatAnEditLeavesWithoutAFoldIsExpanded() throws Exception {
        CodeEditor editor = show();
        click(editor, 4);
        // The line of the closing brace of first() goes: lines 4-6 are no longer a fold, and
        // nothing would bring them back were they left hidden. This is the code area's doing.
        fx(() -> {
            editor.codeArea.replaceText(TextPos.ofLeading(7, 0), TextPos.ofLeading(8, 0), "");
            return null;
        });
        pulses(editor, 4);
        assertFalse(fx(() -> model().allFoldRanges()).contains(FIRST));
        assertEquals(List.of(), collapsed(editor));
        assertNotNull("line 5 is shown again", fx(() -> flow(editor).getCell(5)));
    }

    @Test
    public void soIsOneWhoseBraceIsTypedOverWithoutALineAddedOrRemoved() throws Exception {
        CodeEditor editor = show();
        click(editor, 4);
        // Only the brace goes, the line stays: no line moves, and the fold is gone all the same.
        fx(() -> {
            editor.codeArea.replaceText(TextPos.ofLeading(7, 4), TextPos.ofLeading(7, 5), " ");
            return null;
        });
        pulses(editor, 4);
        assertFalse(fx(() -> model().allFoldRanges()).contains(FIRST));
        assertEquals(List.of(), collapsed(editor));
        assertNotNull("line 5 is shown again", fx(() -> flow(editor).getCell(5)));
    }

    @Test
    public void aToggleExpandsWhatIsCollapsedAtItsLineEvenWhenTheModelNowTellsAnotherRange() throws Exception {
        CodeEditor editor = show();
        click(editor, 4);
        assertEquals(List.of(FIRST), collapsed(editor));
        // The model changes its mind about the fold of line 4 with no edit - as one that refines
        // its folds in the background would: one line longer, and a style change to be asked again.
        FoldRange longer = new FoldRange(4, 7);
        fx(() -> {
            model().setFoldSource(only(file, new FoldRegion(FoldRegion.FoldType.COMMENT, longer.start(), longer.end())));
            model().fireStyleChangeEvent(TextPos.ZERO, model().getDocumentEnd());
            return null;
        });
        pulses(editor, 3);
        assertEquals(List.of(longer), fx(() -> model().allFoldRanges()));
        assertEquals("the old range is still collapsed", List.of(FIRST), collapsed(editor));

        // The toggle of line 4 is drawn collapsed: a click has to expand what is collapsed there.
        click(editor, 4);
        assertEquals(List.of(), collapsed(editor));
        assertNotNull("line 5 is shown again", fx(() -> flow(editor).getCell(5)));
    }

    @Test
    public void typingInTheHeaderLineOfACollapsedFoldLeavesItCollapsed() throws Exception {
        CodeEditor editor = show();
        click(editor, 4);
        // "void first() {" becomes "void firstOne() {": the line is in sight, and still the header
        // of the same fold.
        fx(() -> {
            editor.codeArea.replaceText(TextPos.ofLeading(4, 14), TextPos.ofLeading(4, 14), "One");
            return null;
        });
        pulses(editor, 4);
        assertEquals("    void firstOne() {", fx(() -> model().getPlainText(4)));
        assertEquals(List.of(FIRST), collapsed(editor));
        // Characters removed from it, too.
        fx(() -> {
            editor.codeArea.replaceText(TextPos.ofLeading(4, 14), TextPos.ofLeading(4, 17), "");
            return null;
        });
        pulses(editor, 4);
        assertEquals(List.of(FIRST), collapsed(editor));
    }

    @Test
    public void anEditOfTheHeaderLineThatEndsTheFoldOrAddsALineExpandsIt() throws Exception {
        CodeEditor editor = show();
        click(editor, 4);
        // The opening brace goes: no fold starts at line 4 any more.
        fx(() -> {
            editor.codeArea.replaceText(TextPos.ofLeading(4, 17), TextPos.ofLeading(4, 18), "");
            return null;
        });
        pulses(editor, 4);
        assertEquals("    void first() ", fx(() -> model().getPlainText(4)));
        assertEquals(List.of(), collapsed(editor));
        assertNotNull("line 5 is shown again", fx(() -> flow(editor).getCell(5)));

        // Enter at the end of the header of second(): the new line is inside the fold.
        click(editor, 9);
        assertEquals(List.of(SECOND), collapsed(editor));
        fx(() -> {
            TextPos end = editor.codeArea.getParagraphEnd(9);
            editor.codeArea.replaceText(end, end, "\n");
            return null;
        });
        pulses(editor, 4);
        assertEquals(List.of(), collapsed(editor));
    }

    @Test
    public void theFoldGutterEndsWhereTheTextStartsAndTheDocumentAreaIsThatOfTheText() throws Exception {
        CodeEditor editor = show();
        // A width that is not a whole number of pixels, as 1.1em is at most font sizes.
        fx(() -> {
            editor.codeArea.lookup(".fold-gutter").setStyle("-fx-pref-width: 14.3px;");
            return null;
        });
        pulses(editor, 4);
        double[] x = fx(() -> {
            javafx.scene.Node gutter = editor.codeArea.lookup(".fold-gutter");
            javafx.scene.Node vport = editor.codeArea.lookup(".vport");
            javafx.scene.Node flow = gutter.getParent();
            return new double[] {
                gutter.getBoundsInParent().getMaxX(), vport.getBoundsInParent().getMinX(),
                editor.codeArea.documentAreaProperty().get().getMinX(),
                flow.localToScene(vport.getBoundsInParent()).getMinX() - editor.codeArea.localToScene(0, 0).getX()};
        });
        assertEquals("the gutter does not go over the text", x[1], x[0], 0.01);
        assertEquals("the document area starts where the text does", x[3], x[2], 0.01);
    }

    @Test
    public void foldingTurnedOffShowsEveryLineAndTurnedOnAgainStartsWithNothingCollapsed() throws Exception {
        CodeEditor editor = show();
        click(editor, 4);
        fx(() -> {
            editor.codeArea.setFoldingEnabled(false);
            return null;
        });
        pulses(editor, 4);
        assertNull("no gutter", fx(() -> editor.codeArea.lookup(".fold-gutter")));
        assertNotNull("line 5 is shown again", fx(() -> flow(editor).getCell(5)));
        fx(() -> {
            editor.codeArea.setFoldingEnabled(true);
            return null;
        });
        pulses(editor, 4);
        assertEquals(List.of(), collapsed(editor));
        assertFalse("the toggles are back", fx(() -> editor.codeArea.lookupAll(".fold-toggle-outer")).isEmpty());
    }

    @Test
    public void anotherModelKeepsFoldingOnAndStartsWithNothingCollapsed() throws Exception {
        CodeEditor editor = show();
        click(editor, 4);
        assertEquals(List.of(FIRST), collapsed(editor));
        fx(() -> {
            CodeTextModel other = new CodeTextModel() {
                @Override
                public boolean isFoldingSupported() {
                    return true;
                }

                @Override
                public List<FoldRange> getFoldRanges(int start, int end) {
                    return start <= 1 && end >= 1 ? List.of(new FoldRange(1, 3)) : List.of();
                }
            };
            editor.codeArea.setModel(other);
            editor.codeArea.appendText("a\nb {\nc\nd\n}\ne\nf\ng\nh\n");
            return null;
        });
        pulses(editor, 4);
        assertTrue(fx(() -> editor.codeArea.isFoldingEnabled()));
        assertNotNull("the gutter is still there", fx(() -> editor.codeArea.lookup(".fold-gutter")));
        assertEquals("with the toggle of the new model's fold", 1, fx(() -> editor.codeArea.lookupAll(".fold-toggle-outer")).size());
        assertEquals("and no range of the old model's", List.of(), collapsed(editor));
        assertNotNull("line 5 is shown", fx(() -> flow(editor).getCell(5)));
    }

    @Test
    public void aCollapsedFoldFollowsTheLinesAddedAboveIt() throws Exception {
        CodeEditor editor = show();
        click(editor, 4);
        fx(() -> {
            editor.codeArea.replaceText(TextPos.ofLeading(3, 0), TextPos.ofLeading(3, 0), "// added\n");
            return null;
        });
        pulses(editor, 4);
        assertEquals(List.of(new FoldRange(5, 7)), collapsed(editor));
    }

    @Test
    public void theMenuActionsCollapseAndExpandAtTheCaretAndAll() throws Exception {
        CodeEditor editor = show();
        // In the body of first(): its fold, the innermost around the caret.
        fx(() -> {
            editor.codeArea.select(TextPos.ofLeading(5, 8));
            return null;
        });
        assertTrue(fx(() -> editor.runFoldAction(FoldAction.COLLAPSE_FOLD)));
        assertEquals(List.of(FIRST), collapsed(editor));
        assertEquals("the caret is at the header", 4, (int) fx(() -> editor.codeArea.getCaretPosition().index()));
        assertTrue(fx(() -> editor.runFoldAction(FoldAction.EXPAND_FOLD)));
        assertEquals(List.of(), collapsed(editor));
        assertFalse("nothing to expand", fx(() -> editor.runFoldAction(FoldAction.EXPAND_FOLD)));

        // All but the class body, which holds the others.
        assertTrue(fx(() -> editor.runFoldAction(FoldAction.COLLAPSE_ALL)));
        assertEquals(List.of(COMMENT, FIRST, SECOND, IF, ELSE), collapsed(editor));
        assertTrue(fx(() -> editor.runFoldAction(FoldAction.EXPAND_ALL)));
        assertEquals(List.of(), collapsed(editor));
    }

    @Test
    public void theCollapsedFoldsAreRememberedForTheFileAndAViewHasItsOwn() throws Exception {
        CodeEditor editor = show();
        click(editor, 4);
        click(editor, 0);
        pulses(editor, 2);

        // A clone folds on its own, starting from what the file has remembered.
        CodeEditor clone = show();
        assertEquals(List.of(COMMENT, FIRST), collapsed(clone));
        click(clone, 0);
        assertEquals(List.of(FIRST), collapsed(clone));
        assertEquals(List.of(COMMENT, FIRST), collapsed(editor));

        // Closed and opened again: as the view that was last changed left them.
        fx(() -> {
            editors.forEach(CodeEditor::dispose);
            editors.clear();
            return null;
        });
        JavaFxTestSupport.hideWindows();
        CodeEditor reopened = show();
        assertEquals(List.of(FIRST), collapsed(reopened));
    }

    /** An editor of {@link #TEXT}, with the folds of its braces and comments, in a window and drawn. */
    private CodeEditor show() throws Exception {
        if (file == null) {
            file = FileUtil.createMemoryFileSystem().getRoot().createData("A.txt");
            try (OutputStream out = file.getOutputStream()) {
                out.write(TEXT.getBytes(StandardCharsets.UTF_8));
            }
        }
        CodeEditor editor = fx(() -> {
            // the fold source first: an editor restores the remembered folds when it gets its skin
            EditorBuffer buffer = EditorBuffer.open(file);
            buffer.model.setFoldSource(braces(file));
            CodeEditor made = new CodeEditor(file);
            Stage stage = new Stage();
            stage.setScene(new Scene(new javafx.scene.layout.StackPane(made.getNode()), 420, 380));
            stage.show();
            return made;
        });
        editors.add(editor);
        pulses(editor, 5);
        return editor;
    }

    private FoldingCodeTextModel model() {
        return EditorBuffer.openBuffer(file).model;
    }

    private static List<FoldRange> collapsed(CodeEditor editor) throws Exception {
        return fx(() -> editor.codeArea.getCollapsedRanges());
    }

    private static com.sun.jfx.incubator.scene.control.richtext.VFlow flow(CodeEditor editor) {
        return com.sun.jfx.incubator.scene.control.richtext.RichTextAreaSkinHelper.getVFlow(editor.codeArea);
    }

    static <T> T fx(java.util.function.Supplier<T> task) throws Exception {
        return JavaFxTestSupport.onFx(task);
    }

    /** Clicks the gutter toggle at the row of paragraph {@code line}. */
    static void click(CodeEditor editor, int line) throws Exception {
        boolean done = fx(() -> {
            CodeArea area = editor.codeArea;
            for (Node toggle : area.lookupAll(".fold-toggle-outer")) {
                if (toggle instanceof com.sun.jfx.incubator.scene.control.richtext.FoldToggle t
                        && t.getFoldRange() != null && t.getFoldRange().start() == line) {
                    Event.fireEvent(toggle, new MouseEvent(MouseEvent.MOUSE_CLICKED, 2, 2, 0, 0, MouseButton.PRIMARY, 1,
                            false, false, false, false, true, false, false, true, false, true, null));
                    return true;
                }
            }
            return false;
        });
        assertTrue("no toggle at line " + line, done);
        pulses(editor, 3);
    }

    static void pulses(CodeEditor editor, int count) throws Exception {
        for (int i = 0; i < count; i++) {
            CountDownLatch pulse = new CountDownLatch(1);
            JavaFxTestSupport.onFx(() -> {
                Scene scene = editor.getNode().getScene();
                Runnable[] once = new Runnable[1];
                once[0] = () -> {
                    scene.removePostLayoutPulseListener(once[0]);
                    pulse.countDown();
                };
                scene.addPostLayoutPulseListener(once[0]);
                Platform.requestNextPulse();
            });
            if (!pulse.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("no frame");
            }
        }
    }
}
