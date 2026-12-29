package com.avogine.game.scene;

import com.avogine.io.Window;

/**
 * 
 */
public abstract class Scene {

	protected final Projection projection;
	protected final Camera camera;
	
	/**
	 * 
	 */
	protected Scene(int width, int height) {
		this(new PerspectiveProjection((float) width / height), new Camera());
	}
	
	protected Scene(Projection projection, Camera camera) {
		this.projection = projection;
		this.camera = camera;
	}
	
	/**
	 * @param window
	 */
	public abstract void init(Window window);
	
	/**
	 * 
	 */
	public abstract void cleanup();
	
	/**
	 * @param width
	 * @param height
	 */
	public abstract void resize(int width, int height);
	
	/**
	 * @return the projection
	 */
	public Projection getProjection() {
		return projection;
	}
	
	/**
	 * @return the camera
	 */
	public Camera getCamera() {
		return camera;
	}
	
}
