package org.autoding.research;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Gravity;
import android.widget.TextView;
import java.util.UUID;

/** Short-lived visible window for Android's own non-secure keyguard dismissal. Main thread only. */
public final class UnsecuredWakeActivity extends Activity {
    private static final String REQUEST = "wake_request";
    private static Request active;
    private Request owner;

    static final class Request {
        private final String id = UUID.randomUUID().toString();
        private final ProbeAccessibilityService service;
        private final KeyguardManager guard;
        private final PowerManager power;
        private final NativeUnlock.Callback callback;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private UnsecuredWakeActivity window;
        private boolean polling, requested, accepted;

        Request(ProbeAccessibilityService service, KeyguardManager guard, PowerManager power, NativeUnlock.Callback callback) {
            this.service = service; this.guard = guard; this.power = power; this.callback = callback;
        }
        void open() {
            active = this;
            if (!valid()) return;
            handler.postDelayed(() -> complete(false, "system-dismiss-timeout"), 12000);
            service.startActivity(new Intent(service, UnsecuredWakeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK).putExtra(REQUEST, id));
        }
        boolean valid() {
            if (active != this) return false;
            try {
                if (ProbeAccessibilityService.active != service) { complete(false, "service-disconnected"); return false; }
                // A locked SIM can also require credentials even with no device screen-lock PIN.
                if (guard.isDeviceSecure() || guard.isKeyguardSecure()) { complete(false, "keyguard-state-changed"); return false; }
                return true;
            } catch (RuntimeException ignored) { complete(false, "keyguard-unavailable"); return false; }
        }
        void advance() {
            if (!valid() || window == null) return;
            try {
                boolean locked = guard.isKeyguardLocked();
                if (!requested && locked) {
                    if (!power.isInteractive()) { handler.postDelayed(this::advance, 120); return; }
                    requested = true;
                    guard.requestDismissKeyguard(window, new KeyguardManager.KeyguardDismissCallback() {
                        @Override public void onDismissSucceeded() { accepted = true; }
                        @Override public void onDismissCancelled() { complete(false, "system-dismiss-cancelled"); }
                        @Override public void onDismissError() { complete(false, "system-dismiss-denied"); }
                    });
                } else if (!locked && (!requested || accepted) && power.isInteractive()) {
                    complete(true, "system-dismiss-verified"); return;
                }
                if (active == this) handler.postDelayed(this::advance, 120);
            } catch (RuntimeException ignored) { complete(false, "system-dismiss-denied"); }
        }
        private void complete(boolean ok, String code) {
            if (active != this) return;
            close();
            callback.onResult(ok, code);
        }
        void close() {
            if (active == this) active = null;
            handler.removeCallbacksAndMessages(null);
            if (window != null) { window.finishAndRemoveTask(); window = null; }
        }
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Request request = active;
        if (request == null || !request.id.equals(getIntent().getStringExtra(REQUEST)) || !request.valid()) {
            finishAndRemoveTask(); return;
        }
        owner = request; request.window = this;
        setShowWhenLocked(true); setTurnScreenOn(true);
        TextView notice = new TextView(this); notice.setGravity(Gravity.CENTER);
        notice.setText("AutoDing 正在唤醒手机"); setContentView(notice);
    }
    @Override protected void onPostResume() {
        super.onPostResume();
        if (owner != null && !owner.polling) { owner.polling = true; owner.handler.post(owner::advance); }
    }
    @Override protected void onDestroy() {
        if (owner != null && owner.window == this) {
            owner.window = null;
            owner.complete(false, "system-dismiss-interrupted");
        }
        super.onDestroy();
    }
}
