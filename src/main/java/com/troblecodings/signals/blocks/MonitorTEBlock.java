package com.troblecodings.signals.blocks;

import java.util.Optional;

import org.lwjgl.opengl.GL11;

import com.troblecodings.guilib.ecs.entitys.BufferWrapper;
import com.troblecodings.guilib.ecs.entitys.DrawInfo;
import com.troblecodings.guilib.ecs.entitys.transform.UIRotate;
import com.troblecodings.linkableapi.Linkingtool;
import com.troblecodings.signals.OpenSignalsMain;
import com.troblecodings.signals.core.MonitorBlockProperties;
import com.troblecodings.signals.core.RenderAnimationInfo;
import com.troblecodings.signals.core.TileEntitySupplierWrapper;
import com.troblecodings.signals.guis.UISignalBoxRendering;
import com.troblecodings.signals.init.OSItems;
import com.troblecodings.signals.tileentitys.MonitorTileEntity;

import net.minecraft.block.BlockState;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.shapes.ISelectionContext;
import net.minecraft.util.math.shapes.VoxelShape;
import net.minecraft.util.math.shapes.VoxelShapes;
import net.minecraft.world.IBlockReader;
import net.minecraft.world.World;

public class MonitorTEBlock extends Monitor {

    public static final TileEntitySupplierWrapper SUPPLIER = MonitorTileEntity::new;
    public static final float STEPS_PER_BLOCK = 100;

    public MonitorTEBlock(final MonitorBlockProperties prop) {
        super(prop, null);
    }

    @Override
    public VoxelShape getShape(final BlockState state, final IBlockReader getter,
            final BlockPos pos, final ISelectionContext context) {
        final MonitorTileEntity tile = (MonitorTileEntity) getter.getBlockEntity(pos);
        if (tile == null)
            return VoxelShapes.block();
        final Direction direction = state.getValue(FACING).getCounterClockWise();
        return VoxelShapes.create(VoxelShapes.block().bounds().expandTowards(
                direction.getStepX() * (tile.getMonitorSizeX() - 1), tile.getMonitorSizeY() - 1,
                direction.getStepZ() * (tile.getMonitorSizeX() - 1)));
    }

    public void render(final RenderAnimationInfo info, final MonitorTileEntity tile,
            final UISignalBoxRendering rendering) {
        final float monitorSizeX = tile.getMonitorSizeX();
        final float monitorSizeY = tile.getMonitorSizeY();
        final float renderSizeX = tile.getRenderEnd().getX() - tile.getRenderStart().getX() + 1f;
        final float renderSizeY = tile.getRenderEnd().getY() - tile.getRenderStart().getY() + 1f;

        final DrawInfo drawInfo = new DrawInfo(0, 0, info.stack, renderSizeY);
        drawInfo.push();
        drawInfo.alphaOn();
        drawInfo.blendOn();
        drawInfo.depthOff();
        drawInfo.disableTexture();
        drawInfo.applyColor();

        final float insets = getMonitorProperties().getInsets();
        final float colorInsets = insets / STEPS_PER_BLOCK;

        rotate(drawInfo, tile);
        drawInfo.push();
        drawInfo.depthOn();
        drawInfo.translate(-monitorSizeX + 1, 0, -0.001f);
        final BufferWrapper wrapper =
                drawInfo.builder(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        wrapper.quad(colorInsets, (monitorSizeX - colorInsets), colorInsets,
                monitorSizeY - colorInsets, tile.getProfile().getBackgroundColor());
        drawInfo.end();
        drawInfo.pop();

        drawInfo.translate(1, 1.05f * monitorSizeY, 0);
        drawInfo.rotate(0, 0, 2 * UIRotate.PERPENDICULAR_ANGLE);

        drawInfo.scale(1 / STEPS_PER_BLOCK, 1 / STEPS_PER_BLOCK, 1 / STEPS_PER_BLOCK);
        drawInfo.translate(insets, insets, -0.35f);

        final float maxSizeX = monitorSizeX * STEPS_PER_BLOCK - 2 * insets;
        final float maxSizeY = monitorSizeY * STEPS_PER_BLOCK - 2 * insets;
        drawInfo.scale(maxSizeX / (renderSizeX * UISignalBoxRendering.TILE_WIDTH),
                maxSizeY / (renderSizeY * UISignalBoxRendering.TILE_WIDTH), 1);

        drawInfo.scale(1, 1, -0.1f);
        rendering.draw(drawInfo);

        drawInfo.enableTexture();
        drawInfo.alphaOff();
        drawInfo.blendOff();
        drawInfo.depthOn();
        drawInfo.pop();
    }

    private static void rotate(final DrawInfo info, final MonitorTileEntity tile) {
        final BlockState state = tile.getBlockState();
        final Direction direction = state.getValue(FACING);
        if (direction.equals(Direction.DOWN) || direction.equals(Direction.UP)
                || direction.equals(Direction.NORTH))
            return;

        info.translate(0.5f, 0, 0.5f);
        switch (direction) {
            case EAST:
                info.rotate(0, 3 * UIRotate.PERPENDICULAR_ANGLE, 0);
                break;
            case SOUTH:
                info.rotate(0, 2 * UIRotate.PERPENDICULAR_ANGLE, 0);
                break;
            case WEST:
                info.rotate(0, UIRotate.PERPENDICULAR_ANGLE, 0);
                break;
            default:
                break;
        }
        info.translate(-0.5f, 0, -0.5f);
    }

    @Override
    protected ActionResultType onScreenClick(final World world, final BlockPos pos,
            final BlockState state, final Direction facing, final PlayerEntity player,
            final Hand hand, final double u, final double v) {
        final Item item = player.getMainHandItem().getItem();
        if (item.equals(OSItems.MANIPULATOR)) {
            OpenSignalsMain.handler.invokeGui(MonitorTEBlock.class, player, world, pos,
                    "monitorTE");
            return ActionResultType.PASS;
        } else if (item instanceof Linkingtool) {
            return ActionResultType.CONSUME;
        }
        final Direction blockFacing = state.getValue(FACING);
        if (!facing.equals(blockFacing) || !hand.equals(Hand.MAIN_HAND))
            return ActionResultType.FAIL;
        if (!world.isClientSide)
            return ActionResultType.CONSUME;
        final TileEntity tile = world.getBlockEntity(pos);
        if (tile instanceof MonitorTileEntity) {
            return ((MonitorTileEntity) tile).onBlockActivated(u, v, getMonitorProperties(),
                    player);
        }
        return ActionResultType.FAIL;
    }

    @Override
    public MonitorTEBlock getTileEntityMonitorBlock() {
        return this;
    }

    @Override
    public Optional<TileEntitySupplierWrapper> getSupplierWrapper() {
        return Optional.of(SUPPLIER);
    }

    @Override
    public Optional<String> getSupplierWrapperName() {
        return Optional.of("monitor.tile");
    }

}
