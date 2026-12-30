// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.view.MotionEvent;
import android.view.View;
import android.widget.ListView;

/** The list owns the gesture, so recycling the row under the handle does not end the drag. */
final class DragRows implements View.OnTouchListener, Runnable {
    interface Drop { void move(int from,int to); }
    private final ListView list;
    private final Drop drop;
    private final int handle;
    private int from=-1, target, y, step;
    private View marker;

    DragRows(ListView view,Drop action){
        list=view;drop=action;
        handle=((Ui)view.getContext()).dp(56);
        view.setOnTouchListener(this);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){}
            public void onViewDetachedFromWindow(View v){reset();}
        });
    }
    private void reset(){
        list.removeCallbacks(this);
        list.requestDisallowInterceptTouchEvent(false);
        if(marker!=null)marker.setBackgroundColor(0);
        marker=null;from=-1;step=0;
    }
    private void highlight(){
        if(list.getChildCount()==0)return;
        int idx=list.pointToPosition(list.getWidth()/2,Math.min(Math.max(y,1),list.getHeight()-2));
        if(idx<0)idx=y<=0?list.getFirstVisiblePosition():list.getLastVisiblePosition();
        if(marker!=null)marker.setBackgroundColor(0);
        target=idx;
        marker=list.getChildAt(idx-list.getFirstVisiblePosition());
        if(marker!=null)marker.setBackgroundColor(Art.SOFT);
    }
    @Override public void run(){
        if(from<0||step==0)return;
        list.smoothScrollBy(step*handle/2,70);highlight();list.postDelayed(this,85);
    }
    @Override public boolean onTouch(View v, MotionEvent e){
        y=(int)e.getY();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if(e.getX()>handle)return false;
                from=list.pointToPosition((int)e.getX(),y);
                if(from<0)return false;
                list.requestDisallowInterceptTouchEvent(true);
                highlight();break;
            case MotionEvent.ACTION_MOVE:
                if(from<0)return false;
                highlight();
                int next=y<handle/2?-1:y>list.getHeight()-handle/2?1:0;
                if(next!=step){list.removeCallbacks(this);step=next;if(step!=0)list.post(this);}
                break;
            case MotionEvent.ACTION_UP:
                if(from<0)return false;
                highlight();int i=from,j=target;reset();
                if(j>=0&&i!=j&&Math.max(i,j)<list.getCount())drop.move(i,j);
                break;
            case MotionEvent.ACTION_CANCEL:reset();break;
        }
        return true;
    }
}
