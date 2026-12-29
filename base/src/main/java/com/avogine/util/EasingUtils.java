package com.avogine.util;

/**
 * Utility for applying easing functions to compute interpolated values.
 */
public class EasingUtils {
	
	private EasingUtils() {
		
	}
	
	/**
	 * Change over time at linear rate
	 * @param time The current time between the start and end of the change.
	 * @param begin The beginning value to be interpolated from.
	 * @param change The total change from beginning value to expected end value.
	 * @param duration The total time to get from the beginning value to expected end value.
	 * @return a value linearly interpolated between {@code begin} and {@code begin + change} after {@code time} over {@code duration}.
	 */
	public static float linear(float time, float begin, float change, float duration) {
		time /= duration;
		return change * time + begin;
	}
	
	/**
	 * Quadratic easing function starting out slowly before speeding up.
	 * @param t
	 * @return The eased transformation.
	 */
	public static float easeInQuad(float t) {
		return t * t;
	}
	
	/**
	 * Quadratic easing function starting out quickly before slowing down.
	 * @param t
	 * @return The eased transformation.
	 */
	public static float easeOutQuad(float t) {
		return 1f - (1f - t) * (1f - t);
	}
	
	/**
	 * Start fast then slow down
	 * @param time The current time between the start and end of the change.
	 * @param begin The beginning value to be interpolated from.
	 * @param change The total change from beginning value to expected end value.
	 * @param duration The total time to get from the beginning value to expected end value.
	 * @return a value interpolated between {@code begin} and {@code begin + change} after {@code time} over {@code duration} with an ease-out formula.
	 */
	public static float easeOutQuadScalar(float time, float begin, float change, float duration) {
		time /= duration;
		return -change * time * (time - 2) + begin;
	}
	
	/**
	 * Ease the value t using an in-out quadratic formula.
	 * </p>
	 * Starts out slow, and ends slow.
	 * @param t 
	 * @return The eased transformation.
	 */
	public static float easeInOutQuad(float t) {
		if (t < 0.5f) {
			return 2f * t * t;
		} else {
			float f = -2f * t + 2f;
			return 1f - (f * f) / 2f;
		}
	}
	
}
