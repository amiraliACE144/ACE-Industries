package com.aceindustries;

import io.github.thebusybiscuit.slimefun5.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun5.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun5.implementation.SlimefunItems;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.AContainer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

public final class ACEAlloyProcessor extends AContainer {

    public ACEAlloyProcessor(ItemGroup group, SlimefunItemStack item) {
        super(group, item, RecipeType.ENHANCED_CRAFTING_TABLE, new ItemStack[]{
                SlimefunItems.STEEL_INGOT.item().clone(), SlimefunItems.CARBON.item().clone(), SlimefunItems.STEEL_INGOT.item().clone(),
                SlimefunItems.REDSTONE_ALLOY.item().clone(), new ItemStack(Material.BLAST_FURNACE), SlimefunItems.REDSTONE_ALLOY.item().clone(),
                SlimefunItems.ALUMINUM_INGOT.item().clone(), SlimefunItems.FERROSILICON.item().clone(), SlimefunItems.ALUMINUM_INGOT.item().clone()
        });

        setCapacity(8000);
        setProcessingSpeed(2);
        setEnergyConsumption(48);
    }

    @Override
    public ItemStack getProgressBar() {
        return new ItemStack(Material.BLAST_FURNACE);
    }

    @Override
    public String getMachineIdentifier() {
        return "ACE_ALLOY_PROCESSOR";
    }
}
