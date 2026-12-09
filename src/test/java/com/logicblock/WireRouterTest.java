package com.logicblock;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class WireRouterTest {
    @Test
    void straightLineWhenNothingIsInTheWay() {
        List<int[]> path = WireRouter.route(0, 0, 64, 0, List.of());
        assertNotNull(path);
        assertEquals(2, path.size(), "a clear straight run should not add waypoints");
    }

    @Test
    void routesAroundAComponentBody() {
        WireRouter.Rect obstacle = new WireRouter.Rect(24, -8, 40, 24);
        List<int[]> path = WireRouter.route(0, 8, 64, 8, List.of(obstacle));
        assertNotNull(path);
        assertTrue(path.size() > 2, "the route should bend around the obstacle");
        for (int[] point : path) {
            assertFalse(obstacle.contains(point[0], point[1]),
                    "waypoint " + point[0] + "," + point[1] + " sits inside the component");
        }
    }

    @Test
    void keepsEverySegmentAxisAligned() {
        List<int[]> path = WireRouter.route(0, 0, 48, 32,
                List.of(new WireRouter.Rect(16, 8, 32, 24)));
        assertNotNull(path);
        for (int i = 1; i < path.size(); i++) {
            int[] a = path.get(i - 1);
            int[] b = path.get(i);
            assertTrue(a[0] == b[0] || a[1] == b[1], "segments must be orthogonal");
        }
    }

    @Test
    void simplifyDropsCollinearPoints() {
        List<int[]> simplified = WireRouter.simplify(List.of(
                new int[] {0, 0}, new int[] {8, 0}, new int[] {16, 0}, new int[] {16, 8}));
        assertEquals(3, simplified.size(), "only the straight middle point should disappear, the corner stays");
        assertArrayEquals(new int[] {16, 0}, simplified.get(1));
    }

    @Test
    void givesUpOnAbsurdDistanceInsteadOfStalling() {
        assertNull(WireRouter.route(0, 0, 1_000_000, 0, List.of()));
    }
}
