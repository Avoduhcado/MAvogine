package com.avogine.audio.util;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.lwjgl.openal.AL10.*;
import static org.lwjgl.openal.ALC10.*;

import java.nio.IntBuffer;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.*;
import org.lwjgl.openal.*;
import org.lwjgl.system.MemoryUtil;

import com.avogine.audio.data.*;

/**
 * Unit tests for {@link SourceCache}.
 */
class SourceCacheTest {

	private AtomicInteger idGenerator;
	private List<MockSoundSource> allocatedSources;

	@BeforeEach
	void setup() {
		idGenerator = new AtomicInteger(1);
		allocatedSources = new ArrayList<>();
	}

	private MockSoundSource createMockSource() {
		var source = new MockSoundSource(idGenerator.getAndIncrement());
		allocatedSources.add(source);
		return source;
	}

	@Test
	void enforcesMinimumThirtyTwoSourcesAndResolvesMonoCapacity() {
		assertEquals(SourceCache.MIN_SOURCES, SourceCache.resolveCapacity(0));
		assertEquals(SourceCache.MIN_SOURCES, SourceCache.resolveCapacity(16));
		assertEquals(SourceCache.MIN_SOURCES, SourceCache.resolveCapacity(32));
		assertEquals(255, SourceCache.resolveCapacity(255));
		assertEquals(SourceCache.MIN_SOURCES, SourceCache.resolveDeviceCapacity(MemoryUtil.NULL));

		var clampedCache = new SourceCache(8, 0, 0, this::createMockSource);
		clampedCache.init();
		assertEquals(32, clampedCache.getCapacity());
		assertEquals(32, allocatedSources.size());

		allocatedSources.clear();
		var largerCache = new SourceCache(64, 4, 2, this::createMockSource);
		largerCache.init();
		assertEquals(64, largerCache.getCapacity());
		assertEquals(64, allocatedSources.size());
	}

	@Test
	void acquiresDistinctSourcesWhileInInitialStateBeforePlay() {
		var cache = new SourceCache(32, 0, 0, this::createMockSource);
		Set<SoundSource> acquired = new HashSet<>();

		for (int i = 0; i < 32; i++) {
			Optional<SoundSource> source = cache.acquireSource();
			assertTrue(source.isPresent(), "Expected source at index " + i);
			assertTrue(acquired.add(source.get()), "Duplicate source handed out while still AL_INITIAL");
		}

		assertEquals(32, cache.getActiveCount());
		assertEquals(0, cache.getAvailableCount());
		assertTrue(cache.acquireSource().isEmpty(), "Pool should be full at 32 NORMAL sources");
	}

	@Test
	void automaticallyReclaimsStoppedSourcesAndResetsState() {
		var cache = new SourceCache(32, 0, 0, this::createMockSource);
		List<MockSoundSource> active = new ArrayList<>();

		for (int i = 0; i < 32; i++) {
			var src = (MockSoundSource) cache.acquireSource().orElseThrow();
			src.setLooping(true);
			src.setGain(0.25f);
			src.play();
			active.add(src);
		}
		assertTrue(cache.acquireSource().isEmpty());

		MockSoundSource finished = active.get(5);
		finished.finishPlayback();
		assertTrue(finished.isStopped());

		var recycled = (MockSoundSource) cache.acquireSource().orElseThrow();
		assertSame(finished, recycled);
		assertTrue(recycled.isInitial(), "Recycled source should be reset back to AL_INITIAL");
		assertFalse(recycled.looping);
		assertEquals(1.0f, recycled.gain);
	}

	@Test
	void protectsReservedHighPriorityAndBgmQuotasFromNormalTraffic() {
		var cache = new SourceCache(32, 4, 2, this::createMockSource);

		// General pool is 32 - 4 - 2 = 26 slots
		for (int i = 0; i < 26; i++) {
			var src = cache.acquireSource(SourcePriority.NORMAL).orElseThrow();
			src.play();
		}

		// NORMAL and LOW cannot encroach on the 6 reserved slots
		assertTrue(cache.acquireSource(SourcePriority.LOW).isEmpty());
		assertTrue(cache.acquireSource(SourcePriority.NORMAL).isEmpty());
		assertEquals(6, cache.getAvailableCount());

		// All 4 reserved HIGH slots are available
		for (int i = 0; i < 4; i++) {
			var high = cache.acquireHighPrioritySource();
			assertTrue(high.isPresent());
			high.get().play();
		}
		assertEquals(2, cache.getAvailableCount());

		// A 5th HIGH request must NOT consume the 2 reserved BGM free slots; instead it preempts a NORMAL source
		var extraHigh = cache.acquireHighPrioritySource();
		assertTrue(extraHigh.isPresent());
		extraHigh.get().play();
		assertEquals(2, cache.getAvailableCount(), "2 free slots must remain protected for BGM");
		assertEquals(25, cache.getActiveCount(SourcePriority.NORMAL));
		assertEquals(5, cache.getActiveCount(SourcePriority.HIGH));

		// Both reserved BGM slots succeed immediately without needing preemption
		var bgm1 = cache.acquireBgmSource();
		var bgm2 = cache.acquireBgmSource();
		assertTrue(bgm1.isPresent());
		assertTrue(bgm2.isPresent());
		assertEquals(0, cache.getAvailableCount());
	}

	@Test
	void preemptsLowestPriorityAndOldestSourceFirst() {
		var cache = new SourceCache(32, 0, 0, this::createMockSource);

		var firstNormal = (MockSoundSource) cache.acquireSource(SourcePriority.NORMAL).orElseThrow();
		firstNormal.play();
		var firstLow = (MockSoundSource) cache.acquireSource(SourcePriority.LOW).orElseThrow();
		firstLow.play();
		var secondLow = (MockSoundSource) cache.acquireSource(SourcePriority.LOW).orElseThrow();
		secondLow.play();

		for (int i = 3; i < 32; i++) {
			cache.acquireSource(SourcePriority.NORMAL).orElseThrow().play();
		}

		// LOW cannot preempt anything
		assertTrue(cache.acquireSource(SourcePriority.LOW).isEmpty());

		// NORMAL preempts the oldest LOW source (firstLow), even though firstNormal was acquired earlier
		var preempted1 = cache.acquireSource(SourcePriority.NORMAL).orElseThrow();
		assertSame(firstLow, preempted1);
		preempted1.play();

		// HIGH preempts the remaining LOW source (secondLow) before touching NORMAL
		var preempted2 = cache.acquireHighPrioritySource().orElseThrow();
		assertSame(secondLow, preempted2);
		preempted2.play();

		// Next HIGH preempts the oldest NORMAL source (firstNormal)
		var preempted3 = cache.acquireHighPrioritySource().orElseThrow();
		assertSame(firstNormal, preempted3);
	}

	@Test
	void persistentReservedBgmSourceIsNeverAutoReclaimedOrPreempted() {
		var cache = new SourceCache(32, 0, 1, this::createMockSource);

		var bgm = (MockSoundSource) cache.reserveBgmSource().orElseThrow();
		bgm.play();
		bgm.stop(); // Simulate stopping between tracks
		assertTrue(bgm.isStopped());

		for (int i = 0; i < 31; i++) {
			cache.acquireHighPrioritySource().orElseThrow().play();
		}

		// Even though bgm is currently STOPPED, it is persistently reserved and must not be reclaimed or stolen
		assertEquals(0, cache.reclaimStoppedSources());
		assertTrue(cache.acquireHighPrioritySource().isEmpty());

		// Explicit release frees the reserved BGM slot
		assertTrue(cache.releaseSource(bgm));
		assertEquals(1, cache.getAvailableCount());
		assertTrue(cache.acquireBgmSource().isPresent());
	}

	@Test
	void callingCleanupOnPooledSourceReturnsItToCacheUntilCacheCleanup() {
		var cache = new SourceCache(32, 0, 0, this::createMockSource);

		var src = (MockSoundSource) cache.acquireSource().orElseThrow();
		src.play();
		assertEquals(1, cache.getActiveCount());

		// Simulates ECS AudioSystem or AudioSourceComponent calling source.cleanup() when finished
		src.cleanup();
		assertFalse(src.destroyed, "Pooled source native handle must not be deleted on release");
		assertEquals(0, cache.getActiveCount());

		// Cache cleanup destroys all underlying native handles
		cache.cleanup();
		assertFalse(cache.isInitialized());
		assertEquals(32, allocatedSources.stream().filter(s -> s.destroyed).count());
	}

	@Test
	void validatesAndUpdatesDynamicReservations() {
		assertThrows(IllegalArgumentException.class, () -> new SourceCache(32, -1, 0, this::createMockSource));
		assertThrows(IllegalArgumentException.class, () -> new SourceCache(32, 20, 15, this::createMockSource));

		var cache = new SourceCache(32, 0, 0, this::createMockSource);
		for (int i = 0; i < 30; i++) {
			cache.acquireSource(SourcePriority.NORMAL).orElseThrow().play();
		}
		// Reserving 4 HIGH + 2 BGM requires 6 free slots (currently only 2 free), evicting 4 oldest NORMAL sources
		cache.setReservedSources(4, 2);
		assertEquals(4, cache.getReservedHighPriorityCount());
		assertEquals(2, cache.getReservedBgmCount());
		assertEquals(26, cache.getActiveCount(SourcePriority.NORMAL));
		assertEquals(6, cache.getAvailableCount());
	}

	@Test
	void integratesWithLiveOpenALDeviceWhenAvailable() {
		long device = MemoryUtil.NULL;
		long context = MemoryUtil.NULL;
		ALCapabilities alCaps = null;
		SourceCache liveCache = null;
		try {
			try {
				device = alcOpenDevice((String) null);
			} catch (UnsatisfiedLinkError | NoClassDefFoundError | ExceptionInInitializerError _) {
				assumeTrue(false, "OpenAL native library not loaded for current OS classifier.");
			}
			assumeTrue(device != MemoryUtil.NULL, "No OpenAL audio device available in test environment.");

			ALCCapabilities deviceCaps = ALC.createCapabilities(device);
			context = alcCreateContext(device, (IntBuffer) null);
			assumeTrue(context != MemoryUtil.NULL, "Could not create OpenAL context.");
			alcMakeContextCurrent(context);
			alCaps = AL.createCapabilities(deviceCaps, MemoryUtil::memCallocPointer);
			alGetError(); // Clear any prior error state

			int expectedCapacity = SourceCache.resolveDeviceCapacity(device);
			assertTrue(expectedCapacity >= SourceCache.MIN_SOURCES);

			liveCache = new SourceCache(2, 1);
			liveCache.init(device);
			assertTrue(liveCache.getCapacity() >= SourceCache.MIN_SOURCES);
			assertEquals(AL_NO_ERROR, alGetError());

			SoundSource sfx = liveCache.acquireHighPrioritySource().orElseThrow();
			assertTrue(sfx.getSourceId() > 0);
			assertTrue(sfx.isInitial());
			sfx.setGain(0.5f);
			sfx.setPitch(1.1f);
			sfx.setLooping(true);
			assertEquals(AL_NO_ERROR, alGetError());

			assertTrue(liveCache.releaseSource(sfx));
			assertTrue(sfx.isInitial());
			assertEquals(AL_NO_ERROR, alGetError());

			liveCache.cleanup();
			assertEquals(AL_NO_ERROR, alGetError());
			liveCache = null;
		} finally {
			if (liveCache != null) {
				liveCache.cleanup();
			}
			if (context != MemoryUtil.NULL) {
				alcMakeContextCurrent(MemoryUtil.NULL);
				if (alCaps != null) {
					MemoryUtil.memFree(alCaps.getAddressBuffer());
				}
				alcDestroyContext(context);
			}
			if (device != MemoryUtil.NULL) {
				alcCloseDevice(device);
			}
		}
	}

	private static final class MockSoundSource extends SoundSource {
		private enum State { INITIAL, PLAYING, PAUSED, STOPPED }

		private State state = State.INITIAL;
		private boolean looping;
		private boolean relative;
		private float gain = 1.0f;
		private float pitch = 1.0f;
		private boolean destroyed;

		private MockSoundSource(int id) {
			super(id);
		}

		@Override
		public void play() {
			state = State.PLAYING;
		}

		@Override
		public void pause() {
			if (state == State.PLAYING) {
				state = State.PAUSED;
			}
		}

		@Override
		public void stop() {
			if (state == State.PLAYING || state == State.PAUSED) {
				state = State.STOPPED;
			}
		}

		void finishPlayback() {
			state = State.STOPPED;
		}

		@Override
		public void rewind() {
			state = State.INITIAL;
		}

		@Override
		public void reset() {
			stop();
			rewind();
			looping = false;
			relative = false;
			gain = 1.0f;
			pitch = 1.0f;
		}

		@Override
		protected void destroy() {
			stop();
			destroyed = true;
		}

		@Override
		public void setLooping(boolean loop) {
			this.looping = loop;
		}

		@Override
		public void setRelative(boolean relative) {
			this.relative = relative;
		}

		@Override
		public void setGain(float gain) {
			this.gain = gain;
		}

		@Override
		public void setPitch(float pitch) {
			this.pitch = pitch;
		}

		@Override
		public boolean isInitial() {
			return state == State.INITIAL;
		}

		@Override
		public boolean isPlaying() {
			return state == State.PLAYING;
		}

		@Override
		public boolean isPaused() {
			return state == State.PAUSED;
		}

		@Override
		public boolean isStopped() {
			return state == State.STOPPED;
		}
	}

}
