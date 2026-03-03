package com.anhvt86.carlab.server;

import android.app.Application;
import android.util.Log;

/**
 * CarControlApplication — The Application class for the server app (Car Control
 * Center).
 *
 * LEARN: The Application class is the very first object created when your app
 * process starts.
 * It lives as long as the app process lives. This makes it the ideal place to
 * hold objects
 * that need to be shared across ALL Activities and Services in the same app.
 *
 * LEARN: In Android Automotive / AAOS, you often see a pattern like:
 * Car mCar = Car.createCar(context);
 * CarPropertyManager mCarManager = mCar.getCarManager(...);
 * These objects are expensive to create and should be shared — not created per
 * Activity.
 * By placing them in Application, every component can access the same instance.
 *
 * WHY: If each Activity created its own CarManager, you would waste memory and
 * get
 * inconsistent state across the app. Application solves this.
 *
 * NOTE: Application.onCreate() runs on the MAIN thread, so do not do heavy work
 * here.
 * If initialization is expensive, consider lazy initialization or background
 * threads.
 *
 * Step 6: CarManager class created — see CarManager.java
 * Step 7: CarManager is now wired into this Application class below.
 *
 * LEARN: Any Activity or Service in this app can access CarManager via:
 * CarControlApplication app = (CarControlApplication) getApplication();
 * CarManager mgr = app.getCarManager();
 * This is the standard Android pattern for shared app-level objects.
 */
public class CarControlApplication extends Application {

    // LEARN: TAG is a convention for Android logging.
    // Using a consistent TAG helps you filter logs later with:
    // adb logcat -s CarControlApp
    // This directly supports your study note about logging and bugreport analysis.
    private static final String TAG = "CarControlApp";

    // LEARN: This is the shared CarManager instance.
    // It is created once in onCreate() and lives as long as the process lives.
    // All Activities and Services access this SAME object.
    //
    // WHY: This mirrors the real AAOS pattern:
    // Car mCar;
    // CarPropertyManager mCarPropertyManager;
    // Both are created once and shared across the app.
    private CarManager mCarManager;

    @Override
    public void onCreate() {
        super.onCreate();

        // LEARN: This is the earliest point in the app lifecycle.
        // At this moment:
        // - The app process has just started
        // - No Activity or Service has been created yet
        // - The main Looper is already running (so Handler can be used)
        //
        // WHY: We log here so that when reading logcat or a bugreport,
        // we can see exactly when the server app process started.
        // This is useful for debugging process death and restart scenarios.
        Log.d(TAG, "========================================");
        Log.d(TAG, "CarControlApplication.onCreate()");
        Log.d(TAG, "Server app process started.");
        Log.d(TAG, "Process ID: " + android.os.Process.myPid());
        Log.d(TAG, "========================================");

        // Step 6-7: Create and initialize the shared CarManager
        // LEARN: We create CarManager here so it exists before any Activity starts.
        // This guarantees that getCarManager() never returns null during normal
        // operation.
        mCarManager = new CarManager();
        mCarManager.initialize();

        Log.d(TAG, "CarManager created and initialized.");
        Log.d(TAG, "Initial state: " + mCarManager.getStateSummary());
    }

    /**
     * Get the shared CarManager instance.
     *
     * LEARN: Activities and Services call this to access the shared state:
     * CarControlApplication app = (CarControlApplication) getApplication();
     * CarManager mgr = app.getCarManager();
     *
     * WHY: This pattern ensures:
     * 1. Only ONE CarManager exists per process
     * 2. All components see the same state
     * 3. No need for static singletons (which are harder to test and
     * lifecycle-unsafe)
     *
     * NOTE: If the process was killed and restarted, a NEW CarManager is created
     * in onCreate(). The old state is lost. This is why process death matters!
     */
    public CarManager getCarManager() {
        return mCarManager;
    }

    // LEARN: onTerminate() is called ONLY in emulator environments, never on real
    // devices.
    // On real devices, the system just kills the process directly.
    // This is important for understanding process death (study note G):
    // - You cannot rely on cleanup code here
    // - If your app is killed, all objects in memory simply disappear
    // - This is why binder death / reconnect logic is so important
    @Override
    public void onTerminate() {
        super.onTerminate();
        Log.d(TAG, "CarControlApplication.onTerminate() — only called in emulator!");
    }
}
