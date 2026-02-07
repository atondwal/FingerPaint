package com.example.fingerpaint;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class PaintView extends View {

    // Tree root (has no stroke, just children)
    private StrokeNode root = new StrokeNode(null, null);
    private StrokeNode currentNode = root;

    // Active in-progress strokes, keyed by pointer ID
    private final SparseArray<Stroke> activeStrokes = new SparseArray<>();

    private final Paint drawPaint = new Paint(Paint.DITHER_FLAG);

    private int currentColor = Color.BLACK;
    private float brushSize = 12f;

    // --- Pan / Zoom state ---
    // viewMatrix maps world coords → screen coords
    private final Matrix viewMatrix = new Matrix();
    private final Matrix inverseMatrix = new Matrix();
    private float panX = 0f, panY = 0f;
    private float zoom = 1f;

    // Navigation gesture state
    private final ScaleGestureDetector scaleDetector;
    private boolean navigating = false; // true when 2+ fingers are down (pan/zoom mode)
    private float lastTouchX, lastTouchY; // for panning (midpoint of two fingers)
    private int lastPointerCount = 0;

    public PaintView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setBackgroundColor(Color.WHITE);

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float factor = detector.getScaleFactor();
                float newZoom = zoom * factor;

                // Zoom around the focal point (in screen coords)
                float fx = detector.getFocusX();
                float fy = detector.getFocusY();

                // Adjust pan so the world point under the focal point stays put
                panX = fx - factor * (fx - panX);
                panY = fy - factor * (fy - panY);
                zoom = newZoom;

                updateMatrix();
                invalidate();
                return true;
            }
        });
    }

    private void updateMatrix() {
        viewMatrix.reset();
        viewMatrix.postScale(zoom, zoom);
        viewMatrix.postTranslate(panX, panY);
        viewMatrix.invert(inverseMatrix);
    }

    /** Convert screen (touch) coordinates to world coordinates. */
    private double[] screenToWorld(float sx, float sy) {
        float[] pt = {sx, sy};
        inverseMatrix.mapPoints(pt);
        return new double[]{pt[0], pt[1]};
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        updateMatrix();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        // Draw white background (screen space)
        canvas.drawColor(Color.WHITE);

        // Apply view transform for all strokes
        canvas.save();
        canvas.concat(viewMatrix);

        // Replay committed strokes (root → currentNode)
        for (Stroke s : getStrokePath()) {
            if (s.isClear) {
                // Clear fills the visible area in world space
                // We need to cover everything, so use a huge rect
                Paint clearPaint = new Paint();
                clearPaint.setColor(Color.WHITE);
                clearPaint.setStyle(Paint.Style.FILL);
                double[] topLeft = screenToWorld(0, 0);
                double[] bottomRight = screenToWorld(getWidth(), getHeight());
                // Extend well beyond screen to cover everything
                double margin = Math.max(bottomRight[0] - topLeft[0], bottomRight[1] - topLeft[1]) * 2;
                canvas.drawRect(
                    (float) (topLeft[0] - margin), (float) (topLeft[1] - margin),
                    (float) (bottomRight[0] + margin), (float) (bottomRight[1] + margin),
                    clearPaint);
            } else {
                drawStroke(canvas, s);
            }
        }

        // Draw active (in-progress) strokes
        for (int i = 0; i < activeStrokes.size(); i++) {
            drawStroke(canvas, activeStrokes.valueAt(i));
        }

        canvas.restore();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        int pointerCount = event.getPointerCount();

        // Always feed the scale detector
        scaleDetector.onTouchEvent(event);

        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                // First finger down — start drawing
                navigating = false;
                int pointerId = event.getPointerId(0);
                double[] world = screenToWorld(event.getX(0), event.getY(0));
                Stroke stroke = new Stroke(currentColor, brushSize / zoom);
                stroke.addPoint(world[0], world[1]);
                activeStrokes.put(pointerId, stroke);
                lastPointerCount = 1;
                break;
            }

            case MotionEvent.ACTION_POINTER_DOWN: {
                if (!navigating && pointerCount >= 2) {
                    // Second finger arrived — switch to navigation mode
                    // Finish any in-progress strokes
                    for (int i = 0; i < activeStrokes.size(); i++) {
                        Stroke stroke = activeStrokes.valueAt(i);
                        if (stroke.points.size() > 1) {
                            commitStroke(stroke);
                        }
                    }
                    activeStrokes.clear();
                    navigating = true;
                    // Record initial midpoint for panning
                    lastTouchX = (event.getX(0) + event.getX(1)) / 2f;
                    lastTouchY = (event.getY(0) + event.getY(1)) / 2f;
                }
                lastPointerCount = pointerCount;
                break;
            }

            case MotionEvent.ACTION_MOVE: {
                if (navigating && pointerCount >= 2) {
                    // Pan: track midpoint delta
                    float mx = (event.getX(0) + event.getX(1)) / 2f;
                    float my = (event.getY(0) + event.getY(1)) / 2f;
                    // Only apply pan if pointer count hasn't just changed (avoids jumps)
                    if (lastPointerCount == pointerCount) {
                        panX += mx - lastTouchX;
                        panY += my - lastTouchY;
                        updateMatrix();
                    }
                    lastTouchX = mx;
                    lastTouchY = my;
                    lastPointerCount = pointerCount;
                } else if (!navigating) {
                    // Drawing mode — add points in world coords
                    for (int i = 0; i < pointerCount; i++) {
                        int id = event.getPointerId(i);
                        Stroke stroke = activeStrokes.get(id);
                        if (stroke != null) {
                            double[] world = screenToWorld(event.getX(i), event.getY(i));
                            stroke.addPoint(world[0], world[1]);
                        }
                    }
                }
                break;
            }

            case MotionEvent.ACTION_POINTER_UP: {
                lastPointerCount = pointerCount - 1;
                if (navigating && lastPointerCount >= 2) {
                    // Recalculate midpoint from remaining pointers
                    int upIdx = event.getActionIndex();
                    float mx = 0, my = 0;
                    int count = 0;
                    for (int i = 0; i < pointerCount; i++) {
                        if (i != upIdx) {
                            mx += event.getX(i);
                            my += event.getY(i);
                            count++;
                        }
                    }
                    if (count > 0) {
                        lastTouchX = mx / count;
                        lastTouchY = my / count;
                    }
                }
                break;
            }

            case MotionEvent.ACTION_UP: {
                if (!navigating) {
                    int pointerId = event.getPointerId(event.getActionIndex());
                    Stroke stroke = activeStrokes.get(pointerId);
                    if (stroke != null) {
                        commitStroke(stroke);
                        activeStrokes.remove(pointerId);
                    }
                }
                navigating = false;
                activeStrokes.clear();
                lastPointerCount = 0;
                break;
            }

            case MotionEvent.ACTION_CANCEL:
                activeStrokes.clear();
                navigating = false;
                lastPointerCount = 0;
                break;
        }

        invalidate();
        return true;
    }

    private void commitStroke(Stroke stroke) {
        StrokeNode child = new StrokeNode(stroke, currentNode);
        currentNode.children.add(child);
        currentNode.lastChildIndex = currentNode.children.size() - 1;
        currentNode = child;
        notifyTreeChanged();
    }

    // --- Undo / Redo / Clear ---

    public boolean canUndo() {
        return currentNode.parent != null;
    }

    public void undo() {
        if (canUndo()) {
            currentNode = currentNode.parent;
            invalidate();
            notifyTreeChanged();
        }
    }

    public boolean canRedo() {
        return !currentNode.children.isEmpty();
    }

    /** Number of redo branches from current node. */
    public int getRedoBranchCount() {
        return currentNode.children.size();
    }

    /** Get descriptions of each redo branch for UI. */
    public String[] getRedoBranchLabels() {
        String[] labels = new String[currentNode.children.size()];
        for (int i = 0; i < labels.length; i++) {
            StrokeNode child = currentNode.children.get(i);
            int depth = countDepth(child);
            String type = child.stroke.isClear ? "clear" : colorName(child.stroke.color);
            labels[i] = type + " (" + depth + " stroke" + (depth != 1 ? "s" : "") + " deep)";
        }
        return labels;
    }

    /** Redo into branch at given index. */
    public void redo(int branchIndex) {
        if (branchIndex >= 0 && branchIndex < currentNode.children.size()) {
            currentNode.lastChildIndex = branchIndex;
            currentNode = currentNode.children.get(branchIndex);
            invalidate();
            notifyTreeChanged();
        }
    }

    /** Redo into the most recently used branch. */
    public void redoDefault() {
        if (!canRedo()) return;
        int idx = currentNode.lastChildIndex;
        if (idx < 0 || idx >= currentNode.children.size()) {
            idx = currentNode.children.size() - 1;
        }
        redo(idx);
    }

    public void clear() {
        StrokeNode child = new StrokeNode(Stroke.clearMarker(), currentNode);
        currentNode.children.add(child);
        currentNode.lastChildIndex = currentNode.children.size() - 1;
        currentNode = child;
        activeStrokes.clear();
        invalidate();
        notifyTreeChanged();
    }

    // --- Rendering ---

    /** Collect stroke path from root to currentNode. */
    private List<Stroke> getStrokePath() {
        List<Stroke> path = new ArrayList<>();
        StrokeNode node = currentNode;
        while (node != null && node.stroke != null) {
            path.add(0, node.stroke);
            node = node.parent;
        }
        return path;
    }

    private void drawStroke(Canvas canvas, Stroke stroke) {
        if (stroke.isClear || stroke.points.size() < 1) return;

        Paint paint = new Paint();
        paint.setAntiAlias(true);
        paint.setColor(stroke.color);
        paint.setStrokeWidth(stroke.brushSize);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);

        canvas.save();
        canvas.translate((float) stroke.originX, (float) stroke.originY);

        Path path = new Path();
        float[] first = stroke.points.get(0);
        path.moveTo(first[0], first[1]);

        if (stroke.points.size() == 1) {
            path.lineTo(first[0] + 0.1f, first[1]);
        } else {
            for (int i = 1; i < stroke.points.size(); i++) {
                float[] p = stroke.points.get(i);
                path.lineTo(p[0], p[1]);
            }
        }

        canvas.drawPath(path, paint);
        canvas.restore();
    }

    // --- Helpers ---

    /** Count longest path from a node down to a leaf. */
    private static int countDepth(StrokeNode node) {
        int max = 0;
        for (StrokeNode child : node.children) {
            max = Math.max(max, countDepth(child));
        }
        return 1 + max;
    }

    private static String colorName(int color) {
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);
        if (r > 200 && g < 80 && b < 80) return "red";
        if (r > 200 && g > 100 && g < 180 && b < 80) return "orange";
        if (r > 200 && g > 200 && b < 100) return "yellow";
        if (r < 80 && g > 120 && b < 80) return "green";
        if (r < 80 && g < 80 && b > 180) return "blue";
        if (r > 100 && g < 60 && b > 140) return "purple";
        if (r > 180 && g < 100 && b > 100) return "pink";
        if (r > 80 && r < 130 && g > 50 && g < 100 && b < 80) return "brown";
        if (r > 230 && g > 230 && b > 230) return "white";
        if (r < 30 && g < 30 && b < 30) return "black";
        if (r == g && g == b) return "gray";
        return String.format("#%06X", 0xFFFFFF & color);
    }

    // --- Save / Load ---

    public void savePainting(File file) throws IOException {
        try {
            JSONObject obj = new JSONObject();
            obj.put("tree", nodeToJson(root));
            obj.put("path", currentPathIndices());
            // Save view state
            JSONObject view = new JSONObject();
            view.put("panX", (double) panX);
            view.put("panY", (double) panY);
            view.put("zoom", (double) zoom);
            obj.put("view", view);
            try (FileWriter writer = new FileWriter(file)) {
                writer.write(obj.toString());
            }
        } catch (JSONException e) {
            throw new IOException("Failed to serialize painting", e);
        }
    }

    public void loadPainting(File file) throws IOException {
        try {
            StringBuilder sb = new StringBuilder();
            try (FileReader reader = new FileReader(file)) {
                char[] buf = new char[8192];
                int n;
                while ((n = reader.read(buf)) != -1) {
                    sb.append(buf, 0, n);
                }
            }
            JSONObject obj = new JSONObject(sb.toString());
            root = nodeFromJson(obj.getJSONObject("tree"), null);
            // Restore position by walking the saved path
            currentNode = root;
            JSONArray path = obj.getJSONArray("path");
            for (int i = 0; i < path.length(); i++) {
                int idx = path.getInt(i);
                if (idx >= 0 && idx < currentNode.children.size()) {
                    currentNode = currentNode.children.get(idx);
                }
            }
            // Restore view state
            if (obj.has("view")) {
                JSONObject view = obj.getJSONObject("view");
                panX = (float) view.getDouble("panX");
                panY = (float) view.getDouble("panY");
                zoom = (float) view.getDouble("zoom");
            } else {
                panX = 0f;
                panY = 0f;
                zoom = 1f;
            }
            updateMatrix();
            activeStrokes.clear();
            invalidate();
            notifyTreeChanged();
        } catch (JSONException e) {
            throw new IOException("Failed to parse painting", e);
        }
    }

    /** Serialize path from root to currentNode as list of child indices. */
    private JSONArray currentPathIndices() {
        List<Integer> indices = new ArrayList<>();
        StrokeNode node = currentNode;
        while (node.parent != null) {
            int idx = node.parent.children.indexOf(node);
            indices.add(0, idx);
            node = node.parent;
        }
        return new JSONArray(indices);
    }

    private static JSONObject nodeToJson(StrokeNode node) throws JSONException {
        JSONObject obj = new JSONObject();
        if (node.stroke != null) {
            obj.put("stroke", node.stroke.toJson());
        }
        obj.put("lastChild", node.lastChildIndex);
        JSONArray children = new JSONArray();
        for (StrokeNode child : node.children) {
            children.put(nodeToJson(child));
        }
        obj.put("children", children);
        return obj;
    }

    private static StrokeNode nodeFromJson(JSONObject obj, StrokeNode parent) throws JSONException {
        Stroke stroke = obj.has("stroke") ? Stroke.fromJson(obj.getJSONObject("stroke")) : null;
        StrokeNode node = new StrokeNode(stroke, parent);
        node.lastChildIndex = obj.optInt("lastChild", -1);
        JSONArray children = obj.optJSONArray("children");
        if (children != null) {
            for (int i = 0; i < children.length(); i++) {
                node.children.add(nodeFromJson(children.getJSONObject(i), node));
            }
        }
        return node;
    }

    public static String[] listPaintings(File dir) {
        if (!dir.exists()) return new String[0];
        File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
        if (files == null) return new String[0];
        String[] names = new String[files.length];
        for (int i = 0; i < files.length; i++) {
            String n = files[i].getName();
            names[i] = n.substring(0, n.length() - 5);
        }
        java.util.Arrays.sort(names);
        return names;
    }

    // --- Accessors ---

    public void setCurrentColor(int color) { this.currentColor = color; }
    public int getCurrentColor() { return currentColor; }
    public void setBrushSize(float size) { this.brushSize = size; }
    public float getBrushSize() { return brushSize; }

    // --- Tree visualization accessors ---

    public StrokeNode getRoot() { return root; }
    public StrokeNode getCurrentNode() { return currentNode; }

    /** Navigate to an arbitrary node in the tree. */
    public void navigateTo(StrokeNode node) {
        if (node == null) return;
        // Verify the node belongs to this tree by walking up to root
        StrokeNode check = node;
        while (check.parent != null) check = check.parent;
        if (check != root) return;

        currentNode = node;
        invalidate();
        notifyTreeChanged();
    }

    // --- Tree change listener ---

    public interface OnTreeChangeListener {
        void onTreeChanged();
    }

    private OnTreeChangeListener treeChangeListener;

    public void setOnTreeChangeListener(OnTreeChangeListener listener) {
        this.treeChangeListener = listener;
    }

    private void notifyTreeChanged() {
        if (treeChangeListener != null) {
            treeChangeListener.onTreeChanged();
        }
    }

    // --- Data classes ---

    static class StrokeNode {
        final Stroke stroke; // null for root
        final StrokeNode parent;
        final List<StrokeNode> children = new ArrayList<>();
        int lastChildIndex = -1; // tracks last redo branch chosen

        StrokeNode(Stroke stroke, StrokeNode parent) {
            this.stroke = stroke;
            this.parent = parent;
        }
    }

    static class Stroke {
        final int color;
        final float brushSize;
        final List<float[]> points; // relative to origin
        final boolean isClear;
        double originX, originY; // world-space origin

        Stroke(int color, float brushSize) {
            this.color = color;
            this.brushSize = brushSize;
            this.points = new ArrayList<>();
            this.isClear = false;
        }

        private Stroke(int color, float brushSize, List<float[]> points, boolean isClear,
                        double originX, double originY) {
            this.color = color;
            this.brushSize = brushSize;
            this.points = points;
            this.isClear = isClear;
            this.originX = originX;
            this.originY = originY;
        }

        static Stroke clearMarker() {
            return new Stroke(0, 0, new ArrayList<>(), true, 0, 0);
        }

        void addPoint(double x, double y) {
            if (points.isEmpty()) {
                originX = x;
                originY = y;
                points.add(new float[]{0f, 0f});
            } else {
                points.add(new float[]{(float) (x - originX), (float) (y - originY)});
            }
        }

        JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("clear", isClear);
            if (!isClear) {
                obj.put("color", color);
                obj.put("size", (double) brushSize);
                obj.put("originX", originX);
                obj.put("originY", originY);
                JSONArray pts = new JSONArray();
                for (float[] p : points) {
                    pts.put((double) p[0]);
                    pts.put((double) p[1]);
                }
                obj.put("points", pts);
            }
            return obj;
        }

        static Stroke fromJson(JSONObject obj) throws JSONException {
            if (obj.optBoolean("clear", false)) {
                return clearMarker();
            }
            int color = obj.getInt("color");
            float size = (float) obj.getDouble("size");
            JSONArray pts = obj.getJSONArray("points");

            if (obj.has("originX")) {
                // New format: origin + relative points
                double ox = obj.getDouble("originX");
                double oy = obj.getDouble("originY");
                List<float[]> points = new ArrayList<>(pts.length() / 2);
                for (int i = 0; i < pts.length(); i += 2) {
                    points.add(new float[]{
                        (float) pts.getDouble(i),
                        (float) pts.getDouble(i + 1)
                    });
                }
                return new Stroke(color, size, points, false, ox, oy);
            } else {
                // Old format: absolute points — convert to relative
                double ox = pts.getDouble(0);
                double oy = pts.getDouble(1);
                List<float[]> points = new ArrayList<>(pts.length() / 2);
                for (int i = 0; i < pts.length(); i += 2) {
                    points.add(new float[]{
                        (float) (pts.getDouble(i) - ox),
                        (float) (pts.getDouble(i + 1) - oy)
                    });
                }
                return new Stroke(color, size, points, false, ox, oy);
            }
        }
    }
}
