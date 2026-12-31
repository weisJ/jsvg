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

    private @Nullable PathIterator lookahead;
    private float closingTangentX;
    private float closingTangentY;
    private boolean closed;
    private float x;
    private float y;
    private float startX;
    private float startY;
    private float incomingTangentX;
    private float incomingTangentY;
    private float outgoingTangentX;
    private float outgoingTangentY;
    private float dx;
    private float dy;
    private float firstTangentX;
    private float firstTangentY;
    private float lastTangentX;
    private float lastTangentY;
    private @Nullable List<PendingMarker> pendingMarkers;

    MarkerRenderer(@NotNull Output output, @NotNull RenderContext context, @NotNull ShapeMarkerInfo markerInfo) {
        this.output = output;
        this.context = context;
        this.markerInfo = markerInfo;
    }

    void render(@NotNull Shape shape) {
        PathIterator iterator = shape.getPathIterator(null);
        if (hasAutomaticOrientation(markerInfo.markerStart) || hasAutomaticOrientation(markerInfo.markerMid)) {
            lookahead = shape.getPathIterator(null);
        }
        float[] args = new float[6];

        boolean firstSubpath = true;
        SubpathPosition position = SubpathPosition.MID;
        Marker markerToPaint = null;
        MarkerOrientation.MarkerType markerToPaintType = null;

        while (!iterator.isDone()) {
            int type = iterator.currentSegment(args);
            iterator.next();
            MarkerOrientation.MarkerType nextMarkerType = nextMarkerType(type, firstSubpath, iterator.isDone());

            float paintX = x;
            float paintY = y;
            dx = incomingTangentX;
            dy = incomingTangentY;
            if (type == PathIterator.SEG_MOVETO) {
                beginSubpath(markerToPaintType, markerToPaint, paintX, paintY, args);
                firstSubpath = false;
                position = SubpathPosition.START;
            } else {
                advanceSegment(type, args);
                paintSegmentStart(markerToPaintType, markerToPaint, paintX, paintY, position);
                position = SubpathPosition.MID;
                closed = type == PathIterator.SEG_CLOSE;
            }
            markerToPaint = markerForType(nextMarkerType);
            markerToPaintType = nextMarkerType;
        }
        dx = incomingTangentX;
        dy = incomingTangentY;
        finishPendingMarkers();
        paintVertex(markerToPaintType, markerToPaint, x, y, dx, dy, 0, 0, SubpathPosition.END);
    }

    private @NotNull MarkerOrientation.MarkerType nextMarkerType(int type, boolean firstSubpath, boolean lastSegment) {
        if (type == PathIterator.SEG_MOVETO && (firstSubpath || markerInfo.shouldPaintStartEndMarkersInMiddle)) {
            return MarkerOrientation.MarkerType.START;
        }
        if (lastSegment || (type == PathIterator.SEG_CLOSE && markerInfo.shouldPaintStartEndMarkersInMiddle)) {
            return MarkerOrientation.MarkerType.END;
        }
        return MarkerOrientation.MarkerType.MID;
    }

    private @Nullable Marker markerForType(@NotNull MarkerOrientation.MarkerType type) {
        switch (type) {
            case START:
                return markerInfo.markerStart;
            case MID:
                return markerInfo.markerMid;
            case END:
                return markerInfo.markerEnd;
            default:
                throw new IllegalStateException();
        }
    }

    private void beginSubpath(@Nullable MarkerOrientation.MarkerType previousType, @Nullable Marker previousMarker,
            float previousX, float previousY, float @NotNull [] args) {
        finishPendingMarkers();
        lastTangentX = 0;
        lastTangentY = 0;
        incomingTangentX = 0;
        incomingTangentY = 0;
        x = startX = args[0];
        y = startY = args[1];
        paintVertex(previousType, previousMarker, previousX, previousY, dx, dy, 0, 0, SubpathPosition.END);
        setFirstTangent(0, 0, true);
        readClosingTangent(startX, startY, args);
        closed = false;
    }

    private void advanceSegment(int type, float @NotNull [] args) {
        switch (type) {
            case PathIterator.SEG_LINETO:
                advanceLine(args[0], args[1]);
                break;
            case PathIterator.SEG_QUADTO:
                advanceCurve(args, 2);
                break;
            case PathIterator.SEG_CUBICTO:
                advanceCurve(args, 4);
                break;
            case PathIterator.SEG_CLOSE:
                advanceLine(startX, startY);
                break;
            default:
                throw new IllegalStateException();
        }
    }

    private void advanceLine(float endX, float endY) {
        outgoingTangentX = incomingTangentX = endX - x;
        outgoingTangentY = incomingTangentY = endY - y;
        x = endX;
        y = endY;
    }

    private void advanceCurve(float @NotNull [] args, int end) {
        for (int i = 0; i <= end; i += 2) {
            outgoingTangentX = args[i] - x;
            outgoingTangentY = args[i + 1] - y;
            if (outgoingTangentX != 0 || outgoingTangentY != 0) break;
        }
        int control = incomingControl(args, end);
        incomingTangentX = args[end] - coordinateOr(args, control, 0, x);
        incomingTangentY = args[end + 1] - coordinateOr(args, control, 1, y);
        x = args[end];
        y = args[end + 1];
    }

    private void paintSegmentStart(@Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker,
            float paintX, float paintY, @NotNull SubpathPosition position) {
        if (outgoingTangentX == 0 && outgoingTangentY == 0 && incomingTangentX == 0 && incomingTangentY == 0) {
            pushPendingMarker(type, marker, paintX, paintY, position);
            return;
        }
        setFirstTangent(outgoingTangentX, outgoingTangentY, false);
        setCurrentTangent(outgoingTangentX, outgoingTangentY);
        paintVertex(type, marker, paintX, paintY, dx, dy, outgoingTangentX, outgoingTangentY, position);
        setCurrentTangent(incomingTangentX, incomingTangentY);
    }

    private static boolean hasAutomaticOrientation(@Nullable Marker marker) {
        return marker != null && marker.orientation().isAutomatic();
    }

    private static int incomingControl(float @NotNull [] args, int end) {
        for (int i = end - 2; i >= 0; i -= 2) {
            if (args[i] != args[end] || args[i + 1] != args[end + 1]) return i;
        }
        return -1;
    }

    private void readClosingTangent(float startX, float startY, float @NotNull [] args) {
        closingTangentX = 0;
        closingTangentY = 0;
        if (lookahead == null || lookahead.isDone()) return;

        // Leave the lookahead at the next moveto, ready for the next subpath.
        lookahead.next();
        float lookaheadX = startX;
        float lookaheadY = startY;
        float lastX = 0;
        float lastY = 0;
        boolean lookaheadClosed = false;
        while (!lookahead.isDone()) {
            int type = lookahead.currentSegment(args);
            if (type == PathIterator.SEG_MOVETO) break;

            int end = segmentEndIndex(type);
            float endX = coordinateOr(args, end, 0, startX);
            float endY = coordinateOr(args, end, 1, startY);
            int control = incomingControl(args, end);
            float tangentX = endX - coordinateOr(args, control, 0, lookaheadX);
            float tangentY = endY - coordinateOr(args, control, 1, lookaheadY);
            if (tangentX != 0 || tangentY != 0) {
                lastX = tangentX;
                lastY = tangentY;
            }
            lookaheadX = endX;
            lookaheadY = endY;
            lookaheadClosed = type == PathIterator.SEG_CLOSE;
            lookahead.next();
        }
        if (lookaheadClosed) {
            closingTangentX = lastX;
            closingTangentY = lastY;
        }
    }

    private static int segmentEndIndex(int type) {
        switch (type) {
            case PathIterator.SEG_LINETO:
                return 0;
            case PathIterator.SEG_QUADTO:
                return 2;
            case PathIterator.SEG_CUBICTO:
                return 4;
            case PathIterator.SEG_CLOSE:
                return -1;
            default:
                throw new IllegalStateException();
        }
    }

    private static float coordinateOr(float @NotNull [] args, int point, int axis, float fallback) {
        return point < 0 ? fallback : args[point + axis];
    }

    private void paintVertex(@Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker,
            float x, float y, float dxIn, float dyIn, float dxOut, float dyOut, @NotNull SubpathPosition position) {
        switch (position) {
            case START:
                paintSubpathStart(type, marker, x, y, dxIn, dyIn, dxOut, dyOut);
                break;
            case MID:
                paintSingleMarker(markerInfo.node, context, output, type, marker, x, y, dxIn, dyIn, dxOut, dyOut);
                break;
            case END:
                paintSubpathEnd(type, marker, x, y, dxIn, dyIn);
                break;
        }
    }

    private void paintSubpathStart(@Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker,
            float x, float y, float dxIn, float dyIn, float dxOut, float dyOut) {
        if ((closingTangentX != 0 || closingTangentY != 0) && hasAutomaticOrientation(marker)) {
            paintSingleMarker(markerInfo.node, context, output, type, marker, x, y,
                    closingTangentX, closingTangentY, dxOut, dyOut, true);
        } else {
            paintSingleMarker(markerInfo.node, context, output, type, marker, x, y, dxIn, dyIn, dxOut, dyOut);
        }
    }

    private void paintSubpathEnd(@Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker,
            float x, float y, float dxIn, float dyIn) {
        if (closed) {
            // The final vertex of a closed subpath joins the closing and opening segments.
            paintSingleMarker(markerInfo.node, context, output, MarkerOrientation.MarkerType.MID, marker,
                    x, y, dxIn, dyIn, firstTangentX, firstTangentY);
        } else {
            paintSingleMarker(markerInfo.node, context, output, type, marker, x, y, dxIn, dyIn, 0, 0);
        }
    }

    private boolean hasPendingMarkers() {
        return pendingMarkers != null && !pendingMarkers.isEmpty();
    }

    private void pushPendingMarker(@Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker,
            float x, float y, @NotNull SubpathPosition position) {
        if (pendingMarkers == null) pendingMarkers = new ArrayList<>();
        pendingMarkers.add(new PendingMarker(type, marker, x, y, position));
    }

    private void setFirstTangent(float tangentX, float tangentY, boolean first) {
        if (!first && (firstTangentX != 0 || firstTangentY != 0)) return;
        firstTangentX = tangentX;
        firstTangentY = tangentY;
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
                paintVertex(pending.type, pending.marker, pending.x, pending.y, dxIn, dyIn, dxBefore, dyBefore,
                        pending.position);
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

    private enum SubpathPosition {
        START,
        MID,
        END
    }

    private static final class PendingMarker {
        private final @Nullable MarkerOrientation.MarkerType type;
        private final @Nullable Marker marker;
        private final float x;
        private final float y;

        private final @NotNull SubpathPosition position;

        private PendingMarker(@Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker, float x, float y,
                @NotNull SubpathPosition position) {
            this.type = type;
            this.marker = marker;
            this.x = x;
            this.y = y;
            this.position = position;
        }
    }

    static void paintSingleMarker(@NotNull ShapeNode shapeNode, @NotNull RenderContext context,
            @NotNull Output output, @Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker,
            float x, float y, float dxIn, float dyIn, float dxOut, float dyOut) {
        paintSingleMarker(shapeNode, context, output, type, marker, x, y, dxIn, dyIn, dxOut, dyOut, false);
    }

    private static void paintSingleMarker(@NotNull ShapeNode shapeNode, @NotNull RenderContext context,
            @NotNull Output output, @Nullable MarkerOrientation.MarkerType type, @Nullable Marker marker,
            float x, float y, float dxIn, float dyIn, float dxOut, float dyOut, boolean atClosedStart) {
        if (marker == null) return;
        Objects.requireNonNull(type, "type");

        MarkerOrientation orientation = marker.orientation();
        float rotation = atClosedStart
                ? orientation.orientationAtClosedStart(type, dxIn, dyIn, dxOut, dyOut)
                : orientation.orientationFor(type, dxIn, dyIn, dxOut, dyOut);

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
