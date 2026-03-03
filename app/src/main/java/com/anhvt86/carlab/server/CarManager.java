package com.anhvt86.carlab.server;

import android.util.Log;

/**
 * CarManager — The central shared manager for the server app.
 *
 * LEARN: This class represents the "shared object" pattern from your study
 * notes.
 * In real Android Automotive apps, you would have something like:
 * Car mCar = Car.createCar(context);
 * CarPropertyManager mgr = (CarPropertyManager)
 * mCar.getCarManager(Car.PROPERTY_SERVICE);
 *
 * In our practice project, CarManager simulates that role:
 * - It holds vehicle state (speed, battery, doors, GPS)
 * - It holds media state (playing, volume)
 * - It will provide methods for diagnostics, scheduling, etc.
 * - It lives inside CarControlApplication so ALL components share ONE instance
 *
 * WHY: If multiple Activities or Services each created their own state,
 * they would be inconsistent. One Activity might show speed = 60,
 * while another shows speed = 0. A single shared CarManager prevents this.
 *
 * NOTE: This class is NOT a Service. It is a plain Java object.
 * The RemoteCarService (Step 8) will use this object to answer AIDL requests.
 * Activities will also use this object to display local state.
 *
 * LEARN: The lifecycle of this object is tied to the Application.
 * When the process dies, this object dies too. There is no automatic
 * persistence.
 * This is important for understanding process death (study note G).
 *
 * TODO-STEP: Step 8 will create RemoteCarService that delegates to this
 * CarManager.
 * TODO-STEP: Later steps will add vehicle state, media commands, diagnostics,
 * etc.
 */
public class CarManager {

    private static final String TAG = "CarManager";

    // ============================================================
    // Vehicle State
    // LEARN: These fields simulate real vehicle properties.
    // In a real AAOS app, these would come from the vehicle HAL
    // via CarPropertyManager. Here we simulate them in memory.
    // ============================================================
    private int speed = 0; // km/h
    private int batteryLevel = 100; // 0-100 percent
    private boolean doorsLocked = true;
    private boolean gpsAvailable = true;

    // ============================================================
    // Media State
    // ============================================================
    private boolean mediaPlaying = false;
    private int volume = 50; // 0-100

    // ============================================================
    // Manager State
    // ============================================================
    private boolean initialized = false;

    /**
     * Initialize the CarManager.
     *
     * LEARN: In real apps, initialization might involve connecting to
     * hardware services, loading saved state, etc. Here we keep it simple.
     *
     * WHY: We separate initialize() from the constructor so that:
     * 1. Construction is always fast (safe for Application.onCreate)
     * 2. We can clearly see when initialization happens in logs
     * 3. Later we could make initialization async if needed
     */
    public void initialize() {
        Log.d(TAG, "CarManager.initialize() — setting up initial vehicle state");
        speed = 0;
        batteryLevel = 100;
        doorsLocked = true;
        gpsAvailable = true;
        mediaPlaying = false;
        volume = 50;
        initialized = true;
        Log.d(TAG, "CarManager initialized successfully.");
    }

    /**
     * Check if the manager has been initialized.
     *
     * NOTE: Remote callers should check this before using other methods.
     * If the app was just restarted after process death, the manager
     * might not be ready yet.
     */
    public boolean isInitialized() {
        return initialized;
    }

    // ============================================================
    // Vehicle State — Getters
    // LEARN: These are simple getters now. Later, when accessed from
    // a remote process via AIDL, they will be called on a Binder thread.
    // That's why thread safety will become important in later steps.
    // ============================================================

    public int getSpeed() {
        return speed;
    }

    public int getBatteryLevel() {
        return batteryLevel;
    }

    public boolean isDoorsLocked() {
        return doorsLocked;
    }

    public boolean isGpsAvailable() {
        return gpsAvailable;
    }

    // ============================================================
    // Vehicle State — Setters (simulate state changes)
    // ============================================================

    public void setSpeed(int speed) {
        Log.d(TAG, "Speed changed: " + this.speed + " -> " + speed);
        this.speed = speed;
    }

    public void setBatteryLevel(int level) {
        Log.d(TAG, "Battery changed: " + this.batteryLevel + " -> " + level);
        this.batteryLevel = level;
    }

    public void setDoorsLocked(boolean locked) {
        Log.d(TAG, "Doors " + (locked ? "LOCKED" : "UNLOCKED"));
        this.doorsLocked = locked;
    }

    public void setGpsAvailable(boolean available) {
        Log.d(TAG, "GPS " + (available ? "AVAILABLE" : "UNAVAILABLE"));
        this.gpsAvailable = available;
    }

    // ============================================================
    // Media — Commands
    // TODO-STEP: Later steps will expose these through AIDL
    // ============================================================

    public void mediaPlay() {
        Log.d(TAG, "Media: PLAY");
        mediaPlaying = true;
    }

    public void mediaPause() {
        Log.d(TAG, "Media: PAUSE");
        mediaPlaying = false;
    }

    public boolean isMediaPlaying() {
        return mediaPlaying;
    }

    public int getVolume() {
        return volume;
    }

    public void setVolume(int volume) {
        Log.d(TAG, "Volume changed: " + this.volume + " -> " + volume);
        this.volume = Math.max(0, Math.min(100, volume));
    }

    /**
     * Get a summary of the current state for logging/debugging.
     *
     * LEARN: This kind of method is very useful when reading logcat output.
     * You can quickly see the full state at any point in time.
     */
    public String getStateSummary() {
        return "VehicleState{" +
                "speed=" + speed +
                ", battery=" + batteryLevel +
                ", doorsLocked=" + doorsLocked +
                ", gps=" + gpsAvailable +
                ", mediaPlaying=" + mediaPlaying +
                ", volume=" + volume +
                "}";
    }
}
