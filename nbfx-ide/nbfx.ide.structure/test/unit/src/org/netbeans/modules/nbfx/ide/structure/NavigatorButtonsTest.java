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
package org.netbeans.modules.nbfx.ide.structure;

import javafx.scene.control.Button;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToolBar;
import javafx.scene.layout.Region;
import org.junit.Test;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The icon buttons every panel of the Navigator makes with {@link NavigatorButtons}: the filters
 * of the XML and Maven panels and of the members of a class among them.
 */
public class NavigatorButtonsTest {

    @Test
    public void anIconButtonIsAStopOfTheKeyboardAndNamedByItsTooltip() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            Region icon = new Region();
            ToggleButton filter = NavigatorButtons.toggle(icon, "Show Attributes");
            // Not for the mouse alone, and not an icon alone for who does not see it.
            assertTrue(filter.isFocusTraversable());
            assertEquals("Show Attributes", filter.getAccessibleText());
            assertEquals("Show Attributes", filter.getTooltip().getText());
            assertSame(icon, filter.getGraphic());
            assertTrue(filter.getStyleClass().contains("navigator-tool-button"));

            // A button of the header of a panel, made the same way.
            Button open = new Button();
            NavigatorButtons.decorate(open, new Region(), "Open Javadoc");
            assertTrue(open.isFocusTraversable());
            assertEquals("Open Javadoc", open.getAccessibleText());

            // In the bar of the filters they are its stops, in their order.
            ToolBar bar = NavigatorButtons.filterBar(filter, open);
            assertTrue(bar.getItems().stream().allMatch(item -> item.isFocusTraversable()));
        });
    }
}
