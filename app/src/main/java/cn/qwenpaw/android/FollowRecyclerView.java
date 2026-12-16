package cn.qwenpaw.android;

import android.content.Context;
import android.view.MotionEvent;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

/** Content can grow without changing the RecyclerView's own bounds. */
final class FollowRecyclerView extends RecyclerView {
    Runnable afterLayout, onTopPull;
    private float downY;
    private boolean scrolledInGesture;
    FollowRecyclerView(Context context){super(context);}
    @Override public boolean onTouchEvent(MotionEvent event){
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN){downY=event.getY();scrolledInGesture=false;}
        // At the very top the list cannot scroll, so onScrolled never fires. A short upward
        // drag is still an explicit request for older history and should trigger the page load.
        if(event.getActionMasked()==MotionEvent.ACTION_UP&&onTopPull!=null){
            float threshold=28f*getResources().getDisplayMetrics().density;
            if(!scrolledInGesture&&downY-event.getY()>threshold){
                LayoutManager manager=getLayoutManager();
                int first=manager instanceof LinearLayoutManager linear?linear.findFirstVisibleItemPosition():-1;
                if(first>=0&&first<=1)onTopPull.run();
            }
        }
        return super.onTouchEvent(event);
    }
    @Override public void onScrolled(int dx,int dy){
        // A gesture that already moved the list reaches pagination through onScrolled; firing the
        // top-pull callback again on ACTION_UP would fetch two pages for one swipe.
        scrolledInGesture=true;
        super.onScrolled(dx,dy);
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){super.onLayout(changed,l,t,r,b);if(afterLayout!=null)afterLayout.run();}
}
