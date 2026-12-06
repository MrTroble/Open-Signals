package com.troblecodings.signals.blocks;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.function.Consumer;

import org.apache.logging.log4j.core.config.plugins.convert.HexConverter;

import com.google.common.collect.ImmutableList;
import com.troblecodings.core.QuaternionWrapper;
import com.troblecodings.signals.OpenSignalsMain;
import com.troblecodings.signals.SEProperty;
import com.troblecodings.signals.config.ConfigHandler;
import com.troblecodings.signals.contentpacks.SignalAnimationConfigParser;
import com.troblecodings.signals.core.DestroyHelper;
import com.troblecodings.signals.core.JsonEnum;
import com.troblecodings.signals.core.RenderOverlayInfo;
import com.troblecodings.signals.core.SignalAngel;
import com.troblecodings.signals.core.SignalProperties;
import com.troblecodings.signals.core.SignalTextRenderCache;
import com.troblecodings.signals.core.StateInfo;
import com.troblecodings.signals.core.TileEntitySupplierWrapper;
import com.troblecodings.signals.enums.ChangeableStage;
import com.troblecodings.signals.handler.ClientSignalStateHandler;
import com.troblecodings.signals.handler.NameHandler;
import com.troblecodings.signals.handler.SignalBoxHandler;
import com.troblecodings.signals.handler.SignalStateHandler;
import com.troblecodings.signals.handler.SignalStateInfo;
import com.troblecodings.signals.init.OSItems;
import com.troblecodings.signals.items.Placementtool;
import com.troblecodings.signals.parser.ValuePack;
import com.troblecodings.signals.properties.PredicatedPropertyBase.PredicateProperty;
import com.troblecodings.signals.properties.SoundProperty;
import com.troblecodings.signals.tileentitys.SignalTileEntity;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.material.Material;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItemUseContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.state.EnumProperty;
import net.minecraft.state.StateContainer.Builder;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.Direction;
import net.minecraft.util.Hand;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.BlockRayTraceResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.shapes.ISelectionContext;
import net.minecraft.util.math.shapes.VoxelShape;
import net.minecraft.util.math.shapes.VoxelShapes;
import net.minecraft.util.math.vector.Quaternion;
import net.minecraft.world.IBlockReader;
import net.minecraft.world.IWorld;
import net.minecraft.world.World;
import net.minecraft.world.server.ServerWorld;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

public class Signal extends BasicBlock {

    public static Consumer<List<SEProperty>> nextConsumer = _u -> {
    };

    public static final Map<String, Signal> SIGNALS = new HashMap<>();
    public static final Map<Integer, Signal> SIGNAL_IDS = new HashMap<>();
    public static final EnumProperty<SignalAngel> ANGEL =
            EnumProperty.create("angel", SignalAngel.class);
    public static final SEProperty CUSTOMNAME = new SEProperty("customname", JsonEnum.BOOLEAN,
            "false", ChangeableStage.AUTOMATICSTAGE, t -> true, 0);
    public static final TileEntitySupplierWrapper SUPPLIER = SignalTileEntity::new;

    private static MessageDigest digest;

    static {
        try {
            digest = MessageDigest.getInstance("MD5");
        } catch (final NoSuchAlgorithmException e) {
            e.printStackTrace();
        }
    }

    protected final SignalProperties prop;
    private final int id;
    private List<SEProperty> signalProperties;
    private final Map<SEProperty, Integer> signalPropertiesToInt = new HashMap<>();

    public Signal(final SignalProperties prop, final String name) {
        super(Properties.of(Material.STONE).noOcclusion()
                .lightLevel(u -> ConfigHandler.GENERAL.lightEmission.get())
                .isRedstoneConductor((_u1, _u2, _u3) -> false));
        this.prop = prop;
        this.id = getIDFromName(name);
        if (SIGNAL_IDS.containsKey(this.id)) {
            OpenSignalsMain.exitMinecraftWithMessage("With high propability the signal [" + name
                    + "] is already registerd! Already existing signal: [" + SIGNAL_IDS.get(this.id)
                    + "] Please change your signal name!");
        }
        SIGNAL_IDS.put(this.id, this);
        registerDefaultState(defaultBlockState().setValue(ANGEL, SignalAngel.ANGEL0));
        prop.placementtool.addSignal(this);
        for (int i = 0; i < signalProperties.size(); i++) {
            final SEProperty property = signalProperties.get(i);
            signalPropertiesToInt.put(property, i);
        }
    }

    private static int getIDFromName(final String name) {
        /*
         * final byte[] array = digest.digest(name.getBytes()); digest.reset(); int
         * returnID = 0; for (int i = 0; i < array.length / 4; i += 4) { returnID ^=
         * (array[i] << 24 | array[i + 1] << 16 | array[i + 2] << 8 | array[i + 3]) +
         * 0x9e3779b9 + (returnID << 6) + (returnID >> 2); }
         */
        // TODO Fix the Hashing
        return name.hashCode();
    }

    public static Signal getSignalByID(final int id) {
        return SIGNAL_IDS.get(id);
    }

    public int getID() {
        return id;
    }

    @Override
    public boolean shouldHaveItem() {
        return false;
    }

    @Override
    public boolean propagatesSkylightDown(final BlockState state, final IBlockReader getter,
            final BlockPos pos) {
        return true;
    }

    @Override
    public float getShadeBrightness(final BlockState state, final IBlockReader getter,
            final BlockPos pos) {
        return 1.0F;
    }

    @Override
    public VoxelShape getBlockSupportShape(final BlockState stat, final IBlockReader getter,
            final BlockPos pos) {
        return VoxelShapes.block();
    }

    @Override
    public BlockState getStateForPlacement(final BlockItemUseContext context) {
        final int angel = Integer
                .valueOf(MathHelper.floor(context.getRotation() * 16.0F / 360.0F + 0.5D) & 15);
        return defaultBlockState().setValue(ANGEL, SignalAngel.values()[angel]);
    }

    public int getIDFromProperty(final SEProperty property) {
        return this.signalPropertiesToInt.get(property);
    }

    @Override
    public VoxelShape getShape(final BlockState state, final IBlockReader source,
            final BlockPos pos, final ISelectionContext context) {
        final TileEntity tile = source.getBlockEntity(pos);
        if (tile == null || !(tile instanceof SignalTileEntity))
            return VoxelShapes.block();
        final World world = tile.getLevel();
        final SignalStateInfo info = new SignalStateInfo(world, pos, this);
        final Map<SEProperty, String> properties = world.isClientSide
                ? ClientSignalStateHandler.getClientStates(new StateInfo(info.world, info.pos))
                : ((SignalTileEntity) tile).getProperties();
        return VoxelShapes
                .create(VoxelShapes.block().bounds().expandTowards(0, getHeight(properties), 0));
    }

    @Override
    public VoxelShape getCollisionShape(final BlockState blockState, final IBlockReader worldIn,
            final BlockPos pos, final ISelectionContext context) {
        return getShape(blockState, worldIn, pos, context);
    }

    public Optional<AxisAlignedBB> getRenderBox() {
        return prop.shape;
    }

    @Override
    public boolean hasDynamicShape() {
        return true;
    }

    @Override
    public ItemStack getCloneItemStack(final IBlockReader getter, final BlockPos pos,
            final BlockState state) {
        return getPlacementtool().getDefaultInstance();
    }

    @Override
    protected void createBlockStateDefinition(final Builder<Block, BlockState> builder) {
        final List<SEProperty> properties = new ArrayList<>();
        nextConsumer.accept(properties);
        nextConsumer = _u -> {
        };
        properties.add(CUSTOMNAME);
        this.signalProperties = ImmutableList.copyOf(properties);
        builder.add(ANGEL);
    }

    public List<SEProperty> getProperties() {
        return this.signalProperties;
    }

    public SEProperty getPropertyByIndex(final int index) {
        return this.signalProperties.get(index);
    }

    public String getSignalTypeName() {
        return this.delegate.name().getPath();
    }

    @Override
    public void destroy(final IWorld worldIn, final BlockPos pos, final BlockState state) {
        super.destroy(worldIn, pos, state);
        DestroyHelper.checkAndDestroyBlockInDirection(worldIn, pos, state, new Direction[] {
                Direction.UP, Direction.DOWN
        }, block -> block instanceof GhostBlock);
        if (!worldIn.isClientSide() && worldIn instanceof World) {
            SignalStateHandler.setRemoved(new SignalStateInfo((World) worldIn, pos, this));
            NameHandler.setRemoved(new StateInfo((World) worldIn, pos));
            SignalBoxHandler.onPosRemove(new StateInfo((World) worldIn, pos));
        }
    }

    public int getHeight(final Map<SEProperty, String> map) {
        for (final PredicateProperty<Integer> property : this.prop.signalHeights) {
            if (property.test(map))
                return property.state;
        }
        return this.prop.defaultHeight;
    }

    public boolean canHaveCustomname(final Map<SEProperty, String> map) {
        return this.prop.customNameRenderHeight != -1 || !this.prop.customRenderHeights.isEmpty();
    }

    @Override
    public Optional<String> getSupplierWrapperName() {
        return Optional.of("signal");
    }

    @Override
    public String toString() {
        return this.getDescriptionId();
    }

    public final boolean canBeLinked() {
        return this.prop.canLink;
    }

    public final boolean isForSignalBridge() {
        return this.prop.isBridgeSignal;
    }

    @OnlyIn(Dist.CLIENT)
    public int colorMultiplier(final int tintIndex) {
        return this.prop.colors.get(tintIndex);
    }

    @OnlyIn(Dist.CLIENT)
    public boolean hasCostumColor() {
        return !this.prop.colors.isEmpty();
    }

    @OnlyIn(Dist.CLIENT)
    public void renderOverlay(final RenderOverlayInfo info) {
        final Map<SEProperty, String> map = ClientSignalStateHandler.getClientStates(
                new StateInfo(info.tileEntity.getLevel(), info.tileEntity.getBlockPos()));
        final String customNameState = map.get(CUSTOMNAME);
        if (customNameState == null || customNameState.equalsIgnoreCase("FALSE"))
            return;
        final String name = info.tileEntity.getNameWrapper();
        final SignalTextRenderCache cache = info.tileEntity.getTextRenderCache();

        if (!cache.getLastName().equals(name)) {
            float customRenderHeight = this.prop.customNameRenderHeight;
            for (final PredicateProperty<Float> property : this.prop.customRenderHeights) {
                if (property.predicate.test(map)) {
                    customRenderHeight = property.state;
                }
            }
            boolean doubleSidedText = false;
            for (final PredicateProperty<Boolean> boolProp : this.prop.doubleSidedText) {
                if (boolProp.predicate.test(map)) {
                    doubleSidedText = boolProp.state;
                }
            }
            final String[] splitNames = name.split("\\[n\\]");
            final float[] nameWidths = new float[splitNames.length];
            for (int i = 0; i < splitNames.length; i++) {
                nameWidths[i] = info.font.width(splitNames[i]);
            }
            final float nameWidthFull = info.font.width(name);
            final int textColor = this.prop.textColor;
            final float scale = Math.min(1 / (22 * (nameWidthFull / this.prop.signWidth)), 0.1f);

            cache.update(name, customRenderHeight, doubleSidedText, splitNames, nameWidths,
                    textColor, scale);
        }

        if (cache.getCustomRenderHeight() == -1)
            return;

        final World world = info.tileEntity.getLevel();
        final BlockPos pos = info.tileEntity.getBlockPos();
        final BlockState state = world.getBlockState(pos);
        if (!(state.getBlock() instanceof Signal))
            return;
        boolean doubleSidedText = false;
        for (final PredicateProperty<Boolean> boolProp : this.prop.doubleSidedText) {
            if (boolProp.predicate.test(map)) {
                info.stack.pushPose();
                info.stack.translate(info.x + 0.5f, info.y + cache.getCustomRenderHeight(),
                        info.z + 0.5f);
                info.stack.mulPose(angle);

                if (!this.prop.autoscale) {
                    renderSingleOverlay(info, cache);
                } else {
                    renderSingleScaleOverlay(info, cache);
                }

                if (cache.getDoubleSidedText()) {
                    final Quaternion quad = new Quaternion(QuaternionWrapper.fromXYZ(0,
                            (float) (-face.getRadians() + Math.PI), 0));
                    info.stack.mulPose(quad);
                    info.stack.mulPose(face.getQuaternion());

                    if (!this.prop.autoscale) {
                        renderSingleOverlay(info, cache);
                    } else {
                        renderSingleScaleOverlay(info, cache);
                    }
                }
                info.stack.popPose();
            }
        }
    }

    @OnlyIn(Dist.CLIENT)
    public void renderSingleOverlay(final RenderOverlayInfo info,
            final SignalTextRenderCache cache) {
        final String[] splitNames = cache.getSplitNames();
        final float[] nameWidths = cache.getNameWidth();
        final float signWidth = this.prop.signWidth;
        final float scale = this.prop.signScale;
        final float offsetX = this.prop.offsetX;
        final float offsetZ = this.prop.offsetY;

        info.stack.pushPose();
        // TODO Eig erst Translate, dann Scale
        info.stack.scale(-0.015f * scale, -0.015f * scale, 0.015f * scale);
        info.stack.translate(offsetX, 0, -4.2f + offsetZ);

        for (int j = 0; j < splitNames.length; j++) {
            final float center = (signWidth - nameWidths[j]) / 2;
            info.font.draw(info.stack, splitNames[j], (int) center - 10, j * 10,
                    cache.getTextColor());
        }
        info.stack.popPose();
    }

    @OnlyIn(Dist.CLIENT)
    private void renderSingleScaleOverlay(final RenderOverlayInfo info,
            final SignalTextRenderCache cache) {
        final float offsetX = this.prop.offsetX;
        final float offsetZ = this.prop.offsetY;

        info.stack.pushPose();
        info.stack.translate(offsetX * 0.015f, 0, offsetZ * 0.015f);
        info.stack.scale(-cache.getScale(), -cache.getScale(), 1);
        info.font.draw(info.stack, cache.getSplitNames()[0], -cache.getNameWidth()[0] / 2, 0,
                HexConverter.decodeARGB(this.prop.textColor));
        info.stack.popPose();
    }

    public Placementtool getPlacementtool() {
        return this.prop.placementtool;
    }

    public int getDefaultDamage() {
        return this.prop.defaultItemDamage;
    }

    @Override
    public ActionResultType use(final BlockState state, final World world, final BlockPos pos,
            final PlayerEntity player, final Hand hand, final BlockRayTraceResult result) {
        if (!(state.getBlock() instanceof Signal))
            return ActionResultType.FAIL;
        final SignalStateInfo stateInfo = new SignalStateInfo(world, pos, this);
        final Map<SEProperty, String> properties = SignalStateHandler.getStates(stateInfo);
        final boolean customname = canHaveCustomname(properties);
        final Item item = player.getItemInHand(Hand.MAIN_HAND).getItem();
        if (item.equals(OSItems.MANIPULATOR) && (canBeLinked() || customname)) {
            OpenSignalsMain.handler.invokeGui(Signal.class, player, world, pos, "signal");
            return ActionResultType.SUCCESS;
        }
        if (loadRedstoneOutput(world, stateInfo)) {
            world.blockUpdated(pos, state.getBlock());
            return ActionResultType.SUCCESS;
        }
        return ActionResultType.PASS;
    }

    @SuppressWarnings("unchecked")
    private boolean loadRedstoneOutput(final World worldIn, final SignalStateInfo info) {
        if (worldIn.isClientSide)
            return true;
        if (!this.prop.redstoneOutputs.isEmpty()) {
            final Map<SEProperty, String> properties = SignalStateHandler.getStates(info);
            for (final ValuePack pack : this.prop.redstoneOutputs) {
                if (properties.containsKey(pack.property) && pack.predicate.test(properties)) {
                    SignalStateHandler.setState(info, pack.property,
                            Boolean.toString(!Boolean.valueOf(properties.get(pack.property))));
                    return true;
                }
            }
        }
        return false;
    }

    public boolean hasRedstoneOut() {
        return !this.prop.redstoneOutputs.isEmpty() || !this.prop.redstoneOutputPacks.isEmpty();
    }

    @Override
    public boolean isSignalSource(final BlockState state) {
        return hasRedstoneOut();
    }

    @Override
    public int getSignal(final BlockState state, final IBlockReader getter, final BlockPos pos,
            final Direction direction) {
        return getDirectSignal(state, getter, pos, direction);
    }

    @SuppressWarnings("unchecked")
    @Override
    public int getDirectSignal(final BlockState blockState, final IBlockReader blockAccess,
            final BlockPos pos, final Direction side) {
        if (!hasRedstoneOut() || !(blockAccess instanceof World))
            return 0;
        final SignalStateInfo stateInfo = new SignalStateInfo((World) blockAccess, pos, this);
        final Map<SEProperty, String> properties = SignalStateHandler.getStates(stateInfo);
        for (final List<ValuePack> valuePacks : ImmutableList.of(this.prop.redstoneOutputPacks,
                this.prop.redstoneOutputs)) {
            for (final ValuePack pack : valuePacks) {
                if (properties.containsKey(pack.property) && pack.predicate.test(properties)
                        && !properties.get(pack.property)
                                .equalsIgnoreCase(pack.property.getDefault()))
                    return 15;
            }
        }
        return 0;
    }

    public void getUpdate(final World world, final BlockPos pos) {
        if (this.prop.sounds.isEmpty())
            return;

        final SignalStateInfo stateInfo = new SignalStateInfo(world, pos, this);
        SignalStateHandler.runTaskWhenSignalLoaded(stateInfo, (info, properties, _u) -> {
            final SoundProperty sound = getSound(properties);
            if (sound.duration < 1)
                return;
            if (sound.duration == 1) {
                world.playSound(null, pos, sound.state, SoundCategory.BLOCKS, 1.0F, 1.0F);
            } else if (world.getBlockTicks().hasScheduledTick(pos, this))
                return;
            else if (sound.predicate.test(properties)) {
                world.getBlockTicks().scheduleTick(pos, this, 1);
            }
        });
    }

    public SoundProperty getSound(final Map<SEProperty, String> map) {
        for (final SoundProperty property : this.prop.sounds) {
            if (property.predicate.test(map))
                return property;
        }
        return new SoundProperty(t -> true, null, 0);
    }

    @Override
    public void tick(final BlockState state, final ServerWorld world, final BlockPos pos,
            final Random rand) {
        if (this.prop.sounds.isEmpty() || world.isClientSide)
            return;
        final SignalStateInfo stateInfo = new SignalStateInfo(world, pos, this);
        SignalStateHandler.runTaskWhenSignalLoaded(stateInfo, (info, properties, _u) -> {
            final SoundProperty sound = getSound(properties);
            if (sound.duration <= 1)
                return;
            world.playSound(null, pos, sound.state, SoundCategory.BLOCKS, 1.0F, 1.0F);
            world.getBlockTicks().scheduleTick(pos, this, sound.duration);
        });
    }

    @Override
    public Optional<TileEntitySupplierWrapper> getSupplierWrapper() {
        return Optional.of(SUPPLIER);
    }

    public boolean hasAnimation() {
        return SignalAnimationConfigParser.ALL_ANIMATIONS.containsKey(this);
    }
}