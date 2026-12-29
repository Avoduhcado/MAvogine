package com.avogine.game.scene;

import static org.joml.Matrix4fc.PROPERTY_PERSPECTIVE;

import org.joml.Matrix4f;

/**
 * @param matrix 
 */
public record PerspectiveProjection(Matrix4f matrix) implements Projection {
	private static final float FOV = (float) Math.toRadians(60.0f);
	private static final float Z_NEAR = 0.01f;
	private static final float Z_FAR = 1000.0f;
	
	/**
	 * 
	 */
	public PerspectiveProjection {
		if (matrix.properties() != PROPERTY_PERSPECTIVE) {
			throw new IllegalArgumentException("Perspective projection matrix is invalid.");
		}
	}
	
	/**
	 * @param fov
	 * @param aspect
	 * @param near
	 * @param far
	 */
	public PerspectiveProjection(float fov, float aspect, float near, float far) {
		this(new Matrix4f().setPerspective(fov, aspect, near, far));
	}
	
	/**
	 * @param aspect
	 */
	public PerspectiveProjection(float aspect) {
		this(FOV, aspect, Z_NEAR, Z_FAR);
	}
	
	/**
	 * @param width
	 * @param height
	 */
	public void update(int width, int height) {
		matrix.setPerspective(matrix.perspectiveFov(), (float) width / height, matrix.perspectiveNear(), matrix.perspectiveFar());
	}
	
}
