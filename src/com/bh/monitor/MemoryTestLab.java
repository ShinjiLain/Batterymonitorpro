package com.bh.monitor;

import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/**
 * Bounded app-heap allocation/integrity test. This does not stress global RAM,
 * alter zRAM/swap, or require root. All allocated blocks are released on return.
 */
public final class MemoryTestLab {
    private static volatile long checksumSink;
    private MemoryTestLab() {}

    private static void put(JSONObject out, String key, Object value) {\n        try { out.put(key, value); } catch (Exception ignored) {}\n    }\n\n    public static String run() {
        JSONObject out = new JSONObject();
        Runtime rt = Runtime.getRuntime();
        long beforeFree = rt.freeMemory();
        long beforeTotal = rt.totalMemory();
        long maxHeap = rt.maxMemory();
        long target = Math.min(48L * 1024L * 1024L, Math.max(4L * 1024L * 1024L, maxHeap / 12L));
        target = Math.min(target, Math.max(1L * 1024L * 1024L, maxHeap - beforeTotal + beforeFree - 8L * 1024L * 1024L));
        target = Math.max(1L * 1024L * 1024L, target);
        List<byte[]> blocks = new ArrayList<byte[]>();
        long checksum = 0L;
        long start = System.nanoTime();
        boolean completed = false;
        try {
            long allocated = 0L;
            while (allocated < target) {
                int size = (int)Math.min(1024L * 1024L, target - allocated);
                byte[] block = new byte[size];
                for (int i = 0; i < size; i += 4096) {
                    byte value = (byte)((allocated + i) * 31L + 17L);
                    block[i] = value;
                    checksum += value & 0xff;
                }
                if (size > 0) {
                    block[size - 1] = (byte)(size ^ allocated);
                    checksum += block[size - 1] & 0xff;
                }
                blocks.add(block);
                allocated += size;
            }
            completed = allocated == target;
        } catch (OutOfMemoryError oom) {
            put(out, "allocationError", "Heap limit reached; partial allocation released");
        } catch (Exception e) {
            put(out, "error", e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
        } finally {
            long elapsed = Math.max(1L, System.nanoTime() - start);
            long allocatedBytes = 0L;
            for (byte[] block : blocks) allocatedBytes += block.length;
            checksumSink = checksum;
            blocks.clear();
            System.gc();
            long afterFree = rt.freeMemory();
            long afterTotal = rt.totalMemory();
            put(out, "requestedBytes", target);
            put(out, "allocatedBytes", allocatedBytes);
            put(out, "completed", completed);
            put(out, "elapsedMs", elapsed / 1000000.0);
            put(out, "allocationMiBps", allocatedBytes * 1000000000.0 / elapsed / (1024.0 * 1024.0));
            put(out, "checksum", Long.toHexString(checksumSink));
            put(out, "heapMaxBytes", maxHeap);
            put(out, "heapBeforeFreeBytes", beforeFree);
            put(out, "heapBeforeTotalBytes", beforeTotal);
            put(out, "heapAfterFreeBytes", afterFree);
            put(out, "heapAfterTotalBytes", afterTotal);
            put(out, "released", blocks.isEmpty());
            put(out, "scope", "App process heap only; capped at 48 MiB or 1/12 max heap; no global RAM, zRAM, swap, or kernel settings changed");
        }
        return out.toString();
    }
}
