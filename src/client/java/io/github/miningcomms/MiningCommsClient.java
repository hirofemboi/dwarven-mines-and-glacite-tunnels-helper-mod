package io.github.miningcomms;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.miningcomms.core.Routes;
import io.github.miningcomms.core.Shaft;
import io.github.miningcomms.core.Tracker;
import io.github.miningcomms.mixin.ContainerScreenAccessor;
import io.github.miningcomms.mixin.TabOverlayAccessor;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MiningCommsClient implements ClientModInitializer {
	static final Logger LOGGER = LoggerFactory.getLogger("miningcomms");
	private static final int COMPLETED_COLOR = 0x8055FF55;
	private static Tracker tracker;

	private static boolean menuRequested;

	private Navigator navigator;
	private Hud hud;
	private Waypoints waypoints;
	private Corpses corpses;
	private FossilTracker fossils;
	private ProfitTracker profits;
	private int ticks;

	@Override
	public void onInitializeClient() {
		tracker = new Tracker(Config.load());
		navigator = new Navigator();
		fossils = new FossilTracker(tracker);
		profits = new ProfitTracker(tracker, fossils);
		fossils.profits = loot -> profits.profits.alreadyCounted(loot, System.currentTimeMillis());
		hud = new Hud(tracker, navigator, fossils, profits);
		waypoints = new Waypoints(tracker, navigator);
		corpses = new Corpses(tracker);

		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
				Identifier.fromNamespaceAndPath("miningcomms", "panel"), hud::render);
		ClientCommandRegistrationCallback.EVENT.register(
				(dispatcher, context) -> {
					Commands.register(dispatcher, tracker, navigator, fossils, profits);
					NavCommand.register(dispatcher, navigator);
				});
		ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
		LevelRenderEvents.COLLECT_SUBMITS.register(new RouteRenderer(navigator, tracker.data)::render);
		LevelRenderEvents.COLLECT_SUBMITS.register(waypoints::render);
		LevelRenderEvents.COLLECT_SUBMITS.register(corpses::render);

		// Listen to both, so commissions still count if another mod hides the message.
		ClientReceiveMessageEvents.GAME.register(this::onMessage);
		ClientReceiveMessageEvents.GAME_CANCELED.register(this::onMessage);

		ClientPlayConnectionEvents.JOIN.register((listener, sender, client) -> onWorldChange());
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> onWorldChange());

		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (!(screen instanceof AbstractContainerScreen<?> menu)) return;
			if (!Tracker.strip(screen.getTitle().getString()).strip().equals("Commissions")) return;
			// This step draws over the items but under tooltips.
			ScreenEvents.afterForeground(screen).register(
					(drawn, graphics, mouseX, mouseY, delta) -> highlightCompleted(client, menu, graphics));
			// Only watches the click. The menu still gets it as normal.
			ScreenMouseEvents.beforeMouseClick(screen).register((clicked, event) -> {
				if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
					onCommissionClicked(client, ((ContainerScreenAccessor) clicked).miningcomms$getHoveredSlot());
				}
			});
		});
	}

	private void onWorldChange() {
		tracker.onWorldChange();
		navigator.onWorldChange();
		corpses.clear();
		fossils.onWorldChange();
		profits.onWorldChange();
		save();
	}

	private void onTick(Minecraft client) {
		List<String> held = client.player == null ? List.of() : textOf(client.player.getMainHandItem());
		boolean holdingTool = Tracker.isMiningTool(held);
		tracker.tick(System.currentTimeMillis(), holdingTool);
		fossils.tick(client.player);
		profits.tick(client.player, holdingTool, Tracker.isFishingRod(held));
		if (client.player == null) return;
		if (menuRequested) {
			menuRequested = false;
			client.gui.setScreen(new SettingsScreen(tracker, navigator, hud, fossils, profits));
		}
		tracker.inTunnels = tracker.island.equals("Dwarven Mines") && Routes.isInTunnels(client.player.getY(), client.player.getZ());
		if (++ticks % 20 == 0) {
			readTabList(client);
			navigator.setIsland(tracker.island);
			if (tracker.shaft == null && tracker.inMineshaft()) {
				tracker.shaft = Shaft.fromSidebar(sidebar(client));
				if (tracker.shaft != null && tracker.data.announceShaft) hud.announce(tracker.shaft);
			}
		}
		String message = navigator.tick(client);
		if (message != null) client.player.sendSystemMessage(message(message));
		if (ticks % 5 == 0) {
			waypoints.update(client.player);
			String seen = corpses.scan(client);
			if (seen != null) client.player.sendSystemMessage(message(seen));
		}
	}

	private static void readTabList(Minecraft client) {
		ClientPacketListener connection = client.getConnection();
		if (connection == null) return;
		List<String> lines = new ArrayList<>();
		connection.getOnlinePlayers().stream().sorted(TabOverlayAccessor.miningcomms$getOrder()).forEach(entry -> {
			Component name = entry.getTabListDisplayName();
			if (name != null) lines.add(name.getString());
		});
		tracker.onTabList(lines);
	}

	private static List<String> sidebar(Minecraft client) {
		List<String> lines = new ArrayList<>();
		if (client.level == null) return lines;
		Scoreboard scoreboard = client.level.getScoreboard();
		for (ScoreHolder holder : scoreboard.getTrackedPlayers()) {
			// Hypixel puts the text in the team around each line, not in the line itself.
			PlayerTeam team = scoreboard.getPlayersTeam(holder.getScoreboardName());
			if (team != null) lines.add(team.getPlayerPrefix().getString() + team.getPlayerSuffix().getString());
		}
		return lines;
	}

	private void onMessage(Component message, boolean overlay) {
		if (overlay) return;
		String looted = Tracker.lootedCorpse(message.getString());
		LocalPlayer player = Minecraft.getInstance().player;
		if (looted != null && player != null) corpses.onLooted(looted, player);
		String dug = fossils.onChat(message.getString());
		if (dug != null && player != null) player.sendSystemMessage(message(dug));
		String earned = profits.onChat(message);
		if (earned != null && player != null) player.sendSystemMessage(message(earned));
		String completed = tracker.onChat(message.getString(), System.currentTimeMillis());
		if (completed != null) {
			navigator.onCompleted(completed);
			profits.profits.onCommission();
			save();
		}
	}

	private static void highlightCompleted(Minecraft client, AbstractContainerScreen<?> menu, GuiGraphicsExtractor graphics) {
		if (!tracker.data.highlightCompleted || client.player == null) return;
		int left = ((ContainerScreenAccessor) menu).miningcomms$getLeft();
		int top = ((ContainerScreenAccessor) menu).miningcomms$getTop();
		for (Slot slot : menu.getMenu().slots) {
			// Skip the player's own inventory below the menu.
			if (!slot.hasItem() || slot.container == client.player.getInventory()) continue;
			if (!isCompleted(textOf(slot.getItem()))) continue;
			int x = left + slot.x;
			int y = top + slot.y;
			graphics.fill(x, y, x + 16, y + 16, COMPLETED_COLOR);
		}
	}

	/** The item's name and description, without colour codes. */
	private static List<String> textOf(ItemStack stack) {
		List<String> lines = new ArrayList<>();
		lines.add(Tracker.strip(stack.getHoverName().getString()).strip());
		stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).styledLines()
				.forEach(line -> lines.add(Tracker.strip(line.getString()).strip()));
		return lines;
	}

	private static boolean isCompleted(List<String> lines) {
		return lines.stream().anyMatch(line -> line.contains("COMPLETED"));
	}

	private void onCommissionClicked(Minecraft client, Slot slot) {
		if (slot == null || !slot.hasItem() || client.player == null) return;
		List<String> lines = textOf(slot.getItem());
		// Finished: the click claims it, so there is nowhere to go.
		if (isCompleted(lines)) return;

		String name = null;
		Routes.Destination destination = null;
		for (String text : lines) {
			destination = Routes.destinationFor(text);
			if (destination != null) {
				name = text;
				break;
			}
		}

		if (destination != null) {
			client.player.sendSystemMessage(message(navigator.start(name, destination, client.player)));
			return;
		}
		// Not a place we know. Only say so if this really is one of the commissions.
		for (String text : lines) {
			if (tracker.active.keySet().stream().anyMatch(active -> active.equalsIgnoreCase(text))) {
				client.player.sendSystemMessage(message(text + " has no fixed location, so there's no route for it."));
				return;
			}
		}
	}

	/** Opens on the next tick, because the chat box closes the current screen after a command. */
	static void openMenu() {
		menuRequested = true;
	}

	static void save() {
		Config.save(tracker.data);
	}

	static Component message(String text) {
		return Component.literal("[Comms] ").withStyle(ChatFormatting.AQUA)
				.append(Component.literal(text).withStyle(ChatFormatting.WHITE));
	}
}
