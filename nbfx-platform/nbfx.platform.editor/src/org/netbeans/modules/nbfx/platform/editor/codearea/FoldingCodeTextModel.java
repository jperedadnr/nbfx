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
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import jfx.incubator.scene.control.richtext.model.FoldRange;
import org.netbeans.api.nbfx.editor.FoldRegion;
import org.netbeans.spi.nbfx.editor.BaseSyntaxDecorator;

/**
 * The model of an editor buffer: a {@link CodeTextModel} that tells the code area what can be
 * folded, from the {@link FoldRegion}s its language's decorator detects.
 * <p>
 * The code area folds whole paragraphs and shows the first one of a collapsed range, so a region
 * that {@linkplain FoldRegion.FoldType#closesOnLastLine() closes on its last line} is folded up to
 * the line before: the closing brace or tag stays shown, with whatever follows it
 * (<code>} else {</code>). Of the regions that start on the same line only the outermost can be
 * folded, as there is one toggle per line.
 */
final class FoldingCodeTextModel extends CodeTextModel {

    private BaseSyntaxDecorator foldSource;

    /** Sets the decorator whose fold regions this model offers; {@code null} for none. */
    void setFoldSource(BaseSyntaxDecorator decorator) {
        this.foldSource = decorator;
    }

    @Override
    public boolean isFoldingSupported() {
        return true;
    }

    @Override
    public List<FoldRange> getFoldRanges(int start, int end) {
        List<FoldRange> ranges = new ArrayList<>();
        int last = -1;
        for (FoldRegion region : foldRegions()) {
            if (region.startLine() > end) {
                break;
            }
            FoldRange range = toRange(region);
            if (range != null && range.start() >= start && range.start() != last) {
                ranges.add(range);
                last = range.start();
            }
        }
        return ranges;
    }

    /** Every range that can be folded, by start line. */
    List<FoldRange> allFoldRanges() {
        return getFoldRanges(0, Integer.MAX_VALUE);
    }

    /** The regions of the current text, by start line; empty without a fold source. */
    List<FoldRegion> foldRegions() {
        if (foldSource == null || size() == 0) {
            return List.of();
        }
        List<FoldRegion> regions = foldSource.foldRegions(this);
        int size = size();
        // the decorator's source may be a moment behind the model: never past the document
        return regions.stream().filter(r -> r.endLine() < size).toList();
    }

    /** The paragraphs the code area folds for {@code region}, or {@code null} when none would be hidden. */
    static FoldRange toRange(FoldRegion region) {
        int end = region.type().closesOnLastLine() ? region.endLine() - 1 : region.endLine();
        return end > region.startLine() ? new FoldRange(region.startLine(), end) : null;
    }
}
