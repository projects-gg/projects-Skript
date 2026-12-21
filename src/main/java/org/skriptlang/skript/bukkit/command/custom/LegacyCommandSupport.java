package org.skriptlang.skript.bukkit.command.custom;

import ch.njol.skript.ScriptLoader;
import ch.njol.skript.SkriptConfig;
import ch.njol.skript.localization.Message;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.jetbrains.annotations.Nullable;
import org.skriptlang.skript.bukkit.text.TextComponentParser;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Projects fork: keeps two things script commands did before Skript 2.17.
 * <ul>
 * 	<li>A player without a command's permission gets its {@code permission message} (or the default one). Since 2.17
 * 	such commands are no longer sent to the player, who would otherwise only see the client's "unknown command".</li>
 * 	<li>With {@code case-insensitive commands: true}, {@code /Görevler} runs {@code /görevler}.</li>
 * </ul>
 * Only the root command counts, as before 2.17. Commands may be typed on several threads at once (parallel world
 * tickers), so the labels sit in a concurrent map of immutable entries.
 */
public final class LegacyCommandSupport implements Listener {

	private static final Locale TURKISH = Locale.forLanguageTag("tr");
	private static final Message NO_PERMISSION_MESSAGE = new Message("commands.no permission message");

	private record Entry(ScriptBrigadierCommand command, @Nullable String permission, @Nullable Component permissionMessage) { }

	private static final Map<String, Entry> BY_LABEL = new ConcurrentHashMap<>();

	/**
	 * Remembers a root command's labels, permission and permission message. Must be called while its script loads.
	 * @param permissionMessage The raw {@code permission message} entry, options not yet replaced.
	 */
	public static void register(ScriptBrigadierCommand command, @Nullable String permissionMessage) {
		Component message = null;
		if (permissionMessage != null && !permissionMessage.isBlank())
			message = TextComponentParser.instance().parse(ScriptLoader.replaceOptions(permissionMessage));
		Entry entry = new Entry(command, command.permission(), message);
		String namespace = (command.namespace() != null ? command.namespace() : "skript").toLowerCase(Locale.ENGLISH);
		put(command.node().getLiteral(), namespace, entry);
		for (String alias : command.aliases())
			put(alias, namespace, entry);
	}

	private static void put(String label, String namespace, Entry entry) {
		label = label.toLowerCase(Locale.ENGLISH);
		BY_LABEL.put(label, entry);
		BY_LABEL.put(namespace + ":" + label, entry);
	}

	public static void unregister(ScriptBrigadierCommand command) {
		BY_LABEL.values().removeIf(entry -> entry.command() == command);
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
		String message = event.getMessage();
		int end = message.indexOf(' ');
		String typed = end == -1 ? message.substring(1) : message.substring(1, end);
		if (typed.isEmpty())
			return;
		String label = typed.toLowerCase(Locale.ENGLISH);
		Entry entry = BY_LABEL.get(label);
		if (entry == null) {
			// "I" lowers to "i" in English but to "ı" in Turkish: /TAKIM is /takım, /İSTATİSTİK is /istatistik
			label = typed.toLowerCase(TURKISH);
			entry = BY_LABEL.get(label);
			if (entry == null)
				return;
		}

		Player player = event.getPlayer();
		String permission = entry.permission();
		if (permission != null && !player.hasPermission(permission)) {
			Component permissionMessage = entry.permissionMessage();
			if (permissionMessage == null)
				permissionMessage = TextComponentParser.instance().parse(NO_PERMISSION_MESSAGE.toString());
			player.sendMessage(permissionMessage);
			event.setCancelled(true);
			return;
		}

		if (!typed.equals(label) && SkriptConfig.caseInsensitiveCommands.value())
			event.setMessage(message.charAt(0) + label + (end == -1 ? "" : message.substring(end)));
	}

}
