package com.anhvt86.carlab.server;

import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

/**
 * MainActivity — Server app's main screen with test controls.
 *
 * LEARN: This Activity is part of the SERVER app. It shares the same
 * CarManager as RemoteCarService. Changes made here are visible to
 * AIDL clients, and changes from clients are visible here after refresh.
 */
public class MainActivity extends AppCompatActivity {

    private static final String TAG = "CarControlCenter";

    private TextView tvProcessInfo;
    private TextView tvVehicleState;
    private TextView tvServerLog;
    private CarManager mCarManager;

    // LEARN: Handler tied to the MAIN thread's Looper.
    // The main Looper is created by Android before your app starts.
    // All UI operations MUST run on this handler/looper.
    private Handler mMainHandler;

    // LEARN: HandlerThread is a Thread with its own Looper.
    // You can post work to it without blocking the main thread.
    // This is a simpler alternative to ExecutorService for Android.
    private HandlerThread mBackgroundThread;
    private Handler mBackgroundHandler;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Get shared CarManager
        mCarManager = ((CarControlApplication) getApplication()).getCarManager();

        // LEARN: Looper.getMainLooper() gives you the main thread's Looper.
        // A Handler created with this Looper posts work to the main thread.
        mMainHandler = new Handler(Looper.getMainLooper());

        // LEARN: HandlerThread creates a new thread with its own message queue.
        // You MUST call start() before getting its Looper.
        // This thread stays alive until you call quit().
        mBackgroundThread = new HandlerThread("ServerBackgroundThread");
        mBackgroundThread.start();
        mBackgroundHandler = new Handler(mBackgroundThread.getLooper());

        // Find views
        tvProcessInfo = findViewById(R.id.tvProcessInfo);
        tvVehicleState = findViewById(R.id.tvVehicleState);
        tvServerLog = findViewById(R.id.tvServerLog);

        // Show process info
        tvProcessInfo.setText(
                "Process ID: " + android.os.Process.myPid() + "\n" +
                        "CarManager initialized: " + mCarManager.isInitialized() + "\n" +
                        "Main thread: " + Thread.currentThread().getName());

        // ============ Refresh ============
        findViewById(R.id.btnRefresh).setOnClickListener(v -> refreshState());

        // ============ State Simulation ============
        findViewById(R.id.btnSetSpeed60).setOnClickListener(v -> {
            mCarManager.setSpeed(60);
            appendLog("Speed set to 60 km/h (locally)");
            refreshState();
        });

        findViewById(R.id.btnSetSpeed120).setOnClickListener(v -> {
            mCarManager.setSpeed(120);
            appendLog("Speed set to 120 km/h (locally)");
            refreshState();
        });

        findViewById(R.id.btnBattery50).setOnClickListener(v -> {
            mCarManager.setBatteryLevel(50);
            appendLog("Battery set to 50% (locally)");
            refreshState();
        });

        findViewById(R.id.btnBattery10).setOnClickListener(v -> {
            mCarManager.setBatteryLevel(10);
            appendLog("Battery set to 10% (locally)");
            refreshState();
        });

        // ============ TEST: ANR (Study Note B) ============

        // LEARN: ANR = Application Not Responding.
        // Android shows an ANR dialog if the main thread is blocked for:
        // - 5 seconds for Activity (input event timeout)
        // - 10 seconds for BroadcastReceiver
        //
        // WHY this test exists: To experience what an ANR feels like,
        // and to understand why heavy work must NOT run on the main thread.
        //
        // After triggering ANR:
        // 1. Watch the UI freeze — no scrolling, no button response
        // 2. Android may show "App Not Responding" dialog
        // 3. Check logcat: look for "ANR" messages
        // 4. Run: adb bugreport > bugreport.zip — to analyze ANR traces
        // 5. Look in the traces for the main thread stack trace
        findViewById(R.id.btnTriggerAnr).setOnClickListener(v -> {
            appendLog("⚠️ BLOCKING main thread for 10 seconds...");
            appendLog("   UI will freeze. Watch for ANR dialog!");
            appendLog("   Thread: " + Thread.currentThread().getName());

            // LEARN: This is WRONG! Never do this in production.
            // Thread.sleep() on the main thread blocks everything:
            // - Touch events queue up but are not processed
            // - UI cannot update
            // - Android's watchdog timer starts counting
            // - After ~5 seconds → ANR
            try {
                Thread.sleep(10_000); // 10 seconds — will cause ANR
            } catch (InterruptedException e) {
                Log.e(TAG, "Sleep interrupted", e);
            }
            appendLog("✅ Main thread unblocked!");
        });

        // LEARN: This is the CORRECT way — move work to a background thread.
        // The UI stays responsive while work happens in the background.
        // When the work is done, post the result back to the main thread.
        findViewById(R.id.btnBackgroundWork).setOnClickListener(v -> {
            appendLog("🔄 Starting background work...");
            appendLog("   Main thread: " + Thread.currentThread().getName());

            mBackgroundHandler.post(() -> {
                // LEARN: This code runs on "ServerBackgroundThread"
                // The main thread is NOT blocked — UI stays responsive.
                Log.d(TAG, "Background work started on: " + Thread.currentThread().getName());

                try {
                    // Simulate heavy work
                    for (int i = 1; i <= 5; i++) {
                        Thread.sleep(1000);
                        int progress = i;
                        // LEARN: To update UI from a background thread,
                        // you MUST post back to the main thread's Handler.
                        // Touching Views from a background thread causes a crash.
                        mMainHandler.post(() -> {
                            appendLog("   Progress: " + progress + "/5 (thread: "
                                    + Thread.currentThread().getName() + ")");
                        });
                    }
                } catch (InterruptedException e) {
                    Log.e(TAG, "Background work interrupted", e);
                }

                mMainHandler.post(() -> {
                    appendLog("✅ Background work complete!");
                    appendLog("   No ANR because main thread was free.");
                });
            });
        });

        // ============ TEST: Crash / Process Death (Study Note C/G) ============

        // LEARN: These tests let you observe what happens when the server dies.
        // After crashing:
        // 1. Switch to the client app
        // 2. The client's onServiceDisconnected() should be called
        // 3. The client should show "Server process died!"
        // 4. If BIND_AUTO_CREATE was used, the system will try to restart
        // the server and reconnect automatically
        //
        // WHY this matters: In real automotive apps, the server process
        // might be killed by the system (low memory, OOM killer).
        // The client MUST handle this gracefully.

        findViewById(R.id.btnCrashServer).setOnClickListener(v -> {
            appendLog("💥 Killing server process with System.exit(1)...");
            appendLog("   PID: " + android.os.Process.myPid());
            Log.e(TAG, "SERVER CRASH: System.exit(1) called by test button");

            // LEARN: System.exit() immediately kills the process.
            // No onDestroy() is called — everything just dies.
            // The client should see onServiceDisconnected().
            //
            // NOTE: After this, if BIND_AUTO_CREATE is active,
            // Android may restart this process and call
            // onServiceConnected() again in the client.
            System.exit(1);
        });

        findViewById(R.id.btnThrowException).setOnClickListener(v -> {
            appendLog("💥 Throwing unhandled exception...");
            Log.e(TAG, "SERVER CRASH: Unhandled exception thrown by test button");

            // LEARN: An unhandled exception on the main thread crashes the app.
            // Android shows the "app has stopped" dialog.
            // This is different from System.exit():
            // - System.exit() → silent death
            // - Exception → crash dialog + stack trace in logcat
            //
            // Check logcat for the full stack trace.
            // In a bugreport, look for FATAL EXCEPTION.
            throw new RuntimeException("TEST CRASH: Intentional exception from Car Control Center");
        });

        // ============ TEST: Handler / Looper (Study Note H) ============

        // LEARN: Handler and Looper are Android's message-passing system.
        //
        // Looper: A loop that runs on a thread, processing messages one by one.
        // - Main thread has a Looper by default (Looper.getMainLooper())
        // - Background threads do NOT have a Looper unless you create one
        // - HandlerThread creates a thread WITH a Looper
        //
        // Handler: An object tied to a specific Looper.
        // - post(Runnable) — adds a task to the Looper's queue
        // - postDelayed(Runnable, delayMs) — adds a task with a delay
        // - sendMessage(Message) — sends a Message to the Looper
        //
        // WHY this matters: Handler/Looper is how Android schedules work.
        // - All UI events go through the main Looper
        // - All View.post() calls go through the main Looper
        // - AIDL callbacks should be posted to the main Looper
        // - Scheduled tasks use postDelayed()

        findViewById(R.id.btnHandlerDelayed).setOnClickListener(v -> {
            appendLog("📨 Posting delayed message (3 seconds)...");
            appendLog("   Current thread: " + Thread.currentThread().getName());

            // LEARN: postDelayed() adds a task to run after a delay.
            // The task runs on the Looper's thread (main thread in this case).
            // This is the simplest way to schedule something in Android.
            mMainHandler.postDelayed(() -> {
                appendLog("📨 Delayed message arrived! (3s later)");
                appendLog("   Executed on: " + Thread.currentThread().getName());
                appendLog("   This ran on the main thread because we used mMainHandler.");
            }, 3000);
        });

        findViewById(R.id.btnHandlerThread).setOnClickListener(v -> {
            appendLog("🔄 Posting work to HandlerThread...");

            mBackgroundHandler.post(() -> {
                // LEARN: This runs on "ServerBackgroundThread" — NOT the main thread.
                String threadName = Thread.currentThread().getName();
                Log.d(TAG, "HandlerThread work running on: " + threadName);

                // Simulate some work
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }

                // LEARN: To show result on UI, we must post back to main handler.
                // If we tried to call appendLog directly here, it would crash
                // because Views can only be touched from the main thread.
                mMainHandler.post(() -> {
                    appendLog("🔄 HandlerThread work done!");
                    appendLog("   Work ran on: " + threadName);
                    appendLog("   Result posted back to: " + Thread.currentThread().getName());
                });
            });
        });

        // Show initial state
        refreshState();
        appendLog("Server app started.");
        appendLog("PID: " + android.os.Process.myPid());
        appendLog("Waiting for client to bind...");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // LEARN: Always quit HandlerThread when done to prevent thread leaks.
        // quitSafely() processes remaining messages then stops.
        // quit() stops immediately, discarding pending messages.
        if (mBackgroundThread != null) {
            mBackgroundThread.quitSafely();
        }
    }

    private void refreshState() {
        String state = "Speed:    " + mCarManager.getSpeed() + " km/h\n" +
                "Battery:  " + mCarManager.getBatteryLevel() + "%\n" +
                "Doors:    " + (mCarManager.isDoorsLocked() ? "🔒 Locked" : "🔓 Unlocked") + "\n" +
                "GPS:      " + (mCarManager.isGpsAvailable() ? "✅ Available" : "❌ Unavailable") + "\n" +
                "Media:    " + (mCarManager.isMediaPlaying() ? "▶ Playing" : "⏸ Paused") + "\n" +
                "Volume:   " + mCarManager.getVolume();
        tvVehicleState.setText(state);
    }

    private void appendLog(String text) {
        Log.d(TAG, text);
        tvServerLog.append(text + "\n");
    }
}