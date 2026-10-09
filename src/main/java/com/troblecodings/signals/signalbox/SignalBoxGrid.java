package com.troblecodings.signals.signalbox;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Maps;
import com.troblecodings.core.NBTWrapper;
import com.troblecodings.core.ReadBuffer;
import com.troblecodings.core.WriteBuffer;
import com.troblecodings.core.interfaces.INetworkSaveable;
import com.troblecodings.core.interfaces.ISaveable;
import com.troblecodings.signals.OpenSignalsMain;
import com.troblecodings.signals.blocks.CombinedRedstoneInput;
import com.troblecodings.signals.core.ModeIdentifier;
import com.troblecodings.signals.core.NetworkBufferWrappers;
import com.troblecodings.signals.core.RedstoneUpdatePacket;
import com.troblecodings.signals.core.StateInfo;
import com.troblecodings.signals.core.SubsidiaryState;
import com.troblecodings.signals.core.TrainNumber;
import com.troblecodings.signals.enums.EnumGuiMode;
import com.troblecodings.signals.enums.EnumPathUsage;
import com.troblecodings.signals.enums.PathType;
import com.troblecodings.signals.enums.PathwayRequestResult;
import com.troblecodings.signals.enums.PathwayRequestResult.PathwayRequestMode;
import com.troblecodings.signals.guis.ContainerSignalBox;
import com.troblecodings.signals.handler.SignalBoxHandler;
import com.troblecodings.signals.network.SignalBoxNetworkHandler;
import com.troblecodings.signals.signalbox.debug.SignalBoxFactory;
import com.troblecodings.signals.signalbox.entrys.IPathEntry;
import com.troblecodings.signals.signalbox.entrys.PathEntryType;
import com.troblecodings.signals.signalbox.entrys.PathOptionEntry;

import net.minecraft.util.math.BlockPos;

public class SignalBoxGrid implements INetworkSaveable, ISaveable {

    private static final String NODE_LIST = "nodeList";
    private static final String SUBSIDIARY_LIST = "subsidiaryList";
    private static final String SUBSIDIARY_COUNTER = "subsidiaryCounter";
    private static final String PATHWAY_LIST = "pathwayList";
    private static final String NEXT_PATHWAYS = "nextPathways";
    private static final String START_POINT = "startPoint";
    private static final String END_POINT = "endPoint";
    private static final String PATH_TYPE = "pathType";

    private static final int MAX_COUNTS = 9999;

    /**
     * Width and height of the grid in tiles
     */
    public static final int GRID_SIZE = 100;

    protected final Map<Point, SignalBoxPathway> startsToPath = new HashMap<>();
    protected final Map<Point, SignalBoxPathway> endsToPath = new HashMap<>();
    protected final Map<Map.Entry<Point, Point>, PathType> nextPathways = new HashMap<>();
    protected final Map<Point, SignalBoxNode> modeGrid = new HashMap<>();
    protected final SignalBoxFactory factory;
    protected SignalBoxTileEntity tile;
    private int counter;
    private final SignalBoxNetworkHandler network = new SignalBoxNetworkHandler();

    public SignalBoxGrid() {
        this(SignalBoxFactory.getFactory());
    }

    public SignalBoxGrid(final SignalBoxFactory factory) {
        this.factory = factory;
    }

    public void setTile(final SignalBoxTileEntity tile) {
        this.tile = tile;
        startsToPath.values().forEach(pw -> pw.setTile(tile));
    }

    public void onLoad() {
        startsToPath.values().forEach(pw -> pw.onLoad());
    }

    public void updatePathwayToAutomatic(final Point point) {
        final SignalBoxPathway pathway = startsToPath.get(point);
        if (pathway == null) {
            OpenSignalsMain.getLogger().warn("No pathway to update automatic at [" + point + "]!");
            return;
        }
        pathway.updatePathwayToAutomatic();
    }

    private void onWayAdd(final SignalBoxPathway pathway) {
        startsToPath.put(pathway.getFirstPoint(), pathway);
        endsToPath.put(pathway.getLastPoint(), pathway);
        updatePrevious(pathway);
    }

    public boolean resetPathway(final Point p1) {
        if (startsToPath.isEmpty())
            return false;
        final SignalBoxPathway pathway = startsToPath.get(p1);
        if (pathway == null) {
            if (checkManuellResetOfProtectionWay(p1)) {
                tryNextPathways();
                return true;
            }
            OpenSignalsMain.getLogger().warn("No Pathway to reset on [" + p1 + "]!");
            return false;
        }
        resetPathway(pathway);
        tryNextPathways();
        return true;
    }

    private boolean checkManuellResetOfProtectionWay(final Point p1) {
        final SignalBoxPathway pathway = endsToPath.get(p1);
        if (pathway == null)
            return false;
        return pathway.directResetOfProtectionWay();
    }

    protected void resetPathway(final SignalBoxPathway pathway) {
        pathway.resetPathway();
        updatePrevious(pathway);
        this.startsToPath.remove(pathway.getFirstPoint());
        this.endsToPath.remove(pathway.getLastPoint());
        pathway.postReset();
    }

    public void updateMode(final Point point, final ModeSet mode) {
        final SignalBoxNode node =
                this.modeGrid.computeIfAbsent(point, p -> new SignalBoxNode(p, network));
        if (!node.has(mode)) {
            node.add(mode);
        } else {
            node.remove(mode);
        }
        node.post();
    }

    /**
     * Checks if all nodes in the given area can be moved by the given offset. The area includes
     * both corners and the corners can be given in any order. The move is not possible if a node
     * would leave the grid or would land on a node that is not part of the moved area.
     *
     * @param corner1 first corner of the area
     * @param corner2 opposite corner of the area
     * @param dx offset in x direction
     * @param dy offset in y direction
     * @return true if {@link #moveArea(Point, Point, int, int)} would succeed
     */
    public boolean canMoveArea(final Point corner1, final Point corner2, final int dx,
            final int dy) {
        if ((dx == 0 && dy == 0) || Math.abs(dx) >= GRID_SIZE || Math.abs(dy) >= GRID_SIZE)
            return false;
        final Area area = new Area(corner1, corner2);
        for (final SignalBoxNode node : getNodesInArea(area)) {
            final int newX = node.getPoint().getX() + dx;
            final int newY = node.getPoint().getY() + dy;
            if (newX < 0 || newY < 0 || newX >= GRID_SIZE || newY >= GRID_SIZE)
                return false;
            final Point target = new Point(newX, newY);
            if (area.contains(target))
                continue;
            final SignalBoxNode other = modeGrid.get(target);
            if (other != null && !other.isEmpty())
                return false;
        }
        return true;
    }

    /**
     * Moves all nodes in the given area by the given offset. All data of the nodes is moved with
     * them and references to moved nodes (protection way end, in connection point and connected
     * train numbers) are updated. This method does not send anything over the network, client
     * and server both have to call it.
     *
     * @param corner1 first corner of the area
     * @param corner2 opposite corner of the area
     * @param dx offset in x direction
     * @param dy offset in y direction
     * @return true if the area was moved
     */
    public boolean moveArea(final Point corner1, final Point corner2, final int dx,
            final int dy) {
        if (!canMoveArea(corner1, corner2, dx, dy))
            return false;
        final Area area = new Area(corner1, corner2);
        final List<SignalBoxNode> nodes = getNodesInArea(area);
        nodes.forEach(node -> modeGrid.remove(node.getPoint()));
        nodes.forEach(node -> {
            final Point newPoint =
                    new Point(node.getPoint().getX() + dx, node.getPoint().getY() + dy);
            modeGrid.put(newPoint, node.copyTo(newPoint));
        });
        updateMovedReferences(area, dx, dy);
        return true;
    }

    private List<SignalBoxNode> getNodesInArea(final Area area) {
        return modeGrid.values().stream()
                .filter(node -> !node.isEmpty() && area.contains(node.getPoint()))
                .collect(Collectors.toList());
    }

    private void updateMovedReferences(final Area area, final int dx, final int dy) {
        modeGrid.values().forEach(node -> node.getModes().forEach((modeSet, option) -> {
            // The point of an out connection belongs to another signalbox
            if (modeSet.mode.equals(EnumGuiMode.IN_CONNECTION)) {
                updateMovedPoint(option, PathEntryType.POINT, area, dx, dy);
            }
            updateMovedPoint(option, PathEntryType.PROTECTIONWAY_END, area, dx, dy);
            option.getEntry(PathEntryType.CONNECTED_TRAINNUMBER).ifPresent(ident -> {
                if (ident.point == null || !area.contains(ident.point))
                    return;
                final IPathEntry<ModeIdentifier> entry =
                        PathEntryType.CONNECTED_TRAINNUMBER.newValue();
                entry.setValue(new ModeIdentifier(
                        new Point(ident.point.getX() + dx, ident.point.getY() + dy), ident.mode));
                option.addEntry(PathEntryType.CONNECTED_TRAINNUMBER, entry);
            });
        }));
    }

    private static void updateMovedPoint(final PathOptionEntry option,
            final PathEntryType<Point> type, final Area area, final int dx, final int dy) {
        option.getEntry(type).ifPresent(point -> {
            if (!area.contains(point))
                return;
            final IPathEntry<Point> entry = type.newValue();
            entry.setValue(new Point(point.getX() + dx, point.getY() + dy));
            option.addEntry(type, entry);
        });
    }

    private static final class Area {

        private final int minX;
        private final int maxX;
        private final int minY;
        private final int maxY;

        private Area(final Point corner1, final Point corner2) {
            this.minX = Math.min(corner1.getX(), corner2.getX());
            this.maxX = Math.max(corner1.getX(), corner2.getX());
            this.minY = Math.min(corner1.getY(), corner2.getY());
            this.maxY = Math.max(corner1.getY(), corner2.getY());
        }

        private boolean contains(final Point point) {
            return point.getX() >= minX && point.getX() <= maxX && point.getY() >= minY
                    && point.getY() <= maxY;
        }
    }

    public void setUpNetwork(final ContainerSignalBox container) {
        network.setUpNetwork(container);
    }

    public void removeNetwork() {
        network.removeNetwork();
    }

    public SignalBoxNetworkHandler getNetwork() {
        return network;
    }

    public PathwayRequestResult requestWay(final Point p1, final Point p2, final PathType type) {
        final PathwayRequestResult result = SignalBoxUtil.requestPathway(this, p1, p2, type);
        if (!result.wasSuccesfull()) {
            if (result.getMode().equals(PathwayRequestMode.PASS))
                return PathwayRequestResult.getByMode(PathwayRequestMode.NO_PATH);
            return result;
        }
        final PathwayData data = result.getPathwayData();
        if (checkPathwayData(data))
            return PathwayRequestResult.getByMode(PathwayRequestMode.ALREADY_USED);
        if (data.isEmpty())
            return PathwayRequestResult.getByMode(PathwayRequestMode.NO_PATH);
        addPathway(data);
        return result;
    }

    private boolean checkPathwayData(final PathwayData data) {
        return startsToPath.containsKey(data.getFirstPoint())
                || endsToPath.containsKey(data.getLastPoint());
    }

    protected void addPathway(final PathwayData data) {
        final SignalBoxPathway way = data.createPathway();
        way.setTile(tile);
        way.deactivateAllOutputsOnPathway();
        way.setSignalBoxGrid(this);
        way.setUpPathwayStatus();
        way.updatePathwaySignals();
        onWayAdd(way);
    }

    protected void updatePrevious(final SignalBoxPathway pathway) {
        SignalBoxPathway previousPath = pathway;
        int count = 0;
        while ((previousPath = endsToPath.get(previousPath.getFirstPoint())) != null) {
            if (count > endsToPath.size()) {
                break;
            }
            previousPath.setSignals();
            count++;
        }
        if (count == 0) {
            if (OpenSignalsMain.isDebug()) {
                OpenSignalsMain.getLogger().debug("Could not find previous! " + pathway);
            }
        }
    }

    public void resetAllPathways() {
        ImmutableSet.copyOf(this.startsToPath.values()).forEach(this::resetPathway);
        clearPaths();
    }

    public void resetAllSignals() {
        this.startsToPath.values().forEach(pathway -> pathway.resetAllSignals());
    }

    private void clearPaths() {
        startsToPath.clear();
        endsToPath.clear();
        nextPathways.clear();
    }

    public List<Point> getAllInConnections() {
        return modeGrid.values().stream().filter(SignalBoxNode::containsInConnection)
                .map(SignalBoxNode::getPoint).collect(Collectors.toList());
    }

    public void updateInput(final RedstoneUpdatePacket update) {
        final List<SignalBoxPathway> nodeCopy = ImmutableList.copyOf(startsToPath.values());
        if (update.block instanceof CombinedRedstoneInput) {
            if (update.state) {
                tryBlock(nodeCopy, update.pos);
            } else {
                tryReset(nodeCopy, update.pos);
            }
        } else {
            tryBlock(nodeCopy, update.pos);
            tryReset(nodeCopy, update.pos);
        }
        tile.setChanged();
    }

    private void tryBlock(final List<SignalBoxPathway> pathways, final BlockPos pos) {
        pathways.forEach(pathway -> {
            if (pathway.tryBlock(pos)) {
                updatePrevious(pathway);
            }

        });
    }

    private void tryReset(final List<SignalBoxPathway> pathways, final BlockPos pos) {
        pathways.forEach(pathway -> {
            final Point first = pathway.getFirstPoint();
            final Optional<Point> optPoint = pathway.tryReset(pos);
            if (optPoint.isPresent()) {
                if (pathway.isEmptyOrBroken()) {
                    resetPathway(pathway);
                    pathway.checkReRequest();
                } else {
                    pathway.compact(optPoint.get());
                    this.startsToPath.remove(first);
                    this.startsToPath.put(pathway.getFirstPoint(), pathway);
                }
            }
            pathway.checkResetOfProtectionWay(pos);
        });
        tryNextPathways();
    }

    private boolean executingTryNextPWs = false;

    private void tryNextPathways() {
        if (executingTryNextPWs)
            return;
        executingTryNextPWs = true;
        ImmutableMap.copyOf(nextPathways).forEach((pointEntry, type) -> {
            final PathwayRequestResult request =
                    requestWay(pointEntry.getKey(), pointEntry.getValue(), type);
            if (request.wasSuccesfull()) {
                nextPathways.remove(pointEntry);
                network.sendRemoveSavedPathway(pointEntry.getKey(), pointEntry.getValue());
            }
        });
        executingTryNextPWs = false;
    }

    public Map<Map.Entry<Point, Point>, PathType> getNextPathways() {
        return ImmutableMap.copyOf(nextPathways);
    }

    public boolean addNextPathway(final Point start, final Point end, final PathType type) {
        final Map.Entry<Point, Point> entry = Maps.immutableEntry(start, end);
        if (!nextPathways.containsKey(entry)) {
            final SignalBoxPathway pw = startsToPath.get(start);
            if (pw != null && pw.isInterSignalBoxPathway())
                return false;
            nextPathways.put(entry, type);
            return true;
        }
        return false;
    }

    public SignalBoxPathway getPathwayByStartPoint(final Point start) {
        return startsToPath.get(start);
    }

    public SignalBoxPathway getPathwayByLastPoint(final Point end) {
        return endsToPath.get(end);
    }

    public void updateTrainNumber(final Point point, final TrainNumber number) {
        final SignalBoxNode node =
                modeGrid.computeIfAbsent(point, p -> new SignalBoxNode(p, network));
        startsToPath.values().forEach(pathway -> pathway.checkTrainNumberUpdate(number, node));
        tile.setChanged();
    }

    public void removeNextPathway(final Point start, final Point end) {
        nextPathways.remove(Maps.immutableEntry(start, end));
    }

    @Override
    public void write(final NBTWrapper tag) {
        tag.putList(NODE_LIST,
                modeGrid.values().stream().filter(node -> !node.isEmpty()).map(node -> {
                    final NBTWrapper nodeTag = new NBTWrapper();
                    node.write(nodeTag);
                    return nodeTag;
                })::iterator);
        tag.putInteger(SUBSIDIARY_COUNTER, counter);
    }

    public void writePathways(final NBTWrapper tag) {
        if (!startsToPath.isEmpty()) {
            tag.putList(PATHWAY_LIST, startsToPath.values().stream()
                    .filter(pw -> !pw.isEmptyOrBroken()).map(pathway -> {
                        final NBTWrapper path = new NBTWrapper();
                        pathway.write(path);
                        return path;
                    })::iterator);
        }
        if (!nextPathways.isEmpty()) {
            tag.putList(NEXT_PATHWAYS, nextPathways.entrySet().stream().map(entry -> {
                final NBTWrapper wrapper = new NBTWrapper();
                final NBTWrapper start = new NBTWrapper();
                entry.getKey().getKey().write(start);
                final NBTWrapper end = new NBTWrapper();
                entry.getKey().getValue().write(end);
                wrapper.putWrapper(START_POINT, start);
                wrapper.putWrapper(END_POINT, end);
                wrapper.putString(PATH_TYPE, entry.getValue().name());
                return wrapper;
            })::iterator);
        }
    }

    @Override
    public void read(final NBTWrapper tag) {
        modeGrid.clear();
        tag.getList(NODE_LIST).forEach(comp -> {
            final SignalBoxNode node = new SignalBoxNode(network);
            node.read(comp);
            modeGrid.put(node.getPoint(), node);
            final List<NBTWrapper> subsidiaryTags = comp.getList(SUBSIDIARY_LIST);
            if (subsidiaryTags == null)
                return;
            subsidiaryTags.forEach(subsidiaryTag -> {
                final ModeSet mode = new ModeSet(subsidiaryTag);
                final SubsidiaryState entry = SubsidiaryState.of(subsidiaryTag);
                node.setSubsidiaryState(mode, entry);
            });
        });
        counter = tag.getInteger(SUBSIDIARY_COUNTER);
    }

    public void readPathways(final NBTWrapper tag) {
        if (tag.contains(PATHWAY_LIST)) {
            clearPaths();
            tag.getList(PATHWAY_LIST).forEach(comp -> {
                final PathwayData data = PathwayData.of(this, comp);
                final SignalBoxPathway pathway = data.createPathway();
                pathway.setSignalBoxGrid(this);
                pathway.setTile(tile);
                pathway.read(comp);
                if (pathway.isEmptyOrBroken()) {
                    OpenSignalsMain.getLogger()
                            .error("Remove empty or broken pathway, try to recover!");
                    return;
                }
                onWayAdd(pathway);
                pathway.postRead(comp);
            });
        }
        if (tag.contains(NEXT_PATHWAYS)) {
            tag.getList(NEXT_PATHWAYS).forEach(comp -> {
                final Point start = new Point();
                start.read(comp.getWrapper(START_POINT));
                final Point end = new Point();
                end.read(comp.getWrapper(END_POINT));
                if (comp.contains(PATH_TYPE)) {
                    nextPathways.put(Maps.immutableEntry(start, end),
                            PathType.valueOf(comp.getString(PATH_TYPE)));
                } else {
                    nextPathways.put(Maps.immutableEntry(start, end),
                            SignalBoxUtil.getPathTypeFrom(modeGrid.get(start), modeGrid.get(end)));
                }
            });
        }
    }

    @Override
    public int hashCode() {
        return Objects.hash(modeGrid, tile);
    }

    @Override
    public boolean equals(final Object obj) {
        if (this == obj)
            return true;
        if ((obj == null) || (getClass() != obj.getClass()))
            return false;
        final SignalBoxGrid other = (SignalBoxGrid) obj;
        return Objects.equals(modeGrid, other.modeGrid) && Objects.equals(tile, other.tile);
    }

    @Override
    public String toString() {
        return "SignalBoxGrid [modeGrid=" + modeGrid.entrySet().stream()
                .map(entry -> entry.toString()).collect(Collectors.joining("\n")) + "]";
    }

    public SignalBoxNode getNode(final Point point) {
        return modeGrid.get(point);
    }

    public SignalBoxNode getOrCreateNode(final Point point) {
        return modeGrid.computeIfAbsent(point, p -> new SignalBoxNode(p, network));
    }

    public Optional<SignalBoxNode> getNodeChecked(final Point point) {
        return Optional.ofNullable(getNode(point));
    }

    public List<SignalBoxNode> getNodes() {
        return ImmutableList.copyOf(this.modeGrid.values());
    }

    public int getCurrentCounter() {
        return counter;
    }

    public void count() {
        setCounter(this.counter + 1);
    }

    public void setCounter(final int counter) {
        this.counter = (counter < MAX_COUNTS ? counter : 0);
        network.sendCounter();
    }

    public void setCounterFromNetwork(final int counter) {
        this.counter = counter;
    }

    protected Map<Point, SignalBoxNode> getModeGrid() {
        return modeGrid;
    }

    public void putAllNodes(final Map<Point, SignalBoxNode> nodes) {
        modeGrid.putAll(nodes);
    }

    @Override
    public void readNetwork(final ReadBuffer buffer) {
        modeGrid.clear();
        modeGrid.putAll(buffer.getMapWithCombinedValueFunc(
                ReadBuffer.getINetworkSaveableFunction(Point.class),
                (b, point) -> NetworkBufferWrappers.getSignalBoxNodeFunc(point, network).apply(b)));
        counter = buffer.getInt();
    }

    @Override
    public void writeNetwork(final WriteBuffer buffer) {
        buffer.putINetworkSaveableMap(modeGrid);
        buffer.putInt(counter);
    }

    public void updateManuellRSOutput(final Point point, final ModeSet mode, final boolean state) {
        final SignalBoxNode node = modeGrid.get(point);
        if (node == null)
            return;
        final PathOptionEntry entry = node.getOption(mode).get();
        final Optional<BlockPos> outputPos = entry.getEntry(PathEntryType.OUTPUT);
        final EnumPathUsage usage =
                entry.getEntry(PathEntryType.PATHUSAGE).orElse(EnumPathUsage.FREE);
        if (!outputPos.isPresent() || !usage.equals(EnumPathUsage.FREE))
            return;
        node.handleManuellEnabledOutputUpdate(mode, state);
        SignalBoxHandler.updateRedstoneOutput(new StateInfo(tile.getLevel(), outputPos.get()),
                state);
    }

    public List<Point> getAllPoints() {
        return ImmutableList.copyOf(modeGrid.keySet());
    }

    public void sendDebugPointUpdates(final List<Point> points) {
        network.sendDebugPoints(points);
    }
}