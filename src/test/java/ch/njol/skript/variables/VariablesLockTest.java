package ch.njol.skript.variables;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.After;
import org.junit.Test;

/**
 * A script reads its own global writes back at once, whatever other threads do with the variables meanwhile.
 */
public class VariablesLockTest {

	private static final int ROUNDS = 100_000;

	private final AtomicBoolean done = new AtomicBoolean();

	@After
	public void cleanUp() {
		done.set(true);
		Variables.setVariable("-locktest::*", null);
		Variables.getReadLock().lock();
		try {
			assertNull(Variables.variables.getVariable("-locktest::*"));
		} finally {
			Variables.getReadLock().unlock();
		}
	}

	private Thread start(Runnable step) {
		Thread thread = new Thread(() -> {
			while (!done.get())
				step.run();
		}, "variables lock test");
		thread.setDaemon(true);
		thread.start();
		return thread;
	}

	@SuppressWarnings("unchecked")
	private static int writeAndReadBack() {
		int lost = 0;
		for (int i = 0; i < ROUNDS; i++) {
			Variables.setVariable("-locktest::list::a", i);
			Variables.setVariable("-locktest::list::*", null);
			if (Variables.getVariable("-locktest::list::a", null, false) != null)
				lost++; // a deleted list still answers for its element
			Variables.setVariable("-locktest::list::b", i);
			Object list = Variables.getVariable("-locktest::list::*", null, false);
			if (list == null || !Integer.valueOf(i).equals(((Map<String, Object>) list).get("b")))
				lost++; // an element is missing from its list
		}
		return lost;
	}

	@Test(timeout = 60_000)
	public void writesAreReadBackWhileOtherThreadsRead() throws InterruptedException {
		Thread[] readers = new Thread[2];
		for (int i = 0; i < readers.length; i++) {
			readers[i] = start(() -> {
				Variables.getReadLock().lock();
				try {
					for (int j = 0; j < 20; j++)
						Thread.onSpinWait();
				} finally {
					Variables.getReadLock().unlock();
				}
				for (int j = 0; j < 20; j++)
					Thread.onSpinWait();
			});
		}
		assertEquals("writes the writing thread did not see", 0, writeAndReadBack());
		done.set(true);
		for (Thread reader : readers)
			reader.join();
	}

	@Test(timeout = 60_000)
	public void writesAreReadBackWhileAStorageCopies() throws InterruptedException {
		VariablesMap big = new VariablesMap();
		fill(big, 100_000);
		TreeMap<String, Object> before = swapIn(big);
		try {
			Thread storage = start(Variables::copyVariablesTree);
			assertEquals("writes the writing thread did not see", 0, writeAndReadBack());
			done.set(true);
			storage.join();
		} finally {
			swapOut(before);
		}
	}

	@Test
	@SuppressWarnings("unchecked")
	public void theCopyHoldsWhatAStorageSaves() {
		VariablesMap map = new VariablesMap();
		fill(map, 1000);
		map.setVariable("locktest::7", "value and list");
		map.setVariable("-locktest-memory::x", 1);
		map.setVariable("-locktest-memory", 1);
		TreeMap<String, Object> before = swapIn(map);
		TreeMap<String, Object> copy;
		try {
			copy = Variables.copyVariablesTree();
		} finally {
			swapOut(before);
		}
		assertEquals("only what is saved", 1, copy.size());
		TreeMap<String, Object> list = (TreeMap<String, Object>) copy.get("locktest");
		assertEquals(map.treeMap.get("locktest"), list);
		assertEquals("value and list", ((Map<String, Object>) list.get("7")).get(null));
		map.setVariable("locktest::*", null);
		assertTrue("the copy stands on its own", list.size() > 1);
	}

	private static void fill(VariablesMap map, int amount) {
		for (int i = 0; i < amount; i++)
			map.setVariable("locktest::" + (i % 100) + "::" + i, i);
	}

	private static TreeMap<String, Object> swapIn(VariablesMap map) {
		Variables.variablesLock.writeLock().lock();
		try {
			TreeMap<String, Object> before = new TreeMap<>(Variables.variables.treeMap);
			Variables.variables.treeMap.clear();
			Variables.variables.treeMap.putAll(map.treeMap);
			return before;
		} finally {
			Variables.variablesLock.writeLock().unlock();
		}
	}

	private static void swapOut(TreeMap<String, Object> before) {
		Variables.variablesLock.writeLock().lock();
		try {
			Variables.variables.treeMap.clear();
			Variables.variables.treeMap.putAll(before);
		} finally {
			Variables.variablesLock.writeLock().unlock();
		}
	}

}
