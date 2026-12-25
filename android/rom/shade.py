"""Drawables Android nativos. Mantener los ids de ProgressBar y el ripple."""
NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'

def shape(color,radius,stroke=None,height=None):
    line = f'<stroke android:width="1dp" android:color="#{stroke}"/>' if stroke else ''
    size = f'<size android:height="{height}dp"/>' if height else ''
    return (f'<shape android:shape="rectangle">{size}<solid android:color="#{color}"/>'
            f'<corners android:radius="{radius}dp"/>{line}</shape>')

def item(body,left,top,right,bottom):
    return f'<item android:left="{left}dp" android:top="{top}dp" android:right="{right}dp" android:bottom="{bottom}dp">{body}</item>'

def write_drawables(res,palette):
    for mode,(paper,ink,muted,accent,soft,line) in palette.items():
        folder=res/("drawable-night" if mode=="dark" else "drawable")
        folder.mkdir(parents=True,exist_ok=True)
        frame=(f'<inset {NS}><layer-list>'
               +item(shape("3da3bc",18),2,3,0,0)
               +item(shape(paper,18,"3da3bc"),0,0,2,3)
               +item(shape("00000000",14,"55"+ink),4,4,6,7)
               +'</layer-list></inset>')
        (folder/"qs_background_primary.xml").write_text(frame)
        (folder/"brightness_progress_drawable.xml").write_text(
            f'<layer-list {NS}><item android:id="@android:id/background" android:gravity="center_vertical|fill_horizontal">'+
            shape(line,2,height=4)+'</item><item android:id="@android:id/progress" android:gravity="center_vertical|fill_horizontal">'+
            '<scale android:scaleWidth="100%">'+shape("46bbd8",2,height=4)+'</scale></item></layer-list>')
        (folder/"notification_material_bg.xml").write_text(
            f'<ripple {NS} android:color="#3346bbd8"><item>'+shape(paper,12,line)+'</item></ripple>')
        (folder/"qs_footer_drag_handle.xml").write_text(shape(accent,3).replace('<shape ',f'<shape {NS} '))
