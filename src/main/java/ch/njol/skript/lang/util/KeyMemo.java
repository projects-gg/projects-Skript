package ch.njol.skript.lang.util;

import ch.njol.skript.lang.KeyProviderExpression;
import org.bukkit.event.Event;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Holds the keys of the values that key providers returned most recently on the current thread.
 * <p>
 * A {@link KeyProviderExpression} caller asks for the keys right after the values, on the same thread and with the
 * same event. Upstream keeps them in a {@code synchronizedMap(new WeakHashMap<>())} per expression, so every read of a
 * list variable and every function call stores an entry, also when nobody asks for the keys (a condition such as
 * {@code {list::*} is set}). Those entries stay until their event is collected, and the first access after a GC cycle
 * purges all of them at once while holding the map's lock: on a server with many damage events this stalled a world
 * ticking thread for tens of milliseconds.
 * <p>
 * This memo keeps the last {@value #SIZE} results per thread in a ring instead: no lock, no weak references, and
 * nothing is retained beyond those entries. A lookup that finds nothing (the values were read on another thread or
 * too many reads ago) returns {@code null}, and the caller decides how to recover.
 */
@ApiStatus.Internal
public final class KeyMemo {

	private static final int SIZE = 8; // a power of two

	private static final ThreadLocal<KeyMemo> MEMO = ThreadLocal.withInitial(KeyMemo::new);

	private final Object[] owners = new Object[SIZE];
	private final @Nullable Event[] events = new Event[SIZE];
	private final Object[] keys = new Object[SIZE];
	private int next;

	private KeyMemo() {}

	/**
	 * Stores the keys of the values {@code owner} has just returned for {@code event}.
	 *
	 * @param owner the expression that returned the values
	 * @param event the event the values were returned for
	 * @param keys a {@code String[]}, a {@code List<String>}, or an {@link Integer} count {@code n}
	 *             for the keys {@code "0"} to {@code "n-1"}
	 */
	public static void put(Object owner, @Nullable Event event, Object keys) {
		KeyMemo memo = MEMO.get();
		int slot = memo.next;
		memo.owners[slot] = owner;
		memo.events[slot] = event;
		memo.keys[slot] = keys;
		memo.next = (slot + 1) & (SIZE - 1);
	}

	/**
	 * Removes and returns the keys that {@code owner} stored for {@code event} on this thread, the newest first.
	 *
	 * @return the keys, or {@code null} if this thread holds none for this owner and event
	 */
	public static String @Nullable [] take(Object owner, @Nullable Event event) {
		KeyMemo memo = MEMO.get();
		int slot = memo.next;
		for (int i = 0; i < SIZE; i++) {
			slot = (slot - 1) & (SIZE - 1);
			if (memo.owners[slot] == owner && memo.events[slot] == event) {
				Object stored = memo.keys[slot];
				memo.owners[slot] = null;
				memo.events[slot] = null;
				memo.keys[slot] = null;
				return toArray(stored);
			}
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	private static String[] toArray(Object stored) {
		if (stored instanceof String[] array)
			return array;
		if (stored instanceof Integer count) {
			String[] array = new String[count];
			for (int i = 0; i < count; i++)
				array[i] = String.valueOf(i + 1); // 1-based, as upstream since #8921
			return array;
		}
		return ((List<String>) stored).toArray(new String[0]);
	}

}
