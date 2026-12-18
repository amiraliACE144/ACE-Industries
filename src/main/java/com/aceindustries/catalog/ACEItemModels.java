package com.aceindustries.catalog;

import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItemStack;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Locale;

/** Applies the ACE item model and the shared original industrial bitmap font to Latin names only. */
public final class ACEItemModels {

    private static final Key INDUSTRIAL_FONT = Key.key("aceindustries", "industrial");

    private ACEItemModels() { }

    public static SlimefunItemStack apply(JavaPlugin plugin, SlimefunItemStack slimefunStack) {
        if (slimefunStack == null) return null;
        ItemStack item = slimefunStack.item();
        apply(plugin, item, slimefunStack.getItemId());
        ItemMeta meta = item.getItemMeta();
        if (meta != null) slimefunStack.setItemMeta(meta);
        return slimefunStack;
    }

    public static ItemStack apply(JavaPlugin plugin, ItemStack item, String itemId) {
        if (item == null || itemId == null || itemId.isBlank()) return item;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;

        String modelPath = itemId.toLowerCase(Locale.ROOT);
        meta.setItemModel(new NamespacedKey(plugin, modelPath));

        // The custom bitmap font contains Latin glyphs. Do not assign it to Persian/other scripts:
        // those names must fall back to Minecraft's full Unicode font instead of showing missing glyphs.
        Component display = meta.displayName();
        String legacyDisplay = meta.getDisplayName();
        if (display != null && legacyDisplay != null && legacyDisplay.codePoints().allMatch(cp -> cp < 128)) {
            meta.displayName(display.font(INDUSTRIAL_FONT));
        }
        item.setItemMeta(meta);
        return item;
    }
}
