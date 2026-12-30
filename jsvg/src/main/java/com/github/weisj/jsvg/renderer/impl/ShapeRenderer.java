/*
 * MIT License
 *
 * Copyright (c) 2021-2026 Jannis Weis
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of this software and
 * associated documentation files (the "Software"), to deal in the Software without restriction,
 * including without limitation the rights to use, copy, modify, merge, publish, distribute,
 * sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all copies or
 * substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT
 * NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM,
 * DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 *
 */
package com.github.weisj.jsvg.renderer.impl;

import java.awt.*;
import java.awt.geom.*;
import java.util.Set;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.github.weisj.jsvg.attributes.MarkerOrientation;
import com.github.weisj.jsvg.attributes.PaintOrder;
import com.github.weisj.jsvg.attributes.VectorEffect;
import com.github.weisj.jsvg.geometry.util.GeometryUtil;
import com.github.weisj.jsvg.nodes.Marker;
import com.github.weisj.jsvg.nodes.ShapeNode;
import com.github.weisj.jsvg.paint.SVGPaint;
import com.github.weisj.jsvg.renderer.RenderContext;
import com.github.weisj.jsvg.renderer.impl.context.RenderContextAccessor;
import com.github.weisj.jsvg.renderer.output.Output;

public final class ShapeRenderer {
    private ShapeRenderer() {}

    private static final class PaintWithOpacity {
        private final @NotNull SVGPaint paint;
        private final float opacity;

        private PaintWithOpacity(@NotNull SVGPaint paint, float opacity) {
            this.paint = paint;
            this.opacity = opacity;
        }

        boolean isVisible(@NotNull RenderContext context) {
            return opacity > 0 && paint.isVisible(context);
        }
    }

    public static final class PaintShape {
        private final @NotNull Shape shape;
        private final @Nullable Rectangle2D bounds;

        public PaintShape(@NotNull Shape shape, @Nullable Rectangle2D bounds) {
            this.shape = shape;
            this.bounds = bounds;
        }
    }

    public static final class ShapePaintContext {
        private final @NotNull RenderContext context;
        private final @NotNull Set<VectorEffect> vectorEffects;
        private final @NotNull Stroke stroke;
        private final @Nullable AffineTransform transform;

        public ShapePaintContext(@NotNull RenderContext context, @NotNull Set<VectorEffect> vectorEffects,
                @NotNull Stroke stroke, @Nullable AffineTransform transform) {
            this.context = context;
            this.vectorEffects = vectorEffects;
            this.stroke = stroke;
            this.transform = transform;
        }
    }

    public static final class ShapeMarkerInfo {
        final @NotNull ShapeNode node;
        final @Nullable Marker markerStart;
        final @Nullable Marker markerMid;
        final @Nullable Marker markerEnd;
        final boolean shouldPaintStartEndMarkersInMiddle;

        public ShapeMarkerInfo(@NotNull ShapeNode node, @Nullable Marker markerStart, @Nullable Marker markerMid,
                @Nullable Marker markerEnd, boolean shouldPaintStartEndMarkersInMiddle) {
            this.node = node;
            this.markerStart = markerStart;
            this.markerMid = markerMid;
            this.markerEnd = markerEnd;
            this.shouldPaintStartEndMarkersInMiddle = shouldPaintStartEndMarkersInMiddle;
        }
    }

    public static void renderWithPaintOrder(@NotNull Output output, boolean canBeFilledHint,
            @NotNull PaintOrder paintOrder, @NotNull ShapePaintContext shapePaintContext,
            @NotNull PaintShape paintShape, @Nullable ShapeMarkerInfo markerInfo) {
        Set<VectorEffect> vectorEffects = shapePaintContext.vectorEffects;
        VectorEffect.applyEffects(shapePaintContext.vectorEffects, output,
                shapePaintContext.context, shapePaintContext.transform);
        Output.SafeState safeState = output.safeState();

        // FIXME: Opacity should be uniform on fill and stroke. Fill shouldn't be visible beneath stroke.
        boolean fillPainted = false;
        for (PaintOrder.Phase phase : paintOrder.phases()) {
            RenderContext phaseContext =
                    RenderContextAccessor.instance().deriveForChildGraphics(shapePaintContext.context);
            switch (phase) {
                case FILL:
                    if (canBeFilledHint) {
                        ShapeRenderer.renderShapeFill(phaseContext, output, paintShape);
                    }
                    fillPainted = true;
                    break;
                case STROKE:
                    PaintShape strokeShape = null;
                    Shape shape = paintShape.shape;
                    if (VectorEffect.shouldApplyNonScalingStroke(vectorEffects)) {
                        Shape stroked = VectorEffect.nonScalingStrokeShape(shapePaintContext.vectorEffects,
                                output.transform(), phaseContext, shapePaintContext.stroke, paintShape.shape);
                        strokeShape = new PaintShape(stroked, stroked.getBounds2D());
                    }
                    ShapeRenderer.renderShapeStroke(phaseContext, output,
                            new PaintShape(shape, paintShape.bounds),
                            strokeShape, shapePaintContext.stroke,
                            !fillPainted && canBeFilledHint);
                    break;
                case MARKERS:
                    if (markerInfo != null) renderMarkers(output, phaseContext, paintShape, markerInfo);
                    break;
            }
            safeState.restore();
        }
    }

    private static void renderMarkers(@NotNull Output output, @NotNull RenderContext context,
            @NotNull PaintShape paintShape, @NotNull ShapeMarkerInfo markerInfo) {
        if (markerInfo.markerStart == null && markerInfo.markerMid == null && markerInfo.markerEnd == null) return;
        new MarkerRenderer(output, context, markerInfo).render(paintShape.shape.getPathIterator(null));
    }

    private static boolean isStrokeVisible(@NotNull RenderContext context,
            @Nullable Stroke stroke, @NotNull PaintWithOpacity paintWithOpacity) {
        if (stroke == null) return false;
        // SVG paints nothing for width 0; BasicStroke would draw a hairline
        if (stroke instanceof BasicStroke && ((BasicStroke) stroke).getLineWidth() <= 0) return false;
        return paintWithOpacity.isVisible(context);
    }

    private static void renderShapeStroke(@NotNull RenderContext context, @NotNull Output output,
            @NotNull PaintShape paintShape, @Nullable PaintShape strokeShape,
            @Nullable Stroke stroke, boolean willBeFilledAfterwards) {
        PaintWithOpacity paintWithOpacity = new PaintWithOpacity(context.strokePaint(), context.strokeOpacity());
        if (!isStrokeVisible(context, stroke, paintWithOpacity)) return;
        output.applyOpacity(paintWithOpacity.opacity);
        output.setStroke(stroke);

        PaintShape strokeShapeToPaint =
                computeEffectiveStrokeShape(context, output, paintShape, strokeShape, stroke, willBeFilledAfterwards);

        if (strokeShapeToPaint != null) {
            paintWithOpacity.paint.fillShape(output, context, strokeShapeToPaint.shape, strokeShapeToPaint.bounds);
        } else {
            paintWithOpacity.paint.drawShape(output, context, paintShape.shape, paintShape.bounds);
        }

    }

    private static PaintShape computeEffectiveStrokeShape(@NotNull RenderContext context, @NotNull Output output,
            @NotNull PaintShape paintShape, @Nullable PaintShape strokeShape, @NotNull Stroke stroke,
            boolean willBeFilledAfterwards) {
        PaintShape strokeShapeToPaint = strokeShape;

        boolean removeFillArea = output.hasMaskedPaint()
                && willBeFilledAfterwards
                && context.fillPaint().isVisible(context)
                && context.fillOpacity() == 1
                && output.currentOpacity() == 1;
        if (removeFillArea) {
            Area s = new Area(strokeShape != null
                    ? strokeShape.shape
                    : stroke.createStrokedShape(paintShape.shape));
            s.subtract(new Area(paintShape.shape));
            Rectangle2D strokedBounds = paintShape.bounds;
            if (strokedBounds != null) {
                if (stroke instanceof BasicStroke) {
                    strokedBounds = GeometryUtil.grow(strokedBounds, ((BasicStroke) stroke).getLineWidth() / 2);
                } else {
                    strokedBounds = s.getBounds2D();
                }
            }
            strokeShapeToPaint = new PaintShape(s, strokedBounds);
        }
        return strokeShapeToPaint;
    }

    private static void renderShapeFill(@NotNull RenderContext context, @NotNull Output output,
            @NotNull PaintShape paintShape) {
        PaintWithOpacity paintWithOpacity = new PaintWithOpacity(context.fillPaint(), context.fillOpacity());
        if (!paintWithOpacity.isVisible(context)) return;
        output.applyOpacity(paintWithOpacity.opacity);
        paintWithOpacity.paint.fillShape(output, context, paintShape.shape, paintShape.bounds);
    }

    public static void paintSingleMarker(@NotNull ShapeNode shapeNode, @NotNull RenderContext context,
            @NotNull Output output, @Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker,
            float x, float y, float dxIn, float dyIn, float dxOut, float dyOut) {
        MarkerRenderer.paintSingleMarker(shapeNode, context, output, type, marker, x, y, dxIn, dyIn, dxOut, dyOut);
    }
}
