package com.anhvt86.carlab.server;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.util.Log;

/**
 * RemoteCarService — The bound service that exposes car control to other apps
 * via AIDL.
 *
 * LEARN: There are 3 types of services in Android:
 * 1. Started Service — started with startService(), runs independently
 * 2. Bound Service — started with bindService(), clients bind/unbind to it
 * 3. Both — can be both started and bound
 *
 * This is a BOUND service. The client app (Car Client Monitor) will call
 * bindService() to connect, and unbindService() to disconnect.
 *
 * WHY: We use a bound service because:
 * - We need two-way communication (client calls server, server calls back)
 * - AIDL requires a bound service to deliver the IBinder to the client
 * - The service lifecycle is tied to its clients (no clients = service can
 * stop)
 *
 * LEARN: Bound service lifecycle:
 * 1. First client calls bindService() → onCreate() → onBind()
 * 2. More clients bind → onBind() is NOT called again (same IBinder reused)
 * 3. Clients call methods via IBinder → methods run on Binder thread pool (NOT
 * main thread!)
 * 4. Last client calls unbindService() → onUnbind()
 * 5. If onUnbind() returns true → onRebind() on next bind
 * 6. No more clients → onDestroy()
 *
 * NOTE: When a remote client (different process) calls methods on the IBinder,
 * those calls arrive on a BINDER THREAD, not the main thread. This is critical
 * for understanding threading in AIDL services.
 */
public class RemoteCarService extends Service {

    private static final String TAG = "RemoteCarService";

    // LEARN: We get the shared CarManager from the Application.
    // This is the same object that Activities use.
    // This means if an Activity changes state, the Service sees it too, and vice
    // versa.
    private CarManager mCarManager;

    // ================================================================
    // Callback Management (Step 12a)
    // ================================================================
    //
    // LEARN: RemoteCallbackList is Android's built-in helper for managing
    // cross-process callbacks. You MUST use this instead of a plain List.
    //
    // WHY NOT a regular ArrayList<ICarServiceCallback>?
    // 1. THREAD SAFETY: AIDL methods run on Binder threads. Multiple clients
    // could register/unregister simultaneously. RemoteCallbackList handles
    // the synchronization internally.
    //
    // 2. DEAD OBJECT CLEANUP: If a client process dies without unregistering,
    // a plain list would hold a dead reference. When you try to call it,
    // you get DeadObjectException. RemoteCallbackList automatically detects
    // dead clients and removes them.
    //
    // 3. IDENTITY: AIDL interfaces are proxied across processes. Two calls to
    // registerCallback() from the same client might give different Java
    // objects on the server side. RemoteCallbackList uses the underlying
    // IBinder identity to correctly match register/unregister pairs.
    //
    // HOW TO USE:
    // - register(callback) → adds the callback
    // - unregister(callback) → removes it (matched by IBinder identity)
    // - beginBroadcast() → locks the list and returns count
    // - getBroadcastItem(i) → get callback at index i
    // - finishBroadcast() → unlocks the list (MUST be called!)
    //
    // NOTE: In real AAOS, CarPropertyManager uses a similar pattern internally.
    // When you call registerCallback(), the Car library manages a
    // RemoteCallbackList under the hood.
    private final RemoteCallbackList<ICarServiceCallback> mCallbacks = new RemoteCallbackList<>();

    // ================================================================
    // Diagnostic Scan (Step 12c)
    // ================================================================
    //
    // LEARN: For long-running tasks in a Service, we use a HandlerThread.
    //
    // WHY HandlerThread instead of plain Thread?
    // 1. HandlerThread has its own Looper → you can post work to it
    // 2. Work is queued and executed in order (message queue)
    // 3. Easy to cancel by removing pending messages
    // 4. Clean shutdown with quit() or quitSafely()
    // 5. Avoids creating a new thread for every task
    //
    // WHY NOT run on the Binder thread pool?
    // - AIDL calls run on the Binder pool by default
    // - But the pool has limited threads (~16)
    // - A long-running scan would block one thread for seconds
    // - This could starve other AIDL calls
    // - So we move heavy work to our OWN background thread
    //
    // In real AAOS:
    // CarDiagnosticManager runs scans on internal worker threads.
    // Results are delivered via registered listeners.
    private HandlerThread mScanThread;
    private Handler mScanHandler;

    // LEARN: 'volatile' keyword is needed here.
    // This flag is SET on a Binder thread (cancelDiagnosticScan)
    // and READ on the HandlerThread (during scan loop).
    // Without volatile, the HandlerThread might cache the old value
    // and never see the cancellation. Volatile forces reads/writes
    // to go to main memory, not thread-local cache.
    private volatile boolean mScanCancelled = false;
    private volatile boolean mScanRunning = false;

    // ================================================================
    // Step 12d: Runtime Permission Check (Layer 2)
    // ================================================================
    //
    // LEARN: Manifest-level android:permission is Layer 1.
    // Runtime check is Layer 2 — defense-in-depth.
    //
    // WHY BOTH?
    // Layer 1 (manifest): Prevents unauthorized apps from BINDING.
    // But once bound, ALL AIDL methods are accessible.
    // Layer 2 (runtime): Can protect INDIVIDUAL methods.
    // E.g., "you can read speed, but only privileged apps can set speed"
    //
    // In real AAOS:
    // CarPropertyService checks permissions PER PROPERTY:
    // - Reading PERF_VEHICLE_SPEED requires CAR_SPEED
    // - Reading HVAC_TEMPERATURE requires CAR_HVAC
    // - Writing any property may require additional permissions
    //
    // HOW checkCallingPermission works:
    // - Binder.getCallingUid() identifies the caller
    // - checkCallingPermission() asks PackageManager:
    // "Does the app with this UID hold this permission?"
    // - Returns PERMISSION_GRANTED or PERMISSION_DENIED
    //
    // NOTE: checkCallingPermission() inspects the CALLING app's identity,
    // NOT your own. It uses Binder's caller tracking automatically.
    private static final String PERMISSION_BIND = "com.anhvt86.carlab.permission.BIND_CAR_SERVICE";

    /**
     * Checks if the calling app has the BIND_CAR_SERVICE permission.
     * Throws SecurityException if not authorized.
     *
     * LEARN: This pattern is used throughout AAOS:
     * CarServiceUtils.assertPermission(context, permission)
     */
    private void enforceCallerPermission(String methodName) {
        int result = checkCallingPermission(PERMISSION_BIND);
        if (result != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            int callingUid = Binder.getCallingUid();
            int callingPid = Binder.getCallingPid();
            Log.e(TAG, "SECURITY: " + methodName + "() blocked! "
                    + "Caller UID=" + callingUid + " PID=" + callingPid
                    + " does NOT have " + PERMISSION_BIND);
            throw new SecurityException(
                    "Caller PID=" + callingPid + " UID=" + callingUid
                            + " does not have permission " + PERMISSION_BIND);
        }
    }

    // ================================================================
    // AIDL Stub Implementation
    // ================================================================
    private final ICarService.Stub mBinder = new ICarService.Stub() {

        // --- Test / Connection ---

        @Override
        public int getServerPid() throws RemoteException {
            // LEARN: Runtime permission check (Layer 2).
            // This is an example of checking on a per-method basis.
            // In real AAOS, different methods require different permissions.
            enforceCallerPermission("getServerPid");

            int pid = android.os.Process.myPid();
            Log.d(TAG, "[AIDL] getServerPid() called. PID=" + pid
                    + " | caller UID=" + Binder.getCallingUid()
                    + " | caller PID=" + Binder.getCallingPid());
            return pid;
        }

        @Override
        public String getServerStatus() throws RemoteException {
            Log.d(TAG, "[AIDL] getServerStatus() called");
            if (mCarManager == null || !mCarManager.isInitialized()) {
                return "Server NOT ready — CarManager not initialized";
            }
            return "Server OK | " + mCarManager.getStateSummary();
        }

        // --- Vehicle State (read) ---

        @Override
        public int getSpeed() throws RemoteException {
            Log.d(TAG, "[AIDL] getSpeed() called on thread: " + Thread.currentThread().getName());
            return mCarManager.getSpeed();
        }

        @Override
        public int getBatteryLevel() throws RemoteException {
            Log.d(TAG, "[AIDL] getBatteryLevel() called");
            return mCarManager.getBatteryLevel();
        }

        @Override
        public boolean isDoorsLocked() throws RemoteException {
            Log.d(TAG, "[AIDL] isDoorsLocked() called");
            return mCarManager.isDoorsLocked();
        }

        @Override
        public boolean isGpsAvailable() throws RemoteException {
            Log.d(TAG, "[AIDL] isGpsAvailable() called");
            return mCarManager.isGpsAvailable();
        }

        // --- Vehicle State (write) ---
        // LEARN: After writing state, we now BROADCAST the change to all
        // registered callbacks. This is the push-notification pattern.

        @Override
        public void setSpeed(int speed) throws RemoteException {
            Log.d(TAG, "[AIDL] setSpeed(" + speed + ") called");
            mCarManager.setSpeed(speed);
            // Notify all registered callbacks
            broadcastSpeedChanged(speed);
        }

        @Override
        public void setDoorsLocked(boolean locked) throws RemoteException {
            Log.d(TAG, "[AIDL] setDoorsLocked(" + locked + ") called");
            mCarManager.setDoorsLocked(locked);
            broadcastDoorsLockChanged(locked);
        }

        // --- Media Commands ---

        @Override
        public void mediaPlay() throws RemoteException {
            Log.d(TAG, "[AIDL] mediaPlay() called");
            mCarManager.mediaPlay();
            broadcastMediaStateChanged(true);
        }

        @Override
        public void mediaPause() throws RemoteException {
            Log.d(TAG, "[AIDL] mediaPause() called");
            mCarManager.mediaPause();
            broadcastMediaStateChanged(false);
        }

        @Override
        public boolean isMediaPlaying() throws RemoteException {
            Log.d(TAG, "[AIDL] isMediaPlaying() called");
            return mCarManager.isMediaPlaying();
        }

        @Override
        public int getVolume() throws RemoteException {
            Log.d(TAG, "[AIDL] getVolume() called");
            return mCarManager.getVolume();
        }

        @Override
        public void setVolume(int volume) throws RemoteException {
            Log.d(TAG, "[AIDL] setVolume(" + volume + ") called");
            mCarManager.setVolume(volume);
            broadcastVolumeChanged(mCarManager.getVolume());
        }

        // --- Callback registration ---

        @Override
        public void registerCallback(ICarServiceCallback callback) throws RemoteException {
            if (callback != null) {
                boolean success = mCallbacks.register(callback);
                Log.d(TAG, "[AIDL] registerCallback() — success=" + success
                        + " | caller PID=" + Binder.getCallingPid());
            }
        }

        @Override
        public void unregisterCallback(ICarServiceCallback callback) throws RemoteException {
            if (callback != null) {
                boolean success = mCallbacks.unregister(callback);
                Log.d(TAG, "[AIDL] unregisterCallback() — success=" + success
                        + " | caller PID=" + Binder.getCallingPid());
            }
        }

        // --- Diagnostic scan ---

        @Override
        public void startDiagnosticScan() throws RemoteException {
            Log.d(TAG, "[AIDL] startDiagnosticScan() called on thread: "
                    + Thread.currentThread().getName());

            if (mScanRunning) {
                Log.w(TAG, "[AIDL] Scan already running, ignoring.");
                return;
            }

            mScanCancelled = false;
            mScanRunning = true;

            // LEARN: We post the scan to our HandlerThread.
            // startDiagnosticScan() returns IMMEDIATELY to the client.
            // The actual work happens asynchronously on mScanThread.
            // Results are delivered via callbacks.
            //
            // This is the ASYNC COMMAND pattern:
            // 1. Client sends command (startDiagnosticScan)
            // 2. Server acknowledges instantly (method returns)
            // 3. Server does work in background
            // 4. Server pushes results via callback
            mScanHandler.post(() -> runDiagnosticScan());
        }

        @Override
        public void cancelDiagnosticScan() throws RemoteException {
            Log.d(TAG, "[AIDL] cancelDiagnosticScan() called");
            // LEARN: We just set a flag. The scan loop checks this flag
            // between steps and stops early.
            // This is a COOPERATIVE CANCELLATION pattern.
            // The background thread is NOT interrupted — it checks
            // the flag voluntarily. This is safer than Thread.interrupt()
            // because it avoids issues with interrupted sleep/wait.
            mScanCancelled = true;
        }
    };

    // ================================================================
    // Broadcast helpers — notify all registered callbacks
    // ================================================================
    //
    // LEARN: The pattern is always the same:
    // 1. beginBroadcast() — locks the list, returns count
    // 2. Loop through getBroadcastItem(i)
    // 3. Call the method on each callback (wrapped in try-catch)
    // 4. finishBroadcast() — MUST be called, even if exception occurs
    //
    // WHY try-catch for each individual callback?
    // If one client has died, calling its callback throws DeadObjectException.
    // We catch it so other healthy clients still get their notification.
    // RemoteCallbackList will clean up the dead one automatically.

    private void broadcastSpeedChanged(int speed) {
        int count = mCallbacks.beginBroadcast();
        Log.d(TAG, "[CALLBACK] Broadcasting speedChanged(" + speed + ") to " + count + " clients");
        try {
            for (int i = 0; i < count; i++) {
                try {
                    mCallbacks.getBroadcastItem(i).onSpeedChanged(speed);
                } catch (RemoteException e) {
                    Log.w(TAG, "[CALLBACK] Client " + i + " dead, skipping. " + e.getMessage());
                }
            }
        } finally {
            // LEARN: finishBroadcast() MUST always be called.
            // If you forget this, the list stays locked and all future
            // beginBroadcast() calls will deadlock. Use try-finally!
            mCallbacks.finishBroadcast();
        }
    }

    private void broadcastDoorsLockChanged(boolean locked) {
        int count = mCallbacks.beginBroadcast();
        Log.d(TAG, "[CALLBACK] Broadcasting doorsLockChanged(" + locked + ") to " + count + " clients");
        try {
            for (int i = 0; i < count; i++) {
                try {
                    mCallbacks.getBroadcastItem(i).onDoorsLockChanged(locked);
                } catch (RemoteException e) {
                    Log.w(TAG, "[CALLBACK] Client " + i + " dead, skipping.");
                }
            }
        } finally {
            mCallbacks.finishBroadcast();
        }
    }

    private void broadcastMediaStateChanged(boolean playing) {
        int count = mCallbacks.beginBroadcast();
        Log.d(TAG, "[CALLBACK] Broadcasting mediaStateChanged(" + playing + ") to " + count + " clients");
        try {
            for (int i = 0; i < count; i++) {
                try {
                    mCallbacks.getBroadcastItem(i).onMediaStateChanged(playing);
                } catch (RemoteException e) {
                    Log.w(TAG, "[CALLBACK] Client " + i + " dead, skipping.");
                }
            }
        } finally {
            mCallbacks.finishBroadcast();
        }
    }

    private void broadcastVolumeChanged(int volume) {
        int count = mCallbacks.beginBroadcast();
        Log.d(TAG, "[CALLBACK] Broadcasting volumeChanged(" + volume + ") to " + count + " clients");
        try {
            for (int i = 0; i < count; i++) {
                try {
                    mCallbacks.getBroadcastItem(i).onVolumeChanged(volume);
                } catch (RemoteException e) {
                    Log.w(TAG, "[CALLBACK] Client " + i + " dead, skipping.");
                }
            }
        } finally {
            mCallbacks.finishBroadcast();
        }
    }

    private void broadcastDiagnosticProgress(int step, int total, String message) {
        int count = mCallbacks.beginBroadcast();
        try {
            for (int i = 0; i < count; i++) {
                try {
                    mCallbacks.getBroadcastItem(i).onDiagnosticProgress(step, total, message);
                } catch (RemoteException e) {
                    Log.w(TAG, "[CALLBACK] Client " + i + " dead during diagnostic progress.");
                }
            }
        } finally {
            mCallbacks.finishBroadcast();
        }
    }

    private void broadcastDiagnosticComplete(String result) {
        int count = mCallbacks.beginBroadcast();
        try {
            for (int i = 0; i < count; i++) {
                try {
                    mCallbacks.getBroadcastItem(i).onDiagnosticComplete(result);
                } catch (RemoteException e) {
                    Log.w(TAG, "[CALLBACK] Client " + i + " dead during diagnostic complete.");
                }
            }
        } finally {
            mCallbacks.finishBroadcast();
        }
    }

    // ================================================================
    // Diagnostic Scan Logic (runs on HandlerThread)
    // ================================================================
    //
    // LEARN: This method runs entirely on "DiagnosticScanThread".
    // It NEVER touches the main thread. UI updates go via callbacks.
    //
    // The flow is:
    // 1. Client calls startDiagnosticScan() (AIDL, Binder thread)
    // 2. We post runDiagnosticScan() to HandlerThread
    // 3. HandlerThread runs this method
    // 4. For each step: sleep (simulate work) → broadcast progress
    // 5. After all steps: broadcast complete
    // 6. Check mScanCancelled between steps for early exit
    //
    // LEARN: Thread.sleep() here is intentional to simulate slow I/O.
    // In real AAOS, the delay would come from serial communication
    // with ECUs over the CAN bus.
    private void runDiagnosticScan() {
        Log.d(TAG, "[SCAN] Starting diagnostic scan on thread: "
                + Thread.currentThread().getName());

        // Define the subsystems to check
        String[] subsystems = {
                "Engine Control Unit (ECU)",
                "Transmission System",
                "Battery Management System",
                "Brake System (ABS/ESP)",
                "HVAC System",
                "Infotainment Module"
        };

        int total = subsystems.length;
        StringBuilder results = new StringBuilder();

        for (int i = 0; i < total; i++) {
            // LEARN: Check cancellation flag BEFORE each step.
            // This is cooperative cancellation — we check voluntarily.
            if (mScanCancelled) {
                Log.d(TAG, "[SCAN] Cancelled at step " + (i + 1));
                broadcastDiagnosticComplete("CANCELLED at step " + (i + 1) + "/" + total);
                mScanRunning = false;
                return;
            }

            String subsystem = subsystems[i];
            Log.d(TAG, "[SCAN] Step " + (i + 1) + "/" + total + ": " + subsystem);

            // Broadcast progress to client
            broadcastDiagnosticProgress(i + 1, total, "Checking: " + subsystem);

            // Simulate work (1.5 seconds per subsystem)
            try {
                Thread.sleep(1500);
            } catch (InterruptedException e) {
                Log.w(TAG, "[SCAN] Interrupted during sleep");
                Thread.currentThread().interrupt();
                mScanRunning = false;
                return;
            }

            // Simulate result
            String status = (i == 2) ? "WARNING: Low charge" : "OK";
            results.append(subsystem).append(": ").append(status).append("\n");
        }

        // Scan complete
        Log.d(TAG, "[SCAN] Complete. Results:\n" + results);
        broadcastDiagnosticComplete("COMPLETE\n" + results);
        mScanRunning = false;
    }

    // ================================================================
    // Service Lifecycle
    // ================================================================

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "────────────────────────────────────────");
        Log.d(TAG, "RemoteCarService.onCreate()");
        Log.d(TAG, "Service created in process: " + android.os.Process.myPid());
        Log.d(TAG, "Thread: " + Thread.currentThread().getName());
        Log.d(TAG, "────────────────────────────────────────");

        mCarManager = ((CarControlApplication) getApplication()).getCarManager();
        Log.d(TAG, "CarManager obtained from Application: " + mCarManager.getStateSummary());

        // LEARN: Create the HandlerThread for diagnostic scans.
        // It lives for the lifetime of the Service.
        // We start it here so it's ready when a scan is requested.
        mScanThread = new HandlerThread("DiagnosticScanThread");
        mScanThread.start();
        mScanHandler = new Handler(mScanThread.getLooper());
        Log.d(TAG, "DiagnosticScanThread started.");
    }

    @Override
    public IBinder onBind(Intent intent) {
        Log.d(TAG, "────────────────────────────────────────");
        Log.d(TAG, "RemoteCarService.onBind()");
        Log.d(TAG, "Client is binding. Intent action: " + intent.getAction());
        Log.d(TAG, "Caller UID: " + Binder.getCallingUid());
        Log.d(TAG, "Caller PID: " + Binder.getCallingPid());
        Log.d(TAG, "────────────────────────────────────────");
        return mBinder;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        Log.d(TAG, "────────────────────────────────────────");
        Log.d(TAG, "RemoteCarService.onUnbind()");
        Log.d(TAG, "All clients have unbound.");
        Log.d(TAG, "────────────────────────────────────────");
        return true;
    }

    @Override
    public void onRebind(Intent intent) {
        Log.d(TAG, "────────────────────────────────────────");
        Log.d(TAG, "RemoteCarService.onRebind()");
        Log.d(TAG, "A client is re-binding after previous unbind.");
        Log.d(TAG, "────────────────────────────────────────");
        super.onRebind(intent);
    }

    @Override
    public void onDestroy() {
        Log.d(TAG, "────────────────────────────────────────");
        Log.d(TAG, "RemoteCarService.onDestroy()");
        Log.d(TAG, "Service is being destroyed.");
        Log.d(TAG, "────────────────────────────────────────");

        // Cancel any running scan
        mScanCancelled = true;

        // LEARN: quitSafely() processes already-queued messages then stops.
        // quit() stops immediately, which could leave work half-done.
        if (mScanThread != null) {
            mScanThread.quitSafely();
        }

        mCallbacks.kill();

        super.onDestroy();
    }
}
