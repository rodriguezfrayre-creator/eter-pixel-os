package os.eter.home;

import android.graphics.*;
import android.animation.ValueAnimator;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** Shares one crop transform between the preview, the palette and the saved JPEG. */
final class ArtEditor {
    private final NotebookActivity a;
    final Artwork art;
    final boolean photo;
    private final Paper t;
    private LinearLayout swatches;
    private TextView percent,save;
    private SeekBar slider;
    private Crop crop;
    private ValueAnimator zooming;
    private float target;
    private void stopZoom(){
        if(zooming!=null){zooming.cancel();zooming=null;}
    }
    private void stepZoom(float factor){
        if(busy)return;
        float end=factor==0?1:(zooming==null?art.zoom:target)*factor;
        stopZoom();target=Math.max(1,Math.min(12,end));
        float x=art.x,y=art.y;
        zooming=ValueAnimator.ofFloat(art.zoom,target);
        zooming.setInterpolator(Motion.EASE);zooming.setDuration(240);
        zooming.addUpdateListener(v->{
            if(factor==0){
                float f=v.getAnimatedFraction();
                art.x=x+(.5f-x)*f;art.y=y+(.5f-y)*f;
            }
            zoom((float)v.getAnimatedValue());
            if(v.getAnimatedFraction()>=1){zooming=null;analyze();}
        });
        zooming.start();
    }
    private Artwork.Palette palette;
    private int accent;
    private boolean manual;
    boolean busy;
    ArtEditor(NotebookActivity a,Artwork art,boolean photo){
        this.a=a;this.art=art;this.photo=photo;t=a.t;
    }
    private class Crop extends View {
        float lastX,lastY;
        final ScaleGestureDetector pinch;
        Crop(){
            super(a);
            pinch=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                @Override public boolean onScale(ScaleGestureDetector s){
                    zoom(art.zoom*s.getScaleFactor());return true;
                }
            });
            setContentDescription(photo?"Encuadre de perfil":"Recorte del fondo");
        }
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
            if(w>0&&h>0)art.clamp(w,h);
        }
        @Override protected void onDraw(Canvas c){
            int w=getWidth(),h=getHeight();
            float r=photo?w*.5f:a.dp(14);
            Path mask=new Path();mask.addRoundRect(0,0,w,h,r,r,Path.Direction.CW);
            c.save();c.clipPath(mask);art.draw(c,w,h);c.restore();
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(a.dp(2));p.setColor(t.line);c.drawPath(mask,p);
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(busy)return true;
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN)stopZoom();
            pinch.onTouchEvent(e);
            float x=e.getX(),y=e.getY();
            if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&e.getPointerCount()==1){
                float s=art.scale(getWidth(),getHeight());
                art.x-=(x-lastX)/(s*art.source.getWidth());art.y-=(y-lastY)/(s*art.source.getHeight());
                art.clamp(getWidth(),getHeight());invalidate();
            }
            if(e.getActionMasked()==MotionEvent.ACTION_POINTER_UP&&e.getActionIndex()==0){
                x=e.getX(1);y=e.getY(1);
            }
            lastX=x;lastY=y;
            if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL)analyze();
            return true;
        }
    }
    private void zoom(float value){
        if(busy)return;
        art.zoom=Math.max(1,Math.min(12,value));
        if(crop.getWidth()>0)art.clamp(crop.getWidth(),crop.getHeight());
        crop.invalidate();int pct=Math.round(art.zoom*100);
        percent.setText(pct+" %");slider.setProgress(pct);
    }
    private void analyze(){
        if(photo)return;
        Bitmap small=art.crop(72,128);
        palette=new Artwork.Palette(small);small.recycle();
        if(!manual||!palette.colors.contains(accent)){manual=false;accent=palette.colors.get(0);}
        chips();
    }
    private void chips(){
        swatches.removeAllViews();
        Paper sample=new Paper(accent,palette.dark,a.mode);
        String mode=sample.dark?"Oscuro":"Claro";
        a.add(swatches,a.text(mode,a.bold,14,t.em),0,44,1);
        for(int color:palette.colors){
            FrameLayout touch=new FrameLayout(a);
            TextView dot=a.center(a.text(accent==color?"✓":"",Typeface.DEFAULT_BOLD,17,Paper.textOn(Color.WHITE,color,4.5)));
            dot.setBackground(a.bg(color,accent==color?t.ink:t.rule,18));
            touch.addView(dot,new FrameLayout.LayoutParams(a.dp(32),a.dp(32),Gravity.CENTER));
            a.tap(touch,String.format(Locale.ROOT,"Acento #%06X",color&0xffffff),()->{
                if(!busy){accent=color;manual=true;chips();}
            });
            a.add(swatches,touch,46,46);
        }
        save.setBackground(a.bg(sample.accent,sample.line,12));save.setTextColor(sample.onAccent);
    }
    private TextView action(String label,Runnable run){
        TextView v=a.center(a.text(label,a.bold,14,t.ink));v.setBackground(a.bg(t.paper,t.line,12));
        a.tap(v,label,()->{if(!busy)run.run();});return v;
    }
    void show(){
        int height=Math.round(a.getResources().getDisplayMetrics().heightPixels/a.density);
        LinearLayout book=a.line(true);book.setBackground(a.new Frame(false));
        book.setPadding(a.dp(20),a.dp(17),a.dp(22),a.dp(17));
        a.place(book,Gravity.CENTER,11,14,14,-2);
        LinearLayout head=a.line(false);
        a.add(head,a.text("✦ .eter",a.display,22,t.ink),84,46);
        a.divider(head,17);a.space(head,10);
        a.add(head,a.text(photo?"Foto de perfil":"Nuevo fondo",a.bold,16,t.em),0,46,1);
        a.button(head,"\ue5cd","Cerrar",()->a.cancelEdit(),40);
        a.add(book,head,-1,48);a.rule(book);a.space(book,12);
        int h=photo?Math.min(275,height-328):Math.min(370,height-336);
        int w=photo?h:Math.round(h*9/16f);
        LinearLayout center=a.line(false);center.setGravity(Gravity.CENTER);
        crop=new Crop();a.add(center,crop,w,h);a.add(book,center,-1,h);
        a.add(book,a.center(a.text(photo?"Arrastra la foto para encuadrarla":"Arrastra o pellizca para encuadrar",a.ui,13,t.muted)),-1,33);
        if(photo){
            LinearLayout buttons=a.line(false);
            a.add(buttons,action("Elegir otra foto",()->a.chooseImage(true)),0,44,1);
            a.space(buttons,8);a.add(buttons,action("Original",a::resetAvatar),103,44);
            a.add(book,buttons,-1,48);
        }else{
            swatches=a.line(false);a.add(book,swatches,-1,48);
        }
        LinearLayout level=a.line(false);
        a.add(level,a.text("Zoom",a.bold,14,t.ink),0,31,1);
        percent=a.text("",a.mono,14,t.em);a.add(level,percent,-2,31);a.add(book,level,-1,31);
        LinearLayout range=a.line(false);
        a.button(range,"\ue15b","Alejar",()->stepZoom(1/1.15f),42);
        slider=new SeekBar(a);slider.setMin(100);slider.setMax(1200);slider.setContentDescription("Zoom");
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(t.accent));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(t.accent));
        slider.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(t.line));
        a.add(range,slider,0,44,1);
        a.button(range,"\ue145","Acercar",()->stepZoom(1.15f),42);
        a.add(book,range,-1,44);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int v,boolean user){if(user){stopZoom();zoom(v/100f);}}
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){analyze();}
        });
        LinearLayout footer=a.line(false);
        a.button(footer,"\ue5d5","Restablecer encuadre",()->{
            if(busy)return;manual=false;stepZoom(0);
        },44);
        a.space(footer,6);a.add(footer,action("Cancelar",a::cancelEdit),0,46,1);
        a.space(footer,8);
        save=action(photo?"Guardar":"Agregar",()->{
            stopZoom();analyze();busy=true;save.setText("Guardando…");slider.setEnabled(false);
            a.storeArt(this,accent,!photo&&palette.dark);
        });
        save.setBackground(a.bg(t.soft,t.line,12));a.add(footer,save,0,46,1);
        a.add(book,footer,-1,51);zoom(art.zoom);analyze();
    }
}
