package uz.karnod.shashka;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** The 8 by 8 board; cells are listed from the top left as the player sees them. */
class BoardView extends ViewGroup {
    final CellView[] cells = new CellView[64];

    BoardView(Context context) {
        super(context);
        int frame = (int) (5 * context.getResources().getDisplayMetrics().density);
        setPadding(frame, frame, frame, frame);
        for (int i = 0; i < 64; i++) {
            cells[i] = new CellView(context, i);
            addView(cells[i]);
        }
    }

    private boolean flipped;

    void setFlipped(boolean flipped) {
        this.flipped = flipped;
        requestLayout();
    }

    /** The square shown at a screen position, counted row by row from the top left. */
    int squareAt(int position) {
        int row = position / 8, col = position % 8;
        return flipped ? row * 8 + 7 - col : (7 - row) * 8 + col;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        int cell = (width - getPaddingLeft() - getPaddingRight()) / 8;
        int spec = MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY);
        for (View child : cells) child.measure(spec, spec);
        setMeasuredDimension(width, cell * 8 + getPaddingTop() + getPaddingBottom());
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int cell = cells[0].getMeasuredWidth();
        int left = (r - l - cell * 8) / 2;
        for (int position = 0; position < 64; position++) {
            View child = cells[squareAt(position)];
            int x = left + position % 8 * cell, y = getPaddingTop() + position / 8 * cell;
            child.layout(x, y, x + cell, y + cell);
        }
    }
}
