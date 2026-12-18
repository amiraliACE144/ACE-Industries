package com.aceindustries.machines;

import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItem;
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
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Builds a physical, protected multi-block machine after a player places its Slimefun base block.
 * Structure parts are decorative/functional world blocks; the Slimefun base remains the machine
 * interaction point and owns all machine inventory/energy behavior.
 */
public final class ACEMultiblockBuilder implements Listener {

    private record Part(int x, int y, int z, Material material, BlockFace facing) { }
    private record Structure(String machineId, UUID worldId, int x, int y, int z,
                             UUID owner, List<Part> parts) { }

    private final JavaPlugin plugin;
    private final File dataFile;
    private final Map<String, Structure> structures = new LinkedHashMap<>();
    private final Map<String, String> partToBase = new HashMap<>();
    private final Set<String> attachedItems = new LinkedHashSet<>();

    public ACEMultiblockBuilder(JavaPlugin plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "multiblock-machines.yml");
        load();
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    /** Attach a place-to-build structure to an already-created Slimefun item. */
    public void attach(SlimefunItem item, String machineId) {
        if (item == null || machineId == null || !attachedItems.add(machineId)) {
            return;
        }

        // Most factory blueprints include foundation pieces at relative Y=0. Those
        // positions are beside the machine at terrain level, so the old all-air check
        // rejected normal ground placement. Lift those blueprints together by one block
        // while leaving already-elevated turbine masts at their authored height.
        List<Part> rawPlan = createPlan(machineId);
        int verticalOffset = rawPlan.stream().mapToInt(Part::y).min().orElse(1) <= 0 ? 1 : 0;
        List<Part> plan = rawPlan.stream()
                .map(part -> new Part(part.x(), part.y() + verticalOffset, part.z(), part.material(), part.facing()))
                .toList();
        String display = visibleName(machineId);
        int height = plan.stream().mapToInt(Part::y).max().orElse(0);

        item.addItemHandler(new BlockPlaceHandler(false) {
            @Override
            public void onPlayerPlace(BlockPlaceEvent event) {
                Block base = event.getBlockPlaced();
                if (!hasRoom(base, plan, height)) {
                    event.setCancelled(true);
                    event.getPlayer().sendMessage(ChatColor.RED + display
                            + " cannot assemble here. Clear the marked footprint and leave enough vertical space.");
                    return;
                }
                UUID owner = event.getPlayer().getUniqueId();
                org.bukkit.Location origin = base.getLocation().clone();
                Bukkit.getScheduler().runTask(plugin, () -> assemble(origin, owner, machineId, plan, display));
            }
        });

        item.addItemHandler(new BlockBreakHandler(false, false) {
            @Override
            public void onPlayerBreak(BlockBreakEvent event, ItemStack itemStack, List<ItemStack> drops) {
                String baseKey = key(event.getBlock().getLocation());
                Structure structure = structures.get(baseKey);
                if (structure == null) return;

                Player breaker = event.getPlayer();
                if (!breaker.isOp() && !breaker.hasPermission("aceindustries.admin")
                        && !structure.owner().equals(breaker.getUniqueId())) {
                    event.setCancelled(true);
                    breaker.sendMessage(ChatColor.RED + "Only the owner can dismantle this " + display + ".");
                    return;
                }
                dismantle(baseKey, structure);
            }
        });
    }

    private boolean hasRoom(Block base, List<Part> plan, int height) {
        if (base.getY() + height + 1 >= base.getWorld().getMaxHeight()) return false;
        for (Part part : plan) {
            Block target = base.getRelative(part.x(), part.y(), part.z());
            // Never replace existing blocks. Players must choose a clear assembly footprint.
            if (!target.getType().isAir()) return false;
        }
        return true;
    }

    private void assemble(org.bukkit.Location origin, UUID owner, String machineId,
                          List<Part> plan, String display) {
        Block base = origin.getBlock();
        if (base.getType().isAir()) return;

        String baseKey = key(base.getLocation());
        if (structures.containsKey(baseKey)) return;
        if (!hasRoom(base, plan, plan.stream().mapToInt(Part::y).max().orElse(0))) {
            plugin.getLogger().warning(display + " structure assembly was cancelled because its footprint changed.");
            return;
        }

        for (Part part : plan) {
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

        Structure structure = new Structure(machineId, base.getWorld().getUID(),
                base.getX(), base.getY(), base.getZ(), owner, List.copyOf(plan));
        structures.put(baseKey, structure);
        save();

        Player player = Bukkit.getPlayer(owner);
        if (player != null) {
            player.sendMessage(ChatColor.GOLD + display + ChatColor.GREEN
                    + " assembled. Break the main Slimefun block to dismantle the complete machine.");
        }
    }

    private void dismantle(String baseKey, Structure structure) {
        World world = Bukkit.getWorld(structure.worldId());
        if (world != null) {
            for (Part part : structure.parts()) {
                Block block = world.getBlockAt(structure.x() + part.x(),
                        structure.y() + part.y(), structure.z() + part.z());
                // Remove only blocks that still match our build plan; never erase player replacements.
                if (block.getType() == part.material()) {
                    block.setType(Material.AIR, false);
                }
                partToBase.remove(key(block.getLocation()));
            }
        }
        structures.remove(baseKey);
        save();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectPartsFromBreaking(BlockBreakEvent event) {
        if (partToBase.containsKey(key(event.getBlock().getLocation()))) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(ChatColor.GRAY
                    + "This is part of an ACE machine. Break its main Slimefun block to dismantle it.");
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
    public void protectFromFluids(BlockFromToEvent event) {
        if (isStructureBlock(event.getToBlock().getLocation())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectFromEntityExplosions(EntityExplodeEvent event) {
        event.blockList().removeIf(block -> isStructureBlock(block.getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void protectFromBlockExplosions(BlockExplodeEvent event) {
        event.blockList().removeIf(block -> isStructureBlock(block.getLocation()));
    }

    private boolean isStructureBlock(org.bukkit.Location location) {
        String blockKey = key(location);
        return structures.containsKey(blockKey) || partToBase.containsKey(blockKey);
    }

    private void load() {
        if (!dataFile.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection section = yaml.getConfigurationSection("structures");
        if (section == null) return;

        for (String id : section.getKeys(false)) {
            ConfigurationSection row = section.getConfigurationSection(id);
            if (row == null) continue;
            try {
                String machineId = row.getString("machine", "ACE_MACHINE");
                UUID worldId = UUID.fromString(row.getString("world", ""));
                UUID owner = UUID.fromString(row.getString("owner", ""));
                int x = row.getInt("x"), y = row.getInt("y"), z = row.getInt("z");
                List<Part> parts = new ArrayList<>();
                for (String value : row.getStringList("parts")) {
                    String[] pieces = value.split(",");
                    if (pieces.length < 4) continue;
                    Material material = Material.matchMaterial(pieces[3]);
                    if (material == null) continue;
                    BlockFace facing = null;
                    if (pieces.length >= 5 && !pieces[4].isBlank()) {
                        try { facing = BlockFace.valueOf(pieces[4]); }
                        catch (IllegalArgumentException ignored) { facing = null; }
                    }
                    Part part = new Part(Integer.parseInt(pieces[0]), Integer.parseInt(pieces[1]),
                            Integer.parseInt(pieces[2]), material, facing);
                    parts.add(part);
                    partToBase.put(key(worldId, x + part.x(), y + part.y(), z + part.z()),
                            key(worldId, x, y, z));
                }
                Structure structure = new Structure(machineId, worldId, x, y, z, owner, List.copyOf(parts));
                structures.put(key(worldId, x, y, z), structure);
            } catch (IllegalArgumentException ignored) {
                plugin.getLogger().warning("Skipped invalid saved ACE multi-block record " + id + ".");
            }
        }
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<String, Structure> entry : structures.entrySet()) {
            Structure structure = entry.getValue();
            String path = "structures." + entry.getKey().replace(':', '_');
            yaml.set(path + ".machine", structure.machineId());
            yaml.set(path + ".world", structure.worldId().toString());
            yaml.set(path + ".x", structure.x());
            yaml.set(path + ".y", structure.y());
            yaml.set(path + ".z", structure.z());
            yaml.set(path + ".owner", structure.owner().toString());
            List<String> encoded = new ArrayList<>();
            for (Part part : structure.parts()) {
                encoded.add(part.x() + "," + part.y() + "," + part.z() + ","
                        + part.material().name() + "," + (part.facing() == null ? "" : part.facing().name()));
            }
            yaml.set(path + ".parts", encoded);
        }
        try {
            if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
                throw new IOException("Unable to create plugin data folder.");
            }
            yaml.save(dataFile);
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save ACE multi-block state: " + exception.getMessage());
        }
    }

    private static String key(org.bukkit.Location location) {
        return key(location.getWorld().getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    private static String key(UUID world, int x, int y, int z) {
        return world + ":" + x + ":" + y + ":" + z;
    }

    private static String visibleName(String id) {
        String value = id.replace("ACE_", "").replace('_', ' ').toLowerCase(Locale.ROOT);
        StringBuilder output = new StringBuilder();
        for (String word : value.split(" ")) {
            if (word.isBlank()) continue;
            if (output.length() > 0) output.append(' ');
            output.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return output.toString();
    }

    private static List<Part> createPlan(String id) {
        Map<String, Part> parts = new LinkedHashMap<>();

        // Turbines: keep the cardinal faces free for water sampling and/or the generator's service zone.
        if (id.equals("ACE_WIND_TURBINE")) {
            for (int y = 1; y <= 4; y++) add(parts, 0, y, 0, y == 1 ? Material.COPPER_BLOCK : Material.IRON_BARS);
            add(parts, 0, 5, 0, Material.SEA_LANTERN);
            for (int distance = 1; distance <= 2; distance++) {
                add(parts, distance, 5, 0, distance == 2 ? Material.LIGHT_GRAY_STAINED_GLASS : Material.IRON_BARS);
                add(parts, -distance, 5, 0, distance == 2 ? Material.LIGHT_GRAY_STAINED_GLASS : Material.IRON_BARS);
                add(parts, 0, 5, distance, distance == 2 ? Material.LIGHT_GRAY_STAINED_GLASS : Material.IRON_BARS);
                add(parts, 0, 5, -distance, distance == 2 ? Material.LIGHT_GRAY_STAINED_GLASS : Material.IRON_BARS);
            }
            add(parts, 1, 4, 1, Material.LIGHTNING_ROD, BlockFace.UP);
            add(parts, -1, 4, -1, Material.LIGHTNING_ROD, BlockFace.UP);
            return List.copyOf(parts.values());
        }
        if (id.equals("ACE_HYDRO_TURBINE")) {
            // Diagonal footing keeps all four cardinal water intake faces clear.
            add(parts, -1, 0, -1, Material.PRISMARINE_BRICKS);
            add(parts, 1, 0, -1, Material.PRISMARINE_BRICKS);
            add(parts, -1, 0, 1, Material.PRISMARINE_BRICKS);
            add(parts, 1, 0, 1, Material.PRISMARINE_BRICKS);
            // Side-mounted water wheel and intake channel; the block above the generator stays open.
            add(parts, 0, 1, -2, Material.COPPER_BLOCK);
            add(parts, 0, 2, -2, Material.PRISMARINE);
            add(parts, 0, 3, -2, Material.SEA_LANTERN);
            add(parts, 0, 4, -2, Material.LIGHTNING_ROD, BlockFace.UP);
            add(parts, -1, 1, -2, Material.PRISMARINE_BRICKS);
            add(parts, 1, 1, -2, Material.PRISMARINE_BRICKS);
            add(parts, -1, 2, -2, Material.COPPER_BLOCK);
            add(parts, 1, 2, -2, Material.COPPER_BLOCK);
            add(parts, -2, 1, 2, Material.COPPER_BLOCK);
            add(parts, 2, 1, 2, Material.COPPER_BLOCK);
            return List.copyOf(parts.values());
        }

        // All other machines receive a family-specific footprint and silhouette.
        switch (id) {
            case "ACE_ORE_REFINERY" -> {
                corners(parts, Material.IRON_BLOCK, 1, 0);
                add(parts, -1, 0, 0, Material.HOPPER); add(parts, 1, 0, 0, Material.HOPPER);
                add(parts, 0, 0, -1, Material.BLAST_FURNACE); add(parts, 0, 0, 1, Material.SMOKER);
                add(parts, -1, 1, -1, Material.IRON_BARS); add(parts, 1, 1, -1, Material.IRON_BARS);
                add(parts, 0, 1, -1, Material.BLAST_FURNACE); add(parts, 0, 2, -1, Material.CAMPFIRE);
                add(parts, -1, 1, 1, Material.CAULDRON); add(parts, 1, 1, 1, Material.CAULDRON);
            }
            case "ACE_ALLOY_PROCESSOR" -> {
                corners(parts, Material.COPPER_BLOCK, 1, 0);
                add(parts, -1, 0, 0, Material.BLAST_FURNACE); add(parts, 1, 0, 0, Material.BLAST_FURNACE);
                add(parts, 0, 0, -1, Material.ANVIL); add(parts, 0, 0, 1, Material.SMOKER);
                add(parts, -1, 1, -1, Material.IRON_BARS); add(parts, 1, 1, -1, Material.IRON_BARS);
                add(parts, 0, 1, -1, Material.LAVA_CAULDRON); add(parts, 0, 2, -1, Material.COPPER_BLOCK);
                add(parts, -1, 1, 1, Material.LIGHTNING_ROD, BlockFace.UP);
                add(parts, 1, 1, 1, Material.LIGHTNING_ROD, BlockFace.UP);
            }
            case "ACE_COMPONENT_FABRICATOR" -> {
                corners(parts, Material.IRON_BLOCK, 2, 0);
                add(parts, -1, 0, 0, Material.PISTON); add(parts, 1, 0, 0, Material.PISTON);
                add(parts, 0, 0, -1, Material.DISPENSER); add(parts, 0, 0, 1, Material.OBSERVER);
                add(parts, -2, 1, 0, Material.COPPER_BLOCK); add(parts, 2, 1, 0, Material.COPPER_BLOCK);
                add(parts, 0, 1, -2, Material.IRON_BARS); add(parts, 0, 1, 2, Material.IRON_BARS);
                add(parts, 0, 2, 0, Material.PISTON, BlockFace.UP);
            }
            case "ACE_ELECTRONICS_FABRICATOR" -> {
                corners(parts, Material.COPPER_BLOCK, 1, 0);
                add(parts, -1, 0, 0, Material.REDSTONE_LAMP); add(parts, 1, 0, 0, Material.REDSTONE_LAMP);
                add(parts, 0, 0, -1, Material.COMPARATOR); add(parts, 0, 0, 1, Material.REPEATER);
                add(parts, -1, 1, -1, Material.LIGHT_BLUE_STAINED_GLASS);
                add(parts, 1, 1, -1, Material.LIGHT_BLUE_STAINED_GLASS);
                add(parts, -1, 1, 1, Material.LIGHTNING_ROD, BlockFace.UP);
                add(parts, 1, 1, 1, Material.LIGHTNING_ROD, BlockFace.UP);
            }
            case "ACE_CHEMICAL_PROCESSOR" -> {
                corners(parts, Material.COPPER_BLOCK, 1, 0);
                add(parts, -1, 0, 0, Material.CAULDRON); add(parts, 1, 0, 0, Material.CAULDRON);
                add(parts, 0, 0, -1, Material.BREWING_STAND); add(parts, 0, 0, 1, Material.BARREL);
                add(parts, -1, 1, -1, Material.GLASS); add(parts, 1, 1, -1, Material.GLASS);
                add(parts, -1, 1, 1, Material.MAGMA_BLOCK); add(parts, 1, 1, 1, Material.SOUL_LANTERN);
            }
            case "ACE_ENERGY_FABRICATOR" -> {
                corners(parts, Material.COPPER_BLOCK, 2, 0);
                for (int[] p : new int[][]{{-1,0},{1,0},{0,-1},{0,1}}) {
                    add(parts, p[0], 1, p[1], Material.LIGHTNING_ROD, BlockFace.UP);
                }
                add(parts, -2, 1, 0, Material.SEA_LANTERN); add(parts, 2, 1, 0, Material.SEA_LANTERN);
                add(parts, 0, 2, -2, Material.LIGHTNING_ROD, BlockFace.UP);
                add(parts, 0, 2, 2, Material.LIGHTNING_ROD, BlockFace.UP);
            }
            case "ACE_POWER_ASSEMBLER" -> {
                corners(parts, Material.AMETHYST_BLOCK, 1, 0);
                add(parts, -1, 0, 0, Material.COPPER_BLOCK); add(parts, 1, 0, 0, Material.COPPER_BLOCK);
                add(parts, 0, 0, -1, Material.LIGHTNING_ROD, BlockFace.UP);
                add(parts, 0, 0, 1, Material.LIGHTNING_ROD, BlockFace.UP);
                add(parts, -1, 1, -1, Material.REDSTONE_LAMP); add(parts, 1, 1, -1, Material.REDSTONE_LAMP);
                add(parts, -1, 1, 1, Material.REDSTONE_LAMP); add(parts, 1, 1, 1, Material.REDSTONE_LAMP);
                add(parts, 0, 2, 0, Material.AMETHYST_BLOCK);
            }
            case "ACE_TELECOM_FABRICATOR" -> {
                corners(parts, Material.IRON_BLOCK, 2, 0);
                add(parts, 0, 1, -2, Material.LIGHTNING_ROD, BlockFace.UP);
                add(parts, 0, 1, 2, Material.LIGHTNING_ROD, BlockFace.UP);
                add(parts, -2, 1, 0, Material.SEA_LANTERN); add(parts, 2, 1, 0, Material.SEA_LANTERN);
                add(parts, -1, 2, 0, Material.LIGHTNING_ROD, BlockFace.WEST);
                add(parts, 1, 2, 0, Material.LIGHTNING_ROD, BlockFace.EAST);
                add(parts, 0, 2, -1, Material.LIGHTNING_ROD, BlockFace.NORTH);
                add(parts, 0, 2, 1, Material.LIGHTNING_ROD, BlockFace.SOUTH);
            }
            case "ACE_COMPUTER_ASSEMBLER" -> {
                corners(parts, Material.POLISHED_BLACKSTONE, 1, 0);
                add(parts, -1, 0, 0, Material.OBSERVER); add(parts, 1, 0, 0, Material.OBSERVER);
                add(parts, 0, 0, -1, Material.COMPARATOR); add(parts, 0, 0, 1, Material.LECTERN);
                add(parts, -1, 1, -1, Material.SEA_LANTERN); add(parts, 1, 1, -1, Material.SEA_LANTERN);
                add(parts, -1, 1, 1, Material.REDSTONE_LAMP); add(parts, 1, 1, 1, Material.REDSTONE_LAMP);
            }
            case "ACE_MACHINE_ASSEMBLER" -> {
                corners(parts, Material.IRON_BLOCK, 2, 0);
                add(parts, -2, 1, 0, Material.PISTON); add(parts, 2, 1, 0, Material.PISTON);
                add(parts, 0, 1, -2, Material.DISPENSER); add(parts, 0, 1, 2, Material.DROPPER);
                add(parts, -1, 1, -1, Material.HOPPER); add(parts, 1, 1, -1, Material.HOPPER);
                add(parts, -1, 1, 1, Material.COPPER_BLOCK); add(parts, 1, 1, 1, Material.COPPER_BLOCK);
                add(parts, 0, 2, 0, Material.OBSERVER);
            }
            case "ACE_TOOL_WORKSHOP" -> {
                corners(parts, Material.IRON_BLOCK, 1, 0);
                add(parts, -1, 0, 0, Material.ANVIL); add(parts, 1, 0, 0, Material.GRINDSTONE);
                add(parts, 0, 0, -1, Material.SMITHING_TABLE); add(parts, 0, 0, 1, Material.STONECUTTER);
                add(parts, -1, 1, -1, Material.IRON_CHAIN); add(parts, 1, 1, -1, Material.IRON_CHAIN);
                add(parts, -1, 1, 1, Material.COPPER_BLOCK); add(parts, 1, 1, 1, Material.COPPER_BLOCK);
            }
            case "ACE_INFINITY_FORGE" -> {
                corners(parts, Material.CRYING_OBSIDIAN, 2, 0);
                add(parts, -2, 1, 0, Material.AMETHYST_BLOCK); add(parts, 2, 1, 0, Material.AMETHYST_BLOCK);
                add(parts, 0, 1, -2, Material.AMETHYST_BLOCK); add(parts, 0, 1, 2, Material.AMETHYST_BLOCK);
                add(parts, -1, 1, -1, Material.PURPLE_STAINED_GLASS); add(parts, 1, 1, -1, Material.PURPLE_STAINED_GLASS);
                add(parts, -1, 1, 1, Material.PURPLE_STAINED_GLASS); add(parts, 1, 1, 1, Material.PURPLE_STAINED_GLASS);
                add(parts, 0, 2, 0, Material.BEACON);
            }
            case "ACE_BITCOIN_MINER" -> {
                corners(parts, Material.POLISHED_BLACKSTONE, 1, 0);
                add(parts, -1, 0, 0, Material.GOLD_BLOCK); add(parts, 1, 0, 0, Material.GOLD_BLOCK);
                add(parts, 0, 0, -1, Material.HOPPER); add(parts, 0, 0, 1, Material.HOPPER);
                add(parts, -1, 1, -1, Material.OBSERVER); add(parts, 1, 1, -1, Material.OBSERVER);
                add(parts, -1, 1, 1, Material.REDSTONE_LAMP); add(parts, 1, 1, 1, Material.REDSTONE_LAMP);
                add(parts, 0, 2, 0, Material.LIGHTNING_ROD, BlockFace.UP);
                add(parts, 0, 3, 0, Material.SEA_LANTERN);
            }
            case "ACE_COMPONENT_RECYCLER" -> {
                corners(parts, Material.IRON_BLOCK, 1, 0);
                add(parts, -1, 0, 0, Material.HOPPER); add(parts, 1, 0, 0, Material.HOPPER);
                add(parts, 0, 0, -1, Material.CHEST); add(parts, 0, 0, 1, Material.BARREL);
                add(parts, -1, 1, -1, Material.IRON_BARS); add(parts, 1, 1, -1, Material.IRON_BARS);
            }
            case "ACE_FREEZER_IV" -> {
                corners(parts, Material.PACKED_ICE, 1, 0);
                add(parts, -1, 0, 0, Material.BLUE_ICE); add(parts, 1, 0, 0, Material.BLUE_ICE);
                add(parts, 0, 0, -1, Material.PACKED_ICE); add(parts, 0, 0, 1, Material.PACKED_ICE);
                add(parts, -1, 1, -1, Material.LIGHT_BLUE_STAINED_GLASS);
                add(parts, 1, 1, -1, Material.LIGHT_BLUE_STAINED_GLASS);
                add(parts, -1, 1, 1, Material.LIGHT_BLUE_STAINED_GLASS);
                add(parts, 1, 1, 1, Material.LIGHT_BLUE_STAINED_GLASS);
                add(parts, 0, 2, 0, Material.SEA_LANTERN);
            }
            default -> {
                // Safe industrial fallback for future machines added to machines.yml.
                corners(parts, Material.IRON_BLOCK, 1, 0);
                add(parts, -1, 0, 0, Material.HOPPER); add(parts, 1, 0, 0, Material.HOPPER);
                add(parts, 0, 0, -1, Material.IRON_BARS); add(parts, 0, 0, 1, Material.IRON_BARS);
                add(parts, 0, 1, 0, Material.COPPER_BLOCK);
            }
        }
        return List.copyOf(parts.values());
    }

    private static void corners(Map<String, Part> parts, Material material, int radius, int y) {
        for (int x : new int[]{-radius, radius}) {
            for (int z : new int[]{-radius, radius}) {
                add(parts, x, y, z, material);
            }
        }
    }

    private static void add(Map<String, Part> parts, int x, int y, int z, Material material) {
        add(parts, x, y, z, material, null);
    }

    private static void add(Map<String, Part> parts, int x, int y, int z, Material material, BlockFace facing) {
        if (x == 0 && y == 0 && z == 0) return; // the Slimefun machine base occupies this position
        parts.putIfAbsent(x + "," + y + "," + z, new Part(x, y, z, material, facing));
    }
}
