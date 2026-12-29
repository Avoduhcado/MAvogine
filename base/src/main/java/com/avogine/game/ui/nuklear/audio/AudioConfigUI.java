package com.avogine.game.ui.nuklear.audio;

import static org.lwjgl.nuklear.Nuklear.*;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.lwjgl.nuklear.*;

/**
 *
 */
public class AudioConfigUI {

	private static final String SYSTEM_DEFAULT = "System Default";
	private static final String OPENAL_PREFIX = "OpenAL Soft on ";
	
	private final Consumer<Float> changeVolume;
	private final Consumer<String> changeDevice;

	private final int[] volume = new int[1];
	private int deviceSelection;
	private List<String> deviceList;
	private String deviceListString;
	
	private NkVec2 comboBounds;
	
	/**
	 * @param listenerVolume 
	 * @param audioDevices 
	 * @param currentDevice 
	 * @param changeVolume 
	 * @param changeDevice 
	 */
	public AudioConfigUI(float listenerVolume, List<String> audioDevices, String currentDevice, Consumer<Float> changeVolume, Consumer<String> changeDevice) {
		setUIVolume(listenerVolume);
		deviceList = audioDevices;
		
		deviceListString = SYSTEM_DEFAULT + "\0" + deviceList.stream()
			.map(s -> {
				if (s.startsWith(OPENAL_PREFIX)) {
					return s.substring(OPENAL_PREFIX.length());
				}
				return s;
			})
			.collect(Collectors.joining("\0"));
		deviceSelection = deviceList.indexOf(currentDevice) + 1;
		
		comboBounds = NkVec2.malloc().set(400, 400);
		
		this.changeVolume = changeVolume;
		this.changeDevice = changeDevice;
	}

	/**
	 * @param context
	 */
	public void layout(NkContext context) {
		nk_layout_row_dynamic(context, 25, 1);
		nk_label(context, "Volume:", NK_TEXT_LEFT);
		float previousVolume = volume[0];
		nk_property_int(context, "Master:", 0, volume, 100, 1, 0.5f);
		if (previousVolume != volume[0]) {
			changeVolume.accept(getALVolume());
		}
		
		nk_label(context, "Playback Device:", NK_TEXT_LEFT);
		int currentSelection = deviceSelection;
		deviceSelection = nk_combo_string(context, deviceListString, deviceSelection, deviceList.size() + 1, 25, comboBounds);
		if (currentSelection != deviceSelection) {
			if (deviceSelection == 0) {
				changeDevice.accept(null);
			} else {
				changeDevice.accept(deviceList.get(deviceSelection - 1));
			}
		}
	}
	
	private float getALVolume() {
		return volume[0] / 100.0f;
	}
	
	private void setUIVolume(float alVolume) {
		this.volume[0] = (int) (alVolume * 100);
	}
	
	/**
	 * 
	 */
	public void cleanup() {
		comboBounds.free();
	}

}
