package dev.phasecore.module.impl;

import dev.phasecore.Features;
import dev.phasecore.compat.GameCompat;
import dev.phasecore.hud.Notices;
import dev.phasecore.module.ActionKeyModule;
import dev.phasecore.module.Editable;
import dev.phasecore.module.ModuleCategory;
import dev.phasecore.module.ModuleIds;
import dev.phasecore.module.setting.BoolSetting;
import dev.phasecore.search.GameText;
import dev.phasecore.search.SearchText;
import dev.phasecore.storage.Storage;
import dev.phasecore.storage.StorageFile;
import dev.phasecore.storage.StorageList;
import dev.phasecore.storage.StorageStore;
import dev.phasecore.storage.StoredItem;
import dev.phasecore.ui.render.Txt;
import dev.phasecore.ui.screen.ChestsScreen;
import dev.phasecore.waypoint.PlayedWorld;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Remembers what the player saw in the chests they opened, and tells in which one a thing lies. Only what was on the
 * screen is remembered: nothing is asked of the server, and a chest nobody opened stays unknown. Everything stays on
 * this computer.
 */
public final class ChestMemoryModule extends ActionKeyModule implements Editable {
    /** A container answers a click within this time, also on a slow server. */
    private static final long ANSWER_MS = 3000;
    /** So close the player would see that the chest is gone. */
    private static final double NEAR = 8;
    private static final int CHECK_TICKS = 20;

    /** The container block that was clicked. */
    private record Place(Storage.Spot at, Storage.Spot other, String dimension, Block block, long time) {
        boolean ender() {
            return block instanceof EnderChestBlock;
        }

        /** Whether a window can be that of the clicked block, and not another one that opened meanwhile. */
        boolean opens(AbstractContainerMenu menu, Component title) {
            if (block instanceof ShulkerBoxBlock) {
                return menu instanceof ShulkerBoxMenu;
            }
            if (block instanceof HopperBlock) {
                return menu instanceof HopperMenu;
            }
            if (block instanceof DispenserBlock) {
                return menu instanceof DispenserMenu;
            }
            // a server may give its barrels and ender chests more rows, but then it keeps the title of the game
            return menu instanceof ChestMenu chest && (chest.getRowCount() == (other == null ? 3 : 6)
                    || title.getContents() instanceof TranslatableContents);
        }
    }

    private final BoolSetting button = add(new BoolSetting("cm_button", true));
    private final BoolSetting glow = add(new BoolSetting("cm_glow", true));
    private final BoolSetting arrow = add(new BoolSetting("cm_arrow", true));

    private final StorageStore store;
    private ClientPacketListener session;
    private Place clicked;
    /** The container on the screen now, and where it stands. */
    private AbstractContainerScreen<?> open;
    private Place openAt;
    /** Who looks into it: on a disconnect the game forgets the player before it closes the window. */
    private LocalPlayer viewer;
    private int ticks;
    /** Near chests that were not in their place at the last look. */
    private Set<Storage> missing = new HashSet<>();

    private Storage goal;
    private String wanted = "";

    private final Map<String, ItemStack> icons = new HashMap<>();
    private final Map<String, String> names = new HashMap<>();
    private int epoch = -1;
    private List<StorageList.Hit> found = List.of();
    private Object foundFor;
    /** The query that found them: as typed or in the other keyboard layout. */
    private String foundBy = "";

    /** @param servers the folder for what is remembered of servers */
    public ChestMemoryModule(KeyMapping key, Path servers) {
        super(ModuleIds.CHEST_MEMORY, ModuleCategory.UTILITIES, true, key);
        store = new StorageStore(servers);
    }

    public StorageList list() {
        return store.list();
    }

    public boolean showsArrow() {
        return arrow.on();
    }

    // ---- what is seen ---------------------------------------------------------------------------

    public void register() {
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (GameCompat.isClientSide(world) && player == Minecraft.getInstance().player && isActive()) {
                // sneaking with something in the hands uses the thing, not the block
                boolean things = !player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty();
                clicked = player.isSecondaryUseActive() && things ? null : place(world, hit.getBlockPos());
            }
            return InteractionResult.PASS;
        });
        // a minecart or a boat with a chest opens the same window
        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (GameCompat.isClientSide(world)) {
                clicked = null;
            }
            return InteractionResult.PASS;
        });
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?> container)) {
                // whatever opens after the chat or a menu is no answer to the click before
                clicked = null;
                return;
            }
            // the same screen laid out anew (a new window size) goes on
            if (open != container) {
                Place at = clicked;
                clicked = null;
                if (at == null || client.player == null || System.currentTimeMillis() - at.time > ANSWER_MS || !at.opens(container.getMenu(), container.getTitle())) {
                    return;
                }
                open = container;
                openAt = at;
                viewer = client.player;
                arrived(container);
            }
            ScreenEvents.remove(screen).register(removed -> {
                if (removed == open) {
                    remember();
                    open = null;
                    openAt = null;
                    viewer = null;
                }
            });
        });
    }

    private static boolean container(Block block) {
        return block instanceof ChestBlock || block instanceof BarrelBlock || block instanceof ShulkerBoxBlock
                || block instanceof EnderChestBlock || block instanceof HopperBlock || block instanceof DispenserBlock;
    }

    private static Place place(Level world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        Block block = state.getBlock();
        if (!container(block)) {
            return null;
        }
        BlockPos other = block instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                ? pos.relative(ChestBlock.getConnectedDirection(state)) : null;
        return new Place(spot(pos), other == null ? null : spot(other), WaypointsModule.dimension(world.dimension()),
                block, System.currentTimeMillis());
    }

    private static Storage.Spot spot(BlockPos pos) {
        return new Storage.Spot(pos.getX(), pos.getY(), pos.getZ());
    }

    private void remember() {
        if (session == null || !isActive()) {
            return;
        }
        AbstractContainerMenu menu = open.getMenu();
        List<StoredItem> items = new ArrayList<>();
        for (Slot slot : menu.slots) {
            if (!(slot.container instanceof Inventory)) {
                read(slot.getItem(), null, viewer, items);
            }
        }
        // closed before the server told what is inside
        if (items.isEmpty() && menu.getStateId() == 0) {
            return;
        }
        Component title = open.getTitle();
        String name = title.getContents() instanceof TranslatableContents ? null : StorageFile.name(title.getString());
        list().put(Storage.of(openAt.at, openAt.other, openAt.dimension, BuiltInRegistries.BLOCK.getKey(openAt.block).toString(), name,
                System.currentTimeMillis(), items));
        store.changed(System.currentTimeMillis());
    }

    private void read(ItemStack stack, String box, LocalPlayer player, List<StoredItem> out) {
        if (stack.isEmpty()) {
            return;
        }
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        String name = StorageFile.name(stack.getHoverName().getString());
        out.add(new StoredItem(id, stack.getCount(), Objects.equals(name, itemName(id)) ? null : name,
                StorageFile.cut(GameText.itself(stack, player)), box));
        if (box == null) {
            GameText.inside(stack, inner -> read(inner, name == null ? itemName(id) : name, player, out));
        }
    }

    // ---- the world being played -----------------------------------------------------------------

    public void tick(Minecraft client) {
        ClientPacketListener now = client.player == null ? null : client.getConnection();
        if (now != session) {
            session = now;
            clicked = null;
            goal = null;
            missing.clear();
            if (now == null) {
                store.close();
            } else {
                PlayedWorld world = PlayedWorld.of(client, now);
                if (world.folder() != null) {
                    store.openWorld(world.folder());
                } else {
                    store.openServer(world.server());
                }
            }
        }
        store.tick(System.currentTimeMillis());
        if (store.takeFailure()) {
            Notices.show(Notices.Kind.WARN, Txt.tr("phase-core.chests.not_saved"), 3000);
        }
        if (session != null && client.level != null && ++ticks % CHECK_TICKS == 0) {
            check(client);
        }
        boolean pressed = false;
        while (key().consumeClick()) {
            pressed = true;
        }
        if (pressed && client.player != null && client.screen == null) {
            if (isActive()) {
                client.setScreen(new ChestsScreen(null, ""));
            } else if (isEnabled() && blocked() != null) {
                Notices.show(Notices.Kind.BLOCKED, Txt.tr(nameKey()) + " · " + Txt.tr(blocked().translationKey()), 2400);
            }
        }
    }

    /** Writes what is not on disk yet; the game is closing. */
    public void shutdown() {
        store.close();
    }

    /** Forgets chests that were broken, once the player stands by the place; told twice, as a block may flicker. */
    private void check(Minecraft client) {
        String here = WaypointsModule.dimension(client.level.dimension());
        LocalPlayer p = client.player;
        Set<Storage> now = new HashSet<>();
        List<Storage> gone = new ArrayList<>();
        for (Storage s : list().all()) {
            double dx = s.centerX() - p.getX();
            double dy = s.centerY() - p.getY();
            double dz = s.centerZ() - p.getZ();
            if (!s.ender() && s.dimension().equals(here) && dx * dx + dy * dy + dz * dz < NEAR * NEAR && away(client.level, s)) {
                (missing.contains(s) ? gone : now).add(s);
            }
        }
        missing = now;
        if (!gone.isEmpty() && list().remove(gone)) {
            store.changed(System.currentTimeMillis());
        }
        if (goal != null && !list().all().contains(goal)) {
            goal = list().at(goal.at(), goal.dimension());
        }
    }

    /** Whether the place is loaded and no container stands there. */
    private static boolean away(Level level, Storage s) {
        return away(level, s.at()) && (s.other() == null || away(level, s.other()));
    }

    private static boolean away(Level level, Storage.Spot s) {
        return level.hasChunk(s.x() >> 4, s.z() >> 4) && !container(level.getBlockState(new BlockPos(s.x(), s.y(), s.z())).getBlock());
    }

    /**
     * Whether a chest is to be offered: one that is clearly not there is left out. It is not forgotten from afar, as
     * worlds behind one server address may have the same coordinates.
     */
    public boolean there(Storage s) {
        Level level = Minecraft.getInstance().level;
        return level != null && (s.ender() || !s.dimension().equals(WaypointsModule.dimension(level.dimension())) || !away(level, s));
    }

    // ---- the search -----------------------------------------------------------------------------

    /** Where the things of a query lie. A query that finds nothing is read once more in the other keyboard layout. */
    public List<StorageList.Hit> find(String text) {
        refresh();
        Object now = List.of(text, list().version(), System.identityHashCode(list()), epoch);
        if (!now.equals(foundFor)) {
            foundFor = now;
            foundBy = text;
            found = list().find(SearchText.of(text), text, this::there, this::itemName);
            if (found.isEmpty()) {
                foundBy = SearchText.otherLayout(text);
                found = list().find(SearchText.of(foundBy), foundBy, this::there, this::itemName);
            }
        }
        return found;
    }

    /** In how many other chests the query is found while a container is searched; 0 when that is not to be shown. */
    public int elsewhere(String text) {
        if (!isActive() || !button.on()) {
            return 0;
        }
        int n = 0;
        for (StorageList.Hit hit : find(text)) {
            if (openAt == null || !opened(hit.storage())) {
                n++;
            }
        }
        return n;
    }

    /** Whether this container is the one on the screen. */
    private boolean opened(Storage s) {
        return s.ender() ? openAt.ender() : !openAt.ender() && s.covers(openAt.at, openAt.dimension);
    }

    private void refresh() {
        if (epoch != Txt.epoch()) {
            epoch = Txt.epoch();
            names.clear();
        }
    }

    /** The usual name of an item in the language of the game. */
    public String itemName(String id) {
        refresh();
        return names.computeIfAbsent(id, i -> {
            ItemStack stack = icon(i);
            String name = stack.isEmpty() ? null : StorageFile.name(stack.getHoverName().getString());
            return name != null ? name : i.substring(i.indexOf(':') + 1).replace('_', ' ');
        });
    }

    /** A plain stack of the item for a picture; empty when its mod is gone. */
    public ItemStack icon(String id) {
        return icons.computeIfAbsent(id, i -> {
            ResourceLocation key = ResourceLocation.tryParse(i);
            return key == null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.getOptional(key).map(ItemStack::new).orElse(ItemStack.EMPTY);
        });
    }

    /** The name of the container: its own or that of its block. */
    public String title(Storage s) {
        return s.name() != null ? s.name() : itemName(s.block());
    }

    // ---- the way to a chest ---------------------------------------------------------------------

    /** The chest the player is led to, when there is one and the module may show it. */
    public Storage goal() {
        return isActive() ? goal : null;
    }

    /** Leads to a chest; null takes the mark away. */
    public void lead(Storage to, String query) {
        goal = to;
        wanted = find(query).isEmpty() ? query : foundBy;
    }

    /** At the chest the mark goes away, and the things looked for are marked among its slots. */
    private void arrived(AbstractContainerScreen<?> screen) {
        if (goal == null || !opened(goal)) {
            return;
        }
        goal = null;
        if (glow.on() && !wanted.isBlank()) {
            Features.search.show(screen, wanted);
        }
    }

    public void forget(List<Storage> which) {
        if (list().remove(which)) {
            store.changed(System.currentTimeMillis());
        }
        if (which.contains(goal)) {
            goal = null;
        }
    }

    public void restore(List<Storage> which) {
        list().restore(which);
        store.changed(System.currentTimeMillis());
    }

    // ---- the list -------------------------------------------------------------------------------

    @Override
    public String editorKey() {
        return "phase-core.chests.title";
    }

    @Override
    public boolean editorReady() {
        return Minecraft.getInstance().player != null && blocked() == null;
    }

    @Override
    public Screen editor(Screen parent) {
        return new ChestsScreen(parent, "");
    }
}
