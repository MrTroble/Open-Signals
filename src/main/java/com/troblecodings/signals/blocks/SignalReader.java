package com.troblecodings.signals.blocks;

import java.util.Optional;

import com.troblecodings.signals.OpenSignalsMain;
import com.troblecodings.signals.core.TileEntitySupplierWrapper;
import com.troblecodings.signals.init.OSItems;
import com.troblecodings.signals.tileentitys.SignalReaderTileEntity;

import net.minecraft.block.BlockState;
import net.minecraft.block.material.Material;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.world.IBlockReader;
import net.minecraft.world.World;

public class SignalReader extends BasicBlock {

    public static final TileEntitySupplierWrapper SUPPLIER = SignalReaderTileEntity::new;

    public SignalReader() {
        super(Properties.of(Material.STONE).noOcclusion());
    }

    @Override
    public boolean isSignalSource(final BlockState state) {
        return true;
    }

    @Override
    public int getSignal(final BlockState state, final IBlockReader getter, final BlockPos pos,
            final Direction direction) {
        return getDirectSignal(state, getter, pos, direction);
    }

    @Override
    public int getDirectSignal(final BlockState state, final IBlockReader getter,
            final BlockPos pos, final Direction direction) {
        final SignalReaderTileEntity tile = (SignalReaderTileEntity) getter.getBlockEntity(pos);
        return tile.enableRedstoneForDirection(direction.getOpposite()) ? 15 : 0;
    }

    @Override
    public ActionResultType use(final BlockState state, final World worldIn, final BlockPos pos,
            final PlayerEntity playerIn, final Hand hand, final BlockRayTraceResult hit) {
        final Item item = playerIn.getItemInHand(Hand.MAIN_HAND).getItem();
        if (!(item.equals(OSItems.LINKING_TOOL) || item.equals(OSItems.MULTI_LINKING_TOOL))) {
            OpenSignalsMain.handler.invokeGui(SignalReader.class, playerIn, worldIn, pos,
                    "signalreader");
            return ActionResultType.SUCCESS;
        }
        return ActionResultType.FAIL;
    }

    @Override
    public Optional<TileEntitySupplierWrapper> getSupplierWrapper() {
        return Optional.of(SUPPLIER);
    }

    @Override
    public Optional<String> getSupplierWrapperName() {
        return Optional.of("signalreader");
    }

    @Override
    public void playerWillDestroy(final World world, final BlockPos pos, final BlockState state,
            final PlayerEntity player) {
        final TileEntity tile = world.getBlockEntity(pos);
        if (tile instanceof SignalReaderTileEntity) {
            ((SignalReaderTileEntity) tile).onBlockDestroy();
        }
        super.playerWillDestroy(world, pos, state, player);
    }

}