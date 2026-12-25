import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import org.json.JSONObject;

// Herramienta de una sola ejecución bajo app_process de Android 10.
// No se instala un APK, un servicio de accesibilidad ni un proceso persistente.
public final class Eter {
    private static Context context() throws Exception {
        Looper.prepareMainLooper();
        Class<?> thread = Class.forName("android.app.ActivityThread");
        Object main = thread.getMethod("systemMain").invoke(null);
        return (Context)thread.getMethod("getSystemContext").invoke(main);
    }
    public static void main(String[] args) throws Exception {
        Context ctx = context();
        if (args[0].equals("apps")) {
            PackageManager pm = ctx.getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            JSONObject labels = new JSONObject();
            File dir = new File("/data/local/eter/icons");
            dir.mkdirs();
            for (ResolveInfo ri : pm.queryIntentActivities(main, 0)) {
                String pkg = ri.activityInfo.packageName;
                if (labels.has(pkg) || !pkg.matches("[a-zA-Z0-9_.]+")) continue;
                try {
                    labels.put(pkg, ri.loadLabel(pm).toString());
                    File dest = new File(dir, pkg + ".png");
                    if (dest.exists() && dest.lastModified() >= pm.getPackageInfo(pkg,0).lastUpdateTime) continue;
                    Drawable icon = ri.loadIcon(pm);
                    Bitmap target = Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);
                    icon.setBounds(0,0,96,96);
                    icon.draw(new Canvas(target));
                    File tmp = new File(dir, pkg + ".tmp");
                    try (FileOutputStream out = new FileOutputStream(tmp)) {
                        target.compress(Bitmap.CompressFormat.PNG, 100, out);
                    }
                    tmp.renameTo(dest);
                    target.recycle();
                } catch (Exception ignored) { /* El launcher conserva su símbolo alternativo. */ }
            }
            System.out.println(labels.toString());
        } else if (args[0].equals("restore")) {
            WallpaperManager wm=ctx.getSystemService(WallpaperManager.class);
            WallpaperManager.class.getMethod("setWallpaperComponent",ComponentName.class)
                .invoke(wm, ComponentName.unflattenFromString(args[1]));
        }
    }
}
