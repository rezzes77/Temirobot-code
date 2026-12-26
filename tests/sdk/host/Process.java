package android.os;

/** Host test double for one native call. CPU is deliberately reported as unavailable. */
public final class Process {
    private Process() {}
    public static long getElapsedCpuTime() { return -1; }
}
