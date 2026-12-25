package os.eter.home;
import android.graphics.Color;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;

final class Paper {
    final int accent,paper,ink,soft,line,shadow,muted,em,onAccent,wash,rule,onSoft;
    final boolean dark;
    static int baseColor(Context c){
        try{
            return Color.parseColor(new JSONObject(NotebookActivity.read(c.getAssets().open("theme.json"))).getString("c1"));
        }catch(Exception e){return 0xff5ed6f3;}
    }
    static Paper selected(SharedPreferences prefs,int index,int fallback,int mode){
        return new Paper(prefs.getInt("raw"+index,fallback),prefs.getBoolean("dark"+index,false),mode);
    }
    static int mix(int a,int b,double t) {
        return Color.rgb((int)Math.round(Color.red(a)*(1-t)+Color.red(b)*t),
            (int)Math.round(Color.green(a)*(1-t)+Color.green(b)*t),
            (int)Math.round(Color.blue(a)*(1-t)+Color.blue(b)*t));
    }
    static int textOn(int c,int bg,double target) {
        double l=Color.luminance(bg);
        int end=l<.17913?Color.WHITE:Color.BLACK;
        double low=0,high=1;
        for(int i=0;i<=9;i++){
            double m=i==0?0:(low+high)/2, v=Color.luminance(mix(c,end,m));
            if((Math.max(l,v)+.05)/(Math.min(l,v)+.05)>=target)high=m;
            else low=m;
        }
        return mix(c,end,high);
    }
    Paper(int raw,boolean auto,int mode) {
        dark=mode==0?auto:mode>=2;
        float[] hsv=new float[3];
        Color.colorToHSV(raw,hsv);
        float l=hsv[2]*(1-hsv[1]/2);
        float s=l==0||l==1?0:(hsv[2]-l)/Math.min(l,1-l);
        s=Math.max(.28f,Math.min(.65f,s)); l=Math.max(.4f,Math.min(.56f,l));
        hsv[2]=l+s*Math.min(l,1-l);
        hsv[1]=2*(1-l/hsv[2]);
        accent=Color.HSVToColor(hsv);
        paper=mix(dark?(mode==3?0xff111014:0xff17161a):0xfffff8f0,accent,dark?.09:.045);
        ink=textOn(dark?0xfff6efe8:mix(Color.BLACK,accent,1/2.4),paper,7);
        shadow=mix(Color.BLACK,accent,1/1.15);
        em=textOn(shadow,paper,4.5);
        soft=mix(paper,accent,dark?.28:.27);
        line=mix(paper,accent,dark?.5:.45);
        wash=mix(paper,accent,.16);
        muted=textOn(mix(paper,ink,.68),paper,4.5);
        onAccent=textOn(Color.WHITE,accent,4.5);
        onSoft=textOn(ink,soft,4.5);
        rule=mix(paper,ink,.32);
    }
}
