package os.eter.wall;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import java.io.InputStream;

public final class Wall extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        String name = intent.getStringExtra("id");
        if (name == null || !name.matches("[a-z]+")) return;
        try (InputStream in = ctx.getAssets().open(name + ".jpg")) {
            WallpaperManager wm = ctx.getSystemService(WallpaperManager.class);
            Bitmap img = BitmapFactory.decodeStream(in);
            if (img == null) throw new IllegalArgumentException("JPEG");
            int w=1080, h=1920;
            float scale=Math.max((float)w/img.getWidth(),(float)h/img.getHeight());
            Bitmap target=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(target);
            canvas.translate((w-img.getWidth()*scale)*(name.equals("neon") ? .76f : name.equals("ocaso") ? .32f : .5f),(h-img.getHeight()*scale)/2);
            canvas.scale(scale,scale);
            canvas.drawBitmap(img,0,0,new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
            int id=wm.setBitmap(target,null,false,WallpaperManager.FLAG_SYSTEM|WallpaperManager.FLAG_LOCK);
            setResultCode(id > 0 ? 1 : 0);
        } catch (Exception e) {
            setResultCode(0);
        }
    }
}
