// ICarService.aidl
//
// LEARN: This is an AIDL (Android Interface Definition Language) file.
// It defines the CONTRACT between the server app and the client app.
//
// WHAT HAPPENS WITH THIS FILE:
//   1. You write this .aidl file with method signatures
//   2. Gradle's AIDL compiler generates a Java interface from it
//   3. The generated interface contains:
//      - ICarService (the interface itself)
//      - ICarService.Stub (abstract class for the SERVER to implement)
//      - ICarService.Stub.Proxy (class the CLIENT uses automatically)
//
// WHY AIDL EXISTS:
//   Normal Java method calls only work within the same process.
//   When Client App (process A) wants to call Server App (process B),
//   the data must be serialized, sent across process boundaries via
//   the Linux kernel's Binder driver, then deserialized on the other side.
//   AIDL automates all of this marshalling/unmarshalling.
//
// NOTE: Both apps MUST have the EXACT SAME .aidl file (same package, same content).
//   - Server uses the generated Stub to IMPLEMENT the methods
//   - Client uses the generated Stub.Proxy to CALL the methods
//
// LEARN: Only certain types can cross process boundaries in AIDL:
//   - Primitives: int, long, boolean, float, double, char, byte
//   - String, CharSequence
//   - List<T>, Map (where T is also AIDL-compatible)
//   - Parcelable objects (custom objects that implement Parcelable)
//   - Other AIDL interfaces (for callbacks!)
//   You CANNOT pass plain Java objects — they must be Parcelable.

package com.anhvt86.carlab.server;

// LEARN: We start with the simplest possible interface.
// Just enough to prove that cross-process communication works.
// More methods will be added gradually in later steps.

// LEARN: Import the callback interface.
// AIDL interfaces can reference other AIDL interfaces.
// This is how the server gets a "handle" to call back into the client.
import com.anhvt86.carlab.server.ICarServiceCallback;

interface ICarService {

    // --- Test / Connection ---

    // Simple ping to verify the connection is alive.
    // Returns the server's process ID so the client can confirm
    // it's truly talking to a DIFFERENT process.
    int getServerPid();

    // Returns a human-readable status string from the server.
    String getServerStatus();

    // --- Vehicle State (read) ---

    // Query current vehicle speed (km/h)
    int getSpeed();

    // Query battery level (0-100)
    int getBatteryLevel();

    // Query door lock state
    boolean isDoorsLocked();

    // Query GPS availability
    boolean isGpsAvailable();

    // --- Vehicle State (write) ---

    // Set speed (for simulation)
    void setSpeed(int speed);

    // Lock or unlock doors
    void setDoorsLocked(boolean locked);

    // --- Media Commands ---

    void mediaPlay();
    void mediaPause();
    boolean isMediaPlaying();
    int getVolume();
    void setVolume(int volume);

    // --- Callbacks (Step 12a) ---

    // LEARN: The client passes its ICarServiceCallback to the server.
    // The server stores it and calls methods on it when state changes.
    // This is the cross-process observer pattern.
    //
    // WHY: Without callbacks, the client has to poll (keep calling getSpeed()
    // in a loop). With callbacks, the server pushes updates only when needed.
    //
    // NOTE: The 'in' keyword is not needed here because AIDL interfaces
    // are always passed by reference (as IBinder objects).
    void registerCallback(ICarServiceCallback callback);
    void unregisterCallback(ICarServiceCallback callback);

    // --- Diagnostics (Step 12c) ---

    // LEARN: Diagnostic scan is a LONG-RUNNING operation.
    // It simulates checking multiple vehicle subsystems one by one.
    //
    // WHY this is important:
    //   - Long-running work MUST NOT run on the main thread (ANR!)
    //   - The server runs the scan on a background HandlerThread
    //   - Progress is reported back to the client via callbacks
    //   - The client can cancel the scan at any time
    //
    // In real AAOS:
    //   - OBD-II diagnostic scans check ECUs one by one
    //   - Each check takes time (serial communication with hardware)
    //   - Progress must be reported to the dashboard UI
    //   - Driver might cancel if they don't want to wait
    //
    // LEARN: This method returns IMMEDIATELY. It just starts the scan.
    // Results come asynchronously via ICarServiceCallback.onDiagnosticProgress()
    // and onDiagnosticComplete().
    void startDiagnosticScan();

    // Cancel a running diagnostic scan.
    // LEARN: Cancellation is a common pattern for long-running tasks.
    // The server sets a flag, and the background thread checks it
    // between steps and stops early if cancelled.
    void cancelDiagnosticScan();
}
