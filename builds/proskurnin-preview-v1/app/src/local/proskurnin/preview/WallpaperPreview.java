package local.proskurnin.preview;

import java.io.*;
import java.net.*;
import java.util.regex.*;

/** Fixed publisher thumbnails. A slow or interrupted connection gets one ranged retry. */
final class WallpaperPreview {
    private static final int MAX=1024*1024, CHUNK=8192;
    private static final Pattern RANGE=Pattern.compile("bytes ([0-9]+)-([0-9]+)/([0-9]+)");
    static byte[] fetch(WallpaperSeries pack)throws IOException{
        String id=pack==WallpaperSeries.BIG_SUR?"big-sur-1":pack.id;
        URL url=new URL("https://create24-public.nyc3.cdn.digitaloceanspaces.com/ddw-previews/"+id+"/card.jpg");
        try{return read(url,false);}
        catch(IOException interrupted){
            if(Thread.currentThread().isInterrupted())throw interrupted;
            return read(url,true);
        }
    }
    static byte[] read(URL url,boolean ranged)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        int total=-1;
        String tag=null;
        do {
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            HttpURLConnection c=(HttpURLConnection)url.openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(ranged?15000:6000);
            int start=out.size();
            if(ranged)c.setRequestProperty("Connection","close");
            if(ranged)c.setRequestProperty("Range","bytes="+start+"-"+(start+CHUNK-1));
            c.setRequestProperty("Accept-Encoding","identity");
            if(tag!=null)c.setRequestProperty("If-Range",tag);
            try{
                int status=c.getResponseCode(),end;
                if(status==200 && start==0){
                    total=c.getContentLength();end=total;
                }else if(status==206 && ranged){
                    Matcher m=RANGE.matcher(String.valueOf(c.getHeaderField("Content-Range")));
                    if(!m.matches()||Integer.parseInt(m.group(1))!=start)throw new IOException();
                    int size=Integer.parseInt(m.group(3));
                    if(start==0){total=size;tag=c.getHeaderField("ETag");}
                    if(size!=total||size<=0||tag!=null&&!tag.equals(c.getHeaderField("ETag")))throw new IOException();
                    end=Math.min(size,start+CHUNK);
                    if(Integer.parseInt(m.group(2))!=end-1)throw new IOException();
                }else throw new IOException();
                if(total>MAX)throw new IOException();
                try(InputStream in=c.getInputStream()){
                    byte[] buffer=new byte[8192];
                    for(int n;(n=in.read(buffer))!=-1;){
                        if(Thread.currentThread().isInterrupted()||out.size()+n>MAX)throw new IOException();
                        out.write(buffer,0,n);
                    }
                }
                if(end>=0&&out.size()!=end||out.size()==start)throw new IOException();
            }finally{c.disconnect();}
        }while(out.size()<total);
        byte[] bytes=out.toByteArray();
        if(bytes.length<4||bytes[0]!=(byte)255||bytes[1]!=(byte)216||bytes[bytes.length-2]!=(byte)255||
                bytes[bytes.length-1]!=(byte)217)throw new IOException();
        return bytes;
    }
}
