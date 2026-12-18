package com.aceindustries.machines;

import io.github.thebusybiscuit.slimefun5.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun5.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun5.core.handlers.BlockBreakHandler;
import io.github.thebusybiscuit.slimefun5.core.handlers.BlockPlaceHandler;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A placeable Slimefun Head that builds a complete, tier-specific telecom structure.
 * The placed base owns the structure; only the owner may dismantle it by breaking the base.
 */
public final class ACETelecomAntenna extends SlimefunItem implements Listener {

    private record Part(int x, int y, int z, Material material, BlockFace facing) { }
    private record Tower(UUID worldId, int x, int y, int z, UUID owner, List<Part> parts) { }

    private final JavaPlugin plugin;
    private final File dataFile;
    private final String structureId;
    private final String structureName;
    private final Map<String, Tower> towers = new LinkedHashMap<>();
    private final Map<String, String> partToBase = new HashMap<>();
    private final List<Part> buildPlan;
    private final int maxRelativeY;

    public ACETelecomAntenna(JavaPlugin plugin, ItemGroup group, SlimefunItemStack item, String structureId) {
        super(group, item, RecipeType.NULL, new ItemStack[0]);
        this.plugin = plugin;
        this.structureId = structureId;
        this.structureName = visibleStructureName(structureId);
        String dataName = "ACE_BASIC_NETWORK_ANTENNA".equals(structureId)
                ? "telecom-towers.yml"
                : "telecom-structures-" + structureId.toLowerCase(java.util.Locale.ROOT) + ".yml";
        this.dataFile = new File(plugin.getDataFolder(), dataName);
        this.buildPlan = createBuildPlan(structureId);
        this.maxRelativeY = buildPlan.stream().mapToInt(Part::y).max().orElse(0);
        loadTowers();
        Bukkit.getPluginManager().registerEvents(this, plugin);

        addItemHandler(new BlockPlaceHandler(false) {
            @Override
            public void onPlayerPlace(BlockPlaceEvent event) {
                Block base = event.getBlockPlaced();
                if (!hasRoom(base)) {
                    event.setCancelled(true);
                    event.getPlayer().sendMessage(ChatColor.RED + structureName
                            + " needs a clear build area and enough vertical space.");
                    return;
                }
                UUID owner = event.getPlayer().getUniqueId();
                org.bukkit.Location baseLocation = base.getLocation().clone();
                Bukkit.getScheduler().runTask(plugin, () -> assemble(baseLocation, owner));
            }
        });

        addItemHandler(new BlockBreakHandler(false, false) {
            @Override
            public void onPlayerBreak(BlockBreakEvent event, ItemStack item, List<ItemStack> drops) {
                String baseKey = key(event.getBlock().getLocation());
                Tower tower = towers.get(baseKey);
                if (tower == null) return;
                Player breaker = event.getPlayer();
                if (!breaker.isOp() && !breaker.hasPermission("aceindustries.admin")
                        && !tower.owner().equals(breaker.getUniqueId())) {
                    event.setCancelled(true);
                    breaker.sendMessage(ChatColor.RED + "Only the structure owner can dismantle this "
                            + structureName + ".");
                    return;
                }
                removeTower(baseKey, tower);
            }
        });
    }

    private boolean hasRoom(Block base) {
        if (base.getY() + maxRelativeY + 1 >= base.getWorld().getMaxHeight()) return false;
        for (Part part : buildPlan) {
            Block target = base.getRelative(part.x(), part.y(), part.z());
            if (!target.getType().isAir()) return false;
        }
        return true;
    }

    private void assemble(org.bukkit.Location baseLocation, UUID owner) {
        Block base = baseLocation.getBlock();
        if (base.getType().isAir()) return;
        String baseKey = key(base.getLocation());
        if (towers.containsKey(baseKey)) return;
        if (!hasRoom(base)) {
            plugin.getLogger().warning(structureName + " assembly skipped because the build area changed before placement.");
            return;
        }

        for (Part part : buildPlan) {
            Block target = base.getRelative(part.x(), part.y(), part.z());
            target.setType(part.material(), false);
            if (part.facing() != null) {
                BlockData data = target.getBlockData();
                if (data instanceof Directional directional && directional.getFaces().contains(part.facing())) {
                    directional.setFacing(part.facing());
                    target.setBlockData(directional, false);
                }
            }
            partToBase.put(key(target.getLocation()), baseKey);
        }

        Tower tower = new Tower(base.getWorld().getUID(), base.getX(), base.getY(), base.getZ(),
                owner, List.copyOf(buildPlan));
        towers.put(baseKey, tower);
        saveTowers();
        Player player = Bukkit.getPlayer(owner);
        if (player != null) {
            player.sendMessage(ChatColor.AQUA + structureName + " assembled. "
                    + ChatColor.GRAY + "Break the Head base to dismantle the complete structure.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectStructureParts(BlockBreakEvent event) {
        if (partToBase.containsKey(key(event.getBlock().getLocation()))) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(ChatColor.GRAY
                    + "This is a protected structure part. Break its Head base to dismantle the complete build.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectFromPistons(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(block -> isStructureBlock(block.getLocation()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectFromPistonRetraction(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(block -> isStructureBlock(block.getLocation()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectFromBurn(BlockBurnEvent event) {
        if (isStructureBlock(event.getBlock().getLocation())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectFromFlow(BlockFromToEvent event) {
        if (isStructureBlock(event.getToBlock().getLocation())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectFromEntityExplosion(EntityExplodeEvent event) {
        event.blockList().removeIf(block -> isStructureBlock(block.getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectFromBlockExplosion(BlockExplodeEvent event) {
        event.blockList().removeIf(block -> isStructureBlock(block.getLocation()));
    }

    private boolean isStructureBlock(org.bukkit.Location location) {
        String blockKey = key(location);
        return towers.containsKey(blockKey) || partToBase.containsKey(blockKey);
    }

    private void removeTower(String baseKey, Tower tower) {
        World world = Bukkit.getWorld(tower.worldId());
        if (world != null) {
            for (Part part : tower.parts()) {
                Block block = world.getBlockAt(tower.x() + part.x(), tower.y() + part.y(), tower.z() + part.z());
                // Only remove blocks that still match the exact generated structure material.
                if (block.getType() == part.material()) {
                    block.setType(Material.AIR, false);
                }
                partToBase.remove(key(block.getLocation()));
            }
        }
        towers.remove(baseKey);
        saveTowers();
    }

    private void loadTowers() {
        if (!dataFile.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection section = yaml.getConfigurationSection("structures");
        if (section == null) {
            // Compatibility with the original telecom-towers.yml structure.
            section = yaml.getConfigurationSection("towers");
        }
        if (section == null) return;
        for (String id : section.getKeys(false)) {
            ConfigurationSection row = section.getConfigurationSection(id);
            if (row == null) continue;
            try {
                UUID worldId = UUID.fromString(row.getString("world", ""));
                UUID owner = UUID.fromString(row.getString("owner", ""));
                int x = row.getInt("x"), y = row.getInt("y"), z = row.getInt("z");
                List<Part> parts = new ArrayList<>();
                for (String value : row.getStringList("parts")) {
                    String[] pieces = value.split(",");
                    if (pieces.length < 3) continue;
                    int px = Integer.parseInt(pieces[0]);
                    int py = Integer.parseInt(pieces[1]);
                    int pz = Integer.parseInt(pieces[2]);
                    Material expected = Material.AIR;
                    BlockFace facing = null;
                    if (pieces.length >= 4 && !pieces[3].isBlank()) {
                        try { expected = Material.valueOf(pieces[3]); }
                        catch (IllegalArgumentException ignoredMaterial) { expected = Material.AIR; }
                    }
                    if (pieces.length >= 5 && !pieces[4].isBlank()) {
                        try { facing = BlockFace.valueOf(pieces[4]); }
                        catch (IllegalArgumentException ignoredFacing) { facing = null; }
                    }
                    Part part = new Part(px, py, pz, expected, facing);
                    parts.add(part);
                    partToBase.put(key(worldId, x + px, y + py, z + pz), key(worldId, x, y, z));
                }
                towers.put(key(worldId, x, y, z), new Tower(worldId, x, y, z, owner, List.copyOf(parts)));
            } catch (IllegalArgumentException ignored) {
                plugin.getLogger().warning("Skipped an invalid saved structure record: " + id);
            }
        }
    }

    private void saveTowers() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<String, Tower> entry : towers.entrySet()) {
            Tower tower = entry.getValue();
            String path = "structures." + entry.getKey().replace(':', '_');
            yaml.set(path + ".world", tower.worldId().toString());
            yaml.set(path + ".x", tower.x());
            yaml.set(path + ".y", tower.y());
            yaml.set(path + ".z", tower.z());
            yaml.set(path + ".owner", tower.owner().toString());
            List<String> offsets = new ArrayList<>();
            for (Part part : tower.parts()) {
                offsets.add(part.x() + "," + part.y() + "," + part.z() + ","
                        + part.material().name() + "," + (part.facing() == null ? "" : part.facing().name()));
            }
            yaml.set(path + ".parts", offsets);
        }
        try {
            if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
                throw new IOException("Could not create plugin data folder");
            }
            yaml.save(dataFile);
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save generated structure ownership: " + exception.getMessage());
        }
    }

    private static String key(org.bukkit.Location location) {
        return key(location.getWorld().getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    private static String key(UUID world, int x, int y, int z) {
        return world + ":" + x + ":" + y + ":" + z;
    }

    private static String visibleStructureName(String id) {
        String value = id.replace("ACE_", "").replace('_', ' ').toLowerCase();
        StringBuilder result = new StringBuilder();
        for (String word : value.split(" ")) {
            if (word.isBlank()) continue;
            if (result.length() > 0) result.append(' ');
            result.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return result.toString();
    }

    private static List<Part> createBuildPlan(String id) {
        if (id.contains("SATELLITE_DISH")) return createDishPlan(tier(id));
        if (id.contains("MICROWAVE_RELAY")) return createRelayPlan(tier(id));
        return createAntennaPlan(tier(id));
    }

    private static int tier(String id) {
        if (id.contains("ORBITAL")) return 4;
        if (id.contains("QUANTUM")) return 3;
        if (id.contains("ADVANCED")) return 2;
        if (id.contains("LONG_RANGE")) return 1;
        return 0;
    }

    /** 5 antenna tiers: progressively taller lattice masts with different signal arrays. */
    private static List<Part> createAntennaPlan(int tier) {
        Map<String, Part> parts = new LinkedHashMap<>();
        int radius = switch (tier) { case 0 -> 1; case 1 -> 2; case 2 -> 2; case 3 -> 3; default -> 4; };
        int height = switch (tier) { case 0 -> 8; case 1 -> 10; case 2 -> 12; case 3 -> 14; default -> 17; };
        Material accent = accent(tier);

        for (int y = 1; y <= height - 1; y++) {
            for (int sx : new int[]{-radius, radius}) {
                for (int sz : new int[]{-radius, radius}) {
                    Material leg = (y == 1 || y == height - 1) ? Material.COPPER_BLOCK : Material.IRON_BARS;
                    add(parts, new Part(sx, y, sz, leg, null));
                }
            }
            add(parts, new Part(0, y, 0, Material.LIGHTNING_ROD, BlockFace.UP));
            if (y % 2 == 0) {
                for (int p = -radius; p <= radius; p++) {
                    add(parts, new Part(p, y, -radius, Material.IRON_BARS, null));
                    add(parts, new Part(p, y, radius, Material.IRON_BARS, null));
                    add(parts, new Part(-radius, y, p, Material.IRON_BARS, null));
                    add(parts, new Part(radius, y, p, Material.IRON_BARS, null));
                }
            }
        }

        int signalY = height - 2;
        add(parts, new Part(-1, signalY, 0, accent, null));
        add(parts, new Part(1, signalY, 0, accent, null));
        add(parts, new Part(0, signalY, -1, accent, null));
        add(parts, new Part(0, signalY, 1, accent, null));
        for (int p = 1; p <= radius + 1; p++) {
            add(parts, new Part(-p, height - 1, 0, Material.LIGHTNING_ROD, BlockFace.WEST));
            add(parts, new Part(p, height - 1, 0, Material.LIGHTNING_ROD, BlockFace.EAST));
            add(parts, new Part(0, height - 1, -p, Material.LIGHTNING_ROD, BlockFace.NORTH));
            add(parts, new Part(0, height - 1, p, Material.LIGHTNING_ROD, BlockFace.SOUTH));
        }
        add(parts, new Part(0, height, 0, tier >= 3 ? Material.BEACON : Material.END_ROD, BlockFace.UP));
        if (tier >= 2) {
            add(parts, new Part(-radius, height - 3, 0, Material.SEA_LANTERN, null));
            add(parts, new Part(radius, height - 3, 0, Material.SEA_LANTERN, null));
            add(parts, new Part(0, height - 3, -radius, Material.SEA_LANTERN, null));
            add(parts, new Part(0, height - 3, radius, Material.SEA_LANTERN, null));
        }
        if (tier == 4) {
            for (int sx : new int[]{-radius, radius}) for (int sz : new int[]{-radius, radius}) {
                add(parts, new Part(sx, height - 2, sz, Material.AMETHYST_BLOCK, null));
            }
        }
        return List.copyOf(parts.values());
    }

    /** 5 dish tiers: a supported receiver mast and a visible circular/square dish assembly. */
    private static List<Part> createDishPlan(int tier) {
        Map<String, Part> parts = new LinkedHashMap<>();
        int radius = 2 + tier;
        int height = 5 + tier * 2;
        Material rim = tier >= 3 ? Material.AMETHYST_BLOCK : Material.COPPER_BLOCK;
        Material dish = tier >= 2 ? Material.LIGHT_BLUE_STAINED_GLASS : Material.QUARTZ_BLOCK;

        for (int y = 1; y <= height; y++) {
            add(parts, new Part(-radius, y, -radius, y == 1 ? Material.COPPER_BLOCK : Material.IRON_BARS, null));
            add(parts, new Part(radius, y, -radius, y == 1 ? Material.COPPER_BLOCK : Material.IRON_BARS, null));
            add(parts, new Part(-radius, y, radius, y == 1 ? Material.COPPER_BLOCK : Material.IRON_BARS, null));
            add(parts, new Part(radius, y, radius, y == 1 ? Material.COPPER_BLOCK : Material.IRON_BARS, null));
            add(parts, new Part(0, y, 0, Material.LIGHTNING_ROD, BlockFace.UP));
        }
        // Square lower platform around the support legs.
        for (int p = -radius; p <= radius; p++) {
            add(parts, new Part(p, 1, -radius, Material.COPPER_BLOCK, null));
            add(parts, new Part(p, 1, radius, Material.COPPER_BLOCK, null));
            add(parts, new Part(-radius, 1, p, Material.COPPER_BLOCK, null));
            add(parts, new Part(radius, 1, p, Material.COPPER_BLOCK, null));
        }
        int dishY = height + 1;
        // Concentric square rings create a recognisable parabolic dish silhouette from one placed Head.
        for (int p = -radius; p <= radius; p++) {
            add(parts, new Part(p, dishY, -radius, rim, null));
            add(parts, new Part(p, dishY, radius, rim, null));
            add(parts, new Part(-radius, dishY, p, rim, null));
            add(parts, new Part(radius, dishY, p, rim, null));
        }
        int inner = Math.max(1, radius - 1);
        for (int p = -inner; p <= inner; p++) {
            add(parts, new Part(p, dishY - 1, -inner, dish, null));
            add(parts, new Part(p, dishY - 1, inner, dish, null));
            add(parts, new Part(-inner, dishY - 1, p, dish, null));
            add(parts, new Part(inner, dishY - 1, p, dish, null));
        }
        add(parts, new Part(0, dishY, 0, Material.SEA_LANTERN, null));
        add(parts, new Part(0, dishY + 1, 0, Material.END_ROD, BlockFace.UP));
        add(parts, new Part(-1, dishY - 1, 0, Material.LIGHTNING_ROD, BlockFace.EAST));
        add(parts, new Part(1, dishY - 1, 0, Material.LIGHTNING_ROD, BlockFace.WEST));
        add(parts, new Part(0, dishY - 1, -1, Material.LIGHTNING_ROD, BlockFace.SOUTH));
        add(parts, new Part(0, dishY - 1, 1, Material.LIGHTNING_ROD, BlockFace.NORTH));
        return List.copyOf(parts.values());
    }

    /** 5 microwave relay tiers: multi-level mast with directional relay panels and repeaters. */
    private static List<Part> createRelayPlan(int tier) {
        Map<String, Part> parts = new LinkedHashMap<>();
        int radius = tier >= 3 ? 2 : 1;
        int height = 8 + tier * 2;
        Material panel = accent(tier);
        for (int y = 1; y <= height; y++) {
            add(parts, new Part(0, y, 0, Material.LIGHTNING_ROD, BlockFace.UP));
            for (int sx : new int[]{-radius, radius}) for (int sz : new int[]{-radius, radius}) {
                add(parts, new Part(sx, y, sz, y == 1 ? Material.COPPER_BLOCK : Material.IRON_BARS, null));
            }
            if (y % 3 == 0) {
                add(parts, new Part(-radius, y, 0, Material.IRON_BARS, null));
                add(parts, new Part(radius, y, 0, Material.IRON_BARS, null));
                add(parts, new Part(0, y, -radius, Material.IRON_BARS, null));
                add(parts, new Part(0, y, radius, Material.IRON_BARS, null));
            }
        }
        int[] levels = tier >= 3 ? new int[]{height / 3, (height * 2) / 3, height - 2}
                : new int[]{height / 2, height - 2};
        for (int level : levels) {
            add(parts, new Part(-radius - 1, level, 0, panel, null));
            add(parts, new Part(radius + 1, level, 0, panel, null));
            add(parts, new Part(0, level, -radius - 1, panel, null));
            add(parts, new Part(0, level, radius + 1, panel, null));
            // Directional lightning-rod struts sit outside the colored relay panels, so every planned part is distinct.
            add(parts, new Part(-radius - 2, level, 0, Material.LIGHTNING_ROD, BlockFace.WEST));
            add(parts, new Part(radius + 2, level, 0, Material.LIGHTNING_ROD, BlockFace.EAST));
            add(parts, new Part(0, level, -radius - 2, Material.LIGHTNING_ROD, BlockFace.NORTH));
            add(parts, new Part(0, level, radius + 2, Material.LIGHTNING_ROD, BlockFace.SOUTH));
        }
        add(parts, new Part(0, height + 1, 0, tier >= 3 ? Material.BEACON : Material.END_ROD, BlockFace.UP));
        if (tier >= 2) {
            add(parts, new Part(-radius, height - 1, 0, Material.SEA_LANTERN, null));
            add(parts, new Part(radius, height - 1, 0, Material.SEA_LANTERN, null));
        }
        return List.copyOf(parts.values());
    }

    private static Material accent(int tier) {
        return switch (tier) {
            case 0 -> Material.LIGHT_BLUE_STAINED_GLASS;
            case 1 -> Material.REDSTONE_LAMP;
            case 2 -> Material.SEA_LANTERN;
            case 3 -> Material.AMETHYST_BLOCK;
            default -> Material.BEACON;
        };
    }

    private static void add(Map<String, Part> parts, Part part) {
        parts.putIfAbsent(part.x() + "," + part.y() + "," + part.z(), part);
    }
}
