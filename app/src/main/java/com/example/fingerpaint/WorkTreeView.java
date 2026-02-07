package com.example.fingerpaint;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.HashMap;
import java.util.Map;

/**
 * Custom View that renders the StrokeNode undo tree as a visual node graph.
 * Layout: top-to-bottom, branching left-to-right. Each node is a colored circle
 * representing the stroke at that point. The current node is highlighted.
 * Supports 2D panning for large trees and tap-to-navigate.
 */
public class WorkTreeView extends View {

    private static final float NODE_RADIUS = 16f; // dp
    private static final float H_SPACING = 48f;   // dp
    private static final float V_SPACING = 56f;   // dp
    private static final float CLEAR_ICON_SIZE = 8f; // dp

    private PaintView.StrokeNode root;
    private PaintView.StrokeNode currentNode;
    private OnNodeClickListener nodeClickListener;

    private final Map<PaintView.StrokeNode, float[]> nodePositions = new HashMap<>();
    private float treeWidth, treeHeight;

    // 2D scroll offset
    private float scrollX = 0f;
    private float scrollY = 0f;
    private float downX, downY;       // ACTION_DOWN position (for tap detection)
    private float lastTouchX, lastTouchY;
    private static final float TAP_SLOP = 12f; // dp

    private final Paint nodePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint clearMarkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rootPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float density;
    private float nodeRadiusPx, hSpacingPx, vSpacingPx, clearIconPx, tapSlopPx;

    public interface OnNodeClickListener {
        void onNodeClick(PaintView.StrokeNode node);
    }

    public WorkTreeView(Context context) {
        this(context, null);
    }

    public WorkTreeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        density = getResources().getDisplayMetrics().density;
        nodeRadiusPx = NODE_RADIUS * density;
        hSpacingPx = H_SPACING * density;
        vSpacingPx = V_SPACING * density;
        clearIconPx = CLEAR_ICON_SIZE * density;
        tapSlopPx = TAP_SLOP * density;

        edgePaint.setColor(0xFF999999);
        edgePaint.setStrokeWidth(2f * density);
        edgePaint.setStyle(Paint.Style.STROKE);

        highlightPaint.setColor(0xFF2196F3);
        highlightPaint.setStyle(Paint.Style.STROKE);
        highlightPaint.setStrokeWidth(3f * density);

        clearMarkPaint.setColor(0xFF999999);
        clearMarkPaint.setStrokeWidth(2.5f * density);
        clearMarkPaint.setStrokeCap(Paint.Cap.ROUND);

        rootPaint.setColor(0xFF666666);
        rootPaint.setStyle(Paint.Style.FILL);
    }

    public void setOnNodeClickListener(OnNodeClickListener listener) {
        this.nodeClickListener = listener;
    }

    public void setTreeData(PaintView.StrokeNode root, PaintView.StrokeNode currentNode) {
        this.root = root;
        this.currentNode = currentNode;
        layoutTree();
        scrollToCurrentNode();
        invalidate();
    }

    private void layoutTree() {
        nodePositions.clear();
        if (root == null) {
            treeWidth = 0;
            treeHeight = 0;
            return;
        }
        float topPadding = nodeRadiusPx + 8 * density;
        float leftPadding = nodeRadiusPx + 8 * density;

        float[] nextX = {leftPadding};
        assignPositions(root, 0, nextX, topPadding);

        treeWidth = nextX[0] + nodeRadiusPx;
        float maxY = 0;
        for (float[] pos : nodePositions.values()) {
            if (pos[1] > maxY) maxY = pos[1];
        }
        treeHeight = maxY + nodeRadiusPx + 8 * density;
    }

    private void assignPositions(PaintView.StrokeNode node, int depth,
                                  float[] nextX, float topPadding) {
        float y = topPadding + depth * vSpacingPx;

        if (node.children.isEmpty()) {
            float x = nextX[0];
            nodePositions.put(node, new float[]{x, y});
            nextX[0] = x + hSpacingPx;
        } else {
            float firstChildX = Float.MAX_VALUE;
            float lastChildX = Float.MIN_VALUE;
            for (PaintView.StrokeNode child : node.children) {
                assignPositions(child, depth + 1, nextX, topPadding);
                float[] childPos = nodePositions.get(child);
                if (childPos != null) {
                    firstChildX = Math.min(firstChildX, childPos[0]);
                    lastChildX = Math.max(lastChildX, childPos[0]);
                }
            }
            float x = (firstChildX + lastChildX) / 2f;
            nodePositions.put(node, new float[]{x, y});
        }
    }

    /** Auto-scroll so the current node is visible. */
    private void scrollToCurrentNode() {
        if (currentNode == null) return;
        float[] pos = nodePositions.get(currentNode);
        if (pos == null) return;

        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) return; // not laid out yet

        float margin = nodeRadiusPx * 3;
        // Center on current node, clamped to valid range
        scrollX = pos[0] - w / 2f;
        scrollY = pos[1] - h / 2f;
        clampScroll();
    }

    private void clampScroll() {
        float maxScrollX = Math.max(0, treeWidth - getWidth());
        float maxScrollY = Math.max(0, treeHeight - getHeight());
        scrollX = Math.max(0, Math.min(scrollX, maxScrollX));
        scrollY = Math.max(0, Math.min(scrollY, maxScrollY));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (root == null || nodePositions.isEmpty()) return;

        canvas.save();
        canvas.translate(-scrollX, -scrollY);

        drawEdges(canvas, root);

        for (Map.Entry<PaintView.StrokeNode, float[]> entry : nodePositions.entrySet()) {
            PaintView.StrokeNode node = entry.getKey();
            float[] pos = entry.getValue();
            drawNode(canvas, node, pos[0], pos[1]);
        }

        canvas.restore();
    }

    private void drawEdges(Canvas canvas, PaintView.StrokeNode node) {
        float[] parentPos = nodePositions.get(node);
        if (parentPos == null) return;

        for (PaintView.StrokeNode child : node.children) {
            float[] childPos = nodePositions.get(child);
            if (childPos != null) {
                canvas.drawLine(parentPos[0], parentPos[1] + nodeRadiusPx,
                        childPos[0], childPos[1] - nodeRadiusPx, edgePaint);
            }
            drawEdges(canvas, child);
        }
    }

    private void drawNode(Canvas canvas, PaintView.StrokeNode node, float cx, float cy) {
        if (node.stroke == null) {
            canvas.drawCircle(cx, cy, nodeRadiusPx * 0.6f, rootPaint);
        } else if (node.stroke.isClear) {
            nodePaint.setColor(Color.WHITE);
            nodePaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, nodeRadiusPx, nodePaint);
            nodePaint.setColor(0xFFCCCCCC);
            nodePaint.setStyle(Paint.Style.STROKE);
            nodePaint.setStrokeWidth(1.5f * density);
            canvas.drawCircle(cx, cy, nodeRadiusPx, nodePaint);
            canvas.drawLine(cx - clearIconPx, cy - clearIconPx,
                    cx + clearIconPx, cy + clearIconPx, clearMarkPaint);
            canvas.drawLine(cx - clearIconPx, cy + clearIconPx,
                    cx + clearIconPx, cy - clearIconPx, clearMarkPaint);
        } else {
            nodePaint.setColor(node.stroke.color);
            nodePaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, nodeRadiusPx, nodePaint);
            if (isLightColor(node.stroke.color)) {
                nodePaint.setColor(0xFFCCCCCC);
                nodePaint.setStyle(Paint.Style.STROKE);
                nodePaint.setStrokeWidth(1f * density);
                canvas.drawCircle(cx, cy, nodeRadiusPx, nodePaint);
            }
        }

        if (node == currentNode) {
            canvas.drawCircle(cx, cy, nodeRadiusPx + 3f * density, highlightPaint);
        }
    }

    private static boolean isLightColor(int color) {
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
        double luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
        return luminance > 0.7;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                // Request parent not to intercept so we can scroll freely
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;

            case MotionEvent.ACTION_MOVE:
                float dx = event.getX() - lastTouchX;
                float dy = event.getY() - lastTouchY;
                scrollX -= dx;
                scrollY -= dy;
                clampScroll();
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                invalidate();
                return true;

            case MotionEvent.ACTION_UP:
                float totalDx = Math.abs(event.getX() - downX);
                float totalDy = Math.abs(event.getY() - downY);
                if (totalDx < tapSlopPx && totalDy < tapSlopPx) {
                    handleTap(event.getX() + scrollX, event.getY() + scrollY);
                }
                return true;
        }
        return super.onTouchEvent(event);
    }

    private void handleTap(float x, float y) {
        if (nodeClickListener == null) return;

        float bestDist = nodeRadiusPx * 2.5f;
        PaintView.StrokeNode bestNode = null;

        for (Map.Entry<PaintView.StrokeNode, float[]> entry : nodePositions.entrySet()) {
            float[] pos = entry.getValue();
            float dist = (float) Math.sqrt((x - pos[0]) * (x - pos[0]) + (y - pos[1]) * (y - pos[1]));
            if (dist < bestDist) {
                bestDist = dist;
                bestNode = entry.getKey();
            }
        }

        if (bestNode != null) {
            nodeClickListener.onNodeClick(bestNode);
        }
    }
}
