// ICarServiceCallback.aidl
//
// LEARN: This is a CALLBACK interface — it goes in the REVERSE direction.
//
// Normal AIDL flow:
//   Client → (calls method) → Server
//
// Callback AIDL flow:
//   Server → (calls method) → Client
//
// HOW IT WORKS:
//   1. Client implements this interface (creates a Stub)
//   2. Client passes it to the server via registerCallback()
//   3. Server stores the callback reference
//   4. When state changes, server calls methods on the callback
//   5. The call crosses the process boundary BACK to the client
//
// WHY: Polling (repeatedly calling getSpeed(), getStatus()) is wasteful.
//   With callbacks, the server only notifies when something actually changes.
//   This is the OBSERVER PATTERN applied across processes.
//
// LEARN: In real AAOS, this is how CarPropertyManager works:
//   carPropertyManager.registerCallback(new CarPropertyEventCallback() {
//       void onChangeEvent(CarPropertyValue value) { ... }
//       void onErrorEvent(int propertyId, int zone) { ... }
//   }, VehiclePropertyIds.PERF_VEHICLE_SPEED, ...);
//
// NOTE: Callback methods also run on a BINDER THREAD in the client process,
//   NOT the main thread. If you need to update UI, you must post to the main thread.

package com.anhvt86.carlab.server;

interface ICarServiceCallback {

    // Called when vehicle speed changes
    void onSpeedChanged(int speed);

    // Called when battery level changes
    void onBatteryChanged(int level);

    // Called when door lock state changes
    void onDoorsLockChanged(boolean locked);

    // Called when media playback state changes
    void onMediaStateChanged(boolean playing);

    // Called when volume changes
    void onVolumeChanged(int volume);

    // Called when the server is shutting down gracefully
    // This gives the client a chance to clean up before the connection drops
    void onServerShuttingDown();

    // --- Diagnostics (Step 12c) ---

    // Called during a diagnostic scan to report progress.
    // LEARN: This fires repeatedly as each subsystem is checked.
    // The server calls this from its background HandlerThread.
    // Each call crosses the process boundary to the client.
    //
    // Parameters:
    //   step     — current step number (1-based)
    //   total    — total number of steps
    //   message  — human-readable description of what's being checked
    void onDiagnosticProgress(int step, int total, String message);

    // Called when the diagnostic scan finishes (either complete or cancelled).
    // LEARN: The result string contains a summary.
    // If cancelled, the result will indicate that.
    void onDiagnosticComplete(String result);
}
