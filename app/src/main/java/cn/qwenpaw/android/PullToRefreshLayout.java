package cn.qwenpaw.android;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * Pull-to-refresh for a scrolling child, implemented here because the project does not depend on
 * androidx.swiperefreshlayout and the build runs offline.
 *
 * <p>Only the gesture that starts at the very top of the list is stolen; every other drag falls
 * through to the list untouched. While the finger is down the children follow the pull 1:0.55 so
 * the resistance reads like the platform's own overscroll.
 */
final class PullToRefreshLayout extends FrameLayout {
    private static final float TENSION = 0.55f;

    private View target;
    private Runnable onRefresh;
    private boolean refreshing;

    private final int slop;
    private final float trigger;
    private final float maxPull;

    private final FrameLayout badge;
    private final ImageView arrow;
    private final SpinRing ring;

    private float startX,startY;
    private float pull;
    private boolean dragging;
    private android.animation.ValueAnimator settle;

    PullToRefreshLayout(Context context) {
        super(context);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        trigger = dp(72);
        maxPull = dp(110);

        badge = new FrameLayout(context);
        GradientDrawable shell = new GradientDrawable();
        shell.setColor(0xFFFFFFFF);
        shell.setCornerRadius(dp(18));
        shell.setStroke(dp(1), Ui.LINE);
        badge.setBackground(shell);
        badge.setElevation(dp(2));
        badge.setAlpha(0f);
        badge.setContentDescription("下拉刷新");

        arrow = new ImageView(context);
        arrow.setImageDrawable(new Ui.Glyph("down", Ui.MUTED));
        badge.addView(arrow, new FrameLayout.LayoutParams(dp(16), dp(16), android.view.Gravity.CENTER));
        ring = new SpinRing(context, Ui.ACCENT);
        ring.setVisibility(GONE);
        badge.addView(ring, new FrameLayout.LayoutParams(dp(18), dp(18), android.view.Gravity.CENTER));

        LayoutParams params = new LayoutParams(dp(36), dp(36), android.view.Gravity.TOP | android.view.Gravity.CENTER_HORIZONTAL);
        params.topMargin = dp(2);
        addView(badge, params);
        setClipChildren(false);
    }

    void setTarget(View scrollingChild) {
        target = scrollingChild;
    }

    void setOnRefresh(Runnable action) {
        onRefresh = action;
    }

    boolean isRefreshing() {
        return refreshing;
    }

    void setRefreshing(boolean value) {
        if (value == refreshing) return;
        if (value) {
            refreshing = true;
            showSpinner();
            settleTo(trigger);
        } else {
            refreshing = false;
            ring.setVisibility(GONE);
            arrow.setVisibility(VISIBLE);
            settleTo(0);
        }
    }

    private void showSpinner() {
        arrow.setVisibility(GONE);
        ring.setVisibility(VISIBLE);
    }

    /** True only at the very top: a pull anywhere else is a normal list scroll. */
    private boolean atTop() {
        if (target == null) return true;
        if (target.getVisibility() != VISIBLE) return true;
        return !target.canScrollVertically(-1);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startX = event.getX();
                startY = event.getY();
                dragging = false;
                cancelSettle();
                return false;
            case MotionEvent.ACTION_MOVE:
                if (refreshing || !atTop()) return false;
                float dy = event.getY() - startY,dx = event.getX() - startX;
                if (dy > slop && dy > Math.abs(dx) * 1.2f) {
                    dragging = true;
                    // Once the pull is clearly vertical, stop DrawerLayout from stealing the rest
                    // of this gesture for its left-edge swipe.
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE: {
                float distance = Math.max(0f, event.getY() - startY);
                pull = Math.min(maxPull, distance * TENSION);
                applyPull(pull);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                boolean fire = dragging && pull >= trigger && !refreshing;
                dragging = false;
                if (fire) {
                    refreshing = true;
                    showSpinner();
                    settleTo(trigger);
                    if (onRefresh != null) onRefresh.run();
                } else {
                    settleTo(refreshing ? trigger : 0);
                }
                return true;
            }
            default:
                return super.onTouchEvent(event);
        }
    }

    /** Moves every child except the badge; the badge itself rides in the gap the pull opens. */
    private void applyPull(float value) {
        float progress = Math.min(1f, value / trigger);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child == badge) continue;
            child.setTranslationY(value);
        }
        badge.setTranslationY(value - dp(40));
        badge.setAlpha(progress);
        badge.setScaleX(0.75f + 0.25f * progress);
        badge.setScaleY(0.75f + 0.25f * progress);
        if (!refreshing) {
            // The arrow turns over once the pull is far enough to actually refresh.
            arrow.setRotation(180f * Math.min(1f, value / trigger));
        } else {
            badge.setAlpha(1f);
            badge.setScaleX(1f);
            badge.setScaleY(1f);
        }
    }

    private void settleTo(float destination) {
        cancelSettle();
        float from = pull;
        settle = android.animation.ValueAnimator.ofFloat(from, destination);
        settle.setDuration(Math.max(120, (long) (220 * Math.abs(destination - from) / Math.max(1f, maxPull))));
        settle.addUpdateListener(a -> {
            pull = (float) a.getAnimatedValue();
            applyPull(pull);
        });
        settle.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (pull <= 0f && !refreshing) {
                    badge.setAlpha(0f);
                    for (int i = 0; i < getChildCount(); i++) {
                        View child = getChildAt(i);
                        if (child != badge) child.setTranslationY(0f);
                    }
                }
            }
        });
        settle.start();
    }

    private void cancelSettle() {
        if (settle != null) {
            settle.cancel();
            settle = null;
        }
    }

    @Override protected void onDetachedFromWindow() {
        cancelSettle();
        super.onDetachedFromWindow();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
