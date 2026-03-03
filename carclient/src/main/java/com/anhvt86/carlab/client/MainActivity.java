package com.anhvt86.carlab.client;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.anhvt86.carlab.server.ICarService;
import com.anhvt86.carlab.server.ICarServiceCallback;

/**
 * MainActivity — Client app with AIDL callbacks and Binder death detection.
 *
 * NEW in Step 12:
 * - ICarServiceCallback.Stub — receives push notifications from server
 * - IBinder.DeathRecipient — detects server death at the Binder level
 * - registerCallback() / unregisterCallback() — subscribes to server events
 *
 * LEARN: There are TWO ways to detect server death:
 *
 * 1. onServiceDisconnected() — called by Android's ServiceConnection.
 * - Runs on the main thread
 * - May be delayed (system has to detect the death first)
 * - Only works if you're bound to the service
 *
 * 2. IBinder.DeathRecipient.binderDied() — called by the Binder framework.
 * - Runs on a BINDER THREAD (not main thread!)
 * - More immediate than onServiceDisconnected()
 * - Works independently of the ServiceConnection
 * - This is the mechanism used internally by RemoteCallbackList
 *
 * In real AAOS apps, both mechanisms are used for defense-in-depth.
 */
public class MainActivity extends AppCompatActivity {

    private static final String TAG = "CarClient";

    private ICarService mCarService = null;
    private boolean mIsBound = false;
    private ICarService mLastKnownService = null;

    // UI elements
    private TextView tvConnectionStatus;
    private TextView tvOutput;
    private Button btnBind, btnUnbind;
    private Button btnGetStatus, btnGetVehicleState;
    private Button btnLockDoors, btnUnlockDoors, btnSetSpeed0, btnSetSpeed80;
    private Button btnMediaPlay, btnMediaPause, btnVolDown, btnVolUp;
    private Button btnCallMultipleRapid;
    private Button btnStartScan, btnCancelScan;

    private Handler mMainHandler = new Handler(Looper.getMainLooper());

    // ================================================================
    // Step 12b: Binder Death Recipient
    // ================================================================
    //
    // LEARN: IBinder.DeathRecipient lets you register a callback that fires
    // when the remote process hosting the IBinder dies.
    //
    // HOW IT WORKS:
    // 1. You call iBinder.linkToDeath(deathRecipient, 0)
    // 2. The Binder kernel driver monitors the remote process
    // 3. If the remote process dies, the driver notifies your callback
    // 4. binderDied() is called on a BINDER THREAD
    //
    // WHY THIS IS BETTER THAN onServiceDisconnected():
    // - binderDied() is more immediate
    // - It works at the Binder level, not the Service level
    // - You can use it with any IBinder, not just ServiceConnection
    //
    // NOTE: binderDied() runs on a Binder thread!
    // You CANNOT update UI directly from binderDied().
    // You must post to the main thread handler.
    //
    // In real AAOS:
    // Car.java uses linkToDeath() to detect when CarService crashes.
    // When it happens, Car disconnects and schedules a reconnect.
    private final IBinder.DeathRecipient mDeathRecipient = new IBinder.DeathRecipient() {
        @Override
        public void binderDied() {
            Log.e(TAG, "══════════════════════════════════════");
            Log.e(TAG, "BINDER DIED! Server process is dead!");
            Log.e(TAG, "Thread: " + Thread.currentThread().getName());
            Log.e(TAG, "══════════════════════════════════════");

            // LEARN: binderDied() runs on a BINDER THREAD.
            // We must post UI updates to the main thread.
            mMainHandler.post(() -> {
                appendOutput("");
                appendOutput("💀 ═══════════════════════════════");
                appendOutput("   BINDER DIED! (DeathRecipient)");
                appendOutput("   Thread: Binder → posted to Main");
                appendOutput("   This fires BEFORE onServiceDisconnected");
                appendOutput("═══════════════════════════════════");
            });
        }
    };

    // ================================================================
    // Step 12a: AIDL Callback Implementation
    // ================================================================
    //
    // LEARN: This is OUR implementation of the callback interface.
    // We extend ICarServiceCallback.Stub — just like the server extends
    // ICarService.Stub.
    //
    // The server will call these methods when state changes.
    // The call crosses the process boundary FROM server TO client.
    //
    // CRITICAL: These methods run on a BINDER THREAD in the client,
    // NOT the main thread! You must post to main handler to update UI.
    //
    // WHY Binder thread?
    // The server calls our callback from its Binder thread pool.
    // The Binder driver delivers the call to a thread in our pool.
    // Android's UI toolkit is not thread-safe, so we must post to main.
    private final ICarServiceCallback.Stub mCallback = new ICarServiceCallback.Stub() {

        @Override
        public void onSpeedChanged(int speed) throws RemoteException {
            Log.d(TAG, "[CALLBACK] onSpeedChanged(" + speed + ") on " + Thread.currentThread().getName());
            mMainHandler.post(() -> {
                appendOutput("[PUSH] Speed → " + speed + " km/h");
            });
        }

        @Override
        public void onBatteryChanged(int level) throws RemoteException {
            Log.d(TAG, "[CALLBACK] onBatteryChanged(" + level + ") on " + Thread.currentThread().getName());
            mMainHandler.post(() -> {
                appendOutput("[PUSH] Battery → " + level + "%");
            });
        }

        @Override
        public void onDoorsLockChanged(boolean locked) throws RemoteException {
            Log.d(TAG, "[CALLBACK] onDoorsLockChanged(" + locked + ") on " + Thread.currentThread().getName());
            mMainHandler.post(() -> {
                appendOutput("[PUSH] Doors → " + (locked ? "Locked" : "Unlocked"));
            });
        }

        @Override
        public void onMediaStateChanged(boolean playing) throws RemoteException {
            Log.d(TAG, "[CALLBACK] onMediaStateChanged(" + playing + ") on " + Thread.currentThread().getName());
            mMainHandler.post(() -> {
                appendOutput("[PUSH] Media → " + (playing ? "Playing" : "Paused"));
            });
        }

        @Override
        public void onVolumeChanged(int volume) throws RemoteException {
            Log.d(TAG, "[CALLBACK] onVolumeChanged(" + volume + ") on " + Thread.currentThread().getName());
            mMainHandler.post(() -> {
                appendOutput("[PUSH] Volume → " + volume);
            });
        }

        @Override
        public void onServerShuttingDown() throws RemoteException {
            Log.d(TAG, "[CALLBACK] onServerShuttingDown() on " + Thread.currentThread().getName());
            mMainHandler.post(() -> {
                appendOutput("[PUSH] Server is shutting down!");
            });
        }

        @Override
        public void onDiagnosticProgress(int step, int total, String message) throws RemoteException {
            Log.d(TAG, "[CALLBACK] onDiagnosticProgress(" + step + "/" + total + ") on "
                    + Thread.currentThread().getName());
            mMainHandler.post(() -> {
                appendOutput("[SCAN " + step + "/" + total + "] " + message);
            });
        }

        @Override
        public void onDiagnosticComplete(String result) throws RemoteException {
            Log.d(TAG, "[CALLBACK] onDiagnosticComplete on " + Thread.currentThread().getName());
            mMainHandler.post(() -> {
                appendOutput("[SCAN DONE] " + result);
            });
        }
    };

    // ================================================================
    // ServiceConnection
    // ================================================================
    private final ServiceConnection mConnection = new ServiceConnection() {

        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            Log.d(TAG, "onServiceConnected: " + name.flattenToString());

            mCarService = ICarService.Stub.asInterface(service);
            mLastKnownService = mCarService;

            // --- Step 12b: Link to death ---
            // LEARN: We link to the raw IBinder (not the proxy).
            // This tells the Binder driver to notify us if the remote dies.
            try {
                service.linkToDeath(mDeathRecipient, 0);
                Log.d(TAG, "linkToDeath() registered successfully");
            } catch (RemoteException e) {
                Log.e(TAG, "linkToDeath() failed — service already dead?", e);
            }

            tvConnectionStatus.setText("Connected");
            tvConnectionStatus.setTextColor(0xFF4CAF50);
            setCommandButtonsEnabled(true);
            btnBind.setEnabled(false);
            btnUnbind.setEnabled(true);

            try {
                int serverPid = mCarService.getServerPid();
                int clientPid = android.os.Process.myPid();
                appendOutput("Connected! Server PID=" + serverPid + " Client PID=" + clientPid);
                if (serverPid != clientPid) {
                    appendOutput("Cross-process IPC confirmed!");
                }

                // --- Step 12a: Register callback ---
                mCarService.registerCallback(mCallback);
                appendOutput("Callback registered — now receiving push updates");

            } catch (RemoteException e) {
                appendOutput("Failed: " + e.getMessage());
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            Log.d(TAG, "onServiceDisconnected: " + name.flattenToString());

            mCarService = null;
            tvConnectionStatus.setText("Server died!");
            tvConnectionStatus.setTextColor(0xFFF44336);
            setCommandButtonsEnabled(false);

            appendOutput("");
            appendOutput("onServiceDisconnected() — server process died");
            appendOutput("Note: binderDied() should have fired first");
        }
    };

    // ================================================================
    // Activity Lifecycle
    // ================================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        Log.d(TAG, "Client app started. PID: " + android.os.Process.myPid());

        // Find views
        tvConnectionStatus = findViewById(R.id.tvConnectionStatus);
        tvOutput = findViewById(R.id.tvOutput);
        btnBind = findViewById(R.id.btnBind);
        btnUnbind = findViewById(R.id.btnUnbind);
        btnGetStatus = findViewById(R.id.btnGetStatus);
        btnGetVehicleState = findViewById(R.id.btnGetVehicleState);
        btnLockDoors = findViewById(R.id.btnLockDoors);
        btnUnlockDoors = findViewById(R.id.btnUnlockDoors);
        btnSetSpeed0 = findViewById(R.id.btnSetSpeed0);
        btnSetSpeed80 = findViewById(R.id.btnSetSpeed80);
        btnMediaPlay = findViewById(R.id.btnMediaPlay);
        btnMediaPause = findViewById(R.id.btnMediaPause);
        btnVolDown = findViewById(R.id.btnVolDown);
        btnVolUp = findViewById(R.id.btnVolUp);
        btnCallMultipleRapid = findViewById(R.id.btnCallMultipleRapid);
        btnStartScan = findViewById(R.id.btnStartScan);
        btnCancelScan = findViewById(R.id.btnCancelScan);

        appendOutput("Client ready. PID: " + android.os.Process.myPid());

        // ============ BIND ============
        btnBind.setOnClickListener(v -> doBind());

        // ============ UNBIND ============
        btnUnbind.setOnClickListener(v -> doUnbind());

        // ============ Query ============
        btnGetStatus.setOnClickListener(v -> {
            try {
                String status = mCarService.getServerStatus();
                appendOutput("Server: " + status);
            } catch (RemoteException e) {
                appendOutput("RemoteException: " + e.getMessage());
            }
        });

        btnGetVehicleState.setOnClickListener(v -> {
            try {
                appendOutput("--- Vehicle State ---");
                appendOutput("  Speed: " + mCarService.getSpeed() + " km/h");
                appendOutput("  Battery: " + mCarService.getBatteryLevel() + "%");
                appendOutput("  Doors: " + (mCarService.isDoorsLocked() ? "Locked" : "Unlocked"));
                appendOutput("  GPS: " + (mCarService.isGpsAvailable() ? "OK" : "No"));
                appendOutput("  Media: " + (mCarService.isMediaPlaying() ? "Play" : "Pause"));
                appendOutput("  Volume: " + mCarService.getVolume());
            } catch (RemoteException e) {
                appendOutput("RemoteException: " + e.getMessage());
            }
        });

        // ============ Vehicle commands ============
        // LEARN: After each command, the server will now PUSH a callback
        // to our mCallback. Watch the output for [PUSH] messages!
        btnLockDoors.setOnClickListener(v -> {
            try {
                mCarService.setDoorsLocked(true);
                appendOutput(">> Lock sent");
            } catch (RemoteException e) {
                appendOutput("Error: " + e.getMessage());
            }
        });
        btnUnlockDoors.setOnClickListener(v -> {
            try {
                mCarService.setDoorsLocked(false);
                appendOutput(">> Unlock sent");
            } catch (RemoteException e) {
                appendOutput("Error: " + e.getMessage());
            }
        });
        btnSetSpeed0.setOnClickListener(v -> {
            try {
                mCarService.setSpeed(0);
                appendOutput(">> Speed 0 sent");
            } catch (RemoteException e) {
                appendOutput("Error: " + e.getMessage());
            }
        });
        btnSetSpeed80.setOnClickListener(v -> {
            try {
                mCarService.setSpeed(80);
                appendOutput(">> Speed 80 sent");
            } catch (RemoteException e) {
                appendOutput("Error: " + e.getMessage());
            }
        });

        // ============ Media commands ============
        btnMediaPlay.setOnClickListener(v -> {
            try {
                mCarService.mediaPlay();
                appendOutput(">> Play sent");
            } catch (RemoteException e) {
                appendOutput("Error: " + e.getMessage());
            }
        });
        btnMediaPause.setOnClickListener(v -> {
            try {
                mCarService.mediaPause();
                appendOutput(">> Pause sent");
            } catch (RemoteException e) {
                appendOutput("Error: " + e.getMessage());
            }
        });
        btnVolDown.setOnClickListener(v -> {
            try {
                int vol = mCarService.getVolume();
                mCarService.setVolume(vol - 10);
                appendOutput(">> Vol- sent");
            } catch (RemoteException e) {
                appendOutput("Error: " + e.getMessage());
            }
        });
        btnVolUp.setOnClickListener(v -> {
            try {
                int vol = mCarService.getVolume();
                mCarService.setVolume(vol + 10);
                appendOutput(">> Vol+ sent");
            } catch (RemoteException e) {
                appendOutput("Error: " + e.getMessage());
            }
        });

        // ============ Stress Tests ============
        findViewById(R.id.btnRapidBindUnbind).setOnClickListener(v -> {
            appendOutput("--- Rapid Bind/Unbind x5 ---");
            for (int i = 1; i <= 5; i++) {
                int cycle = i;
                mMainHandler.postDelayed(() -> {
                    appendOutput("  Cycle " + cycle + ": BIND");
                    doBind();
                }, (cycle - 1) * 2000L);
                mMainHandler.postDelayed(() -> {
                    appendOutput("  Cycle " + cycle + ": UNBIND");
                    doUnbind();
                }, (cycle - 1) * 2000L + 1000L);
            }
            mMainHandler.postDelayed(() -> appendOutput("--- Stress Test Done ---"), 10000L);
        });

        findViewById(R.id.btnBindWhileBound).setOnClickListener(v -> {
            appendOutput("Test: Bind while bound (mIsBound=" + mIsBound + ")");
            if (mIsBound) {
                Intent intent = new Intent("com.anhvt86.carlab.server.REMOTE_CAR_SERVICE");
                intent.setPackage("com.anhvt86.carlab.server");
                try {
                    boolean result = bindService(intent, mConnection, Context.BIND_AUTO_CREATE);
                    appendOutput("  Result: " + result + " (watch logcat for warnings)");
                } catch (Exception e) {
                    appendOutput("  Exception: " + e.getMessage());
                }
            } else {
                appendOutput("  Not bound. Bind first.");
            }
        });

        findViewById(R.id.btnUnbindWhileUnbound).setOnClickListener(v -> {
            appendOutput("Test: Unbind while not bound (mIsBound=" + mIsBound + ")");
            if (!mIsBound) {
                try {
                    unbindService(mConnection);
                    appendOutput("  No exception (unexpected)");
                } catch (IllegalArgumentException e) {
                    appendOutput("  IllegalArgumentException (expected!)");
                    appendOutput("  " + e.getMessage());
                }
            } else {
                appendOutput("  Currently bound. Unbind first.");
            }
        });

        findViewById(R.id.btnCallAfterDisconnect).setOnClickListener(v -> {
            appendOutput("Test: Call after disconnect");
            if (mCarService != null) {
                appendOutput("  Still connected. Crash server first.");
                return;
            }
            if (mLastKnownService != null) {
                try {
                    int pid = mLastKnownService.getServerPid();
                    appendOutput("  Got PID: " + pid + " (server restarted?)");
                } catch (RemoteException e) {
                    appendOutput("  RemoteException (DeadObjectException)!");
                    appendOutput("  " + e.getMessage());
                }
            } else {
                appendOutput("  No saved reference. Bind first.");
            }
        });

        btnCallMultipleRapid.setOnClickListener(v -> {
            appendOutput("Test: Rapid 20 AIDL calls");
            long start = System.currentTimeMillis();
            for (int i = 0; i < 20; i++) {
                try {
                    mCarService.getSpeed();
                } catch (RemoteException e) {
                    appendOutput("  Call " + i + " failed");
                    return;
                }
            }
            long elapsed = System.currentTimeMillis() - start;
            appendOutput("  20 calls in " + elapsed + "ms (avg " + (elapsed / 20.0) + "ms)");
        });

        // ============ Diagnostics ============
        btnStartScan.setOnClickListener(v -> {
            appendOutput("--- Starting Diagnostic Scan ---");
            try {
                // LEARN: This returns immediately.
                // Results arrive via onDiagnosticProgress() and onDiagnosticComplete().
                mCarService.startDiagnosticScan();
                appendOutput("Scan started. Waiting for progress...");
            } catch (RemoteException e) {
                appendOutput("Failed: " + e.getMessage());
            }
        });

        btnCancelScan.setOnClickListener(v -> {
            appendOutput("--- Cancelling Scan ---");
            try {
                mCarService.cancelDiagnosticScan();
                appendOutput("Cancel request sent.");
            } catch (RemoteException e) {
                appendOutput("Failed: " + e.getMessage());
            }
        });

        // ============ Clear Log ============
        findViewById(R.id.btnClearLog).setOnClickListener(v -> {
            tvOutput.setText("");
            appendOutput("Log cleared. PID: " + android.os.Process.myPid());
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mIsBound) {
            // LEARN: Unregister callback BEFORE unbinding.
            // This is good practice to cleanly notify the server.
            if (mCarService != null) {
                try {
                    mCarService.unregisterCallback(mCallback);
                } catch (RemoteException e) {
                    Log.w(TAG, "Failed to unregister callback", e);
                }
            }
            Log.d(TAG, "onDestroy — unbinding");
            unbindService(mConnection);
            mIsBound = false;
            mCarService = null;
        }
        mMainHandler.removeCallbacksAndMessages(null);
    }

    // ================================================================
    // Helpers
    // ================================================================

    private void doBind() {
        if (mIsBound) {
            appendOutput("Already bound.");
            return;
        }
        appendOutput("Binding...");
        Intent intent = new Intent("com.anhvt86.carlab.server.REMOTE_CAR_SERVICE");
        intent.setPackage("com.anhvt86.carlab.server");
        boolean result = bindService(intent, mConnection, Context.BIND_AUTO_CREATE);
        if (result) {
            mIsBound = true;
            appendOutput("  bindService() true (waiting...)");
        } else {
            appendOutput("  bindService() false! Server installed?");
        }
    }

    private void doUnbind() {
        if (!mIsBound) {
            appendOutput("Not bound.");
            return;
        }
        // Unregister callback before unbinding
        if (mCarService != null) {
            try {
                mCarService.unregisterCallback(mCallback);
                appendOutput("Callback unregistered");
            } catch (RemoteException e) {
                Log.w(TAG, "Failed to unregister callback on unbind", e);
            }
        }
        appendOutput("Unbinding...");
        unbindService(mConnection);
        mIsBound = false;
        mCarService = null;
        tvConnectionStatus.setText("Disconnected");
        tvConnectionStatus.setTextColor(0xFFAAAAAA);
        setCommandButtonsEnabled(false);
        btnBind.setEnabled(true);
        btnUnbind.setEnabled(false);
    }

    private void setCommandButtonsEnabled(boolean enabled) {
        btnGetStatus.setEnabled(enabled);
        btnGetVehicleState.setEnabled(enabled);
        btnLockDoors.setEnabled(enabled);
        btnUnlockDoors.setEnabled(enabled);
        btnSetSpeed0.setEnabled(enabled);
        btnSetSpeed80.setEnabled(enabled);
        btnMediaPlay.setEnabled(enabled);
        btnMediaPause.setEnabled(enabled);
        btnVolDown.setEnabled(enabled);
        btnVolUp.setEnabled(enabled);
        btnCallMultipleRapid.setEnabled(enabled);
        btnStartScan.setEnabled(enabled);
        btnCancelScan.setEnabled(enabled);
    }

    private void appendOutput(String text) {
        Log.d(TAG, text);
        tvOutput.append(text + "\n");
    }
}