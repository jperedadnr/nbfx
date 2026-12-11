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
package org.netbeans.modules.nbfx.platform.shell;

import java.util.List;

import javafx.geometry.Orientation;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.After;
import org.junit.Test;
import org.netbeans.api.nbfx.shell.PaneRole;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Verifies that a docked pane gets no smaller than what its selected tab shows can be laid out
 * in: the divider of the split pane it is in stops there, and gives way when a tab that needs
 * more room is selected.
 */
public class TabPaneMinimumSizeTest {

    @After
    public void hideWindows() throws InterruptedException {
        JavaFxTestSupport.hideWindows();
    }

    @Test
    public void aDividerStopsWhereTheContentOfTheSelectedTabIsAtItsLeastWidth() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            NbfxTabPane pane = new NbfxTabPane(PaneRole.DOCKED);
            Tab narrow = new Tab("narrow", content(300, 100));
            Tab wide = new Tab("wide", content(500, 100));
            pane.getTabs().addAll(narrow, wide);
            SplitPane split = shown(Orientation.HORIZONTAL, pane);

            assertEquals(300, pane.minWidth(-1), 0.5);
            // Dragged as far as it goes: the pane keeps the room its content needs.
            split.setDividerPositions(0.99);
            split.layout();
            assertTrue(pane.getWidth() + "", pane.getWidth() >= 300 && pane.getWidth() < 320);

            // A tab that needs more: the divider gives way to it.
            pane.getSelectionModel().select(wide);
            split.layout();
            assertEquals(500, pane.minWidth(-1), 0.5);
            assertTrue(pane.getWidth() + "", pane.getWidth() >= 500);

            // Back to the one that needs less: it may be made that small again, and no smaller.
            pane.getSelectionModel().select(narrow);
            split.setDividerPositions(0.99);
            split.layout();
            assertTrue(pane.getWidth() + "", pane.getWidth() >= 300 && pane.getWidth() < 320);
        });
    }

    @Test
    public void aDividerStopsWhereTheContentIsAtItsLeastHeightUnderTheHeaderOfTheTabs() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            NbfxTabPane pane = new NbfxTabPane(PaneRole.DOCKED);
            pane.getTabs().add(new Tab("low", content(100, 200)));
            SplitPane split = shown(Orientation.VERTICAL, pane);

            double header = pane.headerSize();
            assertTrue(header + "", header > 0);
            assertEquals(200 + header, pane.minHeight(-1), 1);
            split.setDividerPositions(0.99);
            split.layout();
            assertTrue(pane.getHeight() + "", pane.getHeight() >= 200 + header - 1);
        });
    }

    @Test
    public void theHeaderCountedIsThatOfThePaneNotOfTabsItsContentHolds() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            // As the Output and the Search views: tabs of their own, whose header is hidden
            // while there is one of them only.
            TabPane inner = new TabPane(new Tab("only", content(100, 200)));
            inner.setStyle("-fx-tab-max-height: 0; -fx-tab-min-height: 0;");
            inner.setMinSize(100, 200);
            NbfxTabPane pane = new NbfxTabPane(PaneRole.DOCKED);
            pane.getTabs().add(new Tab("outer", inner));
            SplitPane split = shown(Orientation.VERTICAL, pane);

            Node own = pane.getChildrenUnmodifiable().stream()
                    .filter(child -> child.getStyleClass().contains("tab-header-area")).findFirst().orElseThrow();
            Node nested = inner.lookup(".tab-header-area");
            assertTrue("the header of the content is another one", nested != null && nested != own);
            double header = own.prefHeight(-1);
            assertTrue(header + " over " + nested.prefHeight(-1), header > nested.prefHeight(-1));
            assertEquals(header, pane.headerSize(), 0.5);
            assertEquals(200 + header, pane.minHeight(-1), 1);
            // Dragged as far as it goes, the content is not cut off under the header of the pane.
            split.setDividerPositions(0.99);
            split.layout();
            assertTrue(pane.getHeight() + "", pane.getHeight() >= 200 + header - 1);
            assertTrue(inner.getHeight() + "", inner.getHeight() >= 199);
        });
    }

    @Test
    public void theHeaderIsCountedOnTheSideItIsOn() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            NbfxTabPane pane = new NbfxTabPane(PaneRole.DOCKED);
            // A long title: the strip of the tabs is far longer than it is thick.
            pane.getTabs().add(new Tab("a tab with a rather long title to it", content(300, 200)));
            SplitPane split = shown(Orientation.HORIZONTAL, pane);
            double thick = pane.headerSize();
            assertTrue(thick + "", thick > 0 && thick < 60);

            // Below the content: counted in the height, as above it.
            pane.setSide(Side.BOTTOM);
            split.applyCss();
            split.layout();
            assertEquals(300, pane.minWidth(-1), 0.5);
            assertEquals(200 + pane.headerSize(), pane.minHeight(-1), 1);

            // Beside it, turned: what it takes of the width is how thick it is, not how long.
            for (Side side : List.of(Side.LEFT, Side.RIGHT)) {
                pane.setSide(side);
                split.applyCss();
                split.layout();
                double header = pane.headerSize();
                assertTrue(side + " " + header, header > 0 && header < 60);
                assertEquals(side.toString(), 300 + header, pane.minWidth(-1), 1);
                assertEquals(side.toString(), 200, pane.minHeight(-1), 0.5);
                split.setDividerPositions(0.99);
                split.layout();
                assertTrue(side + " " + pane.getWidth(), pane.getWidth() >= 300 + header - 1);
                // The content has its room beside the header: not cut off.
                Node content = pane.getTabs().get(0).getContent();
                assertTrue(side + " " + content.getLayoutBounds().getWidth(),
                        content.getLayoutBounds().getWidth() >= 299);
            }
        });
    }

    @Test
    public void aTabGivenOtherContentIsMeasuredByIt() throws Exception {
        NbfxTabPane pane = JavaFxTestSupport.onFx(() -> new NbfxTabPane(PaneRole.DOCKED));
        Region grown = JavaFxTestSupport.onFx(() -> content(500, 100));
        SplitPane split = JavaFxTestSupport.onFx(() -> {
            Tab tab = new Tab("tab", content(300, 100));
            pane.getTabs().add(tab);
            SplitPane shown = shown(Orientation.HORIZONTAL, pane);
            shown.setDividerPositions(0.99);
            shown.layout();
            assertTrue(pane.getWidth() + "", pane.getWidth() < 320);

            // Shown in place of the other: the divider gives way.
            tab.setContent(grown);
            shown.layout();
            assertEquals(500, pane.minWidth(-1), 0.5);
            assertTrue(pane.getWidth() + "", pane.getWidth() >= 500);
            // And one that needs more where it is, as a view filled after it is shown...
            grown.setMinWidth(600);
            return shown;
        });
        // ...the same, a step later: it is asked its least size again once what made it grow is over.
        JavaFxTestSupport.onFx(() -> {
            split.layout();
            assertEquals(600, pane.minWidth(-1), 0.5);
            assertTrue(pane.getWidth() + "", pane.getWidth() >= 600);
        });
    }

    @Test
    public void contentWhoseLeastWidthDependsOnItsHeightIsAskedWithTheRoomItHas() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            // The lower it is, the wider it has to be: 600 by 100 down to 200 by 300.
            Region flowing = new Region() {
                @Override
                public javafx.geometry.Orientation getContentBias() {
                    return javafx.geometry.Orientation.VERTICAL;
                }

                @Override
                protected double computeMinWidth(double height) {
                    return height < 0 ? 200 : Math.max(200, 60000 / Math.max(height, 100));
                }

                @Override
                protected double computeMinHeight(double width) {
                    return 100;
                }
            };
            NbfxTabPane pane = new NbfxTabPane(PaneRole.DOCKED);
            pane.getTabs().add(new Tab("flowing", flowing));
            shown(Orientation.HORIZONTAL, pane);
            double header = pane.headerSize();
            assertTrue(header + "", header > 0);

            // Asked for no height in particular, the least it can be; asked for one, what it
            // needs in the height left under the header - not in the whole of it.
            assertEquals(200, pane.minWidth(-1), 0.5);
            assertEquals(60000 / 200.0, pane.minWidth(200 + header), 1);
            assertEquals(60000 / 150.0, pane.minWidth(150 + header), 1);
            assertTrue(pane.minWidth(150 + header) > pane.minWidth(200 + header));
            // And its height for a width: that of the content, under the header.
            assertEquals(100 + header, pane.minHeight(400), 1);
        });
    }

    @Test
    public void contentThatGrowsIsFollowedWithoutThePaneBeingLaidOutByHand() throws Exception {
        NbfxTabPane pane = JavaFxTestSupport.onFx(() -> new NbfxTabPane(PaneRole.DOCKED));
        Region grown = JavaFxTestSupport.onFx(() -> content(300, 100));
        JavaFxTestSupport.onFx(() -> {
            pane.getTabs().add(new Tab("tab", grown));
            SplitPane split = shown(Orientation.HORIZONTAL, pane);
            split.setDividerPositions(0.99);
            split.layout();
            assertTrue(pane.getWidth() + "", pane.getWidth() < 320);
            // It needs more where it is: with no layout asked for here.
            grown.setMinWidth(600);
        });
        // Told to the pane a step after the content asks to be laid out, not from in there...
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(600, JavaFxTestSupport.onFx(() -> pane.minWidth(-1)), 0.5);
        // ...and the pulse that follows gives it the room: nothing lays the pane out by hand.
        for (int i = 0; i < 100 && JavaFxTestSupport.onFx(pane::getWidth) < 600; i++) {
            Thread.sleep(30);
        }
        assertTrue(JavaFxTestSupport.onFx(pane::getWidth) + "", JavaFxTestSupport.onFx(pane::getWidth) >= 600);
    }

    @Test
    public void contentIsNotMeasuredFromInsideItsRequestForALayoutAndOnceForManyOfThem() throws Exception {
        // Counts how often it is asked its least width.
        int[] measured = new int[1];
        Region counting = JavaFxTestSupport.onFx(() -> new Region() {
            @Override
            protected double computeMinWidth(double height) {
                measured[0]++;
                return 300;
            }
        });
        Region inner = JavaFxTestSupport.onFx(() -> new Region());
        NbfxTabPane pane = JavaFxTestSupport.onFx(() -> new NbfxTabPane(PaneRole.DOCKED));
        JavaFxTestSupport.onFx(() -> {
            pane.getTabs().add(new Tab("tab", new StackPane(counting, inner)));
            SplitPane split = shown(Orientation.HORIZONTAL, pane);
            split.layout();
        });
        // Whatever was asked to show it has been answered by now.
        JavaFxTestSupport.onFx(() -> { });
        JavaFxTestSupport.onFx(() -> { });

        int[] inside = new int[1];
        JavaFxTestSupport.onFx(() -> {
            measured[0] = 0;
            // The content asks for a layout, again and again, as a view does while it is put
            // together: what holds it is told each time.
            for (int i = 0; i < 5; i++) {
                inner.setMinHeight(10 + i);
                counting.requestLayout();
            }
            // Not measured from in there: that is where it would be half put together, and
            // where asking the pane to lay out again goes wrong.
            inside[0] = measured[0];
        });
        assertEquals("measured from inside the request for a layout", 0, inside[0]);

        // In a step of its own, once: however many requests there were.
        JavaFxTestSupport.onFx(() -> { });
        int after = JavaFxTestSupport.onFx(() -> measured[0]);
        assertTrue("never measured afterwards", after >= 1);
        assertTrue("measured " + after + " times for one burst of requests", after <= 2);
    }

    @Test
    public void contentThatNeedsOtherRoomWhileThePaneIsLaidOutIsStillLaidOutAfterwards() throws Exception {
        NbfxTabPane pane = JavaFxTestSupport.onFx(() -> new NbfxTabPane(PaneRole.DOCKED));
        javafx.scene.layout.StackPane content = JavaFxTestSupport.onFx(() -> new javafx.scene.layout.StackPane());
        Region inner = JavaFxTestSupport.onFx(() -> content(100, 50));
        boolean[] once = new boolean[1];
        JavaFxTestSupport.onFx(() -> {
            content.setMinSize(300, 100);
            pane.getTabs().add(new Tab("tab", content));
            // Some way down from the root of the window, as a docked pane is: what the root is
            // asked while it is laid out is done in the next pulse, what a node in it is asked
            // is not.
            SplitPane split = new SplitPane(new StackPane(), pane);
            javafx.scene.layout.BorderPane window = new javafx.scene.layout.BorderPane(
                    new StackPane(new javafx.scene.layout.VBox(new StackPane(split))));
            Stage stage = new Stage();
            stage.setScene(new Scene(window, 1200, 800));
            stage.show();
            window.applyCss();
            window.layout();
            // As a view does that sizes itself by what is laid out beside it: the content comes to
            // need other room while the pane is in the middle of laying its parts out - here when
            // its header, laid out after the content, is.
            javafx.scene.Parent header = (javafx.scene.Parent) pane.getChildrenUnmodifiable().stream()
                    .filter(child -> child.getStyleClass().contains("tab-header-area")).findFirst().orElseThrow();
            header.needsLayoutProperty().addListener((observable, was, now) -> {
                if (!now && !once[0]) {
                    once[0] = true;
                    content.setMinWidth(340);
                }
            });
            header.requestLayout();
            window.layout();
            assertTrue("the content was not made to need other room during the layout", once[0]);
        });
        // Whatever the pane did of it then, what the content shows next is laid out by the pulse
        // that follows: not left as it is until something else has the window laid out.
        JavaFxTestSupport.onFx(() -> content.getChildren().add(inner));
        for (int i = 0; i < 100 && JavaFxTestSupport.onFx(() -> inner.getWidth()) == 0; i++) {
            Thread.sleep(30);
        }
        assertTrue("what was added to the content was never laid out", JavaFxTestSupport.onFx(() -> inner.getWidth()) > 0);
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(340, JavaFxTestSupport.onFx(() -> pane.minWidth(-1)), 0.5);
    }

    @Test
    public void aPaneOfWhatNeedsNextToNoRoomIsNotDraggedShut() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            // As a text or a tree: laid out in whatever there is.
            NbfxTabPane pane = new NbfxTabPane(PaneRole.DOCKED);
            pane.getTabs().add(new Tab("text", content(0, 0)));
            SplitPane split = shown(Orientation.HORIZONTAL, pane);

            assertEquals(NbfxTabPane.LEAST_WIDTH, pane.minWidth(-1), 0.5);
            assertEquals(NbfxTabPane.LEAST_HEIGHT, pane.minHeight(-1), 0.5);
            split.setDividerPositions(0.999);
            split.layout();
            assertTrue(pane.getWidth() + "", pane.getWidth() >= NbfxTabPane.LEAST_WIDTH);

            // And one that holds nothing yet, the same.
            pane.getTabs().clear();
            split.setDividerPositions(0.999);
            split.layout();
            assertEquals(NbfxTabPane.LEAST_WIDTH, pane.minWidth(-1), 0.5);
            assertTrue(pane.getWidth() + "", pane.getWidth() >= NbfxTabPane.LEAST_WIDTH);
        });
    }

    @Test
    public void thePanelATabSlidesInToKeepsNoLeastSize() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            // Sized by its own edge, not by a divider.
            NbfxTabPane slide = new NbfxTabPane(PaneRole.SLIDE);
            slide.getTabs().add(new Tab("wide", content(500, 400)));
            shown(Orientation.HORIZONTAL, slide);
            assertTrue(slide.minWidth(-1) + "", slide.minWidth(-1) < 100);
            assertTrue(slide.minHeight(-1) + "", slide.minHeight(-1) < 100);
        });
    }

    @Test
    public void contentThatNeedsOtherRoomAtTheSizeItHasIsFollowedToo() throws Exception {
        // The lower it is, the wider it has to be; and by how much may change.
        // Enough for it to need more than its least of 200 at any height the window gives it.
        double[] area = {400000};
        Region flowing = JavaFxTestSupport.onFx(() -> new Region() {
            @Override
            public Orientation getContentBias() {
                return Orientation.VERTICAL;
            }

            @Override
            protected double computeMinWidth(double height) {
                return height < 0 ? 200 : Math.max(200, area[0] / Math.max(height, 100));
            }

            @Override
            protected double computeMinHeight(double width) {
                return 100;
            }
        });
        // Counts how often the pane itself comes to need a layout: what its content asks for
        // stops at the region the skin shows it in, so that is the pane saying its content changed.
        int[] asked = new int[1];
        NbfxTabPane pane = JavaFxTestSupport.onFx(() -> new NbfxTabPane(PaneRole.DOCKED));
        JavaFxTestSupport.onFx(() -> pane.needsLayoutProperty().addListener((observable, was, now) -> {
            if (now) {
                asked[0]++;
            }
        }));
        JavaFxTestSupport.onFx(() -> {
            pane.getTabs().add(new Tab("flowing", flowing));
            SplitPane split = shown(Orientation.HORIZONTAL, pane);
            split.layout();
        });
        JavaFxTestSupport.onFx(() -> { });
        JavaFxTestSupport.onFx(() -> pane.getScene().getRoot().layout());
        JavaFxTestSupport.onFx(() -> { });
        // Asked to lay out once with nothing changed, so that what it needs is known to the
        // pane by now: what follows is told for a change, not for a first look.
        JavaFxTestSupport.onFx(flowing::requestLayout);
        JavaFxTestSupport.onFx(() -> { });
        JavaFxTestSupport.onFx(() -> pane.getScene().getRoot().layout());
        JavaFxTestSupport.onFx(() -> { });
        JavaFxTestSupport.onFx(() -> {
            asked[0] = 0;
            // What it needs at the height it has is another by now; asked for no height in
            // particular, it answers as before.
            double before = flowing.minWidth(flowing.getHeight());
            area[0] = 800000;
            assertEquals(200, flowing.minWidth(-1), 0.5);
            assertTrue(flowing.minWidth(flowing.getHeight()) + " after " + before,
                    flowing.minWidth(flowing.getHeight()) > before + 100);
            flowing.requestLayout();
            assertEquals("told from inside the request for a layout", 0, asked[0]);
        });
        // Followed all the same, a step later: the pane says that its content needs other room.
        JavaFxTestSupport.onFx(() -> { });
        assertTrue("the pane did not say that its content needs other room",
                JavaFxTestSupport.onFx(() -> asked[0]) >= 1);
    }

    @Test
    public void aPaneTakenOutOfItsWindowFollowsNothingAndMeasuresNothing() throws Exception {
        int[] measured = new int[1];
        Region counting = JavaFxTestSupport.onFx(() -> new Region() {
            @Override
            protected double computeMinWidth(double height) {
                measured[0]++;
                return 300;
            }
        });
        NbfxTabPane pane = JavaFxTestSupport.onFx(() -> new NbfxTabPane(PaneRole.DOCKED));
        SplitPane split = JavaFxTestSupport.onFx(() -> {
            pane.getTabs().add(new Tab("tab", new StackPane(counting)));
            SplitPane shown = shown(Orientation.HORIZONTAL, pane);
            shown.layout();
            return shown;
        });
        JavaFxTestSupport.onFx(() -> { });
        JavaFxTestSupport.onFx(() -> { });

        JavaFxTestSupport.onFx(() -> {
            // Asked to lay out, and discarded with its view before the step that measures it.
            counting.requestLayout();
            split.getItems().remove(pane);
            measured[0] = 0;
        });
        JavaFxTestSupport.onFx(() -> { });
        assertEquals("measured for a pane that is in no window", 0, (int) JavaFxTestSupport.onFx(() -> measured[0]));
        // And what its content asks for from then on is not told to it.
        JavaFxTestSupport.onFx(() -> {
            counting.requestLayout();
            counting.requestLayout();
        });
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(0, (int) JavaFxTestSupport.onFx(() -> measured[0]));
    }

    /** What a tab shows: a region that is laid out in no less than {@code width} by {@code height}. */
    private static Region content(double width, double height) {
        Region content = new Region();
        content.setMinSize(width, height);
        content.setPrefSize(width + 200, height + 200);
        return content;
    }

    /** {@code pane} after another, in a split pane that is shown and laid out. */
    private static SplitPane shown(Orientation orientation, NbfxTabPane pane) {
        SplitPane split = new SplitPane(new StackPane(), pane);
        split.setOrientation(orientation);
        Stage stage = new Stage();
        stage.setScene(new Scene(split, 1200, 800));
        stage.show();
        split.applyCss();
        split.layout();
        return split;
    }
}
