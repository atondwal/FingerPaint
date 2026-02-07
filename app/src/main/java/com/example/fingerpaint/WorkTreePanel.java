package com.example.fingerpaint;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/**
 * Sliding panel that wraps a WorkTreeView. Slides up from the bottom of the screen.
 * Has a drag-handle bar at the top that acts as a close button.
 */
public class WorkTreePanel extends FrameLayout {

    private WorkTreeView treeView;
    private boolean expanded = false;
    private int panelHeight;
    private static final int ANIM_DURATION = 250;
    private static final int HANDLE_HEIGHT_DP = 28;

    public WorkTreePanel(Context context) {
        this(context, null);
    }

    public WorkTreePanel(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        panelHeight = (int) (220 * density);

        setBackgroundColor(0xFFF5F5F5);
        setElevation(12 * density);
        setClickable(true);

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);

        // Handle bar at top — tap to dismiss
        View handleBar = new HandleBarView(context);
        int handleHeight = (int) (HANDLE_HEIGHT_DP * density);
        LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, handleHeight);
        handleBar.setOnClickListener(v -> hide());
        container.addView(handleBar, handleParams);

        // Tree view fills the rest
        treeView = new WorkTreeView(context);
        LinearLayout.LayoutParams treeParams = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, 0, 1f);
        container.addView(treeView, treeParams);

        FrameLayout.LayoutParams containerParams = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        addView(container, containerParams);

        // Start hidden
        setTranslationY(panelHeight);
        setVisibility(View.GONE);
    }

    public WorkTreeView getTreeView() {
        return treeView;
    }

    public boolean isExpanded() {
        return expanded;
    }

    public void toggle() {
        if (expanded) hide(); else show();
    }

    public void show() {
        if (expanded) return;
        expanded = true;
        setVisibility(View.VISIBLE);
        animateTranslation(panelHeight, 0);
    }

    public void hide() {
        if (!expanded) return;
        expanded = false;
        animateTranslation(0, panelHeight);
    }

    private void animateTranslation(float from, float to) {
        ValueAnimator animator = ValueAnimator.ofFloat(from, to);
        animator.setDuration(ANIM_DURATION);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(anim -> {
            setTranslationY((float) anim.getAnimatedValue());
            if ((float) anim.getAnimatedValue() == to && to == panelHeight) {
                setVisibility(View.GONE);
            }
        });
        animator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        super.onMeasure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(panelHeight, MeasureSpec.EXACTLY));
    }

    public void updateTree(PaintView.StrokeNode root, PaintView.StrokeNode currentNode) {
        treeView.setTreeData(root, currentNode);
    }

    /** Small view that draws a drag-handle pill. */
    private static class HandleBarView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        HandleBarView(Context context) {
            super(context);
            paint.setColor(0xFFBBBBBB);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float density = getResources().getDisplayMetrics().density;
            float pillW = 40 * density;
            float pillH = 4 * density;
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = pillH / 2f;
            canvas.drawRoundRect(cx - pillW / 2, cy - pillH / 2,
                    cx + pillW / 2, cy + pillH / 2, r, r, paint);
        }
    }
}
