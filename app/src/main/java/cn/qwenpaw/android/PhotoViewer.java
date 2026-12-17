package cn.qwenpaw.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import androidx.appcompat.widget.AppCompatImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.util.Locale;

/**
 * Full-screen photo viewer in the WeChat/QQ idiom: black canvas, pinch-to-zoom, one-finger pan,
 * swipe-down or tap to close. Kept dependency-free so the APK does not grow a photo library.
 */
final class PhotoViewer extends Dialog {
    static void open(Activity activity, Bitmap bitmap, String title, Runnable afterDismiss, String actionLabel, Runnable action){
        new PhotoViewer(activity,bitmap,title,afterDismiss,actionLabel,action).show();
    }

    private final Activity activity;
    private final Bitmap bitmap;
    private final String title;
    private PhotoViewer(Activity activity,Bitmap bitmap,String title,Runnable afterDismiss,String actionLabel,Runnable action){
        super(activity,android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        this.activity=activity;this.bitmap=bitmap;this.title=title;
        setCanceledOnTouchOutside(false);
        FrameLayout root=new FrameLayout(activity);root.setBackgroundColor(Color.BLACK);
        PhotoView photo=new PhotoView(activity,this::dismiss,this::showSaveMenu);photo.setImageBitmap(bitmap);
        root.addView(photo,new FrameLayout.LayoutParams(-1,-1));

        TextView close=chrome(activity,"×",24);
        close.setContentDescription("关闭图片");
        close.setOnClickListener(v->dismiss());
        FrameLayout.LayoutParams closeParams=new FrameLayout.LayoutParams(dp(activity,46),dp(activity,46),Gravity.TOP|Gravity.START);
        closeParams.topMargin=dp(activity,24);closeParams.leftMargin=dp(activity,16);root.addView(close,closeParams);

        TextView name=chrome(activity,title==null?"":title,13);
        name.setMaxLines(1);name.setAlpha(0.9f);name.setPadding(dp(activity,12),dp(activity,8),dp(activity,12),dp(activity,8));
        FrameLayout.LayoutParams nameParams=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        nameParams.topMargin=dp(activity,28);root.addView(name,nameParams);

        if(action!=null&&actionLabel!=null&&!actionLabel.isEmpty()){
            TextView more=chrome(activity,actionLabel,13);
            // Run the action before dismissal: the dismiss callback may delete the backing file.
            more.setOnClickListener(v->{action.run();dismiss();});
            FrameLayout.LayoutParams moreParams=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END);
            moreParams.bottomMargin=dp(activity,28);moreParams.rightMargin=dp(activity,20);root.addView(more,moreParams);
        }
        setContentView(root,new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
        Window window=getWindow();
        if(window!=null){
            window.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            window.setStatusBarColor(Color.BLACK);
            window.setNavigationBarColor(Color.BLACK);
        }
        setOnDismissListener(d->{if(afterDismiss!=null)afterDismiss.run();});
    }
    private void showSaveMenu(){
        new AlertDialog.Builder(activity)
            .setTitle("图片")
            .setItems(new String[]{"保存到相册"},(dialog,which)->saveImage())
            .setNegativeButton("取消",null)
            .show();
    }
    private void saveImage(){
        Bitmap copy;
        try{copy=bitmap.copy(Bitmap.Config.ARGB_8888,false);}
        catch(Exception e){Toast.makeText(activity,"保存失败：图片已释放",Toast.LENGTH_LONG).show();return;}
        if(copy==null){Toast.makeText(activity,"保存失败：无法复制图片",Toast.LENGTH_LONG).show();return;}
        String name=title;
        new Thread(()->{
            String error=null;
            try{saveBitmap(activity,copy,name);}
            catch(Exception e){error=e.getMessage()==null?"无法写入相册":e.getMessage();}
            finally{copy.recycle();}
            String message=error==null?"已保存到相册":("保存失败："+error);
            activity.runOnUiThread(()->{if(!activity.isFinishing()&&!activity.isDestroyed())Toast.makeText(activity,message,Toast.LENGTH_LONG).show();});
        },"save-image").start();
    }
    private static void saveBitmap(Activity activity,Bitmap bitmap,String title) throws Exception{
        String base=title==null?"qwenpaw":title;
        int dot=base.lastIndexOf('.');if(dot>0)base=base.substring(0,dot);
        base=base.replaceAll("[\\\\/:*?\"<>|]","_").trim();
        if(base.isEmpty())base="qwenpaw";
        String name=base+".jpg";
        ContentValues values=new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
        values.put(MediaStore.MediaColumns.MIME_TYPE,"image/jpeg");
        if(Build.VERSION.SDK_INT>=29){
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/QwenPaw");
            values.put(MediaStore.MediaColumns.IS_PENDING,1);
            Uri target=activity.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
            if(target==null)throw new java.io.IOException("无法在相册中创建文件");
            try{
                try(OutputStream out=activity.getContentResolver().openOutputStream(target)){
                    if(out==null||!bitmap.compress(Bitmap.CompressFormat.JPEG,92,out))throw new java.io.IOException("图片编码失败");
                }
                ContentValues done=new ContentValues();done.put(MediaStore.MediaColumns.IS_PENDING,0);
                activity.getContentResolver().update(target,done,null,null);
            }catch(Exception e){
                activity.getContentResolver().delete(target,null,null);throw e;
            }
        }else{
            // API 26-28 fallback; needs WRITE_EXTERNAL_STORAGE on devices that predate scoped storage.
            String saved=MediaStore.Images.Media.insertImage(activity.getContentResolver(),bitmap,name,null);
            if(saved==null)throw new java.io.IOException("无法写入相册");
        }
    }
    @Override public void show(){
        super.show();
        Window window=getWindow();
        if(window!=null){
            WindowManager.LayoutParams lp=window.getAttributes();
            lp.width=ViewGroup.LayoutParams.MATCH_PARENT;lp.height=ViewGroup.LayoutParams.MATCH_PARENT;
            lp.gravity=Gravity.TOP|Gravity.START;lp.dimAmount=0f;
            window.setAttributes(lp);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            window.getDecorView().setBackgroundColor(Color.BLACK);
        }
    }

    private static TextView chrome(Context context,String text,int size){
        TextView view=new TextView(context);view.setText(text);view.setTextColor(Color.WHITE);
        view.setTextSize(size);view.setGravity(Gravity.CENTER);view.setIncludeFontPadding(false);
        view.setBackground(round(context,0x66000000,22));view.setPadding(dp(context,12),dp(context,8),dp(context,12),dp(context,8));
        return view;
    }
    private static android.graphics.drawable.GradientDrawable round(Context context,int color,int radius){
        android.graphics.drawable.GradientDrawable d=new android.graphics.drawable.GradientDrawable();
        d.setColor(color);d.setCornerRadius(dp(context,radius));return d;
    }
    private static int dp(Context context,float value){return Math.round(value*context.getResources().getDisplayMetrics().density);}

    /** ImageView with fit-to-screen base, pinch/pan and swipe-down dismissal. */
    static final class PhotoView extends AppCompatImageView {
        private final Matrix matrix=new Matrix();
        private final Matrix base=new Matrix();
        private final ScaleGestureDetector scaleDetector;
        private final GestureDetector gestureDetector;
        private final Runnable close;
        private float scale=1f,lastX,lastY,downY;

        PhotoView(Context context,Runnable close,Runnable onLongPress){
            super(context);this.close=close;
            setScaleType(ScaleType.MATRIX);
            gestureDetector=new GestureDetector(context,new GestureDetector.SimpleOnGestureListener(){
                @Override public boolean onSingleTapConfirmed(MotionEvent e){close.run();return true;}
                @Override public void onLongPress(MotionEvent e){if(onLongPress!=null)onLongPress.run();}
                @Override public boolean onDoubleTap(MotionEvent e){
                    matrix.set(base);
                    if(scale<=1.01f){
                        float target=2.4f;
                        matrix.postScale(target,target,e.getX(),e.getY());scale=target;clamp();
                    }else scale=1f;
                    setImageMatrix(matrix);return true;
                }
            });
            scaleDetector=new ScaleGestureDetector(context,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                @Override public boolean onScale(ScaleGestureDetector detector){
                    float next=Math.max(1f,Math.min(5f,scale*detector.getScaleFactor()));
                    float factor=next/scale;scale=next;
                    matrix.postScale(factor,factor,detector.getFocusX(),detector.getFocusY());
                    clamp();setImageMatrix(matrix);return true;
                }
            });
            setOnTouchListener((v,event)->onPhotoTouch(event));
        }
        @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
            super.onSizeChanged(w,h,oldw,oldh);fit();
        }
        private void fit(){
            Drawable d=getDrawable();if(d==null||getWidth()==0||getHeight()==0)return;
            float dw=d.getIntrinsicWidth(),dh=d.getIntrinsicHeight();
            if(dw<=0||dh<=0)return;
            float s=Math.min(getWidth()/dw,getHeight()/dh);
            base.reset();base.setScale(s,s);
            base.postTranslate((getWidth()-dw*s)/2f,(getHeight()-dh*s)/2f);
            matrix.set(base);scale=1f;setImageMatrix(matrix);
        }
        private boolean onPhotoTouch(MotionEvent event){
            scaleDetector.onTouchEvent(event);
            gestureDetector.onTouchEvent(event);
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    lastX=event.getX();lastY=event.getY();downY=event.getY();return true;
                case MotionEvent.ACTION_MOVE:
                    if(scaleDetector.isInProgress())return true;
                    float dx=event.getX()-lastX,dy=event.getY()-lastY;
                    if(scale>1.01f){
                        matrix.postTranslate(dx,dy);clamp();setImageMatrix(matrix);
                    }else if(event.getY()>downY+4){
                        matrix.set(base);matrix.postTranslate(0,event.getY()-downY);setImageMatrix(matrix);
                    }
                    lastX=event.getX();lastY=event.getY();return true;
                case MotionEvent.ACTION_UP:
                    if(scale<=1.01f&&event.getY()-downY>dp(getContext(),110)){close.run();return true;}
                    if(scale<=1.01f)fit();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    if(scale<=1.01f)fit();return true;
            }
            return true;
        }
        private void clamp(){
            Drawable d=getDrawable();if(d==null)return;
            RectF rect=new RectF(0,0,d.getIntrinsicWidth(),d.getIntrinsicHeight());matrix.mapRect(rect);
            float dx=0,dy=0,w=getWidth(),h=getHeight();
            if(rect.width()<=w)dx=(w-rect.width())/2-rect.left;
            else if(rect.left>0)dx=-rect.left;else if(rect.right<w)dx=w-rect.right;
            if(rect.height()<=h)dy=(h-rect.height())/2-rect.top;
            else if(rect.top>0)dy=-rect.top;else if(rect.bottom<h)dy=h-rect.bottom;
            if(dx!=0||dy!=0)matrix.postTranslate(dx,dy);
        }
    }
}
