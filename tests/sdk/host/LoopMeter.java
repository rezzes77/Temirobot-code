package tests.sdk;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Locale;

/** Measures the calling thread of an SDK lifecycle test. Excludes asynchronous log I/O. */
final class LoopMeter {
    private final ThreadMXBean cpu=ManagementFactory.getThreadMXBean();
    private final long id=Thread.currentThread().getId();
    private final String label;
    private long wall,thread,allocated;
    LoopMeter(String label) { this.label=label; }

    private long bytes() {
        if (!(cpu instanceof com.sun.management.ThreadMXBean)) return -1;
        com.sun.management.ThreadMXBean m=(com.sun.management.ThreadMXBean)cpu;
        return m.isThreadAllocatedMemorySupported() && m.isThreadAllocatedMemoryEnabled()?m.getThreadAllocatedBytes(id):-1;
    }
    private long cpu() { return cpu.isCurrentThreadCpuTimeSupported() && cpu.isThreadCpuTimeEnabled()?cpu.getCurrentThreadCpuTime():-1; }
    void begin() { wall=System.nanoTime();thread=cpu();allocated=bytes(); }
    void sample(String stage) {
        long elapsed=System.nanoTime()-wall, consumed=cpu()-thread, delta=bytes()-allocated;
        if (elapsed<100_000_000L) return;
        System.out.printf(Locale.US,"LoopCost %s %s wall_ms=%.1f cpu_one_core_pct=%.3f allocated_KiB_s=%.1f%n",
                label,stage,elapsed*1e-6,thread<0?-1:consumed*100.0/elapsed,allocated<0?-1:delta*1e9/elapsed/1024);
    }
}
