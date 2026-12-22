package org.powernukkitx.block;


import org.powernukkitx.block.property.CommonBlockProperties;
import org.powernukkitx.item.ItemTool;
import org.jetbrains.annotations.NotNull;

public class BlockMudBrickStairs extends BlockStairs {
    public static final BlockProperties PROPERTIES = new BlockProperties(MUD_BRICK_STAIRS, CommonBlockProperties.UPSIDE_DOWN_BIT, CommonBlockProperties.WEIRDO_DIRECTION, CommonBlockProperties.CORNER);

    public BlockMudBrickStairs() {
        super(PROPERTIES.getDefaultState());
    }

    public BlockMudBrickStairs(BlockState blockState) {
        super(blockState);
    }

    @Override
    public String getName() {
        return "Mud Bricks Stair";
    }

    @Override
    @NotNull public BlockProperties getProperties() {
        return PROPERTIES;
    }

    @Override
    public double getHardness() {
        return 1.5;
    }

    @Override
    public double getResistance() {
        return 3;
    }

    @Override
    public int getToolTier() {
        return ItemTool.TIER_WOODEN;
    }

    @Override
    public boolean canHarvestWithHand() {
        return false;
    }

    @Override
    public int getToolType() {
        return ItemTool.TYPE_PICKAXE;
    }
}
