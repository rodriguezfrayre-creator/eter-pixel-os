"""Construye los recursos de sailfish API 29 sin sustituir APK de la ROM."""
import os
from pathlib import Path
import shutil
import subprocess as sp
import tempfile
import zipfile
import sys
import math
from shade import write_drawables

source = Path(__file__).resolve().parent
module = Path(sys.argv[1]).resolve() / "eter-paper"
system = module / "system"
product = system / "product"
sdk = Path(os.environ["ANDROID_HOME"])
tools = sdk / "build-tools/34.0.0"
for d in (product/"fonts", system/"fonts", product/"overlay", product/"media"):
    d.mkdir(parents=True, exist_ok=True)
shutil.copy(source/"module.prop", module)
shutil.copytree(source.parents[1]/"licenses", module/"licenses", dirs_exist_ok=True)
fonts = Path("/usr/share/fonts")
for key, name in {"Thin":"ExtraLight","Light":"Light","Regular":"Regular","Medium":"Medium","Bold":"SemiBold","Black":"bold"}.items():
    shutil.copy(fonts/f"ttf-readex-pro/ReadexPro-{name}.ttf", system/f"fonts/Roboto-{key}.ttf")
for name in ("Regular","Medium","Bold"):
    shutil.copy(fonts/f"OTF/SpaceGrotesk-{name}.otf", product/f"fonts/GoogleSans-{name}.ttf")
shutil.copy(fonts/"TTF/JetBrainsMonoNerdFontMono-Regular.ttf", system/"fonts/DroidSansMono.ttf")

targets = {"framework":"android", "systemui":"com.android.systemui", "settings":"com.android.settings"}
palette = dict(light=("f7f5ef","1d4e5a","58767b","2d7a8c","c7e6e9","a7dbe4"),
               dark=("1b252b","f6efe8","b0aeac","46bbd8","274f5b","317081"))
for key,target in targets.items():
    with tempfile.TemporaryDirectory() as tmp:
        d=Path(tmp)
        (d/"AndroidManifest.xml").write_text(f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="os.eter.paper.{key}" android:versionCode="1">
 <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="29"/>
 <overlay android:targetPackage="{target}" android:isStatic="false" android:priority="90"/>
 <application android:label=".eter · {key}" android:hasCode="false"/>
</manifest>''')
        base, dims = {}, {}
        for mode,(paper,ink,muted,accent,soft,line) in palette.items():
            for token,value in dict(background=paper,background_floating=paper,primary_text_default=ink,
                secondary_text_default=muted,accent=accent,button=soft,foreground=ink).items():
                base[token+"_material_"+mode]=value
            if key=="framework":
                base["accent_device_default_"+mode]=accent
                dims.update(dialog_corner_radius=22,chooser_corner_radius=22,tooltip_corner_radius=12)
            else:
                base["cardview_"+mode+"_background"]=paper
                dims["abc_dialog_corner_radius_material"]=22
        if key=="settings":
            dims.update(search_bar_corner_radius=24,contextual_card_corner_radius=12,suggestion_card_corner_radius=12)
            for item in "about accessibility accounts app_and_notification battery connected_device display generic_icon location network privacy security sound storage support system".split():
                base["homepage_"+item+"_background"]="2d7a8c"
        for mode,(paper,ink,muted,accent,soft,line) in palette.items():
            colors=base.copy() if mode=="light" else {}
            if key=="systemui":
                colors.update(notification_material_background_color=paper,notification_material_background_dark_color="1b252b",
                    notification_divider_color=line,notification_shade_background_color=soft,qs_customize_background=paper,qs_tile_divider=line,qs_detail_progress_track=soft,qs_subhead=muted)
            if key=="settings":
                colors.update(contextual_card_background=paper,icon_accent=accent,dialog_background=paper)
            values=d/"res"/("values-night" if mode=="dark" else "values")
            values.mkdir(parents=True)
            xml="".join(f'<color name="{k}">#{v}</color>\n' for k,v in colors.items())
            if mode=="light":
                xml+="".join(f'<dimen name="{k}">{v}dp</dimen>\n' for k,v in dims.items())
            (values/"paper.xml").write_text("<resources>"+xml+"</resources>")
        dest=product/"overlay"/f"Eter{key.capitalize()}.apk"
        if key=="systemui": write_drawables(d/"res",palette)
        sp.run([tools/"aapt2","compile","--dir","res","-o","res.zip"],cwd=d,check=True)
        sp.run([tools/"aapt2","link","-I",sdk/"platforms/android-34/android.jar","--manifest","AndroidManifest.xml","-o","app.apk","res.zip"],cwd=d,check=True)
        sp.run([tools/"apksigner","sign","--v4-signing-enabled","false","--ks",os.environ['ETER_KEY'],"--ks-pass","env:ETER_PASS","--out",dest,"app.apk"],cwd=d,check=True)
        sp.run([tools/"apksigner","verify",dest],check=True)

# Lienzo pequeño y centrado, sin sonido. La animación acaba al finalizar el arranque.
animation=product/"media/bootanimation.zip"
with zipfile.ZipFile(animation,"w",compression=zipfile.ZIP_STORED) as z:
    z.writestr("desc.txt","540 240 18\np 0 0 part0 #1b252b\n")
    for n in range(36):
        f=(1-math.cos(2*math.pi*n/36))/2
        drawing=f"""translate 140,113 rotate {90*f} scale {0.85+0.15*f},{0.85+0.15*f}
            fill '#46bbd8' path 'M0,-45 Q6,-7 45,0 Q6,7 0,45 Q-6,7 -45,0 Q-6,-7 0,-45Z'"""
        frame=sp.check_output(["magick","-size","540x240","xc:#1b252b","-draw",drawing,
            "-font",str(fonts/"OTF/SpaceGrotesk-Bold.otf"),"-pointsize","98","-fill","#f6efe8",
            "-annotate","+196+146",".eter","-fill","#317081","-draw","roundrectangle 106,194 434,199 2,2",
            "-fill","#46bbd8","-draw",f"roundrectangle {106+262*f},194 {172+262*f},199 2,2","-strip","PNG24:-"])
        z.writestr(f"part0/{n:03d}.png",frame)
shutil.copy(animation,product/"media/bootanimation-dark.zip")
