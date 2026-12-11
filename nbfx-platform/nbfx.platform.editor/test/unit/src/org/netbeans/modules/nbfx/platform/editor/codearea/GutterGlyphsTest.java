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

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.beans.InvalidationListener;
import javafx.event.Event;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.EditorAnnotation;
import org.netbeans.api.nbfx.editor.EditorMark;
import org.netbeans.api.nbfx.editor.EditorMark.Kind;
import org.netbeans.api.nbfx.editor.EditorMarks;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Verifies, on the headless JavaFX toolkit, the glyphs the gutter shows in place of the number of
 * a line: that of an error or a warning, before that of an annotation; what their tooltip says;
 * the room kept for them when the numbers are hidden; and that they follow their lines.
 */
public class GutterGlyphsTest {

    @Test
    public void aLineWithADiagnosticShowsItsGlyphInPlaceOfItsNumber() throws Exception {
        CodeTextModel model = model("warning\nboth\nnone\nmatch\n");
        EditorMarks marks = marks(
                mark(model, 0, 0, 7, Kind.WARNING, "w"),
                mark(model, 1, 0, 2, Kind.WARNING, "w"),
                mark(model, 1, 2, 4, Kind.ERROR, "e"),
                mark(model, 3, 0, 5, Kind.SEARCH_MATCH, null));
        JavaFxTestSupport.onFx(() -> {
            MarkLineNumberDecorator gutter = new MarkLineNumberDecorator(marks, null);
            assertNotNull(MarkLineNumberDecorator.glyph(Kind.ERROR));
            assertNotSame(MarkLineNumberDecorator.glyph(Kind.ERROR), MarkLineNumberDecorator.glyph(Kind.WARNING));

            Node warning = gutter.getNode(0);
            assertSame(MarkLineNumberDecorator.glyph(Kind.WARNING), glyph(warning));
            assertNull(number(warning));
            assertTrue(badge(warning).getStyleClass().contains("diagnostic-glyph"));
            // Within the height of its line, with room over and under; never more than its own size.
            ImageView image = (ImageView) badge(warning).getChildrenUnmodifiable().getFirst();
            assertEquals(16, image.getFitWidth(), 0);
            ((Region) warning).resize(40, 15);
            assertEquals(13, image.getFitHeight(), 0);
            assertEquals(13, image.getFitWidth(), 0);
            ((Region) warning).resize(40, 30);
            assertEquals(16, image.getFitHeight(), 0);
            ((Region) warning).layout();
            assertEquals(30, badge(warning).getHeight(), 0);

            // An error, though the warning comes first in the line.
            assertSame(MarkLineNumberDecorator.glyph(Kind.ERROR), glyph(gutter.getNode(1)));

            // A line without: its number.
            assertNull(badge(gutter.getNode(2)));
            assertEquals("3", number(gutter.getNode(2)));
            // A search match is a mark, not something the gutter tells of.
            assertNull(badge(gutter.getNode(3)));
            assertEquals("4", number(gutter.getNode(3)));
        });
    }

    @Test
    public void theTooltipListsTheMessagesOfTheLineAndThenItsAnnotation() throws Exception {
        CodeTextModel model = model("int x = y;\n");
        EditorMark warning = mark(model, 0, 0, 10, Kind.WARNING, "unused variable");
        EditorMark error = mark(model, 0, 8, 9, Kind.ERROR, "cannot find symbol");
        EditorMark silent = mark(model, 0, 0, 3, Kind.ERROR, null);
        JavaFxTestSupport.onFx(() -> {
            EditorAnnotation overrides = new EditorAnnotation(0, new WritableImage(16, 16), "Overrides m()", null);
            EditorAnnotation plain = new EditorAnnotation(0, new WritableImage(16, 16), null, null);

            assertEquals("unused variable\n\ncannot find symbol",
                    MarkLineNumberDecorator.tooltipText(List.of(warning, silent, error), null));
            assertEquals("unused variable\n\nOverrides m()",
                    MarkLineNumberDecorator.tooltipText(List.of(warning), overrides));
            assertEquals("Overrides m()", MarkLineNumberDecorator.tooltipText(List.of(), overrides));
            assertEquals("unused variable", MarkLineNumberDecorator.tooltipText(List.of(warning), plain));
            assertNull(MarkLineNumberDecorator.tooltipText(List.of(silent), plain));
            assertNull(MarkLineNumberDecorator.tooltipText(List.of(), null));

            // And it is what the glyph is named by.
            MarkLineNumberDecorator gutter = new MarkLineNumberDecorator(marks(warning, error), null);
            assertEquals("unused variable\n\ncannot find symbol", badge(gutter.getNode(0)).getAccessibleText());
        });
    }

    @Test
    public void aDiagnosticComesBeforeAnAnnotationWhichIsStillToldOfAndDone() throws Exception {
        CodeTextModel model = model("class A {\n    void m() {\n    }\n    void n() {\n    }\n}\n");
        EditorMarks marks = marks(mark(model, 1, 9, 10, Kind.ERROR, "missing return"));
        JavaFxTestSupport.onFx(() -> {
            MarkLineNumberDecorator gutter = new MarkLineNumberDecorator(marks, null);
            Image icon = new WritableImage(16, 16);
            List<String> done = new ArrayList<>();
            gutter.setAnnotations(model, List.of(
                    new EditorAnnotation(1, icon, "Overrides m()", (Point2D at) -> done.add("m")),
                    new EditorAnnotation(3, icon, "Overrides n()", (Point2D at) -> done.add("n"))));

            // The line with both: the glyph of the error, the tooltip of both, the action of the annotation.
            Node both = gutter.getNode(1);
            assertSame(MarkLineNumberDecorator.glyph(Kind.ERROR), glyph(both));
            assertEquals("missing return\n\nOverrides m()", badge(both).getAccessibleText());
            click(badge(both), MouseButton.SECONDARY);
            assertTrue(done.isEmpty());
            click(badge(both), MouseButton.PRIMARY);
            assertEquals(List.of("m"), done);

            // The line with the annotation alone: as it was.
            Node alone = gutter.getNode(3);
            assertSame(icon, glyph(alone));
            assertEquals("Overrides n()", badge(alone).getAccessibleText());
            assertTrue(!badge(alone).getStyleClass().contains("diagnostic-glyph"));
            click(badge(alone), MouseButton.PRIMARY);
            assertEquals(List.of("m", "n"), done);

            // The glyph of a diagnostic alone does nothing yet.
            MarkLineNumberDecorator bare = new MarkLineNumberDecorator(marks, null);
            assertNull(badge(bare.getNode(1)).getOnMouseClicked());
        });
    }

    @Test
    public void withTheNumbersHiddenTheGutterKeepsRoomForAGlyph() throws Exception {
        CodeTextModel model = model("one\ntwo\nthree\n");
        EditorMarks marks = marks(mark(model, 1, 0, 3, Kind.WARNING, "w"));
        JavaFxTestSupport.onFx(() -> {
            MarkLineNumberDecorator gutter = new MarkLineNumberDecorator(marks, null);
            gutter.setShowLineNumbers(false);

            // As wide with no glyph to show as with one: the text does not move when one comes.
            Region measured = (Region) gutter.getMeasurementNode(0);
            assertEquals(16, measured.getMinWidth(), 0);
            assertEquals(16, new MarkLineNumberDecorator(EditorMarks.none(), null) {
                {
                    setShowLineNumbers(false);
                }
            }.getMeasurementNode(0).minWidth(-1), 0);

            Region plain = (Region) gutter.getNode(0);
            assertEquals(16, plain.getMinWidth(), 0);
            assertNull(badge(plain));
            assertNull(number(plain));

            Node glyphed = gutter.getNode(1);
            assertSame(MarkLineNumberDecorator.glyph(Kind.WARNING), glyph(glyphed));
            assertEquals(16, badge(glyphed).getMinWidth(), 0);

            // With the numbers shown, the room is that of the numbers.
            gutter.setShowLineNumbers(true);
            assertEquals("888", number(gutter.getMeasurementNode(0)));
        });
    }

    @Test
    public void theGlyphFollowsItsLineWhenLinesAreAddedAbove() throws Exception {
        CodeTextModel model = model("one\ntwo\nthree\n");
        EditorMarks marks = marks(mark(model, 1, 0, 3, Kind.ERROR, "e"));
        JavaFxTestSupport.onFx(() -> {
            MarkLineNumberDecorator gutter = new MarkLineNumberDecorator(marks, null);
            assertSame(MarkLineNumberDecorator.glyph(Kind.ERROR), glyph(gutter.getNode(1)));

            model.replace(null, TextPos.ZERO, TextPos.ZERO, "zero\nand a half\n");
            assertNull(badge(gutter.getNode(1)));
            assertEquals("2", number(gutter.getNode(1)));
            assertSame(MarkLineNumberDecorator.glyph(Kind.ERROR), glyph(gutter.getNode(3)));
        });
    }

    // --- Helpers ---------------------------------------------------------------------------------

    /** The glyph cell of a gutter cell, or {@code null} when it shows none. */
    private static Region badge(Node cell) {
        if (!(cell instanceof Pane pane)) {
            return null;
        }
        return (Region) pane.getChildren().stream()
                .filter(child -> child.getStyleClass().contains("annotation-badge")).findFirst().orElse(null);
    }

    private static Image glyph(Node cell) {
        Region badge = badge(cell);
        assertNotNull("no glyph", badge);
        return ((ImageView) badge.getChildrenUnmodifiable().getFirst()).getImage();
    }

    /** The number a gutter cell shows, or {@code null} when it shows none. */
    private static String number(Node cell) {
        if (!(cell instanceof Pane pane)) {
            return null;
        }
        return pane.getChildren().stream().filter(Label.class::isInstance).map(Label.class::cast)
                .map(Label::getText).findFirst().orElse(null);
    }

    private static void click(Node node, MouseButton button) {
        Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_CLICKED, 1, 1, 1, 1, button, 1,
                false, false, false, false, false, false, false, true, false, true, null));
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

    /** Marks that are the ones given, and never others. */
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
}
