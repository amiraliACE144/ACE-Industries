package com.aceindustries.machines;

import io.github.thebusybiscuit.slimefun5.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun5.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun5.core.attributes.EnergyNetProvider;
import me.mrCookieSlime.CSCoreLibPlugin.Configuration.Config;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.inventory.ItemStack;

/** Single-base deployable generator; ACEMultiblockBuilder assembles its wheel while keeping water intakes open. */
public final class ACEHydroTurbine extends SlimefunItem implements EnergyNetProvider {

    private static final BlockFace[] WATER_SIDES = {
            BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST,
            BlockFace.UP, BlockFace.DOWN
    };

    public ACEHydroTurbine(ItemGroup group, SlimefunItemStack item, RecipeType recipeType, ItemStack[] recipe) {
        super(group, item, recipeType, recipe);
    }

    /** This generator has no internal energy buffer; generated energy goes to the network. */
    @Override
    public int getCapacity() {
        return 0;
    }

    @Override
    public int getGeneratedOutput(Location location, Config data) {
        Block turbine = location.getBlock();
        int sourceWaterBlocks = 0;

        for (BlockFace side : WATER_SIDES) {
            Block adjacent = turbine.getRelative(side);
            if (adjacent.getType() != Material.WATER) {
                continue;
            }

            BlockData blockData = adjacent.getBlockData();
            if (blockData instanceof Levelled levelled && levelled.getLevel() == 0) {
                sourceWaterBlocks++;
            }
        }

        // 0, 6, 12, 18, or 24 J per Slimefun tick.
        return Math.min(24, sourceWaterBlocks * 6);
    }
}
