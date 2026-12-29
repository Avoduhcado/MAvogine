package com.avogine.game.scene;

import org.joml.Matrix4f;

/**
 *
 */
public interface Projection {

	/**
	 * @param width
	 * @param height
	 */
	public void update(int width, int height);
	
	/**
	 * @return the projection matrix
	 */
	public Matrix4f matrix();
	
}
