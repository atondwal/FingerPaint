package com.example.fingerpaint;

import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;

/**
 * Sliding panel that wraps a WorkTreeView. Slides up from the bottom of the screen.
 * Toggle with {@link #toggle()}, or use {@link #show()} / {@link #hide()}.
 */
public class WorkTreePanel extends FrameLayout {

    private WorkTreeView treeView;
    private boolean expanded = false;
    private int panelHeight;
    private static final int ANIM_DURATION = 250;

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
        setClickable(true); // consume touches so they don't pass through

        // Horizontal scroll wrapper for wide trees
        HorizontalScrollView scrollView = new HorizontalScrollView(context);
        scrollView.setHorizontalScrollBarEnabled(true);
        scrollView.setFillViewport(true);

        treeView = new WorkTreeView(context);
        FrameLayout.LayoutParams treeParams = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        scrollView.addView(treeView, treeParams);

        FrameLayout.LayoutParams scrollParams = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        addView(scrollView, scrollParams);

        // Start hidden (translated off-screen)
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
        if (expanded) {
            hide();
        } else {
            show();
        }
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

    /** Update the tree display data. Call this whenever the tree changes. */
    public void updateTree(PaintView.StrokeNode root, PaintView.StrokeNode currentNode) {
        treeView.setTreeData(root, currentNode);
    }
}
