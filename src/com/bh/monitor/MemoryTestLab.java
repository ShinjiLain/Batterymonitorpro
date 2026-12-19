package com.bh.monitor;
import org.json.JSONObject;
/** Short bounded app-heap integrity probe; no global RAM stress and no forced GC. */
public final class MemoryTestLab {
 private static volatile long checksumSink;
 private MemoryTestLab(){}
 private static void put(JSONObject o,String k,Object v){try{o.put(k,v);}catch(Exception ignored){}}
 public static String run(){
  JSONObject out=new JSONObject(); Runtime rt=Runtime.getRuntime();
  long free=rt.freeMemory(), total=rt.totalMemory(), max=rt.maxMemory();
  long target=Math.max(512L*1024L,Math.min(8L*1024L*1024L,Math.max(0L,free-6L*1024L*1024L)));
  byte[] buffer=new byte[64*1024]; long checksum=0,processed=0,start=System.nanoTime(); boolean ok=false;
  try{
   while(processed<target){
    int n=(int)Math.min(buffer.length,target-processed);
    for(int i=0;i<n;i++){byte v=(byte)((processed+i)*31L+17L);buffer[i]=v;checksum=(checksum*33L)^(v&255);}
    for(int i=0;i<n;i+=4096)if(buffer[i]!=(byte)((processed+i)*31L+17L))throw new IllegalStateException("Pattern verification failed");
    processed+=n;if(Thread.currentThread().isInterrupted())throw new InterruptedException("Cancelled");
   } ok=true;
  }catch(Throwable e){put(out,"error",e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage()));}
  finally{
   long elapsed=Math.max(1,System.nanoTime()-start);checksumSink=checksum;buffer=null;
   put(out,"requestedBytes",target);put(out,"processedBytes",processed);put(out,"allocatedBytes",64*1024);
   put(out,"completed",ok);put(out,"elapsedMs",elapsed/1000000.0);
   put(out,"throughputMiBps",processed*1000000000.0/elapsed/1048576.0);
   put(out,"checksum",Long.toHexString(checksumSink));put(out,"heapMaxBytes",max);
   put(out,"heapBeforeFreeBytes",free);put(out,"heapBeforeTotalBytes",total);
   put(out,"heapAfterFreeBytes",rt.freeMemory());put(out,"heapAfterTotalBytes",rt.totalMemory());
   put(out,"released",true);put(out,"scope","8 MiB max integrity scan using 64 KiB reusable buffer; app process only; no global RAM/ZRAM/SWAP writes; no forced GC");
  }return out.toString();
 }
}