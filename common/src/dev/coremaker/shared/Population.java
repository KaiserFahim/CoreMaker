package dev.coremaker.shared;

import java.time.*;
import java.util.Set;

public final class Population {
    private Population() {}
    public static int target(int base, double percent, int humans, int min, int max) {
        return (int) Math.clamp(Math.floor(base + Math.max(0, humans) * percent / 100.0), min, max);
    }
    /** After-midnight portion belongs to the window's starting day. */
    public static boolean active(ZonedDateTime now, Set<DayOfWeek> days, LocalTime start, LocalTime end) {
        LocalTime t = now.toLocalTime();
        if (start.equals(end)) return days.contains(now.getDayOfWeek());
        if (start.isBefore(end)) return days.contains(now.getDayOfWeek()) && !t.isBefore(start) && t.isBefore(end);
        return (!t.isBefore(start) && days.contains(now.getDayOfWeek())) || (t.isBefore(end) && days.contains(now.minusDays(1).getDayOfWeek()));
    }
    public static int ping(int current, int desired, int step, int min, int max) {
        return Math.clamp(current + Math.clamp(desired - current, -step, step), min, max);
    }
}
