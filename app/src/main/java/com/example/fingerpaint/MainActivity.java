package com.example.fingerpaint;

import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.io.IOException;

public class MainActivity extends AppCompatActivity {

    private PaintView paintView;
    private WorkTreePanel treePanel;
    private View selectedSwatch;
    private File paintingsDir;

    private static final int[] COLORS = {
        Color.BLACK,
        0xFF444444,  // dark gray
        0xFF888888,  // gray
        Color.WHITE,
        0xFFE53935,  // red
        0xFFFB8C00,  // orange
        0xFFFFEB3B,  // yellow
        0xFF43A047,  // green
        0xFF1E88E5,  // blue
        0xFF8E24AA,  // purple
        0xFF6D4C41,  // brown
        0xFFEC407A,  // pink
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(R.layout.activity_main);

        paintView = findViewById(R.id.paintView);
        paintingsDir = new File(getFilesDir(), "paintings");

        // Brush size slider
        SeekBar sizeBar = findViewById(R.id.sizeBar);
        sizeBar.setProgress(12);
        sizeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                paintView.setBrushSize(Math.max(2, progress));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        findViewById(R.id.btnUndo).setOnClickListener(v -> paintView.undo());
        findViewById(R.id.btnRedo).setOnClickListener(v -> handleRedo());
        findViewById(R.id.btnClear).setOnClickListener(v -> paintView.clear());
        findViewById(R.id.btnSave).setOnClickListener(v -> showSaveDialog());
        findViewById(R.id.btnLoad).setOnClickListener(v -> showLoadDialog());
        findViewById(R.id.btnTree).setOnClickListener(v -> toggleTreePanel());

        // Tree visualization panel
        treePanel = findViewById(R.id.treePanel);
        treePanel.getTreeView().setOnNodeClickListener(node -> {
            paintView.navigateTo(node);
        });
        paintView.setOnTreeChangeListener(() -> {
            if (treePanel.isExpanded()) {
                treePanel.updateTree(paintView.getRoot(), paintView.getCurrentNode());
            }
        });

        // Build color swatches
        LinearLayout colorBar = findViewById(R.id.colorBar);
        for (int color : COLORS) {
            View swatch = new View(this);
            int size = (int) (40 * getResources().getDisplayMetrics().density);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
            int margin = (int) (3 * getResources().getDisplayMetrics().density);
            params.setMargins(margin, margin, margin, margin);
            swatch.setLayoutParams(params);
            swatch.setBackgroundColor(color);
            swatch.setForeground(getDrawable(R.drawable.swatch_border));
            swatch.setOnClickListener(v -> selectColor(v, color));
            colorBar.addView(swatch);

            if (color == Color.BLACK) {
                selectedSwatch = swatch;
                swatch.setForeground(getDrawable(R.drawable.swatch_selected));
            }
        }
    }

    private void selectColor(View swatch, int color) {
        if (selectedSwatch != null) {
            selectedSwatch.setForeground(getDrawable(R.drawable.swatch_border));
        }
        selectedSwatch = swatch;
        swatch.setForeground(getDrawable(R.drawable.swatch_selected));
        paintView.setCurrentColor(color);
    }

    private void toggleTreePanel() {
        if (!treePanel.isExpanded()) {
            treePanel.updateTree(paintView.getRoot(), paintView.getCurrentNode());
        }
        treePanel.toggle();
    }

    private void handleRedo() {
        int branches = paintView.getRedoBranchCount();
        if (branches == 0) return;
        if (branches == 1) {
            paintView.redoDefault();
        } else {
            // Multiple branches — let user pick
            String[] labels = paintView.getRedoBranchLabels();
            new AlertDialog.Builder(this)
                .setTitle("Redo — " + branches + " branches")
                .setItems(labels, (dialog, which) -> paintView.redo(which))
                .setNegativeButton("Cancel", null)
                .show();
        }
    }

    private void showSaveDialog() {
        EditText input = new EditText(this);
        input.setHint("Painting name");
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
            .setTitle("Save Painting")
            .setView(input)
            .setPositiveButton("Save", (dialog, which) -> {
                String name = input.getText().toString().trim();
                if (name.isEmpty()) {
                    Toast.makeText(this, "Name cannot be empty", Toast.LENGTH_SHORT).show();
                    return;
                }
                File file = new File(paintingsDir, name + ".json");
                if (file.exists()) {
                    new AlertDialog.Builder(this)
                        .setTitle("Overwrite?")
                        .setMessage("\"" + name + "\" already exists. Overwrite?")
                        .setPositiveButton("Overwrite", (d2, w2) -> doSave(file, name))
                        .setNegativeButton("Cancel", null)
                        .show();
                } else {
                    doSave(file, name);
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void doSave(File file, String name) {
        try {
            paintingsDir.mkdirs();
            paintView.savePainting(file);
            Toast.makeText(this, "Saved \"" + name + "\"", Toast.LENGTH_SHORT).show();
        } catch (IOException e) {
            Toast.makeText(this, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showLoadDialog() {
        String[] names = PaintView.listPaintings(paintingsDir);
        if (names.length == 0) {
            Toast.makeText(this, "No saved paintings", Toast.LENGTH_SHORT).show();
            return;
        }

        new AlertDialog.Builder(this)
            .setTitle("Load Painting")
            .setItems(names, (dialog, which) -> {
                File file = new File(paintingsDir, names[which] + ".json");
                try {
                    paintView.loadPainting(file);
                    Toast.makeText(this, "Loaded \"" + names[which] + "\"", Toast.LENGTH_SHORT).show();
                } catch (IOException e) {
                    Toast.makeText(this, "Load failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            })
            .setNegativeButton("Cancel", null)
            .show();
    }
}
