// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Two small, resolution-independent illustrations for the daily mix and radio. */
final class Horizon extends Drawable {
    private final boolean night;
    private final float radius;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape=new Path(),boundary=new Path();
    private final RectF frame=new RectF();
    private Shader sky,glow,shade;
    Horizon(boolean night,float radius){this.night=night;this.radius=radius;}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    @Override public void setAlpha(int alpha){p.setAlpha(alpha);}
    @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
    @Override protected void onBoundsChange(Rect r){
        frame.set(r);boundary.reset();boundary.addRoundRect(frame,radius,radius,Path.Direction.CW);
        float h=Math.max(1,frame.height()),w=Math.max(1,frame.width());
        sky=new LinearGradient(0,0,0,h,night
                ?new int[]{0xff151941,0xff34467d,0xff58bdcb,0xff244d74}
                :new int[]{0xff73529c,0xffcd729f,0xffffbe89,0xff86518b},null,Shader.TileMode.CLAMP);
        glow=new RadialGradient(.755f*w,.48f*h,.49f*h,
                night?0x9999e7ff:0xccffe096,0x00f4c5cf,Shader.TileMode.CLAMP);
        shade=new LinearGradient(0,0,w*.73f,0,night?0xee161735:0xee382250,0x00181436,Shader.TileMode.CLAMP);
    }
    private void fill(int c){p.setStyle(Paint.Style.FILL);p.setColor(c);p.setShader(null);}
    private void stroke(int c,float width){
        fill(c);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(width);
    }
    private void hill(Canvas c,int col,float w,float h,float[] ridge){
        fill(col);shape.reset();shape.moveTo(0,h);
        for(int i=0;i<ridge.length;i+=2)shape.lineTo(w*ridge[i],h*ridge[i+1]);
        shape.lineTo(w,h);shape.close();c.drawPath(shape,p);
    }
    @Override public void draw(Canvas c){
        float w=frame.width(),h=frame.height();if(w<1||h<1)return;
        int token=c.save();c.clipPath(boundary);c.translate(frame.left,frame.top);
        fill(0xffffffff);p.setShader(sky);c.drawRect(0,0,w,h,p);
        p.setShader(glow);c.drawRect(0,0,w,h,p);
        float x=.755f*w,y=.48f*h,r=Math.min(.215f*h,.111f*w);
        fill(night?0xffddfcff:0xffffe6ad);c.drawCircle(x,y,r,p);
        if(night){
            for(int i=0;i<44;i++){
                fill(i%3==0?0xbef4ffff:0x75dbf6ff);
                c.drawCircle(w*(.05f+(i*53%94)/100f),h*(.035f+(i*43%49)/100f),h*(i%4==0?.0057f:.003f),p);
            }
            fill(0xff344a80);
            c.drawCircle(x-r*.28f,y-r*.27f,r*.91f,p);
            for(int i=0;i<3;i++){
                stroke(0x5afbffff,h*.003f);
                c.drawCircle(x,y,r*(1.32f+.36f*i),p);
            }
        }else{
            stroke(0x69ffeacb,h*.012f);
            for(int i=0;i<6;i++){
                float cx=w*(.47f+((i*37)%56)/100f),cy=h*(.22f+(i*17%35)/100f);
                c.drawLine(cx-w*.036f,cy,cx+w*.034f,cy,p);
            }
            stroke(0xff6b395d,h*.009f);
            for(int i=0;i<3;i++){
                float bx=x+w*(.089f+i*.034f),by=h*(i==1?.195f:i==2?.257f:.306f),size=h*(i==0?.042f:.029f);
                shape.reset();shape.moveTo(bx-size,by-size*.4f);shape.quadTo(bx,by-size*.32f,bx,by);
                shape.quadTo(bx+size*.28f,by-size*.65f,bx+size,by-size*.64f);c.drawPath(shape,p);
            }
        }
        hill(c,night?0xff407591:0xffbe6f8d,w,h,new float[]{0,.5f,.29f,.63f,.46f,.49f,.55f,.58f,.65f,.45f,.73f,.61f,.85f,.51f,.88f,.52f,1,.39f});
        hill(c,night?0xff335587:0xff875280,w,h,new float[]{0,.66f,.41f,.4f,.56f,.65f,.67f,.57f,.76f,.7f,.85f,.63f,.97f,.49f,1,.5f});
        fill(night?0xff73c6cb:0xffe7a0a1);c.drawRect(0,.7f*h,w,h,p);
        stroke(night?0xb2ccfbef:0xe0ffe7bc,h*.009f);
        for(int i=0;i<9;i++){
            float dx=h*(.023f+(i*7%12)*.007f),cy=h*(.716f+i*.026f);
            c.drawLine(x-dx,cy,x+dx,cy,p);
        }
        hill(c,night?0xff172b57:0xff573562,w,h,new float[]{0,.45f,.28f,.48f,.47f,.64f,.6f,.75f,.71f,.81f,.51f,.86f,.78f,.99f,.87f,.84f,1,.68f});
        hill(c,night?0xff101b3c:0xff39264e,w,h,new float[]{0,.69f,.28f,.62f,.52f,.92f,.69f,.99f,.85f,.94f,1,.77f});
        fill(0xffffffff);p.setShader(shade);c.drawRect(0,0,w,h,p);
        c.restoreToCount(token);
    }
}
