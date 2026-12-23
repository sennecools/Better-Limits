package com.betterlimits.config;

import com.betterlimits.core.LimitGroup;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Validated config. Every block belongs to at most one group. */
public final class Settings {
    private static final Pattern GROUP_ID = Pattern.compile("[a-z0-9_.-]+");
    private static final Pattern BLOCK_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private final boolean blockFakePlayers;
    private final boolean requireOwnClaim;
    private final Map<String, LimitGroup> groups = new LinkedHashMap<>();
    private final Map<String, LimitGroup> byBlock = new HashMap<>();

    /** Requires an own claim, the default. */
    public Settings(boolean blockFakePlayers, List<LimitGroup> groups) {
        this(blockFakePlayers, true, groups);
    }

    /** Throws IllegalArgumentException naming the bad config key. */
    public Settings(boolean blockFakePlayers, boolean requireOwnClaim, List<LimitGroup> groups) {
        this.blockFakePlayers = blockFakePlayers;
        this.requireOwnClaim = requireOwnClaim;
        groups.forEach(this::add);
    }

    public static Settings defaults() {
        return new Settings(true, true, List.of(
                new LimitGroup("soul_surge", "Soul Surge", Set.of("industrialforegoingsouls:soul_surge"), 8, 16),
                new LimitGroup("fertile_lily_pad", "Fertile Lily Pad", Set.of("reliquary:fertile_lily_pad"), 8, 16)));
    }

    public boolean blockFakePlayers() {
        return blockFakePlayers;
    }

    public boolean requireOwnClaim() {
        return requireOwnClaim;
    }

    /** All groups in config order. */
    public Collection<LimitGroup> groups() {
        return Collections.unmodifiableCollection(groups.values());
    }

    /** The group with this id, or null. */
    public LimitGroup group(String id) {
        return groups.get(id);
    }

    /** The group limiting this block id, or null when the block is not limited. */
    public LimitGroup groupOf(String block) {
        return byBlock.get(block);
    }

    private void add(LimitGroup group) {
        String key = "limits." + group.id();
        require(GROUP_ID.matcher(group.id()).matches(), key + " is not a valid id (use a-z, 0-9, _ . -)");
        require(groups.put(group.id(), group) == null, key + " is defined twice");
        require(!group.name().isBlank(), key + ".name must not be blank");
        requireCap(group.perPlayer(), key + ".perPlayer");
        requireCap(group.perTeam(), key + ".perTeam");
        require(!group.blocks().isEmpty(), key + ".blocks must list at least one block");
        for (String block : group.blocks()) {
            require(BLOCK_ID.matcher(block).matches(), key + ".blocks: \"" + block + "\" is not a namespace:id");
            LimitGroup other = byBlock.put(block, group);
            if (other != null) {
                throw new IllegalArgumentException(key + ".blocks: " + block + " is already in limits." + other.id());
            }
        }
    }

    private static void requireCap(int cap, String key) {
        require(cap >= LimitGroup.UNLIMITED, key + " must be -1 (unlimited), 0 (forbidden) or more");
    }

    private static void require(boolean valid, String problem) {
        if (!valid) {
            throw new IllegalArgumentException(problem);
        }
    }
}
