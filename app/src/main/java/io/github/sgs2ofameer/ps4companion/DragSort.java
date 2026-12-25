package io.github.sgs2ofameer.ps4companion;

import android.content.ClipData;
import android.view.DragEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.GridLayout;

import androidx.core.widget.NestedScrollView;

import java.util.ArrayList;
import java.util.List;

/**
 * Press and hold a card of a grid, then drag it to its new place. Each card carries what it
 * shows as its tag, and the new order is reported with those tags.
 */
final class DragSort implements View.OnDragListener {

    interface Listener {
        void reordered(List<Object> order);

        /** The card was held and let go without moving it. */
        void held(View card);
    }

    private final GridLayout grid;
    private final Listener listener;
    private View dragged;
    private int from;
    private float startX, startY;
    private boolean moved;

    private DragSort(GridLayout grid, Listener listener) {
        this.grid = grid;
        this.listener = listener;
    }

    static void attach(GridLayout grid, Listener listener) {
        grid.setOnDragListener(new DragSort(grid, listener));
    }

    static void start(View card) {
        // empty text: letting go over the address box then types nothing
        card.startDragAndDrop(ClipData.newPlainText("", ""), new View.DragShadowBuilder(card), card, 0);
    }

    @Override
    public boolean onDrag(View v, DragEvent e) {
        switch (e.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                Object state = e.getLocalState();
                if (!(state instanceof View) || ((View) state).getParent() != grid) return false;
                dragged = (View) state;
                from = grid.indexOfChild(dragged);
                moved = false;
                startX = Float.NaN;
                dragged.setAlpha(0.3f);
                return true;
            case DragEvent.ACTION_DRAG_LOCATION:
                if (dragged == null) return true;
                if (Float.isNaN(startX)) {
                    startX = e.getX();
                    startY = e.getY();
                }
                int slop = ViewConfiguration.get(grid.getContext()).getScaledTouchSlop();
                if (Math.hypot(e.getX() - startX, e.getY() - startY) > slop) moved = true;
                if (moved) {
                    scrollAtEdges(e.getY());
                    moveTo(e.getX(), e.getY());
                }
                return true;
            case DragEvent.ACTION_DRAG_ENDED:
                if (dragged == null) return true;
                View card = dragged;
                dragged = null;
                card.setAlpha(1f);
                if (!moved) {
                    card.post(() -> listener.held(card));
                } else if (grid.indexOfChild(card) != from) {
                    List<Object> order = new ArrayList<>();
                    for (int i = 0; i < grid.getChildCount(); i++) order.add(grid.getChildAt(i).getTag());
                    // the listener rebuilds the grid, which must not happen during the event
                    grid.post(() -> listener.reordered(order));
                }
                return true;
            default:
                return true;
        }
    }

    private void moveTo(float x, float y) {
        if (grid.isLayoutRequested()) return;       // positions are stale until the last move is laid out
        for (int i = 0; i < grid.getChildCount(); i++) {
            View child = grid.getChildAt(i);
            if (child == dragged) continue;
            if (x >= child.getLeft() && x <= child.getRight() && y >= child.getTop() && y <= child.getBottom()) {
                grid.removeView(dragged);
                grid.addView(dragged, i);
                return;
            }
        }
    }

    /** A long list scrolls while a card is held near the top or bottom. */
    private void scrollAtEdges(float y) {
        ViewParent p = grid.getParent();
        while (p != null && !(p instanceof NestedScrollView)) p = p.getParent();
        if (p == null) return;
        NestedScrollView scroll = (NestedScrollView) p;
        int[] g = new int[2], s = new int[2];
        grid.getLocationInWindow(g);
        scroll.getLocationInWindow(s);
        float at = g[1] + y - s[1];
        float density = grid.getResources().getDisplayMetrics().density;
        if (at < 72 * density) scroll.scrollBy(0, (int) (-14 * density));
        else if (at > scroll.getHeight() - 72 * density) scroll.scrollBy(0, (int) (14 * density));
    }
}
