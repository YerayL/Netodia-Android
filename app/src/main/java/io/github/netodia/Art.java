// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.content.Context;
import android.widget.ImageView;
import android.os.Build;

/** Small scalable symbols drawn using the same primitives on Jelly Bean and later. */
final class Art extends Drawable {
    static int BG=0xff181825, PANEL=0xff242436, SOFT=0xff313244, INK=0xfff1efff,
            SUB=0xffb0b1ca, HINT=0xff9698b4, ACCENT=0xffcba6f7, AQUA=0xff8bd5da, ROSE=0xfff1a9c2;
    static void configure(MainActivity a){
        android.content.SharedPreferences p=a.getSharedPreferences("ui",0);
        int theme=p.getInt("theme",0);
        boolean light=theme==1||theme==3&&(a.getResources().getConfiguration().uiMode&48)==16;
        BG=light?0xfff7f6fc:theme==2?0xff000000:0xff181825;
        PANEL=light?0xffebeaf5:theme==2?0xff111117:0xff242436;
        SOFT=light?0xffdcdbea:theme==2?0xff26262b:0xff313244;
        INK=light?0xff232233:0xfff1efff;
        SUB=light?0xff55546b:0xffb0b1ca;
        HINT=light?0xff64627c:0xff9698b4;
        AQUA=light?0xff066f78:0xff8bd5da;
        ROSE=light?0xffab3059:0xfff1a9c2;
        int[] accents=light?new int[]{0xff69449b,0xff00736a,0xffab3059,0xff2454ae,0xff934609}
                :new int[]{0xffcba6f7,0xff7ce2cc,0xffffabc4,0xff91c5ff,0xffffc484};
        ACCENT=accents[Math.max(0,Math.min(accents.length-1,p.getInt("accent",0)))];
        if(light)a.setTheme(android.os.Build.VERSION.SDK_INT>=21?android.R.style.Theme_Material_Light_NoActionBar:android.R.style.Theme_Holo_Light_NoActionBar);
        a.scale=p.getInt("scale",100)/100f;
        Lang.configure(p);
    }
    static int blend(int base,int color,int percent){
        int r=100-percent;
        return Color.rgb((Color.red(base)*r+Color.red(color)*percent)/100,
                (Color.green(base)*r+Color.green(color)*percent)/100,
                (Color.blue(base)*r+Color.blue(color)*percent)/100);
    }
    private final String key;
    private final int color;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int alpha = 255;
    Art(String key, int color) { this.key=key; this.color=color; }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public void setAlpha(int a) { alpha=a; invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); invalidateSelf(); }
    private void line(Canvas c, float x, float y, float x2, float y2) { c.drawLine(x,y,x2,y2,p); }
    private void stroke(int col,float size) {
        p.setStyle(Paint.Style.STROKE); p.setColor(col); p.setAlpha(alpha); p.setStrokeWidth(size);
        p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
    }
    private void fill(int col) { p.setColor(col); p.setAlpha(alpha); p.setStyle(Paint.Style.FILL); }
    private void path(Canvas c, float... xy) {
        Path a = new Path(); a.moveTo(xy[0], xy[1]);
        for(int i=2;i<xy.length;i+=2) a.lineTo(xy[i],xy[i+1]);
        c.drawPath(a,p);
    }
    @Override public void draw(Canvas c) {
        int save=c.save();
        Rect b=getBounds();
        float side=Math.min(b.width(),b.height());
        c.translate(b.exactCenterX()-side/2,b.exactCenterY()-side/2);
        c.scale(side/24f,side/24f);
        stroke(color,1.9f);
        switch(key) {
            case "home":
                path(c,2.5f,10.5f,12,2.8f,21.5f,10.5f);
                path(c,4.6f,9,4.6f,20.5f,9.5f,20.5f,9.5f,14,14.5f,14,14.5f,20.5f,19.4f,20.5f,19.4f,9);
                break;
            case "radio":
                for(float radius=5.5f;radius<=9.5f;radius+=4) {
                    RectF ring=new RectF(12-radius,10-radius,12+radius,10+radius);
                    c.drawArc(ring,-46,92,false,p);c.drawArc(ring,134,92,false,p);
                }
                path(c,8.7f,21,12,10,15.3f,21);line(c,9.8f,18,14.2f,18);
                fill(color);c.drawCircle(12,10,2.1f,p);break;
            case "user":
                c.drawCircle(12,7.3f,4.2f,p);
                Path shoulders=new Path();shoulders.moveTo(3.8f,20.8f);
                shoulders.cubicTo(4.3f,12.2f,19.7f,12.2f,20.2f,20.8f);
                c.drawPath(shoulders,p);break;
            case "settings":
                path(c,10.3f,2.4f,13.7f,2.4f,14.2f,4.6f,15.7f,5.2f,17.6f,4,20,6.4f,
                        18.8f,8.3f,19.4f,9.8f,21.6f,10.3f,21.6f,13.7f,19.4f,14.2f,
                        18.8f,15.7f,20,17.6f,17.6f,20,15.7f,18.8f,14.2f,19.4f,
                        13.7f,21.6f,10.3f,21.6f,9.8f,19.4f,8.3f,18.8f,6.4f,20,4,17.6f,
                        5.2f,15.7f,4.6f,14.2f,2.4f,13.7f,2.4f,10.3f,4.6f,9.8f,
                        5.2f,8.3f,4,6.4f,6.4f,4,8.3f,5.2f,9.8f,4.6f,10.3f,2.4f);
                c.drawCircle(12,12,3.2f,p);break;
            case "calendar":
                c.drawRoundRect(new RectF(3,5,21,21),2.6f,2.6f,p);
                line(c,7.5f,2.6f,7.5f,7.2f);line(c,16.5f,2.6f,16.5f,7.2f);
                line(c,3,10,21,10);path(c,8.5f,15.3f,11,17.7f,15.8f,13);break;
            case "chart":
                path(c,3,20.5f,3,10,9,10,9,4,15,4,15,13,21,13,21,20.5f,3,20.5f);
                line(c,9,10,9,20.5f);line(c,15,13,15,20.5f);break;
            case "radar":
                c.drawCircle(12,12,9.4f,p);
                c.drawArc(new RectF(6.8f,6.8f,17.2f,17.2f),42,235,false,p);
                line(c,12,12,18.6f,5.4f);
                fill(color);c.drawCircle(12,12,1.6f,p);c.drawCircle(17.2f,12.2f,1.5f,p);break;
            case "link":
                c.rotate(-45,12,12);
                c.drawArc(new RectF(1.2f,8,9.2f,16),90,180,false,p);
                line(c,5.2f,8,10,8);line(c,5.2f,16,10,16);
                c.drawArc(new RectF(14.8f,8,22.8f,16),-90,180,false,p);
                line(c,14,8,18.8f,8);line(c,14,16,18.8f,16);line(c,7.8f,12,16.2f,12);break;
            case "artist":
                c.drawRoundRect(new RectF(8.6f,2.4f,15.4f,13.6f),3.4f,3.4f,p);
                c.drawArc(new RectF(5,3.4f,19,17.4f),0,180,false,p);
                line(c,12,17.4f,12,21.3f);line(c,8.6f,21.3f,15.4f,21.3f);break;
            case "star":
                path(c,12,2.5f,15,8.5f,21.6f,9.5f,16.8f,14.2f,18,20.8f,
                        12,17.6f,6,20.8f,7.2f,14.2f,2.4f,9.5f,9,8.5f,12,2.5f);break;
            case "headphones":
                c.drawArc(new RectF(2.8f,3,21.2f,21.4f),180,180,false,p);
                line(c,2.8f,12.2f,2.8f,16);line(c,21.2f,12.2f,21.2f,16);
                c.drawRoundRect(new RectF(2.8f,12.5f,7.7f,20.5f),2,2,p);
                c.drawRoundRect(new RectF(16.3f,12.5f,21.2f,20.5f),2,2,p);break;
            case "refresh":
                RectF loop=new RectF(3.1f,3.1f,20.9f,20.9f);
                c.drawArc(loop,193,151,false,p);path(c,20.6f,4.6f,20.6f,9.6f,15.6f,9.6f);
                c.drawArc(loop,13,151,false,p);path(c,3.4f,19.4f,3.4f,14.4f,8.4f,14.4f);break;
            case "search": c.drawCircle(10.5f,10.5f,7.2f,p); line(c,16,16,21,21); break;
            case "back": path(c,15,5,8,12,15,19); break;
            case "down": path(c,5,9,12,16,19,9); break;
            case "right": path(c,9,5,16,12,9,19); break;
            case "open": path(c,7,5,19,5,19,17); line(c,5,19,19,5); break;
            case "add": line(c,5,12,19,12); line(c,12,5,12,19); break;
            case "close": line(c,6,6,18,18);line(c,6,18,18,6);break;
            case "more": fill(color); for(int i=5;i<20;i+=7)c.drawCircle(i,12,1.7f,p); break;
            case "info": c.drawCircle(12,12,9,p); line(c,12,11,12,16); c.drawPoint(12,7.5f,p);break;
            case "sort": line(c,3,6,15,6); line(c,3,12,12,12);line(c,3,18,9,18);
                path(c,15,15,18,18,21,15); line(c,18,18,18,8); break;
            case "lib": line(c,4,4,4,20); line(c,9,4,9,20);
                path(c,13,5,17,4,21,19,17,20,13,5); break;
            case "cloud":
                Path cloud=new Path();cloud.moveTo(6.5f,18.5f);
                cloud.cubicTo(0,18.5f,0,9,6,9);
                cloud.cubicTo(7,1,19,3,18.7f,11);
                cloud.cubicTo(24,12,23,18.5f,18,18.5f);cloud.close(); c.drawPath(cloud,p); break;
            case "folder":
                path(c,3,7,3,5,10,5,12,8,21,8,21,19,3,19,3,7);break;
            case "lists":
                line(c,3,5,21,5); line(c,3,11,12,11); line(c,3,17,9,17);
                line(c,18,10,18,17.5f); line(c,18,10,21,11);
                fill(color);c.drawOval(new RectF(11.5f,15,18.9f,21.5f),p);break;
            case "history": c.drawArc(new RectF(3,3,21,21),215,303,false,p);
                path(c,3,3,3,8,8,8); path(c,12,7,12,12,15.5f,14); break;
            case "heart":case "liked":
                Path h=new Path();h.moveTo(12,20);
                h.cubicTo(9,17.6f,2.5f,13.3f,2.5f,8.6f);h.cubicTo(2.5f,3,9,2,12,6.4f);
                h.cubicTo(15,2,21.5f,3,21.5f,8.6f);h.cubicTo(21.5f,13.3f,15,17.6f,12,20);h.close();
                if(key.equals("liked")) fill(color);c.drawPath(h,p); break;
            case "prev": c.rotate(180,12,12); // fall through
            case "next": fill(color);path(c,4,4.5f,15,12,4,19.5f,4,4.5f);
                c.drawRoundRect(new RectF(16.5f,4.5f,20,19.5f),1,1,p); break;
            case "play": fill(color);path(c,6.5f,3.5f,20,12,6.5f,20.5f,6.5f,3.5f);break;
            case "pause": fill(color);c.drawRoundRect(new RectF(5,4.5f,10,19.5f),1,1,p);
                c.drawRoundRect(new RectF(14,4.5f,19,19.5f),1,1,p);break;
            case "mode0": line(c,3,6,19,6);line(c,3,12,13,12);line(c,3,18,19,18);
                path(c,16,9,20,12,16,15);break;
            case "mode1":case "mode2":
                path(c,3,11,3,6,20,6,17,3);path(c,21,13,21,18,4,18,7,21);
                if(key.equals("mode2"))path(c,10,11,12,9,12,15);break;
            case "mode3":path(c,3,6,7,6,17,18,21,18);path(c,3,18,7,18,10,14);
                path(c,14,10,17,6,21,6);path(c,18,3,21,6,18,9);path(c,18,15,21,18,18,21);break;
            case "lyrics":c.drawRoundRect(new RectF(3,3,21,18),3,3,p);
                path(c,7,18,7,21,11,18); line(c,7,8.5f,17,8.5f);line(c,7,13,13,13);break;
            case "wave":stroke(color,2.6f);int i=4;for(int v:new int[]{3,7,5,8,3}) {
                line(c,i,12-v,i,12+v);i+=4;}break;
            default:
                c.drawCircle(12,12,9,p); c.drawCircle(12,12,2.6f,p);break;
        }
        c.restoreToCount(save);
    }

    static class Cover extends ImageView {
        private final Path clip = new Path();
        private final float radius;
        Cover(Context context) { this(context,0); }
        Cover(Context context, float radius) {
            super(context); this.radius=radius;
            setScaleType(ScaleType.CENTER_CROP);
            if (Build.VERSION.SDK_INT < 18) setLayerType(LAYER_TYPE_SOFTWARE,null);
        }
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) {
            super.onSizeChanged(w,h,oldW,oldH);
            clip.reset();clip.addRoundRect(new RectF(0,0,w,h),radius,radius,Path.Direction.CW);
        }
        @Override protected void onDraw(Canvas c) {
            int save=c.save();c.clipPath(clip);super.onDraw(c);c.restoreToCount(save);
        }
    }

    /** Vinyl sleeve on the library header and on tracks without embedded artwork. */
    static final class Sleeve extends Drawable {
        final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        final boolean banner;
        final float r;
        final int seed;
        Sleeve(boolean wide, float radius, int seed) { banner=wide;r=radius;this.seed=seed; }
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        @Override public void setAlpha(int a){pen.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter f){pen.setColorFilter(f);}
        @Override public void draw(Canvas c) {
            RectF box=new RectF(getBounds());
            float w=box.width(), h=box.height();
            if(w<1 || h<1) return;
            int flavor=(seed&0x7fffffff)%4;
            int start=banner?0xff453766:new int[]{0xff665599,0xff397a91,0xffa95580,0xff57639b}[flavor];
            int end=banner?0xff7861a4:new int[]{0xffcdc0ff,0xff9be3e2,0xffffbfca,0xffafbeff}[flavor];
            pen.setStyle(Paint.Style.FILL);
            pen.setShader(new LinearGradient(0,h,w,0,start,end,Shader.TileMode.CLAMP));
            c.drawRoundRect(box,r,r,pen); pen.setShader(null);
            int save=c.save();
            float unit=banner?Math.min(h,w*.41f):Math.min(w,h);
            c.translate(banner?w-unit*.57f:w/2,h/2);c.scale(unit/100,unit/100);
            if(banner){
                pen.setColor(0x227cdef5);
                c.drawCircle(-5,1,47,pen);
                pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(.6f);
                pen.setColor(0x88dcc9ff);c.drawCircle(0,0,46,pen);
                c.drawCircle(0,0,43.5f,pen);pen.setStyle(Paint.Style.FILL);
                for(float[] pos:new float[][]{{-50,-23,4},{39,29,3},{-45,28,2},{30,-35,2}}) {
                    float x=pos[0],y=pos[1],a=pos[2]; Path s=new Path();s.moveTo(x,y-a);
                    s.quadTo(x,y,x+a,y);s.quadTo(x,y,x,y+a);s.quadTo(x,y,x-a,y);s.quadTo(x,y,x,y-a);
                    pen.setColor(0xfff6deff);c.drawPath(s,pen);
                }
            }
            pen.setColor(0x4014172b);c.drawCircle(0,2,39,pen);
            pen.setShader(new SweepGradient(0,0,new int[]{0xff18172c,0xff49465f,0xff17172a,0xff272641,0xff19192f,0xff535175,0xff19182d,0xff18172c},
                    new float[]{0,.12f,.25f,.39f,.5f,.62f,.78f,1}));
            c.drawCircle(0,0,39,pen);pen.setShader(null);
            pen.setColor(0x327c7ca3);pen.setStrokeWidth(.5f);pen.setStyle(Paint.Style.STROKE);
            for(int n=20;n<39;n+=2)c.drawCircle(0,0,n,pen);
            pen.setStyle(Paint.Style.FILL);pen.setColor(banner?AQUA:end);c.drawCircle(0,0,16,pen);
            pen.setColor(0xff29253d);c.drawCircle(0,0,4.5f,pen);
            pen.setColor(0xfff3defe);c.drawCircle(0,0,2.5f,pen);
            if(banner){
                pen.setColor(0xffeedffa);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(2);
                pen.setStrokeJoin(Paint.Join.ROUND);pen.setStrokeCap(Paint.Cap.ROUND);
                Path arm=new Path();arm.moveTo(34,-29);arm.lineTo(34,-6);arm.lineTo(22,10);c.drawPath(arm,pen);
                pen.setStyle(Paint.Style.FILL);c.drawCircle(34,-29,4.5f,pen);
                c.rotate(36,22,10);c.drawRoundRect(new RectF(19.7f,6,24.3f,15),1,1,pen);
            }
            c.restoreToCount(save);
        }
    }
}
