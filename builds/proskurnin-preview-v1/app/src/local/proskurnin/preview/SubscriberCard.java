package local.proskurnin.preview;

import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import android.text.TextUtils;
import android.text.TextPaint;
import io.nayuki.qrcodegen.QrCode;

/** Non-focusable overlay. Only the channel ID is allowed into the QR payload. */
final class SubscriberCard extends View {
    static final long DURATION=9000;
    static final class Event {
        final String name,channel;
        final boolean demo;
        Event(String name,String channel,boolean demo) {
            this.name=name.trim().isEmpty()?"Зритель YouTube":name;
            this.channel=channel.matches("UC[A-Za-z0-9_-]{22}")?channel:"";
            this.demo=demo;
        }
        String target(){return channel.isEmpty()?"https://www.youtube.com/@ProskurninLife":"https://www.youtube.com/channel/"+channel;}
    }
    private final TextPaint ink=new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final int[] colors={0xffff5568,0xffffcf58,0xff61e8dc,0xffaf92ff,0xff76bdff};
    private Event event;
    private Bitmap qr;
    private long start;

    SubscriberCard(MainActivity home){super(home);setVisibility(GONE);}
    static Bitmap code(Event event) {
        QrCode q=QrCode.encodeText(event.target(),QrCode.Ecc.MEDIUM);
        int size=q.size+8;
        Bitmap image=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        image.eraseColor(Color.WHITE);
        for(int y=0;y<q.size;y++) for(int x=0;x<q.size;x++)
            if(q.getModule(x,y)) image.setPixel(x+4,y+4,Color.BLACK);
        return image;
    }
    void show(Event e,Bitmap image){
        event=e;qr=image;start=SystemClock.uptimeMillis();setVisibility(VISIBLE);invalidate();
    }
    void hide(){setVisibility(GONE);event=null;qr=null;}
    private void line(Canvas c,String text,int size,int color,int y){
        ink.setColor(color);ink.setTextSize(size);
        String label=TextUtils.ellipsize(text,ink,530,TextUtils.TruncateAt.END).toString();
        c.drawText(label,590,y,ink);
    }
    @Override protected void onDraw(Canvas c) {
        if(event==null)return;
        long t=SystemClock.uptimeMillis()-start;
        c.save();
        c.scale(getWidth()/1920f,getHeight()/1080f);
        float phase=Math.max(0,Math.min(1,Math.min(t/320f,(DURATION-t)/300f)));
        c.translate(0,-350*(1-phase)*(1-phase));
        ink.setColor(0xfb101d34);c.drawRoundRect(544,52,1376,308,36,36,ink);
        ink.setColor(0xffff384d);c.drawRoundRect(590,97,646,137,11,11,ink);
        ink.setColor(Color.WHITE);
        Path play=new Path();play.moveTo(611,106);play.lineTo(630,117);play.lineTo(611,128);play.close();c.drawPath(play,ink);
        ink.setTextSize(27);c.drawText(event.demo?"ДЕМО  ·  YouTube":"НОВЫЙ ПОДПИСЧИК",666,127,ink);
        ink.setTypeface(Typeface.DEFAULT_BOLD);
        line(c,event.name,46,Color.WHITE,201);
        ink.setTypeface(Typeface.DEFAULT);
        line(c,event.channel.isEmpty()?"Спасибо!   QR  ·  @ProskurninLife":"Спасибо!   QR  ·  канал подписчика",25,0xff99dcd6,258);
        int side=qr.getWidth()*(214/qr.getWidth());
        int left=1237-side/2,top=180-side/2;
        ink.setFilterBitmap(false);
        c.drawBitmap(qr,null,new Rect(left,top,left+side,top+side),ink);
        c.restore();
        if(t<3400){
            c.save();c.scale(getWidth()/1920f,getHeight()/1080f);
            for(int i=0;i<84;i++){
                float u=(t-(i*79%630))/2450f;
                if(u<0||u>1)continue;
                float x=(i%2==0?540:1380)+(i%2==0?-1:1)*(i*47%510)*u;
                float y=220-(410+i*83%960)*u+2250*u*u;
                c.save();c.translate(x,y);c.rotate(i*51+u*640);
                ink.setColor(colors[i%colors.length]);c.drawRect(-5,-11,5,11,ink);c.restore();
            }
            c.restore();
            postInvalidateOnAnimation();
        }else if(t<DURATION-300) postInvalidateDelayed(DURATION-300-t);
        else if(t<DURATION)postInvalidateOnAnimation();
    }
}
