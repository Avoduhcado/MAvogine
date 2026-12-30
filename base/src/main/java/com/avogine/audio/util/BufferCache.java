package com.avogine.audio.util;

import java.util.*;
import java.util.function.Function;

import com.avogine.audio.data.SoundBuffer;

/**
 * Cache for loaded {@link SoundBuffer} resources keyed by resource path or identifier.
 */
public class BufferCache {

	private final Map<String, SoundBuffer> bufferMap;
	private final Function<String, SoundBuffer> bufferLoader;

	/**
	 * Instantiate a new {@link BufferCache} using {@link SoundBuffer#SoundBuffer(String)} to load buffers.
	 */
	public BufferCache() {
		this(SoundBuffer::new);
	}

	/**
	 * Instantiate a new {@link BufferCache} with a custom loader function.
	 * @param bufferLoader Function used to load a {@link SoundBuffer} for an uncached key.
	 */
	public BufferCache(Function<String, SoundBuffer> bufferLoader) {
		this.bufferMap = new HashMap<>();
		this.bufferLoader = Objects.requireNonNull(bufferLoader, "bufferLoader must not be null.");
	}

	/**
	 * Retrieve a cached {@link SoundBuffer} for {@code filePath}, loading and caching it if absent.
	 * @param filePath The audio resource path.
	 * @return the cached or newly loaded {@link SoundBuffer}.
	 */
	public SoundBuffer getBuffer(String filePath) {
		Objects.requireNonNull(filePath, "filePath must not be null.");
		return bufferMap.computeIfAbsent(filePath, bufferLoader);
	}

	/**
	 * @param id The buffer key or resource path.
	 * @return {@code true} if a buffer with {@code id} is currently cached.
	 */
	public boolean contains(String id) {
		return bufferMap.containsKey(id);
	}

	/**
	 * Manually store a {@link SoundBuffer} in the cache if the key is not already mapped.
	 * @param id The identifier to associate with {@code buffer}.
	 * @param buffer The {@link SoundBuffer} to cache.
	 * @return the previous buffer associated with {@code id}, or {@code null} if there was no mapping.
	 */
	public SoundBuffer putBuffer(String id, SoundBuffer buffer) {
		Objects.requireNonNull(id, "id must not be null.");
		Objects.requireNonNull(buffer, "buffer must not be null.");
		return bufferMap.putIfAbsent(id, buffer);
	}

	/**
	 * Remove and clean up a cached {@link SoundBuffer} if present.
	 * @param id The identifier of the buffer to remove.
	 * @return {@code true} if a cached buffer was removed and cleaned up.
	 */
	public boolean removeBuffer(String id) {
		SoundBuffer removed = bufferMap.remove(id);
		if (removed != null) {
			removed.cleanup();
			return true;
		}
		return false;
	}

	/**
	 * @return the number of currently cached {@link SoundBuffer} instances.
	 */
	public int size() {
		return bufferMap.size();
	}

	/**
	 * Clean up all cached {@link SoundBuffer} instances and clear the cache.
	 */
	public void cleanup() {
		bufferMap.values().forEach(SoundBuffer::cleanup);
		bufferMap.clear();
	}

}
