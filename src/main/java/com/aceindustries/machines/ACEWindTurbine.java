package com.aceindustries.machines;

import io.github.thebusybiscuit.slimefun5.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun5.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun5.core.attributes.EnergyNetProvider;
import me.mrCookieSlime.CSCoreLibPlugin.Configuration.Config;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;

/** Single-base deployable generator; ACEMultiblockBuilder assembles its mast and rotor on placement. */
public final class ACEWindTurbine extends SlimefunItem implements EnergyNetProvider {

    public ACEWindTurbine(ItemGroup group, SlimefunItemStack item, RecipeType recipeType, ItemStack[] recipe) {
        super(group, item, recipeType, recipe);
    }

    /** This generator has no internal energy buffer; generated energy goes to the network. */
    @Override
    public int getCapacity() {
        return 0;
    }

    @Override
    public int getGeneratedOutput(Location location, Config data) {
        World world = location.getWorld();
        if (world == null) {
            return 0;
        }

        // The mast occupies the block directly above the Slimefun base, so the sky check must
        // ignore the machine's own structure and start at the rotor plane.
        int rotorY = location.getBlockY() + 5;
        if (world.getHighestBlockYAt(location.getBlockX(), location.getBlockZ()) > rotorY) {
            return 0;
        }

        if (world.isThundering()) {
            return 20;
        }
        if (world.hasStorm()) {
            return 14;
        }
        return 8;
    }
}
