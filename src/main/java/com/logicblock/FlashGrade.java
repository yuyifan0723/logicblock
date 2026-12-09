package com.logicblock;

/** Flash cell grades and their erase budgets, following the design document. */
public enum FlashGrade {
    MLC("mlc", 32000),
    SLC("slc", 16000),
    TLC("tlc", 8000),
    QLC("qlc", 4000);

    public final String serializedName;
    public final int enduranceWrites;

    FlashGrade(String serializedName, int enduranceWrites) {
        this.serializedName = serializedName;
        this.enduranceWrites = enduranceWrites;
    }

    public static FlashGrade bySerializedName(String name) {
        for (FlashGrade grade : values()) {
            if (grade.serializedName.equals(name)) {
                return grade;
            }
        }
        return QLC;
    }

    /** Cheap cells wear out first, so QLC is the least durable and MLC the most. */
    public static FlashGrade byCableWidth(int bits) {
        return switch (bits) {
            case 1 -> MLC;
            case 2 -> SLC;
            case 4 -> TLC;
            default -> QLC;
        };
    }
}
