package com.logicblock;

/** Operator-tunable storage sizes. Defaults follow the design document. */
public final class StorageSettings {
    private static int registerCapacityBits = 2048;
    private static int stickSizeKb = 16;
    private static int diskSizeMb = 4;
    private static int maxHeapMemoryMb = 64;
    private static int maxVirtualMemoryMb = 256;
    private static int terminalUploadMb = 16;

    private StorageSettings() {
    }

    public static int registerCapacityBits() {
        return registerCapacityBits;
    }

    public static void setRegisterCapacityBits(int bits) {
        registerCapacityBits = Math.max(128, Math.min(1 << 20, bits));
    }

    public static int stickSizeBytes() {
        return stickSizeKb * 1024;
    }

    public static int stickSizeKb() {
        return stickSizeKb;
    }

    public static void setStickSizeKb(int kb) {
        stickSizeKb = Math.max(1, Math.min(4096, kb));
    }

    public static int diskSizeMb() {
        return diskSizeMb;
    }

    public static void setDiskSizeMb(int mb) {
        diskSizeMb = Math.max(1, Math.min(256, mb));
    }

    public static int maxHeapMemoryMb() {
        return maxHeapMemoryMb;
    }

    public static void setMaxHeapMemoryMb(int mb) {
        maxHeapMemoryMb = Math.max(1, Math.min(1024, mb));
    }

    public static int maxVirtualMemoryMb() {
        return maxVirtualMemoryMb;
    }

    public static void setMaxVirtualMemoryMb(int mb) {
        maxVirtualMemoryMb = Math.max(1, Math.min(4096, mb));
    }

    public static int terminalUploadMb() {
        return terminalUploadMb;
    }

    public static void setTerminalUploadMb(int mb) {
        terminalUploadMb = Math.max(1, Math.min(1024, mb));
    }
}
