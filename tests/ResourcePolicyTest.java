package local.proskurnin.preview;

import java.io.*;
import java.nio.file.*;
import static local.proskurnin.preview.ResourcePolicy.*;

public class ResourcePolicyTest {
    static void check(boolean ok) {
        if (!ok) throw new AssertionError("cache policy");
    }
    static File sample(File dir,String name,long size,long at) throws Exception {
        File file = new File(dir,name);
        try(RandomAccessFile out = new RandomAccessFile(file,"rw")) {out.setLength(size);}
        check(file.setLastModified(at));
        return file;
    }
    public static void main(String[] args) throws Exception {
        check(posterSample(342,513)==1 && posterSample(768,1024)==1);
        check(posterSample(769,1024)==2 && posterSample(342,2049)==4);
        check(posterSample(-1,1)==0 && posterSample(1,0)==0);
        check(posterSample(Integer.MAX_VALUE,1)==4194304);
        check(posterLimit(256*MIB-1)==0 && posterLimit(256*MIB)==4*MIB);
        check(posterLimit(512*MIB-1)==4*MIB && posterLimit(512*MIB)==20*MIB);
        File dir = Files.createTempDirectory("launcher-test").toFile();
        try {
            long now=System.currentTimeMillis();
            File old=sample(dir,"Old.jpg",MIB,now-14*DAY);
            File stale=sample(dir,"poster-10.tmp",23,now);
            File unknown=sample(dir,"keep.tmp",123,now-90*DAY);
            File first=sample(dir,"first.jpg",MIB,now-DAY);
            for(int i=0;i<4;i++)sample(dir,"new-"+i+".jpg",MIB,now);
            Path link=new File(dir,"link.jpg").toPath();
            Files.createSymbolicLink(link,unknown.toPath());
            check(trimPosters(dir,600*MIB,now)==MIB+23 && !old.exists() && !stale.exists());
            check(trimPosters(dir,450*MIB,now)==MIB && !first.exists());
            check(trimPosters(dir,450*MIB,now)==0);
            check(trimPosters(dir,100*MIB,now)==4*MIB);
            check(unknown.exists() && Files.isSymbolicLink(link));
        } finally {
            for(File f:dir.listFiles())Files.delete(f.toPath());
            Files.delete(dir.toPath());
        }
        System.out.println("ResourcePolicy passed");
    }
}
