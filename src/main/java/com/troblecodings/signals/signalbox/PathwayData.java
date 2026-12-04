package com.troblecodings.signals.signalbox;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import javax.annotation.Nullable;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.troblecodings.core.NBTWrapper;
import com.troblecodings.signals.OpenSignalsMain;
import com.troblecodings.signals.config.ConfigHandler;
import com.troblecodings.signals.core.BlockPosSignalHolder;
import com.troblecodings.signals.core.JsonEnumHolder;
import com.troblecodings.signals.core.ModeIdentifier;
import com.troblecodings.signals.core.StateInfo;
import com.troblecodings.signals.enums.EnumGuiMode;
import com.troblecodings.signals.enums.EnumPathUsage;
import com.troblecodings.signals.enums.PathType;
import com.troblecodings.signals.enums.PathwayRequestResult;
import com.troblecodings.signals.handler.SignalBoxHandler;
import com.troblecodings.signals.signalbox.debug.SignalBoxFactory;
import com.troblecodings.signals.signalbox.entrys.PathEntryType;
import com.troblecodings.signals.signalbox.entrys.PathOptionEntry;
import com.troblecodings.signals.tileentitys.IChunkLoadable;

import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.server.ServerWorld;

public class PathwayData {

    public static final PathwayData EMPTY_DATA = new PathwayData();

    private static final String LIST_OF_NODES = "listOfNodes";
    private static final String PATH_TYPE = "pathType";
    private static final String LIST_OF_PROTECTIONWAY_NODES = "listOfProtectionWayNodes";
    private static final String IS_INTERSIGNALBOX_PATHWAY = "isInterSignalBoxPathway";
    private static final boolean CAN_INPUT_BLOCK_SHUNTING_PATH =
            ConfigHandler.GENERAL.canInputBlockShuntingPath.get();

    protected SignalBoxGrid grid = null;
    private final Map<BlockPos, SignalBoxNode> mapOfResetPositions = new HashMap<>();
    private final Map<BlockPos, SignalBoxNode> mapOfBlockingPositions = new HashMap<>();
    private List<SignalBoxNode> listOfNodes = ImmutableList.of();
    private PathType type = PathType.NONE;
    private Point firstPoint = new Point(-1, -1);
    private Point lastPoint = new Point(-1, -1);
    private int speed = -1;
    private String zs2Value = "";
    private boolean zs6State = false;
    private int delay = 0;
    private Optional<MainSignalIdentifier> startSignal = Optional.empty();
    private Optional<MainSignalIdentifier> endSignal = Optional.empty();
    private Map<BlockPosSignalHolder, OtherSignalIdentifier> otherSignals = ImmutableMap.of();
    private List<OtherSignalIdentifier> preSignals = ImmutableList.of();
    private boolean emptyOrBroken = false;
    private List<SignalBoxNode> protectionWayNodes = ImmutableList.of();
    private BlockPos protectionWayReset = null;
    private int protectionWayResetDelay = 0;
    private List<ModeIdentifier> trainNumberDisplays = ImmutableList.of();
    private boolean isInterSignalBoxPW = false;

    private SignalBoxPathway pathway;

    public static PathwayData of(final SignalBoxGrid grid, final List<SignalBoxNode> pNodes,
            final PathType type) {
        final PathwayData data = SignalBoxFactory.getFactory().getPathwayData();
        data.prepareData(grid, pNodes, type);
        if (!data.checkForShuntingPath() || !data.checkForPreviousProtectionWay()
                || !data.checkForProtectionWay())
            return EMPTY_DATA;
        if (data.isEndOfInterSignalBox()) {
            final PathwayData otherData = data.requestInterSignalBoxPathway(grid);
            if (otherData == null || otherData.equals(EMPTY_DATA))
                return EMPTY_DATA;
            data.isInterSignalBoxPW = otherData.isInterSignalBoxPW = true;
            data.combineData(otherData);

            final InterSignalBoxPathway startPath = (InterSignalBoxPathway) data.createPathway();
            final InterSignalBoxPathway endPath = (InterSignalBoxPathway) otherData.createPathway();
            startPath.setOtherPathwayToBlock(endPath);
            endPath.setOtherPathwayToReset(startPath);
            otherData.grid.addPathway(otherData);
        }
        return data;
    }

    public static PathwayData of(final SignalBoxGrid grid, final NBTWrapper tag) {
        final PathwayData data = SignalBoxFactory.getFactory().getPathwayData();
        data.grid = grid;
        data.read(tag);
        return data;
    }

    public SignalBoxPathway createPathway() {
        if (pathway == null) {
            if (type.equals(PathType.SHUNTING)) {
                if (delay > 0) {
                    pathway = new DelayableShuntingPathway(this);
                } else {
                    pathway = new ShuntingPathway(this);
                }
            } else {
                final boolean isInterSignalBoxPathway = isInterSignalBoxPathway();
                if (delay > 0) {
                    if (isInterSignalBoxPathway) {
                        pathway = new DelayableInterSignalBoxPathway(this);
                    } else {
                        pathway = new DelayableSignalBoxPathway(this);
                    }
                } else if (isInterSignalBoxPathway) {
                    pathway = new InterSignalBoxPathway(this);
                } else {
                    pathway = new SignalBoxPathway(this);
                }
            }
        }
        return pathway;
    }

    private boolean checkForShuntingPath() {
        if (!type.equals(PathType.SHUNTING))
            return true;
        final Map<Point, Point> newNodes = new HashMap<>();
        Point previous = listOfNodes.get(listOfNodes.size() - 1).getPoint();
        for (int i = listOfNodes.size() - 2; i > 0; i--) {
            final Point oldPos = listOfNodes.get(i - 1).getPoint();
            final Point newPos = listOfNodes.get(i + 1).getPoint();
            final SignalBoxNode current = listOfNodes.get(i);
            final Path path = new Path(oldPos, newPos);
            newNodes.put(current.getPoint(), new Point(previous));
            previous = current.getPoint();
            final ModeSet mode = current.getMode(path);
            final PathOptionEntry option = current.getOption(mode).orElse(null);
            if (option == null) {
                continue;
            }
            final EnumPathUsage usage =
                    option.getEntry(PathEntryType.PATHUSAGE).orElse(EnumPathUsage.FREE);
            if (!(usage.equals(EnumPathUsage.FREE) || usage.equals(EnumPathUsage.PROTECTED))) {
                if (mode.mode.equals(EnumGuiMode.CROSSING))
                    return false;
                final ArrayList<SignalBoxNode> listOfNodes = new ArrayList<>();
                for (Point point = previous; point != null; point = newNodes.get(point)) {
                    listOfNodes.add(grid.getNode(point));
                }
                this.listOfNodes = ImmutableList.copyOf(listOfNodes);
                if (this.listOfNodes.size() < 3)
                    return false;
                this.initalize();
                break;
            }
            if (current.isUsedInDirection(oldPos, EnumPathUsage.PROTECTED)
                    || (CAN_INPUT_BLOCK_SHUNTING_PATH
                            && SignalBoxUtil.isPathBlocked(grid, current, path)))
                return false;
        }
        return true;
    }

    private boolean checkForProtectionWay() {
        if (!type.equals(PathType.NORMAL) || !endSignal.isPresent())
            return true;
        final MainSignalIdentifier signalIdent = endSignal.get();
        final PathOptionEntry option = grid.getNode(signalIdent.getPoint())
                .getOption(signalIdent.getModeSet()).orElse(null);
        final SignalBoxPathway next = grid.getPathwayByStartPoint(lastPoint);
        if ((option == null) || next != null && !next.isBlocked)
            return true;
        final Point protectionWayEnd =
                option.getEntry(PathEntryType.PROTECTIONWAY_END).orElse(lastPoint);
        if (lastPoint.equals(protectionWayEnd))
            return true;
        this.protectionWayNodes = ImmutableList
                .copyOf(SignalBoxUtil.requestProtectionWay(lastPoint, protectionWayEnd, grid));
        if (protectionWayNodes.isEmpty())
            return false;
        if (protectionWayNodes.size() < 3) {
            this.protectionWayNodes = ImmutableList.of();
            return true;
        }
        final AtomicInteger atomicDelay = new AtomicInteger(delay);
        protectionWayNodes.forEach(node -> node.getModes().forEach((mode, entry) -> {
            if (mode.mode.equals(EnumGuiMode.BUE)) {
                entry.getEntry(PathEntryType.DELAY)
                        .ifPresent(value -> atomicDelay.updateAndGet(in -> Math.max(in, value)));
            }
        }));
        this.delay = atomicDelay.get();
        return true;
    }

    private boolean checkForPreviousProtectionWay() {
        final SignalBoxPathway previous = grid.getPathwayByLastPoint(firstPoint);
        if (previous == null)
            return true;
        final PathwayData otherData = previous.data;
        if (otherData.protectionWayNodes.isEmpty())
            return true;
        final boolean containsAll = listOfNodes.containsAll(otherData.protectionWayNodes);
        if (containsAll) {
            otherData.protectionWayNodes = ImmutableList.of();
        }
        return containsAll;
    }

    protected boolean resetProtectionWay() {
        if (protectionWayNodes.isEmpty())
            return false;
        if (protectionWayResetDelay > 0) {
            new Thread(() -> {
                try {
                    Thread.sleep(protectionWayResetDelay * 1000);
                } catch (final InterruptedException e) {
                }
                final World world = pathway.tile.getLevel();
                world.getServer().execute(() -> pathway.loadTileAndExecute(tile -> {
                    final SignalBoxGrid grid = tile.getSignalBoxGrid();
                    final SignalBoxPathway pw = grid.getPathwayByLastPoint(getLastPoint());
                    if (pw == null)
                        return;
                    pw.directResetOfProtectionWay();
                    grid.tryNextPathways();
                }));
            }).start();
            return true;
        }
        directResetOfProtectionWay();
        return true;
    }

    protected boolean directResetOfProtectionWay() {
        if (protectionWayNodes.isEmpty())
            return false;
        forEachEntryProtectionWay((option, _u) -> {
            if (!option.getEntry(PathEntryType.PATHUSAGE).orElse(EnumPathUsage.FREE)
                    .equals(EnumPathUsage.PROTECTED))
                return;
            option.getEntry(PathEntryType.OUTPUT).ifPresent(pos -> SignalBoxHandler
                    .updateRedstoneOutput(new StateInfo(pathway.tile.getLevel(), pos), false));
            option.removeEntry(PathEntryType.PATHUSAGE);
        });
        removeProtectionWay();
        return true;
    }

    private void removeProtectionWay() {
        this.protectionWayNodes = ImmutableList.of();
    }

    private void prepareData(final SignalBoxGrid grid, final List<SignalBoxNode> pNodes,
            final PathType type) {
        this.grid = grid;
        this.listOfNodes = ImmutableList.copyOf(pNodes);
        this.type = Objects.requireNonNull(type);
        if (this.listOfNodes.size() < 2)
            throw new IndexOutOfBoundsException();
        if (this.type.equals(PathType.NONE))
            throw new IllegalArgumentException();
        this.initalize();
    }

    private void initalize() {
        final AtomicInteger atomic = new AtomicInteger(Integer.MAX_VALUE);
        final AtomicReference<Byte> zs2Value = new AtomicReference<>((byte) -1);
        final AtomicBoolean zs6State = new AtomicBoolean(false);
        final AtomicInteger delayAtomic = new AtomicInteger(0);
        final Map<BlockPosSignalHolder, OtherSignalIdentifier> otherBuilder = new HashMap<>();
        final Set<ModeIdentifier> trainNumberDisplays = new HashSet<>();
        mapOfBlockingPositions.clear();
        mapOfResetPositions.clear();
        foreachPath((path, node) -> {
            node.getOption(path).ifPresent(optionEntry -> {
                optionEntry.getEntry(PathEntryType.SPEED)
                        .ifPresent(value -> atomic.updateAndGet(in -> Math.min(in, value)));
                optionEntry.getEntry(PathEntryType.BLOCKING)
                        .ifPresent(position -> mapOfBlockingPositions.put(position, node));
                optionEntry.getEntry(PathEntryType.RESETING)
                        .ifPresent(position -> mapOfResetPositions.put(position, node));
                optionEntry.getEntry(PathEntryType.ZS2).ifPresent(value -> zs2Value.set(value));
                optionEntry.getEntry(PathEntryType.ZS6)
                        .ifPresent(value -> zs6State.set(value.booleanValue()));
                optionEntry.getEntry(PathEntryType.CONNECTED_TRAINNUMBER).ifPresent(ident -> {
                    final Optional<PathOptionEntry> entry = grid.getNodeChecked(ident.point)
                            .orElse(new SignalBoxNode(grid.getNetwork())).getOption(ident.mode);
                    if (entry.isPresent()) {
                        trainNumberDisplays.add(ident);
                    } else {
                        OpenSignalsMain.getLogger()
                                .warn("Removeing invalid linked train number field! Point:"
                                        + node.getPoint() + ", Identifier of false TrainNumber:"
                                        + ident);
                        optionEntry.removeEntry(PathEntryType.CONNECTED_TRAINNUMBER);
                    }
                });
            });
            final Rotation rotation =
                    SignalBoxUtil.getRotationFromDelta(node.getPoint().delta(path.point1));
            for (final EnumGuiMode mode : Arrays.asList(EnumGuiMode.VP, EnumGuiMode.RS,
                    EnumGuiMode.HP, EnumGuiMode.ZS3)) {
                final ModeSet modeSet = new ModeSet(mode, rotation);
                node.getOption(modeSet).ifPresent(
                        option -> option.getEntry(PathEntryType.SIGNAL).ifPresent(position -> {
                            final Optional<Boolean> repeaterOption =
                                    option.getEntry(PathEntryType.SIGNAL_REPEATER);
                            final OtherSignalIdentifier ident = new OtherSignalIdentifier(
                                    node.getPoint(), modeSet, position,
                                    repeaterOption.isPresent() && repeaterOption.get(), mode, grid);
                            final BlockPosSignalHolder holder = new BlockPosSignalHolder(position);
                            if (otherBuilder.containsKey(holder)) {
                                final OtherSignalIdentifier otherIdent = otherBuilder.get(holder);
                                if (ident.guiMode.ordinal() < otherIdent.guiMode.ordinal()) {
                                    otherBuilder.put(holder, ident);
                                    otherBuilder.put(new BlockPosSignalHolder(position, true),
                                            otherIdent);
                                } else {
                                    otherBuilder.put(new BlockPosSignalHolder(position, true),
                                            ident);
                                }
                            } else {
                                otherBuilder.put(holder, ident);
                            }
                        }));
            }
            node.getModes().forEach((mode, entry) -> {
                if (mode.mode.equals(EnumGuiMode.BUE)) {
                    entry.getEntry(PathEntryType.DELAY).ifPresent(
                            value -> delayAtomic.updateAndGet(in -> Math.max(in, value)));
                }
            });
        }, null);
        this.trainNumberDisplays = ImmutableList.copyOf(trainNumberDisplays);
        this.otherSignals = ImmutableMap.copyOf(otherBuilder);
        final SignalBoxNode firstNode = this.listOfNodes.get(this.listOfNodes.size() - 1);
        this.firstPoint = firstNode.getPoint();
        final MainSignalIdentifier firstPos = makeFromNext(type, firstNode,
                this.listOfNodes.get(this.listOfNodes.size() - 2), Rotation.NONE);
        final SignalBoxNode lastNode = this.listOfNodes.get(0);
        this.lastPoint = lastNode.getPoint();
        final MainSignalIdentifier lastPos =
                makeFromNext(type, lastNode, this.listOfNodes.get(1), Rotation.CLOCKWISE_180);
        if (lastPos != null) {
            endSignal = Optional.of(lastPos);
            final PathOptionEntry option =
                    grid.getNode(lastPos.getPoint()).getOption(lastPos.getModeSet()).orElse(null);
            this.protectionWayReset =
                    option.getEntry(PathEntryType.PROTECTIONWAY_RESET).orElse(null);
            this.protectionWayResetDelay = option.getEntry(PathEntryType.DELAY).orElse(0);
        }
        if (firstPos != null) {
            startSignal = Optional.of(firstPos);
            final PathOptionEntry entry =
                    grid.getNode(firstPos.getPoint()).getOption(firstPos.getModeSet()).orElse(null);
            final List<ModeIdentifier> posIdents = getPreSignalData(entry, grid);
            this.preSignals = ImmutableList.copyOf(posIdents.stream().map(ident -> {
                final PathOptionEntry vpEntry =
                        grid.getNode(ident.getPoint()).getOption(ident.getModeSet())
                                .orElse(SignalBoxFactory.getFactory().getEntry());
                return new OtherSignalIdentifier(ident.getPoint(), ident.getModeSet(), ident.pos,
                        vpEntry.getEntry(PathEntryType.SIGNAL_REPEATER).orElse(false),
                        EnumGuiMode.VP, grid);
            }).filter(ident -> ident.pos != null).collect(Collectors.toList()));
        } else {
            startSignal = Optional.empty();
            preSignals = ImmutableList.of();
        }
        this.speed = atomic.get();
        this.zs2Value = JsonEnumHolder.ZS32.getObjFromID(Byte.toUnsignedInt(zs2Value.get()));
        this.zs6State = zs6State.get();
        this.delay = delayAtomic.get();
    }

    private List<ModeIdentifier> getPreSignalData(final PathOptionEntry signalOption,
            final SignalBoxGrid grid) {
        final List<ModeIdentifier> idents =
                signalOption.getEntry(PathEntryType.PRESIGNALS).orElseGet(() -> new ArrayList<>());
        if (idents.removeIf(ident -> !grid.getNodeChecked(ident.point)
                .orElseGet(() -> new SignalBoxNode(grid.getNetwork())).has(ident.mode))) {
            signalOption.setEntry(PathEntryType.PRESIGNALS, idents);
        }
        return idents;
    }

    private MainSignalIdentifier makeFromNext(final PathType type, final SignalBoxNode first,
            final SignalBoxNode next, final Rotation pRotation) {
        final Point delta = first.getPoint().delta(next.getPoint());
        final Rotation rotation = SignalBoxUtil.getRotationFromDelta(delta).getRotated(pRotation);
        for (final EnumGuiMode mode : type.getModes()) {
            final ModeSet modeSet = new ModeSet(mode, rotation);
            final BlockPos possiblePosition = first.getOption(modeSet)
                    .flatMap(option -> option.getEntry(PathEntryType.SIGNAL)).orElse(null);
            if (possiblePosition != null)
                return new MainSignalIdentifier(first.getPoint(), modeSet, possiblePosition, grid);
        }
        return null;
    }

    protected void foreachEntry(final Consumer<PathOptionEntry> consumer,
            final @Nullable Point point) {
        foreachEntry((entry, _u) -> consumer.accept(entry), point);
    }

    protected void foreachEntry(final BiConsumer<PathOptionEntry, SignalBoxNode> consumer) {
        foreachEntry(consumer, null);
    }

    protected void foreachPath(final BiConsumer<Path, SignalBoxNode> consumer,
            final @Nullable Point point) {
        for (int i = listOfNodes.size() - 2; i > 0; i--) {
            final Point oldPos = listOfNodes.get(i - 1).getPoint();
            final Point newPos = listOfNodes.get(i + 1).getPoint();
            final SignalBoxNode current = listOfNodes.get(i);
            consumer.accept(new Path(oldPos, newPos), current);
            if (current.getPoint().equals(point)) {
                break;
            }
        }
    }

    protected void forEachEntryProtectionWay(
            final BiConsumer<PathOptionEntry, SignalBoxNode> consumer) {
        for (int i = protectionWayNodes.size() - 2; i > 0; i--) {
            final Point oldPos = protectionWayNodes.get(i - 1).getPoint();
            final Point newPos = protectionWayNodes.get(i + 1).getPoint();
            final SignalBoxNode current = protectionWayNodes.get(i);
            final PathOptionEntry entry = current.getOption(new Path(oldPos, newPos)).get();
            consumer.accept(entry, current);
        }
    }

    protected void foreachEntry(final BiConsumer<PathOptionEntry, SignalBoxNode> consumer,
            final @Nullable Point point) {
        foreachPath((path, current) -> current.getOption(path)
                .ifPresent(entry -> consumer.accept(entry, current)), point);
    }

    private static final Function<SignalBoxNode, NBTWrapper> NODE_WRAPPER_FUNC = (node) -> {
        final NBTWrapper entry = new NBTWrapper();
        node.getPoint().write(entry);
        return entry;
    };

    public void write(final NBTWrapper tag) {
        tag.putList(LIST_OF_NODES, listOfNodes.stream().map(NODE_WRAPPER_FUNC)::iterator);
        tag.putList(LIST_OF_PROTECTIONWAY_NODES,
                protectionWayNodes.stream().map(NODE_WRAPPER_FUNC)::iterator);
        tag.putString(PATH_TYPE, this.type.name());
        tag.putBoolean(IS_INTERSIGNALBOX_PATHWAY, isInterSignalBoxPW);
    }

    public void read(final NBTWrapper tag) {
        this.listOfNodes = getNodesFromNBT(tag, LIST_OF_NODES);
        this.type = PathType.valueOf(tag.getString(PATH_TYPE));
        this.initalize();
        if (tag.contains(IS_INTERSIGNALBOX_PATHWAY)) {
            this.isInterSignalBoxPW = tag.getBoolean(IS_INTERSIGNALBOX_PATHWAY);
        } else {
            this.isInterSignalBoxPW = isStartOfInterSignalBox() || isEndOfInterSignalBox();
        }
        if (tag.contains(LIST_OF_PROTECTIONWAY_NODES)) {
            this.protectionWayNodes = getNodesFromNBT(tag, LIST_OF_PROTECTIONWAY_NODES);
        } else if (!checkForProtectionWay()) {
            this.emptyOrBroken = true;
        }
    }

    private List<SignalBoxNode> getNodesFromNBT(final NBTWrapper tag, final String keyNBT) {
        final com.google.common.collect.ImmutableList.Builder<SignalBoxNode> nodeBuilder =
                ImmutableList.builder();
        tag.getList(keyNBT).forEach(nodeNBT -> {
            final SignalBoxNode node = getNodeFromNBT(nodeNBT);
            if (node == null)
                return;
            nodeBuilder.add(node);
        });
        return nodeBuilder.build();
    }

    private SignalBoxNode getNodeFromNBT(final NBTWrapper nodeNBT) {
        final Map<Point, SignalBoxNode> modeGrid = grid.modeGrid;
        final Point point = new Point();
        point.read(nodeNBT);
        final SignalBoxNode node = modeGrid.get(point);
        if (node == null) {
            OpenSignalsMain.getLogger().error("Detecting broken pathway at {}!", point.toString());
            this.emptyOrBroken = true;
            return null;
        }
        return node;
    }

    public boolean tryBlock(final BlockPos position) {
        return mapOfBlockingPositions.containsKey(position);
    }

    public SignalBoxNode tryReset(final BlockPos positon) {
        return mapOfResetPositions.get(positon);
    }

    public boolean canResetProtectionWay(final BlockPos pos) {
        return pos.equals(protectionWayReset) || this.emptyOrBroken;
    }

    public boolean totalPathwayReset(final @Nullable Point point) {
        if (point == null || point.equals(this.getLastPoint())
                || point.equals(this.listOfNodes.get(1).getPoint())) {
            emptyOrBroken = true;
            return true;
        }
        return false;
    }

    public void compact(final Point point) {
        final Map<Point, SignalBoxNode> modeGrid = grid.getModeGrid();
        this.listOfNodes = ImmutableList.copyOf(
                this.listOfNodes.subList(0, this.listOfNodes.indexOf(modeGrid.get(point)) + 1));
        this.initalize();
    }

    public Map<BlockPosSignalHolder, OtherSignalIdentifier> getOtherSignals() {
        return otherSignals;
    }

    public List<OtherSignalIdentifier> getPreSignals() {
        return preSignals;
    }

    public MainSignalIdentifier getStartSignal() {
        return startSignal.orElse(null);
    }

    public MainSignalIdentifier getEndSignal() {
        return endSignal.orElse(null);
    }

    private boolean isStartOfInterSignalBox() {
        final SignalBoxNode startNode = listOfNodes.get(listOfNodes.size() - 1);
        return startNode.containsInConnection();
    }

    private boolean isEndOfInterSignalBox() {
        final SignalBoxNode endNode = listOfNodes.get(0);
        return endNode.containsOutConnection();
    }

    public boolean isInterSignalBoxPathway() {
        return isInterSignalBoxPW;
    }

    public boolean isEmpty() {
        return listOfNodes.isEmpty();
    }

    private void combineData(final PathwayData other) {
        final int minSpeed = Math.min(speed, other.speed);
        this.speed = minSpeed;
        other.speed = minSpeed;
        final int maxDelay = Math.max(delay, other.delay);
        this.delay = maxDelay;
        other.delay = maxDelay;
        other.zs2Value = this.zs2Value;
        other.zs6State = this.zs6State;
    }

    private PathwayData requestInterSignalBoxPathway(final SignalBoxGrid grid) {
        final AtomicReference<PathwayData> returnResult = new AtomicReference<>(EMPTY_DATA);
        final IChunkLoadable chunkLoader = new IChunkLoadable() {
        };
        final SignalBoxNode endNode = listOfNodes.get(0);
        PathOptionEntry outConnectionEntry = null;
        for (final Rotation rot : Rotation.values()) {
            final Optional<PathOptionEntry> entry =
                    endNode.getOption(new ModeSet(EnumGuiMode.OUT_CONNECTION, rot));
            if (entry.isPresent()) {
                outConnectionEntry = entry.get();
                break;
            }
        }
        if (outConnectionEntry == null)
            return EMPTY_DATA;
        final Optional<BlockPos> otherPos = outConnectionEntry.getEntry(PathEntryType.SIGNALBOX);
        final Optional<Point> otherStartPoint = outConnectionEntry.getEntry(PathEntryType.POINT);
        if (!otherPos.isPresent() || !otherStartPoint.isPresent())
            return EMPTY_DATA;
        chunkLoader.loadChunkAndGetTile(SignalBoxTileEntity.class,
                (ServerWorld) grid.tile.getLevel(), otherPos.get(), (endTile, _u2) -> {
                    final SignalBoxGrid endGrid = endTile.getSignalBoxGrid();
                    final SignalBoxNode otherStartNode = endGrid.getNode(otherStartPoint.get());
                    if (otherStartNode == null)
                        return;
                    PathOptionEntry inConnectionEntry = null;
                    for (final Rotation rot : Rotation.values()) {
                        final Optional<PathOptionEntry> entry = otherStartNode
                                .getOption(new ModeSet(EnumGuiMode.IN_CONNECTION, rot));
                        if (entry.isPresent()) {
                            inConnectionEntry = entry.get();
                            break;
                        }
                    }
                    if (inConnectionEntry == null)
                        return;
                    final Optional<Point> otherEndPoint =
                            inConnectionEntry.getEntry(PathEntryType.POINT);
                    if (!otherEndPoint.isPresent())
                        return;
                    final PathwayRequestResult endRequeset = SignalBoxUtil.requestPathway(endGrid,
                            otherStartPoint.get(), otherEndPoint.get(), PathType.NORMAL);
                    if (endRequeset.wasSuccesfull()) {
                        returnResult.set(endRequeset.getPathwayData());
                    }
                });
        return returnResult.get();
    }

    public int getSpeed() {
        return speed;
    }

    public int getDelay() {
        return delay;
    }

    public String getZS2Value() {
        return zs2Value;
    }

    public boolean getZS6State() {
        return zs6State;
    }

    public PathType getPathType() {
        return type;
    }

    /**
     * Getter for the first point of this pathway
     *
     * @return the firstPoint
     */
    public Point getFirstPoint() {
        return firstPoint;
    }

    /**
     * @return the lastPoint
     */
    public Point getLastPoint() {
        return lastPoint;
    }

    /**
     * @return the emptyOrBroken
     */
    public boolean isEmptyOrBroken() {
        return emptyOrBroken;
    }

    /**
     * @return the listOfNodes
     */
    public List<SignalBoxNode> getListOfNodes() {
        return listOfNodes;
    }

    public List<SignalBoxNode> getProtectionWayNodes() {
        return protectionWayNodes;
    }

    public SignalBoxGrid getGrid() {
        return grid;
    }

    public List<ModeIdentifier> getTrainNumberDisplays() {
        return trainNumberDisplays;
    }

    @Override
    public int hashCode() {
        return Objects.hash(firstPoint, lastPoint, listOfNodes);
    }

    @Override
    public boolean equals(final Object obj) {
        if (this == obj)
            return true;
        if ((obj == null) || (getClass() != obj.getClass()))
            return false;
        PathwayData other = (PathwayData) obj;
        return Objects.equals(firstPoint, other.firstPoint)
                && Objects.equals(lastPoint, other.lastPoint)
                && Objects.equals(listOfNodes, other.listOfNodes);
    }

    @Override
    public String toString() {
        return "PathwayData [firstPoint=" + firstPoint + ",lastPoint=" + lastPoint + ",listOfNodes="
                + listOfNodes + "]";
    }
}
