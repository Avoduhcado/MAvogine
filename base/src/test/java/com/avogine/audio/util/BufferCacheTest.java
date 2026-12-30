package com.avogine.audio.util;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.avogine.audio.data.SoundBuffer;

/**
 * Unit tests for {@link BufferCache}.
 */
class BufferCacheTest {

	@Test
	void cachesLoadedBuffersAndCleansUpOnRemoveAndClear() {
		var loadCalls = new AtomicInteger();
		var cache = new BufferCache(_ -> new MockSoundBuffer(loadCalls.incrementAndGet()));

		SoundBuffer first = cache.getBuffer("audio/jump.ogg");
		SoundBuffer second = cache.getBuffer("audio/jump.ogg");
		SoundBuffer other = cache.getBuffer("audio/bgm.ogg");

		assertSame(first, second);
		assertNotSame(first, other);
		assertEquals(2, loadCalls.get());
		assertEquals(2, cache.size());
		assertTrue(cache.contains("audio/jump.ogg"));

		var manual = new MockSoundBuffer(99);
		assertNull(cache.putBuffer("audio/custom.ogg", manual));
		assertSame(manual, cache.getBuffer("audio/custom.ogg"));

		assertTrue(cache.removeBuffer("audio/jump.ogg"));
		assertTrue(((MockSoundBuffer) first).cleanedUp);
		assertFalse(cache.contains("audio/jump.ogg"));
		assertEquals(2, cache.size());

		cache.cleanup();
		assertEquals(0, cache.size());
		assertTrue(((MockSoundBuffer) other).cleanedUp);
		assertTrue(manual.cleanedUp);
	}

	private static final class MockSoundBuffer extends SoundBuffer {
		private boolean cleanedUp;

		private MockSoundBuffer(int id) {
			super(id);
		}

		@Override
		public void cleanup() {
			cleanedUp = true;
		}
	}

}
