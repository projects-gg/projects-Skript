package ch.njol.skript.bukkitutil;

import ch.njol.skript.Skript;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attributable;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Attributes from any thread. Paper 26.4 refuses {@link Attributable#getAttribute(Attribute)} off the main thread, and scripts
 * read and write attributes in async code: reads go to the attribute map behind the entity (as every read did before 26.4),
 * writes wait for the main thread.
 */
public final class AttributeUtils {

	/** (Object entity, Attribute) -> AttributeInstance, without the thread check; null when the server has no such field. */
	private static final @Nullable MethodHandle UNCHECKED = findUnchecked();

	private AttributeUtils() {}

	public static @Nullable AttributeInstance get(Attributable entity, Attribute attribute) {
		if (UNCHECKED == null || !(entity instanceof LivingEntity) || Bukkit.isPrimaryThread())
			return entity.getAttribute(attribute);
		try {
			return (AttributeInstance) UNCHECKED.invokeExact((Object) entity, attribute);
		} catch (Throwable ex) {
			return entity.getAttribute(attribute);
		}
	}

	/** Runs a change of attributes: at once on the main thread, else with its next tick, in the order they came. */
	public static void change(Runnable change) {
		if (Bukkit.isPrimaryThread()) {
			change.run();
		} else if (Skript.getInstance().isEnabled()) {
			Bukkit.getScheduler().runTask(Skript.getInstance(), change);
		}
	}

	private static @Nullable MethodHandle findUnchecked() {
		try {
			MethodHandles.Lookup lookup = MethodHandles.lookup();
			Class<?> craftEntity = Class.forName(Bukkit.getServer().getClass().getPackageName() + ".entity.CraftLivingEntity");
			MethodHandle handle = lookup.unreflect(craftEntity.getMethod("getHandle"));
			MethodHandle map = lookup.unreflectGetter(handle.type().returnType().getField("craftAttributes"));
			MethodHandle get = lookup.unreflect(map.type().returnType().getMethod("getAttribute", Attribute.class));
			return MethodHandles.filterArguments(get, 0, MethodHandles.filterReturnValue(handle, map))
				.asType(MethodType.methodType(AttributeInstance.class, Object.class, Attribute.class));
		} catch (ReflectiveOperationException | RuntimeException ex) {
			return null;
		}
	}

}
