package dev.kiril.files;

import android.app.*;
import android.graphics.*;
import android.media.ExifInterface;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;

/** Fullscreen local viewer with file actions, independent of an external gallery's VIEW screen. */
final class PhotoViewer {
    final MainActivity activity;
    final ArrayList<File> files;
    final Dialog dialog;
    final ZoomPhoto photo;
    final TextView title, count;
    final ExecutorService decoder=Executors.newSingleThreadExecutor();
    int position, request;
    boolean closed;

    PhotoViewer(MainActivity activity,ArrayList<File> files,int position){
        this.activity=activity;this.files=files;this.position=position;
        dialog=new Dialog(activity,android.R.style.Theme_Material_NoActionBar);
        LinearLayout layout=new LinearLayout(activity);layout.setOrientation(LinearLayout.VERTICAL);layout.setBackgroundColor(activity.bg);
        LinearLayout header=activity.row();TextView back=activity.text("‹ Назад",17,activity.green);back.setPadding(activity.dp(16),activity.dp(16),activity.dp(16),activity.dp(16));back.setOnClickListener(v->dialog.dismiss());header.addView(back);
        title=activity.text("",15,activity.ink);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));layout.addView(header);
        count=activity.text("",12,activity.muted);count.setGravity(Gravity.CENTER);layout.addView(count);
        photo=new ZoomPhoto(activity,()->step(1),()->step(-1));layout.addView(photo,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout navigation=activity.row();activity.addButton(navigation,"Предыдущее",()->step(-1));activity.addButton(navigation,"Повернуть",()->photo.rotate());activity.addButton(navigation,"Следующее",()->step(1));
        HorizontalScrollView navigationScroll=new HorizontalScrollView(activity);navigationScroll.setHorizontalScrollBarEnabled(false);navigationScroll.addView(navigation);layout.addView(navigationScroll);
        LinearLayout actions=activity.row();
        activity.addButton(actions,"Переместить",()->fileAction(0));activity.addButton(actions,"Копировать",()->fileAction(1));
        activity.addButton(actions,"ZIP",()->fileAction(2));activity.addButton(actions,"В корзину",()->fileAction(3));
        activity.addButton(actions,"Отправить",()->activity.share(List.of(current())));
        activity.addButton(actions,"Информация",()->activity.info(current()));
        activity.addButton(actions,"Открыть с помощью…",()->activity.open(current(),true));
        activity.addButton(actions,"Открыть галерею целиком",()->ViewerLauncher.launchGallery(activity,activity.prefs));
        HorizontalScrollView actionScroll=new HorizontalScrollView(activity);actionScroll.setHorizontalScrollBarEnabled(false);actionScroll.addView(actions);layout.addView(actionScroll);
        TextView help=activity.text("Свайп — листать · Два пальца / двойное касание — масштаб",11,activity.muted);help.setGravity(Gravity.CENTER);help.setPadding(0,activity.dp(8),0,activity.dp(12));layout.addView(help);
        dialog.setContentView(layout);dialog.setOnDismissListener(d->{closed=true;request++;decoder.shutdownNow();photo.release();});
        dialog.show();dialog.getWindow().setLayout(-1,-1);dialog.getWindow().setStatusBarColor(activity.bg);dialog.getWindow().setNavigationBarColor(activity.bg);
        load();
    }
    File current(){return files.get(position);}
    void step(int delta){int next=position+delta;if(next<0||next>=files.size())return;position=next;load();}
    void fileAction(int action){
        File file=current();dialog.dismiss();activity.selected.clear();activity.selected.add(file);activity.updateActions();activity.adapter.notifyDataSetChanged();
        switch(action){case 0->activity.destination(true);case 1->activity.destination(false);case 2->activity.archive(List.of(file));case 3->activity.deleteSelected();}
    }
    void load(){
        File file=current();int id=++request;title.setText(MainActivity.shortName(file.getName()));count.setText((position+1)+" / "+files.size()+" · Загрузка…");photo.setBitmap(null);
        decoder.execute(()->{
            Bitmap bitmap=null;
            try{
                BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),options);
                if(options.outWidth<=0||options.outHeight<=0)throw new IllegalArgumentException("Формат не поддерживается");
                options.inSampleSize=1;while(options.outWidth/options.inSampleSize>2560||options.outHeight/options.inSampleSize>2560)options.inSampleSize*=2;
                options.inJustDecodeBounds=false;bitmap=BitmapFactory.decodeFile(file.getPath(),options);
                if(bitmap!=null){
                    int orientation=ExifInterface.ORIENTATION_NORMAL;try{orientation=new ExifInterface(file.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL);}catch(Exception ignored){}
                    Matrix transform=new Matrix();switch(orientation){
                        case ExifInterface.ORIENTATION_ROTATE_90->transform.postRotate(90);
                        case ExifInterface.ORIENTATION_ROTATE_180->transform.postRotate(180);
                        case ExifInterface.ORIENTATION_ROTATE_270->transform.postRotate(270);
                        case ExifInterface.ORIENTATION_FLIP_HORIZONTAL->transform.postScale(-1,1);
                        case ExifInterface.ORIENTATION_FLIP_VERTICAL->transform.postScale(1,-1);
                        case ExifInterface.ORIENTATION_TRANSPOSE->{transform.postRotate(90);transform.postScale(-1,1);}
                        case ExifInterface.ORIENTATION_TRANSVERSE->{transform.postRotate(270);transform.postScale(-1,1);}
                    }
                    if(!transform.isIdentity()){Bitmap oriented=Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),transform,true);if(oriented!=bitmap)bitmap.recycle();bitmap=oriented;}
                }
            }catch(Exception|OutOfMemoryError ignored){if(bitmap!=null)bitmap.recycle();bitmap=null;}
            Bitmap result=bitmap;activity.runOnUiThread(()->{
                if(closed||id!=request){if(result!=null)result.recycle();return;}
                photo.setBitmap(result);count.setText((position+1)+" / "+files.size()+(result==null?" · Не удалось прочитать фото. Откройте внешним приложением.":""));
            });
        });
    }

    static final class ZoomPhoto extends android.view.View {
        Bitmap bitmap;float zoom=1,panX,panY,angle,lastX,lastY;boolean moved,pinched;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final ScaleGestureDetector scale;final GestureDetector gestures;
        ZoomPhoto(MainActivity activity,Runnable next,Runnable previous){
            super(activity);setContentDescription("Фото: масштабирование двумя пальцами и листание свайпом");
            scale=new ScaleGestureDetector(activity,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                @Override public boolean onScale(ScaleGestureDetector detector){zoom=Math.max(1,Math.min(6,zoom*detector.getScaleFactor()));pinched=true;invalidate();return true;}
            });
            gestures=new GestureDetector(activity,new GestureDetector.SimpleOnGestureListener(){
                @Override public boolean onDown(android.view.MotionEvent e){return true;}
                @Override public boolean onDoubleTap(android.view.MotionEvent e){zoom=zoom>1?1:2.5f;panX=panY=0;invalidate();return true;}
                @Override public boolean onFling(android.view.MotionEvent start,android.view.MotionEvent end,float vx,float vy){if(start==null||end==null||zoom>1.05f||pinched)return false;float dx=end.getX()-start.getX(),dy=end.getY()-start.getY();if(Math.abs(dx)>activity.dp(60)&&Math.abs(dx)>Math.abs(dy)*1.5f){if(dx<0)next.run();else previous.run();return true;}return false;}
            });
        }
        void setBitmap(Bitmap value){if(bitmap!=null&&bitmap!=value)bitmap.recycle();bitmap=value;zoom=1;panX=panY=angle=0;invalidate();}
        void release(){setBitmap(null);}
        void rotate(){angle=(angle+90)%360;zoom=1;panX=panY=0;invalidate();}
        @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);if(bitmap==null||bitmap.isRecycled())return;float w=angle%180==0?bitmap.getWidth():bitmap.getHeight(),h=angle%180==0?bitmap.getHeight():bitmap.getWidth();float fit=Math.min(getWidth()/w,getHeight()/h);float maxX=Math.max(0,(w*fit*zoom-getWidth())/2),maxY=Math.max(0,(h*fit*zoom-getHeight())/2);panX=Math.max(-maxX,Math.min(maxX,panX));panY=Math.max(-maxY,Math.min(maxY,panY));int save=canvas.save();canvas.translate(getWidth()/2f+panX,getHeight()/2f+panY);canvas.scale(fit*zoom,fit*zoom);canvas.rotate(angle);canvas.drawBitmap(bitmap,-bitmap.getWidth()/2f,-bitmap.getHeight()/2f,paint);canvas.restoreToCount(save);}
        @Override public boolean onTouchEvent(android.view.MotionEvent event){if(event.getActionMasked()==MotionEvent.ACTION_DOWN){lastX=event.getX();lastY=event.getY();pinched=false;moved=false;}scale.onTouchEvent(event);gestures.onTouchEvent(event);if(event.getActionMasked()==MotionEvent.ACTION_MOVE&&!scale.isInProgress()&&event.getPointerCount()==1&&zoom>1){panX+=event.getX()-lastX;panY+=event.getY()-lastY;moved=true;invalidate();}lastX=event.getX();lastY=event.getY();if(event.getActionMasked()==MotionEvent.ACTION_UP&&!moved)performClick();return true;}
        @Override public boolean performClick(){super.performClick();return true;}
    }
}
