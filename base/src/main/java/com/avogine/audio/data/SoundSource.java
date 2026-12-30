package com.avogine.audio.data;

import static org.lwjgl.openal.AL10.*;

import org.joml.Vector3f;
import org.lwjgl.openal.AL11;

/**
 *
 */
public class SoundSource {

	private final int sourceId;
	private Runnable poolReleaseCallback;

	/**
	 * Instantiate a non-looping, non-relative {@link SoundSource}.
	 */
	public SoundSource() {
		this(false, false);
	}

	/**
	 * Instantiate a {@link SoundSource} wrapping an existing source identifier.
	 * @param sourceId The OpenAL source handle.
	 */
	protected SoundSource(int sourceId) {
		this.sourceId = sourceId;
	}

	/**
	 * 
	 * @param loop If the sound should restart playing when it ends.
	 * @param relative If the position of the source is relative to the listener or not.
	 * Note that 3D audio will only work with mono (single channel) sounds. Any stereo sounds will ignore all
	 * source relative/distance fall-off settings.
	 */
	public SoundSource(boolean loop, boolean relative) {
		this.sourceId = alGenSources();
		setLooping(loop);
		setRelative(relative);
	}

	public void play() {
		alSourcePlay(sourceId);
	}
	
	public void pause() {
		alSourcePause(sourceId);
	}

	public void stop() {
		alSourceStop(sourceId);
	}

	public void rewind() {
		alSourceRewind(sourceId);
	}

	/**
	 * Stop playback, detach any bound buffer, rewind state to {@code AL_INITIAL},
	 * and restore default OpenAL parameters for safe reuse in a pool.
	 */
	public void reset() {
		stop();
		alSourcei(sourceId, AL_BUFFER, 0);
		rewind();
		setLooping(false);
		setRelative(false);
		setGain(1.0f);
		setPitch(1.0f);
		alSource3f(sourceId, AL_POSITION, 0.0f, 0.0f, 0.0f);
		alSource3f(sourceId, AL_VELOCITY, 0.0f, 0.0f, 0.0f);
	}

	/**
	 * Release this source. When managed by {@link com.avogine.audio.util.SourceCache},
	 * this returns the source to the cache instead of deleting the underlying OpenAL handle.
	 */
	public void cleanup() {
		if (poolReleaseCallback != null) {
			poolReleaseCallback.run();
			return;
		}
		destroy();
	}

	/**
	 * Stop playback and delete the underlying OpenAL source handle.
	 */
	protected void destroy() {
		stop();
		alDeleteSources(sourceId);
	}

	/**
	 * Register or clear a callback invoked when {@link #cleanup()} is called on a pooled source.
	 * @param poolReleaseCallback Callback to return this source to its owning cache, or {@code null} when unpooled.
	 */
	public void setPoolReleaseCallback(Runnable poolReleaseCallback) {
		this.poolReleaseCallback = poolReleaseCallback;
	}

	public void setBuffer(int bufferId) {
		stop();
		alSourcei(sourceId, AL_BUFFER, bufferId);
	}

	public void setLooping(boolean loop) {
		alSourcei(sourceId, AL_LOOPING, loop ? AL_TRUE : AL_FALSE);
	}

	public void setRelative(boolean relative) {
		alSourcei(sourceId, AL_SOURCE_RELATIVE, relative ? AL_TRUE : AL_FALSE);
	}

	public void setPosition(Vector3f position) {
		alSource3f(sourceId, AL_POSITION, position.x, position.y, position.z);
	}

	public void setVelocity(Vector3f speed) {
		alSource3f(sourceId, AL_VELOCITY, speed.x, speed.y, speed.z);
	}

	public void setGain(float gain) {
		alSourcef(sourceId, AL_GAIN, gain);
	}

	public void setPitch(float pitch) {
		alSourcef(sourceId, AL_PITCH, pitch);
	}

	/**
	 * @return the OpenAL source identifier.
	 */
	public int getSourceId() {
		return sourceId;
	}
	
	public boolean isInitial() {
		return alGetSourcei(sourceId, AL_SOURCE_STATE) == AL_INITIAL;
	}
	
	public boolean isPlaying() {
		return alGetSourcei(sourceId, AL_SOURCE_STATE) == AL_PLAYING;
	}
	
	public boolean isPaused() {
		return alGetSourcei(sourceId, AL_SOURCE_STATE) == AL_PAUSED;
	}
	
	public boolean isStopped() {
		return alGetSourcei(sourceId, AL_SOURCE_STATE) == AL_STOPPED;
	}
	
	public float getSampleOffset() {
		return alGetSourcef(sourceId, AL11.AL_SEC_OFFSET);
	}

}
