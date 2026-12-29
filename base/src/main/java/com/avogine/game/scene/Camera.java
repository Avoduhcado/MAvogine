package com.avogine.game.scene;

import org.joml.Matrix4f;

/**
 * @param viewMatrix 
 */
public record Camera(Matrix4f viewMatrix) {

	/**
	 *  
	 */
	public Camera() {
		this(new Matrix4f());
	}
	
}
