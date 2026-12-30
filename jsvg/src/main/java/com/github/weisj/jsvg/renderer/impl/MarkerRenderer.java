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
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.github.weisj.jsvg.attributes.MarkerOrientation;
import com.github.weisj.jsvg.nodes.Marker;
import com.github.weisj.jsvg.nodes.ShapeNode;
import com.github.weisj.jsvg.renderer.RenderContext;
import com.github.weisj.jsvg.renderer.impl.ShapeRenderer.ShapeMarkerInfo;
import com.github.weisj.jsvg.renderer.impl.context.RenderContextAccessor;
import com.github.weisj.jsvg.renderer.output.Output;
import com.github.weisj.jsvg.view.FloatSize;

final class MarkerRenderer {
    private static final boolean DEBUG_MARKERS = false;

    private final @NotNull Output output;
    private final @NotNull RenderContext context;
    private final @NotNull ShapeMarkerInfo markerInfo;

    private boolean finishedPainting;
    private float dx;
    private float dy;
    private float lastTangentX;
    private float lastTangentY;
    private @Nullable List<PendingMarker> pendingMarkers;

    MarkerRenderer(@NotNull Output output, @NotNull RenderContext context, @NotNull ShapeMarkerInfo markerInfo) {
        this.output = output;
        this.context = context;
        this.markerInfo = markerInfo;
    }

    void render(@NotNull PathIterator iterator) {
        float[] args = new float[6];

        float x = 0;
        float y = 0;
        float xStart = 0;
        float yStart = 0;

        float dxIn = 0;
        float dyIn = 0;
        float dxOut;
        float dyOut;

        Marker start = markerInfo.markerStart;
        Marker mid = markerInfo.markerMid;
        Marker end = markerInfo.markerEnd;

        Marker markerToPaint = null;
        MarkerOrientation.MarkerType markerToPaintType = null;

        while (!isDone(iterator)) {
            int type = iterator.currentSegment(args);
            iterator.next();

            boolean lastSegment = isDone(iterator);
            Marker nextMarker = lastSegment ? end : mid;
            MarkerOrientation.MarkerType nextMarkerType = lastSegment
                    ? MarkerOrientation.MarkerType.END
                    : MarkerOrientation.MarkerType.MID;

            float xPaint = x;
            float yPaint = y;
            dx = dxIn;
            dy = dyIn;

            switch (type) {
                case PathIterator.SEG_MOVETO:
                    finishPendingMarkers();
                    lastTangentX = 0;
                    lastTangentY = 0;
                    dxIn = 0;
                    dyIn = 0;
                    x = xStart = args[0];
                    y = yStart = args[1];
                    if (markerInfo.shouldPaintStartEndMarkersInMiddle || markerToPaint == null) {
                        nextMarker = start;
                        nextMarkerType = MarkerOrientation.MarkerType.START;
                    }
                    paintMarker(markerToPaintType, markerToPaint, xPaint, yPaint, 0, 0, dx, dy);
                    markerToPaint = nextMarker;
                    markerToPaintType = nextMarkerType;
                    continue;
                case PathIterator.SEG_LINETO:
                    dxOut = dxIn = args[0] - x;
                    dyOut = dyIn = args[1] - y;
                    x = args[0];
                    y = args[1];
                    break;
                case PathIterator.SEG_QUADTO:
                    dxOut = args[0] - x;
                    dyOut = args[1] - y;
                    dxIn = args[2] - args[0];
                    dyIn = args[3] - args[1];
                    if (dxOut == 0 && dyOut == 0) {
                        dxOut = args[2] - x;
                        dyOut = args[3] - y;
                    }
                    if (dxIn == 0 && dyIn == 0) {
                        dxIn = args[2] - x;
                        dyIn = args[3] - y;
                    }
                    x = args[2];
                    y = args[3];
                    break;
                case PathIterator.SEG_CUBICTO:
                    dxOut = args[0] - x;
                    dyOut = args[1] - y;
                    if (dxOut == 0 && dyOut == 0) {
                        dxOut = args[2] - x;
                        dyOut = args[3] - y;
                        if (dxOut == 0 && dyOut == 0) {
                            dxOut = args[4] - x;
                            dyOut = args[5] - y;
                        }
                    }
                    dxIn = args[4] - args[2];
                    dyIn = args[5] - args[3];
                    if (dxIn == 0 && dyIn == 0) {
                        dxIn = args[4] - args[0];
                        dyIn = args[5] - args[1];
                        if (dxIn == 0 && dyIn == 0) {
                            dxIn = args[4] - x;
                            dyIn = args[5] - y;
                        }
                    }
                    x = args[4];
                    y = args[5];
                    break;
                case PathIterator.SEG_CLOSE:
                    dxOut = dxIn = xStart - x;
                    dyOut = dyIn = yStart - y;
                    x = xStart;
                    y = yStart;
                    if (markerInfo.shouldPaintStartEndMarkersInMiddle) {
                        nextMarker = end;
                        nextMarkerType = MarkerOrientation.MarkerType.END;
                    }
                    break;
                default:
                    throw new IllegalStateException();
            }

            boolean needToDeferPaintingDueToMissingTangent = dxOut == 0 && dyOut == 0 && dxIn == 0 && dyIn == 0;
            if (needToDeferPaintingDueToMissingTangent) {
                pushPendingMarker(markerToPaintType, markerToPaint, xPaint, yPaint);
            } else {
                setCurrentTangent(dxOut, dyOut);
                paintMarker(markerToPaintType, markerToPaint, xPaint, yPaint, dx, dy, dxOut, dyOut);
                setCurrentTangent(dxIn, dyIn);
            }

            markerToPaint = nextMarker;
            markerToPaintType = nextMarkerType;
        }
        dx = dxIn;
        dy = dyIn;
        finishPendingMarkers();
        paintMarker(markerToPaintType, markerToPaint, x, y, dx, dy, 0, 0);
    }

    private boolean isDone(@NotNull PathIterator iterator) {
        return finishedPainting || iterator.isDone();
    }

    private void paintMarker(@Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker,
            float x, float y, float dxIn, float dyIn, float dxOut, float dyOut) {
        if (finishedPainting || marker == null) return;
        paintSingleMarker(markerInfo.node, context, output, type, marker, x, y, dxIn, dyIn, dxOut, dyOut);
        // If we only need to paint the start marker, we can stop after painting it.
        finishedPainting = markerInfo.markerMid == null && markerInfo.markerEnd == null;
    }

    private boolean hasPendingMarkers() {
        return pendingMarkers != null && !pendingMarkers.isEmpty();
    }

    private void pushPendingMarker(@Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker,
            float x, float y) {
        if (pendingMarkers == null) pendingMarkers = new ArrayList<>();
        pendingMarkers.add(new PendingMarker(type, marker, x, y));
    }

    private void setCurrentTangent(float tangentX, float tangentY) {
        if (tangentX == 0 && tangentY == 0) return;
        if (hasPendingMarkers()) {
            assert pendingMarkers != null;
            boolean hasPrevious = lastTangentX != 0 || lastTangentY != 0;
            float dxBefore = hasPrevious ? lastTangentX : tangentX;
            float dyBefore = hasPrevious ? lastTangentY : tangentY;
            // The first vertex has the preceding direction on both sides. Interior vertices
            // arrive from the following direction and leave in the preceding direction.
            float dxIn = dxBefore;
            float dyIn = dyBefore;
            for (PendingMarker pending : pendingMarkers) {
                paintMarker(pending.type, pending.marker, pending.x, pending.y, dxIn, dyIn, dxBefore, dyBefore);
                dxIn = tangentX;
                dyIn = tangentY;
            }
            pendingMarkers.clear();

            // The last vertex of a zero-length run takes its incoming direction from the
            // following segment. At an ordinary corner, keep the preceding segment's end tangent.
            dx = tangentX;
            dy = tangentY;
        }
        lastTangentX = tangentX;
        lastTangentY = tangentY;
    }

    private void finishPendingMarkers() {
        if (!hasPendingMarkers()) return;
        // A trailing run uses the last available direction, or positive X for an entirely empty run.
        boolean hasTangent = lastTangentX != 0 || lastTangentY != 0;
        setCurrentTangent(hasTangent ? lastTangentX : 1, lastTangentY);
    }

    private static final class PendingMarker {
        private final @Nullable MarkerOrientation.MarkerType type;
        private final @Nullable Marker marker;
        private final float x;
        private final float y;

        private PendingMarker(@Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker, float x, float y) {
            this.type = type;
            this.marker = marker;
            this.x = x;
            this.y = y;
        }
    }

    static void paintSingleMarker(@NotNull ShapeNode shapeNode, @NotNull RenderContext context,
            @NotNull Output output, @Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker,
            float x, float y, float dxIn, float dyIn, float dxOut, float dyOut) {
        if (marker == null) return;
        Objects.requireNonNull(type, "type");

        MarkerOrientation orientation = marker.orientation();
        float rotation = orientation.orientationFor(type, dxIn, dyIn, dxOut, dyOut);

        Output markerOutput = output.createChild();
        RenderContext markerContext = RenderContextAccessor.instance().deriveForChildGraphics(context);

        markerContext.translate(markerOutput, x, y);

        if (DEBUG_MARKERS) {
            markerOutput.debugPaint(g -> paintDebugMarker(markerContext, g, marker, rotation));
        }
        markerContext.rotate(markerOutput, rotation);

        NodeRenderer.renderNode(marker, markerContext, markerOutput, shapeNode);

        markerOutput.dispose();
    }

    private static void paintDebugMarker(@NotNull RenderContext context, @NotNull Graphics2D g,
            @NotNull Marker marker, float rotation) {
        FloatSize size = marker.size(context);

        Path2D p = new Path2D.Float();
        p.moveTo(0, size.height / 2f);
        p.lineTo(size.width, size.height / 2f);
        p.moveTo(0.8 * size.width, 0.35f * size.height);
        p.lineTo(size.width, size.height / 2f);
        p.lineTo(0.8 * size.width, 0.65f * size.height);

        g.setStroke(new BasicStroke(0.5f));

        g.setColor(Color.MAGENTA.darker().darker());
        g.draw(new Rectangle2D.Float(0, 0, size.width, size.height));
        g.draw(p);

        g.rotate(rotation);

        g.setColor(Color.MAGENTA);
        g.draw(new Rectangle2D.Float(0, 0, size.width, size.height));
        g.draw(p);
    }
}
