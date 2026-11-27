package dev.kiril.files;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Resolution-independent icons, without font glyphs or emoji. */
final class FileIcon extends Drawable {
    final String kind;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    FileIcon(String kind){this.kind=kind;}
    void line(Canvas c,float... points){paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.7f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);Path p=new Path();p.moveTo(points[0],points[1]);for(int i=2;i<points.length;i+=2)p.lineTo(points[i],points[i+1]);c.drawPath(p,paint);}
    void fill(Canvas c,int color,float...points){paint.setColor(color);paint.setStyle(Paint.Style.FILL);Path p=new Path();p.moveTo(points[0],points[1]);for(int i=2;i<points.length;i+=2)p.lineTo(points[i],points[i+1]);p.close();c.drawPath(p,paint);}
    @Override public void draw(Canvas original){
        Canvas c=original;int save=c.save();Rect b=getBounds();float scale=Math.min(b.width(),b.height())/24f;c.translate(b.left+(b.width()-24*scale)/2,b.top+(b.height()-24*scale)/2);c.scale(scale,scale);
        paint.setColor(0xff9ddcbd);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.7f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
        switch(kind){
            case "folder" -> {fill(c,0xffbe934e,2,5,9,5,11,8,22,8,22,20,2,20);fill(c,0xffedc578,2,10,22,10,22,20,2,20);}
            case "camera" -> {c.drawRoundRect(2,6,22,21,3,3,paint);line(c,7,6,9,3,15,3,17,6);c.drawCircle(12,13.5f,4,paint);}
            case "image" -> {c.drawRoundRect(2,3,22,21,2,2,paint);c.drawCircle(7,8,1.5f,paint);line(c,3,19,9,12,13,16,17,11,22,17);}
            case "video" -> {c.drawRoundRect(2,4,22,20,2,2,paint);fill(c,0xff9ddcbd,10,8,17,12,10,16);}
            case "download" -> {line(c,12,3,12,15);line(c,7,10,12,15,17,10);line(c,3,16,3,21,21,21,21,16);}
            case "play" -> {fill(c,0xffedf3ef,8,5,20,12,8,19);}
            case "music" -> {line(c,9,17,9,6,19,4,19,15);line(c,9,9,19,7);paint.setStyle(Paint.Style.FILL);c.drawOval(3,15,10,20,paint);c.drawOval(13,13,20,18,paint);}
            case "zip" -> {line(c,5,2,16,2,21,7,21,22,5,22,5,2);for(int i=5;i<19;i+=3)c.drawRect(11,i,14,i+1.5f,paint);}
            default -> {line(c,5,2,15,2,21,8,21,22,5,22,5,2);line(c,15,2,15,8,21,8);line(c,8,13,17,13);line(c,8,17,17,17);}
        }
        c.restoreToCount(save);
    }
    @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
