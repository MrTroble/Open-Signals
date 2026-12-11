package com.troblecodings.signals.tileentitys;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.troblecodings.signals.core.RenderAnimationInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.IRenderTypeBuffer;
import net.minecraft.client.renderer.tileentity.TileEntityRenderer;
import net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher;

public class MonitorSpecialRenderer extends TileEntityRenderer<MonitorTileEntity> {

    public MonitorSpecialRenderer(final TileEntityRendererDispatcher dispatcher) {
        super(dispatcher);
    }

    @Override
    public void render(final MonitorTileEntity tile, final float tick, final MatrixStack stack,
            final IRenderTypeBuffer source, final int rand1, final int rand2) {
        tile.render(new RenderAnimationInfo(stack, Minecraft.getInstance().getBlockRenderer(),
                source, rand1, rand2, tick));
    }

}
