package com.example.fingerpaint;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.HashMap;
import java.util.Map;

/**
 * Custom View that renders the StrokeNode undo tree as a visual node graph.
 * Layout: top-to-bottom, branching left-to-right. Each node is a colored circle
 * representing the stroke at that point. The current node is highlighted.
 * Supports horizontal scrolling for wide trees and tap-to-navigate.
 */
public class WorkTreeView extends View {

    private static final float NODE_RADIUS = 16f; // dp
    private static final float H_SPACING = 48f;   // dp, horizontal gap between sibling branches
    private static final float V_SPACING = 56f;   // dp, vertical gap between levels
    private static final float CLEAR_ICON_SIZE = 8f; // dp, size of X mark for clear nodes

    private PaintView.StrokeNode root;
    private PaintView.StrokeNode currentNode;
    private OnNodeClickListener nodeClickListener;

    // Layout results: maps each node to its center position (in px)
    private final Map<PaintView.StrokeNode, float[]> nodePositions = new HashMap<>();
    private float treeWidth, treeHeight;

    // Scroll offset for wide trees
    private float scrollX = 0f;
    private float lastTouchX;

    // Paints
    private final Paint nodePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint clearMarkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rootPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float density;
    private float nodeRadiusPx, hSpacingPx, vSpacingPx, clearIconPx;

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
        invalidate();
    }

    /** Recompute node positions. */
    private void layoutTree() {
        nodePositions.clear();
        if (root == null) {
            treeWidth = 0;
            treeHeight = 0;
            return;
        }
        float topPadding = nodeRadiusPx + 8 * density;
        float leftPadding = nodeRadiusPx + 8 * density;

        // Compute subtree widths first, then assign x positions
        float[] nextX = {leftPadding}; // mutable counter for leaf placement
        assignPositions(root, 0, nextX, topPadding, leftPadding);

        treeWidth = nextX[0] + nodeRadiusPx;
        // Find max depth for height
        float maxY = 0;
        for (float[] pos : nodePositions.values()) {
            if (pos[1] > maxY) maxY = pos[1];
        }
        treeHeight = maxY + nodeRadiusPx + 8 * density;
    }

    /**
     * Recursively assign positions. Leaf nodes take the next available X slot.
     * Parent nodes are centered above their children.
     */
    private void assignPositions(PaintView.StrokeNode node, int depth,
                                  float[] nextX, float topPadding, float leftPadding) {
        float y = topPadding + depth * vSpacingPx;

        if (node.children.isEmpty()) {
            // Leaf: place at next available X
            float x = nextX[0];
            nodePositions.put(node, new float[]{x, y});
            nextX[0] = x + hSpacingPx;
        } else {
            // Recurse children first
            float firstChildX = Float.MAX_VALUE;
            float lastChildX = Float.MIN_VALUE;
            for (PaintView.StrokeNode child : node.children) {
                assignPositions(child, depth + 1, nextX, topPadding, leftPadding);
                float[] childPos = nodePositions.get(child);
                if (childPos != null) {
                    firstChildX = Math.min(firstChildX, childPos[0]);
                    lastChildX = Math.max(lastChildX, childPos[0]);
                }
            }
            // Center parent above children
            float x = (firstChildX + lastChildX) / 2f;
            nodePositions.put(node, new float[]{x, y});
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height;
        int heightMode = MeasureSpec.getMode(heightMeasureSpec);
        int desiredHeight = (int) Math.max(treeHeight, 100 * density);

        if (heightMode == MeasureSpec.EXACTLY) {
            height = MeasureSpec.getSize(heightMeasureSpec);
        } else if (heightMode == MeasureSpec.AT_MOST) {
            height = Math.min(desiredHeight, MeasureSpec.getSize(heightMeasureSpec));
        } else {
            height = desiredHeight;
        }
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (root == null || nodePositions.isEmpty()) return;

        canvas.save();
        canvas.translate(-scrollX, 0);

        // Draw edges first (behind nodes)
        drawEdges(canvas, root);

        // Draw nodes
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
            // Root node: small gray circle
            canvas.drawCircle(cx, cy, nodeRadiusPx * 0.6f, rootPaint);
        } else if (node.stroke.isClear) {
            // Clear marker: white circle with X
            nodePaint.setColor(Color.WHITE);
            nodePaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, nodeRadiusPx, nodePaint);
            nodePaint.setColor(0xFFCCCCCC);
            nodePaint.setStyle(Paint.Style.STROKE);
            nodePaint.setStrokeWidth(1.5f * density);
            canvas.drawCircle(cx, cy, nodeRadiusPx, nodePaint);
            // Draw X
            canvas.drawLine(cx - clearIconPx, cy - clearIconPx,
                    cx + clearIconPx, cy + clearIconPx, clearMarkPaint);
            canvas.drawLine(cx - clearIconPx, cy + clearIconPx,
                    cx + clearIconPx, cy - clearIconPx, clearMarkPaint);
        } else {
            // Stroke node: filled circle with stroke color
            nodePaint.setColor(node.stroke.color);
            nodePaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, nodeRadiusPx, nodePaint);
            // Outline for light colors
            if (isLightColor(node.stroke.color)) {
                nodePaint.setColor(0xFFCCCCCC);
                nodePaint.setStyle(Paint.Style.STROKE);
                nodePaint.setStrokeWidth(1f * density);
                canvas.drawCircle(cx, cy, nodeRadiusPx, nodePaint);
            }
        }

        // Highlight ring for current node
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
                lastTouchX = event.getX();
                return true;

            case MotionEvent.ACTION_MOVE:
                float dx = event.getX() - lastTouchX;
                scrollX -= dx;
                // Clamp
                float maxScroll = Math.max(0, treeWidth - getWidth());
                scrollX = Math.max(0, Math.min(scrollX, maxScroll));
                lastTouchX = event.getX();
                invalidate();
                return true;

            case MotionEvent.ACTION_UP:
                float tapDx = Math.abs(event.getX() - lastTouchX);
                if (tapDx < 8 * density) {
                    handleTap(event.getX() + scrollX, event.getY());
                }
                return true;
        }
        return super.onTouchEvent(event);
    }

    private void handleTap(float x, float y) {
        if (nodeClickListener == null) return;

        float bestDist = nodeRadiusPx * 2f; // tap target radius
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
