package com.logicblock;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Grid router used by the circuit editor. Wires are snapped to a coarse grid and routed
 * around component bodies, so a long wire can no longer cut straight through a gate or
 * hide underneath the side panels.
 */
public final class WireRouter {
    public static final int GRID = 8;
    private static final int MAX_CELLS = 20000;

    private WireRouter() {
    }

    public record Rect(int x0, int y0, int x1, int y1) {
        boolean contains(int x, int y) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1;
        }
    }

    /** Waypoints in circuit coordinates, or {@code null} when no route was found. */
    public static List<int[]> route(int startX, int startY, int endX, int endY, List<Rect> obstacles) {
        int minX = Math.min(startX, endX) - GRID * 4;
        int maxX = Math.max(startX, endX) + GRID * 4;
        int minY = Math.min(startY, endY) - GRID * 4;
        int maxY = Math.max(startY, endY) + GRID * 4;

        int cols = (maxX - minX) / GRID + 1;
        int rows = (maxY - minY) / GRID + 1;
        if (cols < 2 || rows < 2 || (long) cols * rows > MAX_CELLS) {
            return null;
        }

        boolean[] blocked = new boolean[cols * rows];
        for (int cy = 0; cy < rows; cy++) {
            for (int cx = 0; cx < cols; cx++) {
                int wx = minX + cx * GRID;
                int wy = minY + cy * GRID;
                for (Rect rect : obstacles) {
                    if (rect.contains(wx, wy)) {
                        blocked[cy * cols + cx] = true;
                        break;
                    }
                }
            }
        }

        int startCol = Math.round((startX - minX) / (float) GRID);
        int startRow = Math.round((startY - minY) / (float) GRID);
        int goalCol = Math.round((endX - minX) / (float) GRID);
        int goalRow = Math.round((endY - minY) / (float) GRID);
        if (!inside(startCol, startRow, cols, rows) || !inside(goalCol, goalRow, cols, rows)) {
            return null;
        }

        int start = startRow * cols + startCol;
        int goal = goalRow * cols + goalCol;
        blocked[start] = false;
        blocked[goal] = false;

        int[] parent = new int[blocked.length];
        java.util.Arrays.fill(parent, -2);
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        queue.add(start);
        parent[start] = -1;
        int[] stepX = {1, -1, 0, 0};
        int[] stepY = {0, 0, 1, -1};

        boolean found = false;
        while (!queue.isEmpty()) {
            int current = queue.poll();
            if (current == goal) {
                found = true;
                break;
            }
            int cx = current % cols;
            int cy = current / cols;
            for (int dir = 0; dir < 4; dir++) {
                int nextCol = cx + stepX[dir];
                int nextRow = cy + stepY[dir];
                if (!inside(nextCol, nextRow, cols, rows)) {
                    continue;
                }
                int next = nextRow * cols + nextCol;
                if (blocked[next] || parent[next] != -2) {
                    continue;
                }
                parent[next] = current;
                queue.add(next);
            }
        }
        if (!found) {
            return null;
        }

        List<int[]> points = new ArrayList<>();
        int cursor = goal;
        while (cursor >= 0) {
            int cx = cursor % cols;
            int cy = cursor / cols;
            points.add(0, new int[] {minX + cx * GRID, minY + cy * GRID});
            cursor = parent[cursor];
        }
        return simplify(points);
    }

    private static boolean inside(int cx, int cy, int cols, int rows) {
        return cx >= 0 && cy >= 0 && cx < cols && cy < rows;
    }

    /** Drop intermediate points that lie on a straight run. */
    public static List<int[]> simplify(List<int[]> points) {
        List<int[]> result = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            if (i == 0 || i == points.size() - 1) {
                result.add(points.get(i));
                continue;
            }
            int[] previous = points.get(i - 1);
            int[] current = points.get(i);
            int[] next = points.get(i + 1);
            boolean collinear = (previous[0] == current[0] && current[0] == next[0])
                    || (previous[1] == current[1] && current[1] == next[1]);
            if (!collinear) {
                result.add(current);
            }
        }
        return result;
    }
}
