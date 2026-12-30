package com.avogine.audio.util;

import static org.lwjgl.openal.ALC10.alcGetInteger;
import static org.lwjgl.openal.ALC11.ALC_MONO_SOURCES;

import java.util.*;
import java.util.function.Supplier;

import org.lwjgl.system.MemoryUtil;

import com.avogine.audio.data.*;
import com.avogine.logging.AvoLog;

/**
 * Fixed-size priority pool of OpenAL {@link SoundSource} instances.
 * <p>
 * Guarantees a minimum allocation of {@value #MIN_SOURCES} sources (or the OpenAL device's
 * {@code ALC_MONO_SOURCES} count when larger), supports dedicated quota reservations for
 * {@link SourcePriority#HIGH} and {@link SourcePriority#BGM} channels, automatically reclaims
 * non-reserved sources that have finished playing, and preempts lower-priority active sources
 * (oldest first) when capacity is exhausted.
 */
public class SourceCache {

	/** Minimum number of {@link SoundSource} instances allocated by a cache. */
	public static final int MIN_SOURCES = 32;

	private final List<SourceEntry> entries;
	private final Supplier<SoundSource> sourceFactory;
	private final Integer explicitCapacity;

	private int reservedHighPriority;
	private int reservedBgm;
	private long allocationSequence;
	private boolean initialized;

	/**
	 * Instantiate a {@link SourceCache} that sizes itself to at least {@value #MIN_SOURCES}
	 * (or {@code ALC_MONO_SOURCES} when initialized with an OpenAL device) with no upfront reserved quotas.
	 */
	public SourceCache() {
		this(0, 0);
	}

	/**
	 * Instantiate a {@link SourceCache} that sizes itself to at least {@value #MIN_SOURCES}
	 * (or {@code ALC_MONO_SOURCES} when initialized with an OpenAL device) with reserved quotas
	 * for high-priority and BGM sources.
	 * @param reservedHighPriority Number of slots reserved exclusively for {@link SourcePriority#HIGH}.
	 * @param reservedBgm Number of slots reserved exclusively for {@link SourcePriority#BGM}.
	 */
	public SourceCache(int reservedHighPriority, int reservedBgm) {
		validateReservations(MIN_SOURCES, reservedHighPriority, reservedBgm);
		this.entries = new ArrayList<>();
		this.sourceFactory = SoundSource::new;
		this.explicitCapacity = null;
		this.reservedHighPriority = reservedHighPriority;
		this.reservedBgm = reservedBgm;
	}

	/**
	 * Instantiate a {@link SourceCache} with an explicit capacity (clamped to at least {@value #MIN_SOURCES})
	 * and reserved quotas for high-priority and BGM sources.
	 * @param capacity Desired pool size; values below {@value #MIN_SOURCES} are raised to {@value #MIN_SOURCES}.
	 * @param reservedHighPriority Number of slots reserved exclusively for {@link SourcePriority#HIGH}.
	 * @param reservedBgm Number of slots reserved exclusively for {@link SourcePriority#BGM}.
	 */
	public SourceCache(int capacity, int reservedHighPriority, int reservedBgm) {
		this(capacity, reservedHighPriority, reservedBgm, SoundSource::new);
	}

	/**
	 * Instantiate a {@link SourceCache} with an explicit capacity, reserved quotas, and a custom
	 * {@link SoundSource} factory.
	 * @param capacity Desired pool size; values below {@value #MIN_SOURCES} are raised to {@value #MIN_SOURCES}.
	 * @param reservedHighPriority Number of slots reserved exclusively for {@link SourcePriority#HIGH}.
	 * @param reservedBgm Number of slots reserved exclusively for {@link SourcePriority#BGM}.
	 * @param sourceFactory Supplier used to instantiate each pooled {@link SoundSource}.
	 */
	public SourceCache(int capacity, int reservedHighPriority, int reservedBgm, Supplier<SoundSource> sourceFactory) {
		int clampedCapacity = resolveCapacity(capacity);
		validateReservations(clampedCapacity, reservedHighPriority, reservedBgm);
		this.entries = new ArrayList<>(clampedCapacity);
		this.sourceFactory = Objects.requireNonNull(sourceFactory, "sourceFactory must not be null.");
		this.explicitCapacity = clampedCapacity;
		this.reservedHighPriority = reservedHighPriority;
		this.reservedBgm = reservedBgm;
	}

	/**
	 * Clamp a reported or requested source count to at least {@value #MIN_SOURCES}.
	 * @param monoSources Reported {@code ALC_MONO_SOURCES} value or requested capacity.
	 * @return {@code Math.max(MIN_SOURCES, monoSources)}.
	 */
	public static int resolveCapacity(int monoSources) {
		return Math.max(MIN_SOURCES, monoSources);
	}

	/**
	 * Query {@code ALC_MONO_SOURCES} from an open OpenAL device and guarantee at least {@value #MIN_SOURCES}.
	 * @param device The OpenAL device handle, or {@link MemoryUtil#NULL}.
	 * @return the resolved pool capacity (at least {@value #MIN_SOURCES}).
	 */
	public static int resolveDeviceCapacity(long device) {
		if (device == MemoryUtil.NULL) {
			return MIN_SOURCES;
		}
		int monoSources = alcGetInteger(device, ALC_MONO_SOURCES);
		return resolveCapacity(monoSources);
	}

	/**
	 * Pre-allocate the source pool using the configured capacity (at least {@value #MIN_SOURCES}).
	 */
	public void init() {
		if (initialized) {
			return;
		}
		int targetCapacity = explicitCapacity != null ? explicitCapacity : MIN_SOURCES;
		allocatePool(targetCapacity);
	}

	/**
	 * Pre-allocate the source pool for an OpenAL device, allocating either the explicit capacity
	 * (if configured) or {@link #resolveDeviceCapacity(long)}.
	 * @param device The OpenAL device handle, or {@link MemoryUtil#NULL}.
	 */
	public void init(long device) {
		if (initialized) {
			return;
		}
		int targetCapacity = explicitCapacity != null ? explicitCapacity : resolveDeviceCapacity(device);
		allocatePool(targetCapacity);
	}

	/**
	 * Update the reserved slot quotas for {@link SourcePriority#HIGH} and {@link SourcePriority#BGM}.
	 * <p>
	 * If updating reservations reduces available general slots below currently active
	 * {@link SourcePriority#LOW} or {@link SourcePriority#NORMAL} non-reserved sources, excess
	 * lower-priority sources are preempted (lowest priority and oldest first) to honor the reservation.
	 * @param reservedHighPriority Number of slots reserved exclusively for {@link SourcePriority#HIGH}.
	 * @param reservedBgm Number of slots reserved exclusively for {@link SourcePriority#BGM}.
	 */
	public void setReservedSources(int reservedHighPriority, int reservedBgm) {
		int limit = getCapacity();
		validateReservations(limit, reservedHighPriority, reservedBgm);
		if (initialized) {
			reclaimStoppedSources();
			while (countUnfillableReservedSlots(reservedHighPriority, reservedBgm) > 0) {
				SourceEntry victim = findLowestGeneralVictim();
				if (victim == null) {
					throw new IllegalStateException("Cannot update reserved source quotas while persistent sources occupy required capacity.");
				}
				victim.release();
			}
		}
		this.reservedHighPriority = reservedHighPriority;
		this.reservedBgm = reservedBgm;
	}

	/**
	 * Acquire a {@link SoundSource} at {@link SourcePriority#NORMAL} priority.
	 * <p>
	 * The returned source is automatically eligible for reuse once playback transitions to {@code AL_STOPPED},
	 * or it may be returned early via {@link #releaseSource(SoundSource)}.
	 * @return an {@link Optional} containing the acquired {@link SoundSource}, or empty if no slot is available.
	 */
	public Optional<SoundSource> acquireSource() {
		return acquireSource(SourcePriority.NORMAL);
	}

	/**
	 * Acquire a {@link SoundSource} at the given {@link SourcePriority}.
	 * <p>
	 * The returned source is automatically eligible for reuse once playback transitions to {@code AL_STOPPED},
	 * or it may be returned early via {@link #releaseSource(SoundSource)}.
	 * @param priority The priority tier of the sound request.
	 * @return an {@link Optional} containing the acquired {@link SoundSource}, or empty if all eligible slots
	 * are occupied by equal-or-higher priority sounds.
	 */
	public Optional<SoundSource> acquireSource(SourcePriority priority) {
		return checkout(priority, false);
	}

	/**
	 * Convenience method to acquire a {@link SourcePriority#HIGH} priority {@link SoundSource}.
	 * @return an {@link Optional} containing the acquired {@link SoundSource}, or empty if unavailable.
	 */
	public Optional<SoundSource> acquireHighPrioritySource() {
		return acquireSource(SourcePriority.HIGH);
	}

	/**
	 * Convenience method to acquire a {@link SourcePriority#BGM} priority {@link SoundSource}.
	 * @return an {@link Optional} containing the acquired {@link SoundSource}, or empty if unavailable.
	 */
	public Optional<SoundSource> acquireBgmSource() {
		return acquireSource(SourcePriority.BGM);
	}

	/**
	 * Reserve a persistent {@link SoundSource} at the given {@link SourcePriority}.
	 * <p>
	 * Unlike {@link #acquireSource(SourcePriority)}, a reserved source remains exclusively leased
	 * even while paused or stopped (such as switching tracks on a dedicated BGM channel) and cannot
	 * be preempted until explicitly returned via {@link #releaseSource(SoundSource)}.
	 * @param priority The priority tier for the reservation.
	 * @return an {@link Optional} containing the reserved {@link SoundSource}, or empty if unavailable.
	 */
	public Optional<SoundSource> reserveSource(SourcePriority priority) {
		return checkout(priority, true);
	}

	/**
	 * Convenience method to reserve a persistent {@link SourcePriority#BGM} {@link SoundSource}
	 * that stays exclusively leased until {@link #releaseSource(SoundSource)} is called.
	 * @return an {@link Optional} containing the reserved BGM {@link SoundSource}, or empty if unavailable.
	 */
	public Optional<SoundSource> reserveBgmSource() {
		return reserveSource(SourcePriority.BGM);
	}

	/**
	 * Stop, reset, and return a leased {@link SoundSource} back to this cache.
	 * @param source The {@link SoundSource} to release.
	 * @return {@code true} if the source belonged to this cache and was active when released.
	 */
	public boolean releaseSource(SoundSource source) {
		if (source == null) {
			return false;
		}
		for (SourceEntry entry : entries) {
			if (entry.source == source) {
				if (!entry.inUse) {
					return false;
				}
				entry.release();
				return true;
			}
		}
		return false;
	}

	/**
	 * Scan active non-reserved sources and return any that have entered {@code AL_STOPPED} to the idle pool.
	 * @return the number of stopped sources reclaimed.
	 */
	public int reclaimStoppedSources() {
		int reclaimed = 0;
		for (SourceEntry entry : entries) {
			if (entry.inUse && !entry.persistent && entry.source.isStopped()) {
				entry.release();
				reclaimed++;
			}
		}
		return reclaimed;
	}

	/**
	 * @return {@code true} if the source pool has been allocated.
	 */
	public boolean isInitialized() {
		return initialized;
	}

	/**
	 * @return the total number of pooled {@link SoundSource} slots (allocated size once initialized,
	 * or configured minimum size prior to initialization).
	 */
	public int getCapacity() {
		if (initialized) {
			return entries.size();
		}
		return explicitCapacity != null ? explicitCapacity : MIN_SOURCES;
	}

	/**
	 * @return the number of slots currently leased (after reclaiming stopped non-persistent sources).
	 */
	public int getActiveCount() {
		if (!initialized) {
			return 0;
		}
		reclaimStoppedSources();
		int count = 0;
		for (SourceEntry entry : entries) {
			if (entry.inUse) {
				count++;
			}
		}
		return count;
	}

	/**
	 * @param priority The {@link SourcePriority} tier to count.
	 * @return the number of currently active sources leased at {@code priority}.
	 */
	public int getActiveCount(SourcePriority priority) {
		Objects.requireNonNull(priority, "priority must not be null.");
		if (!initialized) {
			return 0;
		}
		reclaimStoppedSources();
		int count = 0;
		for (SourceEntry entry : entries) {
			if (entry.inUse && entry.priority == priority) {
				count++;
			}
		}
		return count;
	}

	/**
	 * @return the number of currently idle slots in the pool.
	 */
	public int getAvailableCount() {
		if (!initialized) {
			return getCapacity();
		}
		return entries.size() - getActiveCount();
	}

	/**
	 * @return the number of slots reserved exclusively for {@link SourcePriority#HIGH}.
	 */
	public int getReservedHighPriorityCount() {
		return reservedHighPriority;
	}

	/**
	 * @return the number of slots reserved exclusively for {@link SourcePriority#BGM}.
	 */
	public int getReservedBgmCount() {
		return reservedBgm;
	}

	/**
	 * Destroy all pooled {@link SoundSource} instances and reset the cache.
	 */
	public void cleanup() {
		for (SourceEntry entry : entries) {
			entry.source.setPoolReleaseCallback(null);
			entry.source.cleanup();
		}
		entries.clear();
		initialized = false;
	}

	private void allocatePool(int targetCapacity) {
		entries.clear();
		for (int i = 0; i < targetCapacity; i++) {
			try {
				SoundSource source = sourceFactory.get();
				source.setPoolReleaseCallback(() -> releaseSource(source));
				entries.add(new SourceEntry(source));
			} catch (RuntimeException e) {
				if (entries.isEmpty()) {
					throw e;
				}
				AvoLog.log().warn("Stopped allocating OpenAL sources at {} of {} requested slots.", entries.size(), targetCapacity, e);
				break;
			}
		}
		if (reservedHighPriority + reservedBgm > entries.size()) {
			reservedBgm = Math.min(reservedBgm, entries.size());
			reservedHighPriority = Math.min(reservedHighPriority, entries.size() - reservedBgm);
		}
		initialized = true;
	}

	private Optional<SoundSource> checkout(SourcePriority priority, boolean persistent) {
		Objects.requireNonNull(priority, "priority must not be null.");
		ensureInitialized();
		reclaimStoppedSources();

		int activeHigh = 0;
		int activeBgm = 0;
		int totalActive = 0;
		SourceEntry firstFree = null;

		for (SourceEntry entry : entries) {
			if (entry.inUse) {
				totalActive++;
				if (entry.priority == SourcePriority.HIGH) {
					activeHigh++;
				} else if (entry.priority == SourcePriority.BGM) {
					activeBgm++;
				}
			} else if (firstFree == null) {
				firstFree = entry;
			}
		}

		int freeSlots = entries.size() - totalActive;
		int neededForHigh = Math.max(0, reservedHighPriority - activeHigh);
		int neededForBgm = Math.max(0, reservedBgm - activeBgm);

		boolean canTakeFree = switch (priority) {
			case LOW, NORMAL -> freeSlots > neededForHigh + neededForBgm;
			case HIGH -> freeSlots > neededForBgm;
			case BGM -> freeSlots > neededForHigh;
		};

		if (canTakeFree && firstFree != null) {
			firstFree.lease(priority, persistent, ++allocationSequence);
			return Optional.of(firstFree.source);
		}

		SourceEntry victim = findPreemptibleEntry(priority, activeHigh);
		if (victim != null) {
			victim.lease(priority, persistent, ++allocationSequence);
			return Optional.of(victim.source);
		}

		return Optional.empty();
	}

	private SourceEntry findPreemptibleEntry(SourcePriority incomingPriority, int activeHigh) {
		SourceEntry bestVictim = null;
		for (SourceEntry entry : entries) {
			if (!entry.inUse || entry.persistent) {
				continue;
			}
			if (entry.priority.ordinal() >= incomingPriority.ordinal()) {
				continue;
			}
			// Protect reserved HIGH quota from being stolen by overflow BGM requests
			if (entry.priority == SourcePriority.HIGH && activeHigh <= reservedHighPriority) {
				continue;
			}
			if (bestVictim == null
					|| entry.priority.ordinal() < bestVictim.priority.ordinal()
					|| (entry.priority == bestVictim.priority && entry.sequence < bestVictim.sequence)) {
				bestVictim = entry;
			}
		}
		return bestVictim;
	}

	private int countUnfillableReservedSlots(int targetReservedHigh, int targetReservedBgm) {
		int activeHigh = 0;
		int activeBgm = 0;
		int totalActive = 0;
		for (SourceEntry entry : entries) {
			if (entry.inUse) {
				totalActive++;
				if (entry.priority == SourcePriority.HIGH) {
					activeHigh++;
				} else if (entry.priority == SourcePriority.BGM) {
					activeBgm++;
				}
			}
		}
		int freeSlots = entries.size() - totalActive;
		int needed = Math.max(0, targetReservedHigh - activeHigh) + Math.max(0, targetReservedBgm - activeBgm);
		return Math.max(0, needed - freeSlots);
	}

	private SourceEntry findLowestGeneralVictim() {
		SourceEntry bestVictim = null;
		for (SourceEntry entry : entries) {
			if (!entry.inUse || entry.persistent) {
				continue;
			}
			if (entry.priority != SourcePriority.LOW && entry.priority != SourcePriority.NORMAL) {
				continue;
			}
			if (bestVictim == null
					|| entry.priority.ordinal() < bestVictim.priority.ordinal()
					|| (entry.priority == bestVictim.priority && entry.sequence < bestVictim.sequence)) {
				bestVictim = entry;
			}
		}
		return bestVictim;
	}

	private void ensureInitialized() {
		if (!initialized) {
			init();
		}
	}

	private static void validateReservations(int capacity, int reservedHighPriority, int reservedBgm) {
		if (reservedHighPriority < 0 || reservedBgm < 0) {
			throw new IllegalArgumentException("Reserved source counts must not be negative.");
		}
		if (reservedHighPriority + reservedBgm > capacity) {
			throw new IllegalArgumentException(
					"Combined reserved sources (" + (reservedHighPriority + reservedBgm) + ") exceed pool capacity (" + capacity + ").");
		}
	}

	private static final class SourceEntry {
		private final SoundSource source;
		private SourcePriority priority = SourcePriority.NORMAL;
		private boolean inUse;
		private boolean persistent;
		private long sequence;

		private SourceEntry(SoundSource source) {
			this.source = source;
		}

		private void lease(SourcePriority priority, boolean persistent, long sequence) {
			source.reset();
			this.priority = priority;
			this.persistent = persistent;
			this.sequence = sequence;
			this.inUse = true;
		}

		private void release() {
			source.reset();
			this.inUse = false;
			this.persistent = false;
			this.priority = SourcePriority.NORMAL;
		}
	}

}
