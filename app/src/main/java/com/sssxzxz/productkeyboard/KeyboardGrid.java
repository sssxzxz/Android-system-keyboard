package com.sssxzxz.productkeyboard;
import android.content.Context;
import android.graphics.drawable.InsetDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/** Exact cell geometry shared by the keyboard and its layout preview. */
final class KeyboardGrid extends ViewGroup {
    // Classic keys share four columns, but the side strip and number pad have different row counts.
    private static final class Cell extends LayoutParams {
        final int column, row, span, columns, rows;
        Cell(int column, int row, int span, int columns, int rows) {
            super(0,0);
            this.column=column; this.row=row; this.span=span; this.columns=columns; this.rows=rows;
        }
        int left(int w) { return column*w/columns; }
        int right(int w) { return (column+span)*w/columns; }
        int top(int h) { return row*h/rows; }
        int bottom(int h) { return (row+1)*h/rows; }
    }
    private final int gap;
    KeyboardGrid(Context context) {
        super(context); setMotionEventSplittingEnabled(true);
        gap=Math.max(1,Math.round(2*getResources().getDisplayMetrics().density));
    }
    void put(View child,int position,int span) {
        put(child,new Cell(position%5,position/5,span,5,5));
    }
    void putClassicFunction(View child,int row,boolean right) {
        put(child,new Cell(right?3:0,row,1,4,5));
    }
    void putClassicNumber(View child,int position,int span,boolean functionsOnRight) {
        put(child,new Cell((functionsOnRight?0:1)+position%3,position/3,span,4,4));
    }
    /** The visible gap is drawn inside each key, so touches between keys are never lost. */
    private void put(View child,Cell cell) {
        int l=child.getPaddingLeft(),t=child.getPaddingTop(),r=child.getPaddingRight(),b=child.getPaddingBottom();
        child.setBackground(new InsetDrawable(child.getBackground(),gap));
        child.setPadding(l+gap,t+gap,r+gap,b+gap);
        addView(child,cell);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        // The next finger is down: commit keys that normally wait for release first.
        if(event.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN)
            for(int i=0;i<getChildCount();i++) {
                View v=getChildAt(i); if(v instanceof KeyboardButton && v.isPressed()) ((KeyboardButton)v).flushTap();
            }
        return super.dispatchTouchEvent(event);
    }
    void cancelTouches() {
        for(int i=0;i<getChildCount();i++) if(getChildAt(i) instanceof KeyboardButton) ((KeyboardButton)getChildAt(i)).cancelTouch();
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec) {
        int w=MeasureSpec.getSize(widthSpec), h=MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w,h);
        for(int i=0;i<getChildCount();i++) {
            View v=getChildAt(i); Cell cell=(Cell)v.getLayoutParams();
            int cw=cell.right(w)-cell.left(w), ch=cell.bottom(h)-cell.top(h);
            v.measure(MeasureSpec.makeMeasureSpec(Math.max(1,cw),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(Math.max(1,ch),MeasureSpec.EXACTLY));
        }
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
        int w=r-l,h=b-t;
        for(int i=0;i<getChildCount();i++) {
            View v=getChildAt(i); Cell cell=(Cell)v.getLayoutParams();
            v.layout(cell.left(w),cell.top(h),cell.right(w),cell.bottom(h));
        }
    }
}
