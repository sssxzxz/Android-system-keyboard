package com.sssxzxz.productkeyboard;
import android.content.Context;
import android.graphics.drawable.InsetDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/** Exact cell geometry shared by the keyboard and its layout preview. */
final class KeyboardGrid extends ViewGroup {
    private final int gap;
    KeyboardGrid(Context context) {
        super(context); setMotionEventSplittingEnabled(true);
        gap=Math.max(1,Math.round(2*getResources().getDisplayMetrics().density));
    }
    /** The visible gap is drawn inside each key, so touches between keys are never lost. */
    void put(View child,int position,int span) {
        int l=child.getPaddingLeft(),t=child.getPaddingTop(),r=child.getPaddingRight(),b=child.getPaddingBottom();
        child.setBackground(new InsetDrawable(child.getBackground(),gap));
        child.setPadding(l+gap,t+gap,r+gap,b+gap);
        child.setTag(new int[]{position,span}); addView(child,new LayoutParams(0,0));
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
            View v=getChildAt(i); int[] p=(int[])v.getTag(); int c=p[0]%5,r=p[0]/5;
            int cw=(c+p[1])*w/5-c*w/5, ch=(r+1)*h/5-r*h/5;
            v.measure(MeasureSpec.makeMeasureSpec(Math.max(1,cw),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(Math.max(1,ch),MeasureSpec.EXACTLY));
        }
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b) {
        int w=r-l,h=b-t;
        for(int i=0;i<getChildCount();i++) {
            View v=getChildAt(i); int[] p=(int[])v.getTag(); int c=p[0]%5,row=p[0]/5;
            v.layout(c*w/5,row*h/5,(c+p[1])*w/5,(row+1)*h/5);
        }
    }
}
