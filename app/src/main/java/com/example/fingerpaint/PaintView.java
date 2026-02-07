package com.example.fingerpaint;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.util.SparseArray;
import android.view.MotionEvent;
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

    // Cached rendering of committed strokes (root → currentNode path)
    private Bitmap cacheBitmap;
    private Canvas cacheCanvas;
    private boolean cacheValid = false;

    private final Paint drawPaint = new Paint(Paint.DITHER_FLAG);

    private int currentColor = Color.BLACK;
    private float brushSize = 12f;

    public PaintView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setBackgroundColor(Color.WHITE);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (cacheBitmap == null || w != cacheBitmap.getWidth() || h != cacheBitmap.getHeight()) {
            if (cacheBitmap != null) cacheBitmap.recycle();
            cacheBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            cacheCanvas = new Canvas(cacheBitmap);
            cacheValid = false;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!cacheValid) {
            rebuildCache();
            cacheValid = true;
        }
        canvas.drawBitmap(cacheBitmap, 0, 0, drawPaint);

        for (int i = 0; i < activeStrokes.size(); i++) {
            drawStroke(canvas, activeStrokes.valueAt(i));
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        int pointerIndex = event.getActionIndex();
        int pointerId = event.getPointerId(pointerIndex);

        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                Stroke stroke = new Stroke(currentColor, brushSize);
                stroke.addPoint(event.getX(pointerIndex), event.getY(pointerIndex));
                activeStrokes.put(pointerId, stroke);
                break;
            }

            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < event.getPointerCount(); i++) {
                    int id = event.getPointerId(i);
                    Stroke stroke = activeStrokes.get(id);
                    if (stroke != null) {
                        stroke.addPoint(event.getX(i), event.getY(i));
                    }
                }
                break;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                Stroke stroke = activeStrokes.get(pointerId);
                if (stroke != null) {
                    commitStroke(stroke);
                    activeStrokes.remove(pointerId);
                }
                break;
            }

            case MotionEvent.ACTION_CANCEL:
                activeStrokes.clear();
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
        // Fast path: draw just this stroke onto cache
        drawStroke(cacheCanvas, stroke);
    }

    // --- Undo / Redo / Clear ---

    public boolean canUndo() {
        return currentNode.parent != null;
    }

    public void undo() {
        if (canUndo()) {
            currentNode = currentNode.parent;
            cacheValid = false;
            invalidate();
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
            cacheValid = false;
            invalidate();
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
        cacheValid = false;
        invalidate();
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

    private void rebuildCache() {
        cacheCanvas.drawColor(Color.WHITE);
        for (Stroke s : getStrokePath()) {
            if (s.isClear) {
                cacheCanvas.drawColor(Color.WHITE);
            } else {
                drawStroke(cacheCanvas, s);
            }
        }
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
        // Simple recognizable labels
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
            activeStrokes.clear();
            cacheValid = false;
            invalidate();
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
        final List<float[]> points;
        final boolean isClear;

        Stroke(int color, float brushSize) {
            this.color = color;
            this.brushSize = brushSize;
            this.points = new ArrayList<>();
            this.isClear = false;
        }

        private Stroke(int color, float brushSize, List<float[]> points, boolean isClear) {
            this.color = color;
            this.brushSize = brushSize;
            this.points = points;
            this.isClear = isClear;
        }

        static Stroke clearMarker() {
            return new Stroke(0, 0, new ArrayList<>(), true);
        }

        void addPoint(float x, float y) {
            points.add(new float[]{x, y});
        }

        JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("clear", isClear);
            if (!isClear) {
                obj.put("color", color);
                obj.put("size", (double) brushSize);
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
            List<float[]> points = new ArrayList<>(pts.length() / 2);
            for (int i = 0; i < pts.length(); i += 2) {
                points.add(new float[]{
                    (float) pts.getDouble(i),
                    (float) pts.getDouble(i + 1)
                });
            }
            return new Stroke(color, size, points, false);
        }
    }
}
