package com.avogine.audio.data;

/**
 * Priority tiers used when acquiring or reserving {@link SoundSource} instances
 * from {@link com.avogine.audio.util.SourceCache}.
 */
public enum SourcePriority {
	/** Ambient or cosmetic sound effects that are evicted first when the pool is full. */
	LOW,
	/** Default priority for standard gameplay sound effects. */
	NORMAL,
	/** Important gameplay cues that can preempt {@link #LOW} and {@link #NORMAL} sources. */
	HIGH,
	/** Background music channels; highest priority and never preempted by lower tiers. */
	BGM
}
