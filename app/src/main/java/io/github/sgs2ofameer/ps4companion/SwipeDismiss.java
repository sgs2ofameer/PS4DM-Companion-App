package io.github.sgs2ofameer.ps4companion;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;

/** Swipe a view left or right to dismiss it (used for tab cards). Taps still work normally. */
final class SwipeDismiss implements View.OnTouchListener {

    private final Runnable onDismiss;
    private final int slop;
    private final float minFling;
    private float downX, downY;
    private boolean swiping, dismissed;
    private VelocityTracker vt;

    SwipeDismiss(View v, Runnable onDismiss) {
        this.onDismiss = onDismiss;
        ViewConfiguration vc = ViewConfiguration.get(v.getContext());
        slop = vc.getScaledTouchSlop();
        minFling = vc.getScaledMinimumFlingVelocity() * 8f;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View v, MotionEvent e) {
        if (dismissed) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getRawX();
                downY = e.getRawY();
                swiping = false;
                if (vt != null) vt.recycle();
                vt = VelocityTracker.obtain();
                vt.addMovement(e);
                return false;                          // let the card show its press state / handle taps

            case MotionEvent.ACTION_MOVE: {
                if (vt != null) vt.addMovement(e);
                float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                if (!swiping && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                    swiping = true;
                    ViewParent p = v.getParent();
                    if (p != null) p.requestDisallowInterceptTouchEvent(true);   // stop the list scrolling
                    MotionEvent cancel = MotionEvent.obtain(e);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    v.onTouchEvent(cancel);                                       // no click after a swipe
                    cancel.recycle();
                }
                if (swiping) {
                    v.setTranslationX(dx);
                    v.setAlpha(Math.max(0.15f, 1f - Math.abs(dx) / Math.max(1, v.getWidth())));
                    return true;
                }
                return false;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!swiping) {
                    recycle();
                    return false;
                }
                float dx = e.getRawX() - downX;
                float vx = 0;
                if (vt != null && e.getActionMasked() == MotionEvent.ACTION_UP) {
                    vt.addMovement(e);
                    vt.computeCurrentVelocity(1000);
                    vx = vt.getXVelocity();
                }
                recycle();
                swiping = false;
                boolean fling = Math.abs(vx) > minFling && Math.signum(vx) == Math.signum(dx);
                if (e.getActionMasked() == MotionEvent.ACTION_UP && (Math.abs(dx) > v.getWidth() * 0.4f || fling)) {
                    dismissed = true;
                    float dir = Math.signum(dx == 0 ? vx : dx);
                    v.animate().translationX(dir * v.getWidth() * 1.3f).alpha(0f).setDuration(170)
                            .withEndAction(onDismiss).start();
                } else {
                    v.animate().translationX(0f).alpha(1f).setDuration(150).start();
                }
                return true;
            }
        }
        return false;
    }

    private void recycle() {
        if (vt != null) {
            vt.recycle();
            vt = null;
        }
    }
}
