package com.bh.monitor;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import java.util.Locale;
import org.json.JSONObject;

/** Bounded sequential storage test, confined to app cache. */
public final class StorageBenchmark {
    private static final int BLOCK = 64 * 1024;
    private StorageBenchmark() {}
    private static void put(JSONObject o,String k,Object v){try{o.put(k,v);}catch(Exception ignored){}}
    public static String run(Context context, int mib) {
        JSONObject out=new JSONObject();
        int sizeMiB=Math.max(4,Math.min(64,mib));
        int total=sizeMiB*1024*1024;
        File file=new File(context.getCacheDir(),"bmp_storage_benchmark.tmp");
        byte[] block=new byte[BLOCK];
        for(int i=0;i<block.length;i++) block[i]=(byte)(i*31+7);
        try {
            long start=System.nanoTime();
            try(FileOutputStream fos=new FileOutputStream(file,false)){
                int left=total;
                while(left>0){int n=Math.min(left,block.length);fos.write(block,0,n);left-=n;}
                fos.getFD().sync();
            }
            long writeNs=Math.max(1,System.nanoTime()-start);
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            start=System.nanoTime();
            try(FileInputStream in=new FileInputStream(file)){
                int n;while((n=in.read(block))!=-1)digest.update(block,0,n);
            }
            long readNs=Math.max(1,System.nanoTime()-start);
            put(out,"sizeBytes",total);
            put(out,"writeMiBps",total*1000000000.0/writeNs/1048576.0);
            put(out,"readMiBps",total*1000000000.0/readNs/1048576.0);
            put(out,"sha256",hex(digest.digest()));
            put(out,"writeMs",writeNs/1000000.0);
            put(out,"readMs",readNs/1000000.0);
            put(out,"ok",file.length()==total);
            put(out,"scope","App-private cache only; sequential write+fsync+read; Android cache/filesystem layers apply");
        } catch(Exception e){put(out,"error",e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage()));}
        finally {boolean deleted=!file.exists()||file.delete();put(out,"cleanup",deleted);}
        return out.toString();
    }
    private static String hex(byte[] data){StringBuilder b=new StringBuilder();for(byte v:data)b.append(String.format(Locale.US,"%02x",v&255));return b.toString();}
}
