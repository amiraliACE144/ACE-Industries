package com.aceindustries.catalog;

import com.aceindustries.ACEIndustries;
import com.aceindustries.machines.ACEProductionMachine;
import com.aceindustries.machines.ACEMultiblockBuilder;
import com.aceindustries.machines.ACETelecomAntenna;
import io.github.thebusybiscuit.slimefun5.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun5.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun5.implementation.SlimefunItems;
import io.github.thebusybiscuit.slimefun5.api.researches.Research;
import io.github.thebusybiscuit.slimefun5.libraries.keys.NamespacedKey;
import io.github.thebusybiscuit.slimefun5.utils.HeadTexture;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.AContainer;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.logging.Level;

/**
 * Loads the data-driven ACE catalog, registers its production machines,
 * and connects every catalog output to a real machine recipe and a downstream use.
 */
public final class ACEBulkCatalog {

    private static final String RECOVERED_ID = "ACE_RECOVERED_COMPONENTS";

    private final ACEIndustries plugin;
    private final Map<String, ItemGroup> groups;
    private final AContainer alloyProcessor;
    private final SlimefunItemStack alloyProcessorStack;
    private final RecipeType alloyProcessorRecipeType;
    private final List<SlimefunItem> supplementalItems;
    private final ACEMultiblockBuilder multiblockBuilder;
    private final Map<String, SlimefunItemStack> existingStacks;
    private final Map<String, SlimefunItemStack> catalogStacks = new LinkedHashMap<>();
    private final Map<String, SlimefunItem> catalogItems = new LinkedHashMap<>();
    private final Map<String, AContainer> machines = new LinkedHashMap<>();
    private final Map<String, SlimefunItemStack> machineStacks = new LinkedHashMap<>();
    private final Map<String, RecipeType> machineRecipeTypes = new LinkedHashMap<>();
    private final Map<String, List<SlimefunItem>> byCategory = new LinkedHashMap<>();
    private SlimefunItemStack recoveredComponents;
    private SlimefunItem recoveredComponentsItem;
    private int productionRecipes;
    private int recyclingRecipes;

    public ACEBulkCatalog(
            ACEIndustries plugin,
            Map<String, ItemGroup> groups,
            AContainer alloyProcessor,
            Map<String, SlimefunItemStack> existingStacks,
            SlimefunItemStack alloyProcessorStack,
            RecipeType alloyProcessorRecipeType,
            List<SlimefunItem> supplementalItems,
            ACEMultiblockBuilder multiblockBuilder
    ) {
        this.plugin = plugin;
        this.groups = groups;
        this.alloyProcessor = alloyProcessor;
        this.existingStacks = existingStacks;
        this.alloyProcessorStack = alloyProcessorStack;
        this.alloyProcessorRecipeType = alloyProcessorRecipeType;
        this.supplementalItems = List.copyOf(supplementalItems);
        this.multiblockBuilder = multiblockBuilder;
    }

    public void register() {
        YamlConfiguration catalog = loadResource("catalog.yml");
        YamlConfiguration machineConfig = loadResource("machines.yml");

        validateCatalog(catalog, machineConfig);
        registerCatalogItems(catalog);
        registerRecoveredComponents();
        registerProductionMachines(machineConfig);
        registerMachineRecipeTypes();
        registerCatalogGuideRecipes(catalog);
        registerProductionRecipes(catalog);
        registerRecyclingRecipes();

        // Guide entries are only registered after every output has its real two-input recipe metadata.
        // Attach physical machine structures before Slimefun registration so placement handlers are active.
        for (Map.Entry<String, AContainer> entry : machines.entrySet()) {
            multiblockBuilder.attach(entry.getValue(), entry.getKey());
        }
        registerPendingMachines();
        for (SlimefunItem item : catalogItems.values()) {
            item.register(plugin);
        }
        recoveredComponentsItem.register(plugin);
        for (SlimefunItem item : supplementalItems) {
            item.register(plugin);
        }

        plugin.getLogger().info("ACE catalog registered: " + catalogItems.size()
                + " catalog items, " + machines.size() + " production machines, "
                + productionRecipes + " production recipes, " + recyclingRecipes + " recycling recipes.");
    }

    public SlimefunItemStack getStack(String id) {
        SlimefunItemStack item = catalogStacks.get(id);
        if (item == null) {
            item = existingStacks.get(id);
        }
        return item;
    }

    public int getCatalogItemCount() {
        return catalogItems.size();
    }

    public int getMachineCount() {
        return machines.size();
    }

    public int getProductionRecipeCount() {
        return productionRecipes;
    }

    public int getRecyclingRecipeCount() {
        return recyclingRecipes;
    }

    /** Reapplies Resource Pack models and the custom display font after translation baking. */
    public void applyFinalPresentation() {
        for (SlimefunItemStack stack : catalogStacks.values()) {
            ACEItemModels.apply(plugin, stack);
        }
        if (recoveredComponents != null) {
            ACEItemModels.apply(plugin, recoveredComponents);
        }
        for (SlimefunItemStack stack : machineStacks.values()) {
            ACEItemModels.apply(plugin, stack);
        }
    }

    private YamlConfiguration loadResource(String name) {
        File file = new File(plugin.getDataFolder(), name);
        if (!file.exists()) {
            plugin.saveResource(name, false);
        }

        YamlConfiguration current = YamlConfiguration.loadConfiguration(file);
        if ("catalog.yml".equals(name) || "machines.yml".equals(name)) {
            try (java.io.InputStream bundledStream = plugin.getResource(name)) {
                if (bundledStream != null) {
                    YamlConfiguration bundled = YamlConfiguration.loadConfiguration(
                            new java.io.InputStreamReader(bundledStream, java.nio.charset.StandardCharsets.UTF_8));
                    int bundledVersion = bundled.getInt("metadata.version", 0);
                    int currentVersion = current.getInt("metadata.version", 0);
                    if (bundledVersion > currentVersion) {
                        File backupFolder = new File(plugin.getDataFolder(), "config-backups");
                        if (!backupFolder.exists() && !backupFolder.mkdirs()) {
                            throw new IllegalStateException("Could not create ACE config backup folder.");
                        }
                        File backup = new File(backupFolder, name + ".v" + currentVersion + "-" + System.currentTimeMillis() + ".bak");
                        java.nio.file.Files.copy(file.toPath(), backup.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        try (java.io.InputStream replacement = plugin.getResource(name)) {
                            if (replacement == null) {
                                throw new IllegalStateException("Missing bundled resource: " + name);
                            }
                            java.nio.file.Files.copy(replacement, file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        }
                        current = YamlConfiguration.loadConfiguration(file);
                        plugin.getLogger().info("Migrated " + name + " to data version " + bundledVersion
                                + " (previous file backed up to " + backup.getName() + ").");
                    }
                }
            } catch (java.io.IOException exception) {
                throw new IllegalStateException("Could not migrate ACE resource " + name, exception);
            }
        }
        return current;
    }

    private void validateCatalog(YamlConfiguration catalog, YamlConfiguration machineConfig) {
        List<Map<?, ?>> definitions = catalog.getMapList("items");
        int expectedItems = catalog.getInt("metadata.expected_items", 646);
        if (definitions.size() != expectedItems) {
            throw new IllegalStateException("Expected " + expectedItems + " catalog entries, found " + definitions.size());
        }

        Set<String> ids = new HashSet<>();
        for (Map<?, ?> row : definitions) {
            String id = string(row, "id");
            if (!id.startsWith("ACE_") || !ids.add(id)) {
                throw new IllegalStateException("Invalid or duplicate ACE catalog ID: " + id);
            }
            if (!groups.containsKey(string(row, "category"))) {
                throw new IllegalStateException("Missing Guide category: " + string(row, "category"));
            }
            material(string(row, "material"));
        }

        Set<String> machineIds = new HashSet<>();
        for (Map<?, ?> row : machineConfig.getMapList("machines")) {
            machineIds.add(string(row, "id"));
            material(string(row, "progress"));
            if (number(row, "capacity") < 1 || number(row, "speed") < 1 || number(row, "energy") < 1) {
                throw new IllegalStateException("Invalid machine stats for " + string(row, "id"));
            }
        }
        Map<?, ?> recycler = machineConfig.getConfigurationSection("recycler") == null
                ? Map.of() : machineConfig.getConfigurationSection("recycler").getValues(false);
        if (!recycler.isEmpty()) {
            machineIds.add(string(recycler, "id"));
            material(string(recycler, "progress"));
            if (number(recycler, "capacity") < 1 || number(recycler, "speed") < 1 || number(recycler, "energy") < 1) {
                throw new IllegalStateException("Invalid recycler machine stats.");
            }
        }
        machineIds.add("ACE_ALLOY_PROCESSOR");

        Set<String> validAceInputs = new HashSet<>(ids);
        validAceInputs.addAll(existingStacks.keySet());
        Set<String> recipeSignatures = new HashSet<>();
        Map<String, Map<?, ?>> definitionsById = new LinkedHashMap<>();
        for (Map<?, ?> row : definitions) {
            definitionsById.put(string(row, "id"), row);
        }
        Map<String, List<String>> dependencies = new LinkedHashMap<>();

        for (Map<?, ?> row : definitions) {
            String id = string(row, "id");
            String machineId = string(row, "machine");
            if (!machineIds.contains(machineId)) {
                throw new IllegalStateException("Unknown production machine " + machineId + " for " + id);
            }

            String input1 = string(row, "input1");
            String input2 = string(row, "input2");
            for (String input : List.of(input1, input2)) {
                if (input.startsWith("ACE:") && !validAceInputs.contains(input.substring(4))) {
                    throw new IllegalStateException("Unknown ACE input " + input + " for " + id);
                }
                if (input.startsWith("MAT:")) material(input.substring(4));
                if (input.startsWith("SF:")) slimefunInput(input.substring(3));
                if (!input.startsWith("ACE:") && !input.startsWith("MAT:") && !input.startsWith("SF:")) {
                    throw new IllegalStateException("Invalid recipe input " + input + " for " + id);
                }
            }

            if (number(row, "ticks") < 1 || number(row, "amount") < 1
                    || number(row, "input1_amount") < 1 || number(row, "input2_amount") < 1) {
                throw new IllegalStateException("Invalid recipe amounts or processing time for " + id);
            }

            String signature = machineId + "|" + input1 + "|" + number(row, "input1_amount")
                    + "|" + input2 + "|" + number(row, "input2_amount");
            if (!recipeSignatures.add(signature)) {
                throw new IllegalStateException("Recipe input collision in " + machineId + " for " + id
                        + ". Every output in an AContainer must have a unique two-input signature.");
            }

            List<String> aceDependencies = new ArrayList<>(2);
            if (input1.startsWith("ACE:")) aceDependencies.add(input1.substring(4));
            if (input2.startsWith("ACE:")) aceDependencies.add(input2.substring(4));
            dependencies.put(id, aceDependencies);

            String consumerMachine = string(row, "consumer_machine");
            if ("NEXT_STAGE".equals(consumerMachine)) {
                String consumer = string(row, "consumer");
                if (!consumer.startsWith("ACE:") || !ids.contains(consumer.substring(4))) {
                    throw new IllegalStateException("Missing downstream ACE consumer for " + id);
                }
                Map<?, ?> downstream = definitionsById.get(consumer.substring(4));
                if (downstream == null || (!("ACE:" + id).equals(downstream.get("input1"))
                        && !("ACE:" + id).equals(downstream.get("input2")))) {
                    throw new IllegalStateException("NEXT_STAGE link for " + id
                            + " does not match the actual inputs of " + consumer + ".");
                }
            } else if (!machineIds.contains(consumerMachine)) {
                throw new IllegalStateException("Unknown consumer machine " + consumerMachine + " for " + id);
            }
        }

        // Include the three Java-defined Alloy Processor recipes in the same collision check.
        List<String> supplementalAlloySignatures = List.of(
                "ACE_ALLOY_PROCESSOR|SF:STEEL_INGOT|3|SF:CARBON|2",
                "ACE_ALLOY_PROCESSOR|SF:REINFORCED_ALLOY_INGOT|2|SF:REDSTONE_ALLOY|3",
                "ACE_ALLOY_PROCESSOR|SF:ALUMINUM_INGOT|3|SF:FERROSILICON|2"
        );
        for (String signature : supplementalAlloySignatures) {
            if (!recipeSignatures.add(signature)) {
                throw new IllegalStateException("A catalog recipe collides with a supplemental Alloy Processor recipe: " + signature);
            }
        }

        Set<String> visiting = new HashSet<>();
        Set<String> visited = new HashSet<>();
        for (String id : dependencies.keySet()) {
            validateAcyclicDependency(id, dependencies, visiting, visited);
        }
    }

    private static void validateAcyclicDependency(
            String id,
            Map<String, List<String>> dependencies,
            Set<String> visiting,
            Set<String> visited
    ) {
        if (visited.contains(id)) return;
        if (!visiting.add(id)) {
            throw new IllegalStateException("Circular ACE recipe dependency detected at " + id);
        }
        for (String dependency : dependencies.getOrDefault(id, List.of())) {
            if (dependencies.containsKey(dependency)) {
                validateAcyclicDependency(dependency, dependencies, visiting, visited);
            }
        }
        visiting.remove(id);
        visited.add(id);
    }

    private void registerCatalogItems(YamlConfiguration catalog) {
        List<Map<?, ?>> definitions = catalog.getMapList("items");
        int expectedItems = catalog.getInt("metadata.expected_items", 646);
        if (definitions.size() != expectedItems) {
            throw new IllegalStateException("Expected " + expectedItems + " catalog entries, found " + definitions.size());
        }

        for (Map<?, ?> row : definitions) {
            String id = string(row, "id");
            String name = visibleName(string(row, "name"));
            String category = string(row, "category");
            String family = string(row, "family");
            String tier = string(row, "tier");
            String role = string(row, "role");
            String color = string(row, "color");
            Material material = material(string(row, "material"));
            ItemGroup group = groups.get(category);
            if (group == null) {
                throw new IllegalStateException("No ACE Guide group for catalog category: " + category);
            }
            if (catalogStacks.containsKey(id) || SlimefunItem.getOptionalById(id).isPresent()) {
                throw new IllegalStateException("Duplicate Slimefun item ID: " + id);
            }

            String producerName = visibleName(string(row, "machine").replace('_', ' '));
            SlimefunItemStack stack;
            SlimefunItem item;
            if (isDeployableStructure(id)) {
                String textureKey = structureTextureKey(id);
                String texture = plugin.getConfiguredHeadTexture(textureKey);
                String display = color + "&l" + name;
                HeadTexture fallback = structureFallback(id);
                int height = structureExpectedHeight(id);
                String[] structureLore = {
                        "&7&oA deployable, owner-protected communication structure.",
                        "&ePlacement: &fAutomatically builds its complete tower/dish.",
                        "&eBuild height: &f" + height + " blocks",
                        "&eDismantle: &fBreak the Head base as the owner."
                };
                if (texture != null && !texture.isBlank()) {
                    try {
                        stack = new SlimefunItemStack(id, texture.trim(), display, structureLore);
                    } catch (IllegalArgumentException exception) {
                        plugin.getLogger().warning("Invalid custom structure Head texture for " + id + "; using built-in fallback.");
                        stack = new SlimefunItemStack(id, fallback, display, structureLore);
                    }
                } else {
                    stack = new SlimefunItemStack(id, fallback, display, structureLore);
                }
                item = new ACETelecomAntenna(plugin, group, stack, id);
            } else {
                stack = new SlimefunItemStack(
                        id,
                        material,
                        color + "&l" + name,
                        "&7&o" + category,
                        "&7" + role,
                        "&8Family: " + family,
                        "&eTier: &f" + tier,
                        "&8Produced by: " + producerName
                );
                item = new SlimefunItem(group, stack, RecipeType.NULL, new ItemStack[0]);
            }
            ACEItemModels.apply(plugin, stack);
            catalogStacks.put(id, stack);
            catalogItems.put(id, item);
            byCategory.computeIfAbsent(category, ignored -> new ArrayList<>()).add(item);
        }
    }

    private void registerRecoveredComponents() {
        ItemGroup group = groups.get("Industrial Machine Modules");
        recoveredComponents = new SlimefunItemStack(
                RECOVERED_ID,
                Material.IRON_NUGGET,
                "&7&lRecovered Components",
                "&7Recovered from recycling advanced industrial components.",
                "&eUsed to assemble and maintain industrial machines."
        );
        ACEItemModels.apply(plugin, recoveredComponents);
        recoveredComponentsItem = new SlimefunItem(group, recoveredComponents, RecipeType.NULL, new ItemStack[0]);
    }

    private void registerProductionMachines(YamlConfiguration machineConfig) {
        machines.put("ACE_ALLOY_PROCESSOR", alloyProcessor);
        machineStacks.put("ACE_ALLOY_PROCESSOR", alloyProcessorStack);
        List<Map<?, ?>> definitions = machineConfig.getMapList("machines");
        for (Map<?, ?> row : definitions) {
            String id = string(row, "id");
            if ("ACE_ALLOY_PROCESSOR".equals(id)) {
                continue;
            }
            registerMachine(row);
        }
        Map<?, ?> recycler = machineConfig.getConfigurationSection("recycler") == null
                ? Map.of()
                : machineConfig.getConfigurationSection("recycler").getValues(false);
        if (!recycler.isEmpty()) {
            registerMachine(recycler);
        }
    }

    private void registerMachine(Map<?, ?> row) {
        String id = string(row, "id");
        String name = string(row, "name");
        String category = string(row, "category");
        ItemGroup group = groups.get(category);
        if (group == null) {
            throw new IllegalStateException("No ACE Guide group for machine category: " + category);
        }

        HeadTexture head;
        try {
            head = HeadTexture.valueOf(string(row, "fallback_head"));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Unknown Slimefun head fallback for " + id, exception);
        }

        String machineDisplayName = machineColor(id) + "&l" + name;
        String[] machineLore = {
                "&7&oIndustrial production machine.",
                "&ePlacement: &fAutomatically assembles its structure.",
                "&eDismantle: &fBreak the main machine block as its owner.",
                "&eEnergy: &f" + number(row, "energy") + " J/SF Tick",
                "&eBuffer: &f" + number(row, "capacity") + " J",
                "&eProcessing speed: &f" + number(row, "speed") + "x"
        };
        String textureKey = row.containsKey("texture_key") ? String.valueOf(row.get("texture_key")) : "";
        String customTexture = plugin.getConfiguredHeadTexture(textureKey);
        SlimefunItemStack stack;
        if (customTexture != null && !customTexture.isBlank()) {
            try {
                stack = new SlimefunItemStack(id, customTexture.trim(), machineDisplayName, machineLore);
            } catch (IllegalArgumentException exception) {
                plugin.getLogger().warning("Invalid custom Head texture for " + id + "; using built-in fallback.");
                stack = new SlimefunItemStack(id, head, machineDisplayName, machineLore);
            }
        } else {
            if (!textureKey.isBlank()) {
                plugin.getLogger().info("No external Head skin configured for " + id + "; the ACE Resource Pack supplies the inventory icon and the assembler builds its world structure.");
            }
            stack = new SlimefunItemStack(id, head, machineDisplayName, machineLore);
        }
        ACEItemModels.apply(plugin, stack);

        ItemStack[] craftingRecipe = machineCraftingRecipe(id);
        ACEProductionMachine machine = new ACEProductionMachine(
                group,
                stack,
                id,
                craftingRecipe,
                number(row, "capacity"),
                number(row, "energy"),
                number(row, "speed")
        );
        machines.put(id, machine);
        machineStacks.put(id, stack);
    }

    /** Each machine is assembled from functional ACE subassemblies and verified Slimefun parts. */
    private ItemStack[] machineCraftingRecipe(String id) {
        if ("ACE_BITCOIN_MINER".equals(id)) {
            String[] components = {
                    "ACE_MINING_RIG_FRAME", "ACE_ASIC_CHIP", "ACE_MINING_POWER_SUPPLY",
                    "ACE_MINING_COOLING_ASSEMBLY", "ACE_HASHING_PROCESSOR", "ACE_MINING_NETWORK_ADAPTER",
                    "ACE_MINING_BOARD", "ACE_ADVANCED_CIRCUIT_BOARD", "ACE_QUANTUM_ENERGY_CAPACITOR"
            };
            ItemStack[] recipe = new ItemStack[9];
            for (int slot = 0; slot < components.length; slot++) {
                SlimefunItemStack component = catalogStacks.get(components[slot]);
                if (component == null) {
                    throw new IllegalStateException("Missing Bitcoin Miner crafting component: " + components[slot]);
                }
                recipe[slot] = component.item().clone();
            }
            return recipe;
        }

        return switch (id) {
            // Bootstrap tier: made from vanilla infrastructure plus real Slimefun steel/carbon.
            case "ACE_ORE_REFINERY" -> recipeFromRefs(
                    "MAT:IRON_INGOT", "SF:STEEL_INGOT", "MAT:IRON_INGOT",
                    "MAT:IRON_BARS", "MAT:BLAST_FURNACE", "MAT:IRON_BARS",
                    "SF:CARBON", "MAT:COAL_BLOCK", "SF:CARBON"
            );
            case "ACE_COMPONENT_RECYCLER" -> recipeFromRefs(
                    "MAT:IRON_INGOT", "MAT:CHEST", "MAT:IRON_INGOT",
                    "MAT:HOPPER", "SF:STEEL_INGOT", "MAT:HOPPER",
                    "MAT:IRON_INGOT", "MAT:CHEST", "MAT:IRON_INGOT"
            );
            case "ACE_COMPONENT_FABRICATOR" -> recipeFromRefs(
                    "ACE:ACE_INDUSTRIAL_STEEL_PLATE", "ACE:ACE_CONDUCTIVE_ALLOY_INGOT", "SF:STEEL_INGOT",
                    "MAT:PISTON", "MAT:BLAST_FURNACE", "MAT:PISTON",
                    "ACE:ACE_ALLOY_BLANK", "SF:REDSTONE_ALLOY", "ACE:ACE_INDUSTRIAL_STEEL_PLATE"
            );
            case "ACE_ELECTRONICS_FABRICATOR" -> recipeFromRefs(
                    "ACE:ACE_CONDUCTIVE_ALLOY_PLATE", "SF:SILICON", "ACE:ACE_THERMAL_ALLOY_PLATE",
                    "SF:ADVANCED_CIRCUIT_BOARD", "MAT:COMPARATOR", "SF:ADVANCED_CIRCUIT_BOARD",
                    "ACE:ACE_CONDUCTIVE_ALLOY_INGOT", "SF:REDSTONE_ALLOY", "ACE:ACE_ALLOY_BLANK"
            );
            case "ACE_CHEMICAL_PROCESSOR" -> recipeFromRefs(
                    "ACE:ACE_COPPER_PURIFIED_DUST", "MAT:GLASS_BOTTLE", "ACE:ACE_THERMAL_ALLOY_PLATE",
                    "MAT:BREWING_STAND", "MAT:CAULDRON", "MAT:BLAZE_POWDER",
                    "SF:CARBON", "MAT:MAGMA_CREAM", "ACE:ACE_ALLOY_BLANK"
            );
            case "ACE_ENERGY_FABRICATOR" -> recipeFromRefs(
                    "ACE:ACE_THERMAL_ALLOY_PLATE", "ACE:ACE_STANDARD_ROTOR", "ACE:ACE_STANDARD_BEARING",
                    "SF:REDSTONE_ALLOY", "MAT:LIGHTNING_ROD", "ACE:ACE_CONDUCTIVE_ALLOY_PLATE",
                    "ACE:ACE_STANDARD_DRIVE_SHAFT", "ACE:ACE_BASIC_CIRCUIT_BOARD", "ACE:ACE_THERMAL_ALLOY_INGOT"
            );
            case "ACE_POWER_ASSEMBLER" -> recipeFromRefs(
                    "ACE:ACE_CONDUCTIVE_ALLOY_DENSE_BILLET", "ACE:ACE_ADVANCED_CAPACITOR", "ACE:ACE_ADVANCED_CIRCUIT_BOARD",
                    "ACE:ACE_QUANTUM_CAPACITOR", "MAT:LIGHTNING_ROD", "ACE:ACE_ADVANCED_TRANSISTOR",
                    "ACE:ACE_CONDUCTIVE_ALLOY_PLATE", "ACE:ACE_INDUSTRIAL_CAPACITOR", "ACE:ACE_ALLOY_BLANK"
            );
            case "ACE_TELECOM_FABRICATOR" -> recipeFromRefs(
                    "ACE:ACE_ADVANCED_CIRCUIT_BOARD", "ACE:ACE_STANDARD_ROTOR", "SF:REDSTONE_ALLOY",
                    "MAT:ENDER_EYE", "ACE:ACE_QUANTUM_CIRCUIT_BOARD", "MAT:ENDER_PEARL",
                    "ACE:ACE_CONDUCTIVE_ALLOY_PLATE", "SF:SILICON", "ACE:ACE_ALLOY_BLANK"
            );
            case "ACE_COMPUTER_ASSEMBLER" -> recipeFromRefs(
                    "ACE:ACE_ADVANCED_CIRCUIT_BOARD", "ACE:ACE_QUANTUM_CIRCUIT_BOARD", "ACE:ACE_ADVANCED_CAPACITOR",
                    "ACE:ACE_ADVANCED_MICROPROCESSOR", "MAT:COMPARATOR", "ACE:ACE_ADVANCED_MEMORY_MODULE",
                    "ACE:ACE_CONDUCTIVE_ALLOY_PLATE", "SF:SILICON", "ACE:ACE_ALLOY_BLANK"
            );
            case "ACE_MACHINE_ASSEMBLER" -> recipeFromRefs(
                    "ACE:ACE_INDUSTRIAL_STEEL_DENSE_BILLET", "ACE:ACE_PRECISION_GEAR", "ACE:ACE_REINFORCED_PISTON",
                    "ACE:ACE_QUANTUM_CIRCUIT_BOARD", "MAT:PISTON", "ACE:ACE_PRECISION_BEARING",
                    "ACE:ACE_CONDUCTIVE_ALLOY_DENSE_BILLET", "ACE:ACE_ADVANCED_DRIVE_SHAFT", "ACE:ACE_ALLOY_BLANK"
            );
            case "ACE_TOOL_WORKSHOP" -> recipeFromRefs(
                    "ACE:ACE_PRECISION_GEAR", "ACE:ACE_ADVANCED_DRIVE_SHAFT", "SF:STEEL_INGOT",
                    "ACE:ACE_REINFORCED_PISTON", "MAT:ANVIL", "ACE:ACE_PRECISION_BEARING",
                    "ACE:ACE_INDUSTRIAL_STEEL_PLATE", "SF:REDSTONE_ALLOY", "MAT:GRINDSTONE"
            );
            case "ACE_INFINITY_FORGE" -> recipeFromRefs(
                    "ACE:ACE_QUANTUM_PROCESSOR_INFINITY", "ACE:ACE_INFINITY_CIRCUIT_BOARD", "ACE:ACE_INFINITY_ENERGY_CAPACITOR",
                    "ACE:ACE_QUANTUM_ALLOY_DENSE_BILLET", "MAT:BEACON", "ACE:ACE_QUANTUM_MICROPROCESSOR",
                    "SF:REINFORCED_ALLOY_INGOT", "MAT:NETHER_STAR", "MAT:END_CRYSTAL"
            );
            default -> throw new IllegalStateException("No machine crafting pattern was designed for " + id);
        };
    }

    /** Converts a 3x3 pattern of MAT, SF and ACE references into real recipe stacks. */
    private ItemStack[] recipeFromRefs(String... references) {
        if (references.length != 9) {
            throw new IllegalArgumentException("Machine crafting patterns must contain exactly nine slots.");
        }
        ItemStack[] recipe = new ItemStack[9];
        for (int slot = 0; slot < references.length; slot++) {
            String reference = references[slot];
            if (reference != null && !reference.isBlank()) {
                recipe[slot] = resolveInput(reference);
            }
        }
        return recipe;
    }

    /** Returns a 3x3 machine recipe with the recycler's recovered core in the center. */
    private ItemStack[] corePattern(
            Material topLeft, Material topMiddle, Material topRight,
            Material middleLeft, Material middleRight, Material bottomLeft, Material bottomMiddle
    ) {
        ItemStack[] recipe = new ItemStack[9];
        recipe[0] = new ItemStack(topLeft);
        recipe[1] = new ItemStack(topMiddle);
        recipe[2] = new ItemStack(topRight);
        recipe[3] = new ItemStack(middleLeft);
        recipe[4] = recoveredComponents.item().clone();
        recipe[5] = new ItemStack(middleRight);
        recipe[6] = new ItemStack(bottomLeft);
        recipe[7] = new ItemStack(bottomMiddle);
        recipe[8] = new ItemStack(Material.IRON_INGOT);
        return recipe;
    }

    private Material machineMarker(String id) {
        return switch (id) {
            case "ACE_COMPONENT_FABRICATOR" -> Material.PISTON;
            case "ACE_ELECTRONICS_FABRICATOR" -> Material.REDSTONE_BLOCK;
            case "ACE_CHEMICAL_PROCESSOR" -> Material.BLAZE_POWDER;
            case "ACE_ENERGY_FABRICATOR" -> Material.LIGHTNING_ROD;
            case "ACE_POWER_ASSEMBLER" -> Material.AMETHYST_BLOCK;
            case "ACE_TELECOM_FABRICATOR" -> Material.ENDER_EYE;
            case "ACE_COMPUTER_ASSEMBLER" -> Material.COMPARATOR;
            case "ACE_MACHINE_ASSEMBLER" -> Material.OBSERVER;
            case "ACE_TOOL_WORKSHOP" -> Material.ANVIL;
            case "ACE_INFINITY_FORGE" -> Material.NETHER_STAR;
            default -> Material.IRON_BLOCK;
        };
    }

    private String machineColor(String id) {
        if (id.contains("INFINITY")) return "&5";
        if (id.contains("TELECOM") || id.contains("COMPUTER")) return "&b";
        if (id.contains("ENERGY") || id.contains("POWER")) return "&e";
        if (id.contains("CHEMICAL")) return "&c";
        return "&6";
    }

    /**
     * AContainer can execute two-input recipes, but its getDisplayRecipes() deliberately skips them.
     * These RecipeTypes are guide-only: the actual production still runs in the matching AContainer.
     */
    private void registerMachineRecipeTypes() {
        for (Map.Entry<String, AContainer> entry : machines.entrySet()) {
            String machineId = entry.getKey();
            SlimefunItemStack machineStack = machineStacks.get(machineId);
            if (machineStack == null) {
                throw new IllegalStateException("Missing Guide icon for production machine " + machineId);
            }
            RecipeType type;
            if ("ACE_ALLOY_PROCESSOR".equals(machineId)) {
                type = alloyProcessorRecipeType;
            } else {
                String key = "machine_" + machineId.toLowerCase(Locale.ROOT);
                type = new RecipeType(new NamespacedKey(plugin, key), machineStack,
                        "&a&oProduced by " + visibleName(machineId));
            }
            machineRecipeTypes.put(machineId, type);
        }
    }

    /** Adds a truthful 3x3 recipe preview to every catalog output without changing machine inputs. */
    private void registerCatalogGuideRecipes(YamlConfiguration catalog) {
        for (Map<?, ?> row : catalog.getMapList("items")) {
            String outputId = string(row, "id");
            String machineId = string(row, "machine");
            SlimefunItem item = catalogItems.get(outputId);
            RecipeType type = machineRecipeTypes.get(machineId);
            if (item == null || type == null) {
                throw new IllegalStateException("Cannot attach Guide recipe to " + outputId + " (machine " + machineId + ")");
            }

            ItemStack first = resolveInput(string(row, "input1")).clone();
            first.setAmount(number(row, "input1_amount"));
            ItemStack second = resolveInput(string(row, "input2")).clone();
            second.setAmount(number(row, "input2_amount"));

            ItemStack[] guideRecipe = new ItemStack[9];
            guideRecipe[3] = first;
            guideRecipe[5] = second;
            ItemStack output = catalogStacks.get(outputId).item().clone();
            output.setAmount(number(row, "amount"));

            item.setRecipeType(type);
            item.setRecipe(guideRecipe);
            item.setRecipeOutput(output);
        }
    }

    private void registerProductionRecipes(YamlConfiguration catalog) {
        List<Map<?, ?>> definitions = catalog.getMapList("items");
        for (Map<?, ?> row : definitions) {
            String outputId = string(row, "id");
            String machineId = string(row, "machine");
            AContainer machine = machines.get(machineId);
            SlimefunItemStack output = catalogStacks.get(outputId);
            if (machine == null || output == null) {
                throw new IllegalStateException("Missing machine/output while registering recipe for " + outputId);
            }

            ItemStack input1 = resolveInput(string(row, "input1")).clone();
            ItemStack input2 = resolveInput(string(row, "input2")).clone();
            input1.setAmount(number(row, "input1_amount"));
            input2.setAmount(number(row, "input2_amount"));
            ItemStack result = output.item().clone();
            result.setAmount(number(row, "amount"));
            machine.registerRecipe(
                    number(row, "ticks"),
                    new ItemStack[]{input1, input2},
                    new ItemStack[]{result}
            );
            productionRecipes++;
        }
    }

    private void registerRecyclingRecipes() {
        AContainer recycler = machines.get("ACE_COMPONENT_RECYCLER");
        if (recycler == null) {
            throw new IllegalStateException("ACE Component Recycler was not registered.");
        }

        YamlConfiguration catalog = loadResource("catalog.yml");
        for (Map<?, ?> row : catalog.getMapList("items")) {
            if (!"ACE_COMPONENT_RECYCLER".equals(string(row, "consumer_machine"))) {
                continue;
            }
            SlimefunItemStack input = catalogStacks.get(string(row, "id"));
            recycler.registerRecipe(100, new ItemStack[]{input.item().clone()}, new ItemStack[]{recoveredComponents.item().clone()});
            recyclingRecipes++;
        }

        SlimefunItemStack representativeInput = catalogStacks.get("ACE_STANDARD_GEAR");
        if (representativeInput == null) {
            throw new IllegalStateException("Missing representative Component Recycler Guide input.");
        }
        ItemStack[] guideRecipe = new ItemStack[9];
        guideRecipe[4] = representativeInput.item().clone();
        recoveredComponentsItem.setRecipeType(machineRecipeTypes.get("ACE_COMPONENT_RECYCLER"));
        recoveredComponentsItem.setRecipe(guideRecipe);
        recoveredComponentsItem.setRecipeOutput(recoveredComponents.item().clone());
    }

    /**
     * Registers an individual Slimefun research for every ACE item.
     * XP-level cost is derived from the catalog tier, with a small additional cost for
     * later processing stages inside material families. This keeps Guide unlocks granular
     * instead of unlocking an entire category with one research.
     */
    public void registerResearches(SlimefunItem... additionalItems) {
        Map<String, String> tierById = new LinkedHashMap<>();
        YamlConfiguration catalog = loadResource("catalog.yml");
        for (Map<?, ?> row : catalog.getMapList("items")) {
            tierById.put(string(row, "id"), string(row, "tier"));
        }

        // Do not query ItemGroup#getItems() during onEnable. In Slimefun 5.3.3,
        // group contents are not a reliable source until registration has completed.
        // Build the research set from the exact ACE objects created by this addon.
        Map<String, SlimefunItem> unlockableItems = new java.util.TreeMap<>();
        for (Map.Entry<String, SlimefunItem> entry : catalogItems.entrySet()) {
            addResearchCandidate(unlockableItems, entry.getKey(), entry.getValue());
        }
        for (Map.Entry<String, AContainer> entry : machines.entrySet()) {
            addResearchCandidate(unlockableItems, entry.getKey(), entry.getValue());
        }
        if (recoveredComponentsItem != null) {
            addResearchCandidate(unlockableItems, recoveredComponentsItem.getId(), recoveredComponentsItem);
        }
        for (SlimefunItem item : supplementalItems) {
            addResearchCandidate(unlockableItems, item.getId(), item);
        }

        // These four items are registered by ACEIndustries after the bulk catalog:
        // generators, Freezer IV, and the wallet. Resolve them by their stable IDs.
        for (String id : List.of(
                "ACE_WIND_TURBINE",
                "ACE_HYDRO_TURBINE",
                "ACE_FREEZER_IV",
                "ACE_BITCOIN_WALLET"
        )) {
            SlimefunItem item = SlimefunItem.getOptionalById(id)
                    .orElseThrow(() -> new IllegalStateException(
                            "Late-registered ACE item is missing before Research registration: " + id));
            addResearchCandidate(unlockableItems, id, item);
        }

        // Also include any explicitly supplied late items. A duplicate reference to the
        // same object is harmless; a different object with the same ID is rejected.
        if (additionalItems != null) {
            for (SlimefunItem item : additionalItems) {
                if (item != null) {
                    addResearchCandidate(unlockableItems, item.getId(), item);
                }
            }
        }

        if (unlockableItems.size() < catalogItems.size()) {
            throw new IllegalStateException("ACE Research candidates are incomplete: "
                    + unlockableItems.size() + " candidates for " + catalogItems.size() + " catalog items.");
        }

        int researchId = 73000; // 72000-72011 were used by the former category-wide researches.
        int registered = 0;
        int minimumCost = Integer.MAX_VALUE;
        int maximumCost = 0;
        for (Map.Entry<String, SlimefunItem> entry : unlockableItems.entrySet()) {
            String id = entry.getKey();
            String tier = tierById.get(id);
            int cost = researchCost(id, tier);
            Research research = new Research(
                    new NamespacedKey(plugin, "unlock_" + id.toLowerCase(Locale.ROOT)),
                    researchId++,
                    "Industry Research: " + visibleName(id),
                    cost
            );
            research.addItems(entry.getValue());
            research.register();
            registered++;
            minimumCost = Math.min(minimumCost, cost);
            maximumCost = Math.max(maximumCost, cost);
        }

        plugin.getLogger().info("ACE item researches registered: " + registered
                + " individual unlocks; XP-level cost range " + minimumCost + "-" + maximumCost
                + ". Sources: catalog=" + catalogItems.size()
                + ", machines=" + machines.size()
                + ", supplemental=" + supplementalItems.size()
                + ", lateItems=4.");
    }

    private static void addResearchCandidate(Map<String, SlimefunItem> target, String id, SlimefunItem item) {
        if (id == null || id.isBlank() || item == null) {
            throw new IllegalStateException("Cannot create an ACE Research for a null item or empty ID.");
        }
        SlimefunItem previous = target.putIfAbsent(id, item);
        if (previous != null && previous != item) {
            throw new IllegalStateException("Two different ACE items share the Research ID: " + id);
        }
    }

    /** Slimefun Research cost is the number of XP levels spent to unlock this item. */
    private static int researchCost(String id, String tier) {
        int base;
        if (tier != null) {
            base = switch (tier) {
                case "Unrefined" -> 2;
                case "I" -> 3;
                case "Basic" -> 4;
                case "Standard" -> 5;
                case "Filtered" -> 6;
                case "Concentrated" -> 8;
                case "Refined" -> 10;
                case "Industrial" -> 12;
                case "Precision" -> 15;
                case "Reinforced" -> 18;
                case "Advanced" -> 24;
                case "Charged" -> 32;
                case "Stabilized" -> 40;
                case "Quantum" -> 52;
                case "Infinity" -> 75;
                case "Perfected" -> 110;
                case "Fragment" -> 20;
                case "Mk I" -> 8;
                case "Mk II" -> 14;
                case "Mk III" -> 22;
                case "Mk IV" -> 34;
                case "Mk V" -> 50;
                case "Long-Range" -> 26;
                case "Orbital" -> 55;
                default -> 8;
            };
        } else {
            base = switch (id) {
                case "ACE_RECOVERED_COMPONENTS" -> 4;
                case "ACE_ALLOY_BLANK" -> 5;
                case "ACE_CONDUCTIVE_ALLOY", "ACE_THERMAL_ALLOY" -> 10;
                case "ACE_ORE_REFINERY" -> 5;
                case "ACE_COMPONENT_RECYCLER" -> 4;
                case "ACE_ALLOY_PROCESSOR" -> 10;
                case "ACE_COMPONENT_FABRICATOR", "ACE_TOOL_WORKSHOP" -> 14;
                case "ACE_ELECTRONICS_FABRICATOR", "ACE_CHEMICAL_PROCESSOR" -> 18;
                case "ACE_ENERGY_FABRICATOR", "ACE_POWER_ASSEMBLER" -> 22;
                case "ACE_TELECOM_FABRICATOR", "ACE_COMPUTER_ASSEMBLER" -> 26;
                case "ACE_MACHINE_ASSEMBLER" -> 30;
                case "ACE_WIND_TURBINE" -> 12;
                case "ACE_HYDRO_TURBINE" -> 14;
                case "ACE_BITCOIN_WALLET" -> 28;
                case "ACE_BITCOIN_MINER" -> 55;
                case "ACE_INFINITY_FORGE", "ACE_FREEZER_IV" -> 90;
                default -> 12;
            };
        }

        // Later forms in a refinement chain cost more than the first intermediate.
        int stageBonus = 0;
        if (id.contains("DENSE_BILLET")) stageBonus = 9;
        else if (id.contains("PURIFIED_DUST")) stageBonus = 3;
        else if (id.contains("INDUSTRIAL_INGOT")) stageBonus = 4;
        else if (id.contains("CONCENTRATE")) stageBonus = 2;
        else if (id.contains("CRUSHED_ORE")) stageBonus = 1;
        else if (id.endsWith("_ROD")) stageBonus = 7;
        else if (id.endsWith("_PLATE")) stageBonus = 5;
        else if (id.endsWith("_INGOT")) stageBonus = 3;

        return Math.min(120, base + stageBonus);
    }

    private ItemStack resolveInput(String reference) {
        if (reference.startsWith("MAT:")) {
            return new ItemStack(material(reference.substring(4)));
        }
        if (reference.startsWith("SF:")) {
            return slimefunInput(reference.substring(3)).item().clone();
        }
        if (reference.startsWith("ACE:")) {
            String id = reference.substring(4);
            SlimefunItemStack stack = catalogStacks.get(id);
            if (stack == null) {
                stack = existingStacks.get(id);
            }
            if (stack == null) {
                throw new IllegalStateException("Recipe refers to an unknown ACE item: " + id);
            }
            return stack.item().clone();
        }
        throw new IllegalStateException("Unsupported recipe input reference: " + reference);
    }

    /** Strict allow-list for Slimefun 5.3.3 ingredients; avoids accepting a missing/unregistered item ID. */
    private static SlimefunItemStack slimefunInput(String id) {
        SlimefunItemStack result = switch (id) {
            case "STEEL_INGOT" -> SlimefunItems.STEEL_INGOT;
            case "CARBON" -> SlimefunItems.CARBON;
            case "ADVANCED_CIRCUIT_BOARD" -> SlimefunItems.ADVANCED_CIRCUIT_BOARD;
            case "REINFORCED_ALLOY_INGOT" -> SlimefunItems.REINFORCED_ALLOY_INGOT;
            case "ALUMINUM_INGOT" -> SlimefunItems.ALUMINUM_INGOT;
            case "FERROSILICON" -> SlimefunItems.FERROSILICON;
            case "REDSTONE_ALLOY" -> SlimefunItems.REDSTONE_ALLOY;
            case "SILICON" -> SlimefunItems.SILICON;
            default -> throw new IllegalStateException("Unsupported Slimefun 5.3.3 recipe ingredient: " + id);
        };
        if (result == null || result.isEmpty()) {
            throw new IllegalStateException("Slimefun ingredient is unavailable at runtime: " + id);
        }
        return result;
    }

    private static boolean isDeployableStructure(String id) {
        return id.endsWith("_NETWORK_ANTENNA") || id.endsWith("_SATELLITE_DISH")
                || id.endsWith("_MICROWAVE_RELAY");
    }

    private static String structureTextureKey(String id) {
        if ("ACE_BASIC_NETWORK_ANTENNA".equals(id)) return "telecom-antenna";
        return id.toLowerCase(java.util.Locale.ROOT).replace("ace_", "");
    }

    private static HeadTexture structureFallback(String id) {
        if (id.contains("SATELLITE_DISH")) return HeadTexture.GEO_SCANNER;
        if (id.contains("MICROWAVE_RELAY")) return HeadTexture.GPS_CONTROL_PANEL;
        return HeadTexture.GPS_TRANSMITTER;
    }

    private static int structureExpectedHeight(String id) {
        int tier = id.contains("ORBITAL") ? 4 : id.contains("QUANTUM") ? 3
                : id.contains("ADVANCED") ? 2 : id.contains("LONG_RANGE") ? 1 : 0;
        if (id.contains("SATELLITE_DISH")) return 7 + tier * 2;
        if (id.contains("MICROWAVE_RELAY")) return 9 + tier * 2;
        return 8 + tier * 2;
    }

    private void registerPendingMachines() {
        for (AContainer machine : machines.values()) {
            machine.register(plugin);
        }
    }

    private static String string(Map<?, ?> row, String key) {
        Object value = row.get(key);
        if (value == null) {
            throw new IllegalStateException("Missing catalog field: " + key);
        }
        return String.valueOf(value);
    }

    private static int number(Map<?, ?> row, String key) {
        Object value = row.get(key);
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("Missing or invalid numeric field: " + key);
        }
        return number.intValue();
    }

    private static String visibleName(String raw) {
        String value = raw == null ? "" : raw.trim();
        value = value.replaceFirst("(?i)^ACE(?:[_\\s]+)", "");
        return value.replace('_', ' ');
    }

    private static Material material(String name) {
        // Paper 26.1.2 uses IRON_CHAIN; this alias also migrates older persisted catalogs safely.
        String compatibleName = "CHAIN".equals(name) ? "IRON_CHAIN" : name;
        try {
            return Material.valueOf(compatibleName);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Unsupported Minecraft material in ACE catalog: " + name, exception);
        }
    }
}
