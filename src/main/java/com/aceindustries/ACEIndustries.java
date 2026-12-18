package com.aceindustries;

import com.aceindustries.catalog.ACEBulkCatalog;
import com.aceindustries.catalog.ACECatalogGroups;
import com.aceindustries.catalog.ACEItemModels;
import com.aceindustries.machines.ACEHydroTurbine;
import com.aceindustries.machines.ACEMultiblockBuilder;
import com.aceindustries.machines.ACEWindTurbine;
import io.github.thebusybiscuit.slimefun5.api.SlimefunAddon;
import io.github.thebusybiscuit.slimefun5.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun5.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun5.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun5.implementation.SlimefunItems;
import io.github.thebusybiscuit.slimefun5.implementation.items.electric.machines.Freezer;
import io.github.thebusybiscuit.slimefun5.libraries.keys.NamespacedKey;
import io.github.thebusybiscuit.slimefun5.utils.HeadTexture;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.AContainer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/** Main entry point for the integrated ACE Industries content pack. */
public final class ACEIndustries extends JavaPlugin implements SlimefunAddon {

    private final Map<String, SlimefunItemStack> existingStacks = new LinkedHashMap<>();
    private SlimefunItem alloyProcessor;
    private SlimefunItem alloyBlankItem;
    private SlimefunItem conductiveAlloyItem;
    private SlimefunItem thermalAlloyItem;
    private RecipeType alloyProcessorRecipeType;
    private SlimefunItem freezerIV;
    private SlimefunItem windTurbine;
    private SlimefunItem hydroTurbine;
    private SlimefunItemStack alloyProcessorStack;
    private SlimefunItemStack freezerIVStack;
    private SlimefunItemStack windTurbineStack;
    private SlimefunItemStack hydroTurbineStack;
    private YamlConfiguration textureSettings;
    private ACEBulkCatalog bulkCatalog;
    private SlimefunItem bitcoinWalletItem;
    private SlimefunItemStack bitcoinWalletStack;
    private ACEBitcoinWalletManager bitcoinWalletManager;
    private ACEMultiblockBuilder multiblockBuilder;

    @Override
    public void onEnable() {
        getLogger().info("ACE Industries starting...");

        if (Bukkit.getPluginManager().getPlugin("Slimefun") == null) {
            getLogger().severe("Slimefun is missing. Disabling ACE Industries.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        try {
            loadTextureSettings();
            multiblockBuilder = new ACEMultiblockBuilder(this);
            Map<String, ItemGroup> groups = ACECatalogGroups.create(this);

            registerAlloyMaterials(groups.get("Metals and Alloys"));
            registerAlloyProcessor(groups.get("Metals and Alloys"));

            bulkCatalog = new ACEBulkCatalog(this, groups, (AContainer) alloyProcessor, existingStacks,
                    alloyProcessorStack, alloyProcessorRecipeType,
                    List.of(alloyBlankItem, conductiveAlloyItem, thermalAlloyItem), multiblockBuilder);
            bulkCatalog.register();
            // Catalog subassemblies are now available, so generator recipes can require real ACE parts.
            registerRenewableGenerators(groups.get("Energy Generation"));
            registerFreezerIV(groups.get("Infinity Technology"));
            registerBitcoinWallet(groups.get("Computing and Artificial Intelligence"));
            bulkCatalog.registerResearches();

            // All ACE items must be registered before translation canonicalization.
            Slimefun.getItemTranslationService().registerTranslations(this);
            // Re-apply item models and the custom font after Slimefun has baked translated display names.
            for (SlimefunItemStack stack : existingStacks.values()) ACEItemModels.apply(this, stack);
            ACEItemModels.apply(this, alloyProcessorStack);
            ACEItemModels.apply(this, freezerIVStack);
            ACEItemModels.apply(this, windTurbineStack);
            ACEItemModels.apply(this, hydroTurbineStack);
            ACEItemModels.apply(this, bitcoinWalletStack);
            bulkCatalog.applyFinalPresentation();

            SlimefunItem bitcoinToken = SlimefunItem.getOptionalById("ACE_BITCOIN")
                    .orElseThrow(() -> new IllegalStateException("Bitcoin token item is missing."));
            bitcoinWalletManager = new ACEBitcoinWalletManager(this, bitcoinWalletItem, bitcoinToken);
            if (getCommand("wallet") == null) {
                throw new IllegalStateException("The wallet command is missing from plugin.yml.");
            }
            getCommand("wallet").setExecutor(bitcoinWalletManager);
            getLogger().info("ACE Industries translations, item presentation, and unlimited Bitcoin Wallet registered.");
            getLogger().info("ACE Industries integrated content registered: "
                    + (bulkCatalog.getCatalogItemCount() + existingStacks.size() + 5)
                    + " materials/components, " + (bulkCatalog.getMachineCount() + 3)
                    + " production machines/generators, " + (bulkCatalog.getProductionRecipeCount() + 3)
                    + " production recipes (including 3 base alloy recipes) and "
                    + bulkCatalog.getRecyclingRecipeCount() + " recycling recipes, plus the Bitcoin Wallet crafting recipe.");
            getLogger().info("ACE Industries enabled successfully.");
        } catch (Exception exception) {
            getLogger().log(Level.SEVERE, "ACE Industries registration failed.", exception);
            Bukkit.getPluginManager().disablePlugin(this);
        }
    }

    private void loadTextureSettings() {
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            throw new IllegalStateException("Could not create ACE Industries data folder.");
        }
        File textureFile = new File(getDataFolder(), "textures.yml");
        if (!textureFile.exists()) {
            saveResource("textures.yml", false);
        }
        textureSettings = YamlConfiguration.loadConfiguration(textureFile);
        // Add newly introduced texture keys without overwriting values configured by the server owner.
        try (java.io.InputStream defaultsStream = getResource("textures.yml")) {
            if (defaultsStream != null) {
                YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                        new java.io.InputStreamReader(defaultsStream, java.nio.charset.StandardCharsets.UTF_8));
                boolean changed = false;
                for (String key : defaults.getKeys(false)) {
                    if (!textureSettings.contains(key)) {
                        textureSettings.set(key, defaults.get(key));
                        changed = true;
                    }
                }
                if (changed) {
                    textureSettings.save(textureFile);
                    getLogger().info("Added new default texture settings while preserving existing custom textures.");
                }
            }
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Could not load default ACE texture settings.", exception);
        }
    }

    /** Returns an optional Base64/texture-hash value for a custom placed Head item. */
    public String getConfiguredHeadTexture(String key) {
        if (key == null || key.isBlank() || textureSettings == null) {
            return "";
        }
        return textureSettings.getString(key, "");
    }


    /** Registers the craftable access item for a persistent, unlimited in-game Bitcoin account. */
    private void registerBitcoinWallet(ItemGroup group) {
        SlimefunItemStack walletChip = bulkCatalog.getStack("ACE_BITCOIN_WALLET_CHIP");
        SlimefunItemStack ledger = bulkCatalog.getStack("ACE_BLOCKCHAIN_LEDGER");
        if (group == null || walletChip == null || ledger == null) {
            throw new IllegalStateException("Bitcoin Wallet recipe components or Guide group are missing.");
        }

        bitcoinWalletStack = new SlimefunItemStack(
                "ACE_BITCOIN_WALLET", Material.MAP,
                "&d&lBitcoin Wallet",
                "&7A personal access key for your persistent in-game Bitcoin account.",
                "&eStorage capacity: &aUnlimited",
                "&8Bitcoin is stored by player account, not inside item slots.",
                "&eCommands: &f/wallet balance",
                "&eWithdraw: &f/wallet withdraw <amount> bitcoin"
        );
        ACEItemModels.apply(this, bitcoinWalletStack);

        ItemStack[] recipe = new ItemStack[9];
        recipe[0] = new ItemStack(Material.GOLD_INGOT);
        recipe[1] = amount(SlimefunItems.ADVANCED_CIRCUIT_BOARD, 1);
        recipe[2] = new ItemStack(Material.GOLD_INGOT);
        recipe[3] = amount(walletChip, 1);
        recipe[4] = amount(ledger, 1);
        recipe[5] = amount(SlimefunItems.REINFORCED_ALLOY_INGOT, 1);
        recipe[7] = new ItemStack(Material.REDSTONE, 2);

        bitcoinWalletItem = new SlimefunItem(group, bitcoinWalletStack,
                RecipeType.ENHANCED_CRAFTING_TABLE, recipe);
        bitcoinWalletItem.register(this);
    }

    private void registerAlloyMaterials(ItemGroup group) {
        SlimefunItemStack alloyBlank = new SlimefunItemStack(
                "ACE_ALLOY_BLANK", Material.IRON_INGOT,
                "&6&lAlloy Blank", "&7Refined industrial alloy base.",
                "&8Used in industrial component manufacturing."
        );
        SlimefunItemStack conductiveAlloy = new SlimefunItemStack(
                "ACE_CONDUCTIVE_ALLOY", Material.COPPER_INGOT,
                "&b&lConductive Alloy", "&7A conductive alloy for advanced electronics.",
                "&8Used in energy and network components."
        );
        SlimefunItemStack thermalAlloy = new SlimefunItemStack(
                "ACE_THERMAL_ALLOY", Material.NETHERITE_INGOT,
                "&c&lThermal Alloy", "&7A heat-resistant industrial alloy.",
                "&8Used in thermal and fluid systems."
        );

        ACEItemModels.apply(this, alloyBlank);
        ACEItemModels.apply(this, conductiveAlloy);
        ACEItemModels.apply(this, thermalAlloy);
        alloyBlankItem = new SlimefunItem(group, alloyBlank, RecipeType.NULL, new ItemStack[0]);
        conductiveAlloyItem = new SlimefunItem(group, conductiveAlloy, RecipeType.NULL, new ItemStack[0]);
        thermalAlloyItem = new SlimefunItem(group, thermalAlloy, RecipeType.NULL, new ItemStack[0]);
        existingStacks.put(alloyBlank.getItemId(), alloyBlank);
        existingStacks.put(conductiveAlloy.getItemId(), conductiveAlloy);
        existingStacks.put(thermalAlloy.getItemId(), thermalAlloy);
    }

    private void registerAlloyProcessor(ItemGroup group) {
        SlimefunItemStack machineItem = new SlimefunItemStack(
                "ACE_ALLOY_PROCESSOR", Material.BLAST_FURNACE,
                "&6&lAlloy Processor",
                "&7Processes refined materials into industrial alloys.",
                "&ePlacement: &fAutomatically assembles the alloy press.",
                "&eDismantle: &fBreak the main machine block as its owner.",
                "&eEnergy: &f48 J/SF Tick", "&eBuffer: &f8000 J", "&eProcessing speed: &f2x"
        );
        ACEItemModels.apply(this, machineItem);
        alloyProcessorStack = machineItem;
        ACEAlloyProcessor machine = new ACEAlloyProcessor(group, machineItem);
        machine.registerRecipe(100,
                new ItemStack[]{amount(SlimefunItems.STEEL_INGOT, 3), amount(SlimefunItems.CARBON, 2)},
                new ItemStack[]{amount(existingStacks.get("ACE_ALLOY_BLANK"), 2)});
        machine.registerRecipe(180,
                new ItemStack[]{amount(SlimefunItems.REINFORCED_ALLOY_INGOT, 2), amount(SlimefunItems.REDSTONE_ALLOY, 3)},
                new ItemStack[]{amount(existingStacks.get("ACE_CONDUCTIVE_ALLOY"), 1)});
        machine.registerRecipe(140,
                new ItemStack[]{amount(SlimefunItems.ALUMINUM_INGOT, 3), amount(SlimefunItems.FERROSILICON, 2)},
                new ItemStack[]{amount(existingStacks.get("ACE_THERMAL_ALLOY"), 2)});
        // The type is shared by all three alloy outputs and the 60 catalog items produced here.
        alloyProcessorRecipeType = new RecipeType(
                new NamespacedKey(this, "machine_ace_alloy_processor"),
                machineItem,
                "&a&oProduced by the Alloy Processor"
        );
        alloyProcessor = machine;
        multiblockBuilder.attach(machine, "ACE_ALLOY_PROCESSOR");
        registerAlloyMaterialGuideRecipes();
    }

    private void registerAlloyMaterialGuideRecipes() {
        ItemStack[] blank = new ItemStack[9];
        blank[3] = amount(SlimefunItems.STEEL_INGOT, 3);
        blank[5] = amount(SlimefunItems.CARBON, 2);
        setMachineGuideRecipe(alloyBlankItem, blank, existingStacks.get("ACE_ALLOY_BLANK"), 2);

        ItemStack[] conductive = new ItemStack[9];
        conductive[3] = amount(SlimefunItems.REINFORCED_ALLOY_INGOT, 2);
        conductive[5] = amount(SlimefunItems.REDSTONE_ALLOY, 3);
        setMachineGuideRecipe(conductiveAlloyItem, conductive, existingStacks.get("ACE_CONDUCTIVE_ALLOY"), 1);

        ItemStack[] thermal = new ItemStack[9];
        thermal[3] = amount(SlimefunItems.ALUMINUM_INGOT, 3);
        thermal[5] = amount(SlimefunItems.FERROSILICON, 2);
        setMachineGuideRecipe(thermalAlloyItem, thermal, existingStacks.get("ACE_THERMAL_ALLOY"), 2);

    }

    private void setMachineGuideRecipe(SlimefunItem item, ItemStack[] recipe, SlimefunItemStack outputStack, int outputAmount) {
        if (item == null || outputStack == null) {
            throw new IllegalStateException("Alloy Guide recipe references are not initialized.");
        }
        ItemStack output = outputStack.item().clone();
        output.setAmount(outputAmount);
        item.setRecipeType(alloyProcessorRecipeType);
        item.setRecipe(recipe);
        item.setRecipeOutput(output);
    }

    private void registerFreezerIV(ItemGroup group) {
        SlimefunItemStack item = new SlimefunItemStack(
                "ACE_FREEZER_IV", Material.CRYING_OBSIDIAN,
                "&b&lFreezer IV", "&7Advanced industrial freezing unit.",
                "&ePlacement: &fAutomatically assembles the cryogenic housing.",
                "&eDismantle: &fBreak the main machine block as its owner.",
                "&8Infinity Matrix upgrade target.", "&eTier: &fIV",
                "&eEnergy: &f64 J/SF Tick", "&eBuffer: &f4000 J", "&eProcessing speed: &f4x"
        );
        ACEItemModels.apply(this, item);
        freezerIVStack = item;

        // Explicit Infinity-tier upgrade path from Slimefun's real Freezer III item.
        ItemStack[] recipe = new ItemStack[9];
        recipe[0] = amount(bulkCatalog.getStack("ACE_PERFECTED_INFINITY_ALLOY"), 1);
        recipe[1] = amount(bulkCatalog.getStack("ACE_PERFECTED_INFINITY_SHARD"), 1);
        recipe[2] = amount(bulkCatalog.getStack("ACE_PERFECTED_INFINITY_ALLOY"), 1);
        recipe[3] = amount(bulkCatalog.getStack("ACE_STABILIZED_QUANTUM_LATTICE"), 1);
        recipe[4] = SlimefunItems.FREEZER_3.item().clone();
        recipe[5] = amount(bulkCatalog.getStack("ACE_STABILIZED_QUANTUM_LATTICE"), 1);
        recipe[6] = amount(bulkCatalog.getStack("ACE_PERFECTED_INFINITY_CORE"), 1);
        recipe[7] = amount(bulkCatalog.getStack("ACE_INFINITY_ENERGY_CAPACITOR"), 1);
        recipe[8] = amount(bulkCatalog.getStack("ACE_PERFECTED_INFINITY_CORE"), 1);

        Freezer machine = new Freezer(group, item, RecipeType.ENHANCED_CRAFTING_TABLE, recipe);
        machine.setCapacity(4000);
        machine.setProcessingSpeed(4);
        machine.setEnergyConsumption(64);
        multiblockBuilder.attach(machine, "ACE_FREEZER_IV");
        machine.register(this);
        freezerIV = machine;
    }

    private void registerRenewableGenerators(ItemGroup group) {
        SlimefunItemStack windItem = createHeadItem(
                "ACE_WIND_TURBINE", "wind-turbine", HeadTexture.GENERATOR,
                "&b&lWind Turbine", "&7A deployable wind generator with an automatic tower and rotor.",
                "&ePlacement: &fAutomatically assembles the mast and rotor.",
                "&eOutput: &f8-20 J/SF Tick", "&eRequires clear sky above the rotor."
        );
        ItemStack[] windRecipe = {
                amount(bulkCatalog.getStack("ACE_STANDARD_ROTOR"), 1), amount(bulkCatalog.getStack("ACE_STANDARD_BEARING"), 1), amount(bulkCatalog.getStack("ACE_STANDARD_DRIVE_SHAFT"), 1),
                amount(bulkCatalog.getStack("ACE_CONDUCTIVE_ALLOY_PLATE"), 1), amount(bulkCatalog.getStack("ACE_BASIC_CIRCUIT_BOARD"), 1), amount(SlimefunItems.STEEL_INGOT, 2),
                amount(SlimefunItems.REDSTONE_ALLOY, 1), amount(existingStacks.get("ACE_ALLOY_BLANK"), 1), new ItemStack(Material.COPPER_BLOCK)
        };
        ACEWindTurbine wind = new ACEWindTurbine(group, windItem, RecipeType.ENHANCED_CRAFTING_TABLE, windRecipe);
        multiblockBuilder.attach(wind, "ACE_WIND_TURBINE");
        wind.register(this);
        windTurbine = wind;

        SlimefunItemStack hydroItem = createHeadItem(
                "ACE_HYDRO_TURBINE", "hydro-turbine", HeadTexture.OIL_PUMP,
                "&3&lHydro Turbine", "&7A deployable hydro generator with an automatic water wheel.",
                "&ePlacement: &fAutomatically assembles the wheel and intake frame.",
                "&eOutput: &f0-24 J/SF Tick", "&eRequires adjacent source water."
        );
        ItemStack[] hydroRecipe = {
                amount(bulkCatalog.getStack("ACE_STANDARD_HYDRAULIC_IMPELLER"), 1), amount(bulkCatalog.getStack("ACE_STANDARD_SEALED_COUPLING"), 1), amount(bulkCatalog.getStack("ACE_STANDARD_PRESSURE_VALVE"), 1),
                amount(bulkCatalog.getStack("ACE_THERMAL_ALLOY_PLATE"), 1), amount(SlimefunItems.STEEL_INGOT, 2), amount(bulkCatalog.getStack("ACE_CONDUCTIVE_ALLOY_PLATE"), 1),
                new ItemStack(Material.PRISMARINE_CRYSTALS), amount(existingStacks.get("ACE_THERMAL_ALLOY"), 1), new ItemStack(Material.COPPER_BLOCK)
        };
        ACEHydroTurbine hydro = new ACEHydroTurbine(group, hydroItem, RecipeType.ENHANCED_CRAFTING_TABLE, hydroRecipe);
        multiblockBuilder.attach(hydro, "ACE_HYDRO_TURBINE");
        hydro.register(this);
        hydroTurbine = hydro;
    }

    private SlimefunItemStack createHeadItem(
            String id, String textureKey, HeadTexture fallback, String displayName, String... lore
    ) {
        String texture = textureSettings.getString(textureKey, "");
        if (texture != null && !texture.isBlank()) {
            try {
                return ACEItemModels.apply(this, new SlimefunItemStack(id, texture.trim(), displayName, lore));
            } catch (IllegalArgumentException exception) {
                getLogger().warning("Invalid custom head texture for " + id + "; using built-in fallback.");
            }
        }
        getLogger().info("No external Head skin configured for " + id + "; the ACE Resource Pack supplies its inventory icon and the placed structure supplies its world appearance.");
        return ACEItemModels.apply(this, new SlimefunItemStack(id, fallback, displayName, lore));
    }

    private ItemStack amount(SlimefunItemStack item, int amount) {
        ItemStack stack = item.item().clone();
        stack.setAmount(amount);
        return stack;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("This command can only be used by a player.");
            return true;
        }
        if (!player.hasPermission("aceindustries.admin")) {
            player.sendMessage(ChatColor.RED + "You do not have permission.");
            return true;
        }

        SlimefunItem requested = switch (command.getName().toLowerCase()) {
            case "acealloyprocessor" -> alloyProcessor;
            case "acefreezeriv" -> freezerIV;
            case "acewindturbine" -> windTurbine;
            case "acehydroturbine" -> hydroTurbine;
            case "acetelecomantenna" -> SlimefunItem.getOptionalById("ACE_BASIC_NETWORK_ANTENNA").orElse(null);
            case "acebitcoinminer" -> SlimefunItem.getOptionalById("ACE_BITCOIN_MINER").orElse(null);
            default -> null;
        };
        if (requested == null) {
            player.sendMessage(ChatColor.RED + "ACE item is not registered.");
            return true;
        }
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(requested.getItem().clone());
        leftovers.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
        player.sendMessage(ChatColor.GOLD + "ACE Industries " + ChatColor.DARK_GRAY + "> "
                + ChatColor.GREEN + "Item added to your inventory.");
        return true;
    }

    @Override
    public void onDisable() {
        if (bitcoinWalletManager != null) bitcoinWalletManager.saveNow();
        getLogger().info("ACE Industries disabled.");
    }

    @Override
    public JavaPlugin getJavaPlugin() {
        return this;
    }

    @Override
    public String getBugTrackerURL() {
        return null;
    }
}
