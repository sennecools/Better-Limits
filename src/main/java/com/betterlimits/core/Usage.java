package com.betterlimits.core;

/** Current counts of one player and their team against a group's caps. */
public record Usage(LimitGroup group, int player, int team) {
    public enum Level { OK, WARN, FULL }

    /** The more severe of both caps: FULL at a cap, WARN from 75% of it. */
    public Level level() {
        Level own = level(player, group.perPlayer());
        Level shared = level(team, group.perTeam());
        return own.compareTo(shared) >= 0 ? own : shared;
    }

    /** For example {@code Soul Surge: 5/8 (Team: 11/16)}; an unlimited cap shows only the count. */
    public String text() {
        return group.name() + ": " + text(player, group.perPlayer())
                + " (Team: " + text(team, group.perTeam()) + ")";
    }

    private static Level level(int count, int cap) {
        if (cap == LimitGroup.UNLIMITED) {
            return Level.OK;
        }
        if (count >= cap) {
            return Level.FULL;
        }
        return count * 4L >= cap * 3L ? Level.WARN : Level.OK;
    }

    private static String text(int count, int cap) {
        return cap == LimitGroup.UNLIMITED ? Integer.toString(count) : count + "/" + cap;
    }
}
