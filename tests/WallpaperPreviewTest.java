package local.proskurnin.preview;
import java.io.*;
import java.net.*;
import java.util.*;

public class WallpaperPreviewTest {
    private static final byte[] image=new byte[17777];
    static URL source(boolean wrong,boolean truncated)throws Exception{
        return new URL(null,"https://example.invalid/card.jpg",new URLStreamHandler(){
            protected URLConnection openConnection(URL url){
                return new HttpURLConnection(url){
                    int first,last;
                    public void connect(){}
                    public void disconnect(){}
                    public boolean usingProxy(){return false;}
                    public int getResponseCode(){
                        String range=getRequestProperty("Range");
                        if(range==null){last=image.length-1;return 200;}
                        String[] parts=range.substring(6).split("-");
                        first=Integer.parseInt(parts[0]);last=Math.min(image.length-1,Integer.parseInt(parts[1]));
                        return 206;
                    }
                    public String getHeaderField(String field){
                        if(field.equals("ETag"))return "v1";
                        return "bytes "+(wrong?first+1:first)+"-"+last+"/"+image.length;
                    }
                    public int getContentLength(){return image.length;}
                    public InputStream getInputStream(){return new ByteArrayInputStream(image,first,last-first+(truncated?0:1));}
                };
            }
        });
    }
    public static void main(String[] args)throws Exception{
        new Random(91).nextBytes(image);
        image[0]=image[image.length-2]=(byte)255;image[1]=(byte)216;image[image.length-1]=(byte)217;
        for(boolean ranged:new boolean[]{false,true}){
            if(!Arrays.equals(image,WallpaperPreview.read(source(false,false),ranged)))throw new AssertionError();
            try{WallpaperPreview.read(source(false,true),ranged);throw new AssertionError();}catch(IOException expected){}
        }
        try{WallpaperPreview.read(source(true,false),true);throw new AssertionError();}catch(IOException expected){}
        System.out.println("WallpaperPreview passed");
    }
}
