package os.eter.home;

import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.AtomicFile;
import java.io.*;
import java.util.*;

/** Files chosen through DocumentsUI stay under the launcher's private files directory. */
final class Artwork {
    final Bitmap source;
    final String name;
    float zoom=1,x=.5f,y=.5f;
    boolean original;
    Artwork(Bitmap source,String name){this.source=source;this.name=name;}

    static Artwork read(Context c,Uri uri,boolean photo)throws IOException{
        if(!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()))throw new IOException();
        ContentResolver resolver=c.getContentResolver();
        String label=photo?"Foto de perfil":"Mi fondo";
        try(Cursor cur=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(cur!=null&&cur.moveToFirst()&&!cur.isNull(0)){
                String s=cur.getString(0).replaceFirst("\\.[^.]+$","").replaceAll("[\\p{C}_]+"," ").trim();
                if(!s.isEmpty())label=s.substring(0,Math.min(s.length(),64));
            }
        }catch(RuntimeException ignored){}
        // ImageDecoder applies EXIF orientation before the editor sees the pixels.
        Bitmap image=ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri),(decoder,info,src)->{
            double w=info.getSize().getWidth(),h=info.getSize().getHeight();
            double factor=Math.max(1,Math.max(Math.max(w,h)/(photo?1800:3584),
                Math.sqrt(w*h/(photo?2600000:5400000))));
            decoder.setTargetSize(Math.max(1,(int)(w/factor)),Math.max(1,(int)(h/factor)));
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
        return new Artwork(image,label);
    }
    static File file(Context c,String id){
        if(!id.matches("local[0-9a-f]{32}"))throw new IllegalArgumentException();
        return new File(c.getFilesDir(),id+".jpg");
    }
    static String save(Context c,Bitmap bitmap)throws IOException{
        String id="local"+UUID.randomUUID().toString().replace("-","");
        AtomicFile dest=new AtomicFile(file(c,id));
        FileOutputStream out=dest.startWrite();
        try{
            if(!bitmap.compress(Bitmap.CompressFormat.JPEG,96,out))throw new IOException();
            dest.finishWrite(out);return id;
        }catch(IOException|RuntimeException e){dest.failWrite(out);throw e;}
    }
    static Bitmap decode(Context c,String id,int sample){
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=sample;
        return BitmapFactory.decodeFile(file(c,id).getPath(),opts);
    }
    float scale(int w,int h){return zoom*Math.max(w/(float)source.getWidth(),h/(float)source.getHeight());}
    void clamp(int w,int h){
        float s=scale(w,h);
        float dx=w/(2*s*source.getWidth()),dy=h/(2*s*source.getHeight());
        x=Math.max(dx,Math.min(1-dx,x));y=Math.max(dy,Math.min(1-dy,y));
    }
    void draw(Canvas canvas,int w,int h){
        float s=scale(w,h);
        canvas.save();
        canvas.drawColor(0xff17161a);
        canvas.translate(w*.5f-source.getWidth()*s*x,h*.5f-source.getHeight()*s*y);
        canvas.scale(s,s);
        canvas.drawBitmap(source,0,0,new Paint(Paint.FILTER_BITMAP_FLAG));
        canvas.restore();
    }
    Bitmap crop(int w,int h){
        Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        draw(new Canvas(b),w,h);return b;
    }
    /** Cluster the visible pixels by hue, saturation and brightness. Prefer distinct, vivid tones. */
    static final class Palette {
        final ArrayList<Integer> colors=new ArrayList<>();
        final boolean dark;
        Palette(Bitmap preview){
            int w=preview.getWidth(),h=preview.getHeight();
            int[] pixels=new int[w*h];preview.getPixels(pixels,0,w,0,0,w,h);
            int[] count=new int[384],red=new int[384],green=new int[384],blue=new int[384];
            float[] hsv=new float[3];double brightness=0;
            for(int px:pixels){
                int r=Color.red(px),g=Color.green(px),b=Color.blue(px);
                brightness+=.2126*r+.7152*g+.0722*b;
                Color.colorToHSV(px,hsv);
                int bin=((int)(hsv[0]/15)%24)*16+(int)(hsv[1]*3.99f)*4+(int)(hsv[2]*3.99f);
                count[bin]++;red[bin]+=r;green[bin]+=g;blue[bin]+=b;
            }
            dark=brightness/pixels.length<133;
            for(int round=0;round<5;round++){
                int best=0;double score=0;
                for(int j=0;j<count.length;j++){
                    int n=count[j];if(n==0)continue;
                    int r=red[j]/n,g=green[j]/n,b=blue[j]/n;
                    int rgb=Color.rgb(r,g,b);Color.colorToHSV(rgb,hsv);
                    double distance=1;
                    for(int c:colors){
                        int dr=r-Color.red(c),dg=g-Color.green(c),db=b-Color.blue(c);
                        distance=Math.min(distance,Math.sqrt(dr*dr+dg*dg+db*db)/170);
                    }
                    if(distance<.28)continue;
                    double chroma=hsv[1]*hsv[2];
                    double value=Math.sqrt(n)*(.04+chroma*(round==0?2:1))*distance;
                    if(value>score){score=value;best=rgb;}
                }
                if(score==0)break;
                colors.add(best);
            }
            if(colors.isEmpty())colors.add(Color.GRAY);
        }
    }
}
