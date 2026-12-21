package ch.njol.skript.lang.function;

import ch.njol.skript.lang.Expression;
import ch.njol.skript.lang.KeyProviderExpression;
import ch.njol.skript.lang.SkriptParser.ParseResult;
import ch.njol.skript.lang.util.KeyMemo;
import ch.njol.skript.lang.util.SimpleExpression;
import ch.njol.skript.util.Utils;
import ch.njol.util.Kleenean;
import ch.njol.util.coll.CollectionUtils;
import org.apache.commons.lang3.ArrayUtils;
import org.bukkit.event.Event;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.skriptlang.skript.common.function.FunctionReference;
import org.skriptlang.skript.lang.converter.Converters;

import java.lang.reflect.Array;
import java.util.Arrays;

public class ExprFunctionCall<T> extends SimpleExpression<T> implements KeyProviderExpression<T> {

	private final FunctionReference<?> reference;
	private final Class<? extends T>[] returnTypes;
	private final Class<T> returnType;
	private static final String[] NO_KEYS = new String[0];

	public ExprFunctionCall(FunctionReference<T> function) {
		this(function, CollectionUtils.array(function.signature().returnType()));
	}

	@SuppressWarnings("unchecked")
	public ExprFunctionCall(FunctionReference<?> reference, Class<? extends T>[] expectedReturnTypes) {
		this.reference = reference;

		Class<?> functionReturnType = reference.signature().returnType();
		Class<?> returnType = Utils.getComponentType(functionReturnType);
		if (CollectionUtils.containsSuperclass(expectedReturnTypes, returnType)) {
			// Function returns expected type already
			this.returnTypes = new Class[] {returnType};
			this.returnType = (Class<T>) returnType;
		} else {
			// Return value needs to be converted
			this.returnTypes = expectedReturnTypes;
			this.returnType = (Class<T>) Utils.getSuperType(expectedReturnTypes);
		}
	}

	@Override
	protected T @Nullable [] get(Event event) {
		Object[] values;
		Object execute = reference.execute(event);
		if (execute == null) {
			values = null;
		} else if (!execute.getClass().isArray()) {
			values = new Object[] {execute};
		} else {
			values = (Object[]) execute;
		}

		var function = reference.function();
		if (function == null) {
			// Function could not be resolved (defining script failed to load or was
			// unloaded). execute() already reported the error above; avoid a hard NPE
			// here and return no values, mirroring the empty-result path below.
			KeyMemo.put(this, event, NO_KEYS);
			//noinspection unchecked
			return (T[]) Array.newInstance(returnType, 0);
		}
		String[] keys = function.returnedKeys();
		function.resetReturnValue();

		//noinspection unchecked
		T[] convertedValues = (T[]) Array.newInstance(returnType, values != null ? values.length : 0);
		if (values == null || values.length == 0) {
			KeyMemo.put(this, event, NO_KEYS);
			return convertedValues;
		}

		Converters.convert(values, convertedValues, returnTypes);
		if (keys != null) {
			for (int i = 0; i < convertedValues.length; i++) {
				if (convertedValues[i] == null)
					keys[i] = null;
			}
			convertedValues = ArrayUtils.removeAllOccurrences(convertedValues, null);
			KeyMemo.put(this, event, ArrayUtils.removeAllOccurrences(keys, null));
		} else {
			convertedValues = ArrayUtils.removeAllOccurrences(convertedValues, null);
			KeyMemo.put(this, event, convertedValues.length); // keys "1" to "n", built only if asked for
		}
		return convertedValues;
	}

	@Override
	public @NotNull String @NotNull [] getArrayKeys(Event event) throws IllegalStateException {
		String[] keys = KeyMemo.take(this, event);
		if (keys == null)
			throw new IllegalStateException();
		return keys;
	}

	@Override
	public boolean areKeysRecommended() {
		return false;
	}

	@Override
	@SuppressWarnings("unchecked")
	public <R> @Nullable Expression<? extends R> getConvertedExpression(Class<R>... to) {
		if (CollectionUtils.containsSuperclass(to, getReturnType()))
			return (Expression<? extends R>) this;

		Class<?> returns = reference.signature().returnType();
		if (returns == null)
			return null;

		Class<?> converterType = Utils.getComponentType(returns);

		if (converterType != null && Converters.converterExists(converterType, to))
			return new ExprFunctionCall<>(reference, to);
		return null;
	}

	@Override
	public boolean isSingle() {
		return reference.isSingle();
	}

	@Override
	public Class<? extends T> getReturnType() {
		return returnType;
	}

	@Override
	public Class<? extends T>[] possibleReturnTypes() {
		return Arrays.copyOf(returnTypes, returnTypes.length);
	}

	@Override
	public boolean isLoopOf(String input) {
		return KeyProviderExpression.super.isLoopOf(input);
	}

	@Override
	public String toString(@Nullable Event event, boolean debug) {
		return reference.toString(event, debug);
	}

	@Override
	public boolean init(Expression<?>[] exprs, int matchedPattern, Kleenean isDelayed, ParseResult parseResult) {
		assert false;
		return false;
	}

}
