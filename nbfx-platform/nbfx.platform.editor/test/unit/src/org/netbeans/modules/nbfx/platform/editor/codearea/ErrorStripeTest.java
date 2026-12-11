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
import java.util.Optional;
import javafx.beans.InvalidationListener;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import org.junit.After;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.editor.EditorMark;
import org.netbeans.api.nbfx.editor.EditorMark.Kind;
import org.netbeans.api.nbfx.editor.EditorMarks;
import org.netbeans.api.nbfx.editor.MarkedDecoration;
import org.netbeans.api.nbfx.editor.TokenCategory;
import org.netbeans.modules.nbfx.platform.editor.codearea.ErrorStripe.Slot;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Verifies the strip of marks at the right edge of an editor: where the marks are placed and
 * which show as one, what the square on top says, what a click and the keys do, on the headless
 * JavaFX toolkit; and that an editor has the strip, a preview has none, and a view can hide it.
 */
public class ErrorStripeTest {

    private static final double EPSILON = 1e-6;

    @After
    public void hideWindows() throws InterruptedException {
        JavaFxTestSupport.hideWindows();
    }

    // --- Placement -------------------------------------------------------------------------------

    @Test
    public void aMarkIsPlacedByWhereItsLineIsInTheWholeText() {
        CodeTextModel model = model(100);
        EditorMark top = mark(model, 0, 0, Kind.ERROR, "top");
        EditorMark middle = mark(model, 50, 50, Kind.WARNING, "middle");
        EditorMark bottom = mark(model, 99, 99, Kind.ERROR, "bottom");

        List<Slot> slots = ErrorStripe.place(List.of(top, middle, bottom), 100, 400);
        assertEquals(3, slots.size());
        assertEquals(0, slots.get(0).y(), EPSILON);
        assertEquals(200, slots.get(1).y(), EPSILON);
        assertEquals(396, slots.get(2).y(), EPSILON);
        for (Slot slot : slots) {
            assertEquals(ErrorStripe.MIN_MARK_HEIGHT, slot.height(), EPSILON);
        }
        assertEquals(Kind.WARNING, slots.get(1).kind());
        assertEquals(List.of(middle), slots.get(1).marks());
    }

    @Test
    public void aMarkOfOneLineOfALongTextIsHighEnoughToBeHit() {
        CodeTextModel model = model(10);
        // One line of ten thousand would be a twenty-fifth of a pixel.
        List<Slot> slots = ErrorStripe.place(List.of(mark(model, 5, 5, Kind.ERROR, "e")), 10_000, 400);
        assertEquals(1, slots.size());
        assertEquals(ErrorStripe.MIN_MARK_HEIGHT, slots.getFirst().height(), EPSILON);
    }

    @Test
    public void aMarkOfManyLinesIsAsHighAsTheyAre() {
        CodeTextModel model = model(100);
        EditorMark block = mark(model, 25, 49, Kind.WARNING, "a long one");

        List<Slot> slots = ErrorStripe.place(List.of(block), 100, 400);
        assertEquals(1, slots.size());
        assertEquals(100, slots.getFirst().y(), EPSILON);
        assertEquals(100, slots.getFirst().height(), EPSILON);
    }

    @Test
    public void theMarksThatFallInTheSamePlaceShowAsOneOfTheMostSevereKind() {
        CodeTextModel model = model(1000);
        // A thousand lines in four hundred pixels: a place of four pixels is ten lines.
        EditorMark match = mark(model, 500, 500, Kind.SEARCH_MATCH, null);
        EditorMark warning = mark(model, 503, 503, Kind.WARNING, "w");
        EditorMark error = mark(model, 507, 507, Kind.ERROR, "first error");
        EditorMark other = mark(model, 509, 509, Kind.ERROR, "second error");
        EditorMark next = mark(model, 510, 510, Kind.OCCURRENCE, null);

        List<Slot> slots = ErrorStripe.place(List.of(match, warning, error, other, next), 1000, 400);
        assertEquals(2, slots.size());
        Slot merged = slots.get(0);
        assertEquals(200, merged.y(), EPSILON);
        assertEquals(ErrorStripe.MIN_MARK_HEIGHT, merged.height(), EPSILON);
        assertEquals(Kind.ERROR, merged.kind());
        assertEquals(List.of(match, warning, error, other), merged.marks());
        // A click goes to the first of the most severe.
        assertSame(error, merged.target());

        assertEquals(204, slots.get(1).y(), EPSILON);
        assertEquals(Kind.OCCURRENCE, slots.get(1).kind());
        assertSame(next, slots.get(1).target());
    }

    @Test
    public void aMarkOverAnotherIsCutWhereTheOtherIs() {
        CodeTextModel model = model(100);
        EditorMark block = mark(model, 0, 29, Kind.WARNING, "block");
        EditorMark inside = mark(model, 10, 10, Kind.ERROR, "inside");

        List<Slot> slots = ErrorStripe.place(List.of(block, inside), 100, 400);
        assertEquals(3, slots.size());
        assertEquals(List.of(Kind.WARNING, Kind.ERROR, Kind.WARNING), slots.stream().map(Slot::kind).toList());
        assertEquals(0, slots.get(0).y(), EPSILON);
        assertEquals(40, slots.get(0).height(), EPSILON);
        assertEquals(40, slots.get(1).y(), EPSILON);
        assertEquals(ErrorStripe.MIN_MARK_HEIGHT, slots.get(1).height(), EPSILON);
        assertEquals(List.of(block, inside), slots.get(1).marks());
        assertEquals(44, slots.get(2).y(), EPSILON);
        assertEquals(76, slots.get(2).height(), EPSILON);
    }

    @Test
    public void theMarksOfATextSeenWholeAreBesideTheirLines() {
        CodeTextModel model = model(20);
        EditorMark first = mark(model, 0, 0, Kind.WARNING, "first");
        EditorMark tenth = mark(model, 9, 9, Kind.OCCURRENCE, null);
        EditorMark block = mark(model, 15, 17, Kind.ERROR, "three lines");

        // Twenty lines of sixteen pixels, from four down, in four hundred: seen whole.
        List<Slot> slots = ErrorStripe.place(List.of(first, tenth, block), 20, 400, 16, 4);
        assertEquals(3, slots.size());
        // In the middle of its line, and as high as a place, not as a twentieth of the strip.
        assertEquals(12, slots.get(0).y(), EPSILON);
        assertEquals(ErrorStripe.MIN_MARK_HEIGHT, slots.get(0).height(), EPSILON);
        assertEquals(156, slots.get(1).y(), EPSILON);
        assertEquals(ErrorStripe.MIN_MARK_HEIGHT, slots.get(1).height(), EPSILON);
        // From the middle of its first line to that of its last.
        assertEquals(252, slots.get(2).y(), EPSILON);
        assertEquals(36, slots.get(2).height(), EPSILON);

        // A line that starts above the strip is at its top.
        assertEquals(0, ErrorStripe.place(List.of(first), 20, 400, 16, -12).getFirst().y(), EPSILON);

        // Too many lines to be seen whole: by where they are in the whole of the text.
        List<Slot> long1 = ErrorStripe.place(List.of(tenth), 26, 400, 16, 4);
        assertEquals(ErrorStripe.place(List.of(tenth), 26, 400).getFirst().y(), long1.getFirst().y(), EPSILON);
        assertEquals(144, long1.getFirst().y(), EPSILON);
        // And so when the height of a line is not known.
        assertEquals(188, ErrorStripe.place(List.of(tenth), 20, 400, 0, 4).getFirst().y(), EPSILON);
    }

    @Test
    public void nothingIsPlacedWithoutMarksOrWithoutRoom() {
        CodeTextModel model = model(10);
        EditorMark mark = mark(model, 5, 5, Kind.ERROR, "e");
        assertTrue(ErrorStripe.place(List.of(), 10, 400).isEmpty());
        assertTrue(ErrorStripe.place(List.of(mark), 10, 0).isEmpty());
        assertTrue(ErrorStripe.place(List.of(mark), 10, 3).isEmpty());

        // A text said to be shorter than where the mark is: at the end, not past it.
        List<Slot> slots = ErrorStripe.place(List.of(mark), 3, 400);
        assertEquals(1, slots.size());
        assertTrue(slots.getFirst().y() + slots.getFirst().height() <= 400 + EPSILON);
        assertEquals(1, ErrorStripe.place(List.of(mark), 0, 400).size());
    }

    // --- What it says ----------------------------------------------------------------------------

    @Test
    public void aPlaceSaysTheMessageOfItsMarkOrHowManyItHas() {
        CodeTextModel model = model(10);
        assertEquals("cannot find symbol",
                ErrorStripe.describe(slot(mark(model, 1, 1, Kind.ERROR, "cannot find symbol"))));
        assertEquals("1 search match", ErrorStripe.describe(slot(mark(model, 1, 1, Kind.SEARCH_MATCH, null))));
        assertEquals("1 occurrence", ErrorStripe.describe(slot(mark(model, 1, 1, Kind.OCCURRENCE, null))));
        assertEquals("2 errors, 1 warning, 3 search matches, 2 occurrences", ErrorStripe.describe(slot(
                mark(model, 1, 1, Kind.OCCURRENCE, null), mark(model, 1, 1, Kind.SEARCH_MATCH, null),
                mark(model, 1, 1, Kind.ERROR, "a"), mark(model, 2, 2, Kind.SEARCH_MATCH, null),
                mark(model, 2, 2, Kind.WARNING, "b"), mark(model, 2, 2, Kind.ERROR, "c"),
                mark(model, 3, 3, Kind.SEARCH_MATCH, null), mark(model, 3, 3, Kind.OCCURRENCE, null))));
    }

    @Test
    public void theSquareSaysHowManyErrorsAndWarningsThereAre() {
        assertEquals("No errors or warnings", ErrorStripe.describeStatus(0, 0));
        assertEquals("1 error", ErrorStripe.describeStatus(1, 0));
        assertEquals("3 warnings", ErrorStripe.describeStatus(0, 3));
        assertEquals("2 errors, 1 warning", ErrorStripe.describeStatus(2, 1));
    }

    // --- The strip -------------------------------------------------------------------------------

    @Test
    public void theStripShowsTheMarksAndTheSquareAgreesWithThem() throws Exception {
        CodeTextModel model = model(100);
        Marks marks = new Marks();
        List<EditorMark> chosen = new ArrayList<>();
        ErrorStripe[] made = new ErrorStripe[1];
        JavaFxTestSupport.onFx(() -> {
            ErrorStripe stripe = new ErrorStripe(marks, model::size, chosen::add);
            made[0] = stripe;
            show(stripe);
            assertTrue(stripe.markNodes().isEmpty());
            assertTrue(stripe.status().getStyleClass().contains("clean"));
            // The square is there to be seen: it has a size of its own.
            Region square = (Region) stripe.status().getChildrenUnmodifiable().getFirst();
            assertTrue(square.getWidth() >= 6);
            assertTrue(square.getHeight() >= 6);
            assertEquals("No errors or warnings", stripe.status().getAccessibleText());

            marks.set(mark(model, 10, 10, Kind.WARNING, "unused"),
                    mark(model, 40, 40, Kind.SEARCH_MATCH, null),
                    mark(model, 80, 80, Kind.OCCURRENCE, null));
        });
        // The marks that became others are shown soon, not at once.
        JavaFxTestSupport.onFx(() -> {
            ErrorStripe stripe = made[0];
            List<Region> nodes = stripe.markNodes();
            assertEquals(3, nodes.size());
            assertTrue(nodes.get(0).getStyleClass().containsAll(List.of("error-stripe-mark", "warning")));
            assertTrue(nodes.get(1).getStyleClass().contains("search-match"));
            assertTrue(nodes.get(2).getStyleClass().contains("occurrence"));
            assertEquals("Line 11: unused", nodes.get(0).getAccessibleText());
            assertEquals("Line 41: 1 search match", nodes.get(1).getAccessibleText());
            assertTrue(stripe.status().getStyleClass().contains("warning"));
            assertFalse(stripe.status().getStyleClass().contains("clean"));
            assertEquals("1 warning", stripe.status().getAccessibleText());

            // Placed over the height under the square, by their lines.
            stripe.applyCss();
            stripe.layout();
            double height = nodes.get(0).getParent().getLayoutBounds().getHeight();
            assertTrue(height > 100);
            assertEquals(stripe.slots().get(0).y(), nodes.get(0).getLayoutY(), EPSILON);
            assertTrue(nodes.get(0).getLayoutY() < nodes.get(1).getLayoutY());
            assertTrue(nodes.get(1).getLayoutY() < nodes.get(2).getLayoutY());
            assertTrue(nodes.get(2).getLayoutY() + nodes.get(2).getHeight() <= height + EPSILON);
            assertEquals(ErrorStripe.MIN_MARK_HEIGHT, nodes.get(0).getHeight(), 1);

            marks.set(mark(model, 10, 10, Kind.WARNING, "unused"), mark(model, 20, 20, Kind.ERROR, "e"),
                    mark(model, 30, 30, Kind.ERROR, "f"));
        });
        JavaFxTestSupport.onFx(() -> {
            ErrorStripe stripe = made[0];
            assertTrue(stripe.status().getStyleClass().contains("error"));
            assertFalse(stripe.status().getStyleClass().contains("warning"));
            assertEquals("2 errors, 1 warning", stripe.status().getAccessibleText());

            // Once disposed of, it follows the marks no more.
            stripe.dispose();
            marks.set();
        });
        JavaFxTestSupport.onFx(() -> assertEquals(3, made[0].markNodes().size()));
    }

    @Test
    public void aClickOnAMarkOrOnTheSquareGoesToTheText() throws Exception {
        CodeTextModel model = model(100);
        EditorMark warning = mark(model, 10, 10, Kind.WARNING, "w");
        EditorMark match = mark(model, 50, 50, Kind.SEARCH_MATCH, null);
        EditorMark error = mark(model, 50, 50, Kind.ERROR, "e");
        EditorMark last = mark(model, 90, 90, Kind.ERROR, "last");
        Marks marks = new Marks();
        marks.set(warning, match, error, last);
        List<EditorMark> chosen = new ArrayList<>();
        JavaFxTestSupport.onFx(() -> {
            ErrorStripe stripe = new ErrorStripe(marks, model::size, chosen::add);
            show(stripe);
            stripe.refresh();
            List<Region> nodes = stripe.markNodes();
            assertEquals(3, nodes.size());

            click(nodes.get(0), MouseButton.PRIMARY);
            assertEquals(List.of(warning), chosen);
            // Where a search match and an error are one, to the error.
            click(nodes.get(1), MouseButton.PRIMARY);
            assertEquals(List.of(warning, error), chosen);
            click(nodes.get(2), MouseButton.SECONDARY);
            assertEquals(2, chosen.size());

            // The square: to the first of the errors, though a warning comes before.
            click(stripe.status(), MouseButton.PRIMARY);
            assertEquals(List.of(warning, error, error), chosen);

            // With warnings alone, to the first of them; with neither, nowhere.
            marks.set(match, warning);
            click(stripe.status(), MouseButton.PRIMARY);
            assertSame(warning, chosen.getLast());
            marks.set(match);
            int before = chosen.size();
            click(stripe.status(), MouseButton.PRIMARY);
            assertEquals(before, chosen.size());
        });
    }

    @Test
    public void theKeysGoThroughTheMarksFromTheSquare() throws Exception {
        CodeTextModel model = model(100);
        EditorMark warning = mark(model, 10, 10, Kind.WARNING, "w");
        EditorMark error = mark(model, 50, 50, Kind.ERROR, "e");
        Marks marks = new Marks();
        marks.set(warning, error);
        List<EditorMark> chosen = new ArrayList<>();
        JavaFxTestSupport.onFx(() -> {
            ErrorStripe stripe = new ErrorStripe(marks, model::size, chosen::add);
            Scene scene = show(stripe);
            stripe.refresh();
            List<Region> nodes = stripe.markNodes();
            assertEquals(2, nodes.size());
            // The strip is one stop: the square, not each of its marks.
            assertTrue(stripe.status().isFocusTraversable());
            assertFalse(nodes.get(0).isFocusTraversable());

            stripe.status().requestFocus();
            assertSame(stripe.status(), scene.getFocusOwner());
            press(stripe.status(), KeyCode.ENTER);
            assertEquals(List.of(error), chosen);

            press(stripe.status(), KeyCode.DOWN);
            assertSame(nodes.get(0), scene.getFocusOwner());
            press(nodes.get(0), KeyCode.SPACE);
            assertEquals(List.of(error, warning), chosen);
            press(nodes.get(0), KeyCode.DOWN);
            assertSame(nodes.get(1), scene.getFocusOwner());
            // The last one: no further.
            press(nodes.get(1), KeyCode.DOWN);
            assertSame(nodes.get(1), scene.getFocusOwner());
            press(nodes.get(1), KeyCode.ENTER);
            assertEquals(List.of(error, warning, error), chosen);

            // Shown again, the mark at the place of the one that had the focus has it.
            stripe.refresh();
            assertSame(stripe.markNodes().get(1), scene.getFocusOwner());
            marks.set(warning);
            stripe.refresh();
            assertSame(stripe.markNodes().get(0), scene.getFocusOwner());

            press(stripe.markNodes().get(0), KeyCode.UP);
            assertSame(stripe.status(), scene.getFocusOwner());
            press(stripe.status(), KeyCode.UP);
            assertSame(stripe.status(), scene.getFocusOwner());

            // With no marks left, the square has it.
            press(stripe.status(), KeyCode.DOWN);
            marks.set();
            stripe.refresh();
            assertSame(stripe.status(), scene.getFocusOwner());
        });
    }

    @Test
    public void aLineOverTheMarksIsWhereTheCaretIs() throws Exception {
        CodeTextModel model = model(100);
        EditorMark error = mark(model, 50, 50, Kind.ERROR, "e");
        Marks marks = new Marks();
        marks.set(error);
        List<EditorMark> chosen = new ArrayList<>();
        JavaFxTestSupport.onFx(() -> {
            ErrorStripe stripe = new ErrorStripe(marks, model::size, chosen::add);
            show(stripe);
            stripe.refresh();
            Region line = stripe.currentLineMark();
            Region track = (Region) line.getParent();
            track.layout();
            double height = track.getHeight();
            assertTrue(line.isVisible());
            assertTrue(line.getLayoutY() < ErrorStripe.MIN_MARK_HEIGHT);

            stripe.setCurrentLine(50);
            track.layout();
            // Within the mark of its line, over it, and narrower.
            Region mark = stripe.markNodes().getFirst();
            assertSame(line, track.getChildrenUnmodifiable().getLast());
            assertTrue(line.getLayoutY() >= mark.getLayoutY());
            assertTrue(line.getLayoutY() + line.getHeight() <= mark.getLayoutY() + mark.getHeight() + EPSILON);
            assertTrue(line.getWidth() < mark.getWidth());
            assertEquals(height / 2, line.getLayoutY(), ErrorStripe.MIN_MARK_HEIGHT);
            // A click on it is for the mark under it.
            click(line, MouseButton.PRIMARY);
            assertEquals(List.of(error), chosen);

            stripe.setCurrentLine(99);
            track.layout();
            assertTrue(line.getLayoutY() > height - 2 * ErrorStripe.MIN_MARK_HEIGHT);
            assertTrue(line.getLayoutY() + line.getHeight() <= height + EPSILON);
            // Nothing under it: a click goes nowhere.
            click(line, MouseButton.PRIMARY);
            assertEquals(1, chosen.size());

            // It stays when the marks are shown again.
            marks.set();
            stripe.refresh();
            assertSame(track, line.getParent());
            assertTrue(stripe.markNodes().isEmpty());
        });
    }

    // --- In the editor ---------------------------------------------------------------------------

    @Test
    public void anEditorHasTheStripAtItsRightEdgeAndAViewCanHideIt() throws Exception {
        FileObject file = file("Stripe.txt", 60);
        JavaFxTestSupport.onFx(() -> {
            CodeEditor editor = new CodeEditor(file);
            EditorDocument clone = editor.cloneDocument();
            CodeEditor preview = CodeEditor.preview(file);
            try {
                assertNotNull(editor.errorStripe);
                assertSame(editor.errorStripe, ((BorderPane) editor.getNode()).getRight());
                assertTrue(editor.showErrorStripeProperty().get());
                assertTrue(editor.errorStripe.isVisible());
                assertTrue(editor.errorStripe.isManaged());

                editor.showErrorStripeProperty().set(false);
                assertFalse(editor.errorStripe.isVisible());
                assertFalse(editor.errorStripe.isManaged());
                // Of the view alone: a clone has its own, shown.
                assertTrue(clone.showErrorStripeProperty().get());
                assertTrue(((CodeEditor) clone).errorStripe.isVisible());
                editor.showErrorStripeProperty().set(true);
                assertTrue(editor.errorStripe.isVisible());

                // A preview is looked at, not worked on.
                assertNull(preview.errorStripe);
                assertNull(((BorderPane) preview.getNode()).getRight());
            } finally {
                preview.dispose();
                clone.dispose();
                editor.dispose();
            }
        });
    }

    @Test
    public void theStripOfAnEditorShowsItsSearchMatchesAndAClickPutsTheCaretThere() throws Exception {
        FileObject file = file("Click.txt", 60);
        CodeEditor[] made = new CodeEditor[1];
        JavaFxTestSupport.onFx(() -> {
            CodeEditor editor = new CodeEditor(file);
            made[0] = editor;
            Stage stage = new Stage();
            stage.setScene(new Scene(new StackPane(editor.getNode()), 400, 300));
            stage.show();
        });
        JavaFxTestSupport.onFx(() -> {
            CodeEditor editor = made[0];
            assertTrue(editor.errorStripe.markNodes().isEmpty());
            CodeTextModel model = (CodeTextModel) editor.codeArea.getModel();
            editor.decorator().applySearchDecorations(model, List.of(
                    new MarkedDecoration(model.getMarker(TextPos.ofLeading(20, 5)),
                            model.getMarker(TextPos.ofLeading(20, 7)), TokenCategory.SEARCH_MATCH.style(), null),
                    new MarkedDecoration(model.getMarker(TextPos.ofLeading(45, 0)),
                            model.getMarker(TextPos.ofLeading(45, 4)), TokenCategory.SEARCH_MATCH.style(), null)));
        });
        JavaFxTestSupport.onFx(() -> {
            CodeEditor editor = made[0];
            List<Region> nodes = editor.errorStripe.markNodes();
            assertEquals(2, nodes.size());
            assertEquals(0, editor.getCaretParagraph());

            click(nodes.get(0), MouseButton.PRIMARY);
            assertEquals(20, editor.getCaretParagraph());
            assertEquals(5, editor.getCaretColumn());
            click(nodes.get(1), MouseButton.PRIMARY);
            assertEquals(45, editor.getCaretParagraph());
            assertEquals(0, editor.getCaretColumn());
            // The line of the caret is shown where the mark it went to is.
            Region line = editor.errorStripe.currentLineMark();
            ((Region) line.getParent()).layout();
            assertTrue(line.getLayoutY() >= nodes.get(1).getLayoutY());
            assertTrue(line.getLayoutY() < nodes.get(1).getLayoutY() + nodes.get(1).getHeight());

            // Lines added above: the marks are placed again, lower.
            editor.replaceRange(0, 0, "\n".repeat(60));
        });
        JavaFxTestSupport.onFx(() -> {
            CodeEditor editor = made[0];
            List<Slot> slots = editor.errorStripe.slots();
            assertEquals(2, slots.size());
            assertEquals(80, slots.get(0).target().startLine());
            // A hundred and twenty lines now, more than are seen: the first match is two thirds of the way down.
            double height = editor.errorStripe.markNodes().getFirst().getParent().getLayoutBounds().getHeight();
            assertEquals(height * 80 / 120, slots.get(0).y(), ErrorStripe.MIN_MARK_HEIGHT);

            // The search closed: its marks go.
            editor.decorator().clearSearchDecorations((CodeTextModel) editor.codeArea.getModel());
        });
        JavaFxTestSupport.onFx(() -> {
            assertTrue(made[0].errorStripe.markNodes().isEmpty());
            made[0].dispose();
        });
    }

    // --- Helpers ---------------------------------------------------------------------------------

    private static Scene show(ErrorStripe stripe) {
        Stage stage = new Stage();
        Scene scene = new Scene(new BorderPane(null, null, stripe, null, null), 200, 416);
        stage.setScene(scene);
        stage.show();
        stripe.applyCss();
        ((Region) scene.getRoot()).layout();
        return scene;
    }

    private static void click(Node node, MouseButton button) {
        Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_CLICKED, 1, 1, 1, 1, button, 1,
                false, false, false, false, false, false, false, true, false, true, null));
    }

    private static void press(Node node, KeyCode code) {
        Event.fireEvent(node, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    private static Slot slot(EditorMark... marks) {
        Kind kind = List.of(marks).stream().map(EditorMark::kind).max(Kind::compareTo).orElseThrow();
        return new Slot(0, ErrorStripe.MIN_MARK_HEIGHT, kind, List.of(marks));
    }

    private static CodeTextModel model(int lines) {
        CodeTextModel model = new CodeTextModel();
        model.replace(null, TextPos.ZERO, model.getDocumentEnd(), "line of text\n".repeat(lines - 1) + "last");
        return model;
    }

    private static EditorMark mark(CodeTextModel model, int from, int to, Kind kind, String message) {
        return new EditorMark(model.getMarker(TextPos.ofLeading(from, 0)),
                model.getMarker(TextPos.ofLeading(to, 4)), kind, message);
    }

    private static FileObject file(String name, int lines) throws IOException {
        FileObject file = FileUtil.createMemoryFileSystem().getRoot().createData(name);
        try (OutputStream out = file.getOutputStream()) {
            out.write(("line of text\n".repeat(lines - 1) + "last").getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }

    /** Marks that are the ones last set, and tell when others are. */
    private static final class Marks implements EditorMarks {

        private final List<InvalidationListener> listeners = new ArrayList<>();
        private List<EditorMark> all = List.of();

        void set(EditorMark... marks) {
            all = List.of(marks);
            List.copyOf(listeners).forEach(listener -> listener.invalidated(this));
        }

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
            listeners.add(listener);
        }

        @Override
        public void removeListener(InvalidationListener listener) {
            listeners.remove(listener);
        }
    }
}
