package com.aceindustries.catalog;

import io.github.thebusybiscuit.slimefun5.api.SlimefunAddon;
import io.github.thebusybiscuit.slimefun5.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun5.api.items.groups.NestedItemGroup;
import io.github.thebusybiscuit.slimefun5.api.items.groups.SubItemGroup;
import io.github.thebusybiscuit.slimefun5.libraries.keys.NamespacedKey;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.LinkedHashMap;
import java.util.Map;

/** One ACE menu with ordered technical sub-groups and real Slimefun guide categories. */
public final class ACECatalogGroups {

    private ACECatalogGroups() { }

    public static Map<String, ItemGroup> create(SlimefunAddon addon) {
        ItemStack rootIcon = named(Material.NETHER_STAR, "&6&lACE Industries");
        NestedItemGroup root = new NestedItemGroup(
                new NamespacedKey(addon.getJavaPlugin(), "ace_industries"), rootIcon);
        root.register(addon);

        Map<String, ItemGroup> groups = new LinkedHashMap<>();
        add(addon, root, groups, "Raw Resources", "raw_resources", "resources", Material.IRON_ORE, "&7");
        add(addon, root, groups, "Metals and Alloys", "metals_alloys", "resources", Material.GOLD_INGOT, "&6");
        add(addon, root, groups, "Mechanical Components", "mechanical_components", "machines", Material.PISTON, "&6");
        add(addon, root, groups, "Electronics", "electronics", "energy_tech", Material.REDSTONE, "&b");
        add(addon, root, groups, "Chemistry and Fuels", "chemistry_fuels", "energy_tech", Material.BLAZE_POWDER, "&d");
        add(addon, root, groups, "Energy Generation", "energy_generation", "energy_tech", Material.LIGHTNING_ROD, "&e");
        add(addon, root, groups, "Energy Storage and Transmission", "energy_storage_transmission", "energy_tech", Material.AMETHYST_SHARD, "&3");
        add(addon, root, groups, "Internet and Telecommunications", "internet_telecommunications", "logistics", Material.ENDER_EYE, "&9");
        add(addon, root, groups, "Computing and Artificial Intelligence", "computing_ai", "energy_tech", Material.OBSERVER, "&d");
        add(addon, root, groups, "Industrial Machine Modules", "industrial_machine_modules", "machines", Material.DISPENSER, "&6");
        add(addon, root, groups, "Tools and Logistics", "tools_logistics", "tools", Material.COMPASS, "&a");
        add(addon, root, groups, "Infinity Technology", "infinity_technology", "energy_tech", Material.NETHER_STAR, "&5");
        return groups;
    }

    private static void add(SlimefunAddon addon, NestedItemGroup root, Map<String, ItemGroup> groups,
                            String label, String key, String guideCategory, Material icon, String color) {
        SubItemGroup group = new SubItemGroup(
                new NamespacedKey(addon.getJavaPlugin(), "ace_" + key), root,
                named(icon, color + "&l" + label));
        // These are canonical Slimefun 5 guide category IDs. One group-level declaration covers all members.
        group.setCategory(guideCategory);
        root.addSubGroup(group);
        group.register(addon);
        groups.put(label, group);
    }

    private static ItemStack named(Material material, String displayName) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(displayName.replace('&', '§'));
            item.setItemMeta(meta);
        }
        return item;
    }
}
