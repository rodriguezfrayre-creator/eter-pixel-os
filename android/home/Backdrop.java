package os.eter.home;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.FrameLayout;

/** Keep the wallpaper's display list when a page turns. Only the crop and veil move. */
final class Backdrop extends FrameLayout {
    private final View veil;
    private Art current;
    Backdrop(Context context){
        super(context);
        veil=new View(context);veil.setBackgroundColor(0x98080519);veil.setAlpha(0);
        addView(veil,-1,-1);
    }
    void show(Bitmap bitmap,int index,boolean home,boolean picker){
        if(bitmap!=null&&(current==null||current.bitmap!=bitmap)){
            Art old=current;
            current=new Art(getContext(),bitmap,index);
            addView(current,getChildCount()-1,new LayoutParams(-1,-1));
            if(old!=null){
                old.animate().cancel();
                while(getChildCount()>3)removeViewAt(0);
                current.setAlpha(0);
                Motion.to(current,Motion.TURN).alpha(1).withEndAction(()->removeView(old)).start();
            }
        }
        if(current!=null){
            float offset=home?(index==3?.095f:index==2?.098f:index==0?.07f:index==1?.066f:0):0;
            current.crop=offset;
            if(current.isLaidOut())Motion.to(current,Motion.TURN).translationY(-offset*getHeight()).start();
        }
        Motion.to(veil,Motion.TURN).alpha(picker?1:0).start();
    }
    private static final class Art extends View {
        final Bitmap bitmap;
        final int index;
        float crop;
        final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        Art(Context context,Bitmap image,int i){
            super(context);bitmap=image;index=i;
            paint.setShader(new BitmapShader(image,Shader.TileMode.CLAMP,Shader.TileMode.MIRROR));
        }
        @Override protected void onMeasure(int w,int h){
            super.onMeasure(w,h);
            setMeasuredDimension(getMeasuredWidth(),Math.round(getMeasuredHeight()*1.10f));
        }
        @Override protected void onSizeChanged(int w,int height,int oldW,int oldH){
            float h=height/1.10f;
            float scale=Math.max((float)w/bitmap.getWidth(),h/bitmap.getHeight());
            float x=(w-bitmap.getWidth()*scale)*(index==2?.76f:index==3?.32f:.5f);
            Matrix m=new Matrix();m.setScale(scale,scale);m.postTranslate(x,(h-bitmap.getHeight()*scale)/2);
            paint.getShader().setLocalMatrix(m);
            setTranslationY(-crop*h);
        }
        @Override protected void onDraw(Canvas c){c.drawRect(0,0,getWidth(),getHeight(),paint);}
    }
}
