package local.proskurnin.preview;

import android.app.AlertDialog;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;

import java.util.Locale;
import java.util.concurrent.*;
import static local.proskurnin.preview.LauncherDialogs.dp;

/** Thumbnails live only while this catalog is open. Installed packs need no network. */
final class WallpaperCatalog {
    private final BackgroundSettings settings;
    private final android.app.Activity owner;
    private final ExecutorService images=Executors.newFixedThreadPool(2);
    private final WallpaperSeries[] series=WallpaperSeries.values();
    private AlertDialog dialog;
    private volatile boolean closed;
    private final ImageView[] previews=new ImageView[series.length];
    private final TextView[] info=new TextView[series.length];

    WallpaperCatalog(BackgroundSettings settings){this.settings=settings;owner=settings.owner;}
    static String size(long bytes){return String.format(Locale.getDefault(),"%.1f МиБ",bytes/(double)WallpaperFiles.MIB);}
    private int px(int n){return dp(owner,n);}
    private TextView label(String text,int size,int color){
        TextView t=new TextView(owner);t.setText(text);t.setTextSize(size);t.setTextColor(color);return t;
    }
    private LinearLayout row(LinearLayout parent){
        LinearLayout r=new LinearLayout(owner);r.setGravity(Gravity.CENTER_VERTICAL);
        r.setFocusable(true);r.setBackground(LauncherDialogs.focus(owner));r.setPadding(px(10),px(6),px(10),px(6));
        parent.addView(r,new LinearLayout.LayoutParams(-1,-2));return r;
    }
    void show(){
        ScrollView scroll=new ScrollView(owner);
        LinearLayout body=new LinearLayout(owner);body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(px(16),0,px(16),0);scroll.addView(body);
        LinearLayout memory=row(body);
        TextView usage=label("Лимит фотосерий · "+settings.limit()+" МиБ",15,0xffa8dbff);
        memory.addView(usage);memory.setEnabled(false);
        for(int i=0;i<series.length;i++){
            WallpaperSeries pack=series[i];
            LinearLayout line=row(body);
            ImageView image=previews[i]=new ImageView(owner);
            image.setBackgroundColor(0xff273849);image.setScaleType(ImageView.ScaleType.CENTER);
            image.setImageResource(android.R.drawable.ic_menu_gallery);
            line.addView(image,new LinearLayout.LayoutParams(px(112),px(63)));
            LinearLayout copy=new LinearLayout(owner);copy.setOrientation(LinearLayout.VERTICAL);
            copy.setPadding(px(14),0,0,0);line.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
            copy.addView(label(pack.title,18,Color.WHITE));
            info[i]=label("Проверка…",14,0xffb8cde2);copy.addView(info[i]);
            line.setOnClickListener(v->{close();settings.seriesDetails(pack);});
        }
        dialog=new LauncherDialogs.Builder(owner).setTitle("Каталог фотосерий").setView(scroll)
            .setNegativeButton("Назад",(d,n)->settings.choosePack()).setOnCancelListener(d->settings.choosePack()).create();
        dialog.setOnDismissListener(d->stop());dialog.show();
        body.getChildAt(1).requestFocus();
        images.execute(()->{
            File root=LocalBackground.root(owner);
            long used=WallpaperFiles.total(root);
            String free=root==null?"Нет доступа к хранилищу":"Свободно на ТВ · "+size(root.getParentFile().getUsableSpace());
            owner.runOnUiThread(()->{
                if(closed)return;
                usage.setText("Фотосерии · "+size(used)+" из "+settings.limit()+" МиБ   ›\n"+free);
                memory.setEnabled(true);
                memory.setOnClickListener(v->{close();limits(used);});
            });
            for(int i=0;i<series.length&&!closed;i++){
                int index=i;
                WallpaperSeries pack=series[i];
                File dir=root==null?null:WallpaperFiles.directory(root,pack);
                boolean ready=WallpaperFiles.complete(dir);
                long bytes=WallpaperFiles.used(root,pack);
                String value=bytes==0?"Загрузить · архив "+size(pack.bytes):
                    (ready?(settings.selected(pack)?"✓ Выбрана":"На ТВ"):"Неполная копия")+" · "+size(bytes);
                owner.runOnUiThread(()->{if(!closed)info[index].setText(value);});
                if(!closed)try{images.execute(()->load(index,ready?dir:null));}catch(RejectedExecutionException ignored){return;}
            }
        });
    }
    private void limits(long used){
        int[] choices={20,40,80,120,200};
        String[] titles=new String[choices.length];
        for(int i=0;i<choices.length;i++)titles[i]=(settings.limit()==choices[i]?"✓ ":"")+choices[i]+" МиБ";
        new LauncherDialogs.Builder(owner).setTitle("Лимит серий · занято "+size(used)).setItems(titles,(d,i)->{
            if(WallpaperFiles.fits(used,0,choices[i]))settings.prefs.edit().putInt("series_limit_mib",choices[i]).apply();
            else Toast.makeText(owner,"Сначала удалите ненужные серии",Toast.LENGTH_LONG).show();
            settings.chooseSeries();
        }).setNegativeButton("Назад",(d,n)->settings.chooseSeries()).setOnCancelListener(d->settings.chooseSeries()).show();
    }
    private void load(int index,File dir){
        if(closed)return;
        try{
            BitmapFactory.Options o=new BitmapFactory.Options();
            Bitmap bitmap;
            if(dir!=null){
                o.inSampleSize=8;
                bitmap=BitmapFactory.decodeFile(new File(dir,"12.jpg").getPath(),o);
            }else{
                NetBringup.awaitIo();
                byte[] bytes=WallpaperPreview.fetch(series[index]);
                o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
                if(o.outWidth<=0||o.outHeight<=0||o.outWidth>4096||o.outHeight>4096)throw new IOException();
                o.inJustDecodeBounds=false;o.inSampleSize=1;
                while(o.outWidth/o.inSampleSize>480||o.outHeight/o.inSampleSize>300)o.inSampleSize*=2;
                bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
            }
            if(bitmap==null)throw new IOException();
            owner.runOnUiThread(()->{
                if(closed)return;
                previews[index].setScaleType(ImageView.ScaleType.CENTER_CROP);
                previews[index].setImageBitmap(bitmap);
            });
        }catch(IOException|RuntimeException ignored){
            owner.runOnUiThread(()->{if(!closed)info[index].append("\nБез миниатюры");});
        }
    }
    private void stop(){closed=true;images.shutdownNow();}
    void close(){stop();if(dialog!=null)dialog.dismiss();}
}
