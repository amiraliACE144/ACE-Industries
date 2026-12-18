package com.aceindustries.machines;

import io.github.thebusybiscuit.slimefun5.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun5.api.recipes.RecipeType;
import me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.AContainer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/** A reusable two-input industrial processing machine for ACE production lines. */
public final class ACEProductionMachine extends AContainer {

    private final String machineIdentifier;

    public ACEProductionMachine(
            ItemGroup group,
            SlimefunItemStack item,
            String machineIdentifier,
            ItemStack[] craftingRecipe,
            int capacity,
            int energyConsumption,
            int processingSpeed
    ) {
        // AContainer calls getProgressBar() from its constructor. Do not rely on instance fields there:
        // Java initializes subclass fields only after super(...) returns.
        super(group, item, RecipeType.ENHANCED_CRAFTING_TABLE, craftingRecipe);
        this.machineIdentifier = machineIdentifier;
        setCapacity(capacity);
        setEnergyConsumption(energyConsumption);
        setProcessingSpeed(processingSpeed);
    }

    @Override
    public ItemStack getProgressBar() {
        // Must be safe during the AContainer superclass constructor.
        return new ItemStack(Material.BLAST_FURNACE);
    }

    @Override
    public String getMachineIdentifier() {
        return machineIdentifier;
    }
}
